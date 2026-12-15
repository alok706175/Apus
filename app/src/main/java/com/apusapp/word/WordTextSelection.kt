package com.apusapp.word

import android.text.StaticLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Character-accurate position inside a laid-out Word document.
 */
data class WordTextPosition(
    val pageIndex: Int,
    val blockIndex: Int,
    val charOffset: Int
) : Comparable<WordTextPosition> {
    override fun compareTo(other: WordTextPosition): Int {
        if (pageIndex != other.pageIndex) return pageIndex.compareTo(other.pageIndex)
        if (blockIndex != other.blockIndex) return blockIndex.compareTo(other.blockIndex)
        return charOffset.compareTo(other.charOffset)
    }
}

/**
 * Text selection range across one or more paragraphs/pages.
 */
data class WordTextSelection(
    val start: WordTextPosition,
    val end: WordTextPosition
) {
    fun normalized(): WordTextSelection = if (start <= end) this else WordTextSelection(end, start)

    val isEmpty: Boolean get() = start == end
}

/**
 * A laid-out paragraph's StaticLayout paired with its page-space origin in points.
 */
data class SelectableTextBlock(
    val pageIndex: Int,
    val blockIndex: Int,
    val originXPt: Float,
    val originYPt: Float,
    val layout: StaticLayout,
    val logicalParagraphId: Long = -1L
) {
    val heightPt: Float get() = layout.height.toFloat()
}

