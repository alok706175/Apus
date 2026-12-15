package com.apusapp.word

import java.io.File

data class DocxBlockOrigin(
    val bodyChildIndex: Int,
    val originalParagraph: WordBlock.Paragraph? = null
)

class DocxSourceSnapshot(
    val documentXmlBytes: ByteArray,
    val blockOrigins: Map<Long, DocxBlockOrigin>
)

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

enum class WordListNumberFormat {
    BULLET,
    DECIMAL,
    LOWER_ALPHA,
    UPPER_ALPHA,
    LOWER_ROMAN,
    UPPER_ROMAN
}

enum class WordLineSpacingRule {
    AUTO,
    EXACT,
    AT_LEAST
}

enum class WordTabAlignment {
    LEFT,
    CENTER,
    RIGHT,
    DECIMAL
}

enum class WordTabLeader {
    NONE,
    DOT,
    HYPHEN,
    UNDERSCORE
}

data class WordTabStop(
    val positionPt: Float,
    val alignment: WordTabAlignment = WordTabAlignment.LEFT,
    val leader: WordTabLeader = WordTabLeader.NONE
)

enum class WordVerticalAlignment {
    TOP,
    CENTER,
    BOTTOM
}

enum class WordImagePositionType {
    INLINE,
    FLOATING
}

data class WordWrapPolygonPoint(
    val xFrac: Float,
    val yFrac: Float
)

data class WordThemeInfo(
    val majorFont: String = "",
    val minorFont: String = "",
    val colors: Map<String, Long> = emptyMap()
)

data class WordHeaderFooterContent(
    val paragraphs: List<WordBlock.Paragraph> = emptyList(),
    val images: List<WordBlock.Image> = emptyList(),
    val tables: List<WordBlock.Table> = emptyList()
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
    val hyperlinkUrl: String? = null,
    val hyperlinkRelId: String? = null,
    val hyperlinkAnchor: String? = null,
    val inlineMath: OmmlNode? = null
)

enum class WordReadingTheme(val label: String) {
    LIGHT("Light"),
    SEPIA("Sepia"),
    DARK("Dark")
}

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
    val columnSpacingPt: Float = 18f,
    val headerDistancePt: Float = 36f,
    val footerDistancePt: Float = 36f,
    val pageBorderColorArgb: Long? = null,
    val headerContent: WordHeaderFooterContent? = null,
    val footerContent: WordHeaderFooterContent? = null,
    val differentFirstPage: Boolean = false,
    val firstHeaderContent: WordHeaderFooterContent? = null,
    val evenHeaderContent: WordHeaderFooterContent? = null,
    val firstFooterContent: WordHeaderFooterContent? = null,
    val evenFooterContent: WordHeaderFooterContent? = null
)

