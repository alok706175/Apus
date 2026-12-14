package com.apusapp.word

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

object WordChartParser {

    fun parse(zip: ZipFile, chartPath: String, theme: WordThemeInfo): WordChartData? {
        val normalized = chartPath.removePrefix("/")
        val entry = zip.getEntry(normalized)
            ?: zip.getEntry("word/$normalized")
            ?: return null

        return runCatching {
            zip.getInputStream(entry).use { input ->
                val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
                val parser = factory.newPullParser().apply { setInput(input, "UTF-8") }

                var chartType = WordChartType.UNSUPPORTED
                var unsupportedName = ""
                var grouping = WordChartGrouping.CLUSTERED
                var legendPos = WordLegendPosition.NONE
                var title = ""
                var catAxisTitle = ""
                var valAxisTitle = ""
                var showDataLabels = false
                var showPercent = false
                val seriesList = mutableListOf<WordChartSeries>()

                var inTitle = false
                var inPlotArea = false
                var inCatAx = false
                var inValAx = false
                var inAxTitle = false
                val titleSb = StringBuilder()
                val axTitleSb = StringBuilder()

                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (val tag = parser.localNameCompat()) {
                                "title" -> {
                                    if (inCatAx || inValAx) {
                                        inAxTitle = true
                                        axTitleSb.clear()
                                    } else if (!inPlotArea) {
                                        inTitle = true
                                        titleSb.clear()
                                    }
                                }
                                "plotArea" -> inPlotArea = true
                                "catAx", "dateAx" -> inCatAx = true
                                "valAx" -> inValAx = true
                                "t" -> {
                                    val txt = parser.nextText()
                                    if (inTitle) titleSb.append(txt)
                                    else if (inAxTitle) axTitleSb.append(txt)
                                }
                                "legend" -> {
                                    if (legendPos == WordLegendPosition.NONE) {
                                        legendPos = WordLegendPosition.BOTTOM
                                    }
                                }
                                "legendPos" -> {
                                    legendPos = when (parser.attr("val")?.lowercase(Locale.ROOT)) {
                                        "t" -> WordLegendPosition.TOP
                                        "l" -> WordLegendPosition.LEFT
                                        "r", "tr" -> WordLegendPosition.RIGHT
                                        else -> WordLegendPosition.BOTTOM
                                    }
                                }
                                "barChart", "bar3DChart" -> {
                                    chartType = WordChartType.COLUMN
                                    parseChartElement(parser, theme, seriesList) { dir, grp, dLbl, pct ->
                                        if (dir == "bar") chartType = WordChartType.BAR
                                        grouping = grp
                                        showDataLabels = showDataLabels || dLbl
                                        showPercent = showPercent || pct
                                    }
                                }
                                "lineChart", "line3DChart" -> {
                                    chartType = WordChartType.LINE
                                    parseChartElement(parser, theme, seriesList) { _, grp, dLbl, pct ->
                                        grouping = grp
                                        showDataLabels = showDataLabels || dLbl
                                        showPercent = showPercent || pct
                                    }
                                }
                                "areaChart", "area3DChart" -> {
                                    chartType = WordChartType.AREA
                                    parseChartElement(parser, theme, seriesList) { _, grp, dLbl, pct ->
                                        grouping = grp
                                        showDataLabels = showDataLabels || dLbl
                                        showPercent = showPercent || pct
                                    }
                                }
                                "pieChart", "pie3DChart" -> {
                                    chartType = WordChartType.PIE
                                    parseChartElement(parser, theme, seriesList) { _, _, dLbl, pct ->
                                        showDataLabels = showDataLabels || dLbl
                                        showPercent = showPercent || pct
                                    }
                                }
                                "doughnutChart" -> {
                                    chartType = WordChartType.DOUGHNUT
                                    parseChartElement(parser, theme, seriesList) { _, _, dLbl, pct ->
                                        showDataLabels = showDataLabels || dLbl
                                        showPercent = showPercent || pct
                                    }
                                }
                                "scatterChart" -> {
                                    chartType = WordChartType.SCATTER
                                    parseChartElement(parser, theme, seriesList) { _, _, dLbl, pct ->
                                        showDataLabels = showDataLabels || dLbl
                                        showPercent = showPercent || pct
                                    }
                                }
                                else -> {
                                    if (inPlotArea && tag.endsWith("Chart") && chartType == WordChartType.UNSUPPORTED) {
                                        unsupportedName = tag
                                        parseChartElement(parser, theme, seriesList) { _, _, _, _ -> }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.localNameCompat()) {
                                "title" -> {
                                    if (inAxTitle) {
                                        val t = axTitleSb.toString().trim()
                                        if (inCatAx && catAxisTitle.isEmpty()) catAxisTitle = t
                                        else if (inValAx && valAxisTitle.isEmpty()) valAxisTitle = t
                                        inAxTitle = false
                                    } else if (inTitle) {
                                        title = titleSb.toString().trim()
                                        inTitle = false
                                    }
                                }
                                "plotArea" -> inPlotArea = false
                                "catAx", "dateAx" -> inCatAx = false
                                "valAx" -> inValAx = false
                            }
                        }
                    }
                    event = parser.next()
                }

                WordChartData(
                    type = chartType,
                    title = title,
                    grouping = grouping,
                    legendPosition = legendPos,
                    series = seriesList,
                    categoryAxisTitle = catAxisTitle,
                    valueAxisTitle = valAxisTitle,
                    showDataLabels = showDataLabels,
                    showPercent = showPercent,
                    unsupportedTypeName = unsupportedName
                )
            }
        }.getOrNull()
    }

    private fun parseChartElement(
        parser: XmlPullParser,
        theme: WordThemeInfo,
        outSeries: MutableList<WordChartSeries>,
        onProps: (barDir: String?, grouping: WordChartGrouping, showDLbls: Boolean, showPct: Boolean) -> Unit
    ) {
        var barDir: String? = null
        var grouping = WordChartGrouping.CLUSTERED
        var showDLbls = false
        var showPct = false
        var inDLbls = false
        var depth = 1

        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "barDir" -> barDir = parser.attr("val")?.lowercase(Locale.ROOT)
                        "grouping" -> {
                            grouping = when (parser.attr("val")?.lowercase(Locale.ROOT)) {
                                "stacked" -> WordChartGrouping.STACKED
                                "percentstacked" -> WordChartGrouping.PERCENT_STACKED
                                else -> WordChartGrouping.CLUSTERED
                            }
                        }
                        "dLbls" -> inDLbls = true
                        "showVal" -> if (inDLbls && parser.attr("val") != "0") showDLbls = true
                        "showPercent" -> if (inDLbls && parser.attr("val") != "0") showPct = true
                        "ser" -> {
                            outSeries.add(parseSeries(parser, theme, outSeries.size))
                            depth-- // parseSeries consumes </c:ser>
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.localNameCompat() == "dLbls") inDLbls = false
                    depth--
                }
            }
        }
        onProps(barDir, grouping, showDLbls, showPct)
    }

    private fun parseSeries(
        parser: XmlPullParser,
        theme: WordThemeInfo,
        fallbackIndex: Int
    ): WordChartSeries {
        var name = "Series ${fallbackIndex + 1}"
        var colorArgb: Long? = null
        val categories = mutableListOf<String>()
        val values = mutableListOf<Double>()
        val xValues = mutableListOf<Double>()

        var inTx = false
        var inCat = false
        var inVal = false
        var inXVal = false
        var inYVal = false
        var inSpPr = false
        var inSolidFill = false
        var depth = 1

        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "tx" -> inTx = true
                        "cat" -> inCat = true
                        "val" -> inVal = true
                        "xVal" -> inXVal = true
                        "yVal" -> inYVal = true
                        "spPr" -> inSpPr = true
                        "solidFill" -> if (inSpPr) inSolidFill = true
                        "srgbClr" -> if (inSolidFill && colorArgb == null) {
                            parseHexColor(parser.attr("val"))?.let { colorArgb = it }
                        }
                        "schemeClr" -> if (inSolidFill && colorArgb == null) {
                            val key = parser.attr("val")?.lowercase(Locale.ROOT)
                            if (key != null) colorArgb = theme.colors[key]
                        }
                        "v", "t" -> {
                            val txt = parser.nextText().trim()
                            depth-- // nextText() consumes closing tag
                            when {
                                inTx && txt.isNotEmpty() -> name = txt
                                inCat -> categories.add(txt)
                                inXVal -> txt.toDoubleOrNull()?.let { xValues.add(it) }
                                inVal || inYVal -> values.add(txt.toDoubleOrNull() ?: 0.0)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.localNameCompat()) {
                        "tx" -> inTx = false
                        "cat" -> inCat = false
                        "val" -> inVal = false
                        "xVal" -> inXVal = false
                        "yVal" -> inYVal = false
                        "solidFill" -> inSolidFill = false
                        "spPr" -> inSpPr = false
                    }
                    depth--
                }
            }
        }
        return WordChartSeries(
            name = name,
            categories = categories,
            values = values,
            xValues = xValues,
            colorArgb = colorArgb
        )
    }

    private fun parseHexColor(hex: String?): Long? {
        if (hex.isNullOrBlank()) return null
        val clean = hex.removePrefix("#").trim()
        if (clean.length != 6) return null
        return runCatching { 0xFF000000L or clean.toLong(16) }.getOrNull()
    }

    private fun XmlPullParser.localNameCompat(): String = name?.substringAfter(':') ?: ""

    private fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) {
            if (getAttributeName(i).substringAfter(':') == localName) return getAttributeValue(i)
        }
        return null
    }
}

