package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.util.LruCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal const val WORD_MAX_PAGE_BITMAP_DIM_PX = 2048
internal const val WORD_MAX_PAGE_BITMAP_PIXELS = 4_200_000L
internal const val WORD_MAX_THUMBNAIL_DIM_PX = 420
internal const val WORD_MAX_THUMBNAIL_PIXELS = 180_000L

internal data class ClampedBitmapSize(
    val width: Int,
    val height: Int,
    val effectiveScale: Float
)

internal fun computeClampedBitmapSize(
    pageWidthPt: Float,
    pageHeightPt: Float,
    renderScale: Float,
    maxDimensionPx: Int = WORD_MAX_PAGE_BITMAP_DIM_PX,
    maxTotalPixels: Long = WORD_MAX_PAGE_BITMAP_PIXELS
): ClampedBitmapSize {
    val safeW = pageWidthPt.coerceAtLeast(100f)
    val safeH = pageHeightPt.coerceAtLeast(100f)
    val safeScale = renderScale.coerceAtLeast(0.1f)
    val rawW = (safeW * safeScale).coerceAtLeast(1f)
    val rawH = (safeH * safeScale).coerceAtLeast(1f)

    val dimFactor = min(1f, min(maxDimensionPx.toFloat() / rawW, maxDimensionPx.toFloat() / rawH))
    val totalPixels = rawW.toDouble() * rawH.toDouble()
    val pixelFactor = if (totalPixels > maxTotalPixels.toDouble() && totalPixels > 0.0) {
        sqrt(maxTotalPixels.toDouble() / totalPixels).toFloat()
    } else {
        1f
    }
    val clampFactor = min(dimFactor, pixelFactor).coerceIn(0.01f, 1f)
    val bmpW = (rawW * clampFactor).roundToInt().coerceIn(1, maxDimensionPx)
    val bmpH = (rawH * clampFactor).roundToInt().coerceIn(1, maxDimensionPx)
    return ClampedBitmapSize(
        width = bmpW,
        height = bmpH,
        effectiveScale = safeScale * clampFactor
    )
}

internal fun computeInSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    reqWidth: Int,
    reqHeight: Int
): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
    var inSampleSize = 1
    val halfH = srcHeight / 2
    val halfW = srcWidth / 2
    while ((halfH / inSampleSize) >= reqHeight && (halfW / inSampleSize) >= reqWidth) {
        inSampleSize *= 2
    }
    return inSampleSize.coerceAtLeast(1)
}

internal fun buildPageCacheKey(
    docKey: String,
    pageIndex: Int,
    renderScale: Float,
    searchQuery: String,
    activeMatchIndexOnPage: Int = -1,
    readingTheme: WordReadingTheme = WordReadingTheme.LIGHT,
    searchCaseSensitive: Boolean = false
): String {
    val scaleBucket = (renderScale * 10f).roundToInt()
    val qNorm = if (searchCaseSensitive) searchQuery.trim() else searchQuery.trim().lowercase()
    val qHash = qNorm.hashCode()
    return "$docKey#$pageIndex#$scaleBucket#${readingTheme.name}#$qHash#$activeMatchIndexOnPage#$searchCaseSensitive"
}

internal fun buildThumbnailCacheKey(
    docKey: String,
    pageIndex: Int,
    thumbnailScale: Float = 0.35f,
    readingTheme: WordReadingTheme = WordReadingTheme.LIGHT
): String {
    val scaleBucket = (thumbnailScale.coerceIn(0.15f, 0.6f) * 100f).roundToInt()
    return "$docKey#thumb#$pageIndex#$scaleBucket#${readingTheme.name}"
}

/**
 * High-fidelity background page renderer for [WordLayoutEngine.WordLayoutResult].
 * Renders each laid-out page onto an ARGB_8888 Bitmap on Dispatchers.IO,
 * downsamples large embedded images, highlights search matches, and caches rendered pages in an LRU cache.
 */
object WordPageRenderer {

    private val maxCacheKb: Int =
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(8 * 1024, 48 * 1024)

    private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    private val maxThumbnailCacheKb: Int =
        (maxCacheKb / 3).coerceIn(2 * 1024, 10 * 1024)

    private val thumbnailCache = object : LruCache<String, Bitmap>(maxThumbnailCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    private val maxDecodedImageCacheKb: Int =
        (maxCacheKb / 4).coerceIn(2 * 1024, 12 * 1024)

    private val decodedImageCache = object : LruCache<String, Bitmap>(maxDecodedImageCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    private val inFlightPages = ConcurrentHashMap<String, Deferred<Bitmap?>>()
    private val inFlightThumbnails = ConcurrentHashMap<String, Deferred<Bitmap?>>()

    private val searchHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 235, 59)
        style = Paint.Style.FILL
    }

