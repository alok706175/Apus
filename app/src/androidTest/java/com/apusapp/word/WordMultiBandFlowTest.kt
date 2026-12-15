package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordMultiBandFlowTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun buildSyntheticDocx(documentXml: String, imageBytes: ByteArray): File {
        val file = File(context.cacheDir, "step14_test_${System.nanoTime()}.docx")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            fun addEntry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            addEntry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Default Extension="png" ContentType="image/png"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                </Types>""".trimIndent().toByteArray()
            )
            addEntry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""".trimIndent().toByteArray()
            )
            addEntry(
                "word/_rels/document.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
                </Relationships>""".trimIndent().toByteArray()
            )
            addEntry("word/media/image1.png", imageBytes)
            addEntry("word/document.xml", documentXml.toByteArray())
        }
        return file
    }

    @Test
    fun multiBandParagraph_preservesIdentityCharOffsetsSelectionCopyAndSearch() {
        val imgBytes = createPngBytes(220, 160, Color.rgb(59, 130, 246))
        val cx = 220 * 12700L
        val cy = 160 * 12700L
        val offsetX = 72 * 12700L
        val firstParaText = "Alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigma tau upsilon."
        val secondParaText = "Second paragraph after multi-band flow."
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                    xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                    xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                    xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
          <w:body>
            <w:p><w:r><w:drawing>
              <wp:anchor distT="0" distB="0" distL="0" distR="0" relativeHeight="1" behindDoc="0" locked="0" layoutInCell="1" allowOverlap="1">
                <wp:simplePos x="0" y="0"/>
                <wp:positionH relativeFrom="margin"><wp:posOffset>$offsetX</wp:posOffset></wp:positionH>
                <wp:positionV relativeFrom="paragraph"><wp:posOffset>0</wp:posOffset></wp:positionV>
                <wp:extent cx="$cx" cy="$cy"/>
                <wp:wrapThrough wrapText="bothSides">
                  <wp:wrapPolygon edited="0">
                    <wp:start x="0" y="0"/>
                    <wp:lineTo x="4000" y="0"/>
                    <wp:lineTo x="4000" y="16000"/>
                    <wp:lineTo x="17600" y="16000"/>
                    <wp:lineTo x="17600" y="0"/>
                    <wp:lineTo x="21600" y="0"/>
                    <wp:lineTo x="21600" y="21600"/>
                    <wp:lineTo x="0" y="21600"/>
                    <wp:lineTo x="0" y="0"/>
                  </wp:wrapPolygon>
                </wp:wrapThrough>
                <wp:docPr id="1" name="UShapeThrough"/>
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic>
                </a:graphicData></a:graphic>
              </wp:anchor>
            </w:drawing></w:r></w:p>
            <w:p><w:r><w:t>$firstParaText</w:t></w:r></w:p>
            <w:p><w:r><w:t>$secondParaText</w:t></w:r></w:p>
          </w:body>
        </w:document>""".trimIndent()

        val docx = buildSyntheticDocx(xml, imgBytes)
        try {
            val model = DocxParser.parse(docx).getOrThrow()
            val layout = WordLayoutEngine.layout(model)
            val page = layout.pages.first()
            val laidParas = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()

            val firstBlockId = model.blocks.filterIsInstance<WordBlock.Paragraph>().first().id
            val chunksOfFirst = laidParas.filter { it.block.id == firstBlockId }
            assertTrue("Expected first paragraph to split across multiple visual chunks", chunksOfFirst.size >= 3)

            // Verify contiguous, non-overlapping sourceCharStart/sourceCharEnd covering full text
            var expectedStart = 0
            chunksOfFirst.forEach { chunk ->
                assertEquals(expectedStart, chunk.sourceCharStart)
                assertTrue(chunk.sourceCharEnd > chunk.sourceCharStart)
                expectedStart = chunk.sourceCharEnd
            }
            assertEquals(firstParaText.length, expectedStart)

            // Verify Select All + Copy joins chunks of first paragraph continuously, and separates second paragraph with \n\n
            val selectAll = WordTextSelectionHelper.selectAll(layout.pages)!!
            val copied = WordTextSelectionHelper.extractSelectedText(layout.pages, selectAll)
            val parts = copied.split("\n\n")
            assertEquals("Expected exactly 2 logical paragraphs in copied text, got: $copied", 2, parts.size)
            assertEquals(firstParaText, parts[0])
            assertEquals(secondParaText, parts[1])

            // Verify hit-testing & selection overlay across chunks
            val firstChunk = chunksOfFirst[0]
            val thirdChunk = chunksOfFirst[2]
            val p1 = WordTextSelectionHelper.hitTestPosition(0, page, firstChunk.xPt + 2f, firstChunk.yPt + 4f)!!
            val p2 = WordTextSelectionHelper.hitTestPosition(0, page, thirdChunk.xPt + 12f, thirdChunk.yPt + 4f)!!
            val overlay = WordTextSelectionHelper.computePageOverlay(0, page, WordTextSelection(p1, p2))
            assertTrue(overlay.highlightRects.isNotEmpty())

            // Verify search highlight rendering on multi-band chunks
            runBlocking {
                assertNotNull(WordPageRenderer.renderPage("step14_search", layout, 0, 1.5f, searchQuery = "delta"))
            }
        } finally {
            docx.delete()
        }
    }

    @Test
    fun narrowValidBand_acceptsShortWord_andSkipsMidWordBreak() {
        val imgBytes = createPngBytes(200, 80, Color.rgb(16, 185, 129))
        // Put floating image at offsetX=34pt (narrow 34pt left band, wide right band)
        val floatingImg = WordBlock.Image(
            imageBytes = imgBytes,
            widthPt = 200f,
            heightPt = 80f,
            alignment = WordAlignment.LEFT,
            positionType = WordImagePositionType.FLOATING,
            anchorOffsetXPt = 34f,
            anchorOffsetYPt = 0f,
            wrapMode = "wrapTight",
            wrapDistLeftPt = 0f,
            wrapDistRightPt = 4f,
            relativeFromH = "margin",
            relativeFromV = "paragraph",
            wrapPolygon = listOf(
                WordWrapPolygonPoint(0f, 0f),
                WordWrapPolygonPoint(1f, 0f),
                WordWrapPolygonPoint(1f, 1f),
                WordWrapPolygonPoint(0f, 1f)
            )
        )
        val shortWordPara = WordBlock.Paragraph(
            runs = listOf(WordTextRun("Hi there friend"))
        )
        val model1 = WordDocumentModel(title = "NarrowFit", blocks = listOf(floatingImg, shortWordPara))
        val layout1 = WordLayoutEngine.layout(model1)
        val firstChunk1 = layout1.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        // "Hi " fits cleanly in the 34pt left band!
        assertTrue("Short word 'Hi' should use narrow 34pt left band", firstChunk1.widthPt < 48f)

        val longWordPara = WordBlock.Paragraph(
            runs = listOf(WordTextRun("Supercalifragilisticexpialidocious word"))
        )
        val model2 = WordDocumentModel(title = "NarrowSkip", blocks = listOf(floatingImg, longWordPara))
        val layout2 = WordLayoutEngine.layout(model2)
        val firstChunk2 = layout2.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        // Long word doesn't fit in 34pt without mid-word split -> skips to wide right band!
        assertTrue("Long word should skip narrow 34pt band to wide band", firstChunk2.widthPt > 100f)
    }
}
