package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordTextSelectionUnitTest {

    @Test
    fun wordTextPosition_ordersByPageBlockAndCharOffset() {
        val p0 = WordTextPosition(pageIndex = 0, blockIndex = 0, charOffset = 5)
        val p1 = WordTextPosition(pageIndex = 0, blockIndex = 0, charOffset = 10)
        val p2 = WordTextPosition(pageIndex = 0, blockIndex = 1, charOffset = 2)
        val p3 = WordTextPosition(pageIndex = 1, blockIndex = 0, charOffset = 0)

        assertTrue(p0 < p1)
        assertTrue(p1 < p2)
        assertTrue(p2 < p3)
    }

    @Test
    fun wordTextSelection_normalizedReordersReversedBounds() {
        val start = WordTextPosition(0, 1, 3)
        val end = WordTextPosition(0, 2, 8)
        val reversed = WordTextSelection(start = end, end = start).normalized()

        assertEquals(start, reversed.start)
        assertEquals(end, reversed.end)
        assertFalse(reversed.isEmpty)
        assertTrue(WordTextSelection(start, start).isEmpty)
    }
}
