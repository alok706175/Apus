package com.apusapp.pdf.parser

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Extracts Unicode text and positioned runs (coordinates, font size, bold/italic)
 * from PDF pages using PDFBox text operators and ToUnicode CMap decoding.
 */
object PDFTextExtractor {

    suspend fun extractPageText(document: PDDocument, pageIndex0Based: Int): String {
        coroutineContext.ensureActive()
        if (pageIndex0Based !in 0 until document.numberOfPages) return ""
        return runCatching {
            val stripper = PDFTextStripper().apply {
                sortByPosition = true
                startPage = pageIndex0Based + 1
                endPage = pageIndex0Based + 1
            }
            stripper.getText(document).trim()
        }.getOrDefault("")
    }

    suspend fun extractPositionedRuns(
        document: PDDocument,
        pageIndex0Based: Int
    ): List<PdfPositionedRun> {
        coroutineContext.ensureActive()
        if (pageIndex0Based !in 0 until document.numberOfPages) return emptyList()
        val page = document.getPage(pageIndex0Based)
        val pw = page.mediaBox.width.coerceAtLeast(1f)
        val ph = page.mediaBox.height.coerceAtLeast(1f)
        val runs = mutableListOf<PdfPositionedRun>()

        runCatching {
            val stripper = object : PDFTextStripper() {
                init {
                    sortByPosition = true
                    startPage = pageIndex0Based + 1
                    endPage = pageIndex0Based + 1
                }

                override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                    if (text.isNullOrBlank() || textPositions.isNullOrEmpty()) return
                    val first = textPositions.first()
                    val minX = textPositions.minOf { it.xDirAdj }
                    val maxX = textPositions.maxOf { it.xDirAdj + it.widthDirAdj }
                    val minY = textPositions.minOf { it.yDirAdj - it.heightDir }
                    val maxY = textPositions.maxOf { it.yDirAdj }
                    val fontName = first.font?.name ?: ""
                    val lowerFont = fontName.lowercase()
                    runs.add(
                        PdfPositionedRun(
                            text = text.trimEnd(),
                            normLeft = (minX / pw).coerceIn(0f, 1f),
                            normTop = (minY / ph).coerceIn(0f, 1f),
                            normRight = (maxX / pw).coerceIn(0f, 1f),
                            normBottom = (maxY / ph).coerceIn(0f, 1f),
                            fontSizePt = first.fontSizeInPt.takeIf { it > 0f } ?: first.fontSize,
                            fontName = fontName,
                            isBold = lowerFont.contains("bold") || lowerFont.contains("black"),
                            isItalic = lowerFont.contains("italic") || lowerFont.contains("oblique"),
                        )
                    )
                }
            }
            stripper.getText(document)
        }
        return runs
    }
}
