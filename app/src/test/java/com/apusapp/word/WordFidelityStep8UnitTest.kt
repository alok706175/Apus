package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Test

class WordFidelityStep8UnitTest {

    @Test
    fun legacyDocParser_mapHwpfNumberFormat_distinguishesListTypes() {
        assertEquals(WordListType.NUMBERED to WordListNumberFormat.DECIMAL, LegacyDocParser.mapHwpfNumberFormat(0))
        assertEquals(WordListType.NUMBERED to WordListNumberFormat.UPPER_ROMAN, LegacyDocParser.mapHwpfNumberFormat(1))
        assertEquals(WordListType.NUMBERED to WordListNumberFormat.LOWER_ROMAN, LegacyDocParser.mapHwpfNumberFormat(2))
        assertEquals(WordListType.NUMBERED to WordListNumberFormat.UPPER_ALPHA, LegacyDocParser.mapHwpfNumberFormat(3))
        assertEquals(WordListType.NUMBERED to WordListNumberFormat.LOWER_ALPHA, LegacyDocParser.mapHwpfNumberFormat(4))
        assertEquals(WordListType.BULLET to WordListNumberFormat.BULLET, LegacyDocParser.mapHwpfNumberFormat(23))
        assertEquals(WordListType.BULLET to WordListNumberFormat.BULLET, LegacyDocParser.mapHwpfNumberFormat(255))
    }

    @Test
    fun wordLayoutEngine_formatListPrefix_formatsDecimalAlphaRomanAndBullet() {
        assertEquals("1.  ", WordLayoutEngine.formatListPrefix(1, WordListNumberFormat.DECIMAL))
        assertEquals("a.  ", WordLayoutEngine.formatListPrefix(1, WordListNumberFormat.LOWER_ALPHA))
        assertEquals("B.  ", WordLayoutEngine.formatListPrefix(2, WordListNumberFormat.UPPER_ALPHA))
        assertEquals("iv.  ", WordLayoutEngine.formatListPrefix(4, WordListNumberFormat.LOWER_ROMAN))
        assertEquals("IX.  ", WordLayoutEngine.formatListPrefix(9, WordListNumberFormat.UPPER_ROMAN))
        assertEquals("•  ", WordLayoutEngine.formatListPrefix(1, WordListNumberFormat.BULLET))
    }
}
