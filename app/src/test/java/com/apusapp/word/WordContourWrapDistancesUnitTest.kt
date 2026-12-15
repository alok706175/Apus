package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordContourWrapDistancesUnitTest {

    @Test
    fun validateWrapPolygon_acceptsValidDiamondAndTriangle() {
        val diamond = listOf(
            WordWrapPolygonPoint(0.5f, 0.0f),
            WordWrapPolygonPoint(1.0f, 0.5f),
            WordWrapPolygonPoint(0.5f, 1.0f),
            WordWrapPolygonPoint(0.0f, 0.5f)
        )
        val result = DocxParser.validateWrapPolygon(diamond)
        assertEquals(4, result.size)
        assertEquals(0.5f, result[0].xFrac, 0.0001f)
    }

    @Test
    fun validateWrapPolygon_rejectsTooFewPointsOrZeroArea() {
        val twoPoints = listOf(
            WordWrapPolygonPoint(0f, 0f),
            WordWrapPolygonPoint(1f, 1f)
        )
        assertTrue(DocxParser.validateWrapPolygon(twoPoints).isEmpty())

        val flatHorizontal = listOf(
            WordWrapPolygonPoint(0.0f, 0.5f),
            WordWrapPolygonPoint(0.5f, 0.5f),
            WordWrapPolygonPoint(1.0f, 0.5f)
        )
        assertTrue(DocxParser.validateWrapPolygon(flatHorizontal).isEmpty())

        val flatVertical = listOf(
            WordWrapPolygonPoint(0.5f, 0.0f),
            WordWrapPolygonPoint(0.5f, 0.5f),
            WordWrapPolygonPoint(0.5f, 1.0f)
        )
        assertTrue(DocxParser.validateWrapPolygon(flatVertical).isEmpty())
    }

    @Test
    fun computePolygonHorizontalSpanAtY_tapersForDiamond() {
        // Diamond in [100..200] x [100..200]
        val diamond = listOf(
            150f to 100f,
            200f to 150f,
            150f to 200f,
            100f to 150f
        )

        // Near top (y = 105..115): narrow span around 150
        val topSpan = WordLayoutEngine.computePolygonHorizontalSpanAtY(diamond, 105f, 115f)
        assertNotNull(topSpan)
        // At y=115 (widest in [105,115]), x goes from 135 to 165
        assertEquals(135f, topSpan!!.first, 0.5f)
        assertEquals(165f, topSpan.second, 0.5f)

        // Near middle (y = 145..155): full width [100..200]
        val midSpan = WordLayoutEngine.computePolygonHorizontalSpanAtY(diamond, 145f, 155f)
        assertNotNull(midSpan)
        assertEquals(100f, midSpan!!.first, 0.5f)
        assertEquals(200f, midSpan.second, 0.5f)

        // Outside vertical bounds (y = 210..220)
        val outsideSpan = WordLayoutEngine.computePolygonHorizontalSpanAtY(diamond, 210f, 220f)
        assertNull(outsideSpan)
    }

    @Test
    fun computeLargestFreeHorizontalBandAtY_respectsExplicitZeroVsCustomDistancesAndContour() {
        val diamond = listOf(
            150f to 100f,
            200f to 150f,
            150f to 200f,
            100f to 150f
        )

        val zeroDistBox = WordLayoutEngine.FloatingBox(
            left = 100f,
            top = 100f,
            right = 200f,
            bottom = 200f,
            wrapMode = "tight",
            distLeft = 0f,
            distRight = 0f,
            distTop = 0f,
            distBottom = 0f,
            polygonPoints = diamond
        )

        // Page text area [50..500]; at y=105..115, polygon span is [135..165]
        // Left band: [50..135] (width 85), Right band: [165..500] (width 335)
        val bandZeroDist = WordLayoutEngine.computeLargestFreeHorizontalBandAtY(
            rangeStart = 50f,
            rangeEnd = 500f,
            boxes = listOf(zeroDistBox),
            yTop = 105f,
            yBottom = 115f
        )
        assertNotNull(bandZeroDist)
        assertEquals(165f, bandZeroDist!!.first, 0.5f)
        assertEquals(335f, bandZeroDist.second, 0.5f)

        val customDistBox = zeroDistBox.copy(distLeft = 10f, distRight = 20f)
        val bandCustomDist = WordLayoutEngine.computeLargestFreeHorizontalBandAtY(
            rangeStart = 50f,
            rangeEnd = 500f,
            boxes = listOf(customDistBox),
            yTop = 105f,
            yBottom = 115f
        )
        assertNotNull(bandCustomDist)
        // Right side starts at 165 + 20 = 185, width = 500 - 185 = 315
        assertEquals(185f, bandCustomDist!!.first, 0.5f)
        assertEquals(315f, bandCustomDist.second, 0.5f)
    }

    @Test
    fun computeLargestFreeHorizontalBandAtY_mergesOverlappingBoxesWithDistTopBottom() {
        // FloatingBox.left/top/right/bottom store the already distance-expanded exclusion rectangle
        val box1 = WordLayoutEngine.FloatingBox(
            left = 90f,
            top = 95f,
            right = 215f,
            bottom = 190f,
            wrapMode = "square",
            distLeft = 10f,
            distRight = 15f,
            distTop = 5f,
            distBottom = 10f
        )
        val box2 = WordLayoutEngine.FloatingBox(
            left = 185f,
            top = 120f,
            right = 290f,
            bottom = 200f,
            wrapMode = "square",
            distLeft = 5f,
            distRight = 10f,
            distTop = 0f,
            distBottom = 0f
        )

        // At y=185..195: box1 excludes [90..215], box2 excludes [185..290] -> merged [90..290]
        // In [50..500], left band is [50..90] (40 < 48 min), right band is [290..500] (x=290, width=210)
        val band = WordLayoutEngine.computeLargestFreeHorizontalBandAtY(
            rangeStart = 50f,
            rangeEnd = 500f,
            boxes = listOf(box1, box2),
            yTop = 185f,
            yBottom = 195f
        )
        assertNotNull(band)
        assertEquals(290f, band!!.first, 0.5f)
        assertEquals(210f, band.second, 0.5f)
    }
}
