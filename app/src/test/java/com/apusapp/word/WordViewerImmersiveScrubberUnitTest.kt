package com.apusapp.word

import com.apusapp.ui.screens.computeScrubberPageIndex
import com.apusapp.ui.screens.findTappedHyperlink
import org.junit.Assert.*
import org.junit.Test

class WordViewerImmersiveScrubberUnitTest {

    @Test
    fun computeScrubberPageIndex_handlesFewAndHundredsOfPages() {
        assertEquals(0, computeScrubberPageIndex(0f, 1))
        assertEquals(0, computeScrubberPageIndex(5f, 1))

        // 5-page document
        assertEquals(0, computeScrubberPageIndex(-1f, 5))
        assertEquals(2, computeScrubberPageIndex(1.6f, 5))
        assertEquals(4, computeScrubberPageIndex(10f, 5))

        // 500-page document
        assertEquals(0, computeScrubberPageIndex(0f, 500))
        assertEquals(250, computeScrubberPageIndex(249.7f, 500))
        assertEquals(499, computeScrubberPageIndex(499f, 500))
        assertEquals(499, computeScrubberPageIndex(600f, 500))
    }

    @Test
    fun findTappedHyperlink_distinguishesEmptyPageTapFromLinkAndBookmark() {
        val links = listOf(
            WordLayoutEngine.LaidOutHyperlink(
                url = "https://example.com",
                anchor = null,
                xPt = 50f,
                yPt = 100f,
                widthPt = 80f,
                heightPt = 14f
            ),
            WordLayoutEngine.LaidOutHyperlink(
                url = "",
                anchor = "sec_target",
                xPt = 50f,
                yPt = 150f,
                widthPt = 90f,
                heightPt = 14f
            )
        )
        val density = 2f
        val scale = 1f

        // Empty page area
        assertNull(findTappedHyperlink(links, 400f * density, 400f * density, density, scale))

        // External hyperlink hit (including 4pt slop)
        val extHit = findTappedHyperlink(links, 48f * density, 105f * density, density, scale)
        assertNotNull(extHit)
        assertEquals("https://example.com", extHit?.url)

        // Internal bookmark hit
        val bmHit = findTappedHyperlink(links, 70f * density, 155f * density, density, scale)
        assertNotNull(bmHit)
        assertEquals("sec_target", bmHit?.anchor)
    }
}
