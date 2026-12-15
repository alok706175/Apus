package com.apusapp.word

import android.graphics.BitmapFactory
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Native Android OOXML (.docx) parser using ZipFile + XmlPullParser.
 * Extracts paragraphs, headings, runs (bold/italic/underline/strike/size/color/font),
 * lists, tables, embedded images, page breaks, headers/footers, and page geometry.
 */
object DocxParser {

    private data class StyleDefaults(
        val headingLevel: Int = 0,
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val fontSizeSp: Float? = null,
        val fontFamily: String? = null,
        val fontName: String? = null,
        val colorArgb: Long? = null,
        val alignment: WordAlignment? = null,
        val spaceBeforePt: Float? = null,
        val spaceAfterPt: Float? = null,
        val lineSpacingMultiplier: Float? = null
    )

    private data class DocStyleBundle(
        val docDefaults: StyleDefaults,
        val styles: Map<String, StyleDefaults>,
        val tableStyles: Map<String, WordTableStyle> = emptyMap()
    )

    fun parse(file: File, cacheDir: File? = null): Result<WordDocumentModel> = runCatching {
        ZipFile(file).use { zip ->
            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IllegalArgumentException("Invalid DOCX: missing word/document.xml")

            val fontCacheDir = cacheDir ?: file.parentFile ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp")
            val embeddedFontRegistry = WordEmbeddedFontLoader.loadFromZip(zip, fontCacheDir)
            try {

            val rels = parseRelationships(zip, "word/_rels/document.xml.rels")
            val theme = parseTheme(zip)
            val styleBundle = parseStyles(zip, theme)
            val styles = styleBundle.styles
            val docDefaults = styleBundle.docDefaults
            val tableStyles = styleBundle.tableStyles
            val numberingTypes = parseNumbering(zip)
            val headerContent = parseHeaderFooterRich(zip, "word/header", styles, docDefaults, numberingTypes, theme, tableStyles)
            val footerContent = parseHeaderFooterRich(zip, "word/footer", styles, docDefaults, numberingTypes, theme, tableStyles)
            val headerText = headerContent.paragraphs.joinToString("\n") { it.plainText() }.trim()
            val footerText = footerContent.paragraphs.joinToString("\n") { it.plainText() }.trim()
            val watermarkText = parseWatermarkFromHeaders(zip)
            val (docAuthor, docSubject) = parseCoreProperties(zip)
            val evenAndOddHeaders = parseEvenAndOddHeaders(zip)

            var firstSectionProps: WordSectionProperties? = null
            var finalSectionProps: WordSectionProperties? = null
            var pageWidthPt = 595f
            var pageHeightPt = 842f
            var marginLeftPt = 54f
            var marginRightPt = 54f
            var marginTopPt = 54f
            var marginBottomPt = 54f
            var pageBorderColorArgb: Long? = null
            var columnCount = 1

            val blocks = mutableListOf<WordBlock>()
            val blockOrigins = mutableMapOf<Long, DocxBlockOrigin>()
            val pendingBodyBookmarks = mutableListOf<WordBookmark>()
            val docXmlBytes = zip.getInputStream(docEntry).use { it.readBytes() }

            java.io.ByteArrayInputStream(docXmlBytes).use { input ->
                val parser = newXmlParser(input)
                var xmlDepth = 0
                var bodyChildIndex = 0
                var currentBodyChildIdx = -1
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            val isDirectBodyChild = (xmlDepth == 2)
                            if (isDirectBodyChild) {
                                currentBodyChildIdx = bodyChildIndex++
                            }
                            val tag = parser.localNameCompat()
                            when (tag) {
                                "p" -> {
                                    val parsed = parseParagraph(parser, zip, rels, styles, docDefaults, numberingTypes, theme)
                                    val idx = currentBodyChildIdx
                                    if (parsed.hasPageBreak) {
                                        WordBlock.PageBreak().also {
                                            blocks.add(it)
                                            if (idx >= 0) blockOrigins[it.id] = DocxBlockOrigin(idx)
                                        }
                                    }
                                    parsed.images.filter { it.positionType == WordImagePositionType.FLOATING }.forEach {
                                        blocks.add(it)
                                        if (idx >= 0) blockOrigins[it.id] = DocxBlockOrigin(idx)
                                    }
                                    parsed.advancedBlocks.filter { isFloatingBlock(it) }.forEach {
                                        blocks.add(it)
                                        if (idx >= 0) blockOrigins[it.id] = DocxBlockOrigin(idx)
                                    }
                                    if (parsed.paragraph.runs.any { it.text.isNotEmpty() } || parsed.paragraph.headingLevel > 0 || parsed.paragraph.bookmarks.isNotEmpty() || pendingBodyBookmarks.isNotEmpty()) {
                                        val finalPara = if (pendingBodyBookmarks.isNotEmpty()) {
                                            val merged = parsed.paragraph.copy(bookmarks = pendingBodyBookmarks + parsed.paragraph.bookmarks)
                                            pendingBodyBookmarks.clear()
                                            merged
                                        } else parsed.paragraph
                                        blocks.add(finalPara)
                                        if (idx >= 0) blockOrigins[finalPara.id] = DocxBlockOrigin(idx, finalPara)
                                    }
                                    parsed.images.filter { it.positionType != WordImagePositionType.FLOATING }.forEach {
                                        blocks.add(it)
                                        if (idx >= 0) blockOrigins[it.id] = DocxBlockOrigin(idx)
                                    }
                                    parsed.advancedBlocks.filter { !isFloatingBlock(it) }.forEach {
                                        blocks.add(it)
                                        if (idx >= 0) blockOrigins[it.id] = DocxBlockOrigin(idx)
                                    }
                                    parsed.extraParagraphs.forEach {
                                        blocks.add(it)
                                        if (idx >= 0) blockOrigins[it.id] = DocxBlockOrigin(idx, it)
                                    }
                                    parsed.sectionProperties?.let { sp ->
                                        if (firstSectionProps == null) firstSectionProps = sp
                                        WordBlock.SectionBreak(sectionProperties = sp).also {
                                            blocks.add(it)
                                            if (idx >= 0) blockOrigins[it.id] = DocxBlockOrigin(idx)
                                        }
                                    }
                                }
                                "tbl" -> {
                                    var tbl = parseTable(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                                    if (pendingBodyBookmarks.isNotEmpty() && tbl.rows.isNotEmpty()) {
                                        val firstRow = tbl.rows.first()
                                        if (firstRow.cells.isNotEmpty()) {
                                            val firstCell = firstRow.cells.first()
                                            val updatedParas = if (firstCell.paragraphs.isNotEmpty()) {
                                                val p0 = firstCell.paragraphs.first()
                                                listOf(p0.copy(bookmarks = pendingBodyBookmarks + p0.bookmarks)) + firstCell.paragraphs.drop(1)
                                            } else {
                                                listOf(WordBlock.Paragraph(bookmarks = pendingBodyBookmarks.toList()))
                                            }
                                            val updatedCells = listOf(firstCell.copy(paragraphs = updatedParas)) + firstRow.cells.drop(1)
                                            val updatedRows = listOf(firstRow.copy(cells = updatedCells)) + tbl.rows.drop(1)
                                            tbl = tbl.copy(rows = updatedRows)
                                            pendingBodyBookmarks.clear()
                                        }
                                    }
                                    blocks.add(tbl)
                                    if (currentBodyChildIdx >= 0) blockOrigins[tbl.id] = DocxBlockOrigin(currentBodyChildIdx)
                                }
                                "oMathPara" -> {
                                    val (eqs, jc) = WordOmmlParser.parseOMathPara(parser)
                                    eqs.forEach { eq ->
                                        val mb = WordBlock.MathBlock(omml = eq, alignment = jc ?: WordAlignment.CENTER)
                                        blocks.add(mb)
                                        if (currentBodyChildIdx >= 0) blockOrigins[mb.id] = DocxBlockOrigin(currentBodyChildIdx)
                                    }
                                }
                                "oMath" -> {
                                    val eq = WordOmmlParser.parseOMath(parser)
                                    val mb = WordBlock.MathBlock(omml = eq, alignment = WordAlignment.CENTER)
                                    blocks.add(mb)
                                    if (currentBodyChildIdx >= 0) blockOrigins[mb.id] = DocxBlockOrigin(currentBodyChildIdx)
                                }
                                "sectPr" -> {
                                    val sect = parseSectionProperties(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                                    finalSectionProps = sect
                                    val primary = firstSectionProps ?: sect
                                    pageWidthPt = primary.pageWidthPt
                                    pageHeightPt = primary.pageHeightPt
                                    marginLeftPt = primary.marginLeftPt
                                    marginRightPt = primary.marginRightPt
                                    marginTopPt = primary.marginTopPt
                                    marginBottomPt = primary.marginBottomPt
                                    pageBorderColorArgb = primary.pageBorderColorArgb
                                    columnCount = primary.columnCount
                                }
                                "bookmarkStart" -> {
                                    val bmId = parser.attr("id").orEmpty()
                                    val bmName = parser.attr("name")?.trim().orEmpty()
                                    if (bmName.isNotEmpty()) {
                                        pendingBodyBookmarks.add(WordBookmark(bmId, bmName, 0, 0))
                                    }
                                    xmlDepth++
                                }
                                else -> {
                                    xmlDepth++
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            xmlDepth--
                        }
                    }
                    event = parser.next()
                }
            }

            // Append footnotes and endnotes if present
            val footnotes = parseNotes(zip, "word/footnotes.xml", "footnote")
            val endnotes = parseNotes(zip, "word/endnotes.xml", "endnote")
            if (footnotes.isNotEmpty()) {
                blocks.add(
                    WordBlock.Paragraph(
                        runs = listOf(WordTextRun(text = "Footnotes", isBold = true, fontSizeSp = 11f, colorArgb = 0xFF4B5563L)),
                        spaceBeforePt = 12f,
                        spaceAfterPt = 4f
                    )
                )
                blocks.addAll(footnotes)
            }
            if (endnotes.isNotEmpty()) {
                blocks.add(
                    WordBlock.Paragraph(
                        runs = listOf(WordTextRun(text = "Endnotes", isBold = true, fontSizeSp = 11f, colorArgb = 0xFF4B5563L)),
                        spaceBeforePt = 12f,
                        spaceAfterPt = 4f
                    )
                )
                blocks.addAll(endnotes)
            }

            WordDocumentModel(
                title = file.nameWithoutExtension,
                blocks = blocks,
                headerText = headerText,
                footerText = footerText,
                pageWidthPt = pageWidthPt,
                pageHeightPt = pageHeightPt,
                marginLeftPt = marginLeftPt,
                marginRightPt = marginRightPt,
                marginTopPt = marginTopPt,
                marginBottomPt = marginBottomPt,
                isLegacyDoc = false,
                sourceFile = file,
                author = docAuthor,
                subject = docSubject,
                pageBorderColorArgb = pageBorderColorArgb,
                watermarkText = watermarkText,
                columnCount = columnCount,
                headerContent = headerContent,
                footerContent = footerContent,
                themeInfo = theme,
                finalSectionProperties = finalSectionProps,
                embeddedFontRegistry = embeddedFontRegistry,
                docxSnapshot = DocxSourceSnapshot(docXmlBytes, blockOrigins),
                evenAndOddHeaders = evenAndOddHeaders,
                tableStyles = styleBundle.tableStyles
            )
            } catch (t: Throwable) {
                embeddedFontRegistry?.release()
                throw t
            }
        }
    }

    private fun parseRelationships(zip: ZipFile, relsPath: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val entry = zip.getEntry(relsPath) ?: return map
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "Relationship") {
                        val id = parser.getAttributeValue(null, "Id")
                        val target = parser.getAttributeValue(null, "Target")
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

    private fun parseTheme(zip: ZipFile): WordThemeInfo {
        val entry = zip.getEntry("word/theme/theme1.xml") ?: return WordThemeInfo()
        val colors = mutableMapOf<String, Long>()
        var majorFont = ""
        var minorFont = ""
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var curColorKey: String? = null
                var inMajorFont = false
                var inMinorFont = false
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (val tag = parser.localNameCompat()) {
                                "dk1", "lt1", "dk2", "lt2",
                                "accent1", "accent2", "accent3", "accent4", "accent5", "accent6",
                                "hlink", "folHlink" -> curColorKey = tag
                                "srgbClr" -> {
                                    if (curColorKey != null) {
                                        parseHexColor(parser.attr("val"))?.let { colors[curColorKey!!] = it }
                                    }
                                }
                                "sysClr" -> {
                                    if (curColorKey != null) {
                                        parseHexColor(parser.attr("lastClr") ?: parser.attr("val"))?.let { colors[curColorKey!!] = it }
                                    }
                                }
                                "majorFont" -> inMajorFont = true
                                "minorFont" -> inMinorFont = true
                                "latin" -> {
                                    val tf = parser.attr("typeface")?.trim().orEmpty()
                                    if (tf.isNotEmpty() && !tf.startsWith("+")) {
                                        if (inMajorFont && majorFont.isEmpty()) majorFont = tf
                                        if (inMinorFont && minorFont.isEmpty()) minorFont = tf
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "dk1", "lt1", "dk2", "lt2",
                                "accent1", "accent2", "accent3", "accent4", "accent5", "accent6",
                                "hlink", "folHlink" -> curColorKey = null
                                "majorFont" -> inMajorFont = false
                                "minorFont" -> inMinorFont = false
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return WordThemeInfo(majorFont = majorFont, minorFont = minorFont, colors = colors)
    }

    private fun parseTableBorderEdge(parser: XmlPullParser, theme: WordThemeInfo): WordCellBorder {
        val bStyle = parseBorderStyle(parser.attr("val"))
        if (bStyle == WordBorderStyle.NONE) {
            return WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
        }
        val bColor = parseHexColor(parser.attr("color")) ?: resolveColorFromAttributes(parser, theme, isFill = false)
        val bWidth = parser.attr("sz")?.toFloatOrNull()?.let { (it / 8f).coerceIn(0.25f, 4f) }
        return WordCellBorder(
            colorArgb = bColor ?: 0xFFD1D5DBL,
            widthPt = bWidth ?: 0.75f,
            style = bStyle
        )
    }

    private fun mergeCellBorders(base: WordCellBorders?, override: WordCellBorders?): WordCellBorders? {
        if (base == null) return override
        if (override == null) return base
        return WordCellBorders(
            top = override.top ?: base.top,
            bottom = override.bottom ?: base.bottom,
            left = override.left ?: base.left,
            right = override.right ?: base.right
        )
    }

    private fun mergeTableBorderSet(base: WordTableBorderSet?, override: WordTableBorderSet?): WordTableBorderSet? {
        if (base == null) return override
        if (override == null) return base
        return WordTableBorderSet(
            top = override.top ?: base.top,
            bottom = override.bottom ?: base.bottom,
            left = override.left ?: base.left,
            right = override.right ?: base.right,
            insideH = override.insideH ?: base.insideH,
            insideV = override.insideV ?: base.insideV
        )
    }

    private fun mergeConditional(base: WordTableStyleConditional?, override: WordTableStyleConditional?): WordTableStyleConditional? {
        if (base == null) return override
        if (override == null) return base
        return WordTableStyleConditional(
            borders = mergeCellBorders(base.borders, override.borders),
            tableBorders = mergeTableBorderSet(base.tableBorders, override.tableBorders),
            shadingArgb = override.shadingArgb ?: base.shadingArgb
        )
    }

    private fun resolveTableStyle(styleId: String?, tableStyles: Map<String, WordTableStyle>): WordTableStyle? {
        if (styleId.isNullOrBlank()) return null
        val chain = mutableListOf<WordTableStyle>()
        val visited = mutableSetOf<String>()
        var curId: String? = styleId
        while (curId != null && visited.add(curId) && chain.size < 16) {
            val def = tableStyles[curId] ?: break
            chain.add(def)
            curId = def.basedOnId
        }
        if (chain.isEmpty()) return null
        var mergedOuter: WordCellBorders? = null
        var mergedInsideH: WordCellBorder? = null
        var mergedInsideV: WordCellBorder? = null
        var mergedFirstRow: WordTableStyleConditional? = null
        var mergedLastRow: WordTableStyleConditional? = null
        var mergedFirstCol: WordTableStyleConditional? = null
        var mergedLastCol: WordTableStyleConditional? = null
        var mergedBand1Horz: WordTableStyleConditional? = null
        var mergedBand2Horz: WordTableStyleConditional? = null
        var mergedBand1Vert: WordTableStyleConditional? = null
        var mergedBand2Vert: WordTableStyleConditional? = null
        var mergedNwCell: WordTableStyleConditional? = null
        var mergedNeCell: WordTableStyleConditional? = null
        var mergedSwCell: WordTableStyleConditional? = null
        var mergedSeCell: WordTableStyleConditional? = null
        var mergedRowBandSize: Int? = null
        var mergedColBandSize: Int? = null
        for (def in chain.asReversed()) {
            mergedOuter = mergeCellBorders(mergedOuter, def.outerBorders)
            if (def.insideHBorder != null) mergedInsideH = def.insideHBorder
            if (def.insideVBorder != null) mergedInsideV = def.insideVBorder
            mergedFirstRow = mergeConditional(mergedFirstRow, def.firstRow)
            mergedLastRow = mergeConditional(mergedLastRow, def.lastRow)
            mergedFirstCol = mergeConditional(mergedFirstCol, def.firstCol)
            mergedLastCol = mergeConditional(mergedLastCol, def.lastCol)
            mergedBand1Horz = mergeConditional(mergedBand1Horz, def.band1Horz)
            mergedBand2Horz = mergeConditional(mergedBand2Horz, def.band2Horz)
            mergedBand1Vert = mergeConditional(mergedBand1Vert, def.band1Vert)
            mergedBand2Vert = mergeConditional(mergedBand2Vert, def.band2Vert)
            mergedNwCell = mergeConditional(mergedNwCell, def.nwCell)
            mergedNeCell = mergeConditional(mergedNeCell, def.neCell)
            mergedSwCell = mergeConditional(mergedSwCell, def.swCell)
            mergedSeCell = mergeConditional(mergedSeCell, def.seCell)
            if (def.rowBandSize != null) mergedRowBandSize = def.rowBandSize
            if (def.colBandSize != null) mergedColBandSize = def.colBandSize
        }
        return WordTableStyle(
            styleId = styleId,
            name = chain.first().name,
            basedOnId = chain.first().basedOnId,
            outerBorders = mergedOuter,
            insideHBorder = mergedInsideH,
            insideVBorder = mergedInsideV,
            firstRow = mergedFirstRow,
            lastRow = mergedLastRow,
            firstCol = mergedFirstCol,
            lastCol = mergedLastCol,
            band1Horz = mergedBand1Horz,
            band2Horz = mergedBand2Horz,
            band1Vert = mergedBand1Vert,
            band2Vert = mergedBand2Vert,
            nwCell = mergedNwCell,
            neCell = mergedNeCell,
            swCell = mergedSwCell,
            seCell = mergedSeCell,
            rowBandSize = mergedRowBandSize,
            colBandSize = mergedColBandSize
        )
    }

    private fun parseStyles(zip: ZipFile, theme: WordThemeInfo): DocStyleBundle {
        val map = mutableMapOf<String, StyleDefaults>()
        val tableStyles = mutableMapOf<String, WordTableStyle>()
        var docDefaults = StyleDefaults()
        val entry = zip.getEntry("word/styles.xml") ?: return DocStyleBundle(docDefaults, map, tableStyles)
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var inDocDefaults = false
                var curStyleId: String? = null
                var curStyleType: String? = null
                var curStyleName: String? = null
                var curBasedOnId: String? = null
                var headingLevel = 0
                var isBold = false
                var isItalic = false
                var fontSizeSp: Float? = null
                var fontFamily: String? = null
                var fontName: String? = null
                var colorArgb: Long? = null
                var alignment: WordAlignment? = null
                var spaceBeforePt: Float? = null
                var spaceAfterPt: Float? = null
                var lineSpacingMult: Float? = null
                var inTblBorders = false
                var inCondTblBorders = false
                var inTcBorders = false
                var inTblStylePrType: String? = null
                var tblTop: WordCellBorder? = null
                var tblBottom: WordCellBorder? = null
                var tblLeft: WordCellBorder? = null
                var tblRight: WordCellBorder? = null
                var tblInsideH: WordCellBorder? = null
                var tblInsideV: WordCellBorder? = null
                var condTop: WordCellBorder? = null
                var condBottom: WordCellBorder? = null
                var condLeft: WordCellBorder? = null
                var condRight: WordCellBorder? = null
                var condTblTop: WordCellBorder? = null
                var condTblBottom: WordCellBorder? = null
                var condTblLeft: WordCellBorder? = null
                var condTblRight: WordCellBorder? = null
                var condTblInsideH: WordCellBorder? = null
                var condTblInsideV: WordCellBorder? = null
                var condShadingArgb: Long? = null
                var condFirstRow: WordTableStyleConditional? = null
                var condLastRow: WordTableStyleConditional? = null
                var condFirstCol: WordTableStyleConditional? = null
                var condLastCol: WordTableStyleConditional? = null
                var condBand1Horz: WordTableStyleConditional? = null
                var condBand2Horz: WordTableStyleConditional? = null
                var condBand1Vert: WordTableStyleConditional? = null
                var condBand2Vert: WordTableStyleConditional? = null
                var condNwCell: WordTableStyleConditional? = null
                var condNeCell: WordTableStyleConditional? = null
                var condSwCell: WordTableStyleConditional? = null
                var condSeCell: WordTableStyleConditional? = null
                var tblRowBandSize: Int? = null
                var tblColBandSize: Int? = null

                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (val tag = parser.localNameCompat()) {
                                "docDefaults" -> {
                                    inDocDefaults = true
                                    isBold = false
                                    isItalic = false
                                    fontSizeSp = null
                                    fontFamily = null
                                    fontName = null
                                    colorArgb = null
                                    alignment = null
                                    spaceBeforePt = null
                                    spaceAfterPt = null
                                    lineSpacingMult = null
                                }
                                "style" -> {
                                    curStyleId = parser.attr("styleId")
                                    curStyleType = parser.attr("type")
                                    curStyleName = null
                                    curBasedOnId = null
                                    headingLevel = 0
                                    isBold = false
                                    isItalic = false
                                    fontSizeSp = null
                                    fontFamily = null
                                    fontName = null
                                    colorArgb = null
                                    alignment = null
                                    spaceBeforePt = null
                                    spaceAfterPt = null
                                    lineSpacingMult = null
                                    inTblBorders = false
                                    inCondTblBorders = false
                                    inTcBorders = false
                                    inTblStylePrType = null
                                    tblTop = null
                                    tblBottom = null
                                    tblLeft = null
                                    tblRight = null
                                    tblInsideH = null
                                    tblInsideV = null
                                    condTop = null
                                    condBottom = null
                                    condLeft = null
                                    condRight = null
                                    condShadingArgb = null
                                    condFirstRow = null
                                    condLastRow = null
                                    condFirstCol = null
                                    condLastCol = null
                                    condBand1Horz = null
                                    condBand2Horz = null
                                    condBand1Vert = null
                                    condBand2Vert = null
                                    condNwCell = null
                                    condNeCell = null
                                    condSwCell = null
                                    condSeCell = null
                                    tblRowBandSize = null
                                    tblColBandSize = null
                                }
                                "basedOn" -> {
                                    if (curStyleId != null) {
                                        curBasedOnId = parser.attr("val")
                                    }
                                }
                                "tblStylePr" -> {
                                    if (curStyleType == "table") {
                                        inTblStylePrType = parser.attr("type")
                                        condTop = null
                                        condBottom = null
                                        condLeft = null
                                        condRight = null
                                        condTblTop = null
                                        condTblBottom = null
                                        condTblLeft = null
                                        condTblRight = null
                                        condTblInsideH = null
                                        condTblInsideV = null
                                        condShadingArgb = null
                                    }
                                }
                                "tblStyleRowBandSize" -> {
                                    if (curStyleType == "table" && inTblStylePrType == null) {
                                        tblRowBandSize = parser.attr("val")?.toIntOrNull()?.takeIf { it > 0 }
                                    }
                                }
                                "tblStyleColBandSize" -> {
                                    if (curStyleType == "table" && inTblStylePrType == null) {
                                        tblColBandSize = parser.attr("val")?.toIntOrNull()?.takeIf { it > 0 }
                                    }
                                }
                                "tblBorders" -> {
                                    if (curStyleType == "table") {
                                        if (inTblStylePrType == null) inTblBorders = true else inCondTblBorders = true
                                    }
                                }
                                "tcBorders" -> {
                                    if (curStyleType == "table" && inTblStylePrType != null) {
                                        inTcBorders = true
                                    }
                                }
                                "shd" -> {
                                    if (curStyleType == "table" && inTblStylePrType != null) {
                                        condShadingArgb = resolveColorFromAttributes(parser, theme, isFill = true) ?: condShadingArgb
                                    }
                                }
                                "top", "bottom", "left", "start", "right", "end", "insideH", "insideV" -> {
                                    if (curStyleType == "table") {
                                        if (inTblBorders) {
                                            val edge = parseTableBorderEdge(parser, theme)
                                            when (tag) {
                                                "top" -> tblTop = edge
                                                "bottom" -> tblBottom = edge
                                                "left", "start" -> tblLeft = edge
                                                "right", "end" -> tblRight = edge
                                                "insideH" -> tblInsideH = edge
                                                "insideV" -> tblInsideV = edge
                                            }
                                        } else if (inCondTblBorders) {
                                            val edge = parseTableBorderEdge(parser, theme)
                                            when (tag) {
                                                "top" -> condTblTop = edge
                                                "bottom" -> condTblBottom = edge
                                                "left", "start" -> condTblLeft = edge
                                                "right", "end" -> condTblRight = edge
                                                "insideH" -> condTblInsideH = edge
                                                "insideV" -> condTblInsideV = edge
                                            }
                                        } else if (inTcBorders) {
                                            val edge = parseTableBorderEdge(parser, theme)
                                            when (tag) {
                                                "top" -> condTop = edge
                                                "bottom" -> condBottom = edge
                                                "left", "start" -> condLeft = edge
                                                "right", "end" -> condRight = edge
                                            }
                                        }
                                    }
                                }
                                "name" -> {
                                    val nameVal = parser.attr("val") ?: ""
                                    if (curStyleId != null && curStyleName == null) curStyleName = nameVal.takeIf { it.isNotBlank() }
                                    headingLevel = inferHeadingLevel(nameVal, curStyleId ?: "")
                                }
                                "b", "bCs" -> {
                                    if (inDocDefaults || curStyleId != null) {
                                        isBold = parser.attr("val") != "0" && parser.attr("val") != "false"
                                    }
                                }
                                "i", "iCs" -> {
                                    if (inDocDefaults || curStyleId != null) {
                                        isItalic = parser.attr("val") != "0" && parser.attr("val") != "false"
                                    }
                                }
                                "sz", "szCs" -> {
                                    if (inDocDefaults || curStyleId != null) {
                                        parser.attr("val")?.toFloatOrNull()?.let { halfPts ->
                                            fontSizeSp = (halfPts / 2f).coerceIn(8f, 48f)
                                        }
                                    }
                                }
                                "rFonts" -> {
                                    if (inDocDefaults || curStyleId != null) {
                                        resolveFontFromAttributes(parser, theme)?.let { (resolvedFam, resolvedName) ->
                                            fontFamily = resolvedFam
                                            fontName = resolvedName
                                        }
                                    }
                                }
                                "color" -> {
                                    if (inDocDefaults || curStyleId != null) {
                                        colorArgb = resolveColorFromAttributes(parser, theme, isFill = false) ?: colorArgb
                                    }
                                }
                                "jc" -> {
                                    if (inDocDefaults || curStyleId != null) {
                                        alignment = parseAlignment(parser.attr("val"))
                                    }
                                }
                                "spacing" -> {
                                    if (inDocDefaults || curStyleId != null) {
                                        parser.attr("before")?.toFloatOrNull()?.let { spaceBeforePt = (it / 20f).coerceIn(0f, 36f) }
                                        parser.attr("after")?.toFloatOrNull()?.let { spaceAfterPt = (it / 20f).coerceIn(0f, 36f) }
                                        parser.attr("line")?.toFloatOrNull()?.let { rawLine ->
                                            val rule = parser.attr("lineRule")
                                            if (rule == null || rule.equals("auto", ignoreCase = true)) {
                                                lineSpacingMult = (rawLine / 240f).coerceIn(0.85f, 2.5f)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "docDefaults" -> {
                                    docDefaults = StyleDefaults(
                                        isBold = isBold,
                                        isItalic = isItalic,
                                        fontSizeSp = fontSizeSp,
                                        fontFamily = fontFamily,
                                        fontName = fontName,
                                        colorArgb = colorArgb,
                                        alignment = alignment,
                                        spaceBeforePt = spaceBeforePt,
                                        spaceAfterPt = spaceAfterPt,
                                        lineSpacingMultiplier = lineSpacingMult
                                    )
                                    inDocDefaults = false
                                }
                                "tblBorders" -> {
                                    inTblBorders = false
                                    inCondTblBorders = false
                                }
                                "tcBorders" -> inTcBorders = false
                                "tblStylePr" -> {
                                    val condType = inTblStylePrType
                                    if (condType != null) {
                                        val condBorders = if (condTop != null || condBottom != null || condLeft != null || condRight != null) {
                                            WordCellBorders(top = condTop, bottom = condBottom, left = condLeft, right = condRight)
                                        } else null
                                        val condTableBorders = if (
                                            condTblTop != null || condTblBottom != null ||
                                            condTblLeft != null || condTblRight != null ||
                                            condTblInsideH != null || condTblInsideV != null
                                        ) {
                                            WordTableBorderSet(
                                                top = condTblTop,
                                                bottom = condTblBottom,
                                                left = condTblLeft,
                                                right = condTblRight,
                                                insideH = condTblInsideH,
                                                insideV = condTblInsideV
                                            )
                                        } else null
                                        val cond = if (condBorders != null || condTableBorders != null || condShadingArgb != null) {
                                            WordTableStyleConditional(
                                                borders = condBorders,
                                                tableBorders = condTableBorders,
                                                shadingArgb = condShadingArgb
                                            )
                                        } else null
                                        when (condType) {
                                            "firstRow" -> condFirstRow = cond
                                            "lastRow" -> condLastRow = cond
                                            "firstCol" -> condFirstCol = cond
                                            "lastCol" -> condLastCol = cond
                                            "band1Horz" -> condBand1Horz = cond
                                            "band2Horz" -> condBand2Horz = cond
                                            "band1Vert" -> condBand1Vert = cond
                                            "band2Vert" -> condBand2Vert = cond
                                            "nwCell" -> condNwCell = cond
                                            "neCell" -> condNeCell = cond
                                            "swCell" -> condSwCell = cond
                                            "seCell" -> condSeCell = cond
                                        }
                                        inTblStylePrType = null
                                    }
                                }
                                "style" -> {
                                    if (curStyleId != null) {
                                        if (curStyleType == "table") {
                                            val outer = if (tblTop != null || tblBottom != null || tblLeft != null || tblRight != null) {
                                                WordCellBorders(top = tblTop, bottom = tblBottom, left = tblLeft, right = tblRight)
                                            } else null
                                            tableStyles[curStyleId] = WordTableStyle(
                                                styleId = curStyleId,
                                                name = curStyleName,
                                                basedOnId = curBasedOnId,
                                                outerBorders = outer,
                                                insideHBorder = tblInsideH,
                                                insideVBorder = tblInsideV,
                                                firstRow = condFirstRow,
                                                lastRow = condLastRow,
                                                firstCol = condFirstCol,
                                                lastCol = condLastCol,
                                                band1Horz = condBand1Horz,
                                                band2Horz = condBand2Horz,
                                                band1Vert = condBand1Vert,
                                                band2Vert = condBand2Vert,
                                                nwCell = condNwCell,
                                                neCell = condNeCell,
                                                swCell = condSwCell,
                                                seCell = condSeCell,
                                                rowBandSize = tblRowBandSize,
                                                colBandSize = tblColBandSize
                                            )
                                        }
                                        map[curStyleId] = StyleDefaults(
                                            headingLevel = headingLevel,
                                            isBold = isBold,
                                            isItalic = isItalic,
                                            fontSizeSp = fontSizeSp,
                                            fontFamily = fontFamily,
                                            fontName = fontName,
                                            colorArgb = colorArgb,
                                            alignment = alignment,
                                            spaceBeforePt = spaceBeforePt,
                                            spaceAfterPt = spaceAfterPt,
                                            lineSpacingMultiplier = lineSpacingMult
                                        )
                                        curStyleId = null
                                        curStyleType = null
                                    }
                                }
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return DocStyleBundle(docDefaults, map, tableStyles)
    }

    private fun parseNumbering(zip: ZipFile): Map<String, WordListType> {
        val abstractTypes = mutableMapOf<String, WordListType>()
        val numIdToAbstract = mutableMapOf<String, String>()
        val entry = zip.getEntry("word/numbering.xml") ?: return emptyMap()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var curAbstractId: String? = null
                var curNumId: String? = null
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "abstractNum" -> curAbstractId = parser.attr("abstractNumId")
                                "numFmt" -> {
                                    val fmt = parser.attr("val") ?: ""
                                    if (curAbstractId != null && !abstractTypes.containsKey(curAbstractId)) {
                                        abstractTypes[curAbstractId] = if (fmt.equals("bullet", ignoreCase = true)) {
                                            WordListType.BULLET
                                        } else {
                                            WordListType.NUMBERED
                                        }
                                    }
                                }
                                "num" -> curNumId = parser.attr("numId")
                                "abstractNumId" -> {
                                    val targetAbs = parser.attr("val")
                                    if (curNumId != null && targetAbs != null) {
                                        numIdToAbstract[curNumId] = targetAbs
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "abstractNum" -> curAbstractId = null
                                "num" -> curNumId = null
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        val result = mutableMapOf<String, WordListType>()
        numIdToAbstract.forEach { (numId, absId) ->
            result[numId] = abstractTypes[absId] ?: WordListType.BULLET
        }
        return result
    }

    private fun parseHeaderFooterRich(
        zip: ZipFile,
        prefix: String,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): WordHeaderFooterContent {
        val entries = zip.entries().toList()
            .filter { it.name.startsWith(prefix) && it.name.endsWith(".xml") }
            .sortedBy { it.name }
        return parseHeaderFooterEntries(entries.take(2), zip, styles, docDefaults, numberingTypes, theme, tableStyles)
    }

    private fun parseHeaderFooterEntry(
        zip: ZipFile,
        target: String,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): WordHeaderFooterContent? {
        val normalized = if (target.startsWith("/")) target.drop(1) else if (target.startsWith("word/")) target else "word/$target"
        val entry = zip.getEntry(normalized) ?: return null
        return parseHeaderFooterEntries(listOf(entry), zip, styles, docDefaults, numberingTypes, theme, tableStyles)
    }

    private fun parseHeaderFooterEntries(
        entries: List<java.util.zip.ZipEntry>,
        zip: ZipFile,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): WordHeaderFooterContent {
        val paragraphs = mutableListOf<WordBlock.Paragraph>()
        val images = mutableListOf<WordBlock.Image>()
        val tables = mutableListOf<WordBlock.Table>()
        for (entry in entries) {
            val fileName = entry.name.substringAfterLast('/')
            val hfRels = parseRelationships(zip, "word/_rels/$fileName.rels")
            runCatching {
                zip.getInputStream(entry).use { input ->
                    val parser = newXmlParser(input)
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG) {
                            when (parser.localNameCompat()) {
                                "p" -> {
                                    val parsed = parseParagraph(
                                        parser = parser,
                                        zip = zip,
                                        rels = hfRels,
                                        styles = styles,
                                        docDefaults = docDefaults,
                                        numberingTypes = numberingTypes,
                                        theme = theme
                                    )
                                    if (parsed.paragraph.runs.any { it.text.isNotEmpty() }) {
                                        paragraphs.add(parsed.paragraph)
                                    }
                                    images.addAll(parsed.images)
                                    parsed.extraParagraphs.forEach {
                                        if (it.runs.any { r -> r.text.isNotEmpty() }) paragraphs.add(it)
                                    }
                                }
                                "tbl" -> {
                                    val tbl = parseTable(
                                        parser = parser,
                                        zip = zip,
                                        rels = hfRels,
                                        styles = styles,
                                        docDefaults = docDefaults,
                                        numberingTypes = numberingTypes,
                                        theme = theme,
                                        tableStyles = tableStyles
                                    )
                                    tables.add(tbl)
                                }
                            }
                        }
                        event = parser.next()
                    }
                }
            }
        }
        return WordHeaderFooterContent(paragraphs = paragraphs, images = images, tables = tables)
    }

    private fun parseEvenAndOddHeaders(zip: ZipFile): Boolean {
        val entry = zip.getEntry("word/settings.xml") ?: return false
        return runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "evenAndOddHeaders") {
                        val v = parser.attr("val")?.lowercase()
                        return@use (v == null || (v != "0" && v != "false" && v != "off"))
                    }
                    event = parser.next()
                }
                false
            }
        }.getOrDefault(false)
    }

    private fun isFloatingBlock(block: WordBlock): Boolean = when (block) {
        is WordBlock.Image -> block.positionType == WordImagePositionType.FLOATING
        is WordBlock.Chart -> block.positionType == WordImagePositionType.FLOATING
        is WordBlock.SmartArt -> block.positionType == WordImagePositionType.FLOATING
        is WordBlock.Fallback -> block.positionType == WordImagePositionType.FLOATING
        else -> false
    }

    private data class ParsedParagraph(
        val paragraph: WordBlock.Paragraph,
        val images: List<WordBlock.Image>,
        val hasPageBreak: Boolean,
        val extraParagraphs: List<WordBlock.Paragraph> = emptyList(),
        val sectionProperties: WordSectionProperties? = null,
        val advancedBlocks: List<WordBlock> = emptyList()
    )

    private fun parseParagraph(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): ParsedParagraph {
        val runs = mutableListOf<WordTextRun>()
        val images = mutableListOf<WordBlock.Image>()
        val extraParagraphs = mutableListOf<WordBlock.Paragraph>()
        val advancedBlocks = mutableListOf<WordBlock>()
        val bookmarks = mutableListOf<WordBookmark>()
        val openBookmarks = mutableMapOf<String, Int>() // bookmarkId -> index in bookmarks
        var styleId: String? = null
        var alignment: WordAlignment? = null
        var listType = WordListType.NONE
        var listLevel = 0
        var spaceBeforePt: Float? = null
        var spaceAfterPt: Float? = null
        var lineSpacingMultiplier: Float? = null
        var lineSpacingRule = WordLineSpacingRule.AUTO
        var lineSpacingPt: Float? = null
        val tabStops = mutableListOf<WordTabStop>()
        var indentLeftPt = 0f
        var indentRightPt = 0f
        var firstLineIndentPt = 0f
        var paraBgColor: Long? = null
        var keepNext = false
        var keepLines = false
        var hasPageBreak = false
        var inParagraphPr = false
        var sectionProps: WordSectionProperties? = null
        var activeFieldInstr: StringBuilder? = null
        var inFieldResult = false
        var emittedFieldToken = false

        var depth = 1
        while (depth > 0) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "pPr" -> inParagraphPr = true
                        "sectPr" -> {
                            if (inParagraphPr) {
                                sectionProps = parseSectionProperties(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                                depth-- // parseSectionProperties consumes </w:sectPr>
                            }
                        }
                        "pStyle" -> styleId = parser.attr("val")
                        "jc" -> alignment = parseAlignment(parser.attr("val"))
                        "pageBreakBefore" -> {
                            if (parser.attr("val") != "0" && parser.attr("val") != "false") {
                                hasPageBreak = true
                            }
                        }
                        "keepNext" -> {
                            if (inParagraphPr && parser.attr("val") != "0" && parser.attr("val") != "false") {
                                keepNext = true
                            }
                        }
                        "keepLines" -> {
                            if (inParagraphPr && parser.attr("val") != "0" && parser.attr("val") != "false") {
                                keepLines = true
                            }
                        }
                        "spacing" -> {
                            parser.attr("before")?.toFloatOrNull()?.let { spaceBeforePt = (it / 20f).coerceIn(0f, 36f) }
                            parser.attr("after")?.toFloatOrNull()?.let { spaceAfterPt = (it / 20f).coerceIn(0f, 36f) }
                            parser.attr("line")?.toFloatOrNull()?.let { rawLine ->
                                val lineRule = parser.attr("lineRule")
                                when {
                                    lineRule.equals("exact", ignoreCase = true) -> {
                                        lineSpacingRule = WordLineSpacingRule.EXACT
                                        lineSpacingPt = (rawLine / 20f).coerceIn(4f, 144f)
                                    }
                                    lineRule.equals("atLeast", ignoreCase = true) -> {
                                        lineSpacingRule = WordLineSpacingRule.AT_LEAST
                                        lineSpacingPt = (rawLine / 20f).coerceIn(4f, 144f)
                                    }
                                    else -> {
                                        lineSpacingRule = WordLineSpacingRule.AUTO
                                        lineSpacingMultiplier = (rawLine / 240f).coerceIn(0.85f, 2.5f)
                                        lineSpacingPt = null
                                    }
                                }
                            }
                        }
                        "tabs" -> {
                            if (inParagraphPr) {
                                var tDepth = 1
                                while (tDepth > 0) {
                                    when (parser.next()) {
                                        XmlPullParser.END_DOCUMENT -> break
                                        XmlPullParser.START_TAG -> {
                                            tDepth++
                                            if (parser.localNameCompat() == "tab") {
                                                val posPt = (parser.attr("pos")?.toFloatOrNull() ?: 0f) / 20f
                                                val tabVal = parser.attr("val")?.lowercase()
                                                if (tabVal != "clear" && posPt > 0f) {
                                                    val tabAlign = when (tabVal) {
                                                        "center" -> WordTabAlignment.CENTER
                                                        "right", "end" -> WordTabAlignment.RIGHT
                                                        "decimal" -> WordTabAlignment.DECIMAL
                                                        else -> WordTabAlignment.LEFT
                                                    }
                                                    val leader = when (parser.attr("leader")?.lowercase()) {
                                                        "dot" -> WordTabLeader.DOT
                                                        "hyphen", "middledot" -> WordTabLeader.HYPHEN
                                                        "underscore", "heavy" -> WordTabLeader.UNDERSCORE
                                                        else -> WordTabLeader.NONE
                                                    }
                                                    tabStops.add(WordTabStop(positionPt = posPt, alignment = tabAlign, leader = leader))
                                                }
                                            }
                                        }
                                        XmlPullParser.END_TAG -> tDepth--
                                    }
                                }
                                depth-- // consumed </w:tabs>
                            }
                        }
                        "ind" -> {
                            parser.attr("left")?.toFloatOrNull()?.let { indentLeftPt = (it / 20f).coerceIn(0f, 180f) }
                            parser.attr("start")?.toFloatOrNull()?.let { indentLeftPt = (it / 20f).coerceIn(0f, 180f) }
                            parser.attr("right")?.toFloatOrNull()?.let { indentRightPt = (it / 20f).coerceIn(0f, 180f) }
                            parser.attr("end")?.toFloatOrNull()?.let { indentRightPt = (it / 20f).coerceIn(0f, 180f) }
                            parser.attr("firstLine")?.toFloatOrNull()?.let { firstLineIndentPt = (it / 20f).coerceIn(0f, 72f) }
                            parser.attr("hanging")?.toFloatOrNull()?.let { firstLineIndentPt = -(it / 20f).coerceIn(0f, 72f) }
                        }
                        "shd" -> {
                            if (inParagraphPr) {
                                paraBgColor = resolveColorFromAttributes(parser, theme, isFill = true)
                            }
                        }
                        "ilvl" -> listLevel = parser.attr("val")?.toIntOrNull()?.coerceIn(0, 4) ?: 0
                        "numId" -> {
                            val numId = parser.attr("val")
                            if (numId != null && numId != "0") {
                                listType = numberingTypes[numId] ?: WordListType.BULLET
                            }
                        }
                        "bookmarkStart" -> {
                            val bmId = parser.attr("id").orEmpty()
                            val bmName = parser.attr("name")?.trim().orEmpty()
                            if (bmName.isNotEmpty()) {
                                val charPos = runs.sumOf { it.text.length }
                                openBookmarks[bmId] = bookmarks.size
                                bookmarks.add(WordBookmark(id = bmId, name = bmName, startOffset = charPos, endOffset = charPos))
                            }
                        }
                        "bookmarkEnd" -> {
                            val bmId = parser.attr("id").orEmpty()
                            val bmIdx = openBookmarks.remove(bmId)
                            if (bmIdx != null && bmIdx in bookmarks.indices) {
                                val charPos = runs.sumOf { it.text.length }
                                bookmarks[bmIdx] = bookmarks[bmIdx].copy(endOffset = charPos)
                            }
                        }
                        "hyperlink" -> {
                            val rId = parser.attr("id")
                            val linkUrl = rId?.let { rels[it] }
                            val anchor = parser.attr("anchor")?.trim()?.takeIf { it.isNotEmpty() }
                            var linkDepth = 1
                            while (linkDepth > 0) {
                                val ev = parser.next()
                                if (ev == XmlPullParser.END_DOCUMENT) break
                                when (ev) {
                                    XmlPullParser.START_TAG -> {
                                        linkDepth++
                                        if (parser.localNameCompat() == "r") {
                                            val parsedRun = parseRun(parser, zip, rels, styles, docDefaults, numberingTypes, styles[styleId], theme)
                                            linkDepth--
                                            if (parsedRun.hasPageBreak) hasPageBreak = true
                                            parsedRun.run?.let { r ->
                                                runs.add(
                                                    r.copy(
                                                        isHyperlink = (linkUrl != null || anchor != null),
                                                        hyperlinkUrl = linkUrl,
                                                        hyperlinkRelId = rId,
                                                        hyperlinkAnchor = anchor,
                                                        isUnderline = (linkUrl != null || anchor != null) || r.isUnderline,
                                                        colorArgb = if ((linkUrl != null || anchor != null) && r.colorArgb == 0xFF111827L) 0xFF2563EBL else r.colorArgb
                                                    )
                                                )
                                            }
                                            if (parsedRun.image != null) images.add(parsedRun.image)
                                            extraParagraphs.addAll(parsedRun.extraParagraphs)
                                        }
                                    }
                                    XmlPullParser.END_TAG -> linkDepth--
                                }
                            }
                            depth-- // consumed </w:hyperlink>
                        }
                        "fldSimple" -> {
                            val rawInstr = parser.attr("instr").orEmpty()
                            val instr = rawInstr.uppercase()
                            val token = when {
                                instr.contains("NUMPAGES") -> "{NUMPAGES}"
                                instr.contains("PAGE") && !instr.contains("PAGEREF") -> "{PAGE}"
                                else -> null
                            }
                            val fieldAnchor = extractFieldAnchor(rawInstr)
                            var fldDepth = 1
                            var styledRun: WordTextRun? = null
                            while (fldDepth > 0) {
                                val ev = parser.next()
                                if (ev == XmlPullParser.END_DOCUMENT) break
                                when (ev) {
                                    XmlPullParser.START_TAG -> {
                                        fldDepth++
                                        if (parser.localNameCompat() == "r") {
                                            val parsedRun = parseRun(parser, zip, rels, styles, docDefaults, numberingTypes, styles[styleId], theme)
                                            fldDepth--
                                            if (styledRun == null && parsedRun.run != null) styledRun = parsedRun.run
                                        }
                                    }
                                    XmlPullParser.END_TAG -> fldDepth--
                                }
                            }
                            depth-- // consumed </w:fldSimple>
                            if (token != null) {
                                runs.add((styledRun ?: WordTextRun(text = token)).copy(text = token))
                            } else if (styledRun != null) {
                                if (fieldAnchor != null) {
                                    runs.add(
                                        styledRun.copy(
                                            isHyperlink = true,
                                            hyperlinkAnchor = fieldAnchor,
                                            isUnderline = true,
                                            colorArgb = if (styledRun.colorArgb == 0xFF111827L) 0xFF2563EBL else styledRun.colorArgb
                                        )
                                    )
                                } else {
                                    runs.add(styledRun)
                                }
                            }
                        }
                        "r" -> {
                            val parsedRun = parseRun(parser, zip, rels, styles, docDefaults, numberingTypes, styles[styleId], theme)
                            depth-- // parseRun consumes closing </w:r>
                            if (parsedRun.hasPageBreak) hasPageBreak = true
                            when (parsedRun.fldCharType) {
                                "begin" -> {
                                    activeFieldInstr = StringBuilder()
                                    inFieldResult = false
                                    emittedFieldToken = false
                                }
                                "separate" -> inFieldResult = true
                                "end" -> {
                                    activeFieldInstr = null
                                    inFieldResult = false
                                    emittedFieldToken = false
                                }
                            }
                            if (parsedRun.instrText.isNotEmpty()) {
                                activeFieldInstr?.append(parsedRun.instrText)
                            }
                            if (inFieldResult && activeFieldInstr != null) {
                                val rawInstr = activeFieldInstr.toString()
                                val instr = rawInstr.uppercase()
                                val token = when {
                                    instr.contains("NUMPAGES") -> "{NUMPAGES}"
                                    instr.contains("PAGE") && !instr.contains("PAGEREF") -> "{PAGE}"
                                    else -> null
                                }
                                val fieldAnchor = extractFieldAnchor(rawInstr)
                                if (token != null) {
                                    if (!emittedFieldToken && parsedRun.run != null) {
                                        runs.add(parsedRun.run.copy(text = token))
                                        emittedFieldToken = true
                                    }
                                } else if (parsedRun.run != null) {
                                    if (fieldAnchor != null) {
                                        runs.add(
                                            parsedRun.run.copy(
                                                isHyperlink = true,
                                                hyperlinkAnchor = fieldAnchor,
                                                isUnderline = true,
                                                colorArgb = if (parsedRun.run.colorArgb == 0xFF111827L) 0xFF2563EBL else parsedRun.run.colorArgb
                                            )
                                        )
                                    } else {
                                        runs.add(parsedRun.run)
                                    }
                                }
                            } else {
                                if (parsedRun.run != null) runs.add(parsedRun.run)
                            }
                            if (parsedRun.image != null) images.add(parsedRun.image)
                            if (parsedRun.advancedBlock != null) advancedBlocks.add(parsedRun.advancedBlock)
                            extraParagraphs.addAll(parsedRun.extraParagraphs)
                        }
                        "oMathPara" -> {
                            val (eqs, jc) = WordOmmlParser.parseOMathPara(parser)
                            depth-- // parseOMathPara consumes </m:oMathPara>
                            val defSz = styles[styleId]?.fontSizeSp ?: docDefaults.fontSizeSp ?: 13f
                            val defCol = styles[styleId]?.colorArgb ?: docDefaults.colorArgb ?: 0xFF111827L
                            eqs.forEach { eq ->
                                advancedBlocks.add(
                                    WordBlock.MathBlock(
                                        omml = eq,
                                        fontSizeSp = defSz,
                                        alignment = jc ?: alignment ?: WordAlignment.CENTER,
                                        colorArgb = defCol
                                    )
                                )
                            }
                        }
                        "oMath" -> {
                            val eq = WordOmmlParser.parseOMath(parser)
                            depth-- // parseOMath consumes </m:oMath>
                            val plain = eq.toPlainText().ifBlank { "eq" }
                            val defSz = styles[styleId]?.fontSizeSp ?: docDefaults.fontSizeSp ?: 12f
                            val defCol = styles[styleId]?.colorArgb ?: docDefaults.colorArgb ?: 0xFF111827L
                            runs.add(
                                WordTextRun(
                                    text = plain,
                                    fontSizeSp = defSz,
                                    colorArgb = defCol,
                                    inlineMath = eq
                                )
                            )
                        }
                        "object" -> {
                            val objBlock = parseEmbeddedObject(parser, zip, rels)
                            depth-- // consumes </w:object>
                            if (objBlock is WordBlock.Image) images.add(objBlock)
                            else if (objBlock != null) advancedBlocks.add(objBlock)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.localNameCompat() == "pPr") inParagraphPr = false
                    depth--
                }
            }
        }

        val st = styles[styleId]
        val heading = st?.headingLevel ?: inferHeadingLevel("", styleId ?: "")
        val defaultSize = when (heading) {
            1 -> st?.fontSizeSp ?: 20f
            2 -> st?.fontSizeSp ?: 17f
            3 -> st?.fontSizeSp ?: 15f
            4 -> st?.fontSizeSp ?: 13.5f
            else -> st?.fontSizeSp ?: docDefaults.fontSizeSp ?: 12f
        }
        val normalizedRuns = if (st != null && (st.isBold || st.isItalic || heading > 0)) {
            runs.map { r ->
                r.copy(
                    isBold = r.isBold || st.isBold || heading in 1..3,
                    isItalic = r.isItalic || st.isItalic,
                    fontSizeSp = if (r.fontSizeSp == (docDefaults.fontSizeSp ?: 12f) && defaultSize != r.fontSizeSp) defaultSize else r.fontSizeSp,
                    colorArgb = if (r.colorArgb == (docDefaults.colorArgb ?: 0xFF111827L) && st.colorArgb != null) st.colorArgb else r.colorArgb
                )
            }
        } else runs

        return ParsedParagraph(
            paragraph = WordBlock.Paragraph(
                runs = normalizedRuns,
                alignment = alignment ?: st?.alignment ?: docDefaults.alignment ?: WordAlignment.LEFT,
                headingLevel = heading,
                listType = listType,
                listLevel = listLevel,
                spaceBeforePt = spaceBeforePt ?: st?.spaceBeforePt ?: docDefaults.spaceBeforePt ?: 0f,
                spaceAfterPt = spaceAfterPt ?: st?.spaceAfterPt ?: docDefaults.spaceAfterPt ?: 6f,
                lineSpacingMultiplier = lineSpacingMultiplier ?: st?.lineSpacingMultiplier ?: docDefaults.lineSpacingMultiplier ?: 1.15f,
                lineSpacingRule = lineSpacingRule,
                lineSpacingPt = lineSpacingPt,
                tabStops = tabStops.sortedBy { it.positionPt },
                indentLeftPt = indentLeftPt,
                indentRightPt = indentRightPt,
                firstLineIndentPt = firstLineIndentPt,
                backgroundColorArgb = paraBgColor,
                bookmarks = bookmarks,
                keepNext = keepNext,
                keepLines = keepLines
            ),
            images = images,
            hasPageBreak = hasPageBreak,
            extraParagraphs = extraParagraphs,
            sectionProperties = sectionProps,
            advancedBlocks = advancedBlocks
        )
    }

    private data class ParsedRun(
        val run: WordTextRun?,
        val image: WordBlock.Image?,
        val hasPageBreak: Boolean,
        val extraParagraphs: List<WordBlock.Paragraph> = emptyList(),
        val fldCharType: String? = null,
        val instrText: String = "",
        val advancedBlock: WordBlock? = null
    )

    private fun parseRun(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        styleDefaults: StyleDefaults?,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): ParsedRun {
        val textSb = StringBuilder()
        var isBold = styleDefaults?.isBold ?: docDefaults.isBold
        var isItalic = styleDefaults?.isItalic ?: docDefaults.isItalic
        var isUnderline = false
        var isStrike = false
        var fontSizeSp = styleDefaults?.fontSizeSp ?: docDefaults.fontSizeSp ?: 12f
        var fontFamily = styleDefaults?.fontFamily ?: docDefaults.fontFamily ?: "Sans"
        var fontName = styleDefaults?.fontName ?: docDefaults.fontName ?: theme.minorFont
        var colorArgb = styleDefaults?.colorArgb ?: docDefaults.colorArgb ?: 0xFF111827L
        var highlightColor: Long? = null
        var isSuperscript = false
        var isSubscript = false
        var runBgColor: Long? = null
        var letterSpacingSp: Float? = null
        var imageBlock: WordBlock.Image? = null
        var advancedBlock: WordBlock? = null
        var hasPageBreak = false
        var fldCharType: String? = null
        val instrSb = StringBuilder()
        val extraParagraphs = mutableListOf<WordBlock.Paragraph>()

        var depth = 1
        while (depth > 0) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "b", "bCs" -> isBold = parser.attr("val") != "0" && parser.attr("val") != "false"
                        "i", "iCs" -> isItalic = parser.attr("val") != "0" && parser.attr("val") != "false"
                        "u" -> isUnderline = parser.attr("val") != "none"
                        "strike", "dstrike" -> isStrike = parser.attr("val") != "0" && parser.attr("val") != "false"
                        "sz", "szCs" -> parser.attr("val")?.toFloatOrNull()?.let { fontSizeSp = (it / 2f).coerceIn(6f, 72f) }
                        "rFonts" -> {
                            val resolved = resolveFontFromAttributes(parser, theme)
                            if (resolved != null) {
                                fontFamily = resolved.first
                                fontName = resolved.second
                            }
                        }
                        "color" -> resolveColorFromAttributes(parser, theme, isFill = false)?.let { colorArgb = it }
                        "highlight" -> highlightColor = parseNamedHighlight(parser.attr("val"))
                        "shd" -> resolveColorFromAttributes(parser, theme, isFill = true)?.let { runBgColor = it }
                        "vertAlign" -> {
                            when (parser.attr("val")?.lowercase()) {
                                "superscript" -> isSuperscript = true
                                "subscript" -> isSubscript = true
                            }
                        }
                        "spacing" -> {
                            parser.attr("val")?.toFloatOrNull()?.let { twips ->
                                letterSpacingSp = (twips / 20f).coerceIn(-2f, 12f)
                            }
                        }
                        "t" -> {
                            textSb.append(parser.nextText())
                            depth-- // nextText() consumes </w:t>
                        }
                        "fldChar" -> {
                            fldCharType = parser.attr("fldCharType")?.lowercase()
                        }
                        "instrText" -> {
                            instrSb.append(parser.nextText())
                            depth-- // nextText() consumes </w:instrText>
                        }
                        "tab" -> textSb.append("\t")
                        "br" -> {
                            if (parser.attr("type") == "page") {
                                hasPageBreak = true
                            } else {
                                textSb.append("\n")
                            }
                        }
                        "drawing" -> {
                            val parsedDrawing = parseDrawingBlock(parser, zip, rels, theme, styles, docDefaults, numberingTypes, tableStyles)
                            depth-- // parseDrawingBlock consumes </wp:drawing> / </w:drawing>
                            when (parsedDrawing) {
                                is WordBlock.Image -> imageBlock = parsedDrawing
                                null -> Unit
                                else -> advancedBlock = parsedDrawing
                            }
                        }
                        "pict" -> {
                            val vmlBox = parseVmlPictBlock(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                            depth-- // parseVmlPictBlock consumes </w:pict>
                            when (vmlBox) {
                                is WordBlock.Image -> if (imageBlock == null) imageBlock = vmlBox
                                null -> Unit
                                else -> if (advancedBlock == null) advancedBlock = vmlBox
                            }
                        }
                        "Fallback" -> {
                            // Inside mc:AlternateContent, skip mc:Fallback if mc:Choice already yielded an element
                            if (imageBlock != null || advancedBlock != null) {
                                skipXmlElement(parser)
                                depth--
                            }
                        }
                        "blip" -> {
                            val rId = parser.attr("embed") ?: parser.attr("link")
                            if (rId != null) {
                                imageBlock = loadImageFromRel(zip, rels[rId])
                            }
                        }
                        "txbxContent" -> {
                            val tbParagraphs = parseTextBoxContent(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                            depth-- // consumed </w:txbxContent>
                            if (tbParagraphs.isNotEmpty() && advancedBlock == null) {
                                advancedBlock = WordBlock.TextBox(paragraphs = tbParagraphs)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }

        val text = textSb.toString()
        val run = if (text.isNotEmpty()) {
            WordTextRun(
                text = text,
                isBold = isBold,
                isItalic = isItalic,
                isUnderline = isUnderline,
                isStrikethrough = isStrike,
                fontSizeSp = fontSizeSp,
                fontFamily = fontFamily,
                fontName = fontName,
                colorArgb = colorArgb,
                highlightColorArgb = highlightColor,
                isSuperscript = isSuperscript,
                isSubscript = isSubscript,
                backgroundColorArgb = runBgColor,
                letterSpacingSp = letterSpacingSp
            )
        } else null

        return ParsedRun(run, imageBlock, hasPageBreak, extraParagraphs, fldCharType, instrSb.toString(), advancedBlock)
    }

    private fun skipXmlElement(parser: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
            }
        }
    }

    private fun parseEmbeddedObject(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>
    ): WordBlock? {
        var previewRId: String? = null
        var progId: String? = null
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "imagedata" -> previewRId = parser.attr("id") ?: previewRId
                        "OLEObject" -> progId = parser.attr("ProgID") ?: progId
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        previewRId?.let { rels[it] }?.let { target ->
            loadImageFromRel(zip, target)?.let { return it }
        }
        return WordBlock.Fallback(
            title = "Embedded Object",
            detail = progId ?: "OLE object"
        )
    }

    private fun parseDrawingBlock(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        theme: WordThemeInfo,
        styles: Map<String, StyleDefaults> = emptyMap(),
        docDefaults: StyleDefaults = StyleDefaults(),
        numberingTypes: Map<String, WordListType> = emptyMap(),
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): WordBlock? {
        var posType = WordImagePositionType.INLINE
        var extentWPt: Float? = null
        var extentHPt: Float? = null
        var offsetXPt = 0f
        var offsetYPt = 0f
        var relFromH: String? = null
        var relFromV: String? = null
        var wrapMode: String? = null
        var drawingAlign = WordAlignment.CENTER
        var hasExplicitAlign = false
        var distLPt: Float? = null
        var distRPt: Float? = null
        var distTPt: Float? = null
        var distBPt: Float? = null
        val wrapPolygon = mutableListOf<WordWrapPolygonPoint>()
        var inWrapPolygon = false
        var rId: String? = null
        var chartRId: String? = null
        var dgmDmRId: String? = null
        var dgmLoRId: String? = null
        var dgmCsRId: String? = null
        var graphicUri: String? = null
        var inPosH = false
        var inPosV = false
        var inSpPr = false
        var inLn = false
        var spFillColor: Long? = null
        var spHasNoFill = false
        var spBorderColor: Long? = null
        var spHasNoBorder = false
        var spBorderWidthPt = 0.75f
        var padL = 7.2f
        var padR = 7.2f
        var padT = 3.6f
        var padB = 3.6f
        var rotationDeg = 0f
        var cropL = 0f
        var cropT = 0f
        var cropR = 0f
        var cropB = 0f
        val txbxParagraphs = mutableListOf<WordBlock.Paragraph>()

        var depth = 1
        while (depth > 0) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "inline" -> posType = WordImagePositionType.INLINE
                        "anchor" -> {
                            posType = WordImagePositionType.FLOATING
                            parser.attr("distL")?.toFloatOrNull()?.let { distLPt = (it / 12700f).coerceIn(0f, 144f) }
                            parser.attr("distR")?.toFloatOrNull()?.let { distRPt = (it / 12700f).coerceIn(0f, 144f) }
                            parser.attr("distT")?.toFloatOrNull()?.let { distTPt = (it / 12700f).coerceIn(0f, 144f) }
                            parser.attr("distB")?.toFloatOrNull()?.let { distBPt = (it / 12700f).coerceIn(0f, 144f) }
                        }
                        "extent" -> {
                            // 1 pt = 12700 EMU
                            parser.attr("cx")?.toFloatOrNull()?.let { extentWPt = (it / 12700f).coerceIn(12f, 800f) }
                            parser.attr("cy")?.toFloatOrNull()?.let { extentHPt = (it / 12700f).coerceIn(12f, 1000f) }
                        }
                        "positionH" -> {
                            inPosH = true
                            relFromH = parser.attr("relativeFrom")
                        }
                        "positionV" -> {
                            inPosV = true
                            relFromV = parser.attr("relativeFrom")
                        }
                        "align" -> {
                            val rawAlign = parser.nextText().trim()
                            depth-- // nextText() consumes </wp:align>
                            if (inPosH) {
                                drawingAlign = parseAlignment(rawAlign)
                                hasExplicitAlign = true
                            }
                        }
                        "posOffset" -> {
                            val raw = parser.nextText().trim().toFloatOrNull()
                            depth-- // nextText() consumes </wp:posOffset>
                            if (raw != null) {
                                val pt = raw / 12700f
                                if (inPosH) offsetXPt = pt else if (inPosV) offsetYPt = pt
                            }
                        }
                        "wrapNone", "wrapSquare", "wrapTight", "wrapThrough", "wrapTopAndBottom" -> {
                            wrapMode = parser.localNameCompat()
                        }
                        "wrapPolygon" -> {
                            inWrapPolygon = true
                            wrapPolygon.clear()
                        }
                        "start", "lineTo" -> {
                            if (inWrapPolygon) {
                                val xRaw = parser.attr("x")?.toFloatOrNull()
                                val yRaw = parser.attr("y")?.toFloatOrNull()
                                if (xRaw != null && yRaw != null) {
                                    wrapPolygon.add(
                                        WordWrapPolygonPoint(
                                            xFrac = (xRaw / 21600f).coerceIn(0f, 1f),
                                            yFrac = (yRaw / 21600f).coerceIn(0f, 1f)
                                        )
                                    )
                                }
                            }
                        }
                        "graphicData" -> {
                            graphicUri = parser.attr("uri")
                        }
                        "chart" -> {
                            chartRId = parser.attr("id")
                        }
                        "relIds" -> {
                            dgmDmRId = parser.attr("dm")
                            dgmLoRId = parser.attr("lo")
                            dgmCsRId = parser.attr("cs")
                        }
                        "blip" -> {
                            rId = parser.attr("embed") ?: parser.attr("link")
                        }
                        "spPr" -> inSpPr = true
                        "xfrm" -> {
                            parser.attr("rot")?.toFloatOrNull()?.let { rawRot ->
                                rotationDeg = ((rawRot / 60000f) % 360f + 360f) % 360f
                            }
                        }
                        "srcRect" -> {
                            parser.attr("l")?.toFloatOrNull()?.let { cropL = (it / 100000f).coerceIn(0f, 0.49f) }
                            parser.attr("t")?.toFloatOrNull()?.let { cropT = (it / 100000f).coerceIn(0f, 0.49f) }
                            parser.attr("r")?.toFloatOrNull()?.let { cropR = (it / 100000f).coerceIn(0f, 0.49f) }
                            parser.attr("b")?.toFloatOrNull()?.let { cropB = (it / 100000f).coerceIn(0f, 0.49f) }
                        }
                        "ln" -> {
                            inLn = true
                            parser.attr("w")?.toFloatOrNull()?.let {
                                spBorderWidthPt = (it / 12700f).coerceIn(0.4f, 6f)
                            }
                        }
                        "noFill" -> {
                            if (inLn) spHasNoBorder = true else if (inSpPr) spHasNoFill = true
                        }
                        "srgbClr" -> {
                            val col = parseHexColor(parser.attr("val"))
                            if (col != null) {
                                if (inLn) spBorderColor = col else if (inSpPr) spFillColor = col
                            }
                        }
                        "schemeClr" -> {
                            val col = theme.colors[parser.attr("val").orEmpty()]
                            if (col != null) {
                                if (inLn) spBorderColor = col else if (inSpPr) spFillColor = col
                            }
                        }
                        "bodyPr" -> {
                            parser.attr("lIns")?.toFloatOrNull()?.let { padL = (it / 12700f).coerceIn(0f, 48f) }
                            parser.attr("rIns")?.toFloatOrNull()?.let { padR = (it / 12700f).coerceIn(0f, 48f) }
                            parser.attr("tIns")?.toFloatOrNull()?.let { padT = (it / 12700f).coerceIn(0f, 48f) }
                            parser.attr("bIns")?.toFloatOrNull()?.let { padB = (it / 12700f).coerceIn(0f, 48f) }
                        }
                        "txbxContent" -> {
                            val parsed = parseTextBoxContent(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                            depth-- // consumed </w:txbxContent>
                            txbxParagraphs.addAll(parsed)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "positionH" -> inPosH = false
                        "positionV" -> inPosV = false
                        "wrapPolygon" -> inWrapPolygon = false
                        "ln" -> inLn = false
                        "spPr" -> inSpPr = false
                    }
                    depth--
                }
            }
        }

        val finalWrap = wrapMode ?: if (posType == WordImagePositionType.FLOATING) "wrapSquare" else "inline"

        // 1. Chart
        if (chartRId != null || graphicUri?.contains("/chart", ignoreCase = true) == true) {
            val chartPath = chartRId?.let { rels[it] }
            val chartData = chartPath?.let { WordChartParser.parse(zip, it, theme) }
            val w = extentWPt ?: 360f
            val h = extentHPt ?: 220f
            return if (chartData != null) {
                WordBlock.Chart(
                    chartData = chartData,
                    widthPt = w,
                    heightPt = h,
                    alignment = drawingAlign,
                    positionType = posType,
                    anchorOffsetXPt = offsetXPt,
                    anchorOffsetYPt = offsetYPt,
                    wrapMode = finalWrap,
                    relativeFromH = relFromH.orEmpty(),
                    relativeFromV = relFromV.orEmpty()
                )
            } else {
                WordBlock.Fallback(
                    title = "Chart",
                    detail = "Unavailable chart data",
                    widthPt = w,
                    heightPt = h,
                    alignment = drawingAlign,
                    positionType = posType,
                    anchorOffsetXPt = offsetXPt,
                    anchorOffsetYPt = offsetYPt,
                    wrapMode = finalWrap,
                    relativeFromH = relFromH.orEmpty(),
                    relativeFromV = relFromV.orEmpty()
                )
            }
        }

        // 2. SmartArt Diagram
        if (dgmDmRId != null || dgmLoRId != null || graphicUri?.contains("/diagram", ignoreCase = true) == true) {
            val smartArt = WordSmartArtParser.parse(
                zip = zip,
                dataPath = dgmDmRId?.let { rels[it] },
                layoutPath = dgmLoRId?.let { rels[it] },
                colorsPath = dgmCsRId?.let { rels[it] },
                theme = theme
            )
            val w = extentWPt ?: 380f
            val h = extentHPt ?: 200f
            return if (smartArt != null) {
                WordBlock.SmartArt(
                    smartArtData = smartArt,
                    widthPt = w,
                    heightPt = h,
                    alignment = drawingAlign,
                    positionType = posType,
                    anchorOffsetXPt = offsetXPt,
                    anchorOffsetYPt = offsetYPt,
                    wrapMode = finalWrap,
                    relativeFromH = relFromH.orEmpty(),
                    relativeFromV = relFromV.orEmpty()
                )
            } else {
                WordBlock.Fallback(
                    title = "SmartArt Diagram",
                    detail = "Empty or unsupported diagram",
                    widthPt = w,
                    heightPt = h,
                    alignment = drawingAlign,
                    positionType = posType,
                    anchorOffsetXPt = offsetXPt,
                    anchorOffsetYPt = offsetYPt,
                    wrapMode = finalWrap,
                    relativeFromH = relFromH.orEmpty(),
                    relativeFromV = relFromV.orEmpty()
                )
            }
        }

        // 3. DrawingML TextBox
        if (txbxParagraphs.isNotEmpty()) {
            return WordBlock.TextBox(
                paragraphs = txbxParagraphs,
                widthPt = extentWPt ?: 260f,
                heightPt = extentHPt,
                positionType = posType,
                anchorOffsetXPt = offsetXPt,
                anchorOffsetYPt = offsetYPt,
                wrapMode = finalWrap,
                relativeFromH = relFromH.orEmpty(),
                relativeFromV = relFromV.orEmpty(),
                alignment = drawingAlign,
                backgroundColorArgb = if (spHasNoFill) null else spFillColor,
                borderColorArgb = if (spHasNoBorder) null else (spBorderColor ?: 0xFF6B7280L),
                borderWidthPt = if (spHasNoBorder) 0f else spBorderWidthPt,
                paddingLeftPt = padL,
                paddingRightPt = padR,
                paddingTopPt = padT,
                paddingBottomPt = padB
            )
        }

        // 4. Embedded Image
        val validPolygon = validateWrapPolygon(wrapPolygon)
        val img = loadImageFromRel(zip, rId?.let { rels[it] })
        if (img != null) {
            val finalW = extentWPt ?: img.widthPt
            val finalH = extentHPt ?: img.heightPt
            return img.copy(
                widthPt = finalW,
                heightPt = finalH,
                alignment = drawingAlign,
                positionType = posType,
                anchorOffsetXPt = offsetXPt,
                anchorOffsetYPt = offsetYPt,
                wrapMode = wrapMode ?: img.wrapMode,
                relativeFromH = relFromH ?: img.relativeFromH,
                relativeFromV = relFromV ?: img.relativeFromV,
                hasExplicitFloatingAlign = hasExplicitAlign,
                wrapDistLeftPt = distLPt,
                wrapDistRightPt = distRPt,
                wrapDistTopPt = distTPt,
                wrapDistBottomPt = distBPt,
                wrapPolygon = validPolygon,
                rotationDeg = rotationDeg,
                cropLeftFrac = cropL,
                cropTopFrac = cropT,
                cropRightFrac = cropR,
                cropBottomFrac = cropB
            )
        }

        // 4. Unsupported Drawing Fallback
        if (graphicUri != null) {
            val label = graphicUri.substringAfterLast('/').ifBlank { "Graphic" }
            return WordBlock.Fallback(
                title = "Unsupported Graphic",
                detail = label,
                widthPt = extentWPt ?: 280f,
                heightPt = extentHPt ?: 64f,
                alignment = drawingAlign,
                positionType = posType,
                anchorOffsetXPt = offsetXPt,
                anchorOffsetYPt = offsetYPt,
                wrapMode = finalWrap,
                relativeFromH = relFromH.orEmpty(),
                relativeFromV = relFromV.orEmpty()
            )
        }
        return null
    }

    internal fun validateWrapPolygon(points: List<WordWrapPolygonPoint>): List<WordWrapPolygonPoint> {
        if (points.size < 3) return emptyList()
        if (points.any { !it.xFrac.isFinite() || !it.yFrac.isFinite() }) return emptyList()
        val dedup = ArrayList<WordWrapPolygonPoint>(points.size)
        for (pt in points) {
            val prev = dedup.lastOrNull()
            if (prev == null || kotlin.math.abs(pt.xFrac - prev.xFrac) > 1e-4f || kotlin.math.abs(pt.yFrac - prev.yFrac) > 1e-4f) {
                dedup.add(pt)
            }
        }
        if (dedup.size > 3) {
            val first = dedup.first()
            val last = dedup.last()
            if (kotlin.math.abs(last.xFrac - first.xFrac) <= 1e-4f && kotlin.math.abs(last.yFrac - first.yFrac) <= 1e-4f) {
                dedup.removeAt(dedup.lastIndex)
            }
        }
        if (dedup.size < 3) return emptyList()
        val minX = dedup.minOf { it.xFrac }
        val maxX = dedup.maxOf { it.xFrac }
        val minY = dedup.minOf { it.yFrac }
        val maxY = dedup.maxOf { it.yFrac }
        if (maxX - minX < 0.01f || maxY - minY < 0.01f) return emptyList()
        return dedup
    }

    private fun parseTextBoxContent(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle>
    ): List<WordBlock.Paragraph> {
        val out = mutableListOf<WordBlock.Paragraph>()
        var tbDepth = 1
        while (tbDepth > 0) {
            val tbEv = parser.next()
            if (tbEv == XmlPullParser.END_DOCUMENT) break
            when (tbEv) {
                XmlPullParser.START_TAG -> {
                    tbDepth++
                    if (parser.localNameCompat() == "p") {
                        val nested = parseParagraph(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                        tbDepth-- // parseParagraph consumes </w:p>
                        if (nested.paragraph.runs.any { it.text.isNotEmpty() } || nested.extraParagraphs.isEmpty()) {
                            out.add(nested.paragraph)
                        }
                        out.addAll(nested.extraParagraphs)
                    }
                }
                XmlPullParser.END_TAG -> tbDepth--
            }
        }
        return out
    }

    private fun parseVmlPictBlock(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle>
    ): WordBlock? {
        var widthPt = 240f
        var heightPt: Float? = null
        var offsetXPt = 0f
        var offsetYPt = 0f
        var posType = WordImagePositionType.INLINE
        var bgColor: Long? = null
        var borderColor: Long? = 0xFF6B7280L
        var borderWidthPt = 0.75f
        var padL = 7.2f
        var padT = 3.6f
        var padR = 7.2f
        var padB = 3.6f
        var imageBlock: WordBlock.Image? = null
        val txbxParagraphs = mutableListOf<WordBlock.Paragraph>()

        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "shape", "rect", "roundrect", "oval" -> {
                            val styleStr = parser.attr("style").orEmpty()
                            styleStr.split(';').forEach { prop ->
                                val parts = prop.split(':', limit = 2)
                                if (parts.size == 2) {
                                    val k = parts[0].trim().lowercase()
                                    val v = parts[1].trim()
                                    when (k) {
                                        "width" -> parseCssLengthPt(v)?.let { widthPt = it.coerceIn(24f, 800f) }
                                        "height" -> parseCssLengthPt(v)?.let { heightPt = it.coerceIn(16f, 1000f) }
                                        "margin-left", "left" -> parseCssLengthPt(v)?.let { offsetXPt = it }
                                        "margin-top", "top" -> parseCssLengthPt(v)?.let { offsetYPt = it }
                                        "position" -> if (v.equals("absolute", ignoreCase = true)) {
                                            posType = WordImagePositionType.FLOATING
                                        }
                                    }
                                }
                            }
                            parser.attr("fillcolor")?.let { fc ->
                                if (!fc.equals("none", ignoreCase = true)) {
                                    bgColor = parseHexColor(fc.removePrefix("#"))
                                }
                            }
                            if (parser.attr("filled")?.equals("f", ignoreCase = true) == true ||
                                parser.attr("filled")?.equals("false", ignoreCase = true) == true
                            ) {
                                bgColor = null
                            }
                            parser.attr("strokecolor")?.let { sc ->
                                if (!sc.equals("none", ignoreCase = true)) {
                                    borderColor = parseHexColor(sc.removePrefix("#")) ?: borderColor
                                }
                            }
                            if (parser.attr("stroked")?.equals("f", ignoreCase = true) == true ||
                                parser.attr("stroked")?.equals("false", ignoreCase = true) == true
                            ) {
                                borderColor = null
                                borderWidthPt = 0f
                            }
                            parser.attr("strokeweight")?.let { sw ->
                                parseCssLengthPt(sw)?.let { borderWidthPt = it.coerceIn(0.4f, 6f) }
                            }
                        }
                        "textbox" -> {
                            val insetStr = parser.attr("inset").orEmpty()
                            if (insetStr.isNotBlank()) {
                                val nums = insetStr.split(',').mapNotNull { parseCssLengthPt(it.trim()) }
                                if (nums.size >= 4) {
                                    padL = nums[0].coerceIn(0f, 48f)
                                    padT = nums[1].coerceIn(0f, 48f)
                                    padR = nums[2].coerceIn(0f, 48f)
                                    padB = nums[3].coerceIn(0f, 48f)
                                }
                            }
                        }
                        "imagedata" -> {
                            val rId = parser.attr("id") ?: parser.attr("relid")
                            if (rId != null) {
                                imageBlock = loadImageFromRel(zip, rels[rId])
                            }
                        }
                        "txbxContent" -> {
                            val parsed = parseTextBoxContent(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                            depth-- // consumed </w:txbxContent>
                            txbxParagraphs.addAll(parsed)
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }

        if (txbxParagraphs.isNotEmpty()) {
            return WordBlock.TextBox(
                paragraphs = txbxParagraphs,
                widthPt = widthPt,
                heightPt = heightPt,
                positionType = posType,
                anchorOffsetXPt = offsetXPt,
                anchorOffsetYPt = offsetYPt,
                wrapMode = if (posType == WordImagePositionType.FLOATING) "wrapSquare" else "inline",
                backgroundColorArgb = bgColor,
                borderColorArgb = borderColor,
                borderWidthPt = borderWidthPt,
                paddingLeftPt = padL,
                paddingRightPt = padR,
                paddingTopPt = padT,
                paddingBottomPt = padB
            )
        }
        return imageBlock
    }

    private fun parseCssLengthPt(raw: String): Float? {
        val s = raw.trim().lowercase()
        return when {
            s.endsWith("pt") -> s.removeSuffix("pt").trim().toFloatOrNull()
            s.endsWith("in") -> s.removeSuffix("in").trim().toFloatOrNull()?.times(72f)
            s.endsWith("cm") -> s.removeSuffix("cm").trim().toFloatOrNull()?.times(28.3465f)
            s.endsWith("mm") -> s.removeSuffix("mm").trim().toFloatOrNull()?.times(2.83465f)
            s.endsWith("px") -> s.removeSuffix("px").trim().toFloatOrNull()?.times(0.75f)
            else -> s.toFloatOrNull()
        }
    }

    private fun parseTable(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): WordBlock.Table {
        val rows = mutableListOf<TableRow>()
        val columnWidthsPt = mutableListOf<Float>()
        var tableBorderColor: Long? = null
        var tableBorderWidthPt = 0.75f
        var tableBorderStyle = WordBorderStyle.SINGLE
        var tableHasBorders = true
        var tableHasExplicitOuterBorder = false
        var tableTopBorder: WordCellBorder? = null
        var tableBottomBorder: WordCellBorder? = null
        var tableLeftBorder: WordCellBorder? = null
        var tableRightBorder: WordCellBorder? = null
        var tableInsideHBorder: WordCellBorder? = null
        var tableInsideVBorder: WordCellBorder? = null
        var tableStyleId: String? = null
        var hasTblLook = false
        var tblLookFirstRow = true
        var tblLookLastRow = true
        var tblLookFirstCol = true
        var tblLookLastCol = true
        var tblLookHBand = true
        var tblLookVBand = true
        var tableAlignment = WordAlignment.LEFT
        var tableIndentLeftPt = 0f
        var tableCellSpacingPt = 0f
        var defaultPadH = 5f
        var defaultPadV = 4f

        var curCells = mutableListOf<TableCell>()
        var curRowRepeatHeader = false
        var curRowMinHeightPt: Float? = null
        var curRowCantSplit = false
        var curCellParas = mutableListOf<WordBlock.Paragraph>()
        var curCellContentBlocks = mutableListOf<WordBlock>()
        var curCellHasMedia = false
        var curCellNestedTables = mutableListOf<WordBlock.Table>()
        var curCellBg: Long? = null
        var curCellWidthPt: Float? = null
        var curCellGridSpan = 1
        var curCellVerticalMerge: String? = null
        var curCellVerticalAlignment = WordVerticalAlignment.TOP
        var curCellBorderColor: Long? = null
        var curCellBorderWidthPt: Float? = null
        var curCellPadL: Float? = null
        var curCellPadR: Float? = null
        var curCellPadT: Float? = null
        var curCellPadB: Float? = null
        var curCellTopBorder: WordCellBorder? = null
        var curCellBottomBorder: WordCellBorder? = null
        var curCellLeftBorder: WordCellBorder? = null
        var curCellRightBorder: WordCellBorder? = null

        var inTablePr = false
        var inTrPr = false
        var inTblBorders = false
        var inTcBorders = false
        var inTblCellMar = false
        var inTcMar = false
        var inCell = false
        var depth = 1

        while (depth > 0) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (val tag = parser.localNameCompat()) {
                        "tblPr" -> inTablePr = true
                        "trPr" -> inTrPr = true
                        "tblBorders" -> if (inTablePr) inTblBorders = true
                        "tblStyle" -> if (inTablePr) tableStyleId = parser.attr("val")
                        "tblLook" -> if (inTablePr) {
                            hasTblLook = true
                            val mask = parser.attr("val")?.toIntOrNull(16)
                            fun parseFlag(attrName: String, bit: Int): Boolean {
                                val raw = parser.attr(attrName)
                                return if (raw != null) {
                                    raw != "0" && !raw.equals("false", ignoreCase = true)
                                } else if (mask != null) {
                                    (mask and bit) != 0
                                } else {
                                    true
                                }
                            }
                            tblLookFirstRow = parseFlag("firstRow", 0x0020)
                            tblLookLastRow = parseFlag("lastRow", 0x0040)
                            tblLookFirstCol = parseFlag("firstColumn", 0x0080)
                            tblLookLastCol = parseFlag("lastColumn", 0x0100)
                            fun parseNoBand(attrName: String, bit: Int): Boolean {
                                val raw = parser.attr(attrName)
                                val disabled = if (raw != null) {
                                    raw != "0" && !raw.equals("false", ignoreCase = true)
                                } else if (mask != null) {
                                    (mask and bit) != 0
                                } else {
                                    false
                                }
                                return !disabled
                            }
                            tblLookHBand = parseNoBand("noHBand", 0x0200)
                            tblLookVBand = parseNoBand("noVBand", 0x0400)
                        }
                        "tcBorders" -> if (inCell) inTcBorders = true
                        "tblCellMar" -> if (inTablePr) inTblCellMar = true
                        "tcMar" -> if (inCell) inTcMar = true
                        "jc" -> if (inTablePr) tableAlignment = parseAlignment(parser.attr("val"))
                        "tblInd" -> if (inTablePr) {
                            parser.attr("w")?.toFloatOrNull()?.let { tableIndentLeftPt = (it / 20f).coerceIn(0f, 180f) }
                        }
                        "tblCellSpacing" -> if (inTablePr) {
                            parser.attr("w")?.toFloatOrNull()?.let { tableCellSpacingPt = (it / 20f).coerceIn(0f, 24f) }
                        }
                        "tblHeader" -> if (inTrPr) {
                            if (parser.attr("val") != "0" && parser.attr("val") != "false") {
                                curRowRepeatHeader = true
                            }
                        }
                        "trHeight" -> if (inTrPr) {
                            parser.attr("val")?.toFloatOrNull()?.let { curRowMinHeightPt = (it / 20f).coerceIn(8f, 600f) }
                        }
                        "cantSplit" -> if (inTrPr) {
                            if (parser.attr("val") != "0" && parser.attr("val") != "false") {
                                curRowCantSplit = true
                            }
                        }
                        "top", "bottom", "left", "right", "insideH", "insideV", "start", "end" -> {
                            if (inTblCellMar || inTcMar) {
                                val marPt = parser.attr("w")?.toFloatOrNull()?.let { (it / 20f).coerceIn(0f, 36f) }
                                if (marPt != null) {
                                    if (inTcMar) {
                                        when (tag) {
                                            "left", "start" -> curCellPadL = marPt
                                            "right", "end" -> curCellPadR = marPt
                                            "top" -> curCellPadT = marPt
                                            "bottom" -> curCellPadB = marPt
                                        }
                                    } else {
                                        when (tag) {
                                            "left", "start", "right", "end" -> defaultPadH = marPt
                                            "top", "bottom" -> defaultPadV = marPt
                                        }
                                    }
                                }
                            } else {
                                val bStyle = parseBorderStyle(parser.attr("val"))
                                val bColor = parseHexColor(parser.attr("color")) ?: resolveColorFromAttributes(parser, theme, isFill = false)
                                val bWidth = parser.attr("sz")?.toFloatOrNull()?.let { (it / 8f).coerceIn(0.25f, 4f) }
                                if (inTblBorders) {
                                    if (tag == "insideH") {
                                        tableInsideHBorder = if (bStyle == WordBorderStyle.NONE) {
                                            WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
                                        } else {
                                            WordCellBorder(
                                                colorArgb = bColor ?: tableBorderColor ?: 0xFFD1D5DBL,
                                                widthPt = bWidth ?: tableBorderWidthPt,
                                                style = bStyle
                                            )
                                        }
                                    } else if (tag == "insideV") {
                                        tableInsideVBorder = if (bStyle == WordBorderStyle.NONE) {
                                            WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
                                        } else {
                                            WordCellBorder(
                                                colorArgb = bColor ?: tableBorderColor ?: 0xFFD1D5DBL,
                                                widthPt = bWidth ?: tableBorderWidthPt,
                                                style = bStyle
                                            )
                                        }
                                    } else {
                                        val outerEdge = if (bStyle == WordBorderStyle.NONE) {
                                            if (!tableHasExplicitOuterBorder) tableHasBorders = false
                                            WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
                                        } else {
                                            tableHasExplicitOuterBorder = true
                                            tableHasBorders = true
                                            if (bColor != null && tableBorderColor == null) tableBorderColor = bColor
                                            if (bWidth != null) tableBorderWidthPt = bWidth
                                            tableBorderStyle = bStyle
                                            WordCellBorder(
                                                colorArgb = bColor ?: tableBorderColor ?: 0xFFD1D5DBL,
                                                widthPt = bWidth ?: tableBorderWidthPt,
                                                style = bStyle
                                            )
                                        }
                                        when (tag) {
                                            "top" -> tableTopBorder = outerEdge
                                            "bottom" -> tableBottomBorder = outerEdge
                                            "left", "start" -> tableLeftBorder = outerEdge
                                            "right", "end" -> tableRightBorder = outerEdge
                                        }
                                    }
                                } else if (inTcBorders) {
                                    val edge = if (bStyle == WordBorderStyle.NONE) {
                                        WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
                                    } else {
                                        WordCellBorder(
                                            colorArgb = bColor ?: tableBorderColor ?: 0xFFD1D5DBL,
                                            widthPt = bWidth ?: tableBorderWidthPt,
                                            style = bStyle
                                        )
                                    }
                                    when (tag) {
                                        "top" -> curCellTopBorder = edge
                                        "bottom" -> curCellBottomBorder = edge
                                        "left", "start" -> curCellLeftBorder = edge
                                        "right", "end" -> curCellRightBorder = edge
                                    }
                                    if (bStyle != WordBorderStyle.NONE) {
                                        if (bColor != null && curCellBorderColor == null) curCellBorderColor = bColor
                                        if (bWidth != null && curCellBorderWidthPt == null) curCellBorderWidthPt = bWidth
                                    }
                                }
                            }
                        }
                        "gridCol" -> {
                            parser.attr("w")?.toFloatOrNull()?.let { columnWidthsPt.add((it / 20f).coerceAtLeast(16f)) }
                        }
                        "tr" -> {
                            curCells = mutableListOf()
                            curRowRepeatHeader = false
                            curRowMinHeightPt = null
                            curRowCantSplit = false
                        }
                        "tc" -> {
                            inCell = true
                            curCellParas = mutableListOf()
                            curCellContentBlocks = mutableListOf()
                            curCellHasMedia = false
                            curCellNestedTables = mutableListOf()
                            curCellBg = null
                            curCellWidthPt = null
                            curCellGridSpan = 1
                            curCellVerticalMerge = null
                            curCellVerticalAlignment = WordVerticalAlignment.TOP
                            curCellBorderColor = null
                            curCellBorderWidthPt = null
                            curCellPadL = null
                            curCellPadR = null
                            curCellPadT = null
                            curCellPadB = null
                            curCellTopBorder = null
                            curCellBottomBorder = null
                            curCellLeftBorder = null
                            curCellRightBorder = null
                        }
                        "tcW" -> {
                            if (inCell) {
                                val type = parser.attr("type")
                                if (type == null || type.equals("dxa", ignoreCase = true)) {
                                    parser.attr("w")?.toFloatOrNull()?.let { curCellWidthPt = (it / 20f).coerceAtLeast(16f) }
                                }
                            }
                        }
                        "gridSpan" -> {
                            if (inCell) {
                                curCellGridSpan = parser.attr("val")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                            }
                        }
                        "vMerge" -> {
                            if (inCell) {
                                curCellVerticalMerge = parser.attr("val")?.lowercase() ?: "continue"
                            }
                        }
                        "vAlign" -> {
                            if (inCell) {
                                curCellVerticalAlignment = parseVerticalAlignment(parser.attr("val"))
                            }
                        }
                        "shd" -> {
                            if (inCell) {
                                curCellBg = resolveColorFromAttributes(parser, theme, isFill = true)
                            }
                        }
                        "tbl" -> {
                            if (inCell) {
                                val nested = parseTable(parser, zip, rels, styles, docDefaults, numberingTypes, theme, tableStyles)
                                depth-- // nested parseTable consumes </w:tbl>
                                curCellNestedTables.add(nested)
                            }
                        }
                        "p" -> {
                            if (inCell) {
                                val parsed = parseParagraph(parser, zip, rels, styles, docDefaults, numberingTypes, theme)
                                depth-- // parseParagraph consumes </w:p>
                                val hasParaText = parsed.paragraph.runs.any { it.text.isNotEmpty() } || parsed.paragraph.bookmarks.isNotEmpty()
                                if (hasParaText || parsed.images.isEmpty()) {
                                    curCellParas.add(parsed.paragraph)
                                }
                                parsed.images.filter { it.positionType == WordImagePositionType.FLOATING }.forEach {
                                    curCellContentBlocks.add(it)
                                    curCellHasMedia = true
                                }
                                if (hasParaText) {
                                    curCellContentBlocks.add(parsed.paragraph)
                                }
                                parsed.images.filter { it.positionType != WordImagePositionType.FLOATING }.forEach {
                                    curCellContentBlocks.add(it)
                                    curCellHasMedia = true
                                }
                                parsed.extraParagraphs.forEach {
                                    curCellParas.add(it)
                                    curCellContentBlocks.add(it)
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "tblBorders" -> inTblBorders = false
                        "tblCellMar" -> inTblCellMar = false
                        "tblPr" -> inTablePr = false
                        "trPr" -> inTrPr = false
                        "tcBorders" -> inTcBorders = false
                        "tcMar" -> inTcMar = false
                        "tc" -> {
                            val cellBorders = if (curCellTopBorder != null || curCellBottomBorder != null ||
                                curCellLeftBorder != null || curCellRightBorder != null
                            ) {
                                WordCellBorders(
                                    top = curCellTopBorder,
                                    bottom = curCellBottomBorder,
                                    left = curCellLeftBorder,
                                    right = curCellRightBorder
                                )
                            } else null
                            curCells.add(
                                TableCell(
                                    paragraphs = curCellParas.toList(),
                                    backgroundColorArgb = curCellBg,
                                    widthPt = curCellWidthPt,
                                    gridSpan = curCellGridSpan,
                                    verticalMerge = curCellVerticalMerge,
                                    verticalAlignment = curCellVerticalAlignment,
                                    borderColorArgb = curCellBorderColor,
                                    borderWidthPt = curCellBorderWidthPt,
                                    nestedTables = curCellNestedTables.toList(),
                                    paddingLeftPt = curCellPadL,
                                    paddingRightPt = curCellPadR,
                                    paddingTopPt = curCellPadT,
                                    paddingBottomPt = curCellPadB,
                                    borders = cellBorders,
                                    contentBlocks = if (curCellHasMedia) curCellContentBlocks.toList() else emptyList(),
                                    directBorders = cellBorders,
                                    directBackgroundColorArgb = curCellBg
                                )
                            )
                            inCell = false
                        }
                        "tr" -> {
                            if (curCells.isNotEmpty()) {
                                rows.add(
                                    TableRow(
                                        cells = curCells.toList(),
                                        isHeader = rows.isEmpty() || curRowRepeatHeader,
                                        repeatOnNewPage = curRowRepeatHeader,
                                        minHeightPt = curRowMinHeightPt,
                                        cantSplit = curRowCantSplit
                                    )
                                )
                            }
                        }
                    }
                    depth--
                }
            }
        }
        val resolvedStyle = resolveTableStyle(tableStyleId, tableStyles)
        val finalTopBorder = tableTopBorder ?: resolvedStyle?.outerBorders?.top
        val finalBottomBorder = tableBottomBorder ?: resolvedStyle?.outerBorders?.bottom
        val finalLeftBorder = tableLeftBorder ?: resolvedStyle?.outerBorders?.left
        val finalRightBorder = tableRightBorder ?: resolvedStyle?.outerBorders?.right
        val finalInsideHBorder = tableInsideHBorder ?: resolvedStyle?.insideHBorder
        val finalInsideVBorder = tableInsideVBorder ?: resolvedStyle?.insideVBorder

        if (!tableHasExplicitOuterBorder && resolvedStyle != null) {
            val outerEdges = listOfNotNull(finalTopBorder, finalBottomBorder, finalLeftBorder, finalRightBorder)
            val firstVisible = outerEdges.firstOrNull { it.style != WordBorderStyle.NONE }
            if (firstVisible != null) {
                tableHasBorders = true
                if (tableBorderColor == null) tableBorderColor = firstVisible.colorArgb
                tableBorderWidthPt = firstVisible.widthPt
                tableBorderStyle = firstVisible.style
            } else if (outerEdges.isNotEmpty() && outerEdges.all { it.style == WordBorderStyle.NONE }) {
                tableHasBorders = false
            }
        }

        val hasConditionals = resolvedStyle != null && (
            resolvedStyle.firstRow != null || resolvedStyle.lastRow != null ||
            resolvedStyle.firstCol != null || resolvedStyle.lastCol != null ||
            resolvedStyle.band1Horz != null || resolvedStyle.band2Horz != null ||
            resolvedStyle.band1Vert != null || resolvedStyle.band2Vert != null ||
            resolvedStyle.nwCell != null || resolvedStyle.neCell != null ||
            resolvedStyle.swCell != null || resolvedStyle.seCell != null
        )
        val finalRows = if (hasConditionals && resolvedStyle != null && rows.isNotEmpty()) {
            val rowBandOffset = if (tblLookFirstRow && resolvedStyle.firstRow != null) 1 else 0
            val colBandOffset = if (tblLookFirstCol && resolvedStyle.firstCol != null) 1 else 0
            val rowBandSize = (resolvedStyle.rowBandSize ?: 1).coerceAtLeast(1)
            val colBandSize = (resolvedStyle.colBandSize ?: 1).coerceAtLeast(1)
            val totalGridCols = rows.maxOfOrNull { row -> row.cells.sumOf { it.gridSpan.coerceAtLeast(1) } } ?: 0

            fun findCellAtGridCol(r: Int, targetGridCol: Int): Int? {
                if (r !in rows.indices || targetGridCol < 0) return null
                var colStart = 0
                rows[r].cells.forEachIndexed { idx, c ->
                    val span = c.gridSpan.coerceAtLeast(1)
                    if (targetGridCol in colStart until (colStart + span)) return idx
                    colStart += span
                }
                return null
            }

            fun findBottomCornerOwner(targetGridCol: Int): Pair<Int, Int>? {
                var r = rows.lastIndex
                var cIdx = findCellAtGridCol(r, targetGridCol) ?: return null
                while (r > 0 && rows[r].cells[cIdx].verticalMerge == "continue") {
                    r--
                    cIdx = findCellAtGridCol(r, targetGridCol) ?: break
                }
                return r to cIdx
            }

            val nwCoord = if (tblLookFirstRow && tblLookFirstCol && resolvedStyle.nwCell != null && totalGridCols > 0) {
                findCellAtGridCol(0, 0)?.let { 0 to it }
            } else null
            val neCoord = if (tblLookFirstRow && tblLookLastCol && resolvedStyle.neCell != null && totalGridCols > 0) {
                findCellAtGridCol(0, totalGridCols - 1)?.let { 0 to it }
            } else null
            val swCoord = if (tblLookLastRow && tblLookFirstCol && resolvedStyle.swCell != null && totalGridCols > 0) {
                findBottomCornerOwner(0)
            } else null
            val seCoord = if (tblLookLastRow && tblLookLastCol && resolvedStyle.seCell != null && totalGridCols > 0) {
                findBottomCornerOwner(totalGridCols - 1)
            } else null

            fun findRowBottomIndex(rowIndex: Int, colStart: Int, cell: TableCell): Int {
                if (cell.verticalMerge != "restart") return rowIndex
                var r = rowIndex + 1
                while (r < rows.size) {
                    val idx = findCellAtGridCol(r, colStart) ?: break
                    if (rows[r].cells[idx].verticalMerge != "continue") break
                    r++
                }
                return r - 1
            }

            fun projectCondBorders(
                cond: WordTableStyleConditional,
                rowIndex: Int,
                rowBottom: Int,
                colStart: Int,
                colEnd: Int,
                hasTopNeighbor: Boolean,
                hasBottomNeighbor: Boolean,
                hasLeftNeighbor: Boolean,
                hasRightNeighbor: Boolean
            ): WordCellBorders? {
                val tb = cond.tableBorders
                val projected = if (tb != null) {
                    val topEdge = if ((rowIndex == 0 && tableTopBorder != null) || (rowIndex > 0 && tableInsideHBorder != null)) {
                        null
                    } else if (hasTopNeighbor) tb.insideH else tb.top
                    val bottomEdge = if ((rowBottom == rows.lastIndex && tableBottomBorder != null) || (rowBottom < rows.lastIndex && tableInsideHBorder != null)) {
                        null
                    } else if (hasBottomNeighbor) tb.insideH else tb.bottom
                    val leftEdge = if ((colStart == 0 && tableLeftBorder != null) || (colStart > 0 && tableInsideVBorder != null)) {
                        null
                    } else if (hasLeftNeighbor) tb.insideV else tb.left
                    val rightEdge = if ((colEnd == totalGridCols - 1 && tableRightBorder != null) || (colEnd < totalGridCols - 1 && tableInsideVBorder != null)) {
                        null
                    } else if (hasRightNeighbor) tb.insideV else tb.right
                    if (topEdge != null || bottomEdge != null || leftEdge != null || rightEdge != null) {
                        WordCellBorders(top = topEdge, bottom = bottomEdge, left = leftEdge, right = rightEdge)
                    } else null
                } else null
                return mergeCellBorders(projected, cond.borders)
            }

            rows.mapIndexed { rowIndex, row ->
                val isFirstRow = rowIndex == 0 && tblLookFirstRow
                val isLastRow = rowIndex == rows.lastIndex && tblLookLastRow
                val horzBandActive = tblLookHBand &&
                    !(isFirstRow && resolvedStyle.firstRow != null) &&
                    !(isLastRow && resolvedStyle.lastRow != null) &&
                    (resolvedStyle.band1Horz != null || resolvedStyle.band2Horz != null)
                val horzBandGroup = if (horzBandActive) ((rowIndex - rowBandOffset).coerceAtLeast(0)) / rowBandSize else -1
                val horzBandCond = if (horzBandActive) {
                    if (horzBandGroup % 2 == 0) resolvedStyle.band1Horz else resolvedStyle.band2Horz
                } else null
                val horzBandStart = if (horzBandActive) rowBandOffset + horzBandGroup * rowBandSize else rowIndex
                val horzBandEnd = if (horzBandActive) {
                    val maxEnd = if (tblLookLastRow && resolvedStyle.lastRow != null) rows.lastIndex - 1 else rows.lastIndex
                    (horzBandStart + rowBandSize - 1).coerceAtMost(maxEnd)
                } else rowIndex

                var gridColCursor = 0
                val updatedCells = row.cells.mapIndexed { colIndex, cell ->
                    val span = cell.gridSpan.coerceAtLeast(1)
                    val colStart = gridColCursor
                    val colEnd = colStart + span - 1
                    gridColCursor += span
                    val rowBottom = findRowBottomIndex(rowIndex, colStart, cell)

                    val isFirstCol = colStart == 0 && tblLookFirstCol
                    val isLastCol = totalGridCols > 0 && colEnd == totalGridCols - 1 && tblLookLastCol
                    val vertBandActive = tblLookVBand &&
                        !(isFirstCol && resolvedStyle.firstCol != null) &&
                        !(isLastCol && resolvedStyle.lastCol != null) &&
                        (resolvedStyle.band1Vert != null || resolvedStyle.band2Vert != null)
                    val vertBandGroup = if (vertBandActive) ((colStart - colBandOffset).coerceAtLeast(0)) / colBandSize else -1
                    val vertBandCond = if (vertBandActive) {
                        if (vertBandGroup % 2 == 0) resolvedStyle.band1Vert else resolvedStyle.band2Vert
                    } else null
                    val vertBandStart = if (vertBandActive) colBandOffset + vertBandGroup * colBandSize else colStart
                    val vertBandEnd = if (vertBandActive) {
                        val maxEnd = if (tblLookLastCol && resolvedStyle.lastCol != null) totalGridCols - 2 else totalGridCols - 1
                        (vertBandStart + colBandSize - 1).coerceAtMost(maxEnd)
                    } else colEnd

                    val coord = rowIndex to colIndex
                    var condBorders: WordCellBorders? = null
                    var condShading: Long? = null

                    if (vertBandCond != null) {
                        condBorders = mergeCellBorders(
                            condBorders,
                            projectCondBorders(
                                vertBandCond, rowIndex, rowBottom, colStart, colEnd,
                                hasTopNeighbor = rowIndex > 0,
                                hasBottomNeighbor = rowBottom < rows.lastIndex,
                                hasLeftNeighbor = colStart > vertBandStart,
                                hasRightNeighbor = colEnd < vertBandEnd
                            )
                        )
                        if (vertBandCond.shadingArgb != null) condShading = vertBandCond.shadingArgb
                    }
                    if (horzBandCond != null) {
                        condBorders = mergeCellBorders(
                            condBorders,
                            projectCondBorders(
                                horzBandCond, rowIndex, rowBottom, colStart, colEnd,
                                hasTopNeighbor = rowIndex > horzBandStart,
                                hasBottomNeighbor = rowBottom < horzBandEnd,
                                hasLeftNeighbor = colStart > 0,
                                hasRightNeighbor = colEnd < totalGridCols - 1
                            )
                        )
                        if (horzBandCond.shadingArgb != null) condShading = horzBandCond.shadingArgb
                    }
                    if (isFirstCol && resolvedStyle.firstCol != null) {
                        val c = resolvedStyle.firstCol
                        condBorders = mergeCellBorders(
                            condBorders,
                            projectCondBorders(
                                c, rowIndex, rowBottom, colStart, colEnd,
                                hasTopNeighbor = rowIndex > 0,
                                hasBottomNeighbor = rowBottom < rows.lastIndex,
                                hasLeftNeighbor = false,
                                hasRightNeighbor = false
                            )
                        )
                        if (c.shadingArgb != null) condShading = c.shadingArgb
                    }
                    if (isLastCol && resolvedStyle.lastCol != null) {
                        val c = resolvedStyle.lastCol
                        condBorders = mergeCellBorders(
                            condBorders,
                            projectCondBorders(
                                c, rowIndex, rowBottom, colStart, colEnd,
                                hasTopNeighbor = rowIndex > 0,
                                hasBottomNeighbor = rowBottom < rows.lastIndex,
                                hasLeftNeighbor = false,
                                hasRightNeighbor = false
                            )
                        )
                        if (c.shadingArgb != null) condShading = c.shadingArgb
                    }
                    if (isLastRow && resolvedStyle.lastRow != null) {
                        val c = resolvedStyle.lastRow
                        condBorders = mergeCellBorders(
                            condBorders,
                            projectCondBorders(
                                c, rowIndex, rowBottom, colStart, colEnd,
                                hasTopNeighbor = false,
                                hasBottomNeighbor = false,
                                hasLeftNeighbor = colStart > 0,
                                hasRightNeighbor = colEnd < totalGridCols - 1
                            )
                        )
                        if (c.shadingArgb != null) condShading = c.shadingArgb
                    }
                    if (isFirstRow && resolvedStyle.firstRow != null) {
                        val c = resolvedStyle.firstRow
                        condBorders = mergeCellBorders(
                            condBorders,
                            projectCondBorders(
                                c, rowIndex, rowBottom, colStart, colEnd,
                                hasTopNeighbor = false,
                                hasBottomNeighbor = false,
                                hasLeftNeighbor = colStart > 0,
                                hasRightNeighbor = colEnd < totalGridCols - 1
                            )
                        )
                        if (c.shadingArgb != null) condShading = c.shadingArgb
                    }
                    if (seCoord == coord && resolvedStyle.seCell != null) {
                        val c = resolvedStyle.seCell
                        condBorders = mergeCellBorders(condBorders, projectCondBorders(c, rowIndex, rowBottom, colStart, colEnd, false, false, false, false))
                        if (c.shadingArgb != null) condShading = c.shadingArgb
                    }
                    if (swCoord == coord && resolvedStyle.swCell != null) {
                        val c = resolvedStyle.swCell
                        condBorders = mergeCellBorders(condBorders, projectCondBorders(c, rowIndex, rowBottom, colStart, colEnd, false, false, false, false))
                        if (c.shadingArgb != null) condShading = c.shadingArgb
                    }
                    if (neCoord == coord && resolvedStyle.neCell != null) {
                        val c = resolvedStyle.neCell
                        condBorders = mergeCellBorders(condBorders, projectCondBorders(c, rowIndex, rowBottom, colStart, colEnd, false, false, false, false))
                        if (c.shadingArgb != null) condShading = c.shadingArgb
                    }
                    if (nwCoord == coord && resolvedStyle.nwCell != null) {
                        val c = resolvedStyle.nwCell
                        condBorders = mergeCellBorders(condBorders, projectCondBorders(c, rowIndex, rowBottom, colStart, colEnd, false, false, false, false))
                        if (c.shadingArgb != null) condShading = c.shadingArgb
                    }

                    if (condBorders == null && condShading == null) {
                        cell
                    } else {
                        val mergedBorders = mergeCellBorders(condBorders, cell.borders)
                        val mergedBg = cell.directBackgroundColorArgb ?: condShading ?: cell.backgroundColorArgb
                        if (mergedBorders != cell.borders || mergedBg != cell.backgroundColorArgb || condShading != cell.conditionalBackgroundColorArgb) {
                            cell.copy(
                                borders = mergedBorders,
                                backgroundColorArgb = mergedBg,
                                conditionalBackgroundColorArgb = condShading
                            )
                        } else {
                            cell
                        }
                    }
                }
                row.copy(cells = updatedCells)
            }
        } else {
            rows
        }

        return WordBlock.Table(
            rows = finalRows,
            columnWidthsPt = columnWidthsPt,
            borderColorArgb = tableBorderColor ?: 0xFFD1D5DBL,
            borderWidthPt = tableBorderWidthPt,
            hasBorders = tableHasBorders,
            alignment = tableAlignment,
            indentLeftPt = tableIndentLeftPt,
            cellSpacingPt = tableCellSpacingPt,
            defaultCellPaddingH = defaultPadH,
            defaultCellPaddingV = defaultPadV,
            borderStyle = tableBorderStyle,
            insideHBorder = finalInsideHBorder,
            insideVBorder = finalInsideVBorder,
            outerBorders = if (finalTopBorder != null || finalBottomBorder != null ||
                finalLeftBorder != null || finalRightBorder != null
            ) {
                WordCellBorders(
                    top = finalTopBorder,
                    bottom = finalBottomBorder,
                    left = finalLeftBorder,
                    right = finalRightBorder
                )
            } else null,
            tableStyleId = tableStyleId,
            tableLook = if (hasTblLook) {
                WordTableLook(
                    firstRow = tblLookFirstRow,
                    lastRow = tblLookLastRow,
                    firstColumn = tblLookFirstCol,
                    lastColumn = tblLookLastCol,
                    noHBand = !tblLookHBand,
                    noVBand = !tblLookVBand
                )
            } else null,
            directOuterBorders = if (tableTopBorder != null || tableBottomBorder != null ||
                tableLeftBorder != null || tableRightBorder != null
            ) {
                WordCellBorders(
                    top = tableTopBorder,
                    bottom = tableBottomBorder,
                    left = tableLeftBorder,
                    right = tableRightBorder
                )
            } else null,
            directInsideHBorder = tableInsideHBorder,
            directInsideVBorder = tableInsideVBorder
        )
    }

    private fun parseBorderStyle(v: String?): WordBorderStyle = when (v?.lowercase()) {
        "none", "nil" -> WordBorderStyle.NONE
        "double", "triple" -> WordBorderStyle.DOUBLE
        "dashed", "dashdotstroked", "dotdash", "dashsmallgap" -> WordBorderStyle.DASHED
        "dotted" -> WordBorderStyle.DOTTED
        else -> WordBorderStyle.SINGLE
    }

    private fun parseSectionProperties(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo,
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): WordSectionProperties {
        var pw = 595f
        var ph = 842f
        var ml = 54f
        var mr = 54f
        var mt = 54f
        var mb = 54f
        var borderColor: Long? = null
        var cols = 1
        var breakType = WordSectionBreakType.NEXT_PAGE
        var secHeader: WordHeaderFooterContent? = null
        var secFooter: WordHeaderFooterContent? = null
        var firstHeader: WordHeaderFooterContent? = null
        var evenHeader: WordHeaderFooterContent? = null
        var firstFooter: WordHeaderFooterContent? = null
        var evenFooter: WordHeaderFooterContent? = null
        var differentFirstPage = false
        var depth = 1
        while (depth > 0) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "pgSz" -> {
                            parser.attr("w")?.toFloatOrNull()?.let { pw = (it / 20f).coerceIn(250f, 1400f) }
                            parser.attr("h")?.toFloatOrNull()?.let { ph = (it / 20f).coerceIn(250f, 1800f) }
                            val orient = parser.attr("orient")
                            if (orient.equals("landscape", ignoreCase = true) && pw < ph) {
                                val tmp = pw
                                pw = ph
                                ph = tmp
                            }
                        }
                        "pgMar" -> {
                            parser.attr("left")?.toFloatOrNull()?.let { ml = (it / 20f).coerceIn(18f, 144f) }
                            parser.attr("right")?.toFloatOrNull()?.let { mr = (it / 20f).coerceIn(18f, 144f) }
                            parser.attr("top")?.toFloatOrNull()?.let { mt = (it / 20f).coerceIn(18f, 144f) }
                            parser.attr("bottom")?.toFloatOrNull()?.let { mb = (it / 20f).coerceIn(18f, 144f) }
                        }
                        "type" -> {
                            breakType = when (parser.attr("val")?.lowercase()) {
                                "continuous" -> WordSectionBreakType.CONTINUOUS
                                "evenpage" -> WordSectionBreakType.EVEN_PAGE
                                "oddpage" -> WordSectionBreakType.ODD_PAGE
                                else -> WordSectionBreakType.NEXT_PAGE
                            }
                        }
                        "titlePg" -> {
                            val v = parser.attr("val")?.lowercase()
                            differentFirstPage = (v == null || (v != "0" && v != "false" && v != "off"))
                        }
                        "headerReference" -> {
                            val rId = parser.attr("id")
                            val refType = parser.attr("type")?.lowercase() ?: "default"
                            if (rId != null) {
                                rels[rId]?.let { target ->
                                    parseHeaderFooterEntry(zip, target, styles, docDefaults, numberingTypes, theme, tableStyles)?.let { parsed ->
                                        when (refType) {
                                            "first" -> firstHeader = parsed
                                            "even" -> evenHeader = parsed
                                            else -> secHeader = parsed
                                        }
                                    }
                                }
                            }
                        }
                        "footerReference" -> {
                            val rId = parser.attr("id")
                            val refType = parser.attr("type")?.lowercase() ?: "default"
                            if (rId != null) {
                                rels[rId]?.let { target ->
                                    parseHeaderFooterEntry(zip, target, styles, docDefaults, numberingTypes, theme, tableStyles)?.let { parsed ->
                                        when (refType) {
                                            "first" -> firstFooter = parsed
                                            "even" -> evenFooter = parsed
                                            else -> secFooter = parsed
                                        }
                                    }
                                }
                            }
                        }
                        "top", "left", "bottom", "right" -> {
                            val v = parser.attr("val")
                            if (!v.isNullOrBlank() && !v.equals("none", ignoreCase = true) && !v.equals("nil", ignoreCase = true)) {
                                borderColor = parseHexColor(parser.attr("color")) ?: borderColor ?: 0xFFCBD5E1L
                            }
                        }
                        "cols" -> {
                            parser.attr("num")?.toIntOrNull()?.let { cols = it.coerceIn(1, 4) }
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return WordSectionProperties(
            pageWidthPt = pw,
            pageHeightPt = ph,
            marginLeftPt = ml,
            marginRightPt = mr,
            marginTopPt = mt,
            marginBottomPt = mb,
            breakType = breakType,
            columnCount = cols,
            pageBorderColorArgb = borderColor,
            headerContent = secHeader,
            footerContent = secFooter,
            differentFirstPage = differentFirstPage,
            firstHeaderContent = firstHeader,
            evenHeaderContent = evenHeader,
            firstFooterContent = firstFooter,
            evenFooterContent = evenFooter
        )
    }

    private fun parseWatermarkFromHeaders(zip: ZipFile): String {
        val entries = zip.entries().asSequence()
            .filter { it.name.startsWith("word/header") && it.name.endsWith(".xml") }
            .toList()
        for (entry in entries) {
            runCatching {
                zip.getInputStream(entry).use { input ->
                    val parser = newXmlParser(input)
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "textpath") {
                            val str = parser.attr("string")?.trim()
                            if (!str.isNullOrBlank()) return str
                        }
                        event = parser.next()
                    }
                }
            }
        }
        return ""
    }

    private fun parseNotes(zip: ZipFile, entryName: String, tagName: String): List<WordBlock.Paragraph> {
        val entry = zip.getEntry(entryName) ?: return emptyList()
        val notes = mutableListOf<WordBlock.Paragraph>()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var noteIndex = 1
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.localNameCompat() == tagName) {
                        val id = parser.attr("id")?.toIntOrNull()
                        val type = parser.attr("type")
                        if (type == null && (id == null || id > 0)) {
                            val sb = StringBuilder()
                            var d = 1
                            while (d > 0) {
                                val ev = parser.next()
                                if (ev == XmlPullParser.END_DOCUMENT) break
                                when (ev) {
                                    XmlPullParser.START_TAG -> {
                                        d++
                                        if (parser.localNameCompat() == "t") {
                                            sb.append(parser.nextText())
                                            d--
                                        }
                                    }
                                    XmlPullParser.END_TAG -> d--
                                }
                            }
                            val text = sb.toString().trim()
                            if (text.isNotEmpty()) {
                                notes.add(
                                    WordBlock.Paragraph(
                                        runs = listOf(
                                            WordTextRun(text = "${noteIndex++}. ", isBold = true, fontSizeSp = 10f, colorArgb = 0xFF4B5563L),
                                            WordTextRun(text = text, fontSizeSp = 10f, colorArgb = 0xFF4B5563L)
                                        ),
                                        spaceAfterPt = 3f
                                    )
                                )
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return notes
    }

    private fun loadImageFromRel(zip: ZipFile, target: String?): WordBlock.Image? {
        if (target.isNullOrBlank()) return null
        val normalized = if (target.startsWith("/")) target.drop(1) else if (target.startsWith("word/")) target else "word/$target"
        val entry = zip.getEntry(normalized) ?: return null
        return runCatching {
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            if (bytes.isEmpty()) return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            val w = opts.outWidth.takeIf { it > 0 }?.toFloat() ?: 320f
            val h = opts.outHeight.takeIf { it > 0 }?.toFloat() ?: 200f
            val maxW = 440f
            val scale = if (w > maxW) maxW / w else 1f
            WordBlock.Image(
                imageBytes = bytes,
                extension = normalized.substringAfterLast('.', "png"),
                widthPt = w * scale,
                heightPt = h * scale
            )
        }.getOrNull()
    }

    private fun newXmlParser(input: InputStream): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newPullParser().apply {
            setInput(input, "UTF-8")
        }
    }

    private fun XmlPullParser.localNameCompat(): String =
        (this.name ?: "").substringAfter(':')

    private fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) {
            val attrName = getAttributeName(i).substringAfter(':')
            if (attrName == localName) return getAttributeValue(i)
        }
        return null
    }

    private fun inferHeadingLevel(name: String, styleId: String): Int {
        val combined = "$name $styleId".lowercase()
        return when {
            combined.contains("title") -> 1
            combined.contains("heading1") || combined.contains("heading 1") -> 1
            combined.contains("heading2") || combined.contains("heading 2") -> 2
            combined.contains("heading3") || combined.contains("heading 3") -> 3
            combined.contains("heading4") || combined.contains("heading 4") -> 4
            combined.contains("subtitle") -> 2
            else -> 0
        }
    }

    private fun parseAlignment(v: String?): WordAlignment = when (v?.lowercase()) {
        "center" -> WordAlignment.CENTER
        "right", "end" -> WordAlignment.RIGHT
        "both", "distribute" -> WordAlignment.JUSTIFY
        else -> WordAlignment.LEFT
    }

    private fun parseHexColor(hex: String?): Long? {
        if (hex.isNullOrBlank() || hex.equals("auto", ignoreCase = true)) return null
        val clean = hex.removePrefix("#")
        if (clean.length != 6) return null
        return runCatching { 0xFF000000L or clean.toLong(16) }.getOrNull()
    }

    private fun parseCoreProperties(zip: ZipFile): Pair<String, String> {
        val entry = zip.getEntry("docProps/core.xml") ?: return "" to ""
        var author = ""
        var subject = ""
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        when (parser.localNameCompat()) {
                            "creator" -> author = parser.nextText().trim()
                            "subject" -> subject = parser.nextText().trim()
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return author to subject
    }

    private fun parseNamedHighlight(name: String?): Long? = when (name?.lowercase()) {
        "yellow" -> 0x99FFEB3BL
        "green" -> 0x88A5D6A7L
        "cyan" -> 0x8880DEEAL
        "magenta" -> 0x88F48FB1L
        "blue" -> 0x8890CAF9L
        "red" -> 0x88EF9A9AL
        else -> null
    }

    private fun resolveFontFromAttributes(parser: XmlPullParser, theme: WordThemeInfo): Pair<String, String>? {
        val asciiTheme = parser.attr("asciiTheme") ?: parser.attr("hAnsiTheme")
        val rawName = parser.attr("ascii")
            ?: parser.attr("hAnsi")
            ?: parser.attr("cs")
            ?: parser.attr("eastAsia")
            ?: when {
                asciiTheme?.startsWith("major", ignoreCase = true) == true -> theme.majorFont
                asciiTheme?.startsWith("minor", ignoreCase = true) == true -> theme.minorFont
                else -> null
            }
        if (rawName.isNullOrBlank()) return null
        val family = when {
            rawName.contains("Times", ignoreCase = true) ||
                rawName.contains("Georgia", ignoreCase = true) ||
                rawName.contains("Cambria", ignoreCase = true) ||
                rawName.contains("Garamond", ignoreCase = true) ||
                rawName.contains("Serif", ignoreCase = true) -> "Serif"
            rawName.contains("Courier", ignoreCase = true) ||
                rawName.contains("Consolas", ignoreCase = true) ||
                rawName.contains("Mono", ignoreCase = true) -> "Mono"
            else -> "Sans"
        }
        return family to rawName
    }

    private fun resolveColorFromAttributes(
        parser: XmlPullParser,
        theme: WordThemeInfo,
        isFill: Boolean
    ): Long? {
        val directHex = if (isFill) parser.attr("fill") else parser.attr("val")
        parseHexColor(directHex)?.let { return it }

        val themeKey = if (isFill) parser.attr("themeFill") else parser.attr("themeColor")
        if (themeKey.isNullOrBlank()) return null
        val mappedKey = when (themeKey.lowercase()) {
            "text1" -> "dk1"
            "background1" -> "lt1"
            "text2" -> "dk2"
            "background2" -> "lt2"
            else -> themeKey.lowercase()
        }
        val baseColor = theme.colors[mappedKey] ?: return null
        val tint = if (isFill) parser.attr("themeFillTint") else parser.attr("themeTint")
        val shade = if (isFill) parser.attr("themeFillShade") else parser.attr("themeShade")
        return applyTintAndShade(baseColor, tint, shade)
    }

    private fun applyTintAndShade(argb: Long, tintHex: String?, shadeHex: String?): Long {
        var r = ((argb shr 16) and 0xFF).toInt()
        var g = ((argb shr 8) and 0xFF).toInt()
        var b = (argb and 0xFF).toInt()

        tintHex?.toIntOrNull(16)?.let { t ->
            val factor = t.coerceIn(0, 255) / 255f
            r = (r + (255 - r) * (1f - factor)).toInt().coerceIn(0, 255)
            g = (g + (255 - g) * (1f - factor)).toInt().coerceIn(0, 255)
            b = (b + (255 - b) * (1f - factor)).toInt().coerceIn(0, 255)
        }
        shadeHex?.toIntOrNull(16)?.let { s ->
            val factor = s.coerceIn(0, 255) / 255f
            r = (r * factor).toInt().coerceIn(0, 255)
            g = (g * factor).toInt().coerceIn(0, 255)
            b = (b * factor).toInt().coerceIn(0, 255)
        }
        return (0xFF000000L) or ((r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong())
    }

    private fun extractFieldAnchor(rawInstr: String): String? {
        val trimmed = rawInstr.trim()
        if (trimmed.isEmpty()) return null
        val hyperlinkMatch = Regex("""HYPERLINK\s+\\l\s+"?([^"\s]+)"?""", RegexOption.IGNORE_CASE).find(trimmed)
        if (hyperlinkMatch != null) return hyperlinkMatch.groupValues[1].trim().takeIf { it.isNotEmpty() }
        val pageRefMatch = Regex("""PAGEREF\s+"?([^"\s\\]+)"?""", RegexOption.IGNORE_CASE).find(trimmed)
        if (pageRefMatch != null) return pageRefMatch.groupValues[1].trim().takeIf { it.isNotEmpty() }
        return null
    }

    private fun parseVerticalAlignment(v: String?): WordVerticalAlignment = when (v?.lowercase()) {
        "center", "middle" -> WordVerticalAlignment.CENTER
        "bottom" -> WordVerticalAlignment.BOTTOM
        else -> WordVerticalAlignment.TOP
    }
}
