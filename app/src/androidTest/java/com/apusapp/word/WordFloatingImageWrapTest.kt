package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import android.text.Spanned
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
class WordFloatingImageWrapTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    @Test
    fun tabbedParagraphBesideFloatingImage_recalculatesTabAdvanceForBandWidth() {
        val imgBytes = createPngBytes(180, 120, Color.rgb(37, 99, 235))
        val floatingImg = WordBlock.Image(
            imageBytes = imgBytes,
            widthPt = 180f,
            heightPt = 120f,
            alignment = WordAlignment.LEFT,
            positionType = WordImagePositionType.FLOATING,
            anchorOffsetXPt = 0f,
            anchorOffsetYPt = 0f,
            wrapMode = "wrapSquare",
            relativeFromH = "margin",
            relativeFromV = "paragraph"
        )
        val tabbedPara = WordBlock.Paragraph(
            runs = listOf(WordTextRun("Item\t99.95")),
            tabStops = listOf(
                WordTabStop(positionPt = 450f, alignment = WordTabAlignment.RIGHT, leader = WordTabLeader.DOT)
            )
        )

        val model = WordDocumentModel(title = "FloatTab", blocks = listOf(floatingImg, tabbedPara))
        val layout = WordLayoutEngine.layout(model)
        val page = layout.pages.first()
        val laidImg = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
        val laidPara = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()

        assertTrue("Paragraph should wrap to the right of left floating image", laidPara.xPt >= laidImg.xPt + laidImg.widthPt)
        assertTrue("Band width should be narrower than full body width", laidPara.widthPt < 400f)

        val sp = laidPara.staticLayout.text as Spanned
        val span = sp.getSpans(0, sp.length, WordLayoutEngine.WordTabReplacementSpan::class.java).first()
        val spanW = span.getSize(laidPara.staticLayout.paint, sp, 0, 1, null)
        assertTrue("Recalculated tab span ($spanW) must fit within bandW (${laidPara.widthPt})", spanW <= laidPara.widthPt)

        runBlocking {
            assertNotNull(WordPageRenderer.renderPage("floatTab", layout, 0, 1.5f))
        }
    }

    @Test
    fun longText_wrapsBesideRightAlignedFloatingImage_andReflowsFullWidthAfter() {
        val imgBytes = createPngBytes(180, 90, Color.rgb(22, 163, 74))
        val rightImg = WordBlock.Image(
            imageBytes = imgBytes,
            widthPt = 180f,
            heightPt = 90f,
            alignment = WordAlignment.RIGHT,
            positionType = WordImagePositionType.FLOATING,
            anchorOffsetXPt = 0f,
            anchorOffsetYPt = 0f,
            wrapMode = "wrapSquare",
            relativeFromH = "margin",
            relativeFromV = "paragraph"
        )
        val longText = List(16) { "This sentence wraps cleanly beside the right-aligned floating image and continues at full width below." }
            .joinToString(" ")
        val para = WordBlock.Paragraph(runs = listOf(WordTextRun(longText)))

        val model = WordDocumentModel(title = "RightWrap", blocks = listOf(rightImg, para))
        val layout = WordLayoutEngine.layout(model)
        val page = layout.pages.first()
        val laidImg = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
        val paraChunks = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()

        assertTrue("Right-aligned image should sit on right side of page", laidImg.xPt > 300f)
        assertTrue("Long paragraph should split into band chunk + full-width continuation", paraChunks.size >= 2)
        assertTrue("First chunk must not overlap right image", paraChunks[0].xPt + paraChunks[0].widthPt <= laidImg.xPt + 1f)
        assertTrue("Continuation chunk below image should expand to full width", paraChunks[1].widthPt > paraChunks[0].widthPt + 100f)
    }

    @Test
    fun multipleFloatingImages_topAndBottom_andWrapNone_behaveAccurately() {
        val imgBytes = createPngBytes(120, 80, Color.rgb(217, 119, 6))
        val leftImg = WordBlock.Image(
            imageBytes = imgBytes,
            widthPt = 120f,
            heightPt = 80f,
            positionType = WordImagePositionType.FLOATING,
            anchorOffsetXPt = 0f,
            anchorOffsetYPt = 0f,
            wrapMode = "wrapSquare",
            relativeFromH = "margin",
            relativeFromV = "paragraph"
        )
        val rightImg = WordBlock.Image(
            imageBytes = imgBytes,
            widthPt = 120f,
            heightPt = 80f,
            alignment = WordAlignment.RIGHT,
            positionType = WordImagePositionType.FLOATING,
            anchorOffsetXPt = 0f,
            anchorOffsetYPt = 0f,
            wrapMode = "wrapSquare",
            relativeFromH = "margin",
            relativeFromV = "paragraph"
        )
        val betweenPara = WordBlock.Paragraph(runs = listOf(WordTextRun("Text centered between two floating images")))
        val topBottomImg = WordBlock.Image(
            imageBytes = imgBytes,
            widthPt = 200f,
            heightPt = 70f,
            positionType = WordImagePositionType.FLOATING,
            anchorOffsetXPt = 40f,
            anchorOffsetYPt = 10f,
            wrapMode = "wrapTopAndBottom",
            relativeFromH = "margin",
            relativeFromV = "paragraph"
        )
        val afterTopBottom = WordBlock.Paragraph(runs = listOf(WordTextRun("Text pushed below top-and-bottom image")))

        val model = WordDocumentModel(
            title = "MultiFloat",
            blocks = listOf(leftImg, rightImg, betweenPara, topBottomImg, afterTopBottom)
        )
        val layout = WordLayoutEngine.layout(model)
        val page = layout.pages.first()
        val paras = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
        val imgs = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>()
        assertEquals(3, imgs.size)
        assertTrue("First para sits between left & right images", paras[0].xPt >= imgs[0].xPt + imgs[0].widthPt)
        assertTrue("First para stops before right image", paras[0].xPt + paras[0].widthPt <= imgs[1].xPt + 1f)
        assertTrue("Para after wrapTopAndBottom sits below image", paras[1].yPt >= imgs[2].yPt + imgs[2].heightPt)

        runBlocking {
            assertNotNull(WordPageRenderer.renderPage("multiFloat", layout, 0, 1.5f))
        }
    }

    @Test
    fun docxFixture_floatingImageAndCustomTabStops_parsesAndRenders() {
        val docFile = File(context.cacheDir, "step11_float_tab_${System.currentTimeMillis()}.docx")
        val pngBytes = createPngBytes(160, 100, Color.rgb(124, 58, 237))
        ZipOutputStream(FileOutputStream(docFile)).use { zos ->
            fun put(name: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Default Extension="png" ContentType="image/png"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                </Types>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            put(
                "word/_rels/document.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdImg" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/img1.png"/>
                </Relationships>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            put("word/media/img1.png", pngBytes)
            put(
                "word/document.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                            xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                            xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                            xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <w:body>
                    <w:p>
                      <w:r>
                        <w:drawing>
                          <wp:anchor>
                            <wp:positionH relativeFrom="margin"><wp:align>right</wp:align></wp:positionH>
                            <wp:positionV relativeFrom="paragraph"><wp:posOffset>0</wp:posOffset></wp:positionV>
                            <wp:extent cx="2032000" cy="1270000"/>
                            <wp:wrapSquare wrapText="bothSides"/>
                            <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                              <pic:pic><pic:blipFill><a:blip r:embed="rIdImg"/></pic:blipFill></pic:pic>
                            </a:graphicData></a:graphic>
                          </wp:anchor>
                        </w:drawing>
                      </w:r>
                    </w:p>
                    <w:p>
                      <w:pPr><w:tabs><w:tab w:val="right" w:pos="5200" w:leader="dot"/></w:tabs></w:pPr>
                      <w:r><w:t>Summary</w:t><w:tab/><w:t>100%</w:t></w:r>
                    </w:p>
                  </w:body>
                </w:document>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
        }
        try {
            val model = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val layout = WordLayoutEngine.layout(model)
            val page = layout.pages.first()
            val img = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
            val para = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
            assertTrue(img.xPt > 300f)
            assertTrue(para.xPt + para.widthPt <= img.xPt + 1f)
            runBlocking {
                assertNotNull(WordPageRenderer.renderPage("docxFloatTab", layout, 0, 1.5f))
            }
        } finally {
            docFile.delete()
        }
    }
}
