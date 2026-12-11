package com.apusapp.pdf.parser

import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle

/**
 * Extracts complete page box geometry (MediaBox, CropBox, BleedBox, TrimBox, ArtBox)
 * and performs coordinate-based layout analysis (headings, paragraphs, columns, lists, headers/footers).
 */
object PDFPageAnalyzer {

    private const val PT_TO_MM = 25.4f / 72f

    fun extractDimensions(page: PDPage): PdfBoxDimensions {
        fun PDRectangle?.toRectF(): RectF? = this?.let {
            RectF(it.lowerLeftX, it.lowerLeftY, it.upperRightX, it.upperRightY)
        }

        val media = page.mediaBox ?: PDRectangle.A4
        val crop = page.cropBox?.takeIf { it != media }
        val bleed = page.bleedBox?.takeIf { it != media && it != crop }
        val trim = page.trimBox?.takeIf { it != media && it != crop }
        val art = page.artBox?.takeIf { it != media && it != crop }

        val activeBox = page.cropBox ?: media
        val rot = ((page.rotation % 360) + 360) % 360
        val wPt = if (rot == 90 || rot == 270) activeBox.height else activeBox.width
        val hPt = if (rot == 90 || rot == 270) activeBox.width else activeBox.height

        return PdfBoxDimensions(
            mediaBox = RectF(media.lowerLeftX, media.lowerLeftY, media.upperRightX, media.upperRightY),
            cropBox = crop.toRectF(),
            bleedBox = bleed.toRectF(),
            trimBox = trim.toRectF(),
            artBox = art.toRectF(),
            widthPoints = wPt,
            heightPoints = hPt,
            widthMm = wPt * PT_TO_MM,
            heightMm = hPt * PT_TO_MM,
            rotationDegrees = rot,
        )
    }

    fun analyzeLayout(runs: List<PdfPositionedRun>): List<PdfLayoutBlock> {
        if (runs.isEmpty()) return emptyList()
        val medianFontSize = runs.map { it.fontSizePt }.sorted().let { it[it.size / 2] }.coerceAtLeast(6f)
        val hasMultiColumn = detectTwoColumns(runs)

        val orderedRuns = if (hasMultiColumn) {
            val leftCol = runs.filter { (it.normLeft + it.normRight) / 2f < 0.5f }.sortedBy { it.normTop }
            val rightCol = runs.filter { (it.normLeft + it.normRight) / 2f >= 0.5f }.sortedBy { it.normTop }
            leftCol + rightCol
        } else {
            runs.sortedWith(compareBy({ it.normTop }, { it.normLeft }))
        }

        return orderedRuns.mapNotNull { run ->
            val trimmed = run.text.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            val colIdx = if (hasMultiColumn && (run.normLeft + run.normRight) / 2f >= 0.5f) 1 else 0
            val blockType = when {
                run.normTop < 0.06f || run.normBottom > 0.94f -> LayoutBlockType.HEADER_OR_FOOTER
                run.fontSizePt >= medianFontSize * 1.25f || (run.isBold && trimmed.length < 90) -> LayoutBlockType.HEADING
                trimmed.startsWith("•") || trimmed.startsWith("-") || trimmed.matches(Regex("^\\d+[.)]\\s+.*")) -> LayoutBlockType.LIST_ITEM
                trimmed.contains("  ") && trimmed.split(Regex("\\s{2,}")).size >= 3 -> LayoutBlockType.TABLE_ROW
                else -> LayoutBlockType.PARAGRAPH
            }
            PdfLayoutBlock(
                type = blockType,
                text = trimmed,
                columnIndex = colIdx,
                bounds = RectF(run.normLeft, run.normTop, run.normRight, run.normBottom),
            )
        }
    }

    private fun detectTwoColumns(runs: List<PdfPositionedRun>): Boolean {
        val narrowRuns = runs.filter { (it.normRight - it.normLeft) < 0.46f }
        if (narrowRuns.size < 8) return false
        val leftCount = narrowRuns.count { it.normRight <= 0.51f }
        val rightCount = narrowRuns.count { it.normLeft >= 0.49f }
        return leftCount >= 4 && rightCount >= 4
    }
}
