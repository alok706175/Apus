package com.apusapp.pdf.parser

import android.util.LruCache

/**
 * Memory-safe LRU cache for parsed page text, layout blocks, and document structure summaries.
 */
object PDFCacheManager {
    private val pageTextCache = LruCache<String, String>(200)
    private val pageAnalysisCache = LruCache<String, PdfPageAnalysis>(64)
    private val structureCache = LruCache<String, PdfStructureSummary>(24)
    private val metadataCache = LruCache<String, PdfDocumentMetadataInfo>(48)

    private fun pageKey(fileKey: String, pageIndex: Int) = "$fileKey#$pageIndex"

    fun getPageText(fileKey: String, pageIndex: Int): String? =
        pageTextCache.get(pageKey(fileKey, pageIndex))

    fun putPageText(fileKey: String, pageIndex: Int, text: String) {
        pageTextCache.put(pageKey(fileKey, pageIndex), text)
    }

    fun getPageAnalysis(fileKey: String, pageIndex: Int): PdfPageAnalysis? =
        pageAnalysisCache.get(pageKey(fileKey, pageIndex))

    fun putPageAnalysis(fileKey: String, pageIndex: Int, analysis: PdfPageAnalysis) {
        pageAnalysisCache.put(pageKey(fileKey, pageIndex), analysis)
    }

    fun getStructure(fileKey: String): PdfStructureSummary? = structureCache.get(fileKey)

    fun putStructure(fileKey: String, summary: PdfStructureSummary) {
        structureCache.put(fileKey, summary)
    }

    fun getMetadata(fileKey: String): PdfDocumentMetadataInfo? = metadataCache.get(fileKey)

    fun putMetadata(fileKey: String, metadata: PdfDocumentMetadataInfo) {
        metadataCache.put(fileKey, metadata)
    }

    fun clearAll() {
        pageTextCache.evictAll()
        pageAnalysisCache.evictAll()
        structureCache.evictAll()
        metadataCache.evictAll()
    }
}
