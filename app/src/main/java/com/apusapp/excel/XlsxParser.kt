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
 * Streaming OOXML (.xlsx) read-only parser using ZipFile + XmlPullParser.
 * Supports multiple worksheets, hidden sheets/rows/columns, sharedStrings,
 * rich styles/fills/fonts/borders, formulas + cached values, merged cells,
 * column widths, row heights, freeze/split panes, dates/numbers/currencies,
 * workbook metadata, embedded images, and embedded charts.
 */
object XlsxParser {

    private data class SheetMeta(val name: String, val rId: String, val isHidden: Boolean)

    private data class CoreMetadata(
        val title: String = "",
        val author: String = "",
        val createdAt: String = "",
        val modifiedAt: String = ""
    )

    private data class FontMeta(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val strikethrough: Boolean = false,
        val fontFamily: String? = null,
        val sizeSp: Float = 11f,
        val colorArgb: Long = 0xFF111827L
    )

    private data class XfMeta(
        val fontId: Int = 0,
        val fillId: Int = 0,
        val borderId: Int = 0,
        val numFmtId: Int = 0,
        val alignment: ExcelAlignment = ExcelAlignment.LEFT,
        val verticalAlignment: ExcelVerticalAlignment = ExcelVerticalAlignment.CENTER,
        val wrapText: Boolean = false,
        val textRotationDeg: Int = 0,
        val indentLevel: Int = 0
    )

    fun parse(file: File): Result<ExcelWorkbookModel> = runCatching {
        ZipFile(file).use { zip ->
            val coreMeta = parseCoreMetadata(zip)
            val sharedStrings = parseSharedStrings(zip)
            val rels = parseRels(zip, "xl/_rels/workbook.xml.rels")
            val sheetMetas = parseWorkbookSheets(zip)
            if (sheetMetas.isEmpty()) {
                throw IllegalArgumentException("Invalid XLSX: no worksheets found.")
            }

            val styles = parseStyles(zip)
            val sheets = mutableListOf<ExcelSheetModel>()

            for (meta in sheetMetas) {
                val target = rels[meta.rId] ?: continue
                val entryPath = resolveZipPath("xl/", target)
                val entry = zip.getEntry(entryPath) ?: continue
                val sheetFileName = entryPath.substringAfterLast('/')
                val sheetDir = entryPath.substringBeforeLast('/', "")
                val sheetRelsPath = if (sheetDir.isEmpty()) "_rels/$sheetFileName.rels" else "$sheetDir/_rels/$sheetFileName.rels"
                val sheetRels = parseRels(zip, sheetRelsPath)

                val sheet = zip.getInputStream(entry).use { input ->
                    parseWorksheet(
                        zip = zip,
                        input = input,
                        sheetName = meta.name,
                        isHidden = meta.isHidden,
                        sheetRels = sheetRels,
                        sheetDir = if (sheetDir.isEmpty()) "" else "$sheetDir/",
                        sharedStrings = sharedStrings,
                        styles = styles
                    )
                }
                sheets.add(sheet)
            }

            ExcelWorkbookModel(
                title = coreMeta.title.ifBlank { file.nameWithoutExtension },
                sheets = sheets,
                format = "XLSX",
                isReadOnlyLegacy = false,
                sourceFile = file,
                author = coreMeta.author,
                createdAt = coreMeta.createdAt,
                modifiedAt = coreMeta.modifiedAt
            )
        }
    }

