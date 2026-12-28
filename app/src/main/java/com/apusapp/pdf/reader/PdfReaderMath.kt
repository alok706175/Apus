package com.apusapp.pdf.reader

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Pure Kotlin normalized [0..1] geometry and PDF reader utility math.
 * Kept free of Android UI dependencies so every coordinate, rotation, crop,
 * search-matching, and reader-state guard rule is directly unit-testable.
 */
data class NormPoint(
    val x: Float,
    val y: Float,
)

data class NormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0.01f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.01f)

    fun normalized(): NormRect {
        val l = minOf(left, right).coerceIn(0f, 1f)
        val r = maxOf(left, right).coerceIn(0f, 1f)
        val t = minOf(top, bottom).coerceIn(0f, 1f)
        val b = maxOf(top, bottom).coerceIn(0f, 1f)
        return NormRect(l, t, r, b)
    }
}

object PdfReaderMath {

    fun normalizeRotation(rotationDeg: Int): Int {
        val mod = ((rotationDeg % 360) + 360) % 360
        return when {
            mod < 45 || mod >= 315 -> 0
            mod < 135 -> 90
            mod < 225 -> 180
            else -> 270
        }
    }

    /**
     * Computes effective aspect ratio (width / height) of a page box after applying
     * optional auto-crop bounds (in unrotated canonical [0..1] page space) and view rotation.
     */
    fun effectiveAspectRatio(
        rawAspectRatio: Float,
        rotationDeg: Int,
        crop: NormRect? = null,
    ): Float {
        val safeRaw = rawAspectRatio.takeIf { it > 0.05f && !it.isNaN() } ?: 0.707f
        val croppedAspect = if (crop != null) {
            val c = crop.normalized()
            if (c.width > 0.05f && c.height > 0.05f) {
                safeRaw * (c.width / c.height)
            } else {
                safeRaw
            }
        } else {
            safeRaw
        }
        val rot = normalizeRotation(rotationDeg)
        return if (rot == 90 || rot == 270) {
            (1f / croppedAspect).coerceIn(0.1f, 10f)
        } else {
            croppedAspect.coerceIn(0.1f, 10f)
        }
    }

    /**
     * Converts a canonical unrotated [0..1] PDF point (nx, ny) into displayed view [0..1]
     * coordinates, accounting for optional canonical [crop] and clockwise [rotationDeg].
     */
    fun pdfNormToViewNorm(
        nx: Float,
        ny: Float,
        rotationDeg: Int,
        crop: NormRect? = null,
    ): NormPoint {
        val croppedX: Float
        val croppedY: Float
        if (crop != null) {
            val c = crop.normalized()
            croppedX = ((nx - c.left) / c.width).coerceIn(0f, 1f)
            croppedY = ((ny - c.top) / c.height).coerceIn(0f, 1f)
        } else {
            croppedX = nx.coerceIn(0f, 1f)
            croppedY = ny.coerceIn(0f, 1f)
        }
        return when (normalizeRotation(rotationDeg)) {
            90 -> NormPoint(1f - croppedY, croppedX)
            180 -> NormPoint(1f - croppedX, 1f - croppedY)
            270 -> NormPoint(croppedY, 1f - croppedX)
            else -> NormPoint(croppedX, croppedY)
        }
    }

    /**
     * Inverse of [pdfNormToViewNorm]: converts a touch/display [0..1] point (vx, vy)
     * back into canonical unrotated PDF page [0..1] coordinates.
     */
    fun viewNormToPdfNorm(
        vx: Float,
        vy: Float,
        rotationDeg: Int,
        crop: NormRect? = null,
    ): NormPoint {
        val cx = vx.coerceIn(0f, 1f)
        val cy = vy.coerceIn(0f, 1f)
        val (ux, uy) = when (normalizeRotation(rotationDeg)) {
            90 -> cy to (1f - cx)
            180 -> (1f - cx) to (1f - cy)
            270 -> (1f - cy) to cx
            else -> cx to cy
        }
        return if (crop != null) {
            val c = crop.normalized()
            NormPoint(
                (c.left + ux * c.width).coerceIn(0f, 1f),
                (c.top + uy * c.height).coerceIn(0f, 1f),
            )
        } else {
            NormPoint(ux.coerceIn(0f, 1f), uy.coerceIn(0f, 1f))
        }
    }

