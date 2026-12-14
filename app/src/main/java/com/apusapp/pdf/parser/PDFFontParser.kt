package com.apusapp.pdf.parser

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font

/**
 * Parses PDF font dictionaries (Type 1, TrueType, Type 0/CID, OpenType, Standard 14)
 * including subset detection, encoding, and ToUnicode CMap availability.
 */
object PDFFontParser {

    fun parsePageFonts(page: PDPage): List<PdfFontInfo> {
        val resources = page.resources ?: return emptyList()
        val fontNames = runCatching { resources.fontNames }.getOrNull() ?: return emptyList()
        val results = mutableListOf<PdfFontInfo>()

        for (fontName in fontNames) {
            val font: PDFont = runCatching { resources.getFont(fontName) }.getOrNull() ?: continue
            val rawName = font.name ?: fontName.name
            val isSubset = rawName.length > 7 && rawName[6] == '+'
            val cleanName = if (isSubset) rawName.substring(7) else rawName
            val subType = font.subType ?: font.cosObject?.getNameAsString(COSName.SUBTYPE) ?: "Unknown"
            val hasToUnicode = font.cosObject?.containsKey(COSName.TO_UNICODE) == true
            val encodingName = when {
                font is PDType0Font -> font.cMap?.name ?: "Identity-H"
                else -> font.cosObject?.getNameAsString(COSName.ENCODING) ?: "Standard"
            }
            val lower = cleanName.lowercase()
            results.add(
                PdfFontInfo(
                    name = cleanName,
                    type = subType,
                    encoding = encodingName,
                    isEmbedded = font.isEmbedded,
                    isSubset = isSubset,
                    hasToUnicodeCMap = hasToUnicode,
                    isBold = lower.contains("bold") || lower.contains("black") || lower.contains("heavy"),
                    isItalic = lower.contains("italic") || lower.contains("oblique"),
                )
            )
        }
        return results.distinctBy { it.name to it.type }
    }
}
