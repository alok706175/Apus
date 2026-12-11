package com.apusapp.pdf.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.apusapp.utils.OcrHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Performs non-destructive ML Kit OCR (Latin + Devanagari/Hindi) on scanned/image-only PDF pages
 * without modifying the original PDF document.
 */
object PDFOCRProcessor {

    suspend fun extractPageTextWithOcr(
        context: Context,
        file: File,
        sourceUri: Uri? = null,
        pageIndex0Based: Int,
    ): String = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = when {
                file.exists() && file.canRead() ->
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                sourceUri != null ->
                    context.contentResolver.openFileDescriptor(sourceUri, "r")
                else -> null
            } ?: return@withContext ""

            renderer = PdfRenderer(pfd)
            if (pageIndex0Based !in 0 until renderer.pageCount) return@withContext ""

            val page = renderer.openPage(pageIndex0Based)
            val width = 1200.coerceAtLeast(page.width).coerceAtMost(1800)
            val height = ((page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)) * width)
                .toInt()
                .coerceIn(200, 2400)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                coroutineContext.ensureActive()
                OcrHelper.extractTextFromBitmap(bitmap).getOrDefault("")
            } finally {
                bitmap.recycle()
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            ""
        } finally {
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
    }
}
