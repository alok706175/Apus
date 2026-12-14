package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WordThumbnailOverviewUnitTest {

    @Test
    fun thumbnailCacheKey_isDistinctFromFullPageAndThemeAware() {
        val fullKey = buildPageCacheKey("doc1", 0, 1.5f, "", -1, WordReadingTheme.LIGHT)
        val thumbLight = buildThumbnailCacheKey("doc1", 0, 0.35f, WordReadingTheme.LIGHT)
        val thumbSepia = buildThumbnailCacheKey("doc1", 0, 0.35f, WordReadingTheme.SEPIA)
        val thumbDark = buildThumbnailCacheKey("doc1", 0, 0.35f, WordReadingTheme.DARK)

        assertNotEquals(fullKey, thumbLight)
        assertNotEquals(thumbLight, thumbSepia)
        assertNotEquals(thumbSepia, thumbDark)

        // Clamping scale bounds [0.15f, 0.6f]
        assertEquals(
            buildThumbnailCacheKey("doc1", 0, 0.15f, WordReadingTheme.LIGHT),
            buildThumbnailCacheKey("doc1", 0, 0.05f, WordReadingTheme.LIGHT)
        )
        assertEquals(
            buildThumbnailCacheKey("doc1", 0, 0.60f, WordReadingTheme.LIGHT),
            buildThumbnailCacheKey("doc1", 0, 1.20f, WordReadingTheme.LIGHT)
        )
    }
}
