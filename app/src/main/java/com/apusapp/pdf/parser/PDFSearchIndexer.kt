package com.apusapp.pdf.parser

import android.content.Context
import android.net.Uri
import com.apusapp.utils.PdfSearchMatch
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Searches PDF documents using cached text, native PDFBox text extraction,
 * and automatic ML Kit OCR fallback on scanned/image-only pages.
 */
object PDFSearchIndexer {

    suspend fun searchDocument(
        context: Context,
        file: File,
        sourceUri: Uri? = null,
        query: String,
        includeOcrForScanned: Boolean = true,
        maxOcrPages: Int = 20,
    ): List<PdfSearchMatch> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val fileKey = sourceUri?.toString() ?: file.absolutePath
        val matches = mutableListOf<PdfSearchMatch>()
        var ocrPagesRun = 0

        val doc = openDocumentSafely(context, file, sourceUri) ?: return@withContext emptyList()
        doc.use { document ->
            val total = document.numberOfPages
            for (pageIdx in 0 until total) {
                coroutineContext.ensureActive()
                try {
                    var pageText = PDFCacheManager.getPageText(fileKey, pageIdx)
                    if (pageText == null) {
                        val nativeText = PDFTextExtractor.extractPageText(document, pageIdx)
                        pageText = if (nativeText.isBlank() && includeOcrForScanned && ocrPagesRun < maxOcrPages) {
                            ocrPagesRun++
                            PDFOCRProcessor.extractPageTextWithOcr(context, file, sourceUri, pageIdx)
                        } else {
                            nativeText
                        }
                        PDFCacheManager.putPageText(fileKey, pageIdx, pageText)
                    }

                    if (pageText.contains(q, ignoreCase = true)) {
                        var idx = 0
                        var count = 0
                        while (true) {
                            val found = pageText.indexOf(q, startIndex = idx, ignoreCase = true)
                            if (found == -1) break
                            count++
                            idx = found + q.length.coerceAtLeast(1)
                        }
                        for (m in 0 until count) {
                            matches.add(
                                PdfSearchMatch(
                                    pageIndex = pageIdx,
                                    matchIndexOnPage = m,
                                    totalMatchesOnPage = count
                                )
                            )
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Skip problematic page instead of crashing search
                }
            }
        }
        matches
    }

    internal fun openDocumentSafely(context: Context, file: File, sourceUri: Uri?): PDDocument? {
        return runCatching {
            val memSetting = MemoryUsageSetting.setupMixed(24L * 1024L * 1024L)
            when {
                file.exists() && file.canRead() -> PDDocument.load(file, memSetting)
                sourceUri != null -> context.contentResolver.openInputStream(sourceUri)?.use { inp ->
                    PDDocument.load(inp, memSetting)
                }
                else -> null
            }
        }.getOrNull()
    }
}
