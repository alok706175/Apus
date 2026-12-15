package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import android.text.Spanned
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordContourWrapDistancesTest {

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
        val file = File(context.cacheDir, "step12_test_${System.nanoTime()}.docx")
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
    fun parseAnchorDistances_distinguishesExplicitZeroFromMissing_andPreservesImageSize() {
        val imgBytes = createPngBytes(120, 120, Color.rgb(37, 99, 235))
        // 12700 EMU = 1 pt -> distL=20pt(254000), distR=36pt(457200), distT=15pt(190500), distB=25pt(317500)
        // Second image has explicit zeros; third has missing dist* attributes.
        val cx = (120 * 12700L)
        val cy = (120 * 12700L)
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                    xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                    xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                    xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
          <w:body>
            <w:p><w:r><w:drawing>
              <wp:anchor distT="190500" distB="317500" distL="254000" distR="457200" relativeHeight="1" behindDoc="0" locked="0" layoutInCell="1" allowOverlap="1">
                <wp:simplePos x="0" y="0"/>
                <wp:positionH relativeFrom="margin"><wp:align>left</wp:align></wp:positionH>
                <wp:positionV relativeFrom="paragraph"><wp:posOffset>0</wp:posOffset></wp:positionV>
                <wp:extent cx="$cx" cy="$cy"/>
                <wp:wrapSquare wrapText="bothSides"/>
                <wp:docPr id="1" name="ImgCustom"/>
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic>
                </a:graphicData></a:graphic>
              </wp:anchor>
            </w:drawing></w:r></w:p>
            <w:p><w:r><w:t>${"Wrapped text beside custom distance floating image. ".repeat(10)}</w:t></w:r></w:p>
            <w:p><w:r><w:drawing>
              <wp:anchor distT="0" distB="0" distL="0" distR="0" relativeHeight="2" behindDoc="0" locked="0" layoutInCell="1" allowOverlap="1">
                <wp:simplePos x="0" y="0"/>
                <wp:positionH relativeFrom="margin"><wp:align>left</wp:align></wp:positionH>
                <wp:positionV relativeFrom="paragraph"><wp:posOffset>0</wp:posOffset></wp:positionV>
                <wp:extent cx="$cx" cy="$cy"/>
                <wp:wrapSquare wrapText="bothSides"/>
                <wp:docPr id="2" name="ImgZero"/>
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic>
                </a:graphicData></a:graphic>
              </wp:anchor>
            </w:drawing></w:r></w:p>
            <w:p><w:r><w:drawing>
              <wp:anchor relativeHeight="3" behindDoc="0" locked="0" layoutInCell="1" allowOverlap="1">
                <wp:simplePos x="0" y="0"/>
                <wp:positionH relativeFrom="margin"><wp:align>left</wp:align></wp:positionH>
                <wp:positionV relativeFrom="paragraph"><wp:posOffset>0</wp:posOffset></wp:positionV>
                <wp:extent cx="$cx" cy="$cy"/>
                <wp:wrapSquare wrapText="bothSides"/>
                <wp:docPr id="3" name="ImgDefault"/>
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic>
                </a:graphicData></a:graphic>
              </wp:anchor>
            </w:drawing></w:r></w:p>
          </w:body>
        </w:document>""".trimIndent()

        val docx = buildSyntheticDocx(xml, imgBytes)
        try {
            val model = DocxParser.parse(docx).getOrThrow()
            val images = model.blocks.filterIsInstance<WordBlock.Image>()
            assertEquals(3, images.size)

            val custom = images[0]
            assertEquals(20f, custom.wrapDistLeftPt!!, 0.1f)
            assertEquals(36f, custom.wrapDistRightPt!!, 0.1f)
            assertEquals(15f, custom.wrapDistTopPt!!, 0.1f)
            assertEquals(25f, custom.wrapDistBottomPt!!, 0.1f)
            assertEquals(120f, custom.widthPt, 0.5f)
            assertEquals(120f, custom.heightPt, 0.5f)

            val zero = images[1]
            assertEquals(0f, zero.wrapDistLeftPt!!, 0.01f)
            assertEquals(0f, zero.wrapDistRightPt!!, 0.01f)
            assertEquals(0f, zero.wrapDistTopPt!!, 0.01f)
            assertEquals(0f, zero.wrapDistBottomPt!!, 0.01f)

            val missing = images[2]
            assertNull(missing.wrapDistLeftPt)
            assertNull(missing.wrapDistRightPt)
            assertNull(missing.wrapDistTopPt)
            assertNull(missing.wrapDistBottomPt)

            val layout = WordLayoutEngine.layout(model)
            val page = layout.pages.first()
            val laidImg0 = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
            val laidPara = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
            // Custom distR = 36pt -> wrapped text starts at least 36pt right of image right edge
            assertTrue(
                "Wrapped text x (${laidPara.xPt}) must respect 36pt distR from image right (${laidImg0.xPt + laidImg0.widthPt})",
                laidPara.xPt >= laidImg0.xPt + laidImg0.widthPt + 35.5f
            )
            // Image size itself is preserved independently
            assertEquals(120f, laidImg0.widthPt, 0.5f)
            assertEquals(120f, laidImg0.heightPt, 0.5f)

            runBlocking {
                assertNotNull(WordPageRenderer.renderPage("step12_dist", layout, 0, 1.5f))
            }
        } finally {
            docx.delete()
        }
    }

    @Test
    fun wrapTightAndWrapThrough_withDiamondPolygon_reflowsLineByLineAndRecalculatesTabs() {
        val imgBytes = createPngBytes(160, 160, Color.rgb(16, 185, 129))
        val cx = (160 * 12700L)
        val cy = (160 * 12700L)
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                    xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                    xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                    xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
          <w:body>
            <w:p><w:r><w:drawing>
              <wp:anchor distT="0" distB="0" distL="0" distR="101600" relativeHeight="1" behindDoc="0" locked="0" layoutInCell="1" allowOverlap="1">
                <wp:simplePos x="0" y="0"/>
                <wp:positionH relativeFrom="margin"><wp:align>left</wp:align></wp:positionH>
                <wp:positionV relativeFrom="paragraph"><wp:posOffset>0</wp:posOffset></wp:positionV>
                <wp:extent cx="$cx" cy="$cy"/>
                <wp:wrapTight wrapText="bothSides">
                  <wp:wrapPolygon edited="0">
                    <wp:start x="10800" y="0"/>
                    <wp:lineTo x="21600" y="10800"/>
                    <wp:lineTo x="10800" y="21600"/>
                    <wp:lineTo x="0" y="10800"/>
                    <wp:lineTo x="10800" y="0"/>
                  </wp:wrapPolygon>
                </wp:wrapTight>
                <wp:docPr id="1" name="DiamondTight"/>
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic>
                </a:graphicData></a:graphic>
              </wp:anchor>
            </w:drawing></w:r></w:p>
            <w:p>
              <w:pPr><w:tabs><w:tab w:val="right" w:pos="9000" w:leader="dot"/></w:tabs></w:pPr>
              <w:r><w:t>Item&#9;12.50</w:t></w:r>
            </w:p>
            <w:p><w:r><w:t>${"Contour wrapping follows the diamond shape line by line so top lines start closer to the left than middle lines. ".repeat(6)}</w:t></w:r></w:p>
          </w:body>
        </w:document>""".trimIndent()

        val docx = buildSyntheticDocx(xml, imgBytes)
        try {
            val model = DocxParser.parse(docx).getOrThrow()
            val img = model.blocks.filterIsInstance<WordBlock.Image>().first()
            assertEquals("wrapTight", img.wrapMode)
            assertEquals(8f, img.wrapDistRightPt!!, 0.1f)
            assertTrue("Diamond polygon should be parsed", img.wrapPolygon.size >= 4)

            val layout = WordLayoutEngine.layout(model)
            val page = layout.pages.first()
            val laidParas = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
            assertTrue("Should produce multiple contour-wrapped line elements", laidParas.size >= 3)

            // First paragraph has a tab stop beside the top of the diamond; tab span must fit its band width
            val tabPara = laidParas.first()
            val sp = tabPara.staticLayout.text as Spanned
            val span = sp.getSpans(0, sp.length, WordLayoutEngine.WordTabReplacementSpan::class.java).firstOrNull()
            assertNotNull("Tab span should be present", span)
            val spanW = span!!.getSize(tabPara.staticLayout.paint, sp, 0, 1, null)
            assertTrue("Tab span ($spanW) must fit band width (${tabPara.widthPt})", spanW <= tabPara.widthPt)

            // Contour lines should have varying xPt (narrower near middle of diamond than top/bottom)
            val distinctX = laidParas.map { Math.round(it.xPt) }.distinct()
            assertTrue("Expected varying xPt across contour lines, got $distinctX", distinctX.size >= 2)

            runBlocking {
                assertNotNull(WordPageRenderer.renderPage("step12_contour", layout, 0, 1.5f))
            }
        } finally {
            docx.delete()
        }
    }

    @Test
    fun malformedWrapPolygon_fallsBackToRectangularBoundingBox() {
        val imgBytes = createPngBytes(140, 100, Color.rgb(239, 68, 68))
        val cx = (140 * 12700L)
        val cy = (100 * 12700L)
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
                <wp:positionH relativeFrom="margin"><wp:align>left</wp:align></wp:positionH>
                <wp:positionV relativeFrom="paragraph"><wp:posOffset>0</wp:posOffset></wp:positionV>
                <wp:extent cx="$cx" cy="$cy"/>
                <wp:wrapThrough wrapText="bothSides">
                  <wp:wrapPolygon edited="0">
                    <wp:start x="0" y="0"/>
                    <wp:lineTo x="21600" y="0"/>
                  </wp:wrapPolygon>
                </wp:wrapThrough>
                <wp:docPr id="1" name="MalformedPoly"/>
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic>
                </a:graphicData></a:graphic>
              </wp:anchor>
            </w:drawing></w:r></w:p>
            <w:p><w:r><w:t>${"Fallback rectangular wrapping text beside malformed polygon. ".repeat(8)}</w:t></w:r></w:p>
          </w:body>
        </w:document>""".trimIndent()

        val docx = buildSyntheticDocx(xml, imgBytes)
        try {
            val model = DocxParser.parse(docx).getOrThrow()
            val img = model.blocks.filterIsInstance<WordBlock.Image>().first()
            assertTrue("Malformed polygon (<3 pts) should be rejected", img.wrapPolygon.isEmpty())

            val layout = WordLayoutEngine.layout(model)
            val page = layout.pages.first()
            val laidImg = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
            val laidPara = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
            assertTrue("Should fall back to rectangular bounding box", laidPara.xPt >= laidImg.xPt + laidImg.widthPt)
        } finally {
            docx.delete()
        }
    }
}
