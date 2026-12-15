package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WordFloatingWrapUnitTest {

    @Test
    fun computeLargestFreeHorizontalBand_handlesMultipleExclusionBoxes() {
        val leftBox = WordLayoutEngine.FloatingBox(left = 54f, top = 54f, right = 220f, bottom = 180f, wrapMode = "wrapSquare")
        val rightBox = WordLayoutEngine.FloatingBox(left = 400f, top = 60f, right = 541f, bottom = 190f, wrapMode = "wrapSquare")

        val band = WordLayoutEngine.computeLargestFreeHorizontalBand(
            rangeStart = 54f,
            rangeEnd = 541f,
            boxes = listOf(leftBox, rightBox),
            minBandWidth = 48f
        )
        assertNotNull(band)
        assertEquals(220f, band!!.first, 0.01f)
        assertEquals(180f, band.second, 0.01f)

        val blocked = WordLayoutEngine.computeLargestFreeHorizontalBand(
            rangeStart = 54f,
            rangeEnd = 541f,
            boxes = listOf(WordLayoutEngine.FloatingBox(40f, 54f, 560f, 180f, "wrapSquare")),
            minBandWidth = 48f
        )
        assertNull(blocked)
    }
}
