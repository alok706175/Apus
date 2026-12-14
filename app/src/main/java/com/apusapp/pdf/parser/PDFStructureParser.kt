package com.apusapp.pdf.parser

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Inspects PDF internal structure: header/version, trailer, catalog, page tree,
 * annotations, hyperlinks, AcroForms, digital signatures, outlines, and embedded files.
 */
object PDFStructureParser {

    suspend fun parseStructure(document: PDDocument, sourceFile: File? = null): PdfStructureSummary {
        coroutineContext.ensureActive()
        val headerVersion = readHeaderVersion(sourceFile, document)
        val catalog = document.documentCatalog
        val hasXref = document.document?.xrefTable?.isNotEmpty() == true || document.document?.trailer != null

        var outlineCount = 0
        var node = catalog?.documentOutline?.firstChild
        var guard = 0
        while (node != null && guard < 2000) {
            outlineCount++
            node = node.nextSibling
            guard++
        }

        val acroForm = catalog?.acroForm
        val formFieldCount = runCatching { acroForm?.fields?.size ?: 0 }.getOrDefault(0)
        val signatureCount = runCatching { document.signatureDictionaries.size }.getOrDefault(0)

        val embeddedNames = mutableListOf<String>()
        runCatching {
            val efTree = catalog?.names?.embeddedFiles
            efTree?.names?.keys?.forEach { embeddedNames.add(it) }
        }

        var annotationCount = 0
        val links = mutableListOf<PdfLinkInfo>()
        val pagesToInspect = document.numberOfPages.coerceAtMost(200)
        for (i in 0 until pagesToInspect) {
            coroutineContext.ensureActive()
            val page = document.getPage(i)
            val annots = runCatching { page.annotations }.getOrNull().orEmpty()
            annotationCount += annots.size
            annots.forEach { annot ->
                if (annot is PDAnnotationLink) {
                    val action = annot.action
                    when (action) {
                        is PDActionURI -> {
                            val uriStr = action.uri ?: ""
                            if (uriStr.isNotBlank()) {
                                links.add(PdfLinkInfo(pageIndex = i, isExternal = true, target = uriStr))
                            }
                        }
                        is PDActionGoTo -> {
                            links.add(PdfLinkInfo(pageIndex = i, isExternal = false, target = "Internal Destination"))
                        }
                    }
                }
            }
        }

        return PdfStructureSummary(
            headerVersion = headerVersion,
            hasXrefOrTrailer = hasXref,
            pageCount = document.numberOfPages,
            outlineCount = outlineCount,
            annotationCount = annotationCount,
            formFieldCount = formFieldCount,
            signatureCount = signatureCount,
            embeddedFileNames = embeddedNames,
            links = links,
            isEncrypted = document.isEncrypted,
        )
    }

    private fun readHeaderVersion(file: File?, document: PDDocument): String {
        if (file != null && file.exists() && file.canRead()) {
            runCatching {
                file.inputStream().bufferedReader().use { reader ->
                    val firstLine = reader.readLine()?.trim() ?: ""
                    if (firstLine.startsWith("%PDF-")) {
                        return firstLine.removePrefix("%PDF-").take(6)
                    }
                }
            }
        }
        return document.version.toString()
    }
}
