package com.apusapp.excel

/**
 * Computes worksheet geometry (visible rows/columns, cumulative offsets,
 * merged-cell spans, freeze panes, and horizontal viewport column ranges)
 * off the UI thread so large spreadsheets render smoothly.
 */
object ExcelLayoutEngine {

    data class ExcelSheetLayout(
        val sheet: ExcelSheetModel,
        val visibleRows: IntArray,
        val visibleCols: IntArray,
        val rowIndexToVisiblePos: Map<Int, Int>,
        val colIndexToVisiblePos: Map<Int, Int>,
        val colWidthsDp: FloatArray,
        val colStartXDp: FloatArray,
        val rowHeightsDp: FloatArray,
        val rowStartYDp: FloatArray,
        val frozenVisibleRowCount: Int,
        val frozenVisibleColCount: Int,
        val mergedTopLeft: Map<Long, ExcelMergedRange>,
        val mergedCovered: Set<Long>,
        val totalWidthDp: Float,
        val totalHeightDp: Float
    ) {
        fun mergedWidthDp(range: ExcelMergedRange, defaultColWidthDp: Float = 96f): Float {
            var sum = 0f
            for (c in range.firstCol..range.lastCol) {
                val visIdx = colIndexToVisiblePos[c] ?: continue
                sum += colWidthsDp[visIdx]
            }
            return if (sum > 0f) sum else defaultColWidthDp
        }

        fun mergedHeightDp(range: ExcelMergedRange, defaultRowHeightDp: Float = 34f): Float {
            var sum = 0f
            for (r in range.firstRow..range.lastRow) {
                val visIdx = rowIndexToVisiblePos[r] ?: continue
                sum += rowHeightsDp[visIdx]
            }
            return if (sum > 0f) sum else defaultRowHeightDp
        }

        /**
         * Returns the visible column index range (after frozen columns)
         * intersecting the horizontal viewport `scrollXDp .. scrollXDp + viewportWidthDp`.
         */
        fun findVisibleScrollableColRange(
            scrollXDp: Float,
            viewportWidthDp: Float,
            zoomScale: Float
        ): IntRange {
            val startCol = frozenVisibleColCount
            if (startCol >= visibleCols.size) return IntRange.EMPTY
            val unscaledScroll = (scrollXDp / zoomScale.coerceAtLeast(0.25f)).coerceAtLeast(0f)
            val frozenWidth = if (frozenVisibleColCount > 0) colStartXDp[frozenVisibleColCount] else 0f
            val viewLeft = frozenWidth + unscaledScroll
            val viewRight = viewLeft + (viewportWidthDp / zoomScale.coerceAtLeast(0.25f)) + 160f

            // Binary search first visible col whose right edge >= viewLeft
            var lo = startCol
            var hi = visibleCols.lastIndex
            var first = startCol
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val rightEdge = colStartXDp[mid] + colWidthsDp[mid]
                if (rightEdge >= viewLeft) {
                    first = mid
                    hi = mid - 1
                } else {
                    lo = mid + 1
                }
            }

            // Binary search last visible col whose left edge <= viewRight
            lo = first
            hi = visibleCols.lastIndex
            var last = first
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (colStartXDp[mid] <= viewRight) {
                    last = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            return first..last
        }
    }

    fun buildLayout(
        sheet: ExcelSheetModel,
        defaultColWidthDp: Float = 96f,
        defaultRowHeightDp: Float = 34f
    ): ExcelSheetLayout {
        val totalRows = sheet.rowCount.coerceAtLeast(1)
        val totalCols = sheet.colCount.coerceAtLeast(1)

        val visRowsList = ArrayList<Int>(totalRows)
        val rowToVis = HashMap<Int, Int>(totalRows)
        for (r in 0 until totalRows) {
            if (r !in sheet.hiddenRows) {
                rowToVis[r] = visRowsList.size
                visRowsList.add(r)
            }
        }
        if (visRowsList.isEmpty()) {
            rowToVis[0] = 0
            visRowsList.add(0)
        }

        val visColsList = ArrayList<Int>(totalCols)
        val colToVis = HashMap<Int, Int>(totalCols)
        for (c in 0 until totalCols) {
            if (c !in sheet.hiddenCols) {
                colToVis[c] = visColsList.size
                visColsList.add(c)
            }
        }
        if (visColsList.isEmpty()) {
            colToVis[0] = 0
            visColsList.add(0)
        }

        val visRows = visRowsList.toIntArray()
        val visCols = visColsList.toIntArray()

        val colWidths = FloatArray(visCols.size)
        val colStartX = FloatArray(visCols.size + 1)
        var xAcc = 0f
        for (i in visCols.indices) {
            val w = sheet.columnWidthsDp[visCols[i]] ?: defaultColWidthDp
            colWidths[i] = w
            colStartX[i] = xAcc
            xAcc += w
        }
        colStartX[visCols.size] = xAcc

        val rowHeights = FloatArray(visRows.size)
        val rowStartY = FloatArray(visRows.size + 1)
        var yAcc = 0f
        for (i in visRows.indices) {
            val h = sheet.rowHeightsDp[visRows[i]] ?: defaultRowHeightDp
            rowHeights[i] = h
            rowStartY[i] = yAcc
            yAcc += h
        }
        rowStartY[visRows.size] = yAcc

        val frozenRows = visRows.count { it < sheet.freezeRows }.coerceAtMost((visRows.size - 1).coerceAtLeast(0))
        val frozenCols = visCols.count { it < sheet.freezeCols }.coerceAtMost((visCols.size - 1).coerceAtLeast(0))

        val mergedTopLeft = HashMap<Long, ExcelMergedRange>(sheet.mergedRanges.size)
        val mergedCovered = HashSet<Long>(sheet.mergedRanges.size * 2)
        for (m in sheet.mergedRanges) {
            mergedTopLeft[cellKey(m.firstRow, m.firstCol)] = m
            for (r in m.firstRow..m.lastRow) {
                for (c in m.firstCol..m.lastCol) {
                    if (r != m.firstRow || c != m.firstCol) {
                        mergedCovered.add(cellKey(r, c))
                    }
                }
            }
        }

        return ExcelSheetLayout(
            sheet = sheet,
            visibleRows = visRows,
            visibleCols = visCols,
            rowIndexToVisiblePos = rowToVis,
            colIndexToVisiblePos = colToVis,
            colWidthsDp = colWidths,
            colStartXDp = colStartX,
            rowHeightsDp = rowHeights,
            rowStartYDp = rowStartY,
            frozenVisibleRowCount = frozenRows,
            frozenVisibleColCount = frozenCols,
            mergedTopLeft = mergedTopLeft,
            mergedCovered = mergedCovered,
            totalWidthDp = xAcc,
            totalHeightDp = yAcc
        )
    }
}
