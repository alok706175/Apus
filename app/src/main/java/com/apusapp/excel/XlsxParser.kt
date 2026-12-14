package com.apusapp.excel

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipFile

/**
 * Streaming OOXML (.xlsx) parser using ZipFile + XmlPullParser.
 * Supports multiple worksheets, hidden sheets, sharedStrings, styles/fills/fonts/borders,
 * formulas + cached values, merged cells, column widths, row heights, freeze panes, and dates/numbers.
 */
object XlsxParser {

    private data class SheetMeta(val name: String, val rId: String, val isHidden: Boolean)

    private data class FontMeta(val bold: Boolean = false, val italic: Boolean = false, val sizeSp: Float = 11f, val colorArgb: Long = 0xFF111827L)

    private data class XfMeta(
        val fontId: Int = 0,
        val fillId: Int = 0,
        val borderId: Int = 0,
        val numFmtId: Int = 0,
        val alignment: ExcelAlignment = ExcelAlignment.LEFT,
        val wrapText: Boolean = false
    )

    fun parse(file: File): Result<ExcelWorkbookModel> = runCatching {
        ZipFile(file).use { zip ->
            val sharedStrings = parseSharedStrings(zip)
            val rels = parseWorkbookRels(zip)
            val sheetMetas = parseWorkbookSheets(zip)
            if (sheetMetas.isEmpty()) {
                throw IllegalArgumentException("Invalid XLSX: no worksheets found.")
            }

            val (fonts, fills, xfs, customNumFmts) = parseStyles(zip)
            val sheets = mutableListOf<ExcelSheetModel>()

            for (meta in sheetMetas) {
                val target = rels[meta.rId] ?: continue
                val entryPath = when {
                    target.startsWith("/") -> target.drop(1)
                    target.startsWith("xl/") -> target
                    else -> "xl/$target"
                }
                val entry = zip.getEntry(entryPath) ?: continue
                val sheet = zip.getInputStream(entry).use { input ->
                    parseWorksheet(
                        input = input,
                        sheetName = meta.name,
                        isHidden = meta.isHidden,
                        sharedStrings = sharedStrings,
                        fonts = fonts,
                        fills = fills,
                        xfs = xfs,
                        customNumFmts = customNumFmts
                    )
                }
                sheets.add(sheet)
            }

            ExcelWorkbookModel(
                title = file.nameWithoutExtension,
                sheets = sheets,
                format = "XLSX",
                isReadOnlyLegacy = false,
                sourceFile = file
            )
        }
    }

    private fun parseSharedStrings(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val list = mutableListOf<String>()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var inSi = false
                val sb = StringBuilder()
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "si" -> {
                                    inSi = true
                                    sb.clear()
                                }
                                "t" -> if (inSi) sb.append(parser.nextText())
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (parser.localNameCompat() == "si") {
                                list.add(sb.toString())
                                inSi = false
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return list
    }

    private fun parseWorkbookRels(zip: ZipFile): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val entry = zip.getEntry("xl/_rels/workbook.xml.rels") ?: return map
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "Relationship") {
                        val id = parser.attr("Id")
                        val target = parser.attr("Target")
                        if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                            map[id] = target
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return map
    }

