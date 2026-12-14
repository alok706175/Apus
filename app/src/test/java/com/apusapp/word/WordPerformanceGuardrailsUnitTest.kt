package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WordPerformanceGuardrailsUnitTest {

    @Test
    fun computeClampedBitmapSize_enforcesMaxDimensionAndTotalPixelLimits() {
        val extreme = computeClampedBitmapSize(
            pageWidthPt = 595f,
            pageHeightPt = 842f,
            renderScale = 6.0f,
            maxDimensionPx = WORD_MAX_PAGE_BITMAP_DIM_PX,
            maxTotalPixels = WORD_MAX_PAGE_BITMAP_PIXELS
        )
        assertTrue(extreme.width <= WORD_MAX_PAGE_BITMAP_DIM_PX)
        assertTrue(extreme.height <= WORD_MAX_PAGE_BITMAP_DIM_PX)
        assertTrue(extreme.width.toLong() * extreme.height.toLong() <= WORD_MAX_PAGE_BITMAP_PIXELS)

        val expectedRatio = 595f / 842f
        val actualRatio = extreme.width.toFloat() / extreme.height.toFloat()
        assertTrue(abs(expectedRatio - actualRatio) < 0.02f)

        val thumb = computeClampedBitmapSize(
            pageWidthPt = 842f,
            pageHeightPt = 595f,
            renderScale = 1.5f,
            maxDimensionPx = WORD_MAX_THUMBNAIL_DIM_PX,
            maxTotalPixels = WORD_MAX_THUMBNAIL_PIXELS
        )
        assertTrue(thumb.width <= WORD_MAX_THUMBNAIL_DIM_PX)
        assertTrue(thumb.height <= WORD_MAX_THUMBNAIL_DIM_PX)
        assertTrue(thumb.width.toLong() * thumb.height.toLong() <= WORD_MAX_THUMBNAIL_PIXELS)
    }

    @Test
    fun computeInSampleSize_downsamplesLargeImagesWithoutDegradingNormalSizes() {
        assertEquals(8, computeInSampleSize(4000, 3000, 400, 300))
        assertEquals(4, computeInSampleSize(1600, 1200, 400, 300))
        assertEquals(1, computeInSampleSize(400, 300, 400, 300))
        assertEquals(1, computeInSampleSize(200, 200, 400, 400))
        assertEquals(1, computeInSampleSize(0, 0, 100, 100))
    }
}
