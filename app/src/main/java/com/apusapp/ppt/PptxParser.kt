package com.apusapp.ppt

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Native Android OOXML (.pptx) read-only parser using ZipFile + XmlPullParser.
 * Parses presentation metadata, theme colors/fonts, slide layouts/masters inheritance,
 * hidden slides, speaker notes, grouped/rotated/transparent shapes, rich text runs,
 * cropped/rotated images, tables, embedded charts, and SmartArt fallbacks.
 */
object PptxParser {

    private data class CoreMetadata(
        val title: String = "",
        val author: String = "",
        val subject: String = "",
        val createdAt: String = "",
        val modifiedAt: String = ""
    )

    private data class ThemeInfo(
        val colors: Map<String, Long> = emptyMap(),
        val majorFont: String? = null,
        val minorFont: String? = null
    )

    private data class BgStyle(
        val hasExplicitBg: Boolean = false,
        val bgColor: Long = 0xFFFFFFFFL,
        val gradEnd: Long? = null,
        val bgImageBytes: ByteArray? = null
    )

    fun parse(file: File): Result<PptPresentationModel> = runCatching {
        ZipFile(file).use { zip ->
            val presEntry = zip.getEntry("ppt/presentation.xml")
                ?: throw IllegalArgumentException("Invalid PPTX: missing ppt/presentation.xml")

            val coreMeta = parseCoreMetadata(zip)
            val presRels = parseRels(zip, "ppt/_rels/presentation.xml.rels")
            val theme = parseTheme(zip, presRels)

            var slideW = 960f
            var slideH = 540f
            val slideRelIds = mutableListOf<String>()

            zip.getInputStream(presEntry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        when (parser.localNameCompat()) {
                            "sldSz" -> {
                                // EMUs to points: 1 pt = 12700 EMU
                                parser.attr("cx")?.toFloatOrNull()?.let { slideW = (it / 12700f).coerceIn(240f, 2000f) }
                                parser.attr("cy")?.toFloatOrNull()?.let { slideH = (it / 12700f).coerceIn(240f, 2000f) }
                            }
                            "sldId" -> {
                                val rId = parser.attrRelId()
                                if (!rId.isNullOrBlank()) slideRelIds.add(rId)
                            }
                        }
                    }
                    event = parser.next()
                }
            }

            val slidePaths = slideRelIds.mapNotNull { rId ->
                presRels[rId]?.let { target -> resolveZipPath("ppt/", target) }
            }.ifEmpty {
                zip.entries().toList()
                    .map { it.name }
                    .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
                    .sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            }

            val slides = mutableListOf<PptSlideModel>()
            val layoutBgCache = mutableMapOf<String, BgStyle>()

            slidePaths.forEachIndexed { idx, sPath ->
                val sEntry = zip.getEntry(sPath) ?: return@forEachIndexed
                val sName = sPath.substringAfterLast('/')
                val sDir = sPath.substringBeforeLast('/', "")
                val relPath = if (sDir.isEmpty()) "_rels/$sName.rels" else "$sDir/_rels/$sName.rels"
                val slideRels = parseRels(zip, relPath)
                val baseDir = if (sDir.isEmpty()) "" else "$sDir/"

                // Inherit layout/master background if slide lacks explicit <p:bg>
                val inheritedBg = resolveLayoutMasterBg(zip, slideRels, baseDir, theme, layoutBgCache)
                val notesText = parseSlideNotes(zip, slideRels, baseDir)
                val layoutName = slideRels.values.firstOrNull { it.contains("slideLayout", ignoreCase = true) }
                    ?.substringAfterLast('/')?.substringBeforeLast('.') ?: ""

                val slide = zip.getInputStream(sEntry).use { input ->
                    parseSlide(
                        input = input,
                        slideIndex = idx,
                        slideWemu = slideW * 12700f,
                        slideHemu = slideH * 12700f,
                        zip = zip,
                        slideRels = slideRels,
                        baseDir = baseDir,
                        theme = theme,
                        inheritedBg = inheritedBg,
                        notesText = notesText,
                        layoutName = layoutName
                    )
                }
                slides.add(slide)
            }

