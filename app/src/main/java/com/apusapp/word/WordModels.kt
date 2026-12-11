package com.apusapp.word

import java.io.File

enum class WordAlignment {
    LEFT,
    CENTER,
    RIGHT,
    JUSTIFY
}

enum class WordListType {
    NONE,
    BULLET,
    NUMBERED
}

enum class WordVerticalAlignment {
    TOP,
    CENTER,
    BOTTOM
}

enum class WordImagePositionType {
    INLINE,
    FLOATING
}

data class WordThemeInfo(
    val majorFont: String = "",
    val minorFont: String = "",
    val colors: Map<String, Long> = emptyMap()
)

data class WordHeaderFooterContent(
    val paragraphs: List<WordBlock.Paragraph> = emptyList(),
    val images: List<WordBlock.Image> = emptyList()
)

data class WordTextRun(
    val text: String,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrikethrough: Boolean = false,
    val fontSizeSp: Float = 12f,
    val fontFamily: String = "Sans",
    val fontName: String = "",
    val colorArgb: Long = 0xFF111827L,
    val highlightColorArgb: Long? = null,
    val isSuperscript: Boolean = false,
    val isSubscript: Boolean = false,
    val backgroundColorArgb: Long? = null,
    val letterSpacingSp: Float? = null,
    val isHyperlink: Boolean = false,
    val hyperlinkUrl: String? = null
)

enum class WordBorderStyle {
    SINGLE, DOUBLE, DASHED, DOTTED, NONE
}

data class WordCellBorder(
    val colorArgb: Long = 0xFFD1D5DBL,
    val widthPt: Float = 0.75f,
    val style: WordBorderStyle = WordBorderStyle.SINGLE
)

data class WordCellBorders(
    val top: WordCellBorder? = null,
    val bottom: WordCellBorder? = null,
    val left: WordCellBorder? = null,
    val right: WordCellBorder? = null
)

enum class WordSectionBreakType {
    NEXT_PAGE, CONTINUOUS, EVEN_PAGE, ODD_PAGE
}

data class WordSectionProperties(
    val pageWidthPt: Float = 595f,
    val pageHeightPt: Float = 842f,
    val marginLeftPt: Float = 54f,
    val marginRightPt: Float = 54f,
    val marginTopPt: Float = 54f,
    val marginBottomPt: Float = 54f,
    val breakType: WordSectionBreakType = WordSectionBreakType.NEXT_PAGE,
    val columnCount: Int = 1,
    val pageBorderColorArgb: Long? = null,
    val headerContent: WordHeaderFooterContent? = null,
    val footerContent: WordHeaderFooterContent? = null
)

sealed interface WordBlock {
    val id: Long

    data class Paragraph(
        override val id: Long = System.nanoTime(),
        val runs: List<WordTextRun> = emptyList(),
        val alignment: WordAlignment = WordAlignment.LEFT,
        val headingLevel: Int = 0, // 0 = normal, 1..6 = Heading 1..6
        val listType: WordListType = WordListType.NONE,
        val listLevel: Int = 0,
        val spaceBeforePt: Float = 0f,
        val spaceAfterPt: Float = 6f,
        val lineSpacingMultiplier: Float = 1.15f,
        val indentLeftPt: Float = 0f,
        val indentRightPt: Float = 0f,
        val firstLineIndentPt: Float = 0f,
        val backgroundColorArgb: Long? = null
    ) : WordBlock {
        fun plainText(): String = runs.joinToString("") { it.text }
    }

    data class Table(
        override val id: Long = System.nanoTime(),
        val rows: List<TableRow> = emptyList(),
        val columnWidthsPt: List<Float> = emptyList(),
        val borderColorArgb: Long? = null,
        val borderWidthPt: Float? = null,
        val hasBorders: Boolean = true,
        val alignment: WordAlignment = WordAlignment.LEFT,
        val indentLeftPt: Float = 0f,
        val cellSpacingPt: Float = 0f,
        val defaultCellPaddingH: Float = 5f,
        val defaultCellPaddingV: Float = 4f,
        val borderStyle: WordBorderStyle = WordBorderStyle.SINGLE
    ) : WordBlock

    data class Image(
        override val id: Long = System.nanoTime(),
        val imageBytes: ByteArray,
        val extension: String = "png",
        val widthPt: Float = 320f,
        val heightPt: Float = 200f,
        val alignment: WordAlignment = WordAlignment.CENTER,
        val positionType: WordImagePositionType = WordImagePositionType.INLINE,
        val anchorOffsetXPt: Float = 0f,
        val anchorOffsetYPt: Float = 0f,
        val wrapMode: String = "inline",
        val relativeFromH: String = "",
        val relativeFromV: String = ""
    ) : WordBlock

    data class PageBreak(
        override val id: Long = System.nanoTime()
    ) : WordBlock

    data class SectionBreak(
        val sectionProperties: WordSectionProperties,
        override val id: Long = System.nanoTime()
    ) : WordBlock
}

data class TableRow(
    val cells: List<TableCell> = emptyList(),
    val isHeader: Boolean = false,
    val repeatOnNewPage: Boolean = false,
    val minHeightPt: Float? = null,
    val cantSplit: Boolean = false
)

data class TableCell(
    val paragraphs: List<WordBlock.Paragraph> = emptyList(),
    val backgroundColorArgb: Long? = null,
    val widthPt: Float? = null,
    val gridSpan: Int = 1,
    val verticalMerge: String? = null,
    val verticalAlignment: WordVerticalAlignment = WordVerticalAlignment.TOP,
    val borderColorArgb: Long? = null,
    val borderWidthPt: Float? = null,
    val nestedTables: List<WordBlock.Table> = emptyList(),
    val paddingLeftPt: Float? = null,
    val paddingRightPt: Float? = null,
    val paddingTopPt: Float? = null,
    val paddingBottomPt: Float? = null,
    val borders: WordCellBorders? = null
)

data class WordDocumentModel(
    val title: String,
    val blocks: List<WordBlock>,
    val headerText: String = "",
    val footerText: String = "",
    val pageWidthPt: Float = 595f,   // A4 default
    val pageHeightPt: Float = 842f,  // A4 default
    val marginLeftPt: Float = 54f,
    val marginRightPt: Float = 54f,
    val marginTopPt: Float = 54f,
    val marginBottomPt: Float = 54f,
    val isLegacyDoc: Boolean = false,
    val sourceFile: File? = null,
    val author: String = "",
    val subject: String = "",
    val pageBorderColorArgb: Long? = null,
    val watermarkText: String = "",
    val columnCount: Int = 1,
    val headerContent: WordHeaderFooterContent = WordHeaderFooterContent(),
    val footerContent: WordHeaderFooterContent = WordHeaderFooterContent(),
    val themeInfo: WordThemeInfo = WordThemeInfo(),
    val finalSectionProperties: WordSectionProperties? = null
) {
    fun plainText(): String {
        val sb = StringBuilder()
        blocks.forEach { block ->
            when (block) {
                is WordBlock.Paragraph -> sb.appendLine(block.plainText())
                is WordBlock.Table -> {
                    block.rows.forEach { row ->
                        sb.appendLine(row.cells.joinToString(" | ") { c ->
                            c.paragraphs.joinToString(" ") { it.plainText() }
                        })
                    }
                }
                is WordBlock.Image -> Unit
                is WordBlock.PageBreak -> sb.appendLine("\n--- Page Break ---\n")
                is WordBlock.SectionBreak -> sb.appendLine("\n--- Section Break ---\n")
            }
        }
        return sb.toString().trim()
    }
}
