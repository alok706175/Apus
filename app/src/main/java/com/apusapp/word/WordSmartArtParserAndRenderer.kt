package com.apusapp.word

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object WordSmartArtParser {

    fun parse(
        zip: ZipFile,
        dataPath: String?,
        layoutPath: String?,
        colorsPath: String?,
        theme: WordThemeInfo
    ): WordSmartArtData? {
        val normData = dataPath?.let { normalizeWordPath(it) }
        if (normData == null && layoutPath == null) return null

        val layoutType = layoutPath?.let { parseLayoutType(zip, normalizeWordPath(it)) } ?: SmartArtLayoutType.LIST
        val palette = colorsPath?.let { parseColors(zip, normalizeWordPath(it), theme) } ?: emptyList()

        val rawNodes = mutableListOf<Triple<String, String, Long?>>() // id, type, fillColor
        val nodeTexts = mutableMapOf<String, String>()
        val connections = mutableListOf<SmartArtConnection>()
        val parentMap = mutableMapOf<String, String>()
        var drawingRelId: String? = null

        if (normData != null) {
            zip.getEntry(normData)?.let { entry ->
                runCatching {
                    zip.getInputStream(entry).use { input ->
                        val parser = newParser(input)
                        var curPtId = ""
                        var curPtType = ""
                        var curFill: Long? = null
                        val textSb = StringBuilder()
                        var inPt = false
                        var inSolidFill = false

                        var ev = parser.eventType
                        while (ev != XmlPullParser.END_DOCUMENT) {
                            when (ev) {
                                XmlPullParser.START_TAG -> {
                                    when (parser.localNameCompat()) {
                                        "pt" -> {
                                            inPt = true
                                            curPtId = parser.attr("modelId").orEmpty()
                                            curPtType = parser.attr("type").orEmpty()
                                            curFill = null
                                            textSb.clear()
                                        }
                                        "solidFill" -> if (inPt) inSolidFill = true
                                        "srgbClr" -> if (inPt && inSolidFill && curFill == null) {
                                            curFill = parseHexColor(parser.attr("val"))
                                        }
                                        "schemeClr" -> if (inPt && inSolidFill && curFill == null) {
                                            curFill = parser.attr("val")?.lowercase(Locale.ROOT)?.let { theme.colors[it] }
                                        }
                                        "t" -> if (inPt && parser.namespace?.endsWith("/main") == true) {
                                            textSb.append(parser.nextText())
                                        }
                                        "cxn" -> {
                                            val type = parser.attr("type").orEmpty()
                                            val src = parser.attr("srcId").orEmpty()
                                            val dst = parser.attr("destId").orEmpty()
                                            if (src.isNotEmpty() && dst.isNotEmpty()) {
                                                if (type == "parOf" || type.isEmpty()) {
                                                    parentMap[dst] = src
                                                }
                                                connections.add(SmartArtConnection(src, dst, type))
                                            }
                                        }
                                        "dataModelExt" -> {
                                            parser.attr("relId")?.let { drawingRelId = it }
                                        }
                                    }
                                }
                                XmlPullParser.END_TAG -> {
                                    when (parser.localNameCompat()) {
                                        "solidFill" -> inSolidFill = false
                                        "pt" -> {
                                            if (inPt && curPtId.isNotEmpty()) {
                                                rawNodes.add(Triple(curPtId, curPtType, curFill))
                                                nodeTexts[curPtId] = textSb.toString().trim()
                                            }
                                            inPt = false
                                        }
                                    }
                                }
                            }
                            ev = parser.next()
                        }
                    }
                }
            }
        }

        // Check for precomputed drawing*.xml if referenced
        val precomputedShapes = if (drawingRelId != null && normData != null) {
            val dataRelsPath = normData.substringBeforeLast('/') + "/_rels/" + normData.substringAfterLast('/') + ".rels"
            val drawingTarget = parseSingleRel(zip, dataRelsPath, drawingRelId!!)
            if (drawingTarget != null) {
                parsePrecomputedDrawing(zip, normalizeWordPath("word/diagrams/$drawingTarget"), theme)
            } else emptyList()
        } else emptyList()

        // Filter meaningful content nodes (exclude presentation/transition helper nodes)
        val contentNodes = rawNodes
            .filter { (id, type, _) ->
                val txt = nodeTexts[id].orEmpty()
                val isContentType = type.isEmpty() || type == "node" || type == "asst"
                isContentType && txt.isNotBlank()
            }
            .map { (id, _, fill) ->
                val pid = parentMap[id]
                SmartArtNode(
                    id = id,
                    text = nodeTexts[id].orEmpty(),
                    parentId = pid,
                    level = computeLevel(id, parentMap),
                    fillColorArgb = fill
                )
            }

        if (contentNodes.isEmpty() && precomputedShapes.isEmpty()) return null

        val contentIds = contentNodes.map { it.id }.toSet()
        val filteredConnections = connections.filter { it.sourceId in contentIds && it.destId in contentIds }

        return WordSmartArtData(
            layoutType = layoutType,
            nodes = contentNodes,
            connections = filteredConnections,
            precomputedShapes = precomputedShapes,
            paletteColors = palette
        )
    }

    private fun computeLevel(id: String, parentMap: Map<String, String>): Int {
        var lvl = 0
        var cur: String? = parentMap[id]
        val visited = mutableSetOf(id)
        while (cur != null && cur !in visited && lvl < 10) {
            visited.add(cur)
            lvl++
            cur = parentMap[cur]
        }
        return lvl
    }

    private fun parseLayoutType(zip: ZipFile, layoutPath: String): SmartArtLayoutType {
        val entry = zip.getEntry(layoutPath) ?: return SmartArtLayoutType.LIST
        var hint = ""
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newParser(input)
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        when (parser.localNameCompat()) {
                            "layoutDef" -> hint += " " + parser.attr("uniqueId").orEmpty()
                            "cat" -> hint += " " + parser.attr("type").orEmpty()
                        }
                    }
                    ev = parser.next()
                }
            }
        }
        val lower = hint.lowercase(Locale.ROOT)
        return when {
            lower.contains("hier") || lower.contains("org") || lower.contains("tree") -> SmartArtLayoutType.HIERARCHY
            lower.contains("cycle") || lower.contains("radial") || lower.contains("venn") -> SmartArtLayoutType.CYCLE
            lower.contains("pyra") -> SmartArtLayoutType.PYRAMID
            lower.contains("matrix") || lower.contains("grid") -> SmartArtLayoutType.MATRIX
            lower.contains("process") || lower.contains("chevron") || lower.contains("arrow") || lower.contains("lin") -> SmartArtLayoutType.PROCESS
            else -> SmartArtLayoutType.LIST
        }
    }

    private fun parseColors(zip: ZipFile, colorsPath: String, theme: WordThemeInfo): List<Long> {
        val entry = zip.getEntry(colorsPath) ?: return emptyList()
        val colors = mutableListOf<Long>()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newParser(input)
                var inFillClrLst = false
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "fillClrLst" -> inFillClrLst = true
                                "srgbClr" -> if (inFillClrLst) parseHexColor(parser.attr("val"))?.let { colors.add(it) }
                                "schemeClr" -> if (inFillClrLst) {
                                    parser.attr("val")?.lowercase(Locale.ROOT)?.let { theme.colors[it] }?.let { colors.add(it) }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> if (parser.localNameCompat() == "fillClrLst") inFillClrLst = false
                    }
                    ev = parser.next()
                }
            }
        }
        return colors
    }

    private fun parsePrecomputedDrawing(zip: ZipFile, path: String, theme: WordThemeInfo): List<SmartArtPrecomputedShape> {
        val entry = zip.getEntry(path) ?: return emptyList()
        val shapes = mutableListOf<SmartArtPrecomputedShape>()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newParser(input)
                var inSp = false
                var inSpPr = false
                var inSolidFill = false
                var xPt = 0f
                var yPt = 0f
                var wPt = 0f
                var hPt = 0f
                var geom = "roundRect"
                var fill: Long? = null
                val textSb = StringBuilder()

                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "sp" -> {
                                    inSp = true
                                    xPt = 0f; yPt = 0f; wPt = 0f; hPt = 0f
                                    geom = "roundRect"; fill = null; textSb.clear()
                                }
                                "spPr" -> if (inSp) inSpPr = true
                                "off" -> if (inSpPr) {
                                    xPt = (parser.attr("x")?.toFloatOrNull() ?: 0f) / 12700f
                                    yPt = (parser.attr("y")?.toFloatOrNull() ?: 0f) / 12700f
                                }
                                "ext" -> if (inSpPr) {
                                    wPt = (parser.attr("cx")?.toFloatOrNull() ?: 0f) / 12700f
                                    hPt = (parser.attr("cy")?.toFloatOrNull() ?: 0f) / 12700f
                                }
                                "prstGeom" -> if (inSpPr) geom = parser.attr("prst") ?: "roundRect"
                                "solidFill" -> if (inSpPr) inSolidFill = true
                                "srgbClr" -> if (inSpPr && inSolidFill && fill == null) {
                                    fill = parseHexColor(parser.attr("val"))
                                }
                                "schemeClr" -> if (inSpPr && inSolidFill && fill == null) {
                                    fill = parser.attr("val")?.lowercase(Locale.ROOT)?.let { theme.colors[it] }
                                }
                                "t" -> if (inSp && parser.namespace?.endsWith("/main") == true) textSb.append(parser.nextText())
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "solidFill" -> inSolidFill = false
                                "spPr" -> inSpPr = false
                                "sp" -> {
                                    if (inSp && wPt > 2f && hPt > 2f) {
                                        shapes.add(
                                            SmartArtPrecomputedShape(
                                                xPt = xPt,
                                                yPt = yPt,
                                                widthPt = wPt,
                                                heightPt = hPt,
                                                shapeType = geom,
                                                text = textSb.toString().trim(),
                                                fillColorArgb = fill
                                            )
                                        )
                                    }
                                    inSp = false
                                }
                            }
                        }
                    }
                    ev = parser.next()
                }
            }
        }
        return shapes
    }

    private fun parseSingleRel(zip: ZipFile, relsPath: String, relId: String): String? {
        val entry = zip.getEntry(relsPath) ?: return null
        return runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newParser(input)
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && parser.localNameCompat() == "Relationship") {
                        if (parser.getAttributeValue(null, "Id") == relId) {
                            return@use parser.getAttributeValue(null, "Target")
                        }
                    }
                    ev = parser.next()
                }
                null
            }
        }.getOrNull()
    }

    private fun normalizeWordPath(raw: String): String {
        val clean = raw.replace('\\', '/').removePrefix("/")
        return if (clean.startsWith("word/", ignoreCase = true)) clean else "word/$clean"
    }

    private fun parseHexColor(hex: String?): Long? {
        if (hex.isNullOrBlank()) return null
        val clean = hex.removePrefix("#").trim()
        if (clean.length != 6) return null
        return runCatching { 0xFF000000L or clean.toLong(16) }.getOrNull()
    }

    private fun newParser(input: java.io.InputStream): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newPullParser().apply { setInput(input, "UTF-8") }
    }

    private fun XmlPullParser.localNameCompat(): String = name?.substringAfter(':') ?: ""

    private fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) {
            if (getAttributeName(i).substringAfter(':') == localName) return getAttributeValue(i)
        }
        return null
    }
}

