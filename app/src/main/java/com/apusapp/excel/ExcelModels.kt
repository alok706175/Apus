package com.apusapp.excel

import java.io.File

enum class ExcelCellType {
    EMPTY,
    STRING,
    NUMBER,
    BOOLEAN,
    FORMULA,
    ERROR
}

enum class ExcelAlignment {
    LEFT,
    CENTER,
    RIGHT
}

enum class ExcelVerticalAlignment {
    TOP,
    CENTER,
    BOTTOM
}

data class ExcelCellBorder(
    val colorArgb: Long = 0xFFCBD5E1L,
    val style: String = "thin"
)

data class ExcelCellBorders(
    val top: ExcelCellBorder? = null,
    val bottom: ExcelCellBorder? = null,
    val left: ExcelCellBorder? = null,
    val right: ExcelCellBorder? = null
)

data class ExcelCellStyle(
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val fontSizeSp: Float = 11f,
    val textColorArgb: Long = 0xFF111827L,
    val backgroundColorArgb: Long? = null,
    val alignment: ExcelAlignment = ExcelAlignment.LEFT,
    val wrapText: Boolean = false,
    val hasBorder: Boolean = true,
    val numberFormat: String? = null,
    val isUnderline: Boolean = false,
    val isStrikethrough: Boolean = false,
    val fontFamily: String? = null,
    val verticalAlignment: ExcelVerticalAlignment = ExcelVerticalAlignment.CENTER,
    val textRotationDeg: Int = 0,
    val indentLevel: Int = 0,
    val borders: ExcelCellBorders? = null
)

data class ExcelCell(
    val row: Int,
    val col: Int,
    val displayValue: String,
    val rawValue: String = displayValue,
    val formula: String? = null,
    val type: ExcelCellType = ExcelCellType.STRING,
    val style: ExcelCellStyle = ExcelCellStyle()
)

data class ExcelMergedRange(
    val firstRow: Int,
    val lastRow: Int,
    val firstCol: Int,
    val lastCol: Int
)

data class ExcelEmbeddedImage(
    val imageBytes: ByteArray,
    val extension: String = "png",
    val name: String = "Image",
    val row: Int = 0,
    val col: Int = 0,
    val widthDp: Float = 200f,
    val heightDp: Float = 140f
)

enum class ExcelChartType {
    COLUMN,
    BAR,
    LINE,
    AREA,
    PIE,
    DOUGHNUT,
    SCATTER
}

data class ExcelChartSeries(
    val name: String,
    val values: List<Double>,
    val colorArgb: Long
)

data class ExcelChartModel(
    val title: String = "",
    val type: ExcelChartType = ExcelChartType.COLUMN,
    val categories: List<String> = emptyList(),
    val series: List<ExcelChartSeries> = emptyList(),
    val showLegend: Boolean = true,
    val showDataLabels: Boolean = false,
    val categoryAxisTitle: String = "",
    val valueAxisTitle: String = ""
)

data class ExcelSheetModel(
    val name: String,
    val isHidden: Boolean = false,
    val rowCount: Int,
    val colCount: Int,
    val cells: Map<Long, ExcelCell>, // key = cellKey(row, col)
    val mergedRanges: List<ExcelMergedRange> = emptyList(),
    val columnWidthsDp: Map<Int, Float> = emptyMap(),
    val rowHeightsDp: Map<Int, Float> = emptyMap(),
    val freezeRows: Int = 0,
    val freezeCols: Int = 0,
    val embeddedImages: List<ExcelEmbeddedImage> = emptyList(),
    val hiddenRows: Set<Int> = emptySet(),
    val hiddenCols: Set<Int> = emptySet(),
    val showGridlines: Boolean = true,
    val charts: List<ExcelChartModel> = emptyList()
) {
    fun getCell(row: Int, col: Int): ExcelCell? = cells[cellKey(row, col)]
}

data class ExcelWorkbookModel(
    val title: String,
    val sheets: List<ExcelSheetModel>,
    val format: String = "XLSX", // "XLSX", "XLS", "CSV"
    val isReadOnlyLegacy: Boolean = false,
    val sourceFile: File? = null,
    val author: String = "",
    val createdAt: String = "",
    val modifiedAt: String = ""
)

fun cellKey(row: Int, col: Int): Long = (row.toLong() shl 20) or (col.toLong() and 0xFFFFFL)

fun colIndexToLetter(colIndex: Int): String {
    var n = colIndex
    val sb = StringBuilder()
    while (n >= 0) {
        sb.append(('A'.code + (n % 26)).toChar())
        n = (n / 26) - 1
    }
    return sb.reverse().toString()
}

fun formatCellAddress(row: Int, col: Int): String = "${colIndexToLetter(col)}${row + 1}"

fun parseCellAddress(address: String): Pair<Int, Int>? {
    val clean = address.trim().uppercase()
    val match = Regex("^([A-Z]+)(\\d+)$").matchEntire(clean) ?: return null
    val colLetters = match.groupValues[1]
    val rowNum = match.groupValues[2].toIntOrNull()?.minus(1) ?: return null
    if (rowNum < 0) return null
    var col = 0
    for (ch in colLetters) {
        col = col * 26 + (ch.code - 'A'.code + 1)
    }
    return rowNum to (col - 1)
}