data class WordBookmark(
    val id: String,
    val name: String,
    val startOffset: Int = 0,
    val endOffset: Int = 0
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
        val listNumberFormat: WordListNumberFormat = WordListNumberFormat.BULLET,
        val spaceBeforePt: Float = 0f,
        val spaceAfterPt: Float = 6f,
        val lineSpacingMultiplier: Float = 1.15f,
        val lineSpacingRule: WordLineSpacingRule = WordLineSpacingRule.AUTO,
        val lineSpacingPt: Float? = null,
        val tabStops: List<WordTabStop> = emptyList(),
        val indentLeftPt: Float = 0f,
        val indentRightPt: Float = 0f,
        val firstLineIndentPt: Float = 0f,
        val backgroundColorArgb: Long? = null,
        val bookmarks: List<WordBookmark> = emptyList(),
        val keepNext: Boolean = false,
        val keepLines: Boolean = false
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
        val borderStyle: WordBorderStyle = WordBorderStyle.SINGLE,
        val insideHBorder: WordCellBorder? = null,
        val insideVBorder: WordCellBorder? = null,
        val outerBorders: WordCellBorders? = null,
        val tableStyleId: String? = null,
        val tableLook: WordTableLook? = null,
        val directOuterBorders: WordCellBorders? = null,
        val directInsideHBorder: WordCellBorder? = null,
        val directInsideVBorder: WordCellBorder? = null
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
        val relativeFromV: String = "",
        val hasExplicitFloatingAlign: Boolean = false,
        val wrapDistLeftPt: Float? = null,
        val wrapDistRightPt: Float? = null,
        val wrapDistTopPt: Float? = null,
        val wrapDistBottomPt: Float? = null,
        val wrapPolygon: List<WordWrapPolygonPoint> = emptyList(),
        val rotationDeg: Float = 0f,
        val cropLeftFrac: Float = 0f,
        val cropTopFrac: Float = 0f,
        val cropRightFrac: Float = 0f,
        val cropBottomFrac: Float = 0f
    ) : WordBlock

    data class PageBreak(
        override val id: Long = System.nanoTime()
    ) : WordBlock

    data class SectionBreak(
        val sectionProperties: WordSectionProperties,
        override val id: Long = System.nanoTime()
    ) : WordBlock

    data class Chart(
        override val id: Long = System.nanoTime(),
        val chartData: WordChartData,
        val widthPt: Float = 360f,
        val heightPt: Float = 220f,
        val alignment: WordAlignment = WordAlignment.CENTER,
        val positionType: WordImagePositionType = WordImagePositionType.INLINE,
        val anchorOffsetXPt: Float = 0f,
        val anchorOffsetYPt: Float = 0f,
        val wrapMode: String = "inline",
        val relativeFromH: String = "",
        val relativeFromV: String = "",
        val hasExplicitFloatingAlign: Boolean = false,
        val wrapDistLeftPt: Float? = null,
        val wrapDistRightPt: Float? = null,
        val wrapDistTopPt: Float? = null,
        val wrapDistBottomPt: Float? = null,
        val wrapPolygon: List<WordWrapPolygonPoint> = emptyList(),
        val rotationDeg: Float = 0f,
        val cropLeftFrac: Float = 0f,
        val cropTopFrac: Float = 0f,
        val cropRightFrac: Float = 0f,
        val cropBottomFrac: Float = 0f
    ) : WordBlock

    data class MathBlock(
        override val id: Long = System.nanoTime(),
        val omml: OmmlNode,
        val fontSizeSp: Float = 13f,
        val alignment: WordAlignment = WordAlignment.CENTER,
        val colorArgb: Long = 0xFF111827L,
        val spaceBeforePt: Float = 4f,
        val spaceAfterPt: Float = 6f
    ) : WordBlock

    data class SmartArt(
        override val id: Long = System.nanoTime(),
        val smartArtData: WordSmartArtData,
        val widthPt: Float = 380f,
        val heightPt: Float = 200f,
        val alignment: WordAlignment = WordAlignment.CENTER,
        val positionType: WordImagePositionType = WordImagePositionType.INLINE,
        val anchorOffsetXPt: Float = 0f,
        val anchorOffsetYPt: Float = 0f,
        val wrapMode: String = "inline",
        val relativeFromH: String = "",
        val relativeFromV: String = "",
        val hasExplicitFloatingAlign: Boolean = false,
        val wrapDistLeftPt: Float? = null,
        val wrapDistRightPt: Float? = null,
        val wrapDistTopPt: Float? = null,
        val wrapDistBottomPt: Float? = null,
        val wrapPolygon: List<WordWrapPolygonPoint> = emptyList(),
        val rotationDeg: Float = 0f,
        val cropLeftFrac: Float = 0f,
        val cropTopFrac: Float = 0f,
        val cropRightFrac: Float = 0f,
        val cropBottomFrac: Float = 0f
    ) : WordBlock

    data class TextBox(
        override val id: Long = System.nanoTime(),
        val paragraphs: List<WordBlock.Paragraph> = emptyList(),
        val widthPt: Float = 240f,
        val heightPt: Float? = null,
        val positionType: WordImagePositionType = WordImagePositionType.INLINE,
        val anchorOffsetXPt: Float = 0f,
        val anchorOffsetYPt: Float = 0f,
        val wrapMode: String = "inline",
        val relativeFromH: String = "",
        val relativeFromV: String = "",
        val alignment: WordAlignment = WordAlignment.LEFT,
        val backgroundColorArgb: Long? = null,
        val borderColorArgb: Long? = 0xFF6B7280L,
        val borderWidthPt: Float = 0.75f,
        val paddingLeftPt: Float = 7.2f,
        val paddingRightPt: Float = 7.2f,
        val paddingTopPt: Float = 3.6f,
        val paddingBottomPt: Float = 3.6f
    ) : WordBlock

    data class Fallback(
        override val id: Long = System.nanoTime(),
        val title: String,
        val detail: String = "",
        val widthPt: Float = 320f,
        val heightPt: Float = 64f,
        val alignment: WordAlignment = WordAlignment.CENTER,
        val positionType: WordImagePositionType = WordImagePositionType.INLINE,
        val anchorOffsetXPt: Float = 0f,
        val anchorOffsetYPt: Float = 0f,
        val wrapMode: String = "inline",
        val relativeFromH: String = "",
        val relativeFromV: String = "",
        val hasExplicitFloatingAlign: Boolean = false,
        val wrapDistLeftPt: Float? = null,
        val wrapDistRightPt: Float? = null,
        val wrapDistTopPt: Float? = null,
        val wrapDistBottomPt: Float? = null,
        val wrapPolygon: List<WordWrapPolygonPoint> = emptyList(),
        val rotationDeg: Float = 0f,
        val cropLeftFrac: Float = 0f,
        val cropTopFrac: Float = 0f,
        val cropRightFrac: Float = 0f,
        val cropBottomFrac: Float = 0f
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
    val borders: WordCellBorders? = null,
    val contentBlocks: List<WordBlock> = emptyList(),
    val directBorders: WordCellBorders? = null,
    val directBackgroundColorArgb: Long? = null,
    val conditionalBackgroundColorArgb: Long? = null
)