            PptPresentationModel(
                title = coreMeta.title.ifBlank { file.nameWithoutExtension },
                slides = slides.ifEmpty { listOf(PptSlideModel(index = 0)) },
                slideWidthPt = slideW,
                slideHeightPt = slideH,
                format = "PPTX",
                isReadOnlyLegacy = false,
                sourceFile = file,
                author = coreMeta.author,
                subject = coreMeta.subject,
                createdAt = coreMeta.createdAt,
                modifiedAt = coreMeta.modifiedAt
            )
        }
    }

    private fun parseCoreMetadata(zip: ZipFile): CoreMetadata {
        val entry = zip.getEntry("docProps/core.xml") ?: return CoreMetadata()
        var title = ""
        var author = ""
        var subject = ""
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
                            "subject" -> subject = parser.nextText().trim()
                            "created" -> created = parser.nextText().trim()
                            "modified" -> modified = parser.nextText().trim()
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return CoreMetadata(title, author, subject, created, modified)
    }

    private fun parseTheme(zip: ZipFile, presRels: Map<String, String>): ThemeInfo {
        val themeTarget = presRels.values.firstOrNull { it.contains("theme", ignoreCase = true) }
            ?: "theme/theme1.xml"
        val themePath = resolveZipPath("ppt/", themeTarget)
        val entry = zip.getEntry(themePath) ?: return ThemeInfo()
        val colors = mutableMapOf<String, Long>()
        var majorFont: String? = null
        var minorFont: String? = null
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                var curColorTag = ""
                var inMajor = false
                var inMinor = false
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (val tag = parser.localNameCompat()) {
                                "dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink" -> {
                                    curColorTag = tag
                                }
                                "srgbClr" -> if (curColorTag.isNotEmpty()) {
                                    parseHexColor(parser.attr("val"))?.let { colors[curColorTag] = it }
                                }
                                "sysClr" -> if (curColorTag.isNotEmpty()) {
                                    parseHexColor(parser.attr("lastClr"))?.let { colors[curColorTag] = it }
                                }
                                "majorFont" -> inMajor = true
                                "minorFont" -> inMinor = true
                                "latin" -> {
                                    val tf = parser.attr("typeface")
                                    if (!tf.isNullOrBlank()) {
                                        if (inMajor && majorFont == null) majorFont = tf
                                        if (inMinor && minorFont == null) minorFont = tf
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink" -> curColorTag = ""
                                "majorFont" -> inMajor = false
                                "minorFont" -> inMinor = false
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        // Standard OOXML aliases
        colors["tx1"] = colors["dk1"] ?: 0xFF111827L
        colors["bg1"] = colors["lt1"] ?: 0xFFFFFFFFL
        colors["tx2"] = colors["dk2"] ?: 0xFF334155L
        colors["bg2"] = colors["lt2"] ?: 0xFFF1F5F9L
        return ThemeInfo(colors, majorFont, minorFont)
    }

    private fun resolveLayoutMasterBg(
        zip: ZipFile,
        slideRels: Map<String, String>,
        slideBaseDir: String,
        theme: ThemeInfo,
        cache: MutableMap<String, BgStyle>
    ): BgStyle {
        val layoutTarget = slideRels.values.firstOrNull { it.contains("slideLayout", ignoreCase = true) }
            ?: return BgStyle()
        val layoutPath = resolveZipPath(slideBaseDir, layoutTarget)
        cache[layoutPath]?.let { return it }

        val layoutBg = parseBgFromPart(zip, layoutPath, theme)
        val result = if (layoutBg.hasExplicitBg) {
            layoutBg
        } else {
            val lName = layoutPath.substringAfterLast('/')
            val lDir = layoutPath.substringBeforeLast('/', "")
            val lRelsPath = if (lDir.isEmpty()) "_rels/$lName.rels" else "$lDir/_rels/$lName.rels"
            val lRels = parseRels(zip, lRelsPath)
            val masterTarget = lRels.values.firstOrNull { it.contains("slideMaster", ignoreCase = true) }
            if (masterTarget != null) {
                val masterPath = resolveZipPath(if (lDir.isEmpty()) "" else "$lDir/", masterTarget)
                parseBgFromPart(zip, masterPath, theme)
            } else {
                BgStyle()
            }
        }
        cache[layoutPath] = result
        return result
    }

    private fun parseBgFromPart(zip: ZipFile, partPath: String, theme: ThemeInfo): BgStyle {
        val entry = zip.getEntry(partPath) ?: return BgStyle()
        val pName = partPath.substringAfterLast('/')
        val pDir = partPath.substringBeforeLast('/', "")
        val relsPath = if (pDir.isEmpty()) "_rels/$pName.rels" else "$pDir/_rels/$pName.rels"
        val rels = parseRels(zip, relsPath)
        val baseDir = if (pDir.isEmpty()) "" else "$pDir/"

        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "bg") {
                        return parseBackground(parser, zip, rels, baseDir, theme)
                    }
                    event = parser.next()
                }
            }
        }
        return BgStyle()
    }

    private fun parseSlideNotes(zip: ZipFile, slideRels: Map<String, String>, slideBaseDir: String): String {
        val notesTarget = slideRels.values.firstOrNull { it.contains("notesSlide", ignoreCase = true) } ?: return ""
        val notesPath = resolveZipPath(slideBaseDir, notesTarget)
        val entry = zip.getEntry(notesPath) ?: return ""
        val sb = StringBuilder()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "t") {
                        val txt = parser.nextText().trim()
                        if (txt.isNotEmpty() && txt.toIntOrNull() == null) {
                            if (sb.isNotEmpty()) sb.append(' ')
                            sb.append(txt)
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return sb.toString().trim()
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
                        if (!id.isNullOrBlank() && !target.isNullOrBlank()) map[id] = target
                    }
                    event = parser.next()
                }
            }
        }
        return map
    }

    private fun parseSlide(
        input: InputStream,
        slideIndex: Int,
        slideWemu: Float,
        slideHemu: Float,
        zip: ZipFile,
        slideRels: Map<String, String>,
        baseDir: String,
        theme: ThemeInfo,
        inheritedBg: BgStyle,
        notesText: String,
        layoutName: String
    ): PptSlideModel {
        val elements = mutableListOf<PptSlideElement>()
        var bgStyle = inheritedBg
        var isHidden = false

        val parser = newXmlParser(input)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.localNameCompat()) {
                    "sld" -> {
                        val show = parser.attr("show")
                        if (show == "0" || show.equals("false", ignoreCase = true)) {
                            isHidden = true
                        }
                    }
                    "bg" -> {
                        val parsedBg = parseBackground(parser, zip, slideRels, baseDir, theme)
                        if (parsedBg.hasExplicitBg) bgStyle = parsedBg
                    }
                    "grpSp" -> {
                        elements.addAll(parseGroupShape(parser, slideWemu, slideHemu, zip, slideRels, baseDir, theme))
                    }
                    "sp" -> {
                        parseShapeOrTextBox(parser, slideWemu, slideHemu, slideRels, theme)?.let { elements.add(it) }
                    }
                    "pic" -> {
                        parsePicture(parser, slideWemu, slideHemu, zip, slideRels, baseDir)?.let { elements.add(it) }
                    }
                    "graphicFrame" -> {
                        parseGraphicFrame(parser, slideWemu, slideHemu, zip, slideRels, baseDir)?.let { elements.add(it) }
                    }
                }
            }
            event = parser.next()
        }

        return PptSlideModel(
            index = slideIndex,
            elements = elements,
            backgroundColorArgb = bgStyle.bgColor,
            gradientEndColorArgb = bgStyle.gradEnd,
            backgroundImageBytes = bgStyle.bgImageBytes,
            isHidden = isHidden,
            notesText = notesText,
            layoutName = layoutName
        )
    }

    private fun parseBackground(
        parser: XmlPullParser,
        zip: ZipFile,
        rels: Map<String, String>,
        baseDir: String,
        theme: ThemeInfo
    ): BgStyle {
        var bg = 0xFFFFFFFFL
        var gradEnd: Long? = null
        var bgImg: ByteArray? = null
        var hasExplicit = false
        var inGrad = false
        var gradColors = mutableListOf<Long>()
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "gradFill" -> {
                            inGrad = true
                            hasExplicit = true
                            gradColors = mutableListOf()
                        }
                        "solidFill" -> hasExplicit = true
                        "srgbClr" -> {
                            parseHexColor(parser.attr("val"))?.let { c ->
                                hasExplicit = true
                                if (inGrad) gradColors.add(c) else bg = c
                            }
                        }
                        "schemeClr" -> {
                            theme.colors[parser.attr("val").orEmpty()]?.let { c ->
                                hasExplicit = true
                                if (inGrad) gradColors.add(c) else bg = c
                            }
                        }
                        "blip" -> {
                            val rId = parser.attr("embed")
                            if (rId != null) {
                                bgImg = loadMediaBytes(zip, rels[rId], baseDir)
                                if (bgImg != null) hasExplicit = true
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.localNameCompat() == "gradFill") {
                        if (gradColors.isNotEmpty()) {
                            bg = gradColors.first()
                            if (gradColors.size > 1) gradEnd = gradColors.last()
                        }
                        inGrad = false
                    }
                    depth--
                }
            }
        }
        return BgStyle(hasExplicit, bg, gradEnd, bgImg)
    }

    private fun parseGroupShape(
        parser: XmlPullParser,
        slideWemu: Float,
        slideHemu: Float,
        zip: ZipFile,
        slideRels: Map<String, String>,
        baseDir: String,
        theme: ThemeInfo
    ): List<PptSlideElement> {
        val out = mutableListOf<PptSlideElement>()
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "sp" -> {
                            parseShapeOrTextBox(parser, slideWemu, slideHemu, slideRels, theme)?.let { out.add(it) }
                            depth-- // consumed </p:sp>
                        }
                        "pic" -> {
                            parsePicture(parser, slideWemu, slideHemu, zip, slideRels, baseDir)?.let { out.add(it) }
                            depth--
                        }
                        "graphicFrame" -> {
                            parseGraphicFrame(parser, slideWemu, slideHemu, zip, slideRels, baseDir)?.let { out.add(it) }
                            depth--
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return out
    }

    private fun parseShapeOrTextBox(
        parser: XmlPullParser,
        slideWemu: Float,
        slideHemu: Float,
        slideRels: Map<String, String>,
        theme: ThemeInfo
    ): PptSlideElement? {
        var normL = 0.06f
        var normT = 0.08f
        var normR = 0.94f
        var normB = 0.88f
        var shapeType = PptShapeType.RECTANGLE
        var fillColor: Long? = null
        var gradEndColor: Long? = null
        var borderColor: Long? = null
        var borderWidthPt = 1.2f
        var rotationDeg = 0f
        var alpha = 1f
        var dashBorder = false
        var vAlign = PptVerticalAlignment.TOP
        val paragraphs = mutableListOf<PptParagraph>()

        var inSpPr = false
        var inLn = false
        var inGrad = false
        val gradColors = mutableListOf<Long>()
        var inTxBody = false
        var curRuns = mutableListOf<PptTextRun>()
        var curAlign = PptAlignment.LEFT
        var curBullet = false
        var curNumbered = false
        var curSpaceBefore = 0f
        var curSpaceAfter = 4f
        var curIndentL = 0f
        var curBold = false
        var curItalic = false
        var curUnderline = false
        var curStrike = false
        var curFontFamily: String? = theme.minorFont
        var curSize = 16f
        var curColor = theme.colors["tx1"] ?: 0xFF111827L
        var curHighlight: Long? = null
        var curSuper = false
        var curSub = false
        var curHyperlink: String? = null
        var inRun = false

        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "spPr" -> inSpPr = true
                        "ln" -> if (inSpPr) {
                            inLn = true
                            parser.attr("w")?.toFloatOrNull()?.let { borderWidthPt = (it / 12700f).coerceIn(0.5f, 8f) }
                        }
                        "prstDash" -> if (inLn) {
                            val v = parser.attr("val").orEmpty()
                            dashBorder = v.contains("dash", true) || v.contains("dot", true)
                        }
                        "gradFill" -> if (inSpPr && !inLn) {
                            inGrad = true
                            gradColors.clear()
                        }
                        "xfrm" -> if (inSpPr) {
                            parser.attr("rot")?.toFloatOrNull()?.let {
                                rotationDeg = ((it / 60000f) % 360f + 360f) % 360f
                            }
                        }
                        "txBody" -> inTxBody = true
                        "bodyPr" -> if (inTxBody) {
                            vAlign = when (parser.attr("anchor")?.lowercase()) {
                                "ctr" -> PptVerticalAlignment.CENTER
                                "b" -> PptVerticalAlignment.BOTTOM
                                else -> PptVerticalAlignment.TOP
                            }
                        }
                        "off" -> if (inSpPr) {
                            val x = parser.attr("x")?.toFloatOrNull() ?: 0f
                            val y = parser.attr("y")?.toFloatOrNull() ?: 0f
                            normL = (x / slideWemu).coerceIn(0f, 0.98f)
                            normT = (y / slideHemu).coerceIn(0f, 0.98f)
                        }
                        "ext" -> if (inSpPr) {
                            val cx = parser.attr("cx")?.toFloatOrNull() ?: (slideWemu * 0.8f)
                            val cy = parser.attr("cy")?.toFloatOrNull() ?: (slideHemu * 0.2f)
                            normR = (normL + cx / slideWemu).coerceIn(normL + 0.02f, 1f)
                            normB = (normT + cy / slideHemu).coerceIn(normT + 0.01f, 1f)
                        }
                        "prstGeom" -> if (inSpPr) {
                            shapeType = mapPrstGeom(parser.attr("prst"))
                        }
                        "alpha" -> if (inSpPr && !inLn) {
                            parser.attr("val")?.toFloatOrNull()?.let { alpha = (it / 100000f).coerceIn(0.05f, 1f) }
                        }
                        "srgbClr", "schemeClr" -> {
                            val c = if (parser.localNameCompat() == "srgbClr") {
                                parseHexColor(parser.attr("val"))
                            } else {
                                theme.colors[parser.attr("val").orEmpty()]
                            }
                            if (c != null) {
                                when {
                                    inRun -> curColor = c
                                    inLn -> borderColor = c
                                    inGrad -> gradColors.add(c)
                                    inSpPr -> fillColor = c
                                }
                            }
                        }
                        "highlight" -> if (inRun) {
                            // child srgbClr handled if needed; check val
                        }
                        "p" -> if (inTxBody) {
                            curRuns = mutableListOf()
                            curAlign = PptAlignment.LEFT
                            curBullet = false
                            curNumbered = false
                            curSpaceBefore = 0f
                            curSpaceAfter = 4f
                            curIndentL = 0f
                        }
                        "pPr" -> if (inTxBody) {
                            curAlign = when (parser.attr("algn")?.lowercase()) {
                                "ctr" -> PptAlignment.CENTER
                                "r" -> PptAlignment.RIGHT
                                else -> PptAlignment.LEFT
                            }
                            parser.attr("marL")?.toFloatOrNull()?.let { curIndentL = (it / 12700f).coerceIn(0f, 72f) }
                        }
                        "spcPts" -> if (inTxBody && !inRun) {
                            // spaceBefore / spaceAfter in 1/100 pt
                            parser.attr("val")?.toFloatOrNull()?.let { curSpaceAfter = (it / 100f).coerceIn(0f, 24f) }
                        }
                        "buChar" -> if (inTxBody) curBullet = true
                        "buAutoNum" -> if (inTxBody) curNumbered = true
                        "r" -> if (inTxBody) {
                            inRun = true
                            curBold = false
                            curItalic = false
                            curUnderline = false
                            curStrike = false
                            curFontFamily = theme.minorFont
                            curSize = 16f
                            curColor = theme.colors["tx1"] ?: 0xFF111827L
                            curHighlight = null
                            curSuper = false
                            curSub = false
                            curHyperlink = null
                        }
                        "rPr" -> if (inRun) {
                            curBold = parser.attr("b") == "1" || parser.attr("b") == "true"
                            curItalic = parser.attr("i") == "1" || parser.attr("i") == "true"
                            curUnderline = parser.attr("u")?.let { it != "none" } ?: false
                            curStrike = parser.attr("strike")?.let { it != "noStrike" } ?: false
                            parser.attr("sz")?.toFloatOrNull()?.let { curSize = (it / 100f).coerceIn(8f, 72f) }
                            parser.attr("baseline")?.toIntOrNull()?.let { base ->
                                if (base > 0) curSuper = true else if (base < 0) curSub = true
                            }
                        }
                        "latin" -> if (inRun) {
                            parser.attr("typeface")?.takeIf { it.isNotBlank() && !it.startsWith("+") }?.let {
                                curFontFamily = it
                            }
                        }
                        "hlinkClick" -> if (inRun) {
                            val rId = parser.attr("id")
                            if (rId != null) curHyperlink = slideRels[rId]
                        }
                        "t" -> if (inRun) {
                            val txt = parser.nextText()
                            depth-- // nextText() advances to END_TAG
                            if (txt.isNotEmpty()) {
                                curRuns.add(
                                    PptTextRun(
                                        text = txt,
                                        isBold = curBold,
                                        isItalic = curItalic,
                                        fontSizeSp = curSize,
                                        colorArgb = curColor,
                                        isUnderline = curUnderline,
                                        isStrikethrough = curStrike,
                                        fontFamily = curFontFamily,
                                        highlightColorArgb = curHighlight,
                                        isSuperscript = curSuper,
                                        isSubscript = curSub,
                                        hyperlinkUrl = curHyperlink
                                    )
                                )
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "spPr" -> inSpPr = false
                        "ln" -> inLn = false
                        "gradFill" -> if (inGrad) {
                            if (gradColors.isNotEmpty()) {
                                fillColor = gradColors.first()
                                if (gradColors.size > 1) gradEndColor = gradColors.last()
                            }
                            inGrad = false
                        }
                        "txBody" -> inTxBody = false
                        "r" -> inRun = false
                        "p" -> if (inTxBody) {
                            paragraphs.add(
                                PptParagraph(
                                    runs = curRuns.toList(),
                                    alignment = curAlign,
                                    isBullet = curBullet,
                                    isNumbered = curNumbered,
                                    spaceBeforePt = curSpaceBefore,
                                    spaceAfterPt = curSpaceAfter,
                                    indentLeftPt = curIndentL
                                )
                            )
                        }
                    }
                    depth--
                }
            }
        }

        val hasText = paragraphs.any { it.plainText().isNotBlank() }
        return when {
            hasText -> PptSlideElement.TextBox(
                normLeft = normL,
                normTop = normT,
                normRight = normR,
                normBottom = normB,
                paragraphs = paragraphs,
                fillColorArgb = fillColor,
                borderColorArgb = borderColor,
                shapeType = shapeType,
                rotationDeg = rotationDeg,
                borderWidthPt = borderWidthPt,
                verticalAlignment = vAlign,
                gradientEndColorArgb = gradEndColor,
                alpha = alpha,
                dashBorder = dashBorder
            )
            fillColor != null || borderColor != null || shapeType == PptShapeType.LINE -> PptSlideElement.ShapeElement(
                normLeft = normL,
                normTop = normT,
                normRight = normR,
                normBottom = normB,
                shapeType = shapeType,
                fillColorArgb = fillColor,
                borderColorArgb = borderColor,
                rotationDeg = rotationDeg,
                borderWidthPt = borderWidthPt,
                gradientEndColorArgb = gradEndColor,
                alpha = alpha,
                dashBorder = dashBorder
            )
            else -> null
        }
    }

    private fun parsePicture(
        parser: XmlPullParser,
        slideWemu: Float,
        slideHemu: Float,
        zip: ZipFile,
        slideRels: Map<String, String>,
        baseDir: String
    ): PptSlideElement? {
        var normL = 0.1f
        var normT = 0.1f
        var normR = 0.6f
        var normB = 0.6f
        var rId: String? = null
        var rotationDeg = 0f
        var cropL = 0f
        var cropT = 0f
        var cropR = 0f
        var cropB = 0f
        var inSpPr = false

        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "spPr" -> inSpPr = true
                        "xfrm" -> if (inSpPr) {
                            parser.attr("rot")?.toFloatOrNull()?.let {
                                rotationDeg = ((it / 60000f) % 360f + 360f) % 360f
                            }
                        }
                        "off" -> if (inSpPr) {
                            val x = parser.attr("x")?.toFloatOrNull() ?: 0f
                            val y = parser.attr("y")?.toFloatOrNull() ?: 0f
                            normL = (x / slideWemu).coerceIn(0f, 0.98f)
                            normT = (y / slideHemu).coerceIn(0f, 0.98f)
                        }
                        "ext" -> if (inSpPr) {
                            val cx = parser.attr("cx")?.toFloatOrNull() ?: (slideWemu * 0.4f)
                            val cy = parser.attr("cy")?.toFloatOrNull() ?: (slideHemu * 0.4f)
                            normR = (normL + cx / slideWemu).coerceIn(normL + 0.02f, 1f)
                            normB = (normT + cy / slideHemu).coerceIn(normT + 0.02f, 1f)
                        }
                        "blip" -> rId = parser.attr("embed") ?: parser.attr("link")
                        "srcRect" -> {
                            parser.attr("l")?.toFloatOrNull()?.let { cropL = (it / 100000f).coerceIn(0f, 0.49f) }
                            parser.attr("t")?.toFloatOrNull()?.let { cropT = (it / 100000f).coerceIn(0f, 0.49f) }
                            parser.attr("r")?.toFloatOrNull()?.let { cropR = (it / 100000f).coerceIn(0f, 0.49f) }
                            parser.attr("b")?.toFloatOrNull()?.let { cropB = (it / 100000f).coerceIn(0f, 0.49f) }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.localNameCompat() == "spPr") inSpPr = false
                    depth--
                }
            }
        }
        val target = rId?.let { slideRels[it] }
        val bytes = loadMediaBytes(zip, target, baseDir)
        if (bytes == null || bytes.isEmpty()) {
            return PptSlideElement.FallbackElement(
                normLeft = normL,
                normTop = normT,
                normRight = normR,
                normBottom = normB,
                title = "Missing Image",
                detail = target ?: "Unavailable media"
            )
        }
        val ext = target?.substringAfterLast('.', "png")?.lowercase() ?: "png"
        return PptSlideElement.ImageElement(
            normLeft = normL,
            normTop = normT,
            normRight = normR,
            normBottom = normB,
            imageBytes = bytes,
            extension = ext,
            rotationDeg = rotationDeg,
            cropLeftFrac = cropL,
            cropTopFrac = cropT,
            cropRightFrac = cropR,
            cropBottomFrac = cropB
        )
    }

    private fun parseGraphicFrame(
        parser: XmlPullParser,
        slideWemu: Float,
        slideHemu: Float,
        zip: ZipFile,
        slideRels: Map<String, String>,
        baseDir: String
    ): PptSlideElement? {
        var normL = 0.06f
        var normT = 0.2f
        var normR = 0.94f
        var normB = 0.85f
        val rows = mutableListOf<List<String>>()
        val cellFills = mutableListOf<List<Long?>>()
        var curRowCells = mutableListOf<String>()
        var curRowFills = mutableListOf<Long?>()
        val colWidths = mutableListOf<Float>()
        var curCellText = StringBuilder()
        var curCellFill: Long? = null
        var inTable = false
        var inRow = false
        var inCell = false
        var inTcPr = false
        var chartRId: String? = null
        var dgmRId: String? = null

        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "off" -> if (!inTable) {
                            val x = parser.attr("x")?.toFloatOrNull() ?: 0f
                            val y = parser.attr("y")?.toFloatOrNull() ?: 0f
                            normL = (x / slideWemu).coerceIn(0f, 0.98f)
                            normT = (y / slideHemu).coerceIn(0f, 0.98f)
                        }
                        "ext" -> if (!inTable) {
                            val cx = parser.attr("cx")?.toFloatOrNull() ?: (slideWemu * 0.85f)
                            val cy = parser.attr("cy")?.toFloatOrNull() ?: (slideHemu * 0.5f)
                            normR = (normL + cx / slideWemu).coerceIn(normL + 0.04f, 1f)
                            normB = (normT + cy / slideHemu).coerceIn(normT + 0.04f, 1f)
                        }
                        "chart" -> chartRId = parser.attr("id")
                        "relIds" -> dgmRId = parser.attr("dm") ?: parser.attr("lo")
                        "tbl" -> inTable = true
                        "gridCol" -> if (inTable) {
                            parser.attr("w")?.toFloatOrNull()?.let { colWidths.add(it) }
                        }
                        "tr" -> if (inTable) {
                            inRow = true
                            curRowCells = mutableListOf()
                            curRowFills = mutableListOf()
                        }
                        "tc" -> if (inRow) {
                            inCell = true
                            curCellText = StringBuilder()
                            curCellFill = null
                        }
                        "tcPr" -> if (inCell) inTcPr = true
                        "srgbClr" -> if (inTcPr) {
                            parseHexColor(parser.attr("val"))?.let { curCellFill = it }
                        }
                        "t" -> if (inCell) {
                            val txt = parser.nextText()
                            depth--
                            if (txt.isNotEmpty()) {
                                if (curCellText.isNotEmpty()) curCellText.append(' ')
                                curCellText.append(txt)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "tcPr" -> inTcPr = false
                        "tc" -> if (inCell) {
                            curRowCells.add(curCellText.toString().trim())
                            curRowFills.add(curCellFill)
                            inCell = false
                        }
                        "tr" -> if (inRow) {
                            rows.add(curRowCells.toList())
                            cellFills.add(curRowFills.toList())
                            inRow = false
                        }
                        "tbl" -> inTable = false
                    }
                    depth--
                }
            }
        }

        if (rows.isNotEmpty()) {
            val sumColW = colWidths.sum().takeIf { it > 0f }
            val fracs = if (sumColW != null) colWidths.map { it / sumColW } else emptyList()
            return PptSlideElement.TableElement(
                normLeft = normL,
                normTop = normT,
                normRight = normR,
                normBottom = normB,
                rows = rows,
                cellFills = cellFills,
                colWidthsFrac = fracs
            )
        }

        if (chartRId != null) {
            val target = slideRels[chartRId]
            if (target != null) {
                val chartPath = resolveZipPath(baseDir, target)
                parseChartElement(zip, chartPath, normL, normT, normR, normB)?.let { return it }
            }
            return PptSlideElement.FallbackElement(
                normLeft = normL,
                normTop = normT,
                normRight = normR,
                normBottom = normB,
                title = "Chart",
                detail = "Chart data unavailable"
            )
        }

        if (dgmRId != null) {
            val target = slideRels[dgmRId]
            val labels = if (target != null) extractSmartArtTexts(zip, resolveZipPath(baseDir, target)) else ""
            return PptSlideElement.FallbackElement(
                normLeft = normL,
                normTop = normT,
                normRight = normR,
                normBottom = normB,
                title = "SmartArt Diagram",
                detail = labels.ifBlank { "Diagram" }
            )
        }

        return null
    }

    private fun parseChartElement(
        zip: ZipFile,
        chartPath: String,
        normL: Float,
        normT: Float,
        normR: Float,
        normB: Float
    ): PptSlideElement.ChartElement? {
        val entry = zip.getEntry(chartPath) ?: return null
        val palette = listOf(0xFF2563EBL, 0xFF16A34AL, 0xFFEA580CL, 0xFF9333EAL, 0xFF0891B2L, 0xFFDC2626L)
        var title = ""
        var chartType = PptChartType.COLUMN
        var showLegend = false
        val series = mutableListOf<PptChartSeries>()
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
                var inCatPt = false
                var inValPt = false
                var curName = ""
                val curVals = mutableListOf<Double>()
                val curCats = mutableListOf<String>()

                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "barChart", "bar3DChart" -> chartType = PptChartType.COLUMN
                                "lineChart", "line3DChart" -> chartType = PptChartType.LINE
                                "areaChart", "area3DChart" -> chartType = PptChartType.AREA
                                "pieChart", "pie3DChart" -> chartType = PptChartType.PIE
                                "doughnutChart" -> chartType = PptChartType.DOUGHNUT
                                "scatterChart" -> chartType = PptChartType.SCATTER
                                "barDir" -> if (parser.attr("val") == "bar") chartType = PptChartType.BAR
                                "legend" -> showLegend = true
                                "title" -> if (!inSer) inTitle = true
                                "ser" -> {
                                    inSer = true
                                    curName = ""
                                    curVals.clear()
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
                                        inTx -> curName = txt
                                        inCatPt -> curCats.add(txt)
                                        inValPt -> txt.toDoubleOrNull()?.let { curVals.add(it) }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "title" -> inTitle = false
                                "tx" -> inTx = false
                                "cat", "xVal" -> {
                                    if (inCat && categories.isEmpty() && curCats.isNotEmpty()) categories = curCats.toList()
                                    inCat = false
                                }
                                "val", "yVal" -> inVal = false
                                "pt" -> {
                                    inCatPt = false
                                    inValPt = false
                                }
                                "ser" -> {
                                    if (inSer && curVals.isNotEmpty()) {
                                        val idx = series.size
                                        series.add(
                                            PptChartSeries(
                                                name = curName.ifBlank { "Series ${idx + 1}" },
                                                values = curVals.toList(),
                                                colorArgb = palette[idx % palette.size]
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
        if (series.isEmpty()) return null
        return PptSlideElement.ChartElement(
            normLeft = normL,
            normTop = normT,
            normRight = normR,
            normBottom = normB,
            title = title.trim(),
            chartType = chartType,
            categories = categories,
            series = series,
            showLegend = showLegend
        )
    }

    private fun extractSmartArtTexts(zip: ZipFile, path: String): String {
        val entry = zip.getEntry(path) ?: return ""
        val labels = mutableListOf<String>()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "t") {
                        val txt = parser.nextText().trim()
                        if (txt.isNotEmpty()) labels.add(txt)
                    }
                    event = parser.next()
                }
            }
        }
        return labels.distinct().joinToString(" • ")
    }

    private fun mapPrstGeom(prst: String?): PptShapeType = when (prst?.lowercase()) {
        "roundrect" -> PptShapeType.ROUNDED_RECT
        "ellipse" -> PptShapeType.OVAL
        "line", "straightconnector1", "bentconnector3" -> PptShapeType.LINE
        "triangle", "rtTriangle" -> PptShapeType.TRIANGLE
        "rightarrow" -> PptShapeType.RIGHT_ARROW
        "leftarrow" -> PptShapeType.LEFT_ARROW
        "uparrow" -> PptShapeType.UP_ARROW
        "downarrow" -> PptShapeType.DOWN_ARROW
        "star5", "star4", "star6", "star8" -> PptShapeType.STAR
        "diamond" -> PptShapeType.DIAMOND
        "wedgeRectCallout", "wedgeRoundRectCallout", "wedgeEllipseCallout" -> PptShapeType.CALLOUT
        else -> PptShapeType.RECTANGLE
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

    private fun loadMediaBytes(zip: ZipFile, relTarget: String?, baseDir: String): ByteArray? {
        if (relTarget.isNullOrBlank()) return null
        val path = resolveZipPath(baseDir, relTarget)
        val entry = zip.getEntry(path) ?: return null
        return runCatching { zip.getInputStream(entry).use { it.readBytes() } }.getOrNull()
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

    private fun XmlPullParser.attrRelId(): String? {
        for (i in 0 until attributeCount) {
            val name = getAttributeName(i)
            val ns = getAttributeNamespace(i).orEmpty()
            if (name == "r:id" || (name.substringAfter(':') == "id" && ns.contains("relationships"))) {
                return getAttributeValue(i)
            }
        }
        return null
    }

    private fun parseHexColor(hex: String?): Long? {
        if (hex.isNullOrBlank()) return null
        val clean = hex.removePrefix("#")
        return when (clean.length) {
            6 -> runCatching { 0xFF000000L or clean.toLong(16) }.getOrNull()
            8 -> runCatching { clean.toLong(16) }.getOrNull()
            else -> null
        }
    }
}
