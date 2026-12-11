package com.apusapp.pdf.parser

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject

/**
 * Inspects embedded Image XObjects (and nested Form XObjects) on a PDF page,
 * preserving metadata about color space, compression filter, dimensions, and soft masks.
 */
object PDFImageExtractor {

    fun parsePageImages(page: PDPage, pageIndex: Int): List<PdfImageInfo> {
        val results = mutableListOf<PdfImageInfo>()
        collectImages(page.resources, pageIndex, results, depth = 0)
        return results
    }

    private fun collectImages(
        resources: PDResources?,
        pageIndex: Int,
        out: MutableList<PdfImageInfo>,
        depth: Int
    ) {
        if (resources == null || depth > 4) return
        val names = runCatching { resources.xObjectNames }.getOrNull() ?: return
        for (name in names) {
            val xobj = runCatching { resources.getXObject(name) }.getOrNull() ?: continue
            when (xobj) {
                is PDImageXObject -> {
                    val filters = runCatching { xobj.stream.filters }.getOrNull().orEmpty()
                    val filterLabel = filters.joinToString("+") { it.name }.ifBlank { "Raw" }
                    val csName = runCatching { xobj.colorSpace?.name }.getOrNull() ?: "Unknown"
                    val hasMask = xobj.cosObject?.containsKey(COSName.SMASK) == true ||
                        xobj.cosObject?.containsKey(COSName.MASK) == true
                    out.add(
                        PdfImageInfo(
                            name = name.name,
                            pageIndex = pageIndex,
                            width = xobj.width,
                            height = xobj.height,
                            colorSpace = csName,
                            bitsPerComponent = xobj.bitsPerComponent,
                            compressionFilter = filterLabel,
                            hasSoftMask = hasMask,
                        )
                    )
                }
                is PDFormXObject -> {
                    collectImages(xobj.resources, pageIndex, out, depth + 1)
                }
            }
        }
    }
}
