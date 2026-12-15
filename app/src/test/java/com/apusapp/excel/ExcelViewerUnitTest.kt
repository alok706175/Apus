package com.apusapp.excel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExcelViewerUnitTest {

    @Test
    fun cellAddressRoundTrip_handlesSingleAndMultiLetterColumns() {
        assertEquals("A1", formatCellAddress(0, 0))
        assertEquals("B25", formatCellAddress(24, 1))
        assertEquals("AA100", formatCellAddress(99, 26))

        assertEquals(0 to 0, parseCellAddress("A1"))
        assertEquals(24 to 1, parseCellAddress("b25"))
        assertEquals(99 to 26, parseCellAddress("AA100"))
    }

    @Test
    fun layoutEngine_filtersHiddenRowsCols_computesMergedSpans_andCullsViewportCols() {
        val cells = HashMap<Long, ExcelCell>()
        for (r in 0 until 20) {
            for (c in 0 until 30) {
                cells[cellKey(r, c)] = ExcelCell(r, c, "R${r}C${c}")
            }
        }
        val sheet = ExcelSheetModel(
            name = "Test",
            rowCount = 20,
            colCount = 30,
            cells = cells,
            mergedRanges = listOf(ExcelMergedRange(firstRow = 1, lastRow = 2, firstCol = 2, lastCol = 4)),
            columnWidthsDp = mapOf(2 to 100f, 3 to 80f, 4 to 120f),
            rowHeightsDp = mapOf(1 to 40f, 2 to 50f),
            freezeRows = 1,
            freezeCols = 1,
            hiddenRows = setOf(5),
            hiddenCols = setOf(3)
        )

        val layout = ExcelLayoutEngine.buildLayout(sheet)
        assertFalse(5 in layout.visibleRows)
        assertFalse(3 in layout.visibleCols)
        assertEquals(19, layout.visibleRows.size)
        assertEquals(29, layout.visibleCols.size)
        assertEquals(1, layout.frozenVisibleRowCount)
        assertEquals(1, layout.frozenVisibleColCount)

        // Merged cell covers col 2 (100dp) + hidden col 3 (skipped) + col 4 (120dp) = 220dp
        val merged = layout.mergedTopLeft[cellKey(1, 2)]!!
        assertEquals(220f, layout.mergedWidthDp(merged), 0.1f)
        assertEquals(90f, layout.mergedHeightDp(merged), 0.1f)
        assertTrue(cellKey(2, 4) in layout.mergedCovered)

        // Viewport culling: only a subset of the 29 columns is returned for a 360dp viewport
        val range = layout.findVisibleScrollableColRange(scrollXDp = 0f, viewportWidthDp = 360f, zoomScale = 1f)
        assertTrue(range.first >= 1)
        assertTrue(range.last < 10)
    }

    @Test
    fun xlsParser_readsRealHssfWorkbookWithStylesMergedFreezeAndIntegrity() {
        val xls = java.io.File.createTempFile("legacy_unit_", ".xls")
        org.apache.poi.hssf.usermodel.HSSFWorkbook().use { wb ->
            val s1 = wb.createSheet("Data")
            val s2 = wb.createSheet("Notes")
            s2.createRow(0).createCell(0).setCellValue("Second sheet")

            val style = wb.createCellStyle().apply {
                fillForegroundColor = org.apache.poi.ss.usermodel.IndexedColors.LIGHT_YELLOW.index
                fillPattern = org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND
                val font = wb.createFont().apply {
                    bold = true
                    italic = true
                    strikeout = true
                }
                setFont(font)
            }
            val r0 = s1.createRow(0)
            val c0 = r0.createCell(0)
            c0.setCellValue("Header")
            c0.setCellStyle(style)

            val r1 = s1.createRow(1)
            r1.createCell(0).setCellValue(10.0)
            r1.createCell(1).setCellFormula("A2*3")

            val r2 = s1.createRow(2)
            r2.zeroHeight = true
            r2.createCell(0).setCellValue("Hidden")

            s1.addMergedRegion(org.apache.poi.ss.util.CellRangeAddress(0, 0, 0, 1))
            s1.createFreezePane(1, 1)

            java.io.FileOutputStream(xls).use { wb.write(it) }
        }

        try {
            val wb = XlsParser.parse(xls).getOrThrow()
            assertEquals("XLS", wb.format)
            assertEquals(2, wb.sheets.size)
            val s1 = wb.sheets[0]
            assertEquals(1, s1.freezeRows)
            assertEquals(1, s1.freezeCols)
            assertTrue(2 in s1.hiddenRows)
            assertEquals(1, s1.mergedRanges.size)
            val a1 = s1.getCell(0, 0)!!
            assertTrue(a1.style.isBold && a1.style.isItalic && a1.style.isStrikethrough)
            assertEquals("=A2*3", s1.getCell(1, 1)?.formula)
        } finally {
            xls.delete()
        }
    }

    @Test
    fun layoutEngine_handles10000RowsQuickly() {
        val cells = HashMap<Long, ExcelCell>(10000)
        for (r in 0 until 10000) {
            cells[cellKey(r, 0)] = ExcelCell(r, 0, "Row $r")
            cells[cellKey(r, 1)] = ExcelCell(r, 1, "${r * 2}")
        }
        val sheet = ExcelSheetModel(name = "Big", rowCount = 10000, colCount = 5, cells = cells)
        val t0 = System.nanoTime()
        val layout = ExcelLayoutEngine.buildLayout(sheet)
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        assertEquals(10000, layout.visibleRows.size)
        assertTrue("10,000-row layout took too long: $ms ms", ms < 1000.0)
    }
}
