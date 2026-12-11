package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.StaticLayout
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

    private val searchHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 235, 59)
        style = Paint.Style.FILL
    }

    private val activeSearchHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 255, 152, 0)
        style = Paint.Style.FILL
    }

    fun cacheKey(
        docKey: String,
        pageIndex: Int,
        renderScale: Float,
        searchQuery: String,
        activeMatchIndexOnPage: Int = -1
    ): String {
        val scaleBucket = (renderScale * 10f).roundToInt()
        val qHash = searchQuery.trim().lowercase().hashCode()
        return "$docKey#$pageIndex#$scaleBucket#$qHash#$activeMatchIndexOnPage"
    }

    fun getCached(
        docKey: String,
        pageIndex: Int,
        renderScale: Float,
        searchQuery: String,
        activeMatchIndexOnPage: Int = -1
    ): Bitmap? {
        val exact = bitmapCache.get(cacheKey(docKey, pageIndex, renderScale, searchQuery, activeMatchIndexOnPage))
        if (exact != null && !exact.isRecycled) return exact
        return null
    }

    fun clearAll() {
        bitmapCache.evictAll()
    }

    suspend fun renderPage(
        docKey: String,
        layoutResult: WordLayoutEngine.WordLayoutResult,
        pageIndex: Int,
        renderScale: Float,
        searchQuery: String = "",
        activeMatchIndexOnPage: Int = -1
    ): Bitmap? = withContext(Dispatchers.IO) {
        val page = layoutResult.pages.getOrNull(pageIndex) ?: return@withContext null
        val key = cacheKey(docKey, pageIndex, renderScale, searchQuery, activeMatchIndexOnPage)
        bitmapCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        val pageW = page.pageWidthPt.coerceAtLeast(100f)
        val pageH = page.pageHeightPt.coerceAtLeast(100f)
        val rawW = (pageW * renderScale).roundToInt().coerceAtLeast(1)
        val rawH = (pageH * renderScale).roundToInt().coerceAtLeast(1)
        // Cap max bitmap dimensions to avoid OOM on extreme zoom
        val maxDim = 2400f
        val clampFactor = min(1f, min(maxDim / rawW, maxDim / rawH))
        val bmpW = (rawW * clampFactor).roundToInt().coerceAtLeast(1)
        val bmpH = (rawH * clampFactor).roundToInt().coerceAtLeast(1)
        val effScale = renderScale * clampFactor

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        canvas.save()
        canvas.scale(effScale, effScale)

        // Optional page border
        (page.pageBorderColorArgb ?: layoutResult.pageBorderColorArgb)?.let { borderCol ->
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = (borderCol and 0xFFFFFFFFL).toInt()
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
                color = Color.argb(36, 107, 114, 128)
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
        val pageHeaders = page.headerElements.ifEmpty { layoutResult.headerElements }
        val pageFooters = page.footerElements.ifEmpty { layoutResult.footerElements }
        pageHeaders.forEach { el ->
            val resolvedEl = resolveDynamicPageFields(el, curPageNum, totalPages)
            drawElement(canvas, resolvedEl, effScale, "", -1, matchCounter)
        }
        pageFooters.forEach { el ->
            val resolvedEl = resolveDynamicPageFields(el, curPageNum, totalPages)
            drawElement(canvas, resolvedEl, effScale, "", -1, matchCounter)
        }

        // Draw Page Body Elements (draw wrapNone floating images first so text stays legible)
        matchCounter[0] = 0
        page.elements.forEach { el ->
            if (el is WordLayoutEngine.LaidOutElement.Image &&
                el.block.positionType == WordImagePositionType.FLOATING &&
                el.block.wrapMode.equals("wrapNone", ignoreCase = true)
            ) {
                drawElement(canvas, el, effScale, q, activeMatchIndexOnPage, matchCounter)
            }
        }
        page.elements.forEach { el ->
            if (!(el is WordLayoutEngine.LaidOutElement.Image &&
                    el.block.positionType == WordImagePositionType.FLOATING &&
                    el.block.wrapMode.equals("wrapNone", ignoreCase = true))
            ) {
                drawElement(canvas, el, effScale, q, activeMatchIndexOnPage, matchCounter)
            }
        }

        canvas.restore()

        bitmapCache.put(key, bitmap)
        bitmap
    }

    private fun drawElement(
        canvas: Canvas,
        el: WordLayoutEngine.LaidOutElement,
        effScale: Float,
        searchQuery: String,
        activeMatchIndexOnPage: Int,
        matchCounter: IntArray
    ) {
        when (el) {
            is WordLayoutEngine.LaidOutElement.Paragraph -> {
                el.backgroundColorArgb?.let { bg ->
                    val bgPaint = Paint().apply {
                        color = (bg and 0xFFFFFFFFL).toInt()
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(el.xPt, el.yPt, el.xPt + el.widthPt, el.yPt + el.heightPt, bgPaint)
                }
                canvas.save()
                canvas.translate(el.xPt, el.yPt)
                if (searchQuery.isNotBlank()) {
                    drawSearchHighlights(canvas, el.staticLayout, searchQuery, activeMatchIndexOnPage, matchCounter)
                }
                el.staticLayout.draw(canvas)
                canvas.restore()
            }

            is WordLayoutEngine.LaidOutElement.Image -> {
                val reqW = (el.widthPt * effScale).roundToInt().coerceAtLeast(32)
                val reqH = (el.heightPt * effScale).roundToInt().coerceAtLeast(32)
                val bmp = decodeDownsampledBitmap(el.block.imageBytes, reqW, reqH) ?: return
                val dst = RectF(el.xPt, el.yPt, el.xPt + el.widthPt, el.yPt + el.heightPt)
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(bmp, null, dst, imgPaint)
                bmp.recycle()
            }

            is WordLayoutEngine.LaidOutElement.Table -> {
                val fillPaint = Paint().apply { style = Paint.Style.FILL }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

                el.cells.forEach { cell ->
                    val rect = RectF(cell.xPt, cell.yPt, cell.xPt + cell.widthPt, cell.yPt + cell.heightPt)
                    cell.backgroundColorArgb?.let { bg ->
                        fillPaint.color = (bg and 0xFFFFFFFFL).toInt()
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
                        cp.staticLayout.draw(canvas)
                        canvas.restore()
                    }
                    cell.nestedTables.forEach { nestedTbl ->
                        drawElement(canvas, nestedTbl, effScale, searchQuery, activeMatchIndexOnPage, matchCounter)
                    }
                    canvas.restore()

                    val defaultEdge = if (cell.hasBorders) {
                        WordCellBorder(cell.borderColorArgb, cell.borderWidthPt, cell.borderStyle)
                    } else null
                    val bTop = cell.borders?.top ?: defaultEdge
                    val bBottom = cell.borders?.bottom ?: defaultEdge
                    val bLeft = cell.borders?.left ?: defaultEdge
                    val bRight = cell.borders?.right ?: defaultEdge

                    drawCellEdge(canvas, borderPaint, rect.left, rect.top, rect.right, rect.top, bTop)
                    drawCellEdge(canvas, borderPaint, rect.left, rect.bottom, rect.right, rect.bottom, bBottom)
                    drawCellEdge(canvas, borderPaint, rect.left, rect.top, rect.left, rect.bottom, bLeft)
                    drawCellEdge(canvas, borderPaint, rect.right, rect.top, rect.right, rect.bottom, bRight)
                }
            }
        }
    }

    private fun drawCellEdge(
        canvas: Canvas,
        paint: Paint,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        border: WordCellBorder?
    ) {
        if (border == null || border.style == WordBorderStyle.NONE || border.widthPt <= 0f) return
        paint.color = (border.colorArgb and 0xFFFFFFFFL).toInt()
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
        matchCounter: IntArray
    ) {
        val text = layout.text.toString()
        if (text.isEmpty() || query.isEmpty()) return
        var start = 0
        while (start < text.length) {
            val idx = text.indexOf(query, startIndex = start, ignoreCase = true)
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
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var inSampleSize = 1
            val halfH = opts.outHeight / 2
            val halfW = opts.outWidth / 2
            while (opts.outHeight > 0 && opts.outWidth > 0 &&
                (halfH / inSampleSize) >= reqHeight && (halfW / inSampleSize) >= reqWidth
            ) {
                inSampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        }.getOrNull()
    }

    private fun resolveDynamicPageFields(
        el: WordLayoutEngine.LaidOutElement,
        pageNumber: Int,
        totalPages: Int
    ): WordLayoutEngine.LaidOutElement {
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
            maxWidthPt = el.widthPt
        )
    }
}
