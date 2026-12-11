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
        val styles: Map<String, StyleDefaults>
    )

    fun parse(file: File): Result<WordDocumentModel> = runCatching {
        ZipFile(file).use { zip ->
            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IllegalArgumentException("Invalid DOCX: missing word/document.xml")

            val rels = parseRelationships(zip, "word/_rels/document.xml.rels")
            val theme = parseTheme(zip)
            val styleBundle = parseStyles(zip, theme)
            val styles = styleBundle.styles
            val docDefaults = styleBundle.docDefaults
            val numberingTypes = parseNumbering(zip)
            val headerContent = parseHeaderFooterRich(zip, "word/header", styles, docDefaults, numberingTypes, theme)
            val footerContent = parseHeaderFooterRich(zip, "word/footer", styles, docDefaults, numberingTypes, theme)
            val headerText = headerContent.paragraphs.joinToString("\n") { it.plainText() }.trim()
            val footerText = footerContent.paragraphs.joinToString("\n") { it.plainText() }.trim()
            val watermarkText = parseWatermarkFromHeaders(zip)
            val (docAuthor, docSubject) = parseCoreProperties(zip)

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

            zip.getInputStream(docEntry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        when (parser.localNameCompat()) {
                            "p" -> {
                                val parsed = parseParagraph(parser, zip, rels, styles, docDefaults, numberingTypes, theme)
                                if (parsed.hasPageBreak) {
                                    blocks.add(WordBlock.PageBreak())
                                }
                                parsed.images.filter { it.positionType == WordImagePositionType.FLOATING }.forEach { blocks.add(it) }
                                if (parsed.paragraph.runs.any { it.text.isNotEmpty() } || parsed.paragraph.headingLevel > 0) {
                                    blocks.add(parsed.paragraph)
                                }
                                parsed.images.filter { it.positionType != WordImagePositionType.FLOATING }.forEach { blocks.add(it) }
                                parsed.extraParagraphs.forEach { blocks.add(it) }
                                parsed.sectionProperties?.let { sp ->
                                    if (firstSectionProps == null) firstSectionProps = sp
                                    blocks.add(WordBlock.SectionBreak(sectionProperties = sp))
                                }
                            }
                            "tbl" -> {
                                blocks.add(parseTable(parser, zip, rels, styles, docDefaults, numberingTypes, theme))
                            }
                            "sectPr" -> {
                                val sect = parseSectionProperties(parser, zip, rels, styles, docDefaults, numberingTypes, theme)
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
                finalSectionProperties = finalSectionProps
            )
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

    private fun parseStyles(zip: ZipFile, theme: WordThemeInfo): DocStyleBundle {
        val map = mutableMapOf<String, StyleDefaults>()
        var docDefaults = StyleDefaults()
        val entry = zip.getEntry("word/styles.xml") ?: return DocStyleBundle(docDefaults, map)
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var inDocDefaults = false
                var curStyleId: String? = null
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

                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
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
                                }
                                "name" -> {
                                    val nameVal = parser.attr("val") ?: ""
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
                                "style" -> {
                                    if (curStyleId != null) {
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
                                    }
                                }
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return DocStyleBundle(docDefaults, map)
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
        theme: WordThemeInfo
    ): WordHeaderFooterContent {
        val entries = zip.entries().toList()
            .filter { it.name.startsWith(prefix) && it.name.endsWith(".xml") }
            .sortedBy { it.name }
        return parseHeaderFooterEntries(entries.take(2), zip, styles, docDefaults, numberingTypes, theme)
    }

    private fun parseHeaderFooterEntry(
        zip: ZipFile,
        target: String,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo
    ): WordHeaderFooterContent? {
        val normalized = if (target.startsWith("/")) target.drop(1) else if (target.startsWith("word/")) target else "word/$target"
        val entry = zip.getEntry(normalized) ?: return null
        return parseHeaderFooterEntries(listOf(entry), zip, styles, docDefaults, numberingTypes, theme)
    }

    private fun parseHeaderFooterEntries(
        entries: List<java.util.zip.ZipEntry>,
        zip: ZipFile,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo
    ): WordHeaderFooterContent {
        val paragraphs = mutableListOf<WordBlock.Paragraph>()
        val images = mutableListOf<WordBlock.Image>()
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
                                        theme = theme
                                    )
                                    tbl.rows.forEach { row ->
                                        row.cells.forEach { cell ->
                                            cell.paragraphs.forEach { p ->
                                                if (p.runs.any { it.text.isNotEmpty() }) paragraphs.add(p)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        event = parser.next()
                    }
                }
            }
        }
        return WordHeaderFooterContent(paragraphs = paragraphs, images = images)
    }

    private data class ParsedParagraph(
        val paragraph: WordBlock.Paragraph,
        val images: List<WordBlock.Image>,
        val hasPageBreak: Boolean,
        val extraParagraphs: List<WordBlock.Paragraph> = emptyList(),
        val sectionProperties: WordSectionProperties? = null
    )

    private fun parseParagraph(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo
    ): ParsedParagraph {
        val runs = mutableListOf<WordTextRun>()
        val images = mutableListOf<WordBlock.Image>()
        val extraParagraphs = mutableListOf<WordBlock.Paragraph>()
        var styleId: String? = null
        var alignment: WordAlignment? = null
        var listType = WordListType.NONE
        var listLevel = 0
        var spaceBeforePt: Float? = null
        var spaceAfterPt: Float? = null
        var lineSpacingMultiplier: Float? = null
        var indentLeftPt = 0f
        var indentRightPt = 0f
        var firstLineIndentPt = 0f
        var paraBgColor: Long? = null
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
                                sectionProps = parseSectionProperties(parser, zip, rels, styles, docDefaults, numberingTypes, theme)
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
                        "spacing" -> {
                            parser.attr("before")?.toFloatOrNull()?.let { spaceBeforePt = (it / 20f).coerceIn(0f, 36f) }
                            parser.attr("after")?.toFloatOrNull()?.let { spaceAfterPt = (it / 20f).coerceIn(0f, 36f) }
                            parser.attr("line")?.toFloatOrNull()?.let { rawLine ->
                                val lineRule = parser.attr("lineRule")
                                if (lineRule == null || lineRule.equals("auto", ignoreCase = true)) {
                                    lineSpacingMultiplier = (rawLine / 240f).coerceIn(0.85f, 2.5f)
                                }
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
                        "hyperlink" -> {
                            val rId = parser.attr("id")
                            val linkUrl = rId?.let { rels[it] }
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
                                                        isHyperlink = true,
                                                        hyperlinkUrl = linkUrl,
                                                        isUnderline = true,
                                                        colorArgb = if (r.colorArgb == 0xFF111827L) 0xFF2563EBL else r.colorArgb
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
                            val instr = (parser.attr("instr") ?: "").uppercase()
                            val token = when {
                                instr.contains("NUMPAGES") -> "{NUMPAGES}"
                                instr.contains("PAGE") -> "{PAGE}"
                                else -> null
                            }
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
                                runs.add(styledRun)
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
                                val instr = activeFieldInstr.toString().uppercase()
                                val token = when {
                                    instr.contains("NUMPAGES") -> "{NUMPAGES}"
                                    instr.contains("PAGE") -> "{PAGE}"
                                    else -> null
                                }
                                if (token != null) {
                                    if (!emittedFieldToken && parsedRun.run != null) {
                                        runs.add(parsedRun.run.copy(text = token))
                                        emittedFieldToken = true
                                    }
                                } else if (parsedRun.run != null) {
                                    runs.add(parsedRun.run)
                                }
                            } else {
                                if (parsedRun.run != null) runs.add(parsedRun.run)
                            }
                            if (parsedRun.image != null) images.add(parsedRun.image)
                            extraParagraphs.addAll(parsedRun.extraParagraphs)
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
                indentLeftPt = indentLeftPt,
                indentRightPt = indentRightPt,
                firstLineIndentPt = firstLineIndentPt,
                backgroundColorArgb = paraBgColor
            ),
            images = images,
            hasPageBreak = hasPageBreak,
            extraParagraphs = extraParagraphs,
            sectionProperties = sectionProps
        )
    }

    private data class ParsedRun(
        val run: WordTextRun?,
        val image: WordBlock.Image?,
        val hasPageBreak: Boolean,
        val extraParagraphs: List<WordBlock.Paragraph> = emptyList(),
        val fldCharType: String? = null,
        val instrText: String = ""
    )

    private fun parseRun(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        styleDefaults: StyleDefaults?,
        theme: WordThemeInfo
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
                        "tab" -> textSb.append("    ")
                        "br" -> {
                            if (parser.attr("type") == "page") {
                                hasPageBreak = true
                            } else {
                                textSb.append("\n")
                            }
                        }
                        "drawing" -> {
                            val parsedImg = parseDrawing(parser, zip, rels)
                            depth-- // parseDrawing consumes </wp:drawing> / </w:drawing>
                            if (parsedImg != null) imageBlock = parsedImg
                        }
                        "blip" -> {
                            val rId = parser.attr("embed") ?: parser.attr("link")
                            if (rId != null) {
                                imageBlock = loadImageFromRel(zip, rels[rId])
                            }
                        }
                        "txbxContent" -> {
                            var tbDepth = 1
                            while (tbDepth > 0) {
                                val tbEv = parser.next()
                                if (tbEv == XmlPullParser.END_DOCUMENT) break
                                when (tbEv) {
                                    XmlPullParser.START_TAG -> {
                                        tbDepth++
                                        if (parser.localNameCompat() == "p") {
                                            val nested = parseParagraph(parser, zip, rels, styles, docDefaults, numberingTypes, theme)
                                            tbDepth-- // parseParagraph consumes </w:p>
                                            if (nested.paragraph.runs.any { it.text.isNotEmpty() }) {
                                                extraParagraphs.add(nested.paragraph)
                                            }
                                            nested.images.forEach { if (imageBlock == null) imageBlock = it }
                                        }
                                    }
                                    XmlPullParser.END_TAG -> tbDepth--
                                }
                            }
                            depth-- // consumed </w:txbxContent>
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

        return ParsedRun(run, imageBlock, hasPageBreak, extraParagraphs, fldCharType, instrSb.toString())
    }

    private fun parseDrawing(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>
    ): WordBlock.Image? {
        var posType = WordImagePositionType.INLINE
        var extentWPt: Float? = null
        var extentHPt: Float? = null
        var offsetXPt = 0f
        var offsetYPt = 0f
        var relFromH: String? = null
        var relFromV: String? = null
        var wrapMode: String? = null
        var rId: String? = null
        var inPosH = false
        var inPosV = false

        var depth = 1
        while (depth > 0) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "inline" -> posType = WordImagePositionType.INLINE
                        "anchor" -> posType = WordImagePositionType.FLOATING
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
                        "blip" -> {
                            rId = parser.attr("embed") ?: parser.attr("link")
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "positionH" -> inPosH = false
                        "positionV" -> inPosV = false
                    }
                    depth--
                }
            }
        }

        val img = loadImageFromRel(zip, rId?.let { rels[it] }) ?: return null
        val finalW = extentWPt ?: img.widthPt
        val finalH = extentHPt ?: img.heightPt
        return img.copy(
            widthPt = finalW,
            heightPt = finalH,
            positionType = posType,
            anchorOffsetXPt = offsetXPt,
            anchorOffsetYPt = offsetYPt,
            wrapMode = wrapMode ?: img.wrapMode,
            relativeFromH = relFromH ?: img.relativeFromH,
            relativeFromV = relFromV ?: img.relativeFromV
        )
    }

    private fun parseTable(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        styles: Map<String, StyleDefaults>,
        docDefaults: StyleDefaults,
        numberingTypes: Map<String, WordListType>,
        theme: WordThemeInfo
    ): WordBlock.Table {
        val rows = mutableListOf<TableRow>()
        val columnWidthsPt = mutableListOf<Float>()
        var tableBorderColor: Long? = null
        var tableBorderWidthPt = 0.75f
        var tableBorderStyle = WordBorderStyle.SINGLE
        var tableHasBorders = true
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
                                val bColor = resolveColorFromAttributes(parser, theme, isFill = false)
                                val bWidth = parser.attr("sz")?.toFloatOrNull()?.let { (it / 8f).coerceIn(0.25f, 4f) }
                                if (bStyle == WordBorderStyle.NONE) {
                                    if (inTblBorders) tableHasBorders = false
                                    if (inTcBorders) {
                                        val noneEdge = WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
                                        when (tag) {
                                            "top" -> curCellTopBorder = noneEdge
                                            "bottom" -> curCellBottomBorder = noneEdge
                                            "left", "start" -> curCellLeftBorder = noneEdge
                                            "right", "end" -> curCellRightBorder = noneEdge
                                        }
                                    }
                                } else {
                                    if (inTblBorders) {
                                        tableHasBorders = true
                                        if (bColor != null && tableBorderColor == null) tableBorderColor = bColor
                                        if (bWidth != null) tableBorderWidthPt = bWidth
                                        tableBorderStyle = bStyle
                                    } else if (inTcBorders) {
                                        val edge = WordCellBorder(
                                            colorArgb = bColor ?: tableBorderColor ?: 0xFFD1D5DBL,
                                            widthPt = bWidth ?: tableBorderWidthPt,
                                            style = bStyle
                                        )
                                        when (tag) {
                                            "top" -> curCellTopBorder = edge
                                            "bottom" -> curCellBottomBorder = edge
                                            "left", "start" -> curCellLeftBorder = edge
                                            "right", "end" -> curCellRightBorder = edge
                                        }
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
                                val nested = parseTable(parser, zip, rels, styles, docDefaults, numberingTypes, theme)
                                depth-- // nested parseTable consumes </w:tbl>
                                curCellNestedTables.add(nested)
                            }
                        }
                        "p" -> {
                            if (inCell) {
                                val parsed = parseParagraph(parser, zip, rels, styles, docDefaults, numberingTypes, theme)
                                depth-- // parseParagraph consumes </w:p>
                                curCellParas.add(parsed.paragraph)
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
                                    borders = cellBorders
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
        return WordBlock.Table(
            rows = rows,
            columnWidthsPt = columnWidthsPt,
            borderColorArgb = tableBorderColor ?: 0xFFD1D5DBL,
            borderWidthPt = tableBorderWidthPt,
            hasBorders = tableHasBorders,
            alignment = tableAlignment,
            indentLeftPt = tableIndentLeftPt,
            cellSpacingPt = tableCellSpacingPt,
            defaultCellPaddingH = defaultPadH,
            defaultCellPaddingV = defaultPadV,
            borderStyle = tableBorderStyle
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
        theme: WordThemeInfo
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
                        "headerReference" -> {
                            val rId = parser.attr("id")
                            val refType = parser.attr("type")?.lowercase()
                            if (rId != null && (secHeader == null || refType == "default")) {
                                rels[rId]?.let { target ->
                                    parseHeaderFooterEntry(zip, target, styles, docDefaults, numberingTypes, theme)?.let {
                                        secHeader = it
                                    }
                                }
                            }
                        }
                        "footerReference" -> {
                            val rId = parser.attr("id")
                            val refType = parser.attr("type")?.lowercase()
                            if (rId != null && (secFooter == null || refType == "default")) {
                                rels[rId]?.let { target ->
                                    parseHeaderFooterEntry(zip, target, styles, docDefaults, numberingTypes, theme)?.let {
                                        secFooter = it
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
            footerContent = secFooter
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

    private fun parseVerticalAlignment(v: String?): WordVerticalAlignment = when (v?.lowercase()) {
        "center", "middle" -> WordVerticalAlignment.CENTER
        "bottom" -> WordVerticalAlignment.BOTTOM
        else -> WordVerticalAlignment.TOP
    }
}
