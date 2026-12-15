package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.convert.WordToPdfConverter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordSystemVerificationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun buildSyntheticDocx(documentXml: String, imageBytes: ByteArray? = null): File {
        val file = File(context.cacheDir, "sys_verify_${System.nanoTime()}.docx")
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
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-officedocument.relationships+xml"/>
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
            val relsXml = if (imageBytes != null) {
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
                </Relationships>""".trimIndent()
            } else {
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"/>""".trimIndent()
            }
            addEntry("word/_rels/document.xml.rels", relsXml.toByteArray())
            if (imageBytes != null) addEntry("word/media/image1.png", imageBytes)
            addEntry("word/document.xml", documentXml.toByteArray())
        }
        return file
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    }

    @Test
    fun invalidCorruptAndEncryptedFiles_returnFailuresWithoutCrashing() = runBlocking {
        val emptyFile = File(context.cacheDir, "empty_${System.nanoTime()}.docx").apply { createNewFile() }
        val junkFile = File(context.cacheDir, "junk_${System.nanoTime()}.docx").apply { writeText("not a zip or ole2") }
        val encryptedDocx = File(context.cacheDir, "enc_${System.nanoTime()}.docx").apply {
            // OLE2 magic header on a .docx indicates encrypted/password-protected OOXML
            writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0x00, 0x00, 0x00, 0x00))
        }
        try {
            assertTrue(WordDocumentRepository.loadWordDocument(emptyFile).isFailure)
            assertTrue(WordDocumentRepository.loadWordDocument(junkFile).isFailure)
            val encRes = WordDocumentRepository.loadWordDocument(encryptedDocx)
            assertTrue(encRes.isFailure)
            assertTrue(encRes.exceptionOrNull()?.message?.contains("encrypted", ignoreCase = true) == true)
        } finally {
            emptyFile.delete()
            junkFile.delete()
            encryptedDocx.delete()
        }
    }

    @Test
    fun readOnlyIntegrity_fullViewingAndPdfExportPipeline_neverModifiesSourceFile() = runBlocking {
        val imgBytes = createPngBytes(100, 100, Color.rgb(37, 99, 235))
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:body>
            <w:p><w:r><w:t>ReadOnly CaseCheck casecheck verification paragraph.</w:t></w:r></w:p>
          </w:body>
        </w:document>""".trimIndent()
        val docx = buildSyntheticDocx(xml, imgBytes)
        var outPdf: File? = null
        try {
            val hashBefore = sha256(docx)
            val model = WordDocumentRepository.loadWordDocument(docx, context.cacheDir).getOrThrow()
            val layout = WordLayoutEngine.layout(model)

            val sel = WordTextSelectionHelper.selectAll(layout.pages)!!
            val copied = WordTextSelectionHelper.extractSelectedText(layout.pages, sel)
            assertTrue(copied.contains("ReadOnly"))

            assertNotNull(WordPageRenderer.renderPage("ro_test", layout, 0, 1.5f, searchQuery = "CaseCheck", searchCaseSensitive = true, readingTheme = WordReadingTheme.LIGHT))
            assertNotNull(WordPageRenderer.renderPage("ro_test", layout, 0, 1.5f, searchQuery = "CaseCheck", searchCaseSensitive = false, readingTheme = WordReadingTheme.SEPIA))
            assertNotNull(WordPageRenderer.renderPage("ro_test", layout, 0, 1.5f, readingTheme = WordReadingTheme.DARK))
            assertNotNull(WordPageRenderer.renderThumbnail("ro_test", layout, 0, 0.35f, WordReadingTheme.LIGHT))

            val keyInsensitive = WordPageRenderer.cacheKey("ro_test", 0, 1.5f, "CaseCheck", 0, WordReadingTheme.LIGHT, searchCaseSensitive = false)
            val keySensitive = WordPageRenderer.cacheKey("ro_test", 0, 1.5f, "CaseCheck", 0, WordReadingTheme.LIGHT, searchCaseSensitive = true)
            assertNotEquals(keyInsensitive, keySensitive)

            val pdfRes = WordToPdfConverter.convertModelToPdf(context, model, saveToStorage = false)
            assertTrue(pdfRes.isSuccess)
            outPdf = pdfRes.getOrNull()?.outputFile
            assertTrue(outPdf != null && outPdf!!.exists() && outPdf!!.length() > 0L)

            val hashAfter = sha256(docx)
            assertEquals("Source DOCX SHA-256 must never change during viewing/export", hashBefore, hashAfter)
        } finally {
            WordPageRenderer.clearAll()
            docx.delete()
            outPdf?.delete()
        }
    }

    @Test
    fun keepNextAndImageCropRotation_areParsedAndRendered() = runBlocking {
        val imgBytes = createPngBytes(120, 80, Color.rgb(220, 38, 38))
        val cx = 120 * 12700L
        val cy = 80 * 12700L
        val fillerParas = (1..36).joinToString("") { "<w:p><w:r><w:t>Filler line $it to approach bottom of page 1.</w:t></w:r></w:p>" }
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                    xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                    xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                    xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
          <w:body>
            $fillerParas
            <w:p><w:pPr><w:keepNext/><w:keepLines/></w:pPr><w:r><w:t>KeepNextHeading</w:t></w:r></w:p>
            <w:p><w:r><w:t>Following body paragraph that should stay with KeepNextHeading.</w:t></w:r></w:p>
            <w:p><w:r><w:drawing>
              <wp:inline>
                <wp:extent cx="$cx" cy="$cy"/>
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                  <pic:pic>
                    <pic:blipFill>
                      <a:blip r:embed="rIdImg1"/>
                      <a:srcRect l="20000" t="10000" r="20000" b="10000"/>
                    </pic:blipFill>
                    <pic:spPr><a:xfrm rot="5400000"/></pic:spPr>
                  </pic:pic>
                </a:graphicData></a:graphic>
              </wp:inline>
            </w:drawing></w:r></w:p>
          </w:body>
        </w:document>""".trimIndent()

        val docx = buildSyntheticDocx(xml, imgBytes)
        try {
            val model = DocxParser.parse(docx).getOrThrow()
            val keepPara = model.blocks.filterIsInstance<WordBlock.Paragraph>().first { it.plainText() == "KeepNextHeading" }
            assertTrue(keepPara.keepNext)
            assertTrue(keepPara.keepLines)

            val img = model.blocks.filterIsInstance<WordBlock.Image>().first()
            assertEquals(90f, img.rotationDeg, 0.5f)
            assertEquals(0.2f, img.cropLeftFrac, 0.01f)
            assertEquals(0.1f, img.cropTopFrac, 0.01f)

            val layout = WordLayoutEngine.layout(model)
            assertTrue(layout.pages.size >= 2)
            layout.pages.indices.forEach { pIdx ->
                assertNotNull(WordPageRenderer.renderPage("keep_crop_rot", layout, pIdx, 1.2f))
            }
        } finally {
            WordPageRenderer.clearAll()
            docx.delete()
        }
    }

    @Test
    fun performanceBenchmark_smallMediumLargeDocuments() = runBlocking {
        val imgBytes = createPngBytes(200, 120, Color.rgb(16, 185, 129))
        suspend fun measureDoc(label: String, paraCount: Int) {
            val paras = (1..paraCount).joinToString("") {
                "<w:p><w:r><w:t>Benchmark paragraph $it with mixed content and formatting words for pagination testing.</w:t></w:r></w:p>"
            }
            val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>$paras</w:body>
            </w:document>""".trimIndent()
            val docx = buildSyntheticDocx(xml, imgBytes)
            try {
                val t0 = System.nanoTime()
                val model = WordDocumentRepository.loadWordDocument(docx, context.cacheDir).getOrThrow()
                val t1 = System.nanoTime()
                val layout = WordLayoutEngine.layout(model)
                val t2 = System.nanoTime()
                val bmp = WordPageRenderer.renderPage("bench_$label", layout, 0, 1.5f)
                val t3 = System.nanoTime()
                assertNotNull(bmp)
                val parseMs = (t1 - t0) / 1_000_000.0
                val layoutMs = (t2 - t1) / 1_000_000.0
                val renderMs = (t3 - t2) / 1_000_000.0
                val rt = Runtime.getRuntime()
                val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
                Log.i(
                    "WordSystemBench",
                    "$label: paras=$paraCount pages=${layout.pages.size} parse=${"%.1f".format(parseMs)}ms layout=${"%.1f".format(layoutMs)}ms renderP0=${"%.1f".format(renderMs)}ms heap=${"%.1f".format(usedMb)}MB"
                )
            } finally {
                WordPageRenderer.clearAll()
                docx.delete()
            }
        }
        measureDoc("SMALL", 5)
        measureDoc("MEDIUM", 60)
        measureDoc("LARGE", 350)
    }
}
