package com.apusapp.word

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordLegacyDocMultiSectionTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun legacyDocMultiSection_differentPageSizesOrientationAndMargins_layOutIndependently() {
        val sec1 = WordSectionProperties(
            pageWidthPt = 595f,
            pageHeightPt = 842f,
            marginLeftPt = 54f,
            marginRightPt = 54f,
            marginTopPt = 54f,
            marginBottomPt = 54f,
            breakType = WordSectionBreakType.NEXT_PAGE,
            columnCount = 1
        )
        val sec2 = WordSectionProperties(
            pageWidthPt = 842f,
            pageHeightPt = 595f,
            marginLeftPt = 72f,
            marginRightPt = 36f,
            marginTopPt = 48f,
            marginBottomPt = 48f,
            breakType = WordSectionBreakType.NEXT_PAGE,
            columnCount = 2,
            columnSpacingPt = 24f
        )
        val sec3 = WordSectionProperties(
            pageWidthPt = 612f,
            pageHeightPt = 1008f,
            marginLeftPt = 90f,
            marginRightPt = 90f,
            marginTopPt = 72f,
            marginBottomPt = 72f,
            breakType = WordSectionBreakType.NEXT_PAGE,
            columnCount = 1
        )

        val model = WordDocumentModel(
            title = "LegacyMultiSectionGeo",
            isLegacyDoc = true,
            pageWidthPt = sec1.pageWidthPt,
            pageHeightPt = sec1.pageHeightPt,
            blocks = listOf(
                WordBlock.Paragraph(runs = listOf(WordTextRun("Section 1 Portrait A4"))),
                WordBlock.SectionBreak(sectionProperties = sec1),
                WordBlock.Paragraph(runs = listOf(WordTextRun("Section 2 Landscape 2-Col"))),
                WordBlock.SectionBreak(sectionProperties = sec2),
                WordBlock.Paragraph(runs = listOf(WordTextRun("Section 3 Legal Portrait")))
            ),
            finalSectionProperties = sec3
        )

        val layout = WordLayoutEngine.layout(model)
        assertEquals(3, layout.pages.size)

        assertEquals(595f, layout.pages[0].pageWidthPt, 0.5f)
        assertEquals(842f, layout.pages[0].pageHeightPt, 0.5f)
        assertEquals(54f, layout.pages[0].marginLeftPt, 0.5f)
        assertEquals(1, layout.pages[0].columnCount)

        assertEquals(842f, layout.pages[1].pageWidthPt, 0.5f)
        assertEquals(595f, layout.pages[1].pageHeightPt, 0.5f)
        assertEquals(72f, layout.pages[1].marginLeftPt, 0.5f)
        assertEquals(36f, layout.pages[1].marginRightPt, 0.5f)
        assertEquals(2, layout.pages[1].columnCount)

        assertEquals(612f, layout.pages[2].pageWidthPt, 0.5f)
        assertEquals(1008f, layout.pages[2].pageHeightPt, 0.5f)
        assertEquals(90f, layout.pages[2].marginLeftPt, 0.5f)

        runBlocking {
            layout.pages.indices.forEach { idx ->
                assertNotNull(WordPageRenderer.renderPage("legMultiGeo", layout, idx, 1.2f))
            }
        }
    }

    @Test
    fun legacyDocMultiSection_headersFootersInheritanceFirstEvenAndPageFields() {
        val sec1 = WordSectionProperties(
            differentFirstPage = true,
            firstHeaderContent = WordHeaderFooterContent(
                paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Sec1 First Header"))))
            ),
            headerContent = WordHeaderFooterContent(
                paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Sec1 Odd Header"))))
            ),
            evenHeaderContent = WordHeaderFooterContent(
                paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Sec1 Even Header"))))
            ),
            footerContent = WordHeaderFooterContent(
                paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Page {PAGE} of {NUMPAGES}"))))
            )
        )
        val sec2 = WordSectionProperties(
            differentFirstPage = false,
            headerContent = WordHeaderFooterContent(
                paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Sec2 Unlinked Header"))))
            ),
            footerContent = WordHeaderFooterContent(
                paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Sec2 Footer {PAGE}/{NUMPAGES}"))))
            )
        )
        val sec3Linked = WordSectionProperties(
            differentFirstPage = false,
            headerContent = null,
            footerContent = null
        )

        val model = WordDocumentModel(
            title = "LegacyMultiSectionHF",
            isLegacyDoc = true,
            evenAndOddHeaders = true,
            blocks = listOf(
                WordBlock.Paragraph(runs = listOf(WordTextRun("Sec1 Page 1"))),
                WordBlock.PageBreak(),
                WordBlock.Paragraph(runs = listOf(WordTextRun("Sec1 Page 2 (Even)"))),
                WordBlock.SectionBreak(sectionProperties = sec1),
                WordBlock.Paragraph(runs = listOf(WordTextRun("Sec2 Page 3"))),
                WordBlock.SectionBreak(sectionProperties = sec2),
                WordBlock.Paragraph(runs = listOf(WordTextRun("Sec3 Page 4 (Linked to Sec2)")))
            ),
            finalSectionProperties = sec3Linked
        )

        val layout = WordLayoutEngine.layout(model)
        assertEquals(4, layout.pages.size)

        fun headerText(pageIdx: Int): String = layout.pages[pageIdx].headerElements
            .filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
            .joinToString("") { it.block.plainText() }

        fun footerText(pageIdx: Int): String = layout.pages[pageIdx].footerElements
            .filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
            .joinToString("") { it.block.plainText() }

        assertEquals("Sec1 First Header", headerText(0))
        assertEquals("Sec1 Even Header", headerText(1))
        assertEquals("Sec2 Unlinked Header", headerText(2))
        assertEquals("Sec2 Unlinked Header", headerText(3)) // linked to sec2, not sec1

        assertEquals("Page {PAGE} of {NUMPAGES}", footerText(0))
        assertEquals("Sec2 Footer {PAGE}/{NUMPAGES}", footerText(2))
        assertEquals("Sec2 Footer {PAGE}/{NUMPAGES}", footerText(3))

        runBlocking {
            layout.pages.indices.forEach { idx ->
                assertNotNull(WordPageRenderer.renderPage("legMultiHF", layout, idx, 1.2f))
            }
        }
    }

    @Test
    fun docxMultiSection_regression_preservesPortraitLandscapeAndHeaders() {
        val docFile = File(context.cacheDir, "step9_docx_reg_${System.currentTimeMillis()}.docx")
        ZipOutputStream(FileOutputStream(docFile)).use { zos ->
            fun put(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                  <Override PartName="/word/header1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"/>
                  <Override PartName="/word/header2.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"/>
                </Types>""".trimIndent()
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""".trimIndent()
            )
            put(
                "word/_rels/document.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdH1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>
                  <Relationship Id="rIdH2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header2.xml"/>
                </Relationships>""".trimIndent()
            )
            put(
                "word/header1.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main"><w:p><w:r><w:t>DOCX Sec1 Header</w:t></w:r></w:p></w:hdr>"""
            )
            put(
                "word/header2.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main"><w:p><w:r><w:t>DOCX Sec2 Header</w:t></w:r></w:p></w:hdr>"""
            )
            put(
                "word/document.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <w:body>
                    <w:p><w:r><w:t>DOCX Section 1 Portrait</w:t></w:r></w:p>
                    <w:p><w:pPr><w:sectPr>
                      <w:headerReference w:type="default" r:id="rIdH1"/>
                      <w:pgSz w:w="11906" w:h="16838"/>
                    </w:sectPr></w:pPr></w:p>
                    <w:p><w:r><w:t>DOCX Section 2 Landscape</w:t></w:r></w:p>
                    <w:sectPr>
                      <w:headerReference w:type="default" r:id="rIdH2"/>
                      <w:pgSz w:w="16838" w:h="11906" w:orient="landscape"/>
                    </w:sectPr>
                  </w:body>
                </w:document>""".trimIndent()
            )
        }
        try {
            val model = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val layout = WordLayoutEngine.layout(model)
            assertEquals(2, layout.pages.size)
            assertEquals(595.3f, layout.pages[0].pageWidthPt, 1f)
            assertEquals(841.9f, layout.pages[0].pageHeightPt, 1f)
            assertEquals(841.9f, layout.pages[1].pageWidthPt, 1f)
            assertEquals(595.3f, layout.pages[1].pageHeightPt, 1f)

            val h0 = (layout.pages[0].headerElements.first() as WordLayoutEngine.LaidOutElement.Paragraph).block.plainText()
            val h1 = (layout.pages[1].headerElements.first() as WordLayoutEngine.LaidOutElement.Paragraph).block.plainText()
            assertEquals("DOCX Sec1 Header", h0)
            assertEquals("DOCX Sec2 Header", h1)
        } finally {
            docFile.delete()
        }
    }
}
