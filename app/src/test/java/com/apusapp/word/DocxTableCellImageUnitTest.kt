package com.apusapp.word

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile

class DocxTableCellImageUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val pngA = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
    private val pngB = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 4, 5, 6)

    @Test
    fun writeDocx_tableCellImagesAndNestedTables_serializesDrawingsAndDeduplicatesMedia() = runBlocking {
        val img1 = WordBlock.Image(id = 1L, imageBytes = pngA, extension = "png", widthPt = 100f, heightPt = 50f)
        val img2 = WordBlock.Image(id = 2L, imageBytes = pngB, extension = "png", widthPt = 80f, heightPt = 80f)
        // Identical bytes to pngA -> should deduplicate media & relId
        val imgDup = WordBlock.Image(id = 3L, imageBytes = pngA.copyOf(), extension = "png", widthPt = 60f, heightPt = 30f)

        val cell1Blocks = listOf(
            WordBlock.Paragraph(runs = listOf(WordTextRun("Before "))),
            img1,
            WordBlock.Paragraph(runs = listOf(WordTextRun(" middle "))),
            img2,
            WordBlock.Paragraph(runs = listOf(WordTextRun(" after")))
        )
        val nestedTable = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Nested")))),
                            contentBlocks = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Nested"))), imgDup)
                        )
                    )
                )
            )
        )
        val plainCell = TableCell(
            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Plain cell"))))
        )

        val table = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = cell1Blocks.filterIsInstance<WordBlock.Paragraph>(),
                            contentBlocks = cell1Blocks,
                            nestedTables = listOf(nestedTable),
                            verticalAlignment = WordVerticalAlignment.CENTER
                        ),
                        plainCell
                    )
                )
            )
        )

        val outFile = tempFolder.newFile("table_imgs.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "tbl", blocks = listOf(table)), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val docXml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            val relsXml = zf.getInputStream(zf.getEntry("word/_rels/document.xml.rels")).use { String(it.readBytes(), Charsets.UTF_8) }
            val typesXml = zf.getInputStream(zf.getEntry("[Content_Types].xml")).use { String(it.readBytes(), Charsets.UTF_8) }

            assertTrue(typesXml.contains("Extension=\"png\""))
            // Only 2 unique images (pngA and pngB) should be written
            assertNotNull(zf.getEntry("word/media/image1.png"))
            assertNotNull(zf.getEntry("word/media/image2.png"))
            assertNull(zf.getEntry("word/media/image3.png"))
            assertEquals(1, Regex("rIdImg1").findAll(relsXml).count())
            assertEquals(1, Regex("rIdImg2").findAll(relsXml).count())

            // Verify ordering inside document.xml
            val idxBefore = docXml.indexOf("Before ")
            val idxDraw1 = docXml.indexOf("r:embed=\"rIdImg1\"")
            val idxMiddle = docXml.indexOf(" middle ")
            val idxDraw2 = docXml.indexOf("r:embed=\"rIdImg2\"")
            val idxAfter = docXml.indexOf(" after")
            val idxNested = docXml.indexOf("Nested")
            val idxPlain = docXml.indexOf("Plain cell")

            assertTrue(idxBefore in 0 until idxDraw1)
            assertTrue(idxDraw1 < idxMiddle)
            assertTrue(idxMiddle < idxDraw2)
            assertTrue(idxDraw2 < idxAfter)
            assertTrue(idxAfter < idxNested)
            assertTrue(idxNested < idxPlain)
        }
    }
}
