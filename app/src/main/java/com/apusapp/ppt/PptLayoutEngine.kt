package com.apusapp.ppt

import kotlin.math.min

/**
 * Pure coordinate & scaling engine for PowerPoint slides.
 * Preserves original slide aspect ratio (4:3, 16:9, portrait, or custom)
 * and maps normalized slide coordinates [0..1] to display/PDF coordinates.
 */
object PptLayoutEngine {

    enum class FitMode {
        FIT_SCREEN,
        FIT_WIDTH,
        FIT_HEIGHT
    }

    data class SlideViewportMetrics(
        val slideWidthPt: Float,
        val slideHeightPt: Float,
        val displayWidthPt: Float,
        val displayHeightPt: Float,
        val scaleFactor: Float
    ) {
        val aspectRatio: Float get() = (slideWidthPt / slideHeightPt.coerceAtLeast(1f)).coerceIn(0.25f, 4f)
    }

    data class ElementBoxPx(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val width: Float get() = (right - left).coerceAtLeast(1f)
        val height: Float get() = (bottom - top).coerceAtLeast(1f)
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
    }

    fun computeFitMetrics(
        slideWidthPt: Float,
        slideHeightPt: Float,
        availableWidthPt: Float,
        availableHeightPt: Float,
        fitMode: FitMode = FitMode.FIT_SCREEN
    ): SlideViewportMetrics {
        val sw = slideWidthPt.coerceAtLeast(100f)
        val sh = slideHeightPt.coerceAtLeast(100f)
        val aw = availableWidthPt.coerceAtLeast(60f)
        val ah = availableHeightPt.coerceAtLeast(60f)

        val scale = when (fitMode) {
            FitMode.FIT_WIDTH -> aw / sw
            FitMode.FIT_HEIGHT -> ah / sh
            FitMode.FIT_SCREEN -> min(aw / sw, ah / sh)
        }
        return SlideViewportMetrics(
            slideWidthPt = sw,
            slideHeightPt = sh,
            displayWidthPt = sw * scale,
            displayHeightPt = sh * scale,
            scaleFactor = scale
        )
    }

    fun mapElementBox(
        element: PptSlideElement,
        targetWidth: Float,
        targetHeight: Float
    ): ElementBoxPx {
        val l = (element.normLeft.coerceIn(0f, 1f)) * targetWidth
        val t = (element.normTop.coerceIn(0f, 1f)) * targetHeight
        val r = (element.normRight.coerceIn(element.normLeft, 1f)) * targetWidth
        val b = (element.normBottom.coerceIn(element.normTop, 1f)) * targetHeight
        return ElementBoxPx(l, t, r.coerceAtLeast(l + 2f), b.coerceAtLeast(t + 2f))
    }
}