data class SelectionRectPt(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class SelectionHandlePt(
    val xPt: Float,
    val topYPt: Float,
    val bottomYPt: Float
)

data class PageSelectionOverlay(
    val highlightRects: List<SelectionRectPt>,
    val startHandle: SelectionHandlePt?,
    val endHandle: SelectionHandlePt?
)

/**
 * Read-only text selection, hit-testing, highlight geometry, and clipboard extraction
 * powered directly by Android [StaticLayout] metrics from [WordLayoutEngine].
 */
object WordTextSelectionHelper {

    fun extractSelectableBlocks(
        pageIndex: Int,
        page: WordLayoutEngine.WordLaidOutPage
    ): List<SelectableTextBlock> {
        val out = mutableListOf<SelectableTextBlock>()
        var nextIdx = 0

        fun appendTable(table: WordLayoutEngine.LaidOutElement.Table) {
            table.cells.forEach { cell ->
                cell.paragraphs.forEach { cp ->
                    out.add(
                        SelectableTextBlock(
                            pageIndex = pageIndex,
                            blockIndex = nextIdx++,
                            originXPt = cell.xPt + cell.paddingLeftPt,
                            originYPt = cell.yPt + cp.yOffsetPt,
                            layout = cp.staticLayout
                        )
                    )
                }
                cell.nestedTables.forEach { nested ->
                    appendTable(nested)
                }
            }
        }

        page.elements.forEach { el ->
            when (el) {
                is WordLayoutEngine.LaidOutElement.Paragraph -> {
                    out.add(
                        SelectableTextBlock(
                            pageIndex = pageIndex,
                            blockIndex = nextIdx++,
                            originXPt = el.xPt,
                            originYPt = el.yPt,
                            layout = el.staticLayout,
                            logicalParagraphId = el.block.id
                        )
                    )
                }
                is WordLayoutEngine.LaidOutElement.Table -> appendTable(el)
                is WordLayoutEngine.LaidOutElement.TextBox -> {
                    el.paragraphs.forEach { cp ->
                        out.add(
                            SelectableTextBlock(
                                pageIndex = pageIndex,
                                blockIndex = nextIdx++,
                                originXPt = el.xPt + el.block.paddingLeftPt,
                                originYPt = el.yPt + cp.yOffsetPt,
                                layout = cp.staticLayout
                            )
                        )
                    }
                }
                else -> Unit
            }
        }
        return out
    }

    /**
     * Hit-tests a point in page coordinates (points) against actual [StaticLayout] line and character bounds.
     * Returns null only when the page has no non-empty text blocks.
     */
    fun hitTestPosition(
        pageIndex: Int,
        page: WordLayoutEngine.WordLaidOutPage,
        xPt: Float,
        yPt: Float,
        requireVerticalHit: Boolean = false
    ): WordTextPosition? {
        val blocks = extractSelectableBlocks(pageIndex, page).filter { it.layout.text.isNotEmpty() }
        if (blocks.isEmpty()) return null

        val direct = blocks.firstOrNull { block ->
            val top = block.originYPt
            val bottom = block.originYPt + block.heightPt
            val left = block.originXPt
            val right = block.originXPt + block.layout.width.toFloat()
            yPt in top..bottom && xPt in (left - 12f)..(right + 12f)
        }

        val target = direct ?: if (requireVerticalHit) {
            blocks.firstOrNull { block ->
                yPt in (block.originYPt - 8f)..(block.originYPt + block.heightPt + 8f)
            } ?: return null
        } else {
            blocks.minByOrNull { block ->
                val top = block.originYPt
                val bottom = block.originYPt + block.heightPt
                val dy = when {
                    yPt < top -> top - yPt
                    yPt > bottom -> yPt - bottom
                    else -> 0f
                }
                val left = block.originXPt
                val right = block.originXPt + block.layout.width.toFloat()
                val dx = when {
                    xPt < left -> left - xPt
                    xPt > right -> xPt - right
                    else -> 0f
                }
                dy * 100f + dx
            } ?: return null
        }

        val offset = hitTestOffsetInLayout(target.layout, xPt - target.originXPt, yPt - target.originYPt)
        return WordTextPosition(
            pageIndex = pageIndex,
            blockIndex = target.blockIndex,
            charOffset = offset
        )
    }

    internal fun hitTestOffsetInLayout(
        layout: StaticLayout,
        localXPt: Float,
        localYPt: Float
    ): Int {
        val textLen = layout.text.length
        if (textLen == 0) return 0
        val clampedY = localYPt.coerceIn(0f, max(0, layout.height - 1).toFloat())
        val line = layout.getLineForVertical(clampedY.roundToInt()).coerceIn(0, max(0, layout.lineCount - 1))
        val rawOffset = layout.getOffsetForHorizontal(line, localXPt)
        return rawOffset.coerceIn(0, textLen)
    }

    /**
     * Selects the word (or single non-whitespace character) at the given page coordinates on long-press.
     */
    fun selectWordAt(
        pageIndex: Int,
        page: WordLayoutEngine.WordLaidOutPage,
        xPt: Float,
        yPt: Float
    ): WordTextSelection? {
        val pos = hitTestPosition(pageIndex, page, xPt, yPt, requireVerticalHit = true) ?: return null
        val block = extractSelectableBlocks(pageIndex, page)
            .firstOrNull { it.blockIndex == pos.blockIndex } ?: return null
        val text = block.layout.text
        if (text.isEmpty()) return null

        val idx = pos.charOffset.coerceIn(0, text.length - 1)
        val anchorIdx = when {
            !text[idx].isWhitespace() -> idx
            idx > 0 && !text[idx - 1].isWhitespace() -> idx - 1
            else -> {
                // Find nearest non-whitespace character in this block
                var best = -1
                var bestDist = Int.MAX_VALUE
                for (i in text.indices) {
                    if (!text[i].isWhitespace() && abs(i - idx) < bestDist) {
                        bestDist = abs(i - idx)
                        best = i
                    }
                }
                if (best < 0) return null
                best
            }
        }

        fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '\'' || c == '’'

        var start = anchorIdx
        var end = anchorIdx + 1
        if (isWordChar(text[anchorIdx])) {
            while (start > 0 && isWordChar(text[start - 1])) start--
            while (end < text.length && isWordChar(text[end])) end++
        }

        return WordTextSelection(
            start = WordTextPosition(pageIndex, block.blockIndex, start),
            end = WordTextPosition(pageIndex, block.blockIndex, end)
        )
    }

    /**
     * Selects all selectable text across the laid-out document.
     */
    fun selectAll(pages: List<WordLayoutEngine.WordLaidOutPage>): WordTextSelection? {
        var firstPos: WordTextPosition? = null
        var lastPos: WordTextPosition? = null
        pages.forEachIndexed { pIdx, page ->
            extractSelectableBlocks(pIdx, page).forEach { block ->
                val len = block.layout.text.length
                if (len > 0) {
                    if (firstPos == null) {
                        firstPos = WordTextPosition(pIdx, block.blockIndex, 0)
                    }
                    lastPos = WordTextPosition(pIdx, block.blockIndex, len)
                }
            }
        }
        val s = firstPos ?: return null
        val e = lastPos ?: return null
        if (s >= e) return null
        return WordTextSelection(start = s, end = e)
    }

    /**
     * Computes exact highlight rectangles and handle anchor points on [pageIndex] using [StaticLayout] metrics.
     */
    fun computePageOverlay(
        pageIndex: Int,
        page: WordLayoutEngine.WordLaidOutPage,
        selection: WordTextSelection
    ): PageSelectionOverlay {
        val norm = selection.normalized()
        if (norm.isEmpty || pageIndex < norm.start.pageIndex || pageIndex > norm.end.pageIndex) {
            return PageSelectionOverlay(emptyList(), null, null)
        }

        val rects = mutableListOf<SelectionRectPt>()
        var startHandle: SelectionHandlePt? = null
        var endHandle: SelectionHandlePt? = null

        val blocks = extractSelectableBlocks(pageIndex, page)
        blocks.forEach { block ->
            val posStart = WordTextPosition(pageIndex, block.blockIndex, 0)
            val textLen = block.layout.text.length
            val posEnd = WordTextPosition(pageIndex, block.blockIndex, textLen)
            if (posEnd < norm.start || posStart > norm.end || textLen == 0) return@forEach

            val selStart = if (norm.start.pageIndex == pageIndex && norm.start.blockIndex == block.blockIndex) {
                norm.start.charOffset.coerceIn(0, textLen)
            } else {
                0
            }
            val selEnd = if (norm.end.pageIndex == pageIndex && norm.end.blockIndex == block.blockIndex) {
                norm.end.charOffset.coerceIn(0, textLen)
            } else {
                textLen
            }

            val layout = block.layout
            if (norm.start.pageIndex == pageIndex && norm.start.blockIndex == block.blockIndex) {
                val sOff = selStart.coerceIn(0, textLen)
                val sLine = layout.getLineForOffset(sOff.coerceAtMost(max(0, textLen - 1)))
                val sx = block.originXPt + layout.getPrimaryHorizontal(sOff)
                startHandle = SelectionHandlePt(
                    xPt = sx,
                    topYPt = block.originYPt + layout.getLineTop(sLine).toFloat(),
                    bottomYPt = block.originYPt + layout.getLineBottom(sLine).toFloat()
                )
            }
            if (norm.end.pageIndex == pageIndex && norm.end.blockIndex == block.blockIndex) {
                val eOff = selEnd.coerceIn(0, textLen)
                val eLine = layout.getLineForOffset((eOff - 1).coerceIn(0, max(0, textLen - 1)))
                val lineEnd = layout.getLineEnd(eLine)
                val ex = block.originXPt + if (eOff >= lineEnd) {
                    layout.getLineRight(eLine)
                } else {
                    layout.getPrimaryHorizontal(eOff)
                }
                endHandle = SelectionHandlePt(
                    xPt = ex,
                    topYPt = block.originYPt + layout.getLineTop(eLine).toFloat(),
                    bottomYPt = block.originYPt + layout.getLineBottom(eLine).toFloat()
                )
            }

            if (selStart >= selEnd) return@forEach

            val firstLine = layout.getLineForOffset(selStart)
            val lastLine = layout.getLineForOffset((selEnd - 1).coerceAtLeast(selStart))
            for (line in firstLine..lastLine) {
                val lineStart = layout.getLineStart(line)
                val lineEnd = layout.getLineEnd(line)
                val segStart = max(selStart, lineStart)
                val segEnd = min(selEnd, lineEnd)
                if (segStart >= segEnd) continue

                val x1 = if (segStart <= lineStart) layout.getLineLeft(line) else layout.getPrimaryHorizontal(segStart)
                val x2 = if (segEnd >= lineEnd) layout.getLineRight(line) else layout.getPrimaryHorizontal(segEnd)
                val left = min(x1, x2)
                val right = max(x1, x2).coerceAtLeast(left + 2f)
                val top = layout.getLineTop(line).toFloat()
                val bottom = layout.getLineBottom(line).toFloat()

                rects.add(
                    SelectionRectPt(
                        left = block.originXPt + left,
                        top = block.originYPt + top,
                        right = block.originXPt + right,
                        bottom = block.originYPt + bottom
                    )
                )
            }
        }

        return PageSelectionOverlay(
            highlightRects = rects,
            startHandle = startHandle,
            endHandle = endHandle
        )
    }

    /**
     * Extracts selected text across paragraphs and pages, preserving paragraph breaks.
     */
    fun extractSelectedText(
        pages: List<WordLayoutEngine.WordLaidOutPage>,
        selection: WordTextSelection
    ): String {
        val norm = selection.normalized()
        if (norm.isEmpty || pages.isEmpty()) return ""

        val result = StringBuilder()
        var prevParagraphId: Long = -1L
        var hasContent = false
        val startP = norm.start.pageIndex.coerceIn(0, pages.lastIndex)
        val endP = norm.end.pageIndex.coerceIn(startP, pages.lastIndex)

        for (pIdx in startP..endP) {
            val blocks = extractSelectableBlocks(pIdx, pages[pIdx])
            blocks.forEach { block ->
                val text = block.layout.text.toString()
                if (text.isEmpty()) return@forEach
                val posStart = WordTextPosition(pIdx, block.blockIndex, 0)
                val posEnd = WordTextPosition(pIdx, block.blockIndex, text.length)
                if (posEnd < norm.start || posStart > norm.end) return@forEach

                val segStart = if (norm.start.pageIndex == pIdx && norm.start.blockIndex == block.blockIndex) {
                    norm.start.charOffset.coerceIn(0, text.length)
                } else {
                    0
                }
                val segEnd = if (norm.end.pageIndex == pIdx && norm.end.blockIndex == block.blockIndex) {
                    norm.end.charOffset.coerceIn(0, text.length)
                } else {
                    text.length
                }
                if (segStart < segEnd) {
                    val slice = text.substring(segStart, segEnd).trimEnd('\r', '\n')
                    if (slice.isNotEmpty()) {
                        val sameLogicalParagraph = hasContent &&
                            block.logicalParagraphId != -1L &&
                            block.logicalParagraphId == prevParagraphId
                        if (hasContent) {
                            if (sameLogicalParagraph) {
                                val prevEndsSpace = result.isNotEmpty() && result.last().isWhitespace()
                                val nextStartsSpace = slice.first().isWhitespace()
                                if (!prevEndsSpace && !nextStartsSpace) {
                                    result.append(' ')
                                }
                            } else {
                                result.append("\n\n")
                            }
                        }
                        result.append(slice)
                        prevParagraphId = block.logicalParagraphId
                        hasContent = true
                    }
                }
            }
        }
        return result.toString()
    }
}
