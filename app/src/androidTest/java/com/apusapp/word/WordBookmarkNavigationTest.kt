package com.apusapp.word

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordBookmarkNavigationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createDocx(name: String, entries: Map<String, String>): File {
        val file = File(context.cacheDir, "$name.docx")
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (path, content) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }

    @Test
    fun tocAndCrossSectionBookmarks_resolveToCorrectPagesAndPreserveExternalLinks() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:r><w:t>Table of Contents: </w:t></w:r>
                  <w:hyperlink w:anchor="_TocSec2" w:history="1">
                    <w:r><w:t>Section Two</w:t></w:r>
                  </w:hyperlink>
                </w:p>
                <w:p>
                  <w:fldSimple w:instr="HYPERLINK \l &quot;_TocSec3&quot;">
                    <w:r><w:t>Section Three</w:t></w:r>
                  </w:fldSimple>
                </w:p>
                <w:p>
                  <w:hyperlink r:id="rIdExt1">
                    <w:r><w:t>External Site</w:t></w:r>
                  </w:hyperlink>
                </w:p>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p>
                  <w:bookmarkStart w:id="1" w:name="_TocSec2"/>
                  <w:r><w:t>Section Two Heading</w:t></w:r>
                  <w:bookmarkEnd w:id="1"/>
                </w:p>
                <w:p>
                  <w:pPr><w:sectPr><w:type w:val="nextPage"/></w:sectPr></w:pPr>
                </w:p>
                <w:p>
                  <w:bookmarkStart w:id="2" w:name="_TocSec3"/>
                  <w:r><w:t>Section Three Heading</w:t></w:r>
                  <w:bookmarkEnd w:id="2"/>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdExt1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="https://example.com" TargetMode="External"/>
            </Relationships>
        """.trimIndent()

        val file = createDocx(
            "test_toc_bookmarks",
            mapOf(
                "word/document.xml" to docXml,
                "word/_rels/document.xml.rels" to relsXml
            )
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        assertEquals(3, layout.pages.size)

        val page0Links = layout.pages[0].hyperlinks
        assertTrue(page0Links.any { it.anchor == "_TocSec2" })
        assertTrue(page0Links.any { it.anchor == "_TocSec3" })
        assertTrue(page0Links.any { it.url == "https://example.com" && it.anchor == null })

        val target2 = layout.resolveBookmarkTarget("_TocSec2")
        assertNotNull(target2)
        assertEquals(1, target2!!.pageIndex)
        assertTrue(target2.yPt > 0f)

        val target3 = layout.resolveBookmarkTarget("_TocSec3")
        assertNotNull(target3)
        assertEquals(2, target3!!.pageIndex)
        assertTrue(target3.yPt > 0f)
    }

    @Test
    fun bookmarksInsideTables_andMissingTargets_behaveGracefully() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:hyperlink w:anchor="tblBookmark"><w:r><w:t>Jump to Table</w:t></w:r></w:hyperlink>
                  <w:r><w:t> | </w:t></w:r>
                  <w:hyperlink w:anchor="missingTarget"><w:r><w:t>Broken Link</w:t></w:r></w:hyperlink>
                </w:p>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc>
                      <w:p>
                        <w:bookmarkStart w:id="10" w:name="tblBookmark"/>
                        <w:r><w:t>Target Cell</w:t></w:r>
                        <w:bookmarkEnd w:id="10"/>
                      </w:p>
                    </w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val file = createDocx("test_tbl_bookmark", mapOf("word/document.xml" to docXml))
        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        assertEquals(2, layout.pages.size)
        val tblTarget = layout.resolveBookmarkTarget("tblBookmark")
        assertNotNull(tblTarget)
        assertEquals(1, tblTarget!!.pageIndex)
        assertNull(layout.resolveBookmarkTarget("missingTarget"))
    }

    @Test
    fun saveAndReopen_preservesBookmarksAndInternalAnchorHyperlinks() = runBlocking {
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r><w:t>See </w:t></w:r>
                  <w:hyperlink w:anchor="TargetSec"><w:r><w:t>Details</w:t></w:r></w:hyperlink>
                  <w:r><w:t> below.</w:t></w:r>
                </w:p>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p>
                  <w:bookmarkStart w:id="7" w:name="TargetSec"/>
                  <w:r><w:t>Details Section</w:t></w:r>
                  <w:bookmarkEnd w:id="7"/>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val src = createDocx(
            "test_bm_rt_src",
            mapOf(
                "[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>",
                "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
                "word/document.xml" to docXml
            )
        )
        val saved = File(context.cacheDir, "test_bm_rt_saved.docx")

        val model = WordDocumentRepository.loadWordDocument(src, context.cacheDir).getOrThrow()
        val p0 = model.blocks[0] as WordBlock.Paragraph
        val editedP0 = p0.copy(
            runs = listOf(
                p0.runs[0].copy(text = "Please see "),
                p0.runs[1],
                p0.runs[2].copy(text = " on page 2.")
            )
        )
        val updatedBlocks = model.blocks.toMutableList().apply { set(0, editedP0) }
        DocxWriter.writeDocx(model.copy(blocks = updatedBlocks), saved).getOrThrow()

        ZipFile(saved).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(xml.contains("Please see "))
            assertTrue(xml.contains("TargetSec"))
            assertTrue(xml.contains("bookmarkStart"))
            assertTrue(xml.contains("bookmarkEnd"))
            assertTrue(xml.contains("w:hyperlink"))
        }

        val reopened = WordDocumentRepository.loadWordDocument(saved, context.cacheDir).getOrThrow()
        val reopenedLayout = WordLayoutEngine.layout(reopened)
        assertEquals(2, reopenedLayout.pages.size)
        assertTrue(reopenedLayout.pages[0].hyperlinks.any { it.anchor == "TargetSec" })
        val target = reopenedLayout.resolveBookmarkTarget("TargetSec")
        assertNotNull(target)
        assertEquals(1, target!!.pageIndex)
    }
}
