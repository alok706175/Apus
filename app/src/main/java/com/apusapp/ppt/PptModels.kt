package com.apusapp.ppt

import java.io.File

enum class PptAlignment {
    LEFT,
    CENTER,
    RIGHT
}

enum class PptVerticalAlignment {
    TOP,
    CENTER,
    BOTTOM
}

enum class PptShapeType {
    RECTANGLE,
    ROUNDED_RECT,
    OVAL,
    LINE,
    TRIANGLE,
    RIGHT_ARROW,
    LEFT_ARROW,
    UP_ARROW,
    DOWN_ARROW,
    STAR,
    CALLOUT,
    DIAMOND
}

enum class PptChartType {
    COLUMN,
    BAR,
    LINE,
    AREA,
    PIE,
    DOUGHNUT,
    SCATTER
}

data class PptChartSeries(
    val name: String,
    val values: List<Double>,
    val colorArgb: Long
)

data class PptTextRun(
    val text: String,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val fontSizeSp: Float = 16f,
    val colorArgb: Long = 0xFF111827L,
    val isUnderline: Boolean = false,
    val isStrikethrough: Boolean = false,
    val fontFamily: String? = null,
    val highlightColorArgb: Long? = null,
    val isSuperscript: Boolean = false,
    val isSubscript: Boolean = false,
    val hyperlinkUrl: String? = null
)

data class PptParagraph(
    val runs: List<PptTextRun> = emptyList(),
    val alignment: PptAlignment = PptAlignment.LEFT,
    val isBullet: Boolean = false,
    val isNumbered: Boolean = false,
    val spaceBeforePt: Float = 0f,
    val spaceAfterPt: Float = 4f,
    val lineSpacingMult: Float = 1.15f,
    val indentLeftPt: Float = 0f
) {
    fun plainText(): String = runs.joinToString("") { it.text }
}

sealed interface PptSlideElement {
    val id: Long
    val normLeft: Float
    val normTop: Float
    val normRight: Float
    val normBottom: Float

    data class TextBox(
        override val id: Long = System.nanoTime(),
        override val normLeft: Float,
        override val normTop: Float,
        override val normRight: Float,
        override val normBottom: Float,
        val paragraphs: List<PptParagraph> = emptyList(),
        val fillColorArgb: Long? = null,
        val borderColorArgb: Long? = null,
        val shapeType: PptShapeType = PptShapeType.RECTANGLE,
        val rotationDeg: Float = 0f,
        val borderWidthPt: Float = 1f,
        val verticalAlignment: PptVerticalAlignment = PptVerticalAlignment.TOP,
        val gradientEndColorArgb: Long? = null,
        val alpha: Float = 1f,
        val dashBorder: Boolean = false
    ) : PptSlideElement {
        fun plainText(): String = paragraphs.joinToString("\n") { it.plainText() }
    }

    data class ImageElement(
        override val id: Long = System.nanoTime(),
        override val normLeft: Float,
        override val normTop: Float,
        override val normRight: Float,
        override val normBottom: Float,
        val imageBytes: ByteArray,
        val extension: String = "png",
        val rotationDeg: Float = 0f,
        val cropLeftFrac: Float = 0f,
        val cropTopFrac: Float = 0f,
        val cropRightFrac: Float = 0f,
        val cropBottomFrac: Float = 0f,
        val alpha: Float = 1f,
        val borderColorArgb: Long? = null
    ) : PptSlideElement

    data class ShapeElement(
        override val id: Long = System.nanoTime(),
        override val normLeft: Float,
        override val normTop: Float,
        override val normRight: Float,
        override val normBottom: Float,
        val shapeType: PptShapeType = PptShapeType.RECTANGLE,
        val fillColorArgb: Long? = null,
        val borderColorArgb: Long? = null,
        val rotationDeg: Float = 0f,
        val borderWidthPt: Float = 1.5f,
        val gradientEndColorArgb: Long? = null,
        val alpha: Float = 1f,
        val dashBorder: Boolean = false
    ) : PptSlideElement

    data class TableElement(
        override val id: Long = System.nanoTime(),
        override val normLeft: Float,
        override val normTop: Float,
        override val normRight: Float,
        override val normBottom: Float,
        val rows: List<List<String>> = emptyList(),
        val cellFills: List<List<Long?>> = emptyList(),
        val borderColorArgb: Long = 0xFF94A3B8L,
        val colWidthsFrac: List<Float> = emptyList()
    ) : PptSlideElement

    data class ChartElement(
        override val id: Long = System.nanoTime(),
        override val normLeft: Float,
        override val normTop: Float,
        override val normRight: Float,
        override val normBottom: Float,
        val title: String = "",
        val chartType: PptChartType = PptChartType.COLUMN,
        val categories: List<String> = emptyList(),
        val series: List<PptChartSeries> = emptyList(),
        val showLegend: Boolean = true
    ) : PptSlideElement

    data class FallbackElement(
        override val id: Long = System.nanoTime(),
        override val normLeft: Float,
        override val normTop: Float,
        override val normRight: Float,
        override val normBottom: Float,
        val title: String,
        val detail: String = ""
    ) : PptSlideElement
}

data class PptSlideModel(
    val id: Long = System.nanoTime(),
    val index: Int,
    val elements: List<PptSlideElement> = emptyList(),
    val backgroundColorArgb: Long = 0xFFFFFFFFL,
    val gradientEndColorArgb: Long? = null,
    val backgroundImageBytes: ByteArray? = null,
    val isHidden: Boolean = false,
    val notesText: String = "",
    val layoutName: String = ""
) {
    fun extractAllText(): String {
        val sb = StringBuilder()
        elements.forEach { el ->
            when (el) {
                is PptSlideElement.TextBox -> {
                    val t = el.plainText().trim()
                    if (t.isNotEmpty()) sb.appendLine(t)
                }
                is PptSlideElement.TableElement -> {
                    el.rows.forEach { r -> sb.appendLine(r.joinToString(" | ")) }
                }
                is PptSlideElement.ChartElement -> {
                    if (el.title.isNotBlank()) sb.appendLine(el.title)
                }
                is PptSlideElement.FallbackElement -> {
                    if (el.detail.isNotBlank()) sb.appendLine(el.detail)
                }
                else -> Unit
            }
        }
        return sb.toString().trim()
    }
}

data class PptPresentationModel(
    val title: String,
    val slides: List<PptSlideModel>,
    val slideWidthPt: Float = 960f,  // 16:9 default
    val slideHeightPt: Float = 540f,
    val format: String = "PPTX",     // "PPTX" or "PPT"
    val isReadOnlyLegacy: Boolean = false,
    val sourceFile: File? = null,
    val author: String = "",
    val subject: String = "",
    val createdAt: String = "",
    val modifiedAt: String = ""
)