    fun pdfRectToViewRect(
        rect: NormRect,
        rotationDeg: Int,
        crop: NormRect? = null,
    ): NormRect {
        val p1 = pdfNormToViewNorm(rect.left, rect.top, rotationDeg, crop)
        val p2 = pdfNormToViewNorm(rect.right, rect.bottom, rotationDeg, crop)
        return NormRect(
            left = minOf(p1.x, p2.x),
            top = minOf(p1.y, p2.y),
            right = maxOf(p1.x, p2.x),
            bottom = maxOf(p1.y, p2.y),
        )
    }

    fun viewRectToPdfRect(
        rect: NormRect,
        rotationDeg: Int,
        crop: NormRect? = null,
    ): NormRect {
        val p1 = viewNormToPdfNorm(rect.left, rect.top, rotationDeg, crop)
        val p2 = viewNormToPdfNorm(rect.right, rect.bottom, rotationDeg, crop)
        return NormRect(
            left = minOf(p1.x, p2.x),
            top = minOf(p1.y, p2.y),
            right = maxOf(p1.x, p2.x),
            bottom = maxOf(p1.y, p2.y),
        )
    }

    /**
     * Computes a safe auto-crop normalized content box from grayscale luminance values [0..255].
     * Adds subtle breathing room around ink bounds and returns null if cropping would remove
     * too little (<4% per axis) or crop too aggressively (blank/sparse page).
     */
    fun computeAutoCropBoundsFromLuma(
        width: Int,
        height: Int,
        lumaThreshold: Int = 242,
        paddingFraction: Float = 0.024f,
        lumaAt: (x: Int, y: Int) -> Int,
    ): NormRect? {
        if (width < 20 || height < 20) return null
        val stepX = (width / 160).coerceAtLeast(1)
        val stepY = (height / 220).coerceAtLeast(1)

        var minX = width
        var maxX = -1
        var minY = height
        var maxY = -1
        var inkSamples = 0

        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                if (lumaAt(x, y) < lumaThreshold) {
                    inkSamples++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += stepX
            }
            y += stepY
        }

        if (inkSamples < 12 || maxX <= minX || maxY <= minY) return null

        val l = (minX.toFloat() / width - paddingFraction).coerceIn(0f, 0.35f)
        val r = ((maxX + stepX).toFloat() / width + paddingFraction).coerceIn(0.65f, 1f)
        val t = (minY.toFloat() / height - paddingFraction).coerceIn(0f, 0.35f)
        val b = ((maxY + stepY).toFloat() / height + paddingFraction).coerceIn(0.65f, 1f)

