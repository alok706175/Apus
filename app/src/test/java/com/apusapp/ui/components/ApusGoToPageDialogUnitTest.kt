package com.apusapp.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ApusGoToPageDialogUnitTest {

    @Test
    fun validateJumpPageInput_handlesValidOutOfRangeAndBlankInputs() {
        assertNull(validateJumpPageInput("", 16))
        assertNull(validateJumpPageInput("1", 16))
        assertNull(validateJumpPageInput("16", 16))
        assertNotNull(validateJumpPageInput("0", 16))
        assertNotNull(validateJumpPageInput("17", 16))
    }

    @Test
    fun computeQuickJumpPresets_deduplicatesSmallDocs_andIncludesFirstMiddleLast() {
        assertEquals(emptyList<Pair<String, Int>>(), computeQuickJumpPresets(1))
        assertEquals(
            listOf("First (1)" to 1, "Last (3)" to 3),
            computeQuickJumpPresets(3)
        )
        assertEquals(
            listOf("First (1)" to 1, "Middle (8)" to 8, "Last (16)" to 16),
            computeQuickJumpPresets(16)
        )
    }
}
