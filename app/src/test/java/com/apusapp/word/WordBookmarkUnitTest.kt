package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordBookmarkUnitTest {

    @Test
    fun resolveBookmarkTarget_handlesExactCaseInsensitivePrefixAndMissing() {
        val target1 = WordLayoutEngine.LaidOutBookmarkTarget(name = "_Toc101", id = "1", pageIndex = 2, yPt = 140f)
        val target2 = WordLayoutEngine.LaidOutBookmarkTarget(name = "TableAnchor", id = "2", pageIndex = 4, yPt = 310f)
        val result = WordLayoutEngine.WordLayoutResult(
            pages = emptyList(),
            pageWidthPt = 595f,
            pageHeightPt = 842f,
            marginLeftPt = 54f,
            marginRightPt = 54f,
            marginTopPt = 54f,
            marginBottomPt = 54f,
            headerElements = emptyList(),
            footerElements = emptyList(),
            headerTopPt = 20f,
            footerTopPt = 800f,
            watermarkText = "",
            pageBorderColorArgb = null,
            bookmarkTargets = mapOf(
                "_Toc101" to target1,
                "TableAnchor" to target2
            )
        )

        assertEquals(target1, result.resolveBookmarkTarget("_Toc101"))
        assertEquals(target1, result.resolveBookmarkTarget("#_Toc101"))
        assertEquals(target2, result.resolveBookmarkTarget("tableanchor"))
        assertNull(result.resolveBookmarkTarget("DoesNotExist"))
        assertNull(result.resolveBookmarkTarget("   "))
    }
}