data class WordTableBorderSet(
    val top: WordCellBorder? = null,
    val bottom: WordCellBorder? = null,
    val left: WordCellBorder? = null,
    val right: WordCellBorder? = null,
    val insideH: WordCellBorder? = null,
    val insideV: WordCellBorder? = null
)

data class WordTableStyleConditional(
    val borders: WordCellBorders? = null,
    val tableBorders: WordTableBorderSet? = null,
    val shadingArgb: Long? = null
)

data class WordTableLook(
    val firstRow: Boolean = true,
    val lastRow: Boolean = true,
    val firstColumn: Boolean = true,
    val lastColumn: Boolean = true,
    val noHBand: Boolean = false,
    val noVBand: Boolean = false
)

data class WordTableStyle(
    val styleId: String,
    val name: String? = null,
    val basedOnId: String? = null,
    val outerBorders: WordCellBorders? = null,
    val insideHBorder: WordCellBorder? = null,
    val insideVBorder: WordCellBorder? = null,
    val firstRow: WordTableStyleConditional? = null,
    val lastRow: WordTableStyleConditional? = null,
    val firstCol: WordTableStyleConditional? = null,
    val lastCol: WordTableStyleConditional? = null,
    val band1Horz: WordTableStyleConditional? = null,
    val band2Horz: WordTableStyleConditional? = null,
    val band1Vert: WordTableStyleConditional? = null,
    val band2Vert: WordTableStyleConditional? = null,
    val nwCell: WordTableStyleConditional? = null,
    val neCell: WordTableStyleConditional? = null,
    val swCell: WordTableStyleConditional? = null,
    val seCell: WordTableStyleConditional? = null,
    val rowBandSize: Int? = null,
    val colBandSize: Int? = null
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
    val finalSectionProperties: WordSectionProperties? = null,
    val embeddedFontRegistry: WordEmbeddedFontRegistry? = null,
    val docxSnapshot: DocxSourceSnapshot? = null,
    val evenAndOddHeaders: Boolean = false,
    val tableStyles: Map<String, WordTableStyle> = emptyMap()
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
                is WordBlock.Chart -> {
                    if (block.chartData.title.isNotBlank()) sb.appendLine(block.chartData.title)
                    block.chartData.series.forEach { s ->
                        sb.appendLine("${s.name}: ${s.values.joinToString(", ")}")
                    }
                }
                is WordBlock.MathBlock -> sb.appendLine(block.omml.toPlainText())
                is WordBlock.SmartArt -> {
                    val texts = block.smartArtData.nodes.mapNotNull { it.text.takeIf(String::isNotBlank) }
                    if (texts.isNotEmpty()) sb.appendLine(texts.joinToString(" | "))
                }
                is WordBlock.TextBox -> {
                    val txt = block.paragraphs.joinToString("\n") { it.plainText() }.trim()
                    if (txt.isNotEmpty()) sb.appendLine(txt)
                }
                is WordBlock.Fallback -> sb.appendLine("[${block.title}${if (block.detail.isNotBlank()) ": ${block.detail}" else ""}]")
            }
        }
        return sb.toString().trim()
    }
}
