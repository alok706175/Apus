package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordConcavePolygonWrapUnitTest {

    // U-shaped concave polygon in [100..300] x [100..220]:
    // Left prong: [100..140], y=[100..180]
    // Right prong: [260..300], y=[100..180]
    // Base: [100..300], y=[180..220]
    private val uShape = listOf(
        100f to 100f,
        140f to 100f,
        140f to 180f,
        260f to 180f,
        260f to 100f,
        300f to 100f,
        300f to 220f,
        100f to 220f
    )

    @Test
    fun computePolygonHorizontalIntervalsAtY_preservesDisjointIntervalsForConcaveUShape() {
        // Upper prongs y=120..134 -> two disjoint intervals: [100..140] and [260..300]
        val upper = WordLayoutEngine.computePolygonHorizontalIntervalsAtY(uShape, 120f, 134f)
        assertEquals(2, upper.size)
        assertEquals(100f, upper[0].first, 0.5f)
        assertEquals(140f, upper[0].second, 0.5f)
        assertEquals(260f, upper[1].first, 0.5f)
        assertEquals(300f, upper[1].second, 0.5f)

        // Solid base y=190..204 -> single interval [100..300]
        val base = WordLayoutEngine.computePolygonHorizontalIntervalsAtY(uShape, 190f, 204f)
        assertEquals(1, base.size)
        assertEquals(100f, base[0].first, 0.5f)
        assertEquals(300f, base[0].second, 0.5f)
    }

    @Test
    fun computePolygonHorizontalIntervalsAtY_handlesHorizontalEdgesAndSharedVertices() {
        // Step/L-shape with horizontal edge right at y=150
        val lShape = listOf(
            100f to 100f,
            150f to 100f,
            150f to 150f,
            220f to 150f,
            220f to 200f,
            100f to 200f
        )
        // Line straddling the horizontal edge y=145..155: union across samples covers [100..220]
        val straddle = WordLayoutEngine.computePolygonHorizontalIntervalsAtY(lShape, 145f, 155f)
        assertEquals(1, straddle.size)
        assertEquals(100f, straddle[0].first, 0.5f)
        assertEquals(220f, straddle[0].second, 0.5f)

        // Line strictly above horizontal edge y=110..124: only [100..150]
        val above = WordLayoutEngine.computePolygonHorizontalIntervalsAtY(lShape, 110f, 124f)
        assertEquals(1, above.size)
        assertEquals(100f, above[0].first, 0.5f)
        assertEquals(150f, above[0].second, 0.5f)
    }

    @Test
    fun computeFreeHorizontalBandsAtY_wrapThroughUsesWideGap_wrapTightBridgesInteriorGap() {
        val throughBox = WordLayoutEngine.FloatingBox(
            left = 100f,
            top = 100f,
            right = 300f,
            bottom = 220f,
            wrapMode = "wrapThrough",
            distLeft = 4f,
            distRight = 4f,
            polygonPoints = uShape
        )
        // Range [40..500]:
        // Left band: [40..96] (w=56)
        // Center gap: [144..256] (w=112)
        // Right band: [304..500] (w=196)
        val throughBands = WordLayoutEngine.computeFreeHorizontalBandsAtY(
            rangeStart = 40f,
            rangeEnd = 500f,
            boxes = listOf(throughBox),
            yTop = 120f,
            yBottom = 134f,
            minBandWidth = 48f
        )
        assertEquals(3, throughBands.size)
        assertEquals(40f, throughBands[0].first, 0.5f)
        assertEquals(56f, throughBands[0].second, 0.5f)
        assertEquals(144f, throughBands[1].first, 0.5f)
        assertEquals(112f, throughBands[1].second, 0.5f)
        assertEquals(304f, throughBands[2].first, 0.5f)
        assertEquals(196f, throughBands[2].second, 0.5f)

        // Narrow gap (< 48pt) is excluded cleanly
        val narrowGapBands = WordLayoutEngine.computeFreeHorizontalBandsAtY(
            rangeStart = 40f,
            rangeEnd = 500f,
            boxes = listOf(throughBox.copy(distLeft = 40f, distRight = 40f)),
            yTop = 120f,
            yBottom = 134f,
            minBandWidth = 48f
        )
        // Center gap [180..220] has width 40 < 48 -> filtered out; left [40..60] is 20 < 48; right [340..500] = 160
        assertEquals(1, narrowGapBands.size)
        assertEquals(340f, narrowGapBands[0].first, 0.5f)

        // wrapTight bridges interior U-gap: only [40..96] and [304..500]
        val tightBox = throughBox.copy(wrapMode = "wrapTight")
        val tightBands = WordLayoutEngine.computeFreeHorizontalBandsAtY(
            rangeStart = 40f,
            rangeEnd = 500f,
            boxes = listOf(tightBox),
            yTop = 120f,
            yBottom = 134f,
            minBandWidth = 48f
        )
        assertEquals(2, tightBands.size)
        assertEquals(40f, tightBands[0].first, 0.5f)
        assertEquals(304f, tightBands[1].first, 0.5f)
    }

    @Test
    fun computeFreeHorizontalBandsAtY_mergesMultipleOverlappingFloatingBoxes() {
        val throughBox = WordLayoutEngine.FloatingBox(
            left = 100f,
            top = 100f,
            right = 300f,
            bottom = 220f,
            wrapMode = "wrapThrough",
            polygonPoints = uShape
        )
        // Second box partially overlaps the interior gap [200..260]
        val secondBox = WordLayoutEngine.FloatingBox(
            left = 200f,
            top = 100f,
            right = 260f,
            bottom = 220f,
            wrapMode = "wrapSquare"
        )
        val bands = WordLayoutEngine.computeFreeHorizontalBandsAtY(
            rangeStart = 40f,
            rangeEnd = 500f,
            boxes = listOf(throughBox, secondBox),
            yTop = 120f,
            yBottom = 134f,
            minBandWidth = 48f
        )
        // Interior gap shrinks from [140..260] to [140..200] (w=60 >= 48)
        assertEquals(3, bands.size)
        assertEquals(140f, bands[1].first, 0.5f)
        assertEquals(60f, bands[1].second, 0.5f)
    }

    @Test
    fun selfIntersectingAndMalformedPolygons_areHandledSafely() {
        // Bowtie self-intersecting polygon
        val bowtie = listOf(
            100f to 100f,
            200f to 200f,
            200f to 100f,
            100f to 200f
        )
        val intervals = WordLayoutEngine.computePolygonHorizontalIntervalsAtY(bowtie, 110f, 124f)
        assertTrue(intervals.all { it.second > it.first })

        // Malformed polygon with NaN rejected by validateWrapPolygon
        val nanPoly = listOf(
            WordWrapPolygonPoint(Float.NaN, 0f),
            WordWrapPolygonPoint(1f, 0f),
            WordWrapPolygonPoint(0.5f, 1f)
        )
        assertTrue(DocxParser.validateWrapPolygon(nanPoly).isEmpty())
    }
}
