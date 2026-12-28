package com.apusapp.pdf.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfReaderMathUnitTest {

    @Test
    fun rotationNormalization_andAspectSwap_workForAllAngles() {
        assertEquals(0, PdfReaderMath.normalizeRotation(360))
        assertEquals(90, PdfReaderMath.normalizeRotation(-270))
        assertEquals(180, PdfReaderMath.normalizeRotation(540))
        assertEquals(270, PdfReaderMath.normalizeRotation(-90))

        val portraitRatio = 0.5f // w=1, h=2
        assertEquals(0.5f, PdfReaderMath.effectiveAspectRatio(portraitRatio, 0), 1e-4f)
        assertEquals(2.0f, PdfReaderMath.effectiveAspectRatio(portraitRatio, 90), 1e-4f)
        assertEquals(0.5f, PdfReaderMath.effectiveAspectRatio(portraitRatio, 180), 1e-4f)
        assertEquals(2.0f, PdfReaderMath.effectiveAspectRatio(portraitRatio, 270), 1e-4f)
    }

    @Test
    fun normRoundTrip_acrossAllRotationsAndAutoCrop_preservesExactCoordinates() {
        val samplePts = listOf(
            NormPoint(0.25f, 0.30f),
            NormPoint(0.75f, 0.80f),
            NormPoint(0.50f, 0.45f),
        )
        val crop = NormRect(0.15f, 0.10f, 0.85f, 0.90f)
        val rotations = listOf(0, 90, 180, 270)

        for (rot in rotations) {
            for (pt in samplePts) {
                val viewPt = PdfReaderMath.pdfNormToViewNorm(pt.x, pt.y, rot, crop)
                val restored = PdfReaderMath.viewNormToPdfNorm(viewPt.x, viewPt.y, rot, crop)
                assertEquals("X mismatch at rot=$rot", pt.x, restored.x, 1e-3f)
                assertEquals("Y mismatch at rot=$rot", pt.y, restored.y, 1e-3f)
            }
        }
    }

    @Test
    fun rectTransform_keepsValidOrderedBoundsUnderRotation() {
        val rect = NormRect(0.1f, 0.2f, 0.4f, 0.5f)
        val rot90 = PdfReaderMath.pdfRectToViewRect(rect, 90)
        assertTrue(rot90.left < rot90.right)
        assertTrue(rot90.top < rot90.bottom)
        assertEquals(0.5f, rot90.left, 1e-3f)
        assertEquals(0.8f, rot90.right, 1e-3f)
        assertEquals(0.1f, rot90.top, 1e-3f)
        assertEquals(0.4f, rot90.bottom, 1e-3f)

        val restored = PdfReaderMath.viewRectToPdfRect(rot90, 90)
        assertEquals(rect.left, restored.left, 1e-3f)
        assertEquals(rect.top, restored.top, 1e-3f)
        assertEquals(rect.right, restored.right, 1e-3f)
        assertEquals(rect.bottom, restored.bottom, 1e-3f)
    }

    @Test
    fun autoCropWhiteMargins_detectsWideMargins_andSkipsBlankOrTightPages() {
        // Simulated 200x300 page with wide white margins and dark ink in x=[40..160], y=[60..240]
        val wideMarginCrop = PdfReaderMath.computeAutoCropBoundsFromLuma(200, 300) { x, y ->
            if (x in 40..160 && y in 60..240) 20 else 255
        }
        assertNotNull(wideMarginCrop)
        assertTrue(wideMarginCrop!!.left > 0.14f && wideMarginCrop.left < 0.22f)
        assertTrue(wideMarginCrop.right > 0.78f && wideMarginCrop.right < 0.86f)
        assertTrue(wideMarginCrop.top > 0.14f && wideMarginCrop.top < 0.22f)
        assertTrue(wideMarginCrop.bottom > 0.78f && wideMarginCrop.bottom < 0.86f)

        // Blank page -> null (must not crop to empty box)
        val blankCrop = PdfReaderMath.computeAutoCropBoundsFromLuma(200, 300) { _, _ -> 255 }
        assertNull(blankCrop)

        // Already edge-to-edge ink -> null (no need to crop)
        val tightCrop = PdfReaderMath.computeAutoCropBoundsFromLuma(200, 300) { x, y ->
            if (x in 2..198 && y in 2..298) 30 else 255
        }
        assertNull(tightCrop)
    }

    @Test
    fun searchRanges_respectsCaseSensitive_andWholeWordToggles() {
        val text = "The PDF app opens pdf files, (app) and apple."

        val basic = PdfReaderMath.findTextRanges(text, "app", caseSensitive = false, wholeWord = false)
        assertEquals(3, basic.size) // "app", "(app)", "apple"

        val wholeWord = PdfReaderMath.findTextRanges(text, "app", caseSensitive = false, wholeWord = true)
        assertEquals(2, wholeWord.size) // skips "apple"

        val caseSens = PdfReaderMath.findTextRanges(text, "PDF", caseSensitive = true, wholeWord = false)
        assertEquals(1, caseSens.size) // matches only uppercase "PDF"
    }

    @Test
    fun centeredZoomOffsetAndScrollOffset_keepMatchesCenteredAndClamped() {
        // Near bottom (normY=0.9) at 2x zoom on 1000px viewport -> negative pan shifts bottom into view
        val panY = PdfReaderMath.computeCenteredZoomOffsetY(viewportHeightPx = 1000f, zoomScale = 2f, targetNormY = 0.9f)
        assertTrue(panY < -400f && panY >= -500f)

        // Near top -> positive pan clamped to maxY (+500f)
        val topPanY = PdfReaderMath.computeCenteredZoomOffsetY(viewportHeightPx = 1000f, zoomScale = 2f, targetNormY = 0.05f)
        assertEquals(500f, topPanY, 1e-2f)

        // Tall vertical page item match at normY=0.75 should produce positive scrollOffset
        val scrollPx = PdfReaderMath.computeMatchScrollOffsetPx(
            estimatedItemHeightPx = 1600,
            viewportHeightPx = 1000,
            targetNormY = 0.75f,
        )
        assertTrue(scrollPx > 500)
    }

    @Test
    fun bookModeSwipe_andUnsavedChangesGuard_behaveCorrectly() {
        assertEquals(3, PdfReaderMath.computeBookPageTurnTarget(-110f, currentPage = 2, pageCount = 10))
        assertEquals(1, PdfReaderMath.computeBookPageTurnTarget(110f, currentPage = 2, pageCount = 10))
        assertNull(PdfReaderMath.computeBookPageTurnTarget(-30f, currentPage = 2, pageCount = 10))
        assertNull(PdfReaderMath.computeBookPageTurnTarget(120f, currentPage = 0, pageCount = 10))
        assertNull(PdfReaderMath.computeBookPageTurnTarget(-120f, currentPage = 9, pageCount = 10))

        assertFalse(PdfReaderMath.hasUnsavedReaderChanges(0, 0, 0, 0, 0, false))
        assertTrue(PdfReaderMath.hasUnsavedReaderChanges(1, 0, 0, 0, 0, false))
        assertTrue(PdfReaderMath.hasUnsavedReaderChanges(0, 0, 0, 0, 1, false))
        assertTrue(PdfReaderMath.hasUnsavedReaderChanges(0, 0, 0, 0, 0, true))
    }

    @Test
    fun tileGrid_andStrokeWidth_scaleDeterministically() {
        assertEquals(2, PdfReaderMath.computeTileGridCount(1.5f))
        assertEquals(3, PdfReaderMath.computeTileGridCount(2.5f))
        assertEquals(4, PdfReaderMath.computeTileGridCount(4.0f))

        val r = PdfReaderMath.clampedTileRange(0.26f, 0.74f, 4)
        assertEquals(1..2, r)

        // Rotated landscape vs portrait keeps identical reference minor dimension stroke thickness
        val sPortrait = PdfReaderMath.strokeWidthForPdf(4f, 1080f, 1920f)
        val sLandscape = PdfReaderMath.strokeWidthForPdf(4f, 1920f, 1080f)
        assertEquals(sPortrait, sLandscape, 1e-4f)
    }
}
