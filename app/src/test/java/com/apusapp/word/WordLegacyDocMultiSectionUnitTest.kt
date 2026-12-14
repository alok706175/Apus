package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Test

class WordLegacyDocMultiSectionUnitTest {

    @Test
    fun legacyDocParser_mapHwpfBreakCode_mapsAllSectionBreakTypes() {
        assertEquals(WordSectionBreakType.CONTINUOUS, LegacyDocParser.mapHwpfBreakCode(0))
        assertEquals(WordSectionBreakType.NEXT_PAGE, LegacyDocParser.mapHwpfBreakCode(1))
        assertEquals(WordSectionBreakType.NEXT_PAGE, LegacyDocParser.mapHwpfBreakCode(2))
        assertEquals(WordSectionBreakType.EVEN_PAGE, LegacyDocParser.mapHwpfBreakCode(3))
        assertEquals(WordSectionBreakType.ODD_PAGE, LegacyDocParser.mapHwpfBreakCode(4))
        assertEquals(WordSectionBreakType.NEXT_PAGE, LegacyDocParser.mapHwpfBreakCode(null))
    }
}