    private val activeSearchHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 255, 152, 0)
        style = Paint.Style.FILL
    }

    fun pageBackgroundColor(theme: WordReadingTheme): Int = when (theme) {
        WordReadingTheme.LIGHT -> Color.WHITE
        WordReadingTheme.SEPIA -> 0xFFF5EEDB.toInt()
        WordReadingTheme.DARK -> 0xFF1A1D24.toInt()
    }

    fun cacheKey(
        docKey: String,
        pageIndex: Int,
        renderScale: Float,
        searchQuery: String,
        activeMatchIndexOnPage: Int = -1,
        readingTheme: WordReadingTheme = WordReadingTheme.LIGHT,
        searchCaseSensitive: Boolean = false
    ): String = buildPageCacheKey(
        docKey = docKey,
        pageIndex = pageIndex,
        renderScale = renderScale,
        searchQuery = searchQuery,
        activeMatchIndexOnPage = activeMatchIndexOnPage,
        readingTheme = readingTheme,
        searchCaseSensitive = searchCaseSensitive
    )

    fun getCached(
        docKey: String,
        pageIndex: Int,
        renderScale: Float,
        searchQuery: String,
        activeMatchIndexOnPage: Int = -1,
        readingTheme: WordReadingTheme = WordReadingTheme.LIGHT,
        searchCaseSensitive: Boolean = false
    ): Bitmap? {
        val exact = bitmapCache.get(cacheKey(docKey, pageIndex, renderScale, searchQuery, activeMatchIndexOnPage, readingTheme, searchCaseSensitive))
        if (exact != null && !exact.isRecycled) return exact
        return null
    }

    fun clearAll() {
        bitmapCache.evictAll()
        thumbnailCache.evictAll()
        decodedImageCache.evictAll()
    }

    fun clearThumbnails() {
        thumbnailCache.evictAll()
    }

    internal fun fullPageCacheSizeKb(): Int = bitmapCache.size()

    internal fun thumbnailCacheSizeKb(): Int = thumbnailCache.size()

    internal fun decodedImageCacheSizeKb(): Int = decodedImageCache.size()

    internal fun maxFullPageCacheKb(): Int = maxCacheKb

    internal fun maxThumbnailCacheKb(): Int = maxThumbnailCacheKb

    internal fun maxDecodedImageCacheKb(): Int = maxDecodedImageCacheKb

    fun thumbnailCacheKey(
        docKey: String,
        pageIndex: Int,
        thumbnailScale: Float = 0.35f,
        readingTheme: WordReadingTheme = WordReadingTheme.LIGHT
    ): String = buildThumbnailCacheKey(
        docKey = docKey,
        pageIndex = pageIndex,
        thumbnailScale = thumbnailScale,
        readingTheme = readingTheme
    )

    fun getCachedThumbnail(
        docKey: String,
        pageIndex: Int,
        thumbnailScale: Float = 0.35f,
        readingTheme: WordReadingTheme = WordReadingTheme.LIGHT
    ): Bitmap? {
        val exact = thumbnailCache.get(thumbnailCacheKey(docKey, pageIndex, thumbnailScale, readingTheme))
        if (exact != null && !exact.isRecycled) return exact
        return null
    }

    suspend fun renderThumbnail(
        docKey: String,
        layoutResult: WordLayoutEngine.WordLayoutResult,
        pageIndex: Int,
        thumbnailScale: Float = 0.35f,
        readingTheme: WordReadingTheme = WordReadingTheme.LIGHT
    ): Bitmap? = withContext(Dispatchers.IO) {
        val clampedScale = thumbnailScale.coerceIn(0.15f, 0.6f)
        val key = thumbnailCacheKey(docKey, pageIndex, clampedScale, readingTheme)
        thumbnailCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }
        renderWithDeduplication(inFlightThumbnails, key) {
            thumbnailCache.get(key)?.let { cached ->
                if (!cached.isRecycled) return@renderWithDeduplication cached
            }
            val bitmap = renderBitmapInternal(
                layoutResult = layoutResult,
                pageIndex = pageIndex,
                renderScale = clampedScale,
                maxDim = WORD_MAX_THUMBNAIL_DIM_PX,
                maxPixels = WORD_MAX_THUMBNAIL_PIXELS,
                searchQuery = "",
                activeMatchIndexOnPage = -1,
                readingTheme = readingTheme
            ) ?: return@renderWithDeduplication null
            thumbnailCache.put(key, bitmap)
            bitmap
        }
    }

    suspend fun renderPage(
        docKey: String,
        layoutResult: WordLayoutEngine.WordLayoutResult,
        pageIndex: Int,
        renderScale: Float,
        searchQuery: String = "",
        activeMatchIndexOnPage: Int = -1,
        readingTheme: WordReadingTheme = WordReadingTheme.LIGHT,
        searchCaseSensitive: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        val key = cacheKey(docKey, pageIndex, renderScale, searchQuery, activeMatchIndexOnPage, readingTheme, searchCaseSensitive)
        bitmapCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }
        renderWithDeduplication(inFlightPages, key) {
            bitmapCache.get(key)?.let { cached ->
                if (!cached.isRecycled) return@renderWithDeduplication cached
            }
            val bitmap = renderBitmapInternal(
                layoutResult = layoutResult,
                pageIndex = pageIndex,
                renderScale = renderScale,
                maxDim = WORD_MAX_PAGE_BITMAP_DIM_PX,
                maxPixels = WORD_MAX_PAGE_BITMAP_PIXELS,
                searchQuery = searchQuery,
                activeMatchIndexOnPage = activeMatchIndexOnPage,
                readingTheme = readingTheme,
                searchCaseSensitive = searchCaseSensitive
            ) ?: return@renderWithDeduplication null
            bitmapCache.put(key, bitmap)
            bitmap
        }
    }

    private suspend inline fun renderWithDeduplication(
        inFlightMap: ConcurrentHashMap<String, Deferred<Bitmap?>>,
        key: String,
        crossinline block: () -> Bitmap?
    ): Bitmap? {
        var isOwner = false
        val newDeferred = CompletableDeferred<Bitmap?>()
        val existing = inFlightMap.putIfAbsent(key, newDeferred)
        val deferred = if (existing != null) {
            existing
        } else {
            isOwner = true
            newDeferred
        }
        if (!isOwner) {
            return runCatching { deferred.await() }.getOrNull()
        }
        return try {
            val result = block()
            newDeferred.complete(result)
            result
        } catch (t: Throwable) {
            newDeferred.completeExceptionally(t)
            null
        } finally {
            inFlightMap.remove(key, newDeferred)
        }
    }

    private fun renderBitmapInternal(
        layoutResult: WordLayoutEngine.WordLayoutResult,
        pageIndex: Int,
        renderScale: Float,
        maxDim: Int,
        maxPixels: Long,
        searchQuery: String,
        activeMatchIndexOnPage: Int,
        readingTheme: WordReadingTheme,
        searchCaseSensitive: Boolean = false
    ): Bitmap? {
        val page = layoutResult.pages.getOrNull(pageIndex) ?: return null

        val pageW = page.pageWidthPt.coerceAtLeast(100f)
        val pageH = page.pageHeightPt.coerceAtLeast(100f)
        val clamped = computeClampedBitmapSize(
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            renderScale = renderScale,
            maxDimensionPx = maxDim,
            maxTotalPixels = maxPixels
        )
        val bmpW = clamped.width
        val bmpH = clamped.height
        val effScale = clamped.effectiveScale

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(pageBackgroundColor(readingTheme))

        canvas.save()
        canvas.scale(effScale, effScale)

        // Optional page border
        (page.pageBorderColorArgb ?: layoutResult.pageBorderColorArgb)?.let { borderCol ->
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = remapBorderColorForTheme((borderCol and 0xFFFFFFFFL).toInt(), readingTheme)
                style = Paint.Style.STROKE
                strokeWidth = 1.2f
            }
            val inset = 12f
            canvas.drawRect(
                inset,
                inset,
                pageW - inset,
                pageH - inset,
                borderPaint
            )
        }

        // Optional watermark
        if (layoutResult.watermarkText.isNotBlank()) {
            val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = when (readingTheme) {
                    WordReadingTheme.LIGHT -> Color.argb(36, 107, 114, 128)
                    WordReadingTheme.SEPIA -> Color.argb(38, 110, 88, 66)
                    WordReadingTheme.DARK -> Color.argb(42, 209, 213, 219)
                }
                textSize = 42f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.save()
            canvas.rotate(-35f, pageW / 2f, pageH / 2f)
            canvas.drawText(
                layoutResult.watermarkText,
                pageW / 2f,
                pageH / 2f,
                wmPaint
            )
            canvas.restore()
        }

        val q = searchQuery.trim()

        // Draw Header & Footer (substituting dynamic {PAGE} / {NUMPAGES} tokens per page)
        val matchCounter = IntArray(1)
        val totalPages = layoutResult.pages.size
        val curPageNum = pageIndex + 1
        val pageHeaders = page.headerElements
        val pageFooters = page.footerElements
        pageHeaders.forEach { el ->
            val resolvedEl = resolveDynamicPageFields(el, curPageNum, totalPages, layoutResult.fontRegistry)
            drawElement(canvas, resolvedEl, effScale, "", -1, matchCounter, readingTheme)
        }
        pageFooters.forEach { el ->
            val resolvedEl = resolveDynamicPageFields(el, curPageNum, totalPages, layoutResult.fontRegistry)
            drawElement(canvas, resolvedEl, effScale, "", -1, matchCounter, readingTheme)
        }

        // Draw Page Body Elements (draw wrapNone floating images first so text stays legible)
        matchCounter[0] = 0
        page.elements.forEach { el ->
            if (el is WordLayoutEngine.LaidOutElement.Image &&
                el.block.positionType == WordImagePositionType.FLOATING &&
                el.block.wrapMode.equals("wrapNone", ignoreCase = true)
            ) {
                drawElement(canvas, el, effScale, q, activeMatchIndexOnPage, matchCounter, readingTheme, searchCaseSensitive)
            }
        }
        page.elements.forEach { el ->
            if (!(el is WordLayoutEngine.LaidOutElement.Image &&
                    el.block.positionType == WordImagePositionType.FLOATING &&
                    el.block.wrapMode.equals("wrapNone", ignoreCase = true))
            ) {
                drawElement(canvas, el, effScale, q, activeMatchIndexOnPage, matchCounter, readingTheme, searchCaseSensitive)
            }
        }

        canvas.restore()

        return bitmap
    }

    private fun drawElement(
        canvas: Canvas,
        el: WordLayoutEngine.LaidOutElement,
        effScale: Float,
        searchQuery: String,
        activeMatchIndexOnPage: Int,
        matchCounter: IntArray,
        readingTheme: WordReadingTheme = WordReadingTheme.LIGHT,
        searchCaseSensitive: Boolean = false
    ) {
        when (el) {
            is WordLayoutEngine.LaidOutElement.Paragraph -> {
                val paraBgInt = el.backgroundColorArgb?.let { (it and 0xFFFFFFFFL).toInt() }
                val hasLightBg = paraBgInt != null && isLightColor(paraBgInt)
                paraBgInt?.let { bg ->
                    val bgPaint = Paint().apply {
                        color = bg
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(el.xPt, el.yPt, el.xPt + el.widthPt, el.yPt + el.heightPt, bgPaint)
                }
                canvas.save()
                canvas.translate(el.xPt, el.yPt)
                if (searchQuery.isNotBlank()) {
                    drawSearchHighlights(canvas, el.staticLayout, searchQuery, activeMatchIndexOnPage, matchCounter, searchCaseSensitive)
                }
                drawThemedStaticLayout(canvas, el.staticLayout, readingTheme, hasLightBg)
                canvas.restore()
            }

            is WordLayoutEngine.LaidOutElement.Image -> {
                val reqW = (el.widthPt * effScale).roundToInt().coerceAtLeast(32)
                val reqH = (el.heightPt * effScale).roundToInt().coerceAtLeast(32)
                val bmp = decodeDownsampledBitmap(el.block.imageBytes, reqW, reqH) ?: return
                if (bmp.isRecycled) return
                val dst = RectF(el.xPt, el.yPt, el.xPt + el.widthPt, el.yPt + el.heightPt)
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val cropL = el.block.cropLeftFrac.coerceIn(0f, 0.49f)
                val cropT = el.block.cropTopFrac.coerceIn(0f, 0.49f)
                val cropR = el.block.cropRightFrac.coerceIn(0f, 0.49f)
                val cropB = el.block.cropBottomFrac.coerceIn(0f, 0.49f)
                val srcRect = if (cropL > 0f || cropT > 0f || cropR > 0f || cropB > 0f) {
                    val sl = (cropL * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
                    val st = (cropT * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
                    val sr = ((1f - cropR) * bmp.width).roundToInt().coerceIn(sl + 1, bmp.width)
                    val sb = ((1f - cropB) * bmp.height).roundToInt().coerceIn(st + 1, bmp.height)
                    android.graphics.Rect(sl, st, sr, sb)
                } else {
                    null
                }
                if (kotlin.math.abs(el.block.rotationDeg) > 0.1f) {
                    canvas.save()
                    canvas.rotate(el.block.rotationDeg, dst.centerX(), dst.centerY())
                    canvas.drawBitmap(bmp, srcRect, dst, imgPaint)
                    canvas.restore()
                } else {
                    canvas.drawBitmap(bmp, srcRect, dst, imgPaint)
                }
            }

            is WordLayoutEngine.LaidOutElement.Table -> {
                val fillPaint = Paint().apply { style = Paint.Style.FILL }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

                val totalRows = el.block.rows.size
                val totalCols = el.block.rows.maxOfOrNull { r -> r.cells.sumOf { it.gridSpan.coerceAtLeast(1) } } ?: 1
                el.cells.forEach { cell ->
                    val rect = RectF(cell.xPt, cell.yPt, cell.xPt + cell.widthPt, cell.yPt + cell.heightPt)
                    val cellBgInt = cell.backgroundColorArgb?.let { (it and 0xFFFFFFFFL).toInt() }
                    val cellHasLightBg = cellBgInt != null && isLightColor(cellBgInt)
                    cellBgInt?.let { bg ->
                        fillPaint.color = bg
                        canvas.drawRect(rect, fillPaint)
                    }
                    canvas.save()
                    canvas.clipRect(rect)
                    cell.paragraphs.forEach { cp ->
                        canvas.save()
                        canvas.translate(cell.xPt + cell.paddingLeftPt, cell.yPt + cp.yOffsetPt)
                        if (searchQuery.isNotBlank()) {
                            drawSearchHighlights(canvas, cp.staticLayout, searchQuery, activeMatchIndexOnPage, matchCounter)
                        }
                        drawThemedStaticLayout(canvas, cp.staticLayout, readingTheme, cellHasLightBg)
                        canvas.restore()
                    }
                    cell.images.forEach { ci ->
                        val reqW = (ci.widthPt * effScale).roundToInt().coerceAtLeast(24)
                        val reqH = (ci.heightPt * effScale).roundToInt().coerceAtLeast(24)
                        val bmp = decodeDownsampledBitmap(ci.block.imageBytes, reqW, reqH)
                        if (bmp != null && !bmp.isRecycled) {
                            val dst = RectF(
                                cell.xPt + ci.xOffsetPt,
                                cell.yPt + ci.yOffsetPt,
                                cell.xPt + ci.xOffsetPt + ci.widthPt,
                                cell.yPt + ci.yOffsetPt + ci.heightPt
                            )
                            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                            canvas.drawBitmap(bmp, null, dst, imgPaint)
                        }
                    }
                    cell.fallbacks.forEach { cf ->
                        val fbRect = RectF(
                            cell.xPt + cf.xOffsetPt,
                            cell.yPt + cf.yOffsetPt,
                            cell.xPt + cf.xOffsetPt + cf.widthPt,
                            cell.yPt + cf.yOffsetPt + cf.heightPt
                        )
                        val fbFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.rgb(249, 250, 251)
                            style = Paint.Style.FILL
                        }
                        val fbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.rgb(209, 213, 219)
                            style = Paint.Style.STROKE
                            strokeWidth = 0.8f
                        }
                        val fbText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.rgb(75, 85, 99)
                            textSize = 8.5f
                            textAlign = Paint.Align.CENTER
                            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        }
                        canvas.drawRoundRect(fbRect, 3f, 3f, fbFill)
                        canvas.drawRoundRect(fbRect, 3f, 3f, fbStroke)
                        canvas.drawText("[${cf.block.title}]", fbRect.centerX(), fbRect.centerY() + 3f, fbText)
                    }
                    cell.nestedTables.forEach { nestedTbl ->
                        drawElement(canvas, nestedTbl, effScale, searchQuery, activeMatchIndexOnPage, matchCounter, readingTheme)
                    }
                    canvas.restore()

                    val outerFallback = if (cell.hasBorders) {
                        WordCellBorder(cell.borderColorArgb, cell.borderWidthPt, cell.borderStyle)
                    } else null
                    val tableTop = el.block.outerBorders?.top ?: outerFallback
                    val tableBottom = el.block.outerBorders?.bottom ?: outerFallback
                    val tableLeft = el.block.outerBorders?.left ?: outerFallback
                    val tableRight = el.block.outerBorders?.right ?: outerFallback
                    val insideHEdge = el.block.insideHBorder ?: outerFallback
                    val insideVEdge = el.block.insideVBorder ?: outerFallback
                    val bTop = cell.borders?.top ?: if (cell.rowIndex > 0) insideHEdge else tableTop
                    val bBottom = cell.borders?.bottom ?: if (cell.rowIndex + cell.rowSpan < totalRows) insideHEdge else tableBottom
                    val bLeft = cell.borders?.left ?: if (cell.colIndex > 0) insideVEdge else tableLeft
                    val bRight = cell.borders?.right ?: if (cell.colIndex + cell.colSpan < totalCols) insideVEdge else tableRight

                    drawCellEdge(canvas, borderPaint, rect.left, rect.top, rect.right, rect.top, bTop, readingTheme, cellHasLightBg)
                    drawCellEdge(canvas, borderPaint, rect.left, rect.bottom, rect.right, rect.bottom, bBottom, readingTheme, cellHasLightBg)
                    drawCellEdge(canvas, borderPaint, rect.left, rect.top, rect.left, rect.bottom, bLeft, readingTheme, cellHasLightBg)
                    drawCellEdge(canvas, borderPaint, rect.right, rect.top, rect.right, rect.bottom, bRight, readingTheme, cellHasLightBg)
                }
            }

            is WordLayoutEngine.LaidOutElement.Chart -> {
                WordChartRenderer.draw(canvas, el.block.chartData, el.xPt, el.yPt, el.widthPt, el.heightPt)
            }

            is WordLayoutEngine.LaidOutElement.MathBlock -> {
                val origColor = (el.block.colorArgb and 0xFFFFFFFFL).toInt()
                val remapped = remapTextColorForTheme(origColor, readingTheme, hasLightBg = false)
                val measured = if (remapped != origColor) {
                    WordMathRenderer.measure(el.block.omml, el.block.fontSizeSp, Typeface.SERIF, remapped)
                } else {
                    el.measured
                }
                val baselineY = el.yPt + measured.ascentPt
                WordMathRenderer.draw(canvas, measured, el.xPt, baselineY)
            }

            is WordLayoutEngine.LaidOutElement.SmartArt -> {
                WordSmartArtRenderer.draw(canvas, el.block.smartArtData, el.xPt, el.yPt, el.widthPt, el.heightPt)
            }

            is WordLayoutEngine.LaidOutElement.TextBox -> {
                val rect = RectF(el.xPt, el.yPt, el.xPt + el.widthPt, el.yPt + el.heightPt)
                val bgInt = el.block.backgroundColorArgb?.let { (it and 0xFFFFFFFFL).toInt() }
                val hasLightBg = bgInt != null && isLightColor(bgInt)
                if (bgInt != null) {
                    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = bgInt
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(rect, bgPaint)
                }
                val borderCol = el.block.borderColorArgb?.let { (it and 0xFFFFFFFFL).toInt() }
                if (borderCol != null && el.block.borderWidthPt > 0f) {
                    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = remapBorderColorForTheme(borderCol, readingTheme, hasLightBg)
                        style = Paint.Style.STROKE
                        strokeWidth = el.block.borderWidthPt.coerceIn(0.4f, 6f)
                    }
                    canvas.drawRect(rect, strokePaint)
                }
                canvas.save()
                canvas.clipRect(rect)
                el.paragraphs.forEach { cp ->
                    canvas.save()
                    canvas.translate(el.xPt + el.block.paddingLeftPt, el.yPt + cp.yOffsetPt)
                    if (searchQuery.isNotBlank()) {
                        drawSearchHighlights(canvas, cp.staticLayout, searchQuery, activeMatchIndexOnPage, matchCounter)
                    }
                    drawThemedStaticLayout(canvas, cp.staticLayout, readingTheme, hasLightBg)
                    canvas.restore()
                }
                canvas.restore()
            }

            is WordLayoutEngine.LaidOutElement.Fallback -> {
                val rect = RectF(el.xPt, el.yPt, el.xPt + el.widthPt, el.yPt + el.heightPt)
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(249, 250, 251)
                    style = Paint.Style.FILL
                }
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(209, 213, 219)
                    style = Paint.Style.STROKE
                    strokeWidth = 0.9f
                }
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(75, 85, 99)
                    textSize = 9.5f
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                canvas.drawRoundRect(rect, 4f, 4f, fillPaint)
                canvas.drawRoundRect(rect, 4f, 4f, strokePaint)
                val label = if (el.block.detail.isNotBlank()) "[${el.block.title}: ${el.block.detail}]" else "[${el.block.title}]"
                canvas.drawText(label, rect.centerX(), rect.centerY() + 3f, textPaint)
            }
        }
    }

    private fun isLightColor(argb: Int): Boolean {
        val r = Color.red(argb) / 255f
        val g = Color.green(argb) / 255f
        val b = Color.blue(argb) / 255f
        return (0.299f * r + 0.587f * g + 0.114f * b) > 0.55f
    }

    private fun remapTextColorForTheme(argb: Int, theme: WordReadingTheme, hasLightBg: Boolean): Int {
        if (theme == WordReadingTheme.LIGHT || hasLightBg) return argb
        val rgb = argb and 0x00FFFFFF
        val isDefaultDark = rgb == 0x111827 || rgb == 0x000000 || rgb == 0x1F2937 || rgb == 0x374151
        return when (theme) {
            WordReadingTheme.LIGHT -> argb
            WordReadingTheme.SEPIA -> if (isDefaultDark) 0xFF3E2F23.toInt() else argb
            WordReadingTheme.DARK -> {
                if (isDefaultDark) {
                    0xFFE5E7EB.toInt()
                } else if (rgb == 0x2563EB) {
                    0xFF60A5FA.toInt()
                } else {
                    val r = Color.red(argb) / 255f
                    val g = Color.green(argb) / 255f
                    val b = Color.blue(argb) / 255f
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    if (lum < 0.18f) {
                        val lift = ((0.72f - lum) * 255f).roundToInt().coerceAtLeast(0)
                        Color.argb(
                            Color.alpha(argb),
                            (Color.red(argb) + lift).coerceAtMost(235),
                            (Color.green(argb) + lift).coerceAtMost(235),
                            (Color.blue(argb) + lift).coerceAtMost(235)
                        )
                    } else {
                        argb
                    }
                }
            }
        }
    }

    private fun remapBorderColorForTheme(argb: Int, theme: WordReadingTheme, hasLightBg: Boolean = false): Int {
        if (theme != WordReadingTheme.DARK || hasLightBg) return argb
        val rgb = argb and 0x00FFFFFF
        return if (rgb == 0x000000 || rgb == 0x111827 || rgb == 0x1F2937) {
            0xFF6B7280.toInt()
        } else {
            argb
        }
    }

    private fun drawThemedStaticLayout(
        canvas: Canvas,
        layout: StaticLayout,
        theme: WordReadingTheme,
        hasLightBg: Boolean
    ) {
        if (theme == WordReadingTheme.LIGHT || hasLightBg) {
            layout.draw(canvas)
            return
        }
        val spanned = layout.text as? Spanned
        if (spanned == null) {
            layout.draw(canvas)
            return
        }
        val fgSpans = spanned.getSpans(0, spanned.length, ForegroundColorSpan::class.java)
        if (fgSpans.isEmpty()) {
            layout.draw(canvas)
            return
        }
        val bgSpans = spanned.getSpans(0, spanned.length, BackgroundColorSpan::class.java)
        var anyChanged = false
        val ssb = SpannableStringBuilder(spanned)
        for (span in fgSpans) {
            val start = spanned.getSpanStart(span)
            val end = spanned.getSpanEnd(span)
            val flags = spanned.getSpanFlags(span)
            val spanHasLightBg = bgSpans.any { bg ->
                val bs = spanned.getSpanStart(bg)
                val be = spanned.getSpanEnd(bg)
                bs < end && be > start && isLightColor(bg.backgroundColor)
            }
            val newColor = remapTextColorForTheme(span.foregroundColor, theme, spanHasLightBg)
            if (newColor != span.foregroundColor) {
                anyChanged = true
                ssb.removeSpan(span)
                ssb.setSpan(ForegroundColorSpan(newColor), start, end, flags)
            }
        }
        if (!anyChanged) {
            layout.draw(canvas)
            return
        }
        val themedLayout = StaticLayout.Builder.obtain(ssb, 0, ssb.length, layout.paint, layout.width)
            .setAlignment(layout.alignment)
            .setLineSpacing(layout.spacingAdd, layout.spacingMultiplier)
            .setIncludePad(false)
            .build()
        themedLayout.draw(canvas)
    }

    private fun drawCellEdge(
        canvas: Canvas,
        paint: Paint,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        border: WordCellBorder?,
        readingTheme: WordReadingTheme = WordReadingTheme.LIGHT,
        hasLightBg: Boolean = false
    ) {
        if (border == null || border.style == WordBorderStyle.NONE || border.widthPt <= 0f) return
        paint.color = remapBorderColorForTheme((border.colorArgb and 0xFFFFFFFFL).toInt(), readingTheme, hasLightBg)
        val w = border.widthPt.coerceIn(0.4f, 4f)
        paint.strokeWidth = w
        paint.pathEffect = when (border.style) {
            WordBorderStyle.DASHED -> DashPathEffect(floatArrayOf(4f, 3f), 0f)
            WordBorderStyle.DOTTED -> DashPathEffect(floatArrayOf(1.5f, 2f), 0f)
            else -> null
        }
        if (border.style == WordBorderStyle.DOUBLE) {
            val thin = (w * 0.45f).coerceAtLeast(0.4f)
            paint.strokeWidth = thin
            val isHoriz = (y1 == y2)
            if (isHoriz) {
                canvas.drawLine(x1, y1 - 1f, x2, y2 - 1f, paint)
                canvas.drawLine(x1, y1 + 1f, x2, y2 + 1f, paint)
            } else {
                canvas.drawLine(x1 - 1f, y1, x2 - 1f, y2, paint)
                canvas.drawLine(x1 + 1f, y1, x2 + 1f, y2, paint)
            }
        } else {
            canvas.drawLine(x1, y1, x2, y2, paint)
        }
    }

    private fun drawSearchHighlights(
        canvas: Canvas,
        layout: StaticLayout,
        query: String,
        activeMatchIndexOnPage: Int,
        matchCounter: IntArray,
        caseSensitive: Boolean = false
    ) {
        val text = layout.text.toString()
        if (text.isEmpty() || query.isEmpty()) return
        var start = 0
        while (start < text.length) {
            val idx = text.indexOf(query, startIndex = start, ignoreCase = !caseSensitive)
            if (idx < 0) break
            val paint = if (matchCounter[0] == activeMatchIndexOnPage) activeSearchHighlightPaint else searchHighlightPaint
            matchCounter[0]++
            val endIdx = (idx + query.length).coerceAtMost(text.length)
            val startLine = layout.getLineForOffset(idx)
            val endLine = layout.getLineForOffset((endIdx - 1).coerceAtLeast(idx))
            for (line in startLine..endLine) {
                val lineStartOffset = max(idx, layout.getLineStart(line))
                val lineEndOffset = min(endIdx, layout.getLineEnd(line))
                val left = layout.getPrimaryHorizontal(lineStartOffset)
                val right = if (lineEndOffset >= layout.getLineEnd(line)) {
                    layout.getLineRight(line)
                } else {
                    layout.getPrimaryHorizontal(lineEndOffset)
                }
                val top = layout.getLineTop(line).toFloat()
                val bottom = layout.getLineBottom(line).toFloat()
                canvas.drawRect(min(left, right), top, max(left, right), bottom, paint)
            }
            start = idx + query.length.coerceAtLeast(1)
        }
    }

    private fun decodeDownsampledBitmap(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        val safeReqW = reqWidth.coerceIn(16, WORD_MAX_PAGE_BITMAP_DIM_PX)
        val safeReqH = reqHeight.coerceIn(16, WORD_MAX_PAGE_BITMAP_DIM_PX)
        val wBucket = ((safeReqW + 63) / 64) * 64
        val hBucket = ((safeReqH + 63) / 64) * 64
        val imgKey = "${bytes.size}#${bytes.contentHashCode()}#${wBucket}x$hBucket"
        decodedImageCache.get(imgKey)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            val inSampleSize = computeInSampleSize(opts.outWidth, opts.outHeight, safeReqW, safeReqH)
            val decodeOpts = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            if (decoded != null && !decoded.isRecycled && decoded.allocationByteCount / 1024 <= maxDecodedImageCacheKb) {
                decodedImageCache.put(imgKey, decoded)
            }
            decoded
        }.getOrNull()
    }

    private fun resolveDynamicPageFields(
        el: WordLayoutEngine.LaidOutElement,
        pageNumber: Int,
        totalPages: Int,
        fontRegistry: WordEmbeddedFontRegistry? = null
    ): WordLayoutEngine.LaidOutElement {
        if (el is WordLayoutEngine.LaidOutElement.Table) {
            val updatedCells = el.cells.map { cell ->
                val updatedParas = cell.paragraphs.map { cp ->
                    val hasToken = cp.block.runs.any { it.text.contains("{PAGE}") || it.text.contains("{NUMPAGES}") }
                    if (!hasToken) cp
                    else {
                        val updatedRuns = cp.block.runs.map { r ->
                            if (r.text.contains("{PAGE}") || r.text.contains("{NUMPAGES}")) {
                                r.copy(
                                    text = r.text
                                        .replace("{PAGE}", pageNumber.toString())
                                        .replace("{NUMPAGES}", totalPages.toString())
                                )
                            } else r
                        }
                        val updatedBlock = cp.block.copy(runs = updatedRuns)
                        val remeasured = WordLayoutEngine.measureParagraph(
                            block = updatedBlock,
                            prefix = "",
                            xPt = 0f,
                            yPt = 0f,
                            maxWidthPt = (cell.widthPt - cell.paddingLeftPt - cell.paddingRightPt).coerceAtLeast(12f),
                            fontRegistry = fontRegistry
                        )
                        cp.copy(block = updatedBlock, staticLayout = remeasured.staticLayout, heightPt = remeasured.heightPt)
                    }
                }
                cell.copy(paragraphs = updatedParas)
            }
            return el.copy(cells = updatedCells)
        }
        if (el !is WordLayoutEngine.LaidOutElement.Paragraph) return el
        val hasToken = el.block.runs.any {
            it.text.contains("{PAGE}") || it.text.contains("{NUMPAGES}")
        }
        if (!hasToken) return el
        val updatedRuns = el.block.runs.map { r ->
            if (r.text.contains("{PAGE}") || r.text.contains("{NUMPAGES}")) {
                r.copy(
                    text = r.text
                        .replace("{PAGE}", pageNumber.toString())
                        .replace("{NUMPAGES}", totalPages.toString())
                )
            } else r
        }
        val updatedBlock = el.block.copy(runs = updatedRuns)
        return WordLayoutEngine.measureParagraph(
            block = updatedBlock,
            prefix = el.prefix,
            xPt = el.xPt,
            yPt = el.yPt,
            maxWidthPt = el.widthPt,
            fontRegistry = fontRegistry
        )
    }
}
