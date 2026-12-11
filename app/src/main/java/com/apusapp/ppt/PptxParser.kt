package com.apusapp.ppt

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Native Android OOXML (.pptx) parser using ZipFile + XmlPullParser.
 * Extracts slide dimensions, solid/gradient backgrounds, positioned text boxes,
 * formatted runs, bullet/numbered lists, shapes, tables, and embedded images.
 */
object PptxParser {

    fun parse(file: File): Result<PptPresentationModel> = runCatching {
        ZipFile(file).use { zip ->
            val presEntry = zip.getEntry("ppt/presentation.xml")
                ?: throw IllegalArgumentException("Invalid PPTX: missing ppt/presentation.xml")

            val presRels = parseRels(zip, "ppt/_rels/presentation.xml.rels")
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
                                parser.attr("cx")?.toFloatOrNull()?.let { slideW = (it / 12700f).coerceIn(360f, 1600f) }
                                parser.attr("cy")?.toFloatOrNull()?.let { slideH = (it / 12700f).coerceIn(270f, 1200f) }
                            }
                            "sldId" -> {
                                val rId = parser.attr("id")
                                if (!rId.isNullOrBlank()) slideRelIds.add(rId)
                            }
                        }
                    }
                    event = parser.next()
                }
            }

            val slidePaths = slideRelIds.mapNotNull { rId ->
                presRels[rId]?.let { target ->
                    when {
                        target.startsWith("/") -> target.drop(1)
                        target.startsWith("ppt/") -> target
                        else -> "ppt/$target"
                    }
                }
            }.ifEmpty {
                zip.entries().toList()
                    .map { it.name }
                    .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
                    .sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            }

            val slides = mutableListOf<PptSlideModel>()
            slidePaths.forEachIndexed { idx, sPath ->
                val sEntry = zip.getEntry(sPath) ?: return@forEachIndexed
                val relPath = sPath.replace("ppt/slides/", "ppt/slides/_rels/") + ".rels"
                val slideRels = parseRels(zip, relPath)
                val slide = zip.getInputStream(sEntry).use { input ->
                    parseSlide(input, idx, slideW * 12700f, slideH * 12700f, zip, slideRels)
                }
                slides.add(slide)
            }

            PptPresentationModel(
                title = file.nameWithoutExtension,
                slides = slides.ifEmpty { listOf(PptSlideModel(index = 0)) },
                slideWidthPt = slideW,
                slideHeightPt = slideH,
                format = "PPTX",
                isReadOnlyLegacy = false,
                sourceFile = file
            )
        }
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
        slideRels: Map<String, String>
    ): PptSlideModel {
        val elements = mutableListOf<PptSlideElement>()
        var bgColor = 0xFFFFFFFFL
        var gradEnd: Long? = null
        var bgImageBytes: ByteArray? = null

        val parser = newXmlParser(input)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.localNameCompat()) {
                    "bg" -> {
                        val bgRes = parseBackground(parser, zip, slideRels)
                        bgColor = bgRes.first
                        gradEnd = bgRes.second
                        bgImageBytes = bgRes.third
                    }
                    "sp" -> {
                        parseShapeOrTextBox(parser, slideWemu, slideHemu)?.let { elements.add(it) }
                    }
                    "pic" -> {
                        parsePicture(parser, slideWemu, slideHemu, zip, slideRels)?.let { elements.add(it) }
                    }
                    "graphicFrame" -> {
                        parseGraphicFrameTable(parser, slideWemu, slideHemu)?.let { elements.add(it) }
                    }
                }
            }
            event = parser.next()
        }

        return PptSlideModel(
            index = slideIndex,
            elements = elements,
            backgroundColorArgb = bgColor,
            gradientEndColorArgb = gradEnd,
            backgroundImageBytes = bgImageBytes
        )
    }

    private fun parseBackground(
        parser: XmlPullParser,
        zip: ZipFile,
        slideRels: Map<String, String>
    ): Triple<Long, Long?, ByteArray?> {
        var bg = 0xFFFFFFFFL
        var gradEnd: Long? = null
        var bgImg: ByteArray? = null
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
                            gradColors = mutableListOf()
                        }
                        "srgbClr" -> {
                            parseHexColor(parser.attr("val"))?.let { c ->
                                if (inGrad) gradColors.add(c) else bg = c
                            }
                        }
                        "blip" -> {
                            val rId = parser.attr("embed")
                            if (rId != null) bgImg = loadMediaBytes(zip, slideRels[rId])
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
        return Triple(bg, gradEnd, bgImg)
    }

    private fun parseShapeOrTextBox(
        parser: XmlPullParser,
        slideWemu: Float,
        slideHemu: Float
    ): PptSlideElement? {
        var normL = 0.06f
        var normT = 0.08f
        var normR = 0.94f
        var normB = 0.88f
        var shapeType = PptShapeType.RECTANGLE
        var fillColor: Long? = null
        var borderColor: Long? = null
        val paragraphs = mutableListOf<PptParagraph>()

        var inSpPr = false
        var inLn = false
        var inTxBody = false
        var curRuns = mutableListOf<PptTextRun>()
        var curAlign = PptAlignment.LEFT
        var curBullet = false
        var curNumbered = false
        var curBold = false
        var curItalic = false
        var curSize = 16f
        var curColor = 0xFF111827L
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
                        "ln" -> if (inSpPr) inLn = true
                        "txBody" -> inTxBody = true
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
                            normB = (normT + cy / slideHemu).coerceIn(normT + 0.02f, 1f)
                        }
                        "prstGeom" -> if (inSpPr) {
                            shapeType = when (parser.attr("prst")?.lowercase()) {
                                "roundrect" -> PptShapeType.ROUNDED_RECT
                                "ellipse" -> PptShapeType.OVAL
                                "line", "straightconnector1" -> PptShapeType.LINE
                                else -> PptShapeType.RECTANGLE
                            }
                        }
                        "srgbClr" -> {
                            val c = parseHexColor(parser.attr("val"))
                            if (c != null) {
                                if (inRun) curColor = c
                                else if (inLn) borderColor = c
                                else if (inSpPr) fillColor = c
                            }
                        }
                        "p" -> if (inTxBody) {
                            curRuns = mutableListOf()
                            curAlign = PptAlignment.LEFT
                            curBullet = false
                            curNumbered = false
                        }
                        "pPr" -> if (inTxBody) {
                            curAlign = when (parser.attr("algn")?.lowercase()) {
                                "ctr" -> PptAlignment.CENTER
                                "r" -> PptAlignment.RIGHT
                                else -> PptAlignment.LEFT
                            }
                        }
                        "buChar" -> if (inTxBody) curBullet = true
                        "buAutoNum" -> if (inTxBody) curNumbered = true
                        "r" -> if (inTxBody) {
                            inRun = true
                            curBold = false
                            curItalic = false
                            curSize = 16f
                            curColor = 0xFF111827L
                        }
                        "rPr", "defRPr" -> if (inTxBody) {
                            parser.attr("b")?.let { curBold = it == "1" || it == "true" }
                            parser.attr("i")?.let { curItalic = it == "1" || it == "true" }
                            parser.attr("sz")?.toFloatOrNull()?.let { curSize = (it / 100f).coerceIn(8f, 54f) }
                        }
                        "t" -> if (inRun) {
                            val txt = parser.nextText()
                            depth-- // nextText consumes </a:t>
                            if (txt.isNotEmpty()) {
                                curRuns.add(PptTextRun(txt, curBold, curItalic, curSize, curColor))
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "spPr" -> inSpPr = false
                        "ln" -> inLn = false
                        "txBody" -> inTxBody = false
                        "r" -> inRun = false
                        "p" -> if (inTxBody && curRuns.isNotEmpty()) {
                            paragraphs.add(PptParagraph(curRuns.toList(), curAlign, curBullet, curNumbered))
                        }
                    }
                    depth--
                }
            }
        }

        return if (paragraphs.isNotEmpty()) {
            PptSlideElement.TextBox(
                normLeft = normL,
                normTop = normT,
                normRight = normR,
                normBottom = normB,
                paragraphs = paragraphs,
                fillColorArgb = fillColor,
                borderColorArgb = borderColor
            )
        } else if (fillColor != null || borderColor != null) {
            PptSlideElement.ShapeElement(
                normLeft = normL,
                normTop = normT,
                normRight = normR,
                normBottom = normB,
                shapeType = shapeType,
                fillColorArgb = fillColor,
                borderColorArgb = borderColor
            )
        } else null
    }

    private fun parsePicture(
        parser: XmlPullParser,
        slideWemu: Float,
        slideHemu: Float,
        zip: ZipFile,
        slideRels: Map<String, String>
    ): PptSlideElement.ImageElement? {
        var normL = 0.05f
        var normT = 0.05f
        var normR = 0.95f
        var normB = 0.95f
        var relId: String? = null
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "off" -> {
                            val x = parser.attr("x")?.toFloatOrNull() ?: 0f
                            val y = parser.attr("y")?.toFloatOrNull() ?: 0f
                            normL = (x / slideWemu).coerceIn(0f, 0.98f)
                            normT = (y / slideHemu).coerceIn(0f, 0.98f)
                        }
                        "ext" -> {
                            val cx = parser.attr("cx")?.toFloatOrNull() ?: slideWemu
                            val cy = parser.attr("cy")?.toFloatOrNull() ?: slideHemu
                            normR = (normL + cx / slideWemu).coerceIn(normL + 0.02f, 1f)
                            normB = (normT + cy / slideHemu).coerceIn(normT + 0.02f, 1f)
                        }
                        "blip" -> relId = parser.attr("embed") ?: parser.attr("link")
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        val target = relId?.let { slideRels[it] }
        val bytes = loadMediaBytes(zip, target) ?: return null
        return PptSlideElement.ImageElement(
            normLeft = normL,
            normTop = normT,
            normRight = normR,
            normBottom = normB,
            imageBytes = bytes,
            extension = target?.substringAfterLast('.', "png") ?: "png"
        )
    }

    private fun parseGraphicFrameTable(
        parser: XmlPullParser,
        slideWemu: Float,
        slideHemu: Float
    ): PptSlideElement.TableElement? {
        var normL = 0.08f
        var normT = 0.2f
        var normR = 0.92f
        var normB = 0.8f
        val rows = mutableListOf<List<String>>()
        var curRow = mutableListOf<String>()
        var curCellSb = StringBuilder()
        var inTable = false
        var inCell = false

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
                            normL = (x / slideWemu).coerceIn(0f, 0.95f)
                            normT = (y / slideHemu).coerceIn(0f, 0.95f)
                        }
                        "ext" -> if (!inTable) {
                            val cx = parser.attr("cx")?.toFloatOrNull() ?: (slideWemu * 0.8f)
                            val cy = parser.attr("cy")?.toFloatOrNull() ?: (slideHemu * 0.5f)
                            normR = (normL + cx / slideWemu).coerceIn(normL + 0.05f, 1f)
                            normB = (normT + cy / slideHemu).coerceIn(normT + 0.05f, 1f)
                        }
                        "tbl" -> inTable = true
                        "tr" -> if (inTable) curRow = mutableListOf()
                        "tc" -> if (inTable) { inCell = true; curCellSb = StringBuilder() }
                        "t" -> if (inCell) {
                            curCellSb.append(parser.nextText())
                            depth--
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "tc" -> if (inTable) { curRow.add(curCellSb.toString().trim()); inCell = false }
                        "tr" -> if (inTable && curRow.isNotEmpty()) rows.add(curRow.toList())
                        "tbl" -> inTable = false
                    }
                    depth--
                }
            }
        }
        return if (rows.isNotEmpty()) PptSlideElement.TableElement(normLeft = normL, normTop = normT, normRight = normR, normBottom = normB, rows = rows) else null
    }

    private fun loadMediaBytes(zip: ZipFile, target: String?): ByteArray? {
        if (target.isNullOrBlank()) return null
        val clean = target.removePrefix("../").removePrefix("/")
        val entryPath = if (clean.startsWith("ppt/")) clean else "ppt/$clean"
        val entry = zip.getEntry(entryPath) ?: return null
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

    private fun parseHexColor(hex: String?): Long? {
        if (hex.isNullOrBlank()) return null
        val clean = hex.removePrefix("#")
        if (clean.length != 6) return null
        return runCatching { 0xFF000000L or clean.toLong(16) }.getOrNull()
    }
}
