package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import android.text.Spanned
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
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
class WordConcavePolygonWrapTest {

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
        val file = File(context.cacheDir, "step13_test_${System.nanoTime()}.docx")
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
                <Relationships xmlns="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
                </Relationships>""".trimIndent().toByteArray()
            )
            addEntry("word/media/image1.png", imageBytes)
            addEntry("word/document.xml", documentXml.toByteArray())
        }
        return file
    }

    @Test
    fun wrapThroughConcaveUShape_placesTextInsideGapAndOnBothSides_andRecalculatesTabs() {
        // Image 220x160 pt at x=100pt (margin + 28pt):
        // Left prong: 0..4000 (0..40pt), Right prong: 17600..21600 (180..220pt), Gap: 40..180pt (140pt wide!)
        val imgBytes = createPngBytes(220, 160, Color.rgb(59, 130, 246))
        val cx = 220 * 12700L
        val cy = 160 * 12700L
        val offsetX = 72 * 12700L // start 72pt from margin so left band is also wide enough (>=72pt)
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
            <w:p>
              <w:pPr><w:tabs><w:tab w:val="right" w:pos="9000" w:leader="dot"/></w:tabs></w:pPr>
              <w:r><w:t>Left&#9;1.00 More words that continue into the concave gap and right side of the U-shaped polygon contour.</w:t></w:r>
            </w:p>
          </w:body>
        </w:document>""".trimIndent()

        val docx = buildSyntheticDocx(xml, imgBytes)
        try {
            val model = DocxParser.parse(docx).getOrThrow()
            val layout = WordLayoutEngine.layout(model)
            val page = layout.pages.first()
            val laidImg = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
            val laidParas = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()

            // At least one paragraph chunk should be placed INSIDE the U-shape gap:
            // xPt > laidImg.xPt and xPt + widthPt < laidImg.xPt + laidImg.widthPt
            val insideGap = laidParas.any { p ->
                p.xPt > laidImg.xPt + 10f && (p.xPt + p.widthPt) < (laidImg.xPt + laidImg.widthPt - 10f)
            }
            assertTrue("Expected wrapThrough to place text inside the concave U-shape gap", insideGap)

            // Tab span in first chunk must fit within its band width
            val firstPara = laidParas.first()
            val sp = firstPara.staticLayout.text as Spanned
            val span = sp.getSpans(0, sp.length, WordLayoutEngine.WordTabReplacementSpan::class.java).firstOrNull()
            assertNotNull(span)
            val spanW = span!!.getSize(firstPara.staticLayout.paint, sp, 0, 1, null)
            assertTrue("Tab span ($spanW) must fit band width (${firstPara.widthPt})", spanW <= firstPara.widthPt)

            runBlocking {
                assertNotNull(WordPageRenderer.renderPage("step13_concave_through", layout, 0, 1.5f))
            }
        } finally {
            docx.delete()
        }
    }

    @Test
    fun wrapTightConcaveUShape_doesNotPlaceTextInsideInteriorGap() {
        val imgBytes = createPngBytes(220, 160, Color.rgb(16, 185, 129))
        val cx = 220 * 12700L
        val cy = 160 * 12700L
        val offsetX = 72 * 12700L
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
                <wp:wrapTight wrapText="bothSides">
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
                </wp:wrapTight>
                <wp:docPr id="1" name="UShapeTight"/>
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic>
                </a:graphicData></a:graphic>
              </wp:anchor>
            </w:drawing></w:r></w:p>
            <w:p><w:r><w:t>${"Text wrapping tightly around the outer perimeter without entering interior U-gap. ".repeat(4)}</w:t></w:r></w:p>
          </w:body>
        </w:document>""".trimIndent()

        val docx = buildSyntheticDocx(xml, imgBytes)
        try {
            val model = DocxParser.parse(docx).getOrThrow()
            val layout = WordLayoutEngine.layout(model)
            val page = layout.pages.first()
            val laidImg = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
            val laidParas = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()

            val insideGap = laidParas.any { p ->
                p.xPt > laidImg.xPt + 10f && (p.xPt + p.widthPt) < (laidImg.xPt + laidImg.widthPt - 10f)
            }
            assertTrue("wrapTight should not place text inside interior U-shape gap", !insideGap)
        } finally {
            docx.delete()
        }
    }
}
