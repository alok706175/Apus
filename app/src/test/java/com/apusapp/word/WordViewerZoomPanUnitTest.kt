package com.apusapp.word

import com.apusapp.ui.screens.WORD_DOUBLE_TAP_ZOOM
import com.apusapp.ui.screens.WORD_ZOOM_MAX
import com.apusapp.ui.screens.WORD_ZOOM_MIN
import com.apusapp.ui.screens.clampWordZoom
import com.apusapp.ui.screens.computePinchZoomUpdate
import com.apusapp.ui.screens.computeWordDoubleTapZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordViewerZoomPanUnitTest {

    @Test
    fun clampWordZoom_enforcesMinAndMaxBounds() {
        assertEquals(WORD_ZOOM_MIN, clampWordZoom(0.1f), 0.0001f)
        assertEquals(WORD_ZOOM_MIN, clampWordZoom(0.5f), 0.0001f)
        assertEquals(1.75f, clampWordZoom(1.75f), 0.0001f)
        assertEquals(WORD_ZOOM_MAX, clampWordZoom(3.0f), 0.0001f)
        assertEquals(WORD_ZOOM_MAX, clampWordZoom(5.0f), 0.0001f)
    }

    @Test
    fun computeWordDoubleTapZoom_togglesBetweenComfortableZoomAndLastFitMode() {
        assertEquals(WORD_DOUBLE_TAP_ZOOM, computeWordDoubleTapZoom(1.0f, 1.0f), 0.0001f)
        assertEquals(WORD_DOUBLE_TAP_ZOOM, computeWordDoubleTapZoom(0.72f, 0.72f), 0.0001f)
        assertEquals(0.72f, computeWordDoubleTapZoom(2.0f, 0.72f), 0.0001f)
        assertEquals(1.0f, computeWordDoubleTapZoom(2.5f, 1.0f), 0.0001f)
        assertEquals(WORD_ZOOM_MIN, computeWordDoubleTapZoom(2.0f, 0.2f), 0.0001f)
    }

    @Test
    fun computePinchZoomUpdate_focusesAroundMidpointAndClampsBounds() {
        val update = computePinchZoomUpdate(
            currentZoom = 1.0f,
            zoomFactor = 1.5f,
            currentScrollX = 0f,
            centroidX = 600f,
            centroidY = 400f,
            viewportWidthPx = 1000f,
            basePageWidthPx = 952f,
            horizontalPaddingPx = 48f
        )
        assertEquals(1.5f, update.newZoom, 0.0001f)
        // Expected targetX = (0 + 600) * 1.5 - 600 = 300, maxScrollX = (952 * 1.5 + 48) - 1000 = 476
        assertEquals(300f, update.scrollDeltaX, 0.01f)
        // Expected deltaY = 400 * (1.5 - 1.0) = 200
        assertEquals(200f, update.scrollDeltaY, 0.01f)

        // Clamping at max zoom 3.0f produces zero delta when already at max
        val atMax = computePinchZoomUpdate(
            currentZoom = 3.0f,
            zoomFactor = 1.2f,
            currentScrollX = 400f,
            centroidX = 500f,
            centroidY = 300f,
            viewportWidthPx = 1000f,
            basePageWidthPx = 952f,
            horizontalPaddingPx = 48f
        )
        assertEquals(3.0f, atMax.newZoom, 0.0001f)
        assertEquals(0f, atMax.scrollDeltaX, 0.0001f)
        assertEquals(0f, atMax.scrollDeltaY, 0.0001f)
    }

    @Test
    fun computePinchZoomUpdate_clampsHorizontalPanAndResetsBelowFitWidth() {
        val clampedRight = computePinchZoomUpdate(
            currentZoom = 1.5f,
            zoomFactor = 1.5f,
            currentScrollX = 450f,
            centroidX = 950f,
            centroidY = 200f,
            viewportWidthPx = 1000f,
            basePageWidthPx = 952f,
            horizontalPaddingPx = 48f
        )
        assertEquals(2.25f, clampedRight.newZoom, 0.0001f)
        val maxScrollX = (952f * 2.25f + 48f) - 1000f
        assertTrue(450f + clampedRight.scrollDeltaX <= maxScrollX + 0.01f)

        val zoomedOut = computePinchZoomUpdate(
            currentZoom = 1.2f,
            zoomFactor = 0.7f,
            currentScrollX = 120f,
            centroidX = 400f,
            centroidY = 300f,
            viewportWidthPx = 1000f,
            basePageWidthPx = 952f,
            horizontalPaddingPx = 48f
        )
        assertEquals(0.84f, zoomedOut.newZoom, 0.0001f)
        assertEquals(-120f, zoomedOut.scrollDeltaX, 0.01f)
    }
}
