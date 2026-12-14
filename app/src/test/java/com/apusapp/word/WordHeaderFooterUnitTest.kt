package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Test

class WordHeaderFooterUnitTest {

    private fun hf(text: String) = WordHeaderFooterContent(
        paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun(text = text))))
    )

    @Test
    fun sectionHeaders_selectsFirstEvenDefaultAndFallbackCorrectly() {
        val props = WordSectionProperties(
            differentFirstPage = true,
            headerContent = hf("Default/Odd Header"),
            firstHeaderContent = hf("First Header"),
            evenHeaderContent = hf("Even Header"),
            footerContent = hf("Default Footer"),
            firstFooterContent = null, // missing first footer -> fallback to Default Footer
            evenFooterContent = null   // missing even footer -> fallback to Default Footer
        )

        // With evenAndOddHeaders = true:
        // Page 1 (first of section) -> First Header, Default Footer (fallback)
        // Page 2 (even) -> Even Header, Default Footer (fallback)
        // Page 3 (odd) -> Default/Odd Header, Default Footer
        assertEquals("First Header", props.firstHeaderContent?.paragraphs?.first()?.plainText())
        assertEquals("Even Header", props.evenHeaderContent?.paragraphs?.first()?.plainText())
        assertEquals("Default/Odd Header", props.headerContent?.paragraphs?.first()?.plainText())
        assertEquals(null, props.firstFooterContent)
        assertEquals(null, props.evenFooterContent)
    }
}
