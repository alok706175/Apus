package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordMultiBandFlowUnitTest {

    @Test
    fun adaptiveVertexSampling_detectsSharpSpikeBetweenFixedScanlines() {
        // Line is y=[100..120]. Fixed samples are at ~100.4, 105, 110, 115, 119.6.
        // Create a polygon with a sharp horizontal protrusion whose tip is at y=112.5
        // (between 110 and 115) extending from x=150 out to x=220.
        val spikedPoly = listOf(
            100f to 100f,
            150f to 100f,
            150f to 111.5f,
            220f to 112.5f,
            150f to 113.5f,
            150f to 120f,
            100f to 120f
        )
        val intervals = WordLayoutEngine.computePolygonHorizontalIntervalsAtY(spikedPoly, 100f, 120f)
        assertEquals(1, intervals.size)
        assertEquals(100f, intervals[0].first, 0.5f)
        // Adaptive sampling near vy=112.5 must catch the spike extending past 200 (near 220)
        assertTrue(
            "Expected adaptive vertex sampling to detect spike near x=220, got ${intervals[0].second}",
            intervals[0].second > 205f
        )
    }

    @Test
    fun computeFreeHorizontalBandsAtY_preservesNarrowValidBandWhenMinBandWidthLowered() {
        val box = WordLayoutEngine.FloatingBox(
            left = 100f,
            top = 100f,
            right = 200f,
            bottom = 180f,
            wrapMode = "wrapSquare"
        )
        // Range [65..260]: left band [65..100] has width 35pt (<48pt, >=24pt), right band [200..260] has width 60pt
        val bands24 = WordLayoutEngine.computeFreeHorizontalBandsAtY(
            rangeStart = 65f,
            rangeEnd = 260f,
            boxes = listOf(box),
            yTop = 110f,
            yBottom = 124f,
            minBandWidth = 24f
        )
        assertEquals(2, bands24.size)
        assertEquals(35f, bands24[0].second, 0.5f)
        assertEquals(60f, bands24[1].second, 0.5f)
    }
}