    private fun parseCoreMetadata(zip: ZipFile): CoreMetadata {
        val entry = zip.getEntry("docProps/core.xml") ?: return CoreMetadata()
        var title = ""
        var author = ""
        var created = ""
        var modified = ""
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        when (parser.localNameCompat()) {
                            "title" -> title = parser.nextText().trim()
                            "creator" -> author = parser.nextText().trim()
                            "created" -> created = parser.nextText().trim()
                            "modified" -> modified = parser.nextText().trim()
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return CoreMetadata(title, author, created, modified)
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

    private fun parseRels(zip: ZipFile, relsPath: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val entry = zip.getEntry(relsPath) ?: return map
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
                    list.add(
                        SheetMeta(
                            name = name,
                            rId = rId,
                            isHidden = state.equals("hidden", ignoreCase = true) || state.equals("veryHidden", ignoreCase = true)
                        )
                    )
                }
                event = parser.next()
            }
        }
        return list
    }

    private data class StylesBundle(
        val fonts: List<FontMeta>,
        val fills: List<Long?>,
        val borders: List<ExcelCellBorders?>,
        val xfs: List<XfMeta>,
        val customNumFmts: Map<Int, String>
    )

    private fun parseStyles(zip: ZipFile): StylesBundle {
        val entry = zip.getEntry("xl/styles.xml")
            ?: return StylesBundle(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())
        val fonts = mutableListOf<FontMeta>()
        val fills = mutableListOf<Long?>()
        val borders = mutableListOf<ExcelCellBorders?>()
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
                var curUnderline = false
                var curStrike = false
                var curFontFamily: String? = null
                var curSize = 11f
                var curColor = 0xFF111827L

                var inFill = false
                var curFillColor: Long? = null

                var inBorder = false
                var activeBorderSide = ""
                var bTop: ExcelCellBorder? = null
                var bBot: ExcelCellBorder? = null
                var bLeft: ExcelCellBorder? = null
                var bRight: ExcelCellBorder? = null

                var inXf = false
                var xfFont = 0
                var xfFill = 0
                var xfBorder = 0
                var xfNumFmt = 0
                var xfAlign = ExcelAlignment.LEFT
                var xfVAlign = ExcelVerticalAlignment.CENTER
                var xfWrap = false
                var xfRotation = 0
                var xfIndent = 0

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
                                "borders" -> section = "borders"
                                "cellXfs" -> section = "cellXfs"
                                "font" -> if (section == "fonts") {
                                    inFont = true
                                    curBold = false
                                    curItalic = false
                                    curUnderline = false
                                    curStrike = false
                                    curFontFamily = null
                                    curSize = 11f
                                    curColor = 0xFF111827L
                                }
                                "b" -> if (inFont) curBold = parser.attr("val") != "0"
                                "i" -> if (inFont) curItalic = parser.attr("val") != "0"
                                "u" -> if (inFont) curUnderline = parser.attr("val") != "none"
                                "strike" -> if (inFont) curStrike = parser.attr("val") != "0"
                                "name" -> if (inFont) curFontFamily = parser.attr("val")
                                "sz" -> if (inFont) parser.attr("val")?.toFloatOrNull()?.let { curSize = it.coerceIn(8f, 28f) }
                                "color" -> {
                                    if (inFont) {
                                        parseArgbColor(parser.attr("rgb"))?.let { curColor = it }
                                    } else if (inBorder && activeBorderSide.isNotEmpty()) {
                                        val bCol = parseArgbColor(parser.attr("rgb"))
                                        if (bCol != null) {
                                            when (activeBorderSide) {
                                                "top" -> bTop = bTop?.copy(colorArgb = bCol)
                                                "bottom" -> bBot = bBot?.copy(colorArgb = bCol)
                                                "left" -> bLeft = bLeft?.copy(colorArgb = bCol)
                                                "right" -> bRight = bRight?.copy(colorArgb = bCol)
                                            }
                                        }
                                    }
                                }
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
                                "border" -> if (section == "borders") {
                                    inBorder = true
                                    activeBorderSide = ""
                                    bTop = null
                                    bBot = null
                                    bLeft = null
                                    bRight = null
                                }
                                "top", "bottom", "left", "right" -> if (inBorder) {
                                    val side = parser.localNameCompat()
                                    activeBorderSide = side
                                    val style = parser.attr("style")
                                    if (!style.isNullOrBlank() && style != "none") {
                                        val b = ExcelCellBorder(style = style)
                                        when (side) {
                                            "top" -> bTop = b
                                            "bottom" -> bBot = b
                                            "left" -> bLeft = b
                                            "right" -> bRight = b
                                        }
                                    }
                                }
                                "xf" -> if (section == "cellXfs") {
                                    inXf = true
                                    xfFont = parser.attr("fontId")?.toIntOrNull() ?: 0
                                    xfFill = parser.attr("fillId")?.toIntOrNull() ?: 0
                                    xfBorder = parser.attr("borderId")?.toIntOrNull() ?: 0
                                    xfNumFmt = parser.attr("numFmtId")?.toIntOrNull() ?: 0
                                    xfAlign = ExcelAlignment.LEFT
                                    xfVAlign = ExcelVerticalAlignment.CENTER
                                    xfWrap = false
                                    xfRotation = 0
                                    xfIndent = 0
                                }
                                "alignment" -> if (inXf) {
                                    xfAlign = when (parser.attr("horizontal")?.lowercase()) {
                                        "center", "centercontinuous" -> ExcelAlignment.CENTER
                                        "right" -> ExcelAlignment.RIGHT
                                        else -> ExcelAlignment.LEFT
                                    }
                                    xfVAlign = when (parser.attr("vertical")?.lowercase()) {
                                        "top" -> ExcelVerticalAlignment.TOP
                                        "bottom" -> ExcelVerticalAlignment.BOTTOM
                                        else -> ExcelVerticalAlignment.CENTER
                                    }
                                    xfWrap = parser.attr("wrapText") == "1" || parser.attr("wrapText") == "true"
                                    xfRotation = parser.attr("textRotation")?.toIntOrNull() ?: 0
                                    xfIndent = (parser.attr("indent")?.toIntOrNull() ?: 0).coerceIn(0, 8)
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "font" -> if (inFont) {
                                    fonts.add(FontMeta(curBold, curItalic, curUnderline, curStrike, curFontFamily, curSize, curColor))
                                    inFont = false
                                }
                                "fill" -> if (inFill) {
                                    fills.add(curFillColor)
                                    inFill = false
                                }
                                "top", "bottom", "left", "right" -> if (inBorder) {
                                    activeBorderSide = ""
                                }
                                "border" -> if (inBorder) {
                                    val any = bTop != null || bBot != null || bLeft != null || bRight != null
                                    borders.add(if (any) ExcelCellBorders(bTop, bBot, bLeft, bRight) else null)
                                    inBorder = false
                                }
                                "xf" -> if (inXf) {
                                    xfs.add(XfMeta(xfFont, xfFill, xfBorder, xfNumFmt, xfAlign, xfVAlign, xfWrap, xfRotation, xfIndent))
                                    inXf = false
                                }
                                "fonts", "fills", "borders", "cellXfs" -> section = ""
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return StylesBundle(fonts, fills, borders, xfs, customFmts)
    }

    private fun parseWorksheet(
        zip: ZipFile,
        input: InputStream,
        sheetName: String,
        isHidden: Boolean,
        sheetRels: Map<String, String>,
        sheetDir: String,
        sharedStrings: List<String>,
        styles: StylesBundle
    ): ExcelSheetModel {
        val cells = HashMap<Long, ExcelCell>()
        val mergedRanges = mutableListOf<ExcelMergedRange>()
        val colWidths = mutableMapOf<Int, Float>()
        val rowHeights = mutableMapOf<Int, Float>()
        val hiddenRows = mutableSetOf<Int>()
        val hiddenCols = mutableSetOf<Int>()
        val embeddedImages = mutableListOf<ExcelEmbeddedImage>()
        val charts = mutableListOf<ExcelChartModel>()
        var freezeRows = 0
        var freezeCols = 0
        var showGridlines = true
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
                        "sheetView" -> {
                            parser.attr("showGridLines")?.let { v ->
                                showGridlines = v != "0" && !v.equals("false", ignoreCase = true)
                            }
                        }
                        "pane" -> {
                            val state = parser.attr("state")
                            if (state == "frozen" || state == "split") {
                                freezeCols = (parser.attr("xSplit")?.toFloatOrNull()?.toInt() ?: 0).coerceAtLeast(0)
                                freezeRows = (parser.attr("ySplit")?.toFloatOrNull()?.toInt() ?: 0).coerceAtLeast(0)
                            }
                        }
                        "col" -> {
                            val minC = (parser.attr("min")?.toIntOrNull()?.minus(1) ?: 0).coerceAtLeast(0)
                            val maxC = (parser.attr("max")?.toIntOrNull()?.minus(1) ?: minC).coerceAtMost(minC + 512)
                            val isColHidden = parser.attr("hidden") == "1" || parser.attr("hidden").equals("true", ignoreCase = true)
                            val w = parser.attr("width")?.toFloatOrNull()
                            for (c in minC..maxC) {
                                if (isColHidden) hiddenCols.add(c)
                                if (w != null && w > 0f) {
                                    colWidths[c] = (w * 8.5f).coerceIn(44f, 300f)
                                }
                            }
                        }
                        "row" -> {
                            val rIdx = parser.attr("r")?.toIntOrNull()?.minus(1)
                            if (rIdx != null && rIdx >= 0) curRow = rIdx
                            if (parser.attr("hidden") == "1" || parser.attr("hidden").equals("true", ignoreCase = true)) {
                                hiddenRows.add(curRow)
                            }
                            parser.attr("ht")?.toFloatOrNull()?.let { ht ->
                                rowHeights[curRow] = (ht * 1.4f).coerceIn(24f, 160f)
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
                                    val fr = minOf(start.first, end.first)
                                    val lr = maxOf(start.first, end.first)
                                    val fc = minOf(start.second, end.second)
                                    val lc = maxOf(start.second, end.second)
                                    maxRow = maxOf(maxRow, lr)
                                    maxCol = maxOf(maxCol, lc)
                                    mergedRanges.add(ExcelMergedRange(fr, lr, fc, lc))
                                }
                            }
                        }
                        "drawing" -> {
                            val drId = parser.attr("id")
                            val drTarget = drId?.let { sheetRels[it] }
                            if (drTarget != null) {
                                val drawingPath = resolveZipPath(sheetDir, drTarget)
                                parseDrawingPart(zip, drawingPath, embeddedImages, charts)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "c" -> {
                            if (inCell) {
                                val xf = styles.xfs.getOrNull(curStyleIdx)
                                val font = xf?.let { styles.fonts.getOrNull(it.fontId) }
                                val bg = xf?.let { styles.fills.getOrNull(it.fillId) }
                                val cellBorders = xf?.let { styles.borders.getOrNull(it.borderId) }
                                val numFmtId = xf?.numFmtId ?: 0
                                val numFmtCode = styles.customNumFmts[numFmtId]

                                val (cellType, displayStr) = resolveCellValue(
                                    xmlType = curType,
                                    rawVal = curValue,
                                    inlineStr = inlineText,
                                    formula = curFormula,
                                    sharedStrings = sharedStrings,
                                    numFmtId = numFmtId,
                                    numFmtCode = numFmtCode
                                )

                                if (displayStr.isNotEmpty() || curFormula != null || bg != null || cellBorders != null) {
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
                                        numberFormat = numFmtCode,
                                        isUnderline = font?.underline ?: false,
                                        isStrikethrough = font?.strikethrough ?: false,
                                        fontFamily = font?.fontFamily,
                                        verticalAlignment = xf?.verticalAlignment ?: ExcelVerticalAlignment.CENTER,
                                        textRotationDeg = xf?.textRotationDeg ?: 0,
                                        indentLevel = xf?.indentLevel ?: 0,
                                        borders = cellBorders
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
            freezeCols = freezeCols,
            embeddedImages = embeddedImages,
            hiddenRows = hiddenRows,
            hiddenCols = hiddenCols,
            showGridlines = showGridlines,
            charts = charts
        )
    }

    private fun parseDrawingPart(
        zip: ZipFile,
        drawingPath: String,
        outImages: MutableList<ExcelEmbeddedImage>,
        outCharts: MutableList<ExcelChartModel>
    ) {
        val drawingEntry = zip.getEntry(drawingPath) ?: return
        val drName = drawingPath.substringAfterLast('/')
        val drDir = drawingPath.substringBeforeLast('/', "")
        val drRelsPath = if (drDir.isEmpty()) "_rels/$drName.rels" else "$drDir/_rels/$drName.rels"
        val drRels = parseRels(zip, drRelsPath)
        val drBaseDir = if (drDir.isEmpty()) "" else "$drDir/"

        runCatching {
            zip.getInputStream(drawingEntry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var anchorCol = 0
                var anchorRow = 0
                var inFrom = false
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "from" -> inFrom = true
                                "col" -> if (inFrom) anchorCol = parser.nextText().toIntOrNull() ?: 0
                                "row" -> if (inFrom) anchorRow = parser.nextText().toIntOrNull() ?: 0
                                "blip" -> {
                                    val rId = parser.attr("embed") ?: parser.attr("link")
                                    val target = rId?.let { drRels[it] }
                                    if (target != null) {
                                        val mediaPath = resolveZipPath(drBaseDir, target)
                                        zip.getEntry(mediaPath)?.let { mEntry ->
                                            val bytes = zip.getInputStream(mEntry).use { it.readBytes() }
                                            if (bytes.isNotEmpty()) {
                                                outImages.add(
                                                    ExcelEmbeddedImage(
                                                        imageBytes = bytes,
                                                        extension = mediaPath.substringAfterLast('.', "png"),
                                                        name = mediaPath.substringAfterLast('/'),
                                                        row = anchorRow,
                                                        col = anchorCol
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                                "chart" -> {
                                    val rId = parser.attr("id")
                                    val target = rId?.let { drRels[it] }
                                    if (target != null) {
                                        val chartPath = resolveZipPath(drBaseDir, target)
                                        parseExcelChart(zip, chartPath)?.let { outCharts.add(it) }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (parser.localNameCompat() == "from") inFrom = false
                        }
                    }
                    event = parser.next()
                }
            }
        }
    }

    private fun parseExcelChart(zip: ZipFile, chartPath: String): ExcelChartModel? {
        val entry = zip.getEntry(chartPath) ?: return null
        val defaultPalette = listOf(0xFF2563EBL, 0xFF16A34AL, 0xFFEA580CL, 0xFF9333EAL, 0xFF0891B2L, 0xFFDC2626L)
        var title = ""
        var chartType = ExcelChartType.COLUMN
        var showLegend = false
        var showDataLabels = false
        val seriesList = mutableListOf<ExcelChartSeries>()
        var categories = emptyList<String>()

        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var inTitle = false
                var inSer = false
                var inTx = false
                var inCat = false
                var inVal = false
                var inValPt = false
                var inCatPt = false
                var curSerName = ""
                val curSerVals = mutableListOf<Double>()
                val curCats = mutableListOf<String>()

                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "barChart", "bar3DChart" -> chartType = ExcelChartType.COLUMN
                                "lineChart", "line3DChart" -> chartType = ExcelChartType.LINE
                                "areaChart", "area3DChart" -> chartType = ExcelChartType.AREA
                                "pieChart", "pie3DChart" -> chartType = ExcelChartType.PIE
                                "doughnutChart" -> chartType = ExcelChartType.DOUGHNUT
                                "scatterChart" -> chartType = ExcelChartType.SCATTER
                                "barDir" -> if (parser.attr("val") == "bar") chartType = ExcelChartType.BAR
                                "legend" -> showLegend = true
                                "dLbls" -> showDataLabels = true
                                "title" -> if (!inSer) inTitle = true
                                "ser" -> {
                                    inSer = true
                                    curSerName = ""
                                    curSerVals.clear()
                                    curCats.clear()
                                }
                                "tx" -> if (inSer) inTx = true
                                "cat", "xVal" -> if (inSer) inCat = true
                                "val", "yVal" -> if (inSer) inVal = true
                                "pt" -> {
                                    if (inCat) inCatPt = true
                                    if (inVal) inValPt = true
                                }
                                "t" -> if (inTitle && !inSer) title += parser.nextText()
                                "v" -> {
                                    val txt = parser.nextText()
                                    when {
                                        inTx -> curSerName = txt
                                        inCatPt -> curCats.add(txt)
                                        inValPt -> txt.toDoubleOrNull()?.let { curSerVals.add(it) }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "title" -> inTitle = false
                                "tx" -> inTx = false
                                "cat", "xVal" -> {
                                    if (inCat && categories.isEmpty() && curCats.isNotEmpty()) {
                                        categories = curCats.toList()
                                    }
                                    inCat = false
                                }
                                "val", "yVal" -> inVal = false
                                "pt" -> {
                                    inCatPt = false
                                    inValPt = false
                                }
                                "ser" -> {
                                    if (inSer && curSerVals.isNotEmpty()) {
                                        val idx = seriesList.size
                                        seriesList.add(
                                            ExcelChartSeries(
                                                name = curSerName.ifBlank { "Series ${idx + 1}" },
                                                values = curSerVals.toList(),
                                                colorArgb = defaultPalette[idx % defaultPalette.size]
                                            )
                                        )
                                    }
                                    inSer = false
                                }
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        if (seriesList.isEmpty()) return null
        return ExcelChartModel(
            title = title.trim(),
            type = chartType,
            categories = categories,
            series = seriesList,
            showLegend = showLegend,
            showDataLabels = showDataLabels
        )
    }

    private fun resolveZipPath(baseDir: String, target: String): String {
        val raw = if (target.startsWith("/")) target.drop(1) else "$baseDir$target"
        val segments = mutableListOf<String>()
        raw.split('/').forEach { seg ->
            when (seg) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                else -> segments.add(seg)
            }
        }
        return segments.joinToString("/")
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
        val finalDisplay = if (display.isEmpty() && formula != null) "=$formula" else display
        return type to finalDisplay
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
        val currencyPrefix = when {
            fmtCode?.contains("₹") == true -> "₹"
            fmtCode?.contains("€") == true -> "€"
            fmtCode?.contains("£") == true -> "£"
            fmtCode?.contains("$") == true || numFmtId in listOf(5, 6, 7, 8, 44) -> "$"
            else -> null
        }
        val isPercent = fmtCode?.contains("%") == true || numFmtId in listOf(9, 10)
        return when {
            isPercent -> "${DecimalFormat("#,##0.##").format(value * 100.0)}%"
            currencyPrefix != null -> "$currencyPrefix${DecimalFormat("#,##0.00").format(value)}"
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