object WordSmartArtRenderer {

    private val DEFAULT_PALETTE = longArrayOf(
        0xFF4472C4L, 0xFF5B9BD5L, 0xFF70AD47L, 0xFFED7D31L,
        0xFFFFC000L, 0xFF264478L
    )

    fun draw(
        canvas: Canvas,
        smartArt: WordSmartArtData,
        xPt: Float,
        yPt: Float,
        widthPt: Float,
        heightPt: Float
    ) {
        val bounds = RectF(xPt, yPt, xPt + widthPt, yPt + heightPt)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(248, 250, 252)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        canvas.drawRoundRect(bounds, 5f, 5f, bgPaint)
        canvas.drawRoundRect(bounds, 5f, 5f, borderPaint)

        if (smartArt.precomputedShapes.isNotEmpty()) {
            drawPrecomputedShapes(canvas, smartArt.precomputedShapes, bounds)
            return
        }

        if (smartArt.nodes.isEmpty()) {
            drawEmptyFallback(canvas, bounds)
            return
        }

        val inner = RectF(xPt + 10f, yPt + 10f, xPt + widthPt - 10f, yPt + heightPt - 10f)
        when (smartArt.layoutType) {
            SmartArtLayoutType.HIERARCHY -> drawHierarchy(canvas, smartArt, inner)
            SmartArtLayoutType.CYCLE -> drawCycle(canvas, smartArt, inner)
            SmartArtLayoutType.PROCESS -> drawProcess(canvas, smartArt, inner)
            SmartArtLayoutType.PYRAMID -> drawPyramid(canvas, smartArt, inner)
            SmartArtLayoutType.MATRIX -> drawMatrix(canvas, smartArt, inner)
            SmartArtLayoutType.LIST -> drawList(canvas, smartArt, inner)
        }
    }