object WordChartRenderer {

    private val DEFAULT_PALETTE = longArrayOf(
        0xFF4472C4L, 0xFFED7D31L, 0xFF70AD47L, 0xFFFFC000L,
        0xFF5B9BD5L, 0xFFA5A5A5L, 0xFF264478L, 0xFF9E480EL
    )

    fun draw(
        canvas: Canvas,
        chart: WordChartData,
        xPt: Float,
        yPt: Float,
        widthPt: Float,
        heightPt: Float
    ) {
        val bounds = RectF(xPt, yPt, xPt + widthPt, yPt + heightPt)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(209, 213, 219)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        canvas.drawRoundRect(bounds, 4f, 4f, bgPaint)
        canvas.drawRoundRect(bounds, 4f, 4f, borderPaint)

        if (chart.type == WordChartType.UNSUPPORTED || chart.series.isEmpty()) {
            drawFallback(canvas, chart, bounds)
            return
        }

        val pad = 10f
        var plotTop = yPt + pad
        var plotBottom = yPt + heightPt - pad
        var plotLeft = xPt + pad
        var plotRight = xPt + widthPt - pad

        if (chart.title.isNotBlank()) {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(17, 24, 39)
                textSize = (widthPt * 0.036f).coerceIn(9.5f, 13.5f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val titleY = plotTop + titlePaint.textSize + 1f
            canvas.drawText(ellipsize(chart.title, titlePaint, widthPt - pad * 2), xPt + widthPt / 2f, titleY, titlePaint)
            plotTop = titleY + 8f
        }

        // Legend reservation
        val legendEntries = buildLegendEntries(chart)
        val showLegend = chart.legendPosition != WordLegendPosition.NONE && legendEntries.isNotEmpty()
        var legendRect: RectF? = null
        if (showLegend) {
            when (chart.legendPosition) {
                WordLegendPosition.TOP -> {
                    val lh = 16f
                    legendRect = RectF(plotLeft, plotTop, plotRight, plotTop + lh)
                    plotTop += lh + 4f
                }
                WordLegendPosition.BOTTOM -> {
                    val lh = 18f
                    legendRect = RectF(plotLeft, plotBottom - lh, plotRight, plotBottom)
                    plotBottom -= lh + 4f
                }
                WordLegendPosition.LEFT -> {
                    val lw = (widthPt * 0.24f).coerceIn(48f, 95f)
                    legendRect = RectF(plotLeft, plotTop, plotLeft + lw, plotBottom)
                    plotLeft += lw + 6f
                }
                WordLegendPosition.RIGHT -> {
                    val lw = (widthPt * 0.24f).coerceIn(48f, 95f)
                    legendRect = RectF(plotRight - lw, plotTop, plotRight, plotBottom)
                    plotRight -= lw + 6f
                }
                WordLegendPosition.NONE -> Unit
            }
        }

        val plotRect = RectF(plotLeft, plotTop, plotRight, plotBottom)
        if (plotRect.width() < 24f || plotRect.height() < 24f) {
            drawFallback(canvas, chart, bounds)
            return
        }

        when (chart.type) {
            WordChartType.COLUMN -> drawColumnChart(canvas, chart, plotRect)
            WordChartType.BAR -> drawBarChart(canvas, chart, plotRect)
            WordChartType.LINE, WordChartType.AREA -> drawLineOrAreaChart(canvas, chart, plotRect, isArea = chart.type == WordChartType.AREA)
            WordChartType.PIE, WordChartType.DOUGHNUT -> drawPieChart(canvas, chart, plotRect, isDoughnut = chart.type == WordChartType.DOUGHNUT)
            WordChartType.SCATTER -> drawScatterChart(canvas, chart, plotRect)
            WordChartType.UNSUPPORTED -> drawFallback(canvas, chart, bounds)
        }

        if (showLegend && legendRect != null) {
            drawLegend(canvas, legendEntries, legendRect, chart.legendPosition)
        }
    }

    private fun seriesColor(series: WordChartSeries, idx: Int): Int {
        val argb = series.colorArgb ?: DEFAULT_PALETTE[idx % DEFAULT_PALETTE.size]
        return (argb and 0xFFFFFFFFL).toInt()
    }

    private fun sliceColor(idx: Int): Int =
        (DEFAULT_PALETTE[idx % DEFAULT_PALETTE.size] and 0xFFFFFFFFL).toInt()

    private fun buildLegendEntries(chart: WordChartData): List<Pair<String, Int>> {
        return if (chart.type == WordChartType.PIE || chart.type == WordChartType.DOUGHNUT) {
            val first = chart.series.firstOrNull() ?: return emptyList()
            val count = max(first.categories.size, first.values.size)
            (0 until count).map { idx ->
                val label = first.categories.getOrNull(idx) ?: "Item ${idx + 1}"
                label to sliceColor(idx)
            }
        } else {
            chart.series.mapIndexed { idx, s -> s.name to seriesColor(s, idx) }
        }
    }

    private fun drawLegend(
        canvas: Canvas,
        entries: List<Pair<String, Int>>,
        rect: RectF,
        pos: WordLegendPosition
    ) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 65, 81)
            textSize = 7.5f
            typeface = Typeface.SANS_SERIF
        }
        val swatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val swatchSize = 6f

        if (pos == WordLegendPosition.LEFT || pos == WordLegendPosition.RIGHT) {
            var cy = rect.top + 8f
            for ((label, col) in entries) {
                if (cy > rect.bottom - 4f) break
                swatchPaint.color = col
                canvas.drawRect(rect.left, cy - swatchSize, rect.left + swatchSize, cy, swatchPaint)
                val maxW = (rect.width() - swatchSize - 6f).coerceAtLeast(10f)
                canvas.drawText(ellipsize(label, textPaint, maxW), rect.left + swatchSize + 4f, cy, textPaint)
                cy += 11f
            }
        } else {
            val totalItemWidths = entries.map { (label, _) ->
                swatchSize + 4f + min(textPaint.measureText(label), 64f) + 10f
            }
            val totalW = totalItemWidths.sum()
            var cx = if (totalW < rect.width()) rect.left + (rect.width() - totalW) / 2f else rect.left
            val cy = rect.centerY() + textPaint.textSize * 0.35f
            for (i in entries.indices) {
                val (label, col) = entries[i]
                if (cx + swatchSize + 12f > rect.right) break
                swatchPaint.color = col
                canvas.drawRect(cx, cy - swatchSize, cx + swatchSize, cy, swatchPaint)
                cx += swatchSize + 4f
                val avail = (rect.right - cx).coerceAtMost(64f)
                val txt = ellipsize(label, textPaint, avail)
                canvas.drawText(txt, cx, cy, textPaint)
                cx += textPaint.measureText(txt) + 10f
            }
        }
    }

    private fun drawColumnChart(canvas: Canvas, chart: WordChartData, plotRect: RectF) {
        val catCount = chart.series.maxOfOrNull { max(it.categories.size, it.values.size) } ?: 0
        if (catCount == 0) return

        val (minVal, maxVal) = computeValueRange(chart)
        val axisLabelW = 28f
        val catLabelH = 16f
        val chartArea = RectF(plotRect.left + axisLabelW, plotRect.top + 4f, plotRect.right - 4f, plotRect.bottom - catLabelH)
        if (chartArea.width() <= 10f || chartArea.height() <= 10f) return

        drawHorizontalGridAndYAxis(canvas, chartArea, minVal, maxVal)
        val zeroY = valueToY(0.0, minVal, maxVal, chartArea)

        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 65, 81)
            textSize = 7f
            textAlign = Paint.Align.CENTER
        }

        val groupW = chartArea.width() / catCount
        val categories = chart.series.firstOrNull { it.categories.isNotEmpty() }?.categories.orEmpty()

        for (c in 0 until catCount) {
            val groupLeft = chartArea.left + c * groupW
            if (chart.grouping == WordChartGrouping.STACKED || chart.grouping == WordChartGrouping.PERCENT_STACKED) {
                val barW = (groupW * 0.56f).coerceIn(4f, 40f)
                val bx = groupLeft + (groupW - barW) / 2f
                val totalAbs = if (chart.grouping == WordChartGrouping.PERCENT_STACKED) {
                    chart.series.sumOf { kotlin.math.abs(it.values.getOrElse(c) { 0.0 }) }.coerceAtLeast(1e-9)
                } else 1.0
                var posAccum = 0.0
                var negAccum = 0.0
                chart.series.forEachIndexed { sIdx, ser ->
                    val raw = ser.values.getOrElse(c) { 0.0 }
                    val v = if (chart.grouping == WordChartGrouping.PERCENT_STACKED) (raw / totalAbs) * 100.0 else raw
                    barPaint.color = seriesColor(ser, sIdx)
                    if (v >= 0) {
                        val top = valueToY(posAccum + v, minVal, maxVal, chartArea)
                        val bot = valueToY(posAccum, minVal, maxVal, chartArea)
                        canvas.drawRect(bx, top, bx + barW, bot, barPaint)
                        posAccum += v
                    } else {
                        val top = valueToY(negAccum, minVal, maxVal, chartArea)
                        val bot = valueToY(negAccum + v, minVal, maxVal, chartArea)
                        canvas.drawRect(bx, top, bx + barW, bot, barPaint)
                        negAccum += v
                    }
                }
            } else {
                val serCount = chart.series.size.coerceAtLeast(1)
                val innerPad = groupW * 0.14f
                val barW = ((groupW - innerPad * 2f) / serCount).coerceIn(3f, 32f)
                val startX = groupLeft + (groupW - barW * serCount) / 2f
                chart.series.forEachIndexed { sIdx, ser ->
                    val v = ser.values.getOrElse(c) { 0.0 }
                    val yVal = valueToY(v, minVal, maxVal, chartArea)
                    val top = min(yVal, zeroY)
                    val bot = max(yVal, zeroY)
                    val bx = startX + sIdx * barW
                    barPaint.color = seriesColor(ser, sIdx)
                    canvas.drawRect(bx + 0.5f, top, bx + barW - 0.5f, bot, barPaint)
                    if (chart.showDataLabels && barW >= 10f) {
                        canvas.drawText(formatNumber(v), bx + barW / 2f, top - 2f, labelPaint)
                    }
                }
            }

            val catText = categories.getOrElse(c) { "${c + 1}" }
            canvas.drawText(
                ellipsize(catText, labelPaint, groupW - 2f),
                groupLeft + groupW / 2f,
                chartArea.bottom + 11f,
                labelPaint
            )
        }
    }

    private fun drawBarChart(canvas: Canvas, chart: WordChartData, plotRect: RectF) {
        val catCount = chart.series.maxOfOrNull { max(it.categories.size, it.values.size) } ?: 0
        if (catCount == 0) return

        val (minVal, maxVal) = computeValueRange(chart)
        val catLabelW = 46f
        val axisLabelH = 14f
        val chartArea = RectF(plotRect.left + catLabelW, plotRect.top + 4f, plotRect.right - 8f, plotRect.bottom - axisLabelH)
        if (chartArea.width() <= 10f || chartArea.height() <= 10f) return

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(229, 231, 235)
            strokeWidth = 0.6f
        }
        val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(107, 114, 128)
            textSize = 7f
            textAlign = Paint.Align.CENTER
        }
        val ticks = 4
        for (i in 0..ticks) {
            val v = minVal + (maxVal - minVal) * (i.toDouble() / ticks)
            val x = valueToX(v, minVal, maxVal, chartArea)
            canvas.drawLine(x, chartArea.top, x, chartArea.bottom, gridPaint)
            canvas.drawText(formatNumber(v), x, chartArea.bottom + 10f, axisTextPaint)
        }

        val zeroX = valueToX(0.0, minVal, maxVal, chartArea)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val catPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 65, 81)
            textSize = 7f
            textAlign = Paint.Align.RIGHT
        }

        val groupH = chartArea.height() / catCount
        val categories = chart.series.firstOrNull { it.categories.isNotEmpty() }?.categories.orEmpty()

        for (c in 0 until catCount) {
            val groupTop = chartArea.top + c * groupH
            val serCount = chart.series.size.coerceAtLeast(1)
            val barH = ((groupH * 0.76f) / serCount).coerceIn(3f, 22f)
            val startY = groupTop + (groupH - barH * serCount) / 2f
            chart.series.forEachIndexed { sIdx, ser ->
                val v = ser.values.getOrElse(c) { 0.0 }
                val xVal = valueToX(v, minVal, maxVal, chartArea)
                val left = min(xVal, zeroX)
                val right = max(xVal, zeroX)
                val by = startY + sIdx * barH
                barPaint.color = seriesColor(ser, sIdx)
                canvas.drawRect(left, by + 0.5f, right, by + barH - 0.5f, barPaint)
            }
            val catText = categories.getOrElse(c) { "${c + 1}" }
            canvas.drawText(
                ellipsize(catText, catPaint, catLabelW - 4f),
                chartArea.left - 4f,
                groupTop + groupH / 2f + 2.5f,
                catPaint
            )
        }
    }

    private fun drawLineOrAreaChart(canvas: Canvas, chart: WordChartData, plotRect: RectF, isArea: Boolean) {
        val catCount = chart.series.maxOfOrNull { max(it.categories.size, it.values.size) } ?: 0
        if (catCount == 0) return

        val (minVal, maxVal) = computeValueRange(chart)
        val axisLabelW = 28f
        val catLabelH = 16f
        val chartArea = RectF(plotRect.left + axisLabelW, plotRect.top + 4f, plotRect.right - 6f, plotRect.bottom - catLabelH)
        if (chartArea.width() <= 10f || chartArea.height() <= 10f) return

        drawHorizontalGridAndYAxis(canvas, chartArea, minVal, maxVal)
        val zeroY = valueToY(0.0, minVal, maxVal, chartArea)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val catPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 65, 81)
            textSize = 7f
            textAlign = Paint.Align.CENTER
        }

        val categories = chart.series.firstOrNull { it.categories.isNotEmpty() }?.categories.orEmpty()
        val stepX = if (catCount > 1) chartArea.width() / (catCount - 1) else 0f

        chart.series.forEachIndexed { sIdx, ser ->
            val col = seriesColor(ser, sIdx)
            linePaint.color = col
            dotPaint.color = col
            fillPaint.color = Color.argb(72, Color.red(col), Color.green(col), Color.blue(col))

            val pts = (0 until min(catCount, ser.values.size)).map { i ->
                val px = if (catCount == 1) chartArea.centerX() else chartArea.left + i * stepX
                val py = valueToY(ser.values[i], minVal, maxVal, chartArea)
                px to py
            }
            if (pts.isNotEmpty()) {
                val path = Path().apply {
                    moveTo(pts[0].first, pts[0].second)
                    for (i in 1 until pts.size) lineTo(pts[i].first, pts[i].second)
                }
                if (isArea && pts.size >= 2) {
                    val areaPath = Path(path).apply {
                        lineTo(pts.last().first, zeroY)
                        lineTo(pts.first().first, zeroY)
                        close()
                    }
                    canvas.drawPath(areaPath, fillPaint)
                }
                canvas.drawPath(path, linePaint)
                pts.forEach { (px, py) -> canvas.drawCircle(px, py, 2.4f, dotPaint) }
            }
        }

        for (c in 0 until catCount) {
            val px = if (catCount == 1) chartArea.centerX() else chartArea.left + c * stepX
            val catText = categories.getOrElse(c) { "${c + 1}" }
            canvas.drawText(ellipsize(catText, catPaint, (chartArea.width() / catCount).coerceAtLeast(18f)), px, chartArea.bottom + 11f, catPaint)
        }
    }

    private fun drawPieChart(canvas: Canvas, chart: WordChartData, plotRect: RectF, isDoughnut: Boolean) {
        val ser = chart.series.firstOrNull() ?: return
        val positives = ser.values.map { max(0.0, it) }
        val total = positives.sum()
        if (total <= 0.0) return

        val radius = (min(plotRect.width(), plotRect.height()) * 0.42f).coerceAtLeast(12f)
        val cx = plotRect.centerX()
        val cy = plotRect.centerY()
        val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 7.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        var startAngle = -90f
        positives.forEachIndexed { idx, v ->
            val sweep = ((v / total) * 360.0).toFloat()
            if (sweep > 0.2f) {
                slicePaint.color = sliceColor(idx)
                canvas.drawArc(oval, startAngle, sweep, true, slicePaint)
                canvas.drawArc(oval, startAngle, sweep, true, strokePaint)

                if ((chart.showDataLabels || chart.showPercent) && sweep >= 18f) {
                    val midRad = Math.toRadians((startAngle + sweep / 2f).toDouble())
                    val labelR = if (isDoughnut) radius * 0.72f else radius * 0.62f
                    val lx = cx + (labelR * cos(midRad)).toFloat()
                    val ly = cy + (labelR * sin(midRad)).toFloat() + labelPaint.textSize * 0.35f
                    val txt = if (chart.showPercent) "${((v / total) * 100.0).toInt()}%" else formatNumber(v)
                    canvas.drawText(txt, lx, ly, labelPaint)
                }
                startAngle += sweep
            }
        }

        if (isDoughnut) {
            val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, cy, radius * 0.46f, holePaint)
        }
    }

    private fun drawScatterChart(canvas: Canvas, chart: WordChartData, plotRect: RectF) {
        val allX = chart.series.flatMap { s ->
            if (s.xValues.isNotEmpty()) s.xValues else s.values.indices.map { (it + 1).toDouble() }
        }
        val allY = chart.series.flatMap { it.values }
        if (allX.isEmpty() || allY.isEmpty()) return

        val (minX, maxX) = niceBounds(allX.min(), allX.max())
        val (minY, maxY) = niceBounds(allY.min(), allY.max())
        val axisLabelW = 28f
        val catLabelH = 16f
        val chartArea = RectF(plotRect.left + axisLabelW, plotRect.top + 4f, plotRect.right - 6f, plotRect.bottom - catLabelH)
        if (chartArea.width() <= 10f || chartArea.height() <= 10f) return

        drawHorizontalGridAndYAxis(canvas, chartArea, minY, maxY)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(107, 114, 128)
            textSize = 7f
            textAlign = Paint.Align.CENTER
        }
        for (i in 0..4) {
            val xv = minX + (maxX - minX) * (i / 4.0)
            val px = valueToX(xv, minX, maxX, chartArea)
            canvas.drawText(formatNumber(xv), px, chartArea.bottom + 11f, axisPaint)
        }

        chart.series.forEachIndexed { sIdx, ser ->
            dotPaint.color = seriesColor(ser, sIdx)
            for (i in ser.values.indices) {
                val xv = ser.xValues.getOrElse(i) { (i + 1).toDouble() }
                val yv = ser.values[i]
                val px = valueToX(xv, minX, maxX, chartArea)
                val py = valueToY(yv, minY, maxY, chartArea)
                canvas.drawCircle(px, py, 2.8f, dotPaint)
            }
        }
    }

    private fun drawFallback(canvas: Canvas, chart: WordChartData, bounds: RectF) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(249, 250, 251)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(bounds, 4f, 4f, fillPaint)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(75, 85, 99)
            textSize = 10f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val label = buildString {
            append("[Chart")
            if (chart.title.isNotBlank()) append(": ${chart.title}")
            if (chart.unsupportedTypeName.isNotBlank()) append(" (${chart.unsupportedTypeName})")
            append("]")
        }
        canvas.drawText(ellipsize(label, textPaint, bounds.width() - 16f), bounds.centerX(), bounds.centerY() + 3f, textPaint)
    }

    private fun drawHorizontalGridAndYAxis(canvas: Canvas, area: RectF, minVal: Double, maxVal: Double) {
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(229, 231, 235)
            strokeWidth = 0.6f
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(107, 114, 128)
            textSize = 7f
            textAlign = Paint.Align.RIGHT
        }
        val ticks = 4
        for (i in 0..ticks) {
            val v = minVal + (maxVal - minVal) * (i.toDouble() / ticks)
            val y = valueToY(v, minVal, maxVal, area)
            canvas.drawLine(area.left, y, area.right, y, gridPaint)
            canvas.drawText(formatNumber(v), area.left - 3f, y + 2.5f, axisPaint)
        }
    }

    private fun computeValueRange(chart: WordChartData): Pair<Double, Double> {
        if (chart.grouping == WordChartGrouping.PERCENT_STACKED) return 0.0 to 100.0
        if (chart.grouping == WordChartGrouping.STACKED) {
            val catCount = chart.series.maxOfOrNull { it.values.size } ?: 0
            var minS = 0.0
            var maxS = 0.0
            for (c in 0 until catCount) {
                var pos = 0.0
                var neg = 0.0
                for (s in chart.series) {
                    val v = s.values.getOrElse(c) { 0.0 }
                    if (v >= 0) pos += v else neg += v
                }
                maxS = max(maxS, pos)
                minS = min(minS, neg)
            }
            return niceBounds(minS, maxS)
        }
        val all = chart.series.flatMap { it.values }
        val minV = min(0.0, all.minOrNull() ?: 0.0)
        val maxV = max(0.0, all.maxOrNull() ?: 10.0)
        return niceBounds(minV, maxV)
    }

    private fun niceBounds(rawMin: Double, rawMax: Double): Pair<Double, Double> {
        if (rawMax <= rawMin) return rawMin to (rawMin + 10.0)
        val span = rawMax - rawMin
        val step = 10.0.pow(floor(log10(span))) / 2.0
        val lo = floor(rawMin / step) * step
        val hi = ceil(rawMax / step) * step
        return lo to hi
    }

    private fun valueToY(v: Double, minV: Double, maxV: Double, area: RectF): Float {
        val ratio = ((v - minV) / (maxV - minV).coerceAtLeast(1e-9)).toFloat().coerceIn(0f, 1f)
        return area.bottom - ratio * area.height()
    }

    private fun valueToX(v: Double, minV: Double, maxV: Double, area: RectF): Float {
        val ratio = ((v - minV) / (maxV - minV).coerceAtLeast(1e-9)).toFloat().coerceIn(0f, 1f)
        return area.left + ratio * area.width()
    }

    private fun formatNumber(v: Double): String {
        val absV = kotlin.math.abs(v)
        return when {
            absV >= 1_000_000 -> String.format(Locale.US, "%.1fM", v / 1_000_000.0)
            absV >= 1_000 -> String.format(Locale.US, "%.1fk", v / 1_000.0)
            v == floor(v) -> v.toLong().toString()
            else -> String.format(Locale.US, "%.1f", v)
        }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 4f || paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText("…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }
}
