package com.apusapp.excel

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min

@Composable
fun ExcelChartCard(
    chart: ExcelChartModel,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val cardBg = if (isDarkTheme) Color(0xFF1E222A) else Color.White
    val borderCol = if (isDarkTheme) Color(0xFF334155) else Color(0xFFE2E8F0)
    val labelColor = if (isDarkTheme) 0xFFE5E7EBL.toInt() else 0xFF334155L.toInt()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .border(1.dp, borderCol, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (chart.title.isNotBlank()) {
            Text(
                text = chart.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isDarkTheme) Color(0xFFF3F4F6) else Color(0xFF111827),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
        ) {
            val w = size.width
            val h = size.height
            if (w <= 20f || h <= 20f || chart.series.isEmpty()) return@Canvas

            val padL = 38f
            val padR = 14f
            val padT = 14f
            val padB = 26f
            val plotW = (w - padL - padR).coerceAtLeast(20f)
            val plotH = (h - padT - padB).coerceAtLeast(20f)

            val allVals = chart.series.flatMap { it.values }
            val maxVal = max(allVals.maxOrNull() ?: 1.0, 1.0)
            val minVal = min(allVals.minOrNull() ?: 0.0, 0.0)
            val span = (maxVal - minVal).coerceAtLeast(1e-6)

            val axisColor = if (isDarkTheme) Color(0xFF475569) else Color(0xFFCBD5E1)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = labelColor
                textSize = 22f
            }

            if (chart.type == ExcelChartType.PIE || chart.type == ExcelChartType.DOUGHNUT) {
                val values = chart.series.first().values
                val total = values.sumOf { max(it, 0.0) }.coerceAtLeast(1e-6)
                val diameter = min(w, h) * 0.78f
                val left = (w - diameter) / 2f
                val top = (h - diameter) / 2f
                val palette = listOf(0xFF2563EBL, 0xFF16A34AL, 0xFFEA580CL, 0xFF9333EAL, 0xFF0891B2L, 0xFFDC2626L)
                var startAngle = -90f
                values.forEachIndexed { idx, v ->
                    val sweep = ((max(v, 0.0) / total) * 360.0).toFloat()
                    drawArc(
                        color = Color(palette[idx % palette.size]),
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = true,
                        topLeft = Offset(left, top),
                        size = Size(diameter, diameter)
                    )
                    startAngle += sweep
                }
                if (chart.type == ExcelChartType.DOUGHNUT) {
                    val hole = diameter * 0.45f
                    drawCircle(
                        color = cardBg,
                        radius = hole / 2f,
                        center = Offset(left + diameter / 2f, top + diameter / 2f)
                    )
                }
                return@Canvas
            }

            // Grid & Axes
            for (g in 0..3) {
                val gy = padT + plotH * (g / 3f)
                drawLine(axisColor.copy(alpha = 0.4f), Offset(padL, gy), Offset(padL + plotW, gy), strokeWidth = 1f)
            }
            drawLine(axisColor, Offset(padL, padT), Offset(padL, padT + plotH), strokeWidth = 2f)
            drawLine(axisColor, Offset(padL, padT + plotH), Offset(padL + plotW, padT + plotH), strokeWidth = 2f)

            val catCount = max(chart.categories.size, chart.series.maxOf { it.values.size }).coerceAtLeast(1)

            when (chart.type) {
                ExcelChartType.BAR -> {
                    val groupH = plotH / catCount
                    val barH = ((groupH * 0.72f) / chart.series.size).coerceIn(4f, 26f)
                    for (c in 0 until catCount) {
                        val gTop = padT + c * groupH + (groupH - barH * chart.series.size) / 2f
                        chart.series.forEachIndexed { sIdx, ser ->
                            val v = ser.values.getOrNull(c) ?: 0.0
                            val bw = (((v - minVal) / span) * plotW).toFloat().coerceAtLeast(2f)
                            drawRect(
                                color = Color(ser.colorArgb),
                                topLeft = Offset(padL, gTop + sIdx * barH),
                                size = Size(bw, (barH - 2f).coerceAtLeast(2f))
                            )
                        }
                    }
                }
                ExcelChartType.LINE, ExcelChartType.AREA, ExcelChartType.SCATTER -> {
                    chart.series.forEach { ser ->
                        val pts = ser.values.mapIndexed { idx, v ->
                            val x = padL + (if (catCount <= 1) plotW / 2f else idx * (plotW / (catCount - 1)))
                            val y = padT + plotH - (((v - minVal) / span) * plotH).toFloat()
                            Offset(x, y)
                        }
                        if (chart.type == ExcelChartType.AREA && pts.size >= 2) {
                            val areaPath = Path().apply {
                                moveTo(pts.first().x, padT + plotH)
                                pts.forEach { lineTo(it.x, it.y) }
                                lineTo(pts.last().x, padT + plotH)
                                close()
                            }
                            drawPath(areaPath, color = Color(ser.colorArgb).copy(alpha = 0.25f))
                        }
                        if (chart.type != ExcelChartType.SCATTER && pts.size >= 2) {
                            val linePath = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                            }
                            drawPath(linePath, color = Color(ser.colorArgb), style = Stroke(width = 3.5f))
                        }
                        pts.forEach { pt ->
                            drawCircle(color = Color(ser.colorArgb), radius = 5f, center = pt)
                        }
                    }
                }
                else -> {
                    val groupW = plotW / catCount
                    val barW = ((groupW * 0.72f) / chart.series.size).coerceIn(4f, 30f)
                    for (c in 0 until catCount) {
                        val gLeft = padL + c * groupW + (groupW - barW * chart.series.size) / 2f
                        chart.series.forEachIndexed { sIdx, ser ->
                            val v = ser.values.getOrNull(c) ?: 0.0
                            val bh = (((v - minVal) / span) * plotH).toFloat().coerceAtLeast(2f)
                            drawRect(
                                color = Color(ser.colorArgb),
                                topLeft = Offset(gLeft + sIdx * barW, padT + plotH - bh),
                                size = Size((barW - 2f).coerceAtLeast(2f), bh)
                            )
                        }
                    }
                }
            }

            // Category labels (first 6 max so they don't overlap)
            val step = max(1, catCount / 6)
            for (c in 0 until catCount step step) {
                val label = chart.categories.getOrNull(c)?.take(8) ?: "${c + 1}"
                val x = padL + (c + 0.5f) * (plotW / catCount) - (label.length * 5f)
                drawContext.canvas.nativeCanvas.drawText(label, x.coerceAtLeast(padL), padT + plotH + 20f, textPaint)
            }
        }

        if (chart.showLegend && chart.series.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                chart.series.take(5).forEach { ser ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(ser.colorArgb))
                        )
                        Text(
                            text = ser.name,
                            fontSize = 11.sp,
                            color = if (isDarkTheme) Color(0xFF9CA3AF) else Color(0xFF475569),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