    private fun paletteColor(smartArt: WordSmartArtData, index: Int, explicit: Long?): Int {
        if (explicit != null) return (explicit and 0xFFFFFFFFL).toInt()
        val pal = smartArt.paletteColors
        val argb = if (pal.isNotEmpty()) pal[index % pal.size] else DEFAULT_PALETTE[index % DEFAULT_PALETTE.size]
        return (argb and 0xFFFFFFFFL).toInt()
    }

    private fun drawPrecomputedShapes(canvas: Canvas, shapes: List<SmartArtPrecomputedShape>, bounds: RectF) {
        val minX = shapes.minOf { it.xPt }
        val minY = shapes.minOf { it.yPt }
        val maxX = shapes.maxOf { it.xPt + it.widthPt }
        val maxY = shapes.maxOf { it.yPt + it.heightPt }
        val spanW = (maxX - minX).coerceAtLeast(1f)
        val spanH = (maxY - minY).coerceAtLeast(1f)
        val pad = 8f
        val scale = min((bounds.width() - pad * 2) / spanW, (bounds.height() - pad * 2) / spanH)
        val offX = bounds.left + (bounds.width() - spanW * scale) / 2f
        val offY = bounds.top + (bounds.height() - spanH * scale) / 2f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        shapes.forEachIndexed { idx, s ->
            val r = RectF(
                offX + (s.xPt - minX) * scale,
                offY + (s.yPt - minY) * scale,
                offX + (s.xPt - minX + s.widthPt) * scale,
                offY + (s.yPt - minY + s.heightPt) * scale
            )
            fillPaint.color = ((s.fillColorArgb ?: DEFAULT_PALETTE[idx % DEFAULT_PALETTE.size]) and 0xFFFFFFFFL).toInt()
            if (s.shapeType.contains("ellipse", ignoreCase = true)) {
                canvas.drawOval(r, fillPaint)
            } else {
                canvas.drawRoundRect(r, 4f, 4f, fillPaint)
            }
            if (s.text.isNotBlank()) {
                drawCenteredNodeText(canvas, s.text, r, Color.WHITE)
            }
        }
    }

