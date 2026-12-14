package com.apusapp.word

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordFidelityStep8Test {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun writeDocx(file: File, documentXml: String) {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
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
                </Types>""".trimIndent()
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""".trimIndent()
            )
            put("word/document.xml", documentXml)
        }
    }

    @Test
    fun docxTextBox_drawingMlAndVml_parsesFormattingAndAvoidsDuplication() {
        val docFile = File(context.cacheDir, "step8_txbx_${System.currentTimeMillis()}.docx")
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main"
                        xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:wps="http://schemas.microsoft.com/office/word/2010/wordprocessingShape"
                        xmlns:v="urn:schemas-microsoft-com:vml">
              <w:body>
                <w:p>
                  <w:r>
                    <mc:AlternateContent>
                      <mc:Choice Requires="wps">
                        <w:drawing>
                          <wp:inline>
                            <wp:extent cx="3048000" cy="1143000"/>
                            <wps:wsp>
                              <wps:spPr>
                                <a:solidFill><a:srgbClr val="FEF3C7"/></a:solidFill>
                                <a:ln w="19050"><a:solidFill><a:srgbClr val="D97706"/></a:solidFill></a:ln>
                              </wps:spPr>
                              <wps:txbx>
                                <w:txbxContent>
                                  <w:p>
                                    <w:pPr><w:jc w:val="center"/></w:pPr>
                                    <w:r><w:rPr><w:b/><w:color w:val="92400E"/></w:rPr><w:t>DrawingML Box</w:t></w:r>
                                  </w:p>
                                </w:txbxContent>
                              </wps:txbx>
                              <wps:bodyPr lIns="127000" tIns="63500" rIns="127000" bIns="63500"/>
                            </wps:wsp>
                          </wp:inline>
                        </w:drawing>
                      </mc:Choice>
                      <mc:Fallback>
                        <w:pict>
                          <v:shape style="width:240pt;height:90pt">
                            <v:textbox><w:txbxContent><w:p><w:r><w:t>Duplicate Fallback</w:t></w:r></w:p></w:txbxContent></v:textbox>
                          </v:shape>
                        </w:pict>
                      </mc:Fallback>
                    </mc:AlternateContent>
                  </w:r>
                </w:p>
                <w:p>
                  <w:r>
                    <w:pict>
                      <v:rect style="width:200pt;height:70pt" fillcolor="#E0F2FE" strokecolor="#0284C7" strokeweight="1.5pt">
                        <v:textbox inset="10pt,5pt,10pt,5pt">
                          <w:txbxContent>
                            <w:p><w:r><w:t>Standalone VML Box</w:t></w:r></w:p>
                          </w:txbxContent>
                        </v:textbox>
                      </v:rect>
                    </w:pict>
                  </w:r>
                </w:p>
              </w:body>
            </w:document>""".trimIndent()
        writeDocx(docFile, xml)
        try {
            val model = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val boxes = model.blocks.filterIsInstance<WordBlock.TextBox>()
            assertEquals(2, boxes.size)

            val dml = boxes[0]
            assertEquals("DrawingML Box", dml.paragraphs.first().plainText())
            assertTrue(dml.paragraphs.first().runs.first().isBold)
            assertEquals(WordAlignment.CENTER, dml.paragraphs.first().alignment)
            assertEquals(0xFFFEF3C7L, dml.backgroundColorArgb)
            assertEquals(0xFFD97706L, dml.borderColorArgb)
            assertEquals(10f, dml.paddingLeftPt, 0.2f)

            val vml = boxes[1]
            assertEquals("Standalone VML Box", vml.paragraphs.first().plainText())
            assertEquals(200f, vml.widthPt, 0.2f)
            assertEquals(0xFFE0F2FEL, vml.backgroundColorArgb)
            assertEquals(0xFF0284C7L, vml.borderColorArgb)

            val layout = WordLayoutEngine.layout(model)
            val laidOutBoxes = layout.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.TextBox>()
            assertEquals(2, laidOutBoxes.size)

            val bmp = runBlocking { WordPageRenderer.renderPage("txbxTest", layout, 0, 1.5f) }
            assertNotNull(bmp)
        } finally {
            docFile.delete()
        }
    }

    @Test
    fun docxLineSpacing_autoExactAndAtLeast_preservesRulesAndLineHeights() {
        val docFile = File(context.cacheDir, "step8_spacing_${System.currentTimeMillis()}.docx")
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main">
              <w:body>
                <w:p>
                  <w:pPr><w:spacing w:line="240" w:lineRule="auto"/></w:pPr>
                  <w:r><w:t>Auto spacing line</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:spacing w:line="240" w:lineRule="exact"/></w:pPr>
                  <w:r><w:rPr><w:sz w:val="36"/></w:rPr><w:t>Exact 12pt line</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:spacing w:line="720" w:lineRule="atLeast"/></w:pPr>
                  <w:r><w:t>At least 36pt line</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>""".trimIndent()
        writeDocx(docFile, xml)
        try {
            val model = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val paras = model.blocks.filterIsInstance<WordBlock.Paragraph>()
            assertEquals(3, paras.size)

            assertEquals(WordLineSpacingRule.AUTO, paras[0].lineSpacingRule)
            assertEquals(WordLineSpacingRule.EXACT, paras[1].lineSpacingRule)
            assertEquals(12f, paras[1].lineSpacingPt!!, 0.01f)
            assertEquals(WordLineSpacingRule.AT_LEAST, paras[2].lineSpacingRule)
            assertEquals(36f, paras[2].lineSpacingPt!!, 0.01f)

            val layout = WordLayoutEngine.layout(model)
            val laidOutParas = layout.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
            assertEquals(3, laidOutParas.size)
            assertEquals(12f, laidOutParas[1].staticLayout.height.toFloat(), 1.5f)
            assertTrue(laidOutParas[2].staticLayout.height >= 35)
        } finally {
            docFile.delete()
        }
    }

    @Test
    fun docxCustomTabStops_leftCenterRightDecimalAndLeaders_layOutAndRender() {
        val docFile = File(context.cacheDir, "step8_tabs_${System.currentTimeMillis()}.docx")
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main">
              <w:body>
                <w:p>
                  <w:pPr>
                    <w:tabs>
                      <w:tab w:val="left" w:pos="1440"/>
                      <w:tab w:val="center" w:pos="4000"/>
                      <w:tab w:val="right" w:pos="6800" w:leader="dot"/>
                      <w:tab w:val="decimal" w:pos="8600" w:leader="hyphen"/>
                    </w:tabs>
                  </w:pPr>
                  <w:r><w:t>Item</w:t><w:tab/><w:t>Mid</w:t><w:tab/><w:t>Right</w:t><w:tab/><w:t>12.50</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>""".trimIndent()
        writeDocx(docFile, xml)
        try {
            val model = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val p = model.blocks.filterIsInstance<WordBlock.Paragraph>().first()
            assertEquals(4, p.tabStops.size)
            assertEquals(WordTabAlignment.LEFT, p.tabStops[0].alignment)
            assertEquals(WordTabAlignment.CENTER, p.tabStops[1].alignment)
            assertEquals(WordTabAlignment.RIGHT, p.tabStops[2].alignment)
            assertEquals(WordTabLeader.DOT, p.tabStops[2].leader)
            assertEquals(WordTabAlignment.DECIMAL, p.tabStops[3].alignment)
            assertEquals(WordTabLeader.HYPHEN, p.tabStops[3].leader)

            val layout = WordLayoutEngine.layout(model)
            val laidOutP = layout.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
            val spanned = laidOutP.staticLayout.text as android.text.Spanned
            val tabSpans = spanned.getSpans(0, spanned.length, WordLayoutEngine.WordTabReplacementSpan::class.java)
            assertEquals(3, tabSpans.size)

            val bmp = runBlocking { WordPageRenderer.renderPage("tabsTest", layout, 0, 1.5f) }
            assertNotNull(bmp)
        } finally {
            docFile.delete()
        }
    }

    @Test
    fun legacyDocModel_nestedListsAndSectionHeadersFooters_renderAccurately() {
        val model = WordDocumentModel(
            title = "LegacyFidelity",
            isLegacyDoc = true,
            blocks = listOf(
                WordBlock.Paragraph(
                    runs = listOf(WordTextRun("Top Decimal Item")),
                    listType = WordListType.NUMBERED,
                    listLevel = 0,
                    listNumberFormat = WordListNumberFormat.DECIMAL
                ),
                WordBlock.Paragraph(
                    runs = listOf(WordTextRun("Nested Alpha Item")),
                    listType = WordListType.NUMBERED,
                    listLevel = 1,
                    listNumberFormat = WordListNumberFormat.LOWER_ALPHA
                ),
                WordBlock.Paragraph(
                    runs = listOf(WordTextRun("Nested Roman Item")),
                    listType = WordListType.NUMBERED,
                    listLevel = 2,
                    listNumberFormat = WordListNumberFormat.LOWER_ROMAN
                ),
                WordBlock.PageBreak(),
                WordBlock.Paragraph(runs = listOf(WordTextRun("Page Two Body")))
            ),
            finalSectionProperties = WordSectionProperties(
                differentFirstPage = true,
                firstHeaderContent = WordHeaderFooterContent(
                    paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("First Page Header"))))
                ),
                headerContent = WordHeaderFooterContent(
                    paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Default Header"))))
                ),
                footerContent = WordHeaderFooterContent(
                    paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Page {PAGE} of {NUMPAGES}"))))
                )
            )
        )
        val layout = WordLayoutEngine.layout(model)
        assertEquals(2, layout.pages.size)

        val p0Paras = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
        assertTrue(p0Paras[0].prefix.startsWith("1."))
        assertTrue(p0Paras[1].prefix.startsWith("a."))
        assertTrue(p0Paras[2].prefix.startsWith("i."))
        assertTrue(p0Paras[1].xPt > p0Paras[0].xPt)
        assertTrue(p0Paras[2].xPt > p0Paras[1].xPt)

        val p0Header = layout.pages[0].headerElements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        val p1Header = layout.pages[1].headerElements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        assertEquals("First Page Header", p0Header.block.plainText())
        assertEquals("Default Header", p1Header.block.plainText())

        val bmp0 = runBlocking { WordPageRenderer.renderPage("legTest", layout, 0, 1.5f) }
        val bmp1 = runBlocking { WordPageRenderer.renderPage("legTest", layout, 1, 1.5f) }
        assertNotNull(bmp0)
        assertNotNull(bmp1)
    }
}
