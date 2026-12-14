package com.apusapp.word

// ============================================================================
// Chart Models
// ============================================================================

enum class WordChartType {
    COLUMN,
    BAR,
    LINE,
    AREA,
    PIE,
    DOUGHNUT,
    SCATTER,
    UNSUPPORTED
}

enum class WordChartGrouping {
    CLUSTERED,
    STACKED,
    PERCENT_STACKED
}

enum class WordLegendPosition {
    NONE,
    BOTTOM,
    TOP,
    LEFT,
    RIGHT
}

data class WordChartSeries(
    val name: String,
    val categories: List<String> = emptyList(),
    val values: List<Double> = emptyList(),
    val xValues: List<Double> = emptyList(),
    val colorArgb: Long? = null
)

data class WordChartData(
    val type: WordChartType,
    val title: String = "",
    val grouping: WordChartGrouping = WordChartGrouping.CLUSTERED,
    val legendPosition: WordLegendPosition = WordLegendPosition.BOTTOM,
    val series: List<WordChartSeries> = emptyList(),
    val categoryAxisTitle: String = "",
    val valueAxisTitle: String = "",
    val showDataLabels: Boolean = false,
    val showPercent: Boolean = false,
    val unsupportedTypeName: String = ""
)

// ============================================================================
// OMML Mathematical Equation Models
// ============================================================================

enum class OmmlMathStyle {
    ITALIC,
    PLAIN,
    BOLD,
    BOLD_ITALIC
}

sealed interface OmmlNode {
    data class Sequence(val children: List<OmmlNode>) : OmmlNode
    data class Run(val text: String, val style: OmmlMathStyle = OmmlMathStyle.ITALIC) : OmmlNode
    data class Fraction(
        val numerator: OmmlNode,
        val denominator: OmmlNode,
        val hasBar: Boolean = true
    ) : OmmlNode
    data class Superscript(val base: OmmlNode, val sup: OmmlNode) : OmmlNode
    data class Subscript(val base: OmmlNode, val sub: OmmlNode) : OmmlNode
    data class SubSuperscript(val base: OmmlNode, val sub: OmmlNode, val sup: OmmlNode) : OmmlNode
    data class Radical(val radicand: OmmlNode, val degree: OmmlNode? = null) : OmmlNode
    data class Nary(
        val operator: String,
        val sub: OmmlNode? = null,
        val sup: OmmlNode? = null,
        val body: OmmlNode
    ) : OmmlNode
    data class Delimiter(
        val openChar: String = "(",
        val closeChar: String = ")",
        val elements: List<OmmlNode>
    ) : OmmlNode
    data class Function(val name: OmmlNode, val argument: OmmlNode) : OmmlNode
    data class Accent(val base: OmmlNode, val accentChar: String = "^") : OmmlNode
    data class Limit(val base: OmmlNode, val limit: OmmlNode, val isUpper: Boolean) : OmmlNode
    data class Matrix(val rows: List<List<OmmlNode>>) : OmmlNode
    data class Fallback(val text: String) : OmmlNode

    fun toPlainText(): String = when (this) {
        is Sequence -> children.joinToString("") { it.toPlainText() }
        is Run -> text
        is Fraction -> "(${numerator.toPlainText()})/(${denominator.toPlainText()})"
        is Superscript -> "${base.toPlainText()}^(${sup.toPlainText()})"
        is Subscript -> "${base.toPlainText()}_(${sub.toPlainText()})"
        is SubSuperscript -> "${base.toPlainText()}_(${sub.toPlainText()})^(${sup.toPlainText()})"
        is Radical -> if (degree != null) "root(${degree.toPlainText()}, ${radicand.toPlainText()})" else "sqrt(${radicand.toPlainText()})"
        is Nary -> "$operator${sub?.let { "_(${it.toPlainText()})" } ?: ""}${sup?.let { "^(${it.toPlainText()})" } ?: ""}(${body.toPlainText()})"
        is Delimiter -> "$openChar${elements.joinToString(", ") { it.toPlainText() }}$closeChar"
        is Function -> "${name.toPlainText()}(${argument.toPlainText()})"
        is Accent -> base.toPlainText()
        is Limit -> "${base.toPlainText()} ${limit.toPlainText()}"
        is Matrix -> rows.joinToString("; ") { r -> r.joinToString(", ") { it.toPlainText() } }
        is Fallback -> text
    }
}

// ============================================================================
// SmartArt Diagram Models
// ============================================================================

enum class SmartArtLayoutType {
    HIERARCHY,
    CYCLE,
    PROCESS,
    PYRAMID,
    MATRIX,
    LIST
}

data class SmartArtNode(
    val id: String,
    val text: String,
    val parentId: String? = null,
    val level: Int = 0,
    val fillColorArgb: Long? = null,
    val textColorArgb: Long? = null
)

data class SmartArtConnection(
    val sourceId: String,
    val destId: String,
    val type: String = ""
)

data class SmartArtPrecomputedShape(
    val xPt: Float,
    val yPt: Float,
    val widthPt: Float,
    val heightPt: Float,
    val shapeType: String = "roundRect",
    val text: String = "",
    val fillColorArgb: Long? = null,
    val strokeColorArgb: Long? = null,
    val textColorArgb: Long? = null
)

data class WordSmartArtData(
    val layoutType: SmartArtLayoutType = SmartArtLayoutType.LIST,
    val title: String = "",
    val nodes: List<SmartArtNode> = emptyList(),
    val connections: List<SmartArtConnection> = emptyList(),
    val precomputedShapes: List<SmartArtPrecomputedShape> = emptyList(),
    val paletteColors: List<Long> = emptyList()
)