    private fun drawHierarchy(canvas: Canvas, smartArt: WordSmartArtData, area: RectF) {
        val nodesByLevel = smartArt.nodes.groupBy { it.level }.toSortedMap()
        val levelCount = nodesByLevel.size.coerceAtLeast(1)
        val rowH = area.height() / levelCount
        val boxH = (rowH * 0.62f).coerceIn(20f, 44f)
        val rects = mutableMapOf<String, RectF>()

        var lvlIdx = 0
        for ((_, levelNodes) in nodesByLevel) {
            val count = levelNodes.size.coerceAtLeast(1)
            val colW = area.width() / count
            val boxW = (colW * 0.78f).coerceIn(36f, 120f)
            val top = area.top + lvlIdx * rowH + (rowH - boxH) / 2f
            levelNodes.forEachIndexed { i, node ->
                val cx = area.left + i * colW + colW / 2f
                rects[node.id] = RectF(cx - boxW / 2f, top, cx + boxW / 2f, top + boxH)
            }
            lvlIdx++
        }

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            strokeWidth = 1.2f
            style = Paint.Style.STROKE
        }
        for (node in smartArt.nodes) {
            val childR = rects[node.id] ?: continue
            val parentR = node.parentId?.let { rects[it] } ?: continue
            val midY = (parentR.bottom + childR.top) / 2f
            canvas.drawLine(parentR.centerX(), parentR.bottom, parentR.centerX(), midY, linePaint)
            canvas.drawLine(parentR.centerX(), midY, childR.centerX(), midY, linePaint)
            canvas.drawLine(childR.centerX(), midY, childR.centerX(), childR.top, linePaint)
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        smartArt.nodes.forEachIndexed { idx, node ->
            val r = rects[node.id] ?: return@forEachIndexed
            fillPaint.color = paletteColor(smartArt, node.level + idx, node.fillColorArgb)
            canvas.drawRoundRect(r, 4f, 4f, fillPaint)
            drawCenteredNodeText(canvas, node.text, r, Color.WHITE)
        }
    }