        val normW = r - l
        val normH = b - t
        if (normW < 0.35f || normH < 0.35f) return null
        // Skip trivial crops where less than 6% whitespace total is removed
        if (normW > 0.94f && normH > 0.94f) return null
        return NormRect(l, t, r, b)
    }

    /**
     * Finds match index ranges within [text] supporting optional [caseSensitive] and [wholeWord]
     * boundaries for both search counting and per-page highlight bound resolution.
     */
    fun findTextRanges(
        text: String,
        query: String,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
    ): List<IntRange> {
        val q = query.trim()
        if (q.isEmpty() || text.isEmpty()) return emptyList()
        val results = mutableListOf<IntRange>()
        var searchFrom = 0
        while (searchFrom <= text.length - q.length) {
            val found = text.indexOf(q, startIndex = searchFrom, ignoreCase = !caseSensitive)
            if (found < 0) break
            val endExclusive = found + q.length
            val matchesBoundary = if (!wholeWord) {
                true
            } else {
                val beforeOk = found == 0 || !isWordChar(text[found - 1])
                val afterOk = endExclusive >= text.length || !isWordChar(text[endExclusive])
                beforeOk && afterOk
            }
            if (matchesBoundary) {
                results.add(found until endExclusive)
            }
            searchFrom = found + q.length.coerceAtLeast(1)
        }
        return results
    }

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    /**
     * Computes clamped zoom pan Y offset so that a match centered at [targetNormY] in [0..1]
     * moves toward vertical screen center when zoomed in (`zoomScale > 1.05f`).
     */
    fun computeCenteredZoomOffsetY(
        viewportHeightPx: Float,
        zoomScale: Float,
        targetNormY: Float,
    ): Float {
        if (zoomScale <= 1.05f || viewportHeightPx <= 1f) return 0f
        val maxY = (viewportHeightPx * (zoomScale - 1f)) / 2f
        val relFromCenter = (targetNormY.coerceIn(0f, 1f) - 0.5f) * viewportHeightPx
        return (-relFromCenter * zoomScale).coerceIn(-maxY, maxY)
    }

    /**
     * Computes vertical LazyColumn scroll item pixel offset so a match on a tall page
     * appears comfortably centered in the viewport rather than clipped below the page top.
     */
    fun computeMatchScrollOffsetPx(
        estimatedItemHeightPx: Int,
        viewportHeightPx: Int,
        targetNormY: Float,
    ): Int {
        if (estimatedItemHeightPx <= 0 || viewportHeightPx <= 0) return 0
        val targetY = (targetNormY.coerceIn(0f, 1f) * estimatedItemHeightPx).toInt()
        val desiredCenter = (viewportHeightPx * 0.42f).toInt()
        return (targetY - desiredCenter).coerceIn(0, (estimatedItemHeightPx - viewportHeightPx / 2).coerceAtLeast(0))
    }

    /**
     * Computes the new 0-based page index when swiping horizontally in Book Flip mode.
     * Negative dragDeltaX (swipe left) moves forward; positive moves backward.
     */
    fun computeBookPageTurnTarget(
        dragDeltaX: Float,
        currentPage: Int,
        pageCount: Int,
        thresholdPx: Float = 72f,
    ): Int? {
        if (pageCount <= 1 || abs(dragDeltaX) < thresholdPx) return null
        val target = if (dragDeltaX < 0f) currentPage + 1 else currentPage - 1
        val clamped = target.coerceIn(0, pageCount - 1)
        return if (clamped != currentPage) clamped else null
    }

    fun hasUnsavedReaderChanges(
        drawingsCount: Int,
        highlightersCount: Int,
        notesCount: Int,
        signaturesCount: Int,
        editedFormCount: Int,
        appliedSignaturePending: Boolean = false,
    ): Boolean {
        return drawingsCount > 0 ||
            highlightersCount > 0 ||
            notesCount > 0 ||
            signaturesCount > 0 ||
            editedFormCount > 0 ||
            appliedSignaturePending
    }

    fun strokeWidthForPdf(strokeWidthDp: Float, pageWidthPx: Float, pageHeightPx: Float): Float {
        val refSpan = minOf(pageWidthPx, pageHeightPx).coerceAtLeast(1f)
        return ((strokeWidthDp / 360f) * refSpan).coerceAtLeast(1.5f)
    }

    fun normalizedEraseRadius(baseRadiusNorm: Float = 0.032f, strokeCount: Int): Float =
        if (strokeCount <= 0) 0f else baseRadiusNorm

    fun computeTileGridCount(zoomScale: Float): Int = when {
        zoomScale >= 3.6f -> 4
        zoomScale >= 2.2f -> 3
        else -> 2
    }

    fun clampedTileRange(visStart: Float, visEnd: Float, gridCount: Int): IntRange {
        val lo = floor(visStart.coerceIn(0f, 1f) * gridCount).toInt().coerceIn(0, gridCount - 1)
        val hi = ceil(visEnd.coerceIn(0f, 1f) * gridCount).toInt().minus(1).coerceIn(lo, gridCount - 1)
        return lo..hi
    }
}
