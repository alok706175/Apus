package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class DocxTableCellImageTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createPng(w: Int, h: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun exportAndReopenDocx_preservesTableCellImagesNestedTablesAndPlainTables() = runBlocking {
        val redPng = createPng(100, 50, Color.RED)
        val bluePng = createPng(80, 80, Color.BLUE)

        val img1 = WordBlock.Image(id = 11L, imageBytes = redPng, extension = "png", widthPt = 100f, heightPt = 50f)
        val img2 = WordBlock.Image(id = 12L, imageBytes = bluePng, extension = "png", widthPt = 80f, heightPt = 80f)
        val imgNested = WordBlock.Image(id = 13L, imageBytes = redPng, extension = "png", widthPt = 50f, heightPt = 25f)

        val cell1Blocks = listOf(
            WordBlock.Paragraph(runs = listOf(WordTextRun("Cell text 1"))),
            img1,
            WordBlock.Paragraph(runs = listOf(WordTextRun("Cell text 2"))),
            img2
        )
        val nestedTable = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Nested text")))),
                            contentBlocks = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Nested text"))), imgNested)
                        )
                    )
                )
            )
        )
        val tableWithImages = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = cell1Blocks.filterIsInstance<WordBlock.Paragraph>(),
                            contentBlocks = cell1Blocks,
                            nestedTables = listOf(nestedTable)
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Plain sibling cell"))))
                        )
                    )
                )
            )
        )
        val plainTable = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("No images here")))))))
            )
        )

        val model = WordDocumentModel(
            title = "export_tbl_imgs",
            blocks = listOf(tableWithImages, plainTable),
            isLegacyDoc = true
        )

        val outFile = File(context.cacheDir, "exported_tbl_imgs.docx")
        DocxWriter.writeDocx(model, outFile).getOrThrow()

        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val tables = reopened.blocks.filterIsInstance<WordBlock.Table>()
        assertEquals(2, tables.size)

        val reopenedC0 = tables[0].rows[0].cells[0]
        assertEquals(4, reopenedC0.contentBlocks.size)
        assertEquals("Cell text 1", (reopenedC0.contentBlocks[0] as WordBlock.Paragraph).plainText())
        val rImg1 = reopenedC0.contentBlocks[1] as WordBlock.Image
        assertEquals(100f, rImg1.widthPt, 1f)
        assertEquals(50f, rImg1.heightPt, 1f)
        assertEquals("Cell text 2", (reopenedC0.contentBlocks[2] as WordBlock.Paragraph).plainText())
        val rImg2 = reopenedC0.contentBlocks[3] as WordBlock.Image
        assertEquals(80f, rImg2.widthPt, 1f)
        assertEquals(80f, rImg2.heightPt, 1f)

        // Nested table cell image preserved
        assertEquals(1, reopenedC0.nestedTables.size)
        val reopenedNestedCell = reopenedC0.nestedTables[0].rows[0].cells[0]
        assertEquals(2, reopenedNestedCell.contentBlocks.size)
        assertTrue(reopenedNestedCell.contentBlocks[1] is WordBlock.Image)

        // Plain cells without images remain backward-compatible (contentBlocks empty)
        assertTrue(tables[0].rows[0].cells[1].contentBlocks.isEmpty())
        assertTrue(tables[1].rows[0].cells[0].contentBlocks.isEmpty())

        val layout = WordLayoutEngine.layout(reopened)
        val bmp = WordPageRenderer.renderPage("reopened_tbl_imgs", layout, 0, 1.0f)
        assertNotNull(bmp)
    }

    @Test
    fun exportAndReopenDocx_preservesPerCellBordersAndMargins() = runBlocking {
        val borders = WordCellBorders(
            top = WordCellBorder(colorArgb = 0xFFDC2626L, widthPt = 1.5f, style = WordBorderStyle.DOUBLE),
            left = WordCellBorder(colorArgb = 0xFF2563EBL, widthPt = 1.0f, style = WordBorderStyle.DASHED),
            bottom = WordCellBorder(colorArgb = 0xFF16A34AL, widthPt = 2.0f, style = WordBorderStyle.DOTTED),
            right = WordCellBorder(colorArgb = 0xFF000000L, widthPt = 0f, style = WordBorderStyle.NONE)
        )
        val nested = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Nested")))),
                            borders = WordCellBorders(
                                top = WordCellBorder(colorArgb = 0xFF9333EAL, widthPt = 0.75f, style = WordBorderStyle.SINGLE)
                            ),
                            paddingTopPt = 6f,
                            paddingLeftPt = 10f
                        )
                    )
                )
            )
        )
        val tbl = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Styled Cell")))),
                            borders = borders,
                            paddingTopPt = 4f,
                            paddingBottomPt = 8f,
                            paddingLeftPt = 10f,
                            paddingRightPt = 12f,
                            nestedTables = listOf(nested)
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Default Cell"))))
                        )
                    )
                )
            )
        )

        val outFile = File(context.cacheDir, "exported_cell_borders_margins.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "bm_export", blocks = listOf(tbl)), outFile).getOrThrow()

        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val rTbl = reopened.blocks.filterIsInstance<WordBlock.Table>().first()
        val rStyled = rTbl.rows[0].cells[0]
        assertEquals(WordBorderStyle.DOUBLE, rStyled.borders?.top?.style)
        assertEquals(0xFFDC2626L, rStyled.borders?.top?.colorArgb)
        assertEquals(1.5f, rStyled.borders?.top?.widthPt ?: 0f, 0.05f)
        assertEquals(WordBorderStyle.DASHED, rStyled.borders?.left?.style)
        assertEquals(WordBorderStyle.DOTTED, rStyled.borders?.bottom?.style)
        assertEquals(WordBorderStyle.NONE, rStyled.borders?.right?.style)
        assertEquals(4f, rStyled.paddingTopPt ?: 0f, 0.1f)
        assertEquals(8f, rStyled.paddingBottomPt ?: 0f, 0.1f)
        assertEquals(10f, rStyled.paddingLeftPt ?: 0f, 0.1f)
        assertEquals(12f, rStyled.paddingRightPt ?: 0f, 0.1f)

        val rNestedCell = rStyled.nestedTables[0].rows[0].cells[0]
        assertEquals(0xFF9333EAL, rNestedCell.borders?.top?.colorArgb)
        assertEquals(6f, rNestedCell.paddingTopPt ?: 0f, 0.1f)
        assertEquals(10f, rNestedCell.paddingLeftPt ?: 0f, 0.1f)

        val rDefault = rTbl.rows[0].cells[1]
        assertNull(rDefault.borders)
        assertNull(rDefault.paddingTopPt)
        assertNull(rDefault.paddingLeftPt)
    }

    @Test
    fun insideHAndInsideVBorders_exportReopenParseAndRenderBetweenRowsAndCols() = runBlocking {
        val nested = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("N1"))))), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("N2"))))))),
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("N3"))))), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("N4")))))))
            ),
            hasBorders = false,
            insideVBorder = WordCellBorder(colorArgb = 0xFF9333EAL, widthPt = 1.5f, style = WordBorderStyle.SINGLE)
        )
        val tableBoth = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("R1C1"))))), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("R1C2"))))))),
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("R2C1")))), nestedTables = listOf(nested)), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("R2C2")))))))
            ),
            borderColorArgb = 0xFF111827L,
            borderWidthPt = 1.0f,
            hasBorders = true,
            insideHBorder = WordCellBorder(colorArgb = 0xFFDC2626L, widthPt = 2.0f, style = WordBorderStyle.SINGLE),
            insideVBorder = WordCellBorder(colorArgb = 0xFF2563EBL, widthPt = 2.0f, style = WordBorderStyle.SINGLE)
        )
        val tableInsideHOnly = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("H1"))))))),
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("H2")))))))
            ),
            hasBorders = false,
            insideHBorder = WordCellBorder(colorArgb = 0xFF16A34AL, widthPt = 1.5f, style = WordBorderStyle.DASHED)
        )

        val outFile = File(context.cacheDir, "exported_inside_hv.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "inside_hv", blocks = listOf(tableBoth, tableInsideHOnly)), outFile).getOrThrow()

        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val rTables = reopened.blocks.filterIsInstance<WordBlock.Table>()
        assertEquals(2, rTables.size)

        val rBoth = rTables[0]
        assertTrue(rBoth.hasBorders)
        assertEquals(0xFFDC2626L, rBoth.insideHBorder?.colorArgb)
        assertEquals(2.0f, rBoth.insideHBorder?.widthPt ?: 0f, 0.05f)
        assertEquals(0xFF2563EBL, rBoth.insideVBorder?.colorArgb)

        val rNested = rBoth.rows[1].cells[0].nestedTables[0]
        assertFalse(rNested.hasBorders)
        assertEquals(0xFF9333EAL, rNested.insideVBorder?.colorArgb)

        val rHOnly = rTables[1]
        assertFalse(rHOnly.hasBorders)
        assertEquals(WordBorderStyle.DASHED, rHOnly.insideHBorder?.style)
        assertEquals(0xFF16A34AL, rHOnly.insideHBorder?.colorArgb)

        val layout = WordLayoutEngine.layout(reopened)
        val bmp = WordPageRenderer.renderPage("inside_hv_render", layout, 0, 1.0f)!!
        val laidOutTbl = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Table>().first()
        val r1c1 = laidOutTbl.cells[0]
        val r1c2 = laidOutTbl.cells[1]

        // Check red insideH line between row 1 and row 2
        val seamY = (r1c1.yPt + r1c1.heightPt).toInt().coerceIn(0, bmp.height - 1)
        var hasRedH = false
        for (px in (r1c1.xPt.toInt() + 4) until (r1c1.xPt + r1c1.widthPt - 4).toInt().coerceAtMost(bmp.width)) {
            for (py in (seamY - 2).coerceAtLeast(0)..(seamY + 2).coerceAtMost(bmp.height - 1)) {
                val c = bmp.getPixel(px, py)
                if (Color.red(c) > 180 && Color.green(c) < 80 && Color.blue(c) < 80) {
                    hasRedH = true; break
                }
            }
            if (hasRedH) break
        }
        assertTrue("Expected red insideH border between rows", hasRedH)

        // Check blue insideV line between col 1 and col 2
        val seamX = r1c2.xPt.toInt().coerceIn(0, bmp.width - 1)
        var hasBlueV = false
        for (py in (r1c1.yPt.toInt() + 4) until (r1c1.yPt + r1c1.heightPt - 4).toInt().coerceAtMost(bmp.height)) {
            for (px in (seamX - 2).coerceAtLeast(0)..(seamX + 2).coerceAtMost(bmp.width - 1)) {
                val c = bmp.getPixel(px, py)
                if (Color.blue(c) > 180 && Color.red(c) < 80 && Color.green(c) < 120) {
                    hasBlueV = true; break
                }
            }
            if (hasBlueV) break
        }
        assertTrue("Expected blue insideV border between columns", hasBlueV)
    }

    @Test
    fun fourSidedOuterTableBorders_withPerCellOverrideAndNestedTable_exportReopenAndRender() = runBlocking {
        val nested = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Nested")))))))
            ),
            outerBorders = WordCellBorders(
                top = WordCellBorder(colorArgb = 0xFF9333EAL, widthPt = 1.5f, style = WordBorderStyle.SINGLE),
                bottom = WordCellBorder(colorArgb = 0xFF000000L, widthPt = 0f, style = WordBorderStyle.NONE)
            )
        )
        val table = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("TL"))))),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("TR")))),
                            // Per-cell top border overrides table outer top border
                            borders = WordCellBorders(top = WordCellBorder(colorArgb = 0xFF000000L, widthPt = 2.0f, style = WordBorderStyle.SINGLE))
                        )
                    )
                ),
                TableRow(
                    cells = listOf(
                        TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("BL")))), nestedTables = listOf(nested)),
                        TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("BR")))))
                    )
                )
            ),
            outerBorders = WordCellBorders(
                top = WordCellBorder(colorArgb = 0xFFDC2626L, widthPt = 2.0f, style = WordBorderStyle.SINGLE),
                bottom = WordCellBorder(colorArgb = 0xFF16A34AL, widthPt = 2.0f, style = WordBorderStyle.DOUBLE),
                left = WordCellBorder(colorArgb = 0xFF2563EBL, widthPt = 2.0f, style = WordBorderStyle.DASHED),
                right = WordCellBorder(colorArgb = 0xFFF59E0BL, widthPt = 2.0f, style = WordBorderStyle.DOTTED)
            ),
            insideHBorder = WordCellBorder(colorArgb = 0xFF6B7280L, widthPt = 1.0f, style = WordBorderStyle.SINGLE),
            insideVBorder = WordCellBorder(colorArgb = 0xFF6B7280L, widthPt = 1.0f, style = WordBorderStyle.SINGLE)
        )

        val outFile = File(context.cacheDir, "exported_four_outer_borders.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "four_outer", blocks = listOf(table)), outFile).getOrThrow()

        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val rTbl = reopened.blocks.filterIsInstance<WordBlock.Table>().first()

        assertEquals(0xFFDC2626L, rTbl.outerBorders?.top?.colorArgb)
        assertEquals(WordBorderStyle.DOUBLE, rTbl.outerBorders?.bottom?.style)
        assertEquals(0xFF16A34AL, rTbl.outerBorders?.bottom?.colorArgb)
        assertEquals(WordBorderStyle.DASHED, rTbl.outerBorders?.left?.style)
        assertEquals(0xFF2563EBL, rTbl.outerBorders?.left?.colorArgb)
        assertEquals(WordBorderStyle.DOTTED, rTbl.outerBorders?.right?.style)
        assertEquals(0xFFF59E0BL, rTbl.outerBorders?.right?.colorArgb)
        assertEquals(0xFF6B7280L, rTbl.insideHBorder?.colorArgb)
        assertEquals(0xFF6B7280L, rTbl.insideVBorder?.colorArgb)

        // Per-cell override preserved
        assertEquals(0xFF000000L, rTbl.rows[0].cells[1].borders?.top?.colorArgb)

        // Nested table outer borders preserved
        val rNested = rTbl.rows[1].cells[0].nestedTables[0]
        assertEquals(0xFF9333EAL, rNested.outerBorders?.top?.colorArgb)
        assertEquals(WordBorderStyle.NONE, rNested.outerBorders?.bottom?.style)

        val layout = WordLayoutEngine.layout(reopened)
        val bmp = WordPageRenderer.renderPage("four_outer_render", layout, 0, 1.0f)!!
        val laidOutTbl = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Table>().first()
        val tl = laidOutTbl.cells[0]

        // Verify red outer top border above TL cell
        val topY = tl.yPt.toInt().coerceIn(0, bmp.height - 1)
        var hasRedTop = false
        for (px in (tl.xPt.toInt() + 4) until (tl.xPt + tl.widthPt - 4).toInt().coerceAtMost(bmp.width)) {
            for (py in (topY - 2).coerceAtLeast(0)..(topY + 2).coerceAtMost(bmp.height - 1)) {
                val c = bmp.getPixel(px, py)
                if (Color.red(c) > 180 && Color.green(c) < 80 && Color.blue(c) < 80) {
                    hasRedTop = true; break
                }
            }
            if (hasRedTop) break
        }
        assertTrue("Expected red outer top border above TL cell", hasRedTop)
    }
}