    private fun drawCycle(canvas: Canvas, smartArt: WordSmartArtData, area: RectF) {
        val n = smartArt.nodes.size.coerceAtLeast(1)
        val radius = (min(area.width(), area.height()) * 0.34f).coerceAtLeast(24f)
        val nodeW = (min(area.width(), area.height()) * 0.28f).coerceIn(36f, 88f)
        val nodeH = (nodeW * 0.56f).coerceIn(22f, 42f)
        val cx = area.centerX()
        val cy = area.centerY()

        val centers = (0 until n).map { i ->
            val angle = -Math.PI / 2.0 + 2.0 * Math.PI * i / n
            (cx + radius * cos(angle)).toFloat() to (cy + radius * sin(angle)).toFloat()
        }

        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            strokeWidth = 1.3f
            style = Paint.Style.STROKE
        }
        if (n >= 2) {
            for (i in 0 until n) {
                val (x1, y1) = centers[i]
                val (x2, y2) = centers[(i + 1) % n]
                drawArrowLine(canvas, x1, y1, x2, y2, arrowPaint)
            }
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        smartArt.nodes.forEachIndexed { idx, node ->
            val (nx, ny) = centers[idx]
            val r = RectF(nx - nodeW / 2f, ny - nodeH / 2f, nx + nodeW / 2f, ny + nodeH / 2f)
            fillPaint.color = paletteColor(smartArt, idx, node.fillColorArgb)
            canvas.drawRoundRect(r, 8f, 8f, fillPaint)
            drawCenteredNodeText(canvas, node.text, r, Color.WHITE)
        }
    }

    private fun drawProcess(canvas: Canvas, smartArt: WordSmartArtData, area: RectF) {
        val n = smartArt.nodes.size.coerceAtLeast(1)
        val gap = 14f
        val boxW = ((area.width() - gap * (n - 1)) / n).coerceAtLeast(28f)
        val boxH = (area.height() * 0.56f).coerceIn(26f, 64f)
        val top = area.centerY() - boxH / 2f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            strokeWidth = 1.4f
            style = Paint.Style.STROKE
        }

