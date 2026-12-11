package com.apusapp.pdf.parser

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDPage

/**
 * Parses PDF content stream operators to inspect vector paths, rectangles, curves,
 * fills, strokes, clipping paths, and coordinate transformation matrices.
 */
object PDFGraphicsParser {

    fun parsePageGraphics(page: PDPage, pageIndex: Int): PdfGraphicsSummary {
        var lineOrPath = 0
        var rect = 0
        var curve = 0
        var fill = 0
        var stroke = 0
        var clip = 0
        var transform = 0

        runCatching {
            val parser = PDFStreamParser(page)
            parser.parse()
            val tokens = parser.tokens
            for (token in tokens) {
                if (token is Operator) {
                    when (token.name) {
                        "m", "l", "h" -> lineOrPath++
                        "re" -> rect++
                        "c", "v", "y" -> curve++
                        "f", "F", "f*", "B", "B*", "b", "b*" -> fill++
                        "S", "s" -> stroke++
                        "W", "W*" -> clip++
                        "cm" -> transform++
                    }
                }
            }
        }

        return PdfGraphicsSummary(
            pageIndex = pageIndex,
            lineOrPathCount = lineOrPath,
            rectCount = rect,
            curveCount = curve,
            fillOpCount = fill,
            strokeOpCount = stroke,
            clipOpCount = clip,
            transformCount = transform,
        )
    }
}
