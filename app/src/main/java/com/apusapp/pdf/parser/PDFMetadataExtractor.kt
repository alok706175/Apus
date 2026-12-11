package com.apusapp.pdf.parser

import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Extracts document-level PDF metadata including Info dictionary and XMP metadata stream.
 */
object PDFMetadataExtractor {

    fun extract(document: PDDocument, file: File? = null): PdfDocumentMetadataInfo {
        val info = document.documentInformation
        val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
        val created = info?.creationDate?.time?.let { fmt.format(it) } ?: "Unknown"
        val modified = info?.modificationDate?.time?.let { fmt.format(it) } ?: "Unknown"

        val catalog = document.documentCatalog
        val xmpPresent = runCatching { catalog?.metadata != null }.getOrDefault(false)
        val language = runCatching { catalog?.language ?: "" }.getOrDefault("")

        return PdfDocumentMetadataInfo(
            title = info?.title?.takeIf { it.isNotBlank() } ?: file?.nameWithoutExtension ?: "Document",
            author = info?.author?.takeIf { it.isNotBlank() } ?: "Unknown",
            subject = info?.subject?.takeIf { it.isNotBlank() } ?: "",
            keywords = info?.keywords?.takeIf { it.isNotBlank() } ?: "",
            creator = info?.creator?.takeIf { it.isNotBlank() } ?: "Unknown",
            producer = info?.producer?.takeIf { it.isNotBlank() } ?: "Unknown",
            creationDate = created,
            modificationDate = modified,
            pdfVersion = document.version.toString(),
            pageCount = document.numberOfPages,
            fileSizeBytes = file?.length() ?: 0L,
            isEncrypted = document.isEncrypted,
            language = language,
            hasXmpMetadata = xmpPresent,
        )
    }
}
