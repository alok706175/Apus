package com.apusapp.ppt

import java.io.File

enum class PptAlignment {
    LEFT,
    CENTER,
    RIGHT
}

enum class PptShapeType {
    RECTANGLE,
    ROUNDED_RECT,
    OVAL,
    LINE
}

data class PptTextRun(
    val text: String,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val fontSizeSp: Float = 16f,
    val colorArgb: Long = 0xFF111827L
)

data class PptParagraph(
    val runs: List<PptTextRun> = emptyList(),
    val alignment: PptAlignment = PptAlignment.LEFT,
    val isBullet: Boolean = false,
    val isNumbered: Boolean = false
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
        val borderColorArgb: Long? = null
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
        val extension: String = "png"
    ) : PptSlideElement

    data class ShapeElement(
        override val id: Long = System.nanoTime(),
        override val normLeft: Float,
        override val normTop: Float,
        override val normRight: Float,
        override val normBottom: Float,
        val shapeType: PptShapeType = PptShapeType.RECTANGLE,
        val fillColorArgb: Long? = null,
        val borderColorArgb: Long? = null
    ) : PptSlideElement

    data class TableElement(
        override val id: Long = System.nanoTime(),
        override val normLeft: Float,
        override val normTop: Float,
        override val normRight: Float,
        override val normBottom: Float,
        val rows: List<List<String>> = emptyList()
    ) : PptSlideElement
}

data class PptSlideModel(
    val id: Long = System.nanoTime(),
    val index: Int,
    val elements: List<PptSlideElement> = emptyList(),
    val backgroundColorArgb: Long = 0xFFFFFFFFL,
    val gradientEndColorArgb: Long? = null,
    val backgroundImageBytes: ByteArray? = null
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
    val sourceFile: File? = null
)