        smartArt.nodes.forEachIndexed { idx, node ->
            val left = area.left + idx * (boxW + gap)
            val r = RectF(left, top, left + boxW, top + boxH)
            fillPaint.color = paletteColor(smartArt, idx, node.fillColorArgb)
            canvas.drawRoundRect(r, 5f, 5f, fillPaint)
            drawCenteredNodeText(canvas, node.text, r, Color.WHITE)
            if (idx < n - 1) {
                drawArrowLine(canvas, r.right + 2f, r.centerY(), r.right + gap - 2f, r.centerY(), arrowPaint)
            }
        }
    }

    private fun drawPyramid(canvas: Canvas, smartArt: WordSmartArtData, area: RectF) {
        val n = smartArt.nodes.size.coerceAtLeast(1)
        val gap = 3f
        val layerH = ((area.height() - gap * (n - 1)) / n).coerceAtLeast(14f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        smartArt.nodes.forEachIndexed { idx, node ->
            val topFrac = idx.toFloat() / n
            val botFrac = (idx + 1).toFloat() / n
            val topHalfW = (area.width() * 0.5f) * (0.18f + 0.82f * topFrac)
            val botHalfW = (area.width() * 0.5f) * (0.18f + 0.82f * botFrac)
            val y1 = area.top + idx * (layerH + gap)
            val y2 = y1 + layerH
            val cx = area.centerX()

            val path = Path().apply {
                moveTo(cx - topHalfW, y1)
                lineTo(cx + topHalfW, y1)
                lineTo(cx + botHalfW, y2)
                lineTo(cx - botHalfW, y2)
                close()
            }
            fillPaint.color = paletteColor(smartArt, idx, node.fillColorArgb)
            canvas.drawPath(path, fillPaint)
            val textRect = RectF(cx - botHalfW * 0.75f, y1, cx + botHalfW * 0.75f, y2)
            drawCenteredNodeText(canvas, node.text, textRect, Color.WHITE)
        }
    }

    private fun drawMatrix(canvas: Canvas, smartArt: WordSmartArtData, area: RectF) {
        val n = smartArt.nodes.size.coerceAtLeast(1)
        val cols = ceil(sqrt(n.toDouble())).toInt().coerceAtLeast(1)
        val rows = ceil(n.toDouble() / cols).toInt().coerceAtLeast(1)
        val gap = 6f
        val cellW = (area.width() - gap * (cols - 1)) / cols
        val cellH = (area.height() - gap * (rows - 1)) / rows
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        smartArt.nodes.forEachIndexed { idx, node ->
            val rIdx = idx / cols
            val cIdx = idx % cols
            val left = area.left + cIdx * (cellW + gap)
            val top = area.top + rIdx * (cellH + gap)
            val r = RectF(left, top, left + cellW, top + cellH)
            fillPaint.color = paletteColor(smartArt, idx, node.fillColorArgb)
            canvas.drawRoundRect(r, 4f, 4f, fillPaint)
            drawCenteredNodeText(canvas, node.text, r, Color.WHITE)
        }
    }

    private fun drawList(canvas: Canvas, smartArt: WordSmartArtData, area: RectF) {
        val n = smartArt.nodes.size.coerceAtLeast(1)
        val gap = 5f
        val rowH = ((area.height() - gap * (n - 1)) / n).coerceIn(18f, 44f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        smartArt.nodes.forEachIndexed { idx, node ->
            val indent = (node.level * 12f).coerceAtMost(area.width() * 0.35f)
            val top = area.top + idx * (rowH + gap)
            if (top + rowH > area.bottom + 2f) return@forEachIndexed
            val r = RectF(area.left + indent, top, area.right, top + rowH)
            fillPaint.color = paletteColor(smartArt, idx, node.fillColorArgb)
            canvas.drawRoundRect(r, 4f, 4f, fillPaint)
            drawCenteredNodeText(canvas, node.text, r, Color.WHITE)
        }
    }

    private fun drawArrowLine(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, paint: Paint) {
        canvas.drawLine(x1, y1, x2, y2, paint)
        val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val headLen = 5f
        val a1 = angle + Math.PI * 0.82
        val a2 = angle - Math.PI * 0.82
        canvas.drawLine(x2, y2, (x2 + headLen * cos(a1)).toFloat(), (y2 + headLen * sin(a1)).toFloat(), paint)
        canvas.drawLine(x2, y2, (x2 + headLen * cos(a2)).toFloat(), (y2 + headLen * sin(a2)).toFloat(), paint)
    }

    private fun drawCenteredNodeText(canvas: Canvas, text: String, rect: RectF, textColor: Int) {
        val pad = 4f
        val availW = (rect.width() - pad * 2).roundToInt().coerceAtLeast(8)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = min(10f, (rect.height() * 0.36f).coerceIn(6.5f, 10f))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val sl = StaticLayout.Builder.obtain(text, 0, text.length, tp, availW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(3)
            .setIncludePad(false)
            .build()
        val ty = rect.top + ((rect.height() - sl.height) / 2f).coerceAtLeast(1f)
        canvas.save()
        canvas.clipRect(rect)
        canvas.translate(rect.left + pad, ty)
        sl.draw(canvas)
        canvas.restore()
    }

    private fun drawEmptyFallback(canvas: Canvas, bounds: RectF) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 10f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("[SmartArt Diagram]", bounds.centerX(), bounds.centerY() + 3f, tp)
    }
}
