package com.apusapp.pdf.render

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.floor

data class PdfRenderedTile(
    val key: String,
    val pageIndex: Int,
    val col: Int,
    val row: Int,
    val gridCols: Int,
    val gridRows: Int,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val bitmap: Bitmap,
)

/**
 * High-performance Vivo DocMaster-style PDF rendering engine built on Android PdfRenderer:
 * - Progressive 2-stage page rendering (fast preview -> crisp screen-matched base render)
 * - Matrix-transformed Tile-Based Rendering at high zoom (2x2 / 3x3 / 4x4) for razor-sharp text
 *   without allocating giant 60MB+ bitmaps
 * - Thread-safe serialized access via renderLock + memory-bounded LRU caching
 */
object PdfRenderEngine {

    /**
     * Creates a memory-bounded LRU cache for rendered PDF tiles (capped at ~1/10th max heap or 40MB).
     */
    fun createTileCache(): LruCache<String, Bitmap> {
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
        val cacheSizeKb = (maxMemoryKb / 10).coerceAtMost(40 * 1024)
        return object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    /**
     * Stage 1 (Fast Preview): Quick low-res render (~480px wide) so fast scrolling never shows blank cards.
     */
    suspend fun renderFastPreview(
        renderer: PdfRenderer,
        pageIndex: Int,
        renderLock: Any,
    ): Pair<Bitmap, Float>? = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        try {
            synchronized(renderLock) {
                if (pageIndex !in 0 until renderer.pageCount) return@withContext null
                val page = renderer.openPage(pageIndex)
                try {
                    val ratio = page.width.toFloat() / page.height.toFloat().coerceAtLeast(1f)
                    val targetW = 480.coerceAtMost(page.width.coerceAtLeast(320))
                    val targetH = (targetW / ratio).toInt().coerceIn(240, 960)
                    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp to ratio
                } finally {
                    page.close()
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
    }

    /**
     * Stage 2 (Crisp Base Render): Screen-width matched ARGB_8888 bitmap cached in pageCache.
     */
    suspend fun renderBasePage(
        context: Context,
        renderer: PdfRenderer,
        pageIndex: Int,
        pageCache: LruCache<Int, Bitmap>?,
        renderLock: Any,
    ): Pair<Bitmap, Float>? = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        pageCache?.get(pageIndex)?.let { cached ->
            val ratio = if (cached.height > 0) cached.width.toFloat() / cached.height.toFloat() else 0.707f
            return@withContext cached to ratio
        }
        try {
            val screenWidthPx = context.resources.displayMetrics.widthPixels
            synchronized(renderLock) {
                pageCache?.get(pageIndex)?.let { cached ->
                    val ratio = if (cached.height > 0) cached.width.toFloat() / cached.height.toFloat() else 0.707f
                    return@withContext cached to ratio
                }
                if (pageIndex !in 0 until renderer.pageCount) return@withContext null
                val page = renderer.openPage(pageIndex)
                try {
                    val ratio = page.width.toFloat() / page.height.toFloat().coerceAtLeast(1f)
                    val targetW = (screenWidthPx * 1.75f).toInt().coerceIn(1080, 2400)
                    val targetH = (targetW / ratio).toInt().coerceIn(1080, 3400)
                    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache?.put(pageIndex, bmp)
                    bmp to ratio
                } finally {
                    page.close()
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
    }

    /**
     * Checks device memory pressure to avoid speculative pre-rendering on low RAM.
     */
    fun isLowMemory(context: Context): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            mi.lowMemory || (mi.totalMem > 0L && mi.availMem < (mi.totalMem * 0.12f))
        }.getOrDefault(false)
    }

    /**
     * Measures lightweight page aspect ratios (width/height) without rendering bitmaps,
     * preventing layout jumps for mixed portrait/landscape PDFs.
     */
    suspend fun measurePageAspectRatios(
        renderer: PdfRenderer,
        renderLock: Any,
        maxPages: Int = 250,
    ): Map<Int, Float> = withContext(Dispatchers.IO) {
        val ratios = HashMap<Int, Float>()
        val count = renderer.pageCount.coerceAtMost(maxPages)
        for (i in 0 until count) {
            coroutineContext.ensureActive()
            runCatching {
                synchronized(renderLock) {
                    val page = renderer.openPage(i)
                    try {
                        ratios[i] = page.width.toFloat() / page.height.toFloat().coerceAtLeast(1f)
                    } finally {
                        page.close()
                    }
                }
            }
        }
        ratios
    }

    /**
     * Direction-aware & memory-aware background pre-rendering:
     * Prioritizes upcoming pages in the active scroll direction (+1, +2 when scrolling down;
     * -1, -2 when scrolling up) and skips speculative work under low memory.
     */
    suspend fun preRenderNearbyPages(
        context: Context,
        renderer: PdfRenderer,
        centerPageIndex: Int,
        scrollDirection: Int = 1,
        pageCache: LruCache<Int, Bitmap>?,
        renderLock: Any,
    ) {
        if (isLowMemory(context)) return
        val dir = if (scrollDirection < 0) -1 else 1
        val candidates = listOf(
            centerPageIndex + dir,
            centerPageIndex + (dir * 2),
            centerPageIndex - dir
        )
        for (idx in candidates) {
            coroutineContext.ensureActive()
            if (isLowMemory(context)) break
            if (idx in 0 until renderer.pageCount && pageCache?.get(idx) == null) {
                renderBasePage(context, renderer, idx, pageCache, renderLock)
            }
        }
    }

    /**
     * Tile-Based High-Resolution Rendering:
     * Divides the PDF page into an adaptive grid (2x2, 3x3, or 4x4 based on zoomScale),
     * determines which tiles overlap the visible viewport, and renders only those tiles
     * using Matrix transformation on PdfRenderer.
     */
    suspend fun renderVisibleTiles(
        context: Context,
        renderer: PdfRenderer,
        pageIndex: Int,
        zoomScale: Float,
        panOffsetX: Float,
        panOffsetY: Float,
        tileCache: LruCache<String, Bitmap>,
        renderLock: Any,
    ): List<PdfRenderedTile> = withContext(Dispatchers.IO) {
        if (zoomScale < 1.12f) return@withContext emptyList()
        coroutineContext.ensureActive()

        val gridCols = when {
            zoomScale >= 3.6f -> 4
            zoomScale >= 2.2f -> 3
            else -> 2
        }
        val gridRows = gridCols

        val dm = context.resources.displayMetrics
        val viewW = dm.widthPixels.toFloat().coerceAtLeast(1f)
        val viewH = dm.heightPixels.toFloat().coerceAtLeast(1f)

        // Generous overscan so edges & LazyColumn-scrolled sections never show blurry base bitmap
        val halfSpanX = (0.5f / zoomScale + 0.22f).coerceIn(0.25f, 0.5f)
        val halfSpanY = (0.5f / zoomScale + 0.30f).coerceIn(0.32f, 0.5f)
        val centerNormX = (0.5f - (panOffsetX / (viewW * zoomScale))).coerceIn(0f, 1f)
        val centerNormY = (0.5f - (panOffsetY / (viewH * zoomScale))).coerceIn(0f, 1f)

        val visLeft = (centerNormX - halfSpanX).coerceIn(0f, 1f)
        val visRight = (centerNormX + halfSpanX).coerceIn(0f, 1f)
        val visTop = (centerNormY - halfSpanY).coerceIn(0f, 1f)
        val visBottom = (centerNormY + halfSpanY).coerceIn(0f, 1f)

        val minCol = if (gridCols <= 2) 0 else floor(visLeft * gridCols).toInt().coerceIn(0, gridCols - 1)
        val maxCol = if (gridCols <= 2) gridCols - 1 else ceil(visRight * gridCols).toInt().minus(1).coerceIn(minCol, gridCols - 1)
        val minRow = if (gridRows <= 2 || kotlin.math.abs(panOffsetY) < 40f) 0 else floor(visTop * gridRows).toInt().coerceIn(0, gridRows - 1)
        val maxRow = if (gridRows <= 2 || kotlin.math.abs(panOffsetY) < 40f) gridRows - 1 else ceil(visBottom * gridRows).toInt().minus(1).coerceIn(minRow, gridRows - 1)

        val tileQualityBucket = (zoomScale * 3f).toInt().coerceIn(3, 15)
        val renderedTiles = mutableListOf<PdfRenderedTile>()

        for (r in minRow..maxRow) {
            for (c in minCol..maxCol) {
                coroutineContext.ensureActive()
                val nLeft = c.toFloat() / gridCols
                val nTop = r.toFloat() / gridRows
                val nRight = (c + 1).toFloat() / gridCols
                val nBottom = (r + 1).toFloat() / gridRows
                val tileKey = "${pageIndex}_g${gridCols}_r${r}_c${c}_q${tileQualityBucket}"

                val cachedBmp = tileCache.get(tileKey)
                val tileBmp = cachedBmp ?: synchronized(renderLock) {
                    tileCache.get(tileKey) ?: run {
                        if (pageIndex !in 0 until renderer.pageCount) return@run null
                        val page = renderer.openPage(pageIndex)
                        try {
                            val pageW = page.width.toFloat().coerceAtLeast(1f)
                            val pageH = page.height.toFloat().coerceAtLeast(1f)
                            val desiredPageRenderW = (viewW * zoomScale * 1.6f).coerceIn(1800f, 7680f)
                            val tileW = (desiredPageRenderW / gridCols).toInt().coerceIn(512, 1920)
                            val tileH = ((tileW * (pageH / pageW))).toInt().coerceIn(512, 2400)

                            val bmp = Bitmap.createBitmap(tileW, tileH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)

                            val scaleX = (tileW * gridCols) / pageW
                            val scaleY = (tileH * gridRows) / pageH
                            val matrix = Matrix().apply {
                                postScale(scaleX, scaleY)
                                postTranslate(-c * tileW.toFloat(), -r * tileH.toFloat())
                            }
                            page.render(bmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            tileCache.put(tileKey, bmp)
                            bmp
                        } finally {
                            page.close()
                        }
                    }
                }

                if (tileBmp != null) {
                    renderedTiles.add(
                        PdfRenderedTile(
                            key = tileKey,
                            pageIndex = pageIndex,
                            col = c,
                            row = r,
                            gridCols = gridCols,
                            gridRows = gridRows,
                            normLeft = nLeft,
                            normTop = nTop,
                            normRight = nRight,
                            normBottom = nBottom,
                            bitmap = tileBmp,
                        )
                    )
                }
            }
        }
        renderedTiles
    }
}
