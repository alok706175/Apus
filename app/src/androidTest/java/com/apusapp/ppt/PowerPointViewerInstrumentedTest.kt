package com.apusapp.ppt

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.convert.PptToPdfConverter
import com.apusapp.ui.screens.PptViewerScreen
import kotlinx.coroutines.runBlocking
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class PowerPointViewerInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    }

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun buildSyntheticPptx(slideCount: Int): File {
        val file = File(context.cacheDir, "ppt_inst_${System.nanoTime()}.pptx")
        val imgBytes = createPngBytes(120, 80, Color.rgb(37, 99, 235))
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            fun add(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            val sldIds = StringBuilder()
            val rels = StringBuilder()
            for (i in 1..slideCount) {
                sldIds.append("""<p:sldId id="${255 + i}" r:id="rId$i"/>""")
                rels.append("""<Relationship Id="rId$i" Target="slides/slide$i.xml"/>""")
                add(
                    "ppt/slides/_rels/slide$i.xml.rels",
                    """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdImg" Target="../media/image1.png"/></Relationships>""".toByteArray()
                )
                add(
                    "ppt/slides/slide$i.xml",
                    """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <p:cSld><p:spTree>
                        <p:sp>
                          <p:spPr><a:xfrm><a:off x="609600" y="342900"/><a:ext cx="8000000" cy="1200000"/></a:xfrm><a:prstGeom prst="roundRect"/><a:solidFill><a:srgbClr val="DBEAFE"/></a:solidFill></p:spPr>
                          <p:txBody><a:p><a:r><a:rPr b="1" sz="2200"/><a:t>Slide $i Headline</a:t></a:r></a:p></p:txBody>
                        </p:sp>
                        <p:pic>
                          <p:blipFill><a:blip r:embed="rIdImg"/></p:blipFill>
                          <p:spPr><a:xfrm><a:off x="609600" y="2000000"/><a:ext cx="3000000" cy="2000000"/></a:xfrm></p:spPr>
                        </p:pic>
                      </p:spTree></p:cSld>
                    </p:sld>""".toByteArray()
                )
            }
            add("ppt/media/image1.png", imgBytes)
            add(
                "ppt/presentation.xml",
                """<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:sldSz cx="12192000" cy="6858000"/><p:sldIdLst>$sldIds</p:sldIdLst></p:presentation>""".toByteArray()
            )
            add(
                "ppt/_rels/presentation.xml.rels",
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$rels</Relationships>""".toByteArray()
            )
        }
        return file
    }

    @Test
    fun pptxParser_preservesSlideOrder_themeMasterInheritance_shapes_crops_tables_charts_hiddenAndNotes() = runBlocking {
        val fakePng = createPngBytes(40, 40, Color.rgb(16, 185, 129))
        val file = File(context.cacheDir, "ppt_full_${System.nanoTime()}.pptx")
        val entries = mapOf(
            "docProps/core.xml" to """<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Deck Title</dc:title><dc:creator>APUS Author</dc:creator><dc:subject>Testing</dc:subject></cp:coreProperties>""".toByteArray(),
            "ppt/theme/theme1.xml" to """<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:themeElements><a:clrScheme name="Office"><a:dk1><a:srgbClr val="1E293B"/></a:dk1><a:lt1><a:srgbClr val="FFFFFF"/></a:lt1><a:accent1><a:srgbClr val="2563EB"/></a:accent1></a:clrScheme><a:fontScheme name="Office"><a:majorFont><a:latin typeface="Georgia"/></a:majorFont><a:minorFont><a:latin typeface="Calibri"/></a:minorFont></a:fontScheme></a:themeElements></a:theme>""".toByteArray(),
            "ppt/presentation.xml" to """<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:sldSz cx="12192000" cy="6858000"/><p:sldIdLst><p:sldId id="256" r:id="rIdS2"/><p:sldId id="257" r:id="rIdS1"/></p:sldIdLst></p:presentation>""".toByteArray(),
            "ppt/_rels/presentation.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdS2" Target="slides/slide2.xml"/><Relationship Id="rIdS1" Target="slides/slide1.xml"/></Relationships>""".toByteArray(),
            "ppt/slideMasters/slideMaster1.xml" to """<p:sldMaster xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val="EEF2FF"/></a:solidFill></p:bgPr></p:bg></p:cSld></p:sldMaster>""".toByteArray(),
            "ppt/slideLayouts/_rels/slideLayout1.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdM1" Target="../slideMasters/slideMaster1.xml"/></Relationships>""".toByteArray(),
            "ppt/slideLayouts/slideLayout1.xml" to """<p:sldLayout xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"/>""".toByteArray(),
            "ppt/slides/_rels/slide2.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdL1" Target="../slideLayouts/slideLayout1.xml"/><Relationship Id="rIdN1" Target="../notesSlides/notesSlide1.xml"/><Relationship Id="rIdImg1" Target="../media/image1.png"/><Relationship Id="rIdCh1" Target="../charts/chart1.xml"/></Relationships>""".toByteArray(),
            "ppt/notesSlides/notesSlide1.xml" to """<p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Remember to mention Q2 growth.</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:notes>""".toByteArray(),
            "ppt/media/image1.png" to fakePng,
            "ppt/charts/chart1.xml" to """<c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><c:chart><c:title><c:tx><c:rich><a:p><a:r><a:t>Revenue</a:t></a:r></a:p></c:rich></c:tx></c:title><c:plotArea><c:barChart><c:ser><c:tx><c:v>2026</c:v></c:tx><c:cat><c:strLit><c:pt idx="0"><c:v>Q1</c:v></c:pt></c:strLit></c:cat><c:val><c:numLit><c:pt idx="0"><c:v>42</c:v></c:pt></c:numLit></c:val></c:ser></c:barChart></c:plotArea></c:chart></c:chartSpace>""".toByteArray(),
            "ppt/slides/slide2.xml" to """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:cSld><p:spTree>
                <p:sp>
                  <p:spPr><a:xfrm rot="2700000"><a:off x="609600" y="342900"/><a:ext cx="4876800" cy="1371600"/></a:xfrm><a:prstGeom prst="roundRect"/><a:solidFill><a:schemeClr val="accent1"/><a:alpha val="80000"/></a:solidFill></p:spPr>
                  <p:txBody><a:bodyPr anchor="ctr"/><a:p><a:pPr algn="ctr"/><a:r><a:rPr b="1" i="1" u="sng" strike="sngStrike" sz="2400" baseline="30000"><a:latin typeface="Georgia"/></a:rPr><a:t>Slide Two First</a:t></a:r></a:p></p:txBody>
                </p:sp>
                <p:pic>
                  <p:blipFill><a:blip r:embed="rIdImg1"/><a:srcRect l="10000" t="20000" r="10000" b="20000"/></p:blipFill>
                  <p:spPr><a:xfrm rot="5400000"><a:off x="6096000" y="685800"/><a:ext cx="2438400" cy="1371600"/></a:xfrm></p:spPr>
                </p:pic>
                <p:graphicFrame>
                  <p:xfrm><a:off x="609600" y="2400000"/><a:ext cx="4000000" cy="2000000"/></p:xfrm>
                  <a:graphic><a:graphicData><a:tbl><a:tblGrid><a:gridCol w="2000000"/><a:gridCol w="2000000"/></a:tblGrid><a:tr><a:tc><a:txBody><a:p><a:r><a:t>ColA</a:t></a:r></a:p></a:txBody></a:tc><a:tc><a:txBody><a:p><a:r><a:t>ColB</a:t></a:r></a:p></a:txBody></a:tc></a:tr></a:tbl></a:graphicData></a:graphic>
                </p:graphicFrame>
                <p:graphicFrame>
                  <p:xfrm><a:off x="5000000" y="2400000"/><a:ext cx="4000000" cy="2000000"/></p:xfrm>
                  <a:graphic><a:graphicData><c:chart xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" r:id="rIdCh1"/></a:graphicData></a:graphic>
                </p:graphicFrame>
              </p:spTree></p:cSld>
            </p:sld>""".toByteArray(),
            "ppt/slides/slide1.xml" to """<p:sld show="0" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Hidden Slide Text</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>""".toByteArray()
        )
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        try {
            val pres = PptPresentationRepository.loadPresentation(file).getOrThrow()
            assertEquals("Deck Title", pres.title)
            assertEquals("APUS Author", pres.author)
            assertEquals("Testing", pres.subject)
            assertEquals(2, pres.slides.size)

            val s0 = pres.slides[0]
            val s1 = pres.slides[1]
            assertFalse(s0.isHidden)
            assertTrue(s1.isHidden)
            assertEquals(0xFFEEF2FFL, s0.backgroundColorArgb)
            assertTrue(s0.notesText.contains("Q2 growth"))

            val tb = s0.elements.filterIsInstance<PptSlideElement.TextBox>().first()
            assertEquals(PptShapeType.ROUNDED_RECT, tb.shapeType)
            assertEquals(45f, tb.rotationDeg, 0.5f)
            assertEquals(0.8f, tb.alpha, 0.01f)
            val run = tb.paragraphs.first().runs.first()
            assertTrue(run.isBold && run.isItalic && run.isUnderline && run.isStrikethrough && run.isSuperscript)
            assertEquals("Georgia", run.fontFamily)

            val img = s0.elements.filterIsInstance<PptSlideElement.ImageElement>().first()
            assertEquals(90f, img.rotationDeg, 0.5f)
            assertEquals(0.1f, img.cropLeftFrac, 0.01f)
            assertEquals(0.2f, img.cropTopFrac, 0.01f)

            val tbl = s0.elements.filterIsInstance<PptSlideElement.TableElement>().first()
            assertEquals(listOf("ColA", "ColB"), tbl.rows.first())

            val ch = s0.elements.filterIsInstance<PptSlideElement.ChartElement>().first()
            assertEquals("Revenue", ch.title)
            assertEquals(1, ch.series.size)
        } finally {
            file.delete()
        }
    }

    @Test
    fun readOnlySha256Integrity_thumbnailsSearchAndPdfExport_preserveSourceFile() = runBlocking {
        val pptx = buildSyntheticPptx(slideCount = 3)
        var outPdf: File? = null
        try {
            val hashBefore = sha256(pptx)
            val pres = PptPresentationRepository.loadPresentation(pptx).getOrThrow()
            assertEquals(3, pres.slides.size)

            val hits = PptSearchEngine.search(pres, "Headline", caseSensitive = true)
            assertEquals(3, hits.size)

            pres.slides.forEachIndexed { idx, s ->
                val bmp = PptSlideRenderer.renderThumbnailBitmap("ro_thumb_$idx", s, pres.slideWidthPt, pres.slideHeightPt)
                assertNotNull(bmp)
            }

            val pdfRes = PptToPdfConverter.convertPresentationToPdf(context, pres)
            assertTrue(pdfRes.isSuccess)
            outPdf = pdfRes.getOrNull()?.outputFile
            assertNotNull(outPdf)
            assertTrue(outPdf!!.exists() && outPdf!!.length() > 0L)

            assertEquals("Source PPTX SHA-256 must never change", hashBefore, sha256(pptx))
        } finally {
            PptSlideRenderer.clearThumbnailCache()
            pptx.delete()
            outPdf?.delete()
        }
    }

    @Test
    fun legacyPpt_opensAndExportsWithoutModifyingSource() = runBlocking {
        fun recHeader(verInst: Int, recType: Int, len: Int): ByteArray =
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(verInst.toShort()).putShort(recType.toShort()).putInt(len).array()

        val textBytes = "Legacy Android PPT".toByteArray(Charsets.ISO_8859_1)
        val atom = recHeader(0x00, 4008, textBytes.size) + textBytes
        val slide = recHeader(0x0F, 1006, atom.size) + atom
        val ppt = File(context.cacheDir, "legacy_inst_${System.nanoTime()}.ppt")
        POIFSFileSystem().use { fs ->
            fs.createDocument(ByteArrayInputStream(slide), "PowerPoint Document")
            FileOutputStream(ppt).use { fs.writeFilesystem(it) }
        }
        try {
            val hashBefore = sha256(ppt)
            val pres = PptPresentationRepository.loadPresentation(ppt).getOrThrow()
            assertEquals("PPT", pres.format)
            assertTrue(pres.slides.first().extractAllText().contains("Legacy Android PPT"))
            assertEquals(hashBefore, sha256(ppt))
        } finally {
            ppt.delete()
        }
    }

    @Test
    fun performanceBenchmark_10_50_100Slides() = runBlocking {
        suspend fun measureSlides(label: String, count: Int) {
            val pptx = buildSyntheticPptx(count)
            var outPdf: File? = null
            try {
                val t0 = System.nanoTime()
                val pres = PptPresentationRepository.loadPresentation(pptx).getOrThrow()
                val t1 = System.nanoTime()
                val thumb = PptSlideRenderer.renderThumbnailBitmap("bench_${label}_0", pres.slides[0], pres.slideWidthPt, pres.slideHeightPt)
                val t2 = System.nanoTime()
                val pdfRes = PptToPdfConverter.convertPresentationToPdf(context, pres)
                val t3 = System.nanoTime()
                outPdf = pdfRes.getOrNull()?.outputFile
                assertNotNull(thumb)
                assertTrue(pdfRes.isSuccess)
                val parseMs = (t1 - t0) / 1_000_000.0
                val thumbMs = (t2 - t1) / 1_000_000.0
                val pdfMs = (t3 - t2) / 1_000_000.0
                val rt = Runtime.getRuntime()
                val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
                Log.i("PptBench", "$label: slides=$count parse=${"%.1f".format(parseMs)}ms thumb0=${"%.1f".format(thumbMs)}ms pdf=${"%.1f".format(pdfMs)}ms heap=${"%.1f".format(usedMb)}MB")
            } finally {
                PptSlideRenderer.clearThumbnailCache()
                pptx.delete()
                outPdf?.delete()
            }
        }
        measureSlides("10_SLIDES", 10)
        measureSlides("50_SLIDES", 50)
        measureSlides("100_SLIDES", 100)
    }

    @Test
    fun pptViewerScreen_displaysSlideNavigatesAndHasNoEditOrSaveControls() {
        val pptx = buildSyntheticPptx(slideCount = 2)
        try {
            composeRule.setContent {
                PptViewerScreen(
                    file = pptx,
                    onBack = {},
                    onOpenPdf = {}
                )
            }
            composeRule.waitUntil(timeoutMillis = 10_000) {
                runCatching {
                    composeRule.onNodeWithText("Slide 1 Headline").assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithText("Slide 1 / 2").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Next slide").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                runCatching {
                    composeRule.onNodeWithText("Slide 2 Headline").assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithText("Edit").assertDoesNotExist()
            composeRule.onNodeWithText("Save").assertDoesNotExist()
            composeRule.onNodeWithText("Save As PPTX").assertDoesNotExist()
        } finally {
            pptx.delete()
        }
    }
}