    private fun parseWorkbookSheets(zip: ZipFile): List<SheetMeta> {
        val list = mutableListOf<SheetMeta>()
        val entry = zip.getEntry("xl/workbook.xml") ?: return list
        zip.getInputStream(entry).use { input ->
            val parser = newXmlParser(input)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "sheet") {
                    val name = parser.attr("name") ?: "Sheet${list.size + 1}"
                    val rId = parser.attr("id") ?: ""
                    val state = parser.attr("state") ?: "visible"
                    list.add(SheetMeta(name = name, rId = rId, isHidden = state.equals("hidden", ignoreCase = true) || state.equals("veryHidden", ignoreCase = true)))
                }
                event = parser.next()
            }
        }
        return list
    }

    private data class StylesBundle(
        val fonts: List<FontMeta>,
        val fills: List<Long?>,
        val xfs: List<XfMeta>,
        val customNumFmts: Map<Int, String>
    )

    private fun parseStyles(zip: ZipFile): StylesBundle {
        val entry = zip.getEntry("xl/styles.xml")
            ?: return StylesBundle(emptyList(), emptyList(), emptyList(), emptyMap())
        val fonts = mutableListOf<FontMeta>()
        val fills = mutableListOf<Long?>()
        val xfs = mutableListOf<XfMeta>()
        val customFmts = mutableMapOf<Int, String>()

        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var section = ""
                var inFont = false
                var curBold = false
                var curItalic = false
                var curSize = 11f
                var curColor = 0xFF111827L

                var inFill = false
                var curFillColor: Long? = null

                var inXf = false
                var xfFont = 0
                var xfFill = 0
                var xfBorder = 0
                var xfNumFmt = 0
                var xfAlign = ExcelAlignment.LEFT
                var xfWrap = false

                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "numFmt" -> {
                                    val id = parser.attr("numFmtId")?.toIntOrNull()
                                    val code = parser.attr("formatCode")
                                    if (id != null && code != null) customFmts[id] = code
                                }
                                "fonts" -> section = "fonts"
                                "fills" -> section = "fills"
                                "cellXfs" -> section = "cellXfs"
                                "font" -> if (section == "fonts") {
                                    inFont = true
                                    curBold = false
                                    curItalic = false
                                    curSize = 11f
                                    curColor = 0xFF111827L
                                }
                                "b" -> if (inFont) curBold = parser.attr("val") != "0"
                                "i" -> if (inFont) curItalic = parser.attr("val") != "0"
                                "sz" -> if (inFont) parser.attr("val")?.toFloatOrNull()?.let { curSize = it.coerceIn(8f, 28f) }
                                "color" -> if (inFont) parseArgbColor(parser.attr("rgb"))?.let { curColor = it }
                                "fill" -> if (section == "fills") {
                                    inFill = true
                                    curFillColor = null
                                }
                                "fgColor" -> if (inFill) {
                                    val rgb = parser.attr("rgb")
                                    if (rgb != null && !rgb.equals("00000000", ignoreCase = true)) {
                                        curFillColor = parseArgbColor(rgb)
                                    }
                                }
                                "xf" -> if (section == "cellXfs") {
                                    inXf = true
                                    xfFont = parser.attr("fontId")?.toIntOrNull() ?: 0
                                    xfFill = parser.attr("fillId")?.toIntOrNull() ?: 0
                                    xfBorder = parser.attr("borderId")?.toIntOrNull() ?: 0
                                    xfNumFmt = parser.attr("numFmtId")?.toIntOrNull() ?: 0
                                    xfAlign = ExcelAlignment.LEFT
                                    xfWrap = false
                                }
                                "alignment" -> if (inXf) {
                                    xfAlign = when (parser.attr("horizontal")?.lowercase()) {
                                        "center" -> ExcelAlignment.CENTER
                                        "right" -> ExcelAlignment.RIGHT
                                        else -> ExcelAlignment.LEFT
                                    }
                                    xfWrap = parser.attr("wrapText") == "1" || parser.attr("wrapText") == "true"
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "font" -> if (inFont) {
                                    fonts.add(FontMeta(curBold, curItalic, curSize, curColor))
                                    inFont = false
                                }
                                "fill" -> if (inFill) {
                                    fills.add(curFillColor)
                                    inFill = false
                                }
                                "xf" -> if (inXf) {
                                    xfs.add(XfMeta(xfFont, xfFill, xfBorder, xfNumFmt, xfAlign, xfWrap))
                                    inXf = false
                                }
                                "fonts", "fills", "cellXfs" -> section = ""
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return StylesBundle(fonts, fills, xfs, customFmts)
    }

    private fun parseWorksheet(
        input: InputStream,
        sheetName: String,
        isHidden: Boolean,
        sharedStrings: List<String>,
        fonts: List<FontMeta>,
        fills: List<Long?>,
        xfs: List<XfMeta>,
        customNumFmts: Map<Int, String>
    ): ExcelSheetModel {
        val cells = HashMap<Long, ExcelCell>()
        val mergedRanges = mutableListOf<ExcelMergedRange>()
        val colWidths = mutableMapOf<Int, Float>()
        val rowHeights = mutableMapOf<Int, Float>()
        var freezeRows = 0
        var freezeCols = 0
        var maxRow = 0
        var maxCol = 0

        val parser = newXmlParser(input)
        var event = parser.eventType
        var curRow = 0
        var curCol = 0
        var curType = "n"
        var curStyleIdx = 0
        var curFormula: String? = null
        var curValue = ""
        var inlineText = ""
        var inCell = false

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.localNameCompat()) {
                        "pane" -> {
                            if (parser.attr("state") == "frozen") {
                                freezeCols = parser.attr("xSplit")?.toFloatOrNull()?.toInt() ?: 0
                                freezeRows = parser.attr("ySplit")?.toFloatOrNull()?.toInt() ?: 0
                            }
                        }
                        "col" -> {
                            val minC = parser.attr("min")?.toIntOrNull()?.minus(1) ?: 0
                            val maxC = parser.attr("max")?.toIntOrNull()?.minus(1) ?: minC
                            val w = parser.attr("width")?.toFloatOrNull()
                            if (w != null && w > 0f) {
                                val dp = (w * 8.5f).coerceIn(48f, 280f)
                                for (c in minC..maxC.coerceAtMost(minC + 40)) {
                                    colWidths[c] = dp
                                }
                            }
                        }
                        "row" -> {
                            val rIdx = parser.attr("r")?.toIntOrNull()?.minus(1)
                            if (rIdx != null && rIdx >= 0) curRow = rIdx
                            parser.attr("ht")?.toFloatOrNull()?.let { ht ->
                                rowHeights[curRow] = (ht * 1.4f).coerceIn(28f, 140f)
                            }
                        }
                        "c" -> {
                            inCell = true
                            val ref = parser.attr("r")
                            if (ref != null) {
                                val parsed = parseCellAddress(ref)
                                if (parsed != null) {
                                    curRow = parsed.first
                                    curCol = parsed.second
                                }
                            }
                            curType = parser.attr("t") ?: "n"
                            curStyleIdx = parser.attr("s")?.toIntOrNull() ?: 0
                            curFormula = null
                            curValue = ""
                            inlineText = ""
                        }
                        "f" -> if (inCell) curFormula = parser.nextText()
                        "v" -> if (inCell) curValue = parser.nextText()
                        "t" -> if (inCell) inlineText += parser.nextText()
                        "mergeCell" -> {
                            val ref = parser.attr("ref")
                            if (ref != null && ref.contains(":")) {
                                val parts = ref.split(":")
                                val start = parseCellAddress(parts[0])
                                val end = parseCellAddress(parts[1])
                                if (start != null && end != null) {
                                    mergedRanges.add(
                                        ExcelMergedRange(
                                            firstRow = minOf(start.first, end.first),
                                            lastRow = maxOf(start.first, end.first),
                                            firstCol = minOf(start.second, end.second),
                                            lastCol = maxOf(start.second, end.second)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "c" -> {
                            if (inCell) {
                                val xf = xfs.getOrNull(curStyleIdx)
                                val font = xf?.let { fonts.getOrNull(it.fontId) }
                                val bg = xf?.let { fills.getOrNull(it.fillId) }
                                val numFmtId = xf?.numFmtId ?: 0
                                val numFmtCode = customNumFmts[numFmtId]

                                val (cellType, displayStr) = resolveCellValue(
                                    xmlType = curType,
                                    rawVal = curValue,
                                    inlineStr = inlineText,
                                    formula = curFormula,
                                    sharedStrings = sharedStrings,
                                    numFmtId = numFmtId,
                                    numFmtCode = numFmtCode
                                )

                                if (displayStr.isNotEmpty() || curFormula != null || bg != null) {
                                    maxRow = maxOf(maxRow, curRow)
                                    maxCol = maxOf(maxCol, curCol)
                                    val style = ExcelCellStyle(
                                        isBold = font?.bold ?: false,
                                        isItalic = font?.italic ?: false,
                                        fontSizeSp = font?.sizeSp ?: 11f,
                                        textColorArgb = font?.colorArgb ?: 0xFF111827L,
                                        backgroundColorArgb = bg,
                                        alignment = if (cellType == ExcelCellType.NUMBER && xf?.alignment == null) {
                                            ExcelAlignment.RIGHT
                                        } else {
                                            xf?.alignment ?: ExcelAlignment.LEFT
                                        },
                                        wrapText = xf?.wrapText ?: false,
                                        hasBorder = true,
                                        numberFormat = numFmtCode
                                    )
                                    cells[cellKey(curRow, curCol)] = ExcelCell(
                                        row = curRow,
                                        col = curCol,
                                        displayValue = displayStr,
                                        rawValue = curValue.ifEmpty { inlineText },
                                        formula = curFormula?.let { "=$it" },
                                        type = cellType,
                                        style = style
                                    )
                                }
                                inCell = false
                            }
                        }
                        "row" -> curRow++
                    }
                }
            }
            event = parser.next()
        }

        return ExcelSheetModel(
            name = sheetName,
            isHidden = isHidden,
            rowCount = (maxRow + 1).coerceAtLeast(1),
            colCount = (maxCol + 1).coerceAtLeast(1),
            cells = cells,
            mergedRanges = mergedRanges,
            columnWidthsDp = colWidths,
            rowHeightsDp = rowHeights,
            freezeRows = freezeRows,
            freezeCols = freezeCols
        )
    }

    private fun resolveCellValue(
        xmlType: String,
        rawVal: String,
        inlineStr: String,
        formula: String?,
        sharedStrings: List<String>,
        numFmtId: Int,
        numFmtCode: String?
    ): Pair<ExcelCellType, String> {
        val type = when {
            xmlType == "e" -> ExcelCellType.ERROR
            formula != null -> ExcelCellType.FORMULA
            xmlType == "s" || xmlType == "inlineStr" || xmlType == "str" -> ExcelCellType.STRING
            xmlType == "b" -> ExcelCellType.BOOLEAN
            rawVal.toDoubleOrNull() != null -> ExcelCellType.NUMBER
            else -> ExcelCellType.STRING
        }

        val display = when (xmlType) {
            "s" -> rawVal.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
            "inlineStr" -> inlineStr
            "str" -> rawVal
            "b" -> if (rawVal == "1" || rawVal.equals("true", ignoreCase = true)) "TRUE" else "FALSE"
            "e" -> rawVal.ifBlank { "#ERR!" }
            else -> {
                val num = rawVal.toDoubleOrNull()
                if (num != null) {
                    formatExcelNumber(num, numFmtId, numFmtCode)
                } else {
                    rawVal
                }
            }
        }
        return type to display
    }

    private fun formatExcelNumber(value: Double, numFmtId: Int, fmtCode: String?): String {
        val isDateFmt = numFmtId in 14..22 ||
            (fmtCode != null && (fmtCode.contains("yy", true) || fmtCode.contains("mm", true) || fmtCode.contains("dd", true)) && !fmtCode.contains("$"))
        if (isDateFmt && value > 1.0 && value < 100000.0) {
            return runCatching {
                val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
                    add(Calendar.DAY_OF_YEAR, value.toInt())
                }
                SimpleDateFormat("dd-MMM-yyyy", Locale.getDefault()).format(cal.time)
            }.getOrDefault(value.toString())
        }
        val isCurrency = fmtCode?.contains("$") == true || fmtCode?.contains("₹") == true || numFmtId in listOf(5, 6, 7, 8, 44)
        val isPercent = fmtCode?.contains("%") == true || numFmtId in listOf(9, 10)
        return when {
            isPercent -> "${DecimalFormat("#,##0.##").format(value * 100.0)}%"
            isCurrency -> DecimalFormat("#,##0.00").format(value)
            value % 1.0 == 0.0 -> DecimalFormat("#,##0").format(value.toLong())
            else -> DecimalFormat("#,##0.##").format(value)
        }
    }

    private fun newXmlParser(input: InputStream): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newPullParser().apply { setInput(input, "UTF-8") }
    }

    private fun XmlPullParser.localNameCompat(): String = (this.name ?: "").substringAfter(':')

    private fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) {
            if (getAttributeName(i).substringAfter(':') == localName) return getAttributeValue(i)
        }
        return null
    }

    private fun parseArgbColor(hex: String?): Long? {
        if (hex.isNullOrBlank()) return null
        val clean = hex.removePrefix("#")
        return when (clean.length) {
            6 -> runCatching { 0xFF000000L or clean.toLong(16) }.getOrNull()
            8 -> runCatching { clean.toLong(16) }.getOrNull()
            else -> null
        }
    }
}
