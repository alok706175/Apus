package com.apusapp.pdf.parser

import android.content.Context
import android.net.Uri
import com.apusapp.utils.PdfSearchMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Main coordinator for APUS PDF Parsing & Content Extraction Engine.
 * Integrates structure, metadata, font, image, graphics, layout, OCR, search indexing, and caching.
 */
object PDFParserEngine {

    suspend fun extractMetadata(
        context: Context,
        file: File,
        sourceUri: Uri? = null,
    ): PdfDocumentMetadataInfo? = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val key = sourceUri?.toString() ?: file.absolutePath
        PDFCacheManager.getMetadata(key)?.let { return@withContext it }

        val doc = PDFSearchIndexer.openDocumentSafely(context, file, sourceUri) ?: return@withContext null
        doc.use { document ->
            val info = PDFMetadataExtractor.extract(document, file.takeIf { it.exists() })
            PDFCacheManager.putMetadata(key, info)
            info
        }
    }

    suspend fun analyzeDocumentStructure(
        context: Context,
        file: File,
        sourceUri: Uri? = null,
    ): PdfStructureSummary? = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val key = sourceUri?.toString() ?: file.absolutePath
        PDFCacheManager.getStructure(key)?.let { return@withContext it }

        val doc = PDFSearchIndexer.openDocumentSafely(context, file, sourceUri) ?: return@withContext null
        doc.use { document ->
            val summary = PDFStructureParser.parseStructure(document, file.takeIf { it.exists() })
            PDFCacheManager.putStructure(key, summary)
            summary
        }
    }

    suspend fun analyzePage(
        context: Context,
        file: File,
        sourceUri: Uri? = null,
        pageIndex0Based: Int,
        allowOcrFallback: Boolean = true,
    ): PdfPageAnalysis? = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val key = sourceUri?.toString() ?: file.absolutePath
        PDFCacheManager.getPageAnalysis(key, pageIndex0Based)?.let { return@withContext it }

        val doc = PDFSearchIndexer.openDocumentSafely(context, file, sourceUri) ?: return@withContext null
        doc.use { document ->
            if (pageIndex0Based !in 0 until document.numberOfPages) return@withContext null
            val page = document.getPage(pageIndex0Based)
            val dimensions = PDFPageAnalyzer.extractDimensions(page)
            val fonts = PDFFontParser.parsePageFonts(page)
            val images = PDFImageExtractor.parsePageImages(page, pageIndex0Based)
            val graphics = PDFGraphicsParser.parsePageGraphics(page, pageIndex0Based)

            val nativeText = PDFTextExtractor.extractPageText(document, pageIndex0Based)
            val runs = if (nativeText.isNotBlank()) {
                PDFTextExtractor.extractPositionedRuns(document, pageIndex0Based)
            } else emptyList()
            val layoutBlocks = PDFPageAnalyzer.analyzeLayout(runs)

            val isScanned = nativeText.isBlank() && images.isNotEmpty()
            var usedOcr = false
            val finalText = if (nativeText.isBlank() && allowOcrFallback) {
                usedOcr = true
                PDFOCRProcessor.extractPageTextWithOcr(context, file, sourceUri, pageIndex0Based)
            } else {
                nativeText
            }

            if (finalText.isNotBlank()) {
                PDFCacheManager.putPageText(key, pageIndex0Based, finalText)
            }

            val analysis = PdfPageAnalysis(
                pageIndex = pageIndex0Based,
                dimensions = dimensions,
                isScannedOrImageOnly = isScanned,
                extractedText = finalText,
                usedOcr = usedOcr,
                layoutBlocks = layoutBlocks,
                fonts = fonts,
                images = images,
                graphics = graphics,
            )
            PDFCacheManager.putPageAnalysis(key, pageIndex0Based, analysis)
            analysis
        }
    }

    suspend fun extractPageTextSmart(
        context: Context,
        file: File,
        sourceUri: Uri? = null,
        pageIndex0Based: Int,
    ): Pair<String, Boolean> = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val key = sourceUri?.toString() ?: file.absolutePath
        PDFCacheManager.getPageText(key, pageIndex0Based)?.let { cached ->
            return@withContext cached to false
        }

        val doc = PDFSearchIndexer.openDocumentSafely(context, file, sourceUri) ?: return@withContext ("" to false)
        val nativeText = doc.use { document ->
            PDFTextExtractor.extractPageText(document, pageIndex0Based)
        }
        if (nativeText.isNotBlank()) {
            PDFCacheManager.putPageText(key, pageIndex0Based, nativeText)
            return@withContext nativeText to false
        }

        val ocrText = PDFOCRProcessor.extractPageTextWithOcr(context, file, sourceUri, pageIndex0Based)
        if (ocrText.isNotBlank()) {
            PDFCacheManager.putPageText(key, pageIndex0Based, ocrText)
        }
        ocrText to ocrText.isNotBlank()
    }

    suspend fun searchDocument(
        context: Context,
        file: File,
        sourceUri: Uri? = null,
        query: String,
        includeOcrForScanned: Boolean = true,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
    ): List<PdfSearchMatch> = PDFSearchIndexer.searchDocument(
        context = context,
        file = file,
        sourceUri = sourceUri,
        query = query,
        includeOcrForScanned = includeOcrForScanned,
        caseSensitive = caseSensitive,
        wholeWord = wholeWord,
    )
}
