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
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordHeaderFooterTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createTinyPng(): ByteArray {
        val bmp = Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.RED)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun createDocx(name: String, entries: Map<String, ByteArray>): File {
        val file = File(context.cacheDir, "$name.docx")
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (path, bytes) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return file
    }

    private fun headerFooterText(elements: List<WordLayoutEngine.LaidOutElement>): String {
        return elements.joinToString(" | ") { el ->
            when (el) {
                is WordLayoutEngine.LaidOutElement.Paragraph -> el.block.plainText()
                is WordLayoutEngine.LaidOutElement.Table -> el.cells.joinToString(" ") { c ->
                    c.paragraphs.joinToString(" ") { it.block.plainText() }
                }
                else -> ""
            }
        }.trim()
    }

    @Test
    fun firstPageAndEvenOddHeadersFooters_renderCorrectlyAcrossPages() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p><w:r><w:t>Page 1 Body</w:t></w:r></w:p>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p><w:t>Page 2 Body</w:t></w:p>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p><w:r><w:t>Page 3 Body</w:t></w:r></w:p>
                <w:sectPr>
                  <w:titlePg/>
                  <w:headerReference w:type="first" r:id="rIdHdrFirst"/>
                  <w:headerReference w:type="even" r:id="rIdHdrEven"/>
                  <w:headerReference w:type="default" r:id="rIdHdrDef"/>
                  <w:footerReference w:type="first" r:id="rIdFtrFirst"/>
                  <w:footerReference w:type="even" r:id="rIdFtrEven"/>
                  <w:footerReference w:type="default" r:id="rIdFtrDef"/>
                  <w:pgSz w:w="11906" w:h="16838"/>
                </w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()

        val settingsXml = """
            <w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:evenAndOddHeaders/>
            </w:settings>
        """.trimIndent()

        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdHdrFirst" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>
              <Relationship Id="rIdHdrEven" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header2.xml"/>
              <Relationship Id="rIdHdrDef" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header3.xml"/>
              <Relationship Id="rIdFtrFirst" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
              <Relationship Id="rIdFtrEven" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer2.xml"/>
              <Relationship Id="rIdFtrDef" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer3.xml"/>
            </Relationships>
        """.trimIndent()

        fun hdr(t: String) = "<w:hdr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:p><w:r><w:t>$t</w:t></w:r></w:p></w:hdr>".toByteArray()
        fun ftr(t: String) = "<w:ftr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:p><w:r><w:t>$t</w:t></w:r></w:p></w:ftr>".toByteArray()

        val file = createDocx(
            "test_hf_first_even_odd",
            mapOf(
                "word/document.xml" to docXml.toByteArray(),
                "word/settings.xml" to settingsXml.toByteArray(),
                "word/_rels/document.xml.rels" to relsXml.toByteArray(),
                "word/header1.xml" to hdr("First Page Header"),
                "word/header2.xml" to hdr("Even Page Header"),
                "word/header3.xml" to hdr("Odd/Default Header"),
                "word/footer1.xml" to ftr("First Page Footer"),
                "word/footer2.xml" to ftr("Even Page Footer"),
                "word/footer3.xml" to ftr("Odd/Default Footer")
            )
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        assertTrue(model.evenAndOddHeaders)
        assertTrue(model.finalSectionProperties?.differentFirstPage == true)

        val layout = WordLayoutEngine.layout(model)
        assertEquals(3, layout.pages.size)

        assertEquals("First Page Header", headerFooterText(layout.pages[0].headerElements))
        assertEquals("First Page Footer", headerFooterText(layout.pages[0].footerElements))

        assertEquals("Even Page Header", headerFooterText(layout.pages[1].headerElements))
        assertEquals("Even Page Footer", headerFooterText(layout.pages[1].footerElements))

        assertEquals("Odd/Default Header", headerFooterText(layout.pages[2].headerElements))
        assertEquals("Odd/Default Footer", headerFooterText(layout.pages[2].footerElements))

        // Render all 3 pages to verify no crashes and dynamic rendering works
        for (i in 0..2) {
            assertNotNull(WordPageRenderer.renderPage("hf_3p", layout, i, 1.0f))
        }
    }

    @Test
    fun missingFirstAndEvenHeaders_fallBackToDefault() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p><w:r><w:t>Page 1</w:t></w:r></w:p>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p><w:r><w:t>Page 2</w:t></w:r></w:p>
                <w:sectPr>
                  <w:titlePg/>
                  <w:headerReference w:type="default" r:id="rIdHdrDef"/>
                  <w:footerReference w:type="default" r:id="rIdFtrDef"/>
                </w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val settingsXml = "<w:settings xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:evenAndOddHeaders/></w:settings>"
        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdHdrDef" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>
              <Relationship Id="rIdFtrDef" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
            </Relationships>
        """.trimIndent()

        val file = createDocx(
            "test_hf_fallback",
            mapOf(
                "word/document.xml" to docXml.toByteArray(),
                "word/settings.xml" to settingsXml.toByteArray(),
                "word/_rels/document.xml.rels" to relsXml.toByteArray(),
                "word/header1.xml" to "<w:hdr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:p><w:r><w:t>Fallback Header</w:t></w:r></w:p></w:hdr>".toByteArray(),
                "word/footer1.xml" to "<w:ftr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:p><w:r><w:t>Fallback Footer</w:t></w:r></w:p></w:ftr>".toByteArray()
            )
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        val layout = WordLayoutEngine.layout(model)
        assertEquals(2, layout.pages.size)
        assertEquals("Fallback Header", headerFooterText(layout.pages[0].headerElements))
        assertEquals("Fallback Header", headerFooterText(layout.pages[1].headerElements))
        assertEquals("Fallback Footer", headerFooterText(layout.pages[0].footerElements))
        assertEquals("Fallback Footer", headerFooterText(layout.pages[1].footerElements))
    }

    @Test
    fun multipleSections_preserveIndependentHeaderFooterConfigsAndSaveRoundTrip() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p><w:r><w:t>Section 1 Page 1</w:t></w:r></w:p>
                <w:p>
                  <w:pPr>
                    <w:sectPr>
                      <w:type w:val="nextPage"/>
                      <w:titlePg/>
                      <w:headerReference w:type="first" r:id="rIdS1First"/>
                      <w:headerReference w:type="default" r:id="rIdS1Def"/>
                    </w:sectPr>
                  </w:pPr>
                </w:p>
                <w:p><w:r><w:t>Section 2 Page 2</w:t></w:r></w:p>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p><w:r><w:t>Section 2 Page 3</w:t></w:r></w:p>
                <w:sectPr>
                  <w:titlePg/>
                  <w:headerReference w:type="first" r:id="rIdS2First"/>
                  <w:headerReference w:type="default" r:id="rIdS2Def"/>
                  <w:footerReference w:type="default" r:id="rIdS2Ftr"/>
                </w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()

        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdS1First" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>
              <Relationship Id="rIdS1Def" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header2.xml"/>
              <Relationship Id="rIdS2First" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header3.xml"/>
              <Relationship Id="rIdS2Def" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header4.xml"/>
              <Relationship Id="rIdS2Ftr" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
            </Relationships>
        """.trimIndent()

        fun hdr(t: String) = "<w:hdr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:p><w:r><w:t>$t</w:t></w:r></w:p></w:hdr>".toByteArray()
        val ftrWithPage = """
            <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:tbl>
                <w:tr><w:tc><w:p><w:fldSimple w:instr="PAGE"/><w:r><w:t> of </w:t></w:r><w:fldSimple w:instr="NUMPAGES"/></w:p></w:tc></w:tr>
              </w:tbl>
            </w:ftr>
        """.trimIndent().toByteArray()

        val src = createDocx(
            "test_hf_multisec_src",
            mapOf(
                "[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>".toByteArray(),
                "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>".toByteArray(),
                "word/document.xml" to docXml.toByteArray(),
                "word/_rels/document.xml.rels" to relsXml.toByteArray(),
                "word/header1.xml" to hdr("S1 First"),
                "word/header2.xml" to hdr("S1 Default"),
                "word/header3.xml" to hdr("S2 First"),
                "word/header4.xml" to hdr("S2 Default"),
                "word/footer1.xml" to ftrWithPage
            )
        )

        val model = WordDocumentRepository.loadWordDocument(src, context.cacheDir).getOrThrow()
        val layout = WordLayoutEngine.layout(model)
        assertEquals(3, layout.pages.size)
        assertEquals("S1 First", headerFooterText(layout.pages[0].headerElements))
        assertEquals("S2 First", headerFooterText(layout.pages[1].headerElements))
        assertEquals("S2 Default", headerFooterText(layout.pages[2].headerElements))
        assertTrue(layout.pages[1].footerElements.any { it is WordLayoutEngine.LaidOutElement.Table })

        // Edit body paragraph and save; verify all header/footer XML & rels are preserved on reopen
        val editedBlocks = model.blocks.toMutableList()
        val p0 = editedBlocks[0] as WordBlock.Paragraph
        editedBlocks[0] = p0.copy(runs = listOf(WordTextRun("Section 1 Page 1 Edited")))
        val saved = File(context.cacheDir, "test_hf_multisec_saved.docx")
        DocxWriter.writeDocx(model.copy(blocks = editedBlocks), saved).getOrThrow()

        ZipFile(saved).use { zf ->
            assertNotNull(zf.getEntry("word/header1.xml"))
            assertNotNull(zf.getEntry("word/header3.xml"))
            assertNotNull(zf.getEntry("word/footer1.xml"))
            val savedDoc = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(savedDoc.contains("titlePg"))
            assertTrue(savedDoc.contains("rIdS2First"))
        }

        val reopened = WordDocumentRepository.loadWordDocument(saved, context.cacheDir).getOrThrow()
        val reopenedLayout = WordLayoutEngine.layout(reopened)
        assertEquals("S1 First", headerFooterText(reopenedLayout.pages[0].headerElements))
        assertEquals("S2 First", headerFooterText(reopenedLayout.pages[1].headerElements))
        assertEquals("S2 Default", headerFooterText(reopenedLayout.pages[2].headerElements))
    }
}
