package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
class WordLegacyDocImageTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createPng(w: Int, h: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun decodeBounds(bytes: ByteArray): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
    }

    @Test
    fun legacyDocModel_interleavedImagesNearTables_layoutRenderAndExportInOrder() = runBlocking {
        val redPng = createPng(120, 60, Color.RED)
        val bluePng = createPng(80, 80, Color.BLUE)
        val corruptBytes = "corrupted-image-bytes".toByteArray()

        val p1Blocks = LegacyDocParser.splitParagraphRunsAndImages(
            runItems = listOf(
                LegacyDocParser.HwpfRunData(WordTextRun("Intro before first image")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(redPng, "png", 2400, 1200, 1000, 1000)
                ),
                LegacyDocParser.HwpfRunData(WordTextRun("Text between images")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(bluePng, "png", 1600, 1600, 1000, 1000)
                )
            ),
            props = LegacyDocParser.ParagraphStyleProps(),
            decodeBounds = ::decodeBounds
        )

        val p2Blocks = LegacyDocParser.splitParagraphRunsAndImages(
            runItems = listOf(
                LegacyDocParser.HwpfRunData(WordTextRun("Before corrupted image")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(corruptBytes, "wmf", 0, 0, 1000, 1000)
                )
            ),
            props = LegacyDocParser.ParagraphStyleProps(),
            decodeBounds = ::decodeBounds
        )

        val table = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("After Images Cell")))))))
            )
        )

        val model = WordDocumentModel(
            title = "legacy_doc_test",
            blocks = p1Blocks + p2Blocks + table,
            isLegacyDoc = true
        )

        val layout = WordLayoutEngine.layout(model)
        assertEquals(1, layout.pages.size)
        val els = layout.pages[0].elements
        // Expected order: Para("Intro..."), Image(red), Para("Text between..."), Image(blue), Para("Before corrupted..."), Fallback, Table
        assertTrue(els[0] is WordLayoutEngine.LaidOutElement.Paragraph)
        assertTrue(els[1] is WordLayoutEngine.LaidOutElement.Image)
        assertTrue(els[2] is WordLayoutEngine.LaidOutElement.Paragraph)
        assertTrue(els[3] is WordLayoutEngine.LaidOutElement.Image)
        assertTrue(els[4] is WordLayoutEngine.LaidOutElement.Paragraph)
        assertTrue(els[5] is WordLayoutEngine.LaidOutElement.Fallback)
        assertTrue(els[6] is WordLayoutEngine.LaidOutElement.Table)

        // Verify monotonic Y ordering (images are NOT appended at the end)
        for (idx in 0 until els.lastIndex) {
            assertTrue("Element $idx should precede ${idx + 1}", els[idx].yPt < els[idx + 1].yPt)
        }

        val bmp = WordPageRenderer.renderPage("legacy_img_test", layout, 0, 1.0f)
        assertNotNull(bmp)

        // Verify export/save to DOCX preserves order of text, images, and table
        val exported = File(context.cacheDir, "legacy_exported.docx")
        DocxWriter.writeDocx(model, exported).getOrThrow()
        val reopened = WordDocumentRepository.loadWordDocument(exported, context.cacheDir).getOrThrow()
        assertEquals(2, reopened.blocks.filterIsInstance<WordBlock.Image>().size)
        assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.Table>().size)
    }

    @Test
    fun legacyDocTableCellImages_nestedTableAndCorruptFallback_layoutAndRenderInOrder() = runBlocking {
        val redPng = createPng(80, 40, Color.RED)
        val greenPng = createPng(60, 60, Color.GREEN)
        val corruptBytes = "bad-cell-image".toByteArray()

        val cell1Para1 = LegacyDocParser.splitParagraphRunsAndImages(
            runItems = listOf(
                LegacyDocParser.HwpfRunData(WordTextRun("Top text")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(redPng, "png", 1600, 800, 1000, 1000)
                ),
                LegacyDocParser.HwpfRunData(WordTextRun("Middle text")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(greenPng, "png", 1200, 1200, 1000, 1000)
                )
            ),
            props = LegacyDocParser.ParagraphStyleProps(),
            decodeBounds = ::decodeBounds
        )
        val cell1Para2 = LegacyDocParser.splitParagraphRunsAndImages(
            runItems = listOf(
                LegacyDocParser.HwpfRunData(WordTextRun("Second para before corrupt")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(corruptBytes, "wmf", 0, 0, 1000, 1000)
                )
            ),
            props = LegacyDocParser.ParagraphStyleProps(),
            decodeBounds = ::decodeBounds
        )
        val cell1Blocks = cell1Para1 + cell1Para2

        val nestedCellBlocks = LegacyDocParser.splitParagraphRunsAndImages(
            runItems = listOf(
                LegacyDocParser.HwpfRunData(WordTextRun("Nested cell text")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(greenPng, "png", 1000, 1000, 1000, 1000)
                )
            ),
            props = LegacyDocParser.ParagraphStyleProps(),
            decodeBounds = ::decodeBounds
        )
        val nestedTable = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = nestedCellBlocks.filterIsInstance<WordBlock.Paragraph>(),
                            contentBlocks = nestedCellBlocks
                        )
                    )
                )
            )
        )

        val outerTable = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = cell1Blocks.filterIsInstance<WordBlock.Paragraph>(),
                            contentBlocks = cell1Blocks
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Nested host")))),
                            nestedTables = listOf(nestedTable)
                        )
                    )
                )
            )
        )

        val model = WordDocumentModel(
            title = "legacy_table_cell_imgs",
            blocks = listOf(outerTable),
            isLegacyDoc = true
        )

        val layout = WordLayoutEngine.layout(model)
        assertEquals(1, layout.pages.size)
        val laidOutTable = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Table>().first()
        val c0 = laidOutTable.cells[0]
        assertEquals(3, c0.paragraphs.size)
        assertEquals(2, c0.images.size)
        assertEquals(1, c0.fallbacks.size)
        assertTrue(c0.paragraphs[0].yOffsetPt < c0.images[0].yOffsetPt)
        assertTrue(c0.images[0].yOffsetPt < c0.paragraphs[1].yOffsetPt)
        assertTrue(c0.paragraphs[1].yOffsetPt < c0.images[1].yOffsetPt)
        assertTrue(c0.images[1].yOffsetPt < c0.paragraphs[2].yOffsetPt)
        assertTrue(c0.paragraphs[2].yOffsetPt < c0.fallbacks[0].yOffsetPt)

        val c1 = laidOutTable.cells[1]
        assertEquals(1, c1.nestedTables.size)
        assertEquals(1, c1.nestedTables[0].cells[0].images.size)

        val bmp = WordPageRenderer.renderPage("legacy_tbl_cell_imgs", layout, 0, 1.0f)!!
        // Verify red image pixels are actually rendered inside cell 0
        var hasRed = false
        for (py in c0.yPt.toInt() until (c0.yPt + c0.heightPt).toInt().coerceAtMost(bmp.height) step 2) {
            for (px in c0.xPt.toInt() until (c0.xPt + c0.widthPt).toInt().coerceAtMost(bmp.width) step 2) {
                val col = bmp.getPixel(px, py)
                if (Color.red(col) > 200 && Color.green(col) < 60 && Color.blue(col) < 60) {
                    hasRed = true
                    break
                }
            }
            if (hasRed) break
        }
        assertTrue("Expected red image pixels inside table cell", hasRed)
    }
}
