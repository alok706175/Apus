package com.apusapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.apusapp.utils.HapticManager
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * High-performance 3x3 Pattern Lock with zero per-frame allocations,
 * intermediate colinear dot snapping, and instant error-retry clearance.
 */
@Composable
fun PatternLockView(
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    enabled: Boolean = true,
    resetTrigger: Any? = null,
    onErrorCleared: (() -> Unit)? = null,
    onPatternCompleted: (List<Int>) -> Unit
) {
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    var connectedNodes by remember { mutableStateOf<List<Int>>(emptyList()) }
    var currentTouchPoint by remember { mutableStateOf<Offset?>(null) }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val dotInactiveColor = if (isDark) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    }
    val outlineColor = if (isDark) {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    }

    val activeColor by animateColorAsState(
        targetValue = if (isError) errorColor else primaryColor,
        animationSpec = tween(140),
        label = "PatternActiveColor"
    )

    val currentOnErrorCleared by rememberUpdatedState(onErrorCleared)
    val currentOnPatternCompleted by rememberUpdatedState(onPatternCompleted)

    LaunchedEffect(isError) {
        if (isError) {
            kotlinx.coroutines.delay(480)
            connectedNodes = emptyList()
            currentTouchPoint = null
            currentOnErrorCleared?.invoke()
        }
    }

    LaunchedEffect(resetTrigger) {
        connectedNodes = emptyList()
        currentTouchPoint = null
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .padding(14.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput

                detectDragGestures(
                    onDragStart = { offset ->
                        if (isError) {
                            currentOnErrorCleared?.invoke()
                        }
                        connectedNodes = emptyList()
                        currentTouchPoint = offset
                        val node = getNodeFromOffset(offset, size.width.toFloat(), size.height.toFloat())
                        if (node != null) {
                            connectedNodes = listOf(node)
                            HapticManager.light(view, haptic)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val pos = change.position
                        currentTouchPoint = pos
                        val node = getNodeFromOffset(pos, size.width.toFloat(), size.height.toFloat())
                        if (node != null && !connectedNodes.contains(node)) {
                            var updated = connectedNodes
                            val prev = updated.lastOrNull()
                            if (prev != null) {
                                val mid = getIntermediateNode(prev, node)
                                if (mid != null && !updated.contains(mid)) {
                                    updated = updated + mid
                                }
                            }
                            connectedNodes = updated + node
                            HapticManager.light(view, haptic)
                        }
                    },
                    onDragEnd = {
                        currentTouchPoint = null
                        if (connectedNodes.isNotEmpty()) {
                            currentOnPatternCompleted(connectedNodes)
                        }
                    },
                    onDragCancel = {
                        currentTouchPoint = null
                        connectedNodes = emptyList()
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cellWidth = size.width / 3f
            val cellHeight = size.height / 3f

            fun nodeCenter(index: Int): Offset {
                val row = index / 3
                val col = index % 3
                return Offset(
                    x = (col + 0.5f) * cellWidth,
                    y = (row + 0.5f) * cellHeight
                )
            }

            // 1. Connecting Lines (glow aura + crisp inner core)
            if (connectedNodes.size > 1) {
                val outerStroke = 13.dp.toPx()
                val innerStroke = 5.5.dp.toPx()
                for (i in 0 until connectedNodes.size - 1) {
                    val start = nodeCenter(connectedNodes[i])
                    val end = nodeCenter(connectedNodes[i + 1])
                    drawLine(
                        color = activeColor.copy(alpha = 0.16f),
                        start = start,
                        end = end,
                        strokeWidth = outerStroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = activeColor.copy(alpha = 0.90f),
                        start = start,
                        end = end,
                        strokeWidth = innerStroke,
                        cap = StrokeCap.Round
                    )
                }
            }

            // 2. Floating Finger Trace Line
            val lastNode = connectedNodes.lastOrNull()
            val touch = currentTouchPoint
            if (lastNode != null && touch != null && !isError) {
                val start = nodeCenter(lastNode)
                drawLine(
                    color = activeColor.copy(alpha = 0.45f),
                    start = start,
                    end = touch,
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 3. 3x3 Precision Nodes
            val idleRadius = 6.dp.toPx()
            val activeCoreRadius = 8.5.dp.toPx()
            val ringRadius = 21.dp.toPx()
            val ringStroke = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Round)
            val subtleRingStroke = Stroke(width = 1.dp.toPx())

            for (index in 0 until 9) {
                val center = nodeCenter(index)
                val isSelected = connectedNodes.contains(index)

                if (isSelected) {
                    drawCircle(
                        color = activeColor.copy(alpha = 0.15f),
                        radius = ringRadius + 3.dp.toPx(),
                        center = center
                    )
                    drawCircle(
                        color = activeColor.copy(alpha = 0.9f),
                        radius = ringRadius,
                        center = center,
                        style = ringStroke
                    )
                    drawCircle(
                        color = activeColor,
                        radius = activeCoreRadius,
                        center = center
                    )
                } else {
                    drawCircle(
                        color = outlineColor,
                        radius = ringRadius * 0.78f,
                        center = center,
                        style = subtleRingStroke
                    )
                    drawCircle(
                        color = dotInactiveColor,
                        radius = idleRadius,
                        center = center
                    )
                }
            }
        }
    }
}

private fun getIntermediateNode(start: Int, end: Int): Int? {
    val r1 = start / 3
    val c1 = start % 3
    val r2 = end / 3
    val c2 = end % 3
    if ((r1 + r2) % 2 == 0 && (c1 + c2) % 2 == 0) {
        val mid = ((r1 + r2) / 2) * 3 + ((c1 + c2) / 2)
        if (mid != start && mid != end) return mid
    }
    return null
}

private fun getNodeFromOffset(offset: Offset, canvasWidth: Float, canvasHeight: Float): Int? {
    val cellWidth = canvasWidth / 3f
    val cellHeight = canvasHeight / 3f
    val hitRadius = minOf(cellWidth, cellHeight) * 0.44f

    for (index in 0 until 9) {
        val row = index / 3
        val col = index % 3
        val centerX = (col + 0.5f) * cellWidth
        val centerY = (row + 0.5f) * cellHeight

        val dist = sqrt((offset.x - centerX).pow(2) + (offset.y - centerY).pow(2))
        if (dist <= hitRadius) {
            return index
        }
    }
    return null
}
