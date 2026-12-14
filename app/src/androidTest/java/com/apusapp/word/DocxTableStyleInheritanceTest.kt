package com.apusapp.word

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class DocxTableStyleInheritanceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun writeSyntheticDocx(file: File, stylesXml: String, documentXml: String) {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            fun put(entryName: String, content: String) {
                zos.putNextEntry(ZipEntry(entryName))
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
                  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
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
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                </Relationships>""".trimIndent()
            )
            put("word/styles.xml", stylesXml)
            put("word/document.xml", documentXml)
        }
    }

    private val sharedStylesXml = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:style w:type="table" w:styleId="BaseGrid">
            <w:name w:val="Base Grid"/>
            <w:tblPr>
              <w:tblBorders>
                <w:top w:val="single" w:sz="8" w:space="0" w:color="DC2626"/>
                <w:left w:val="dashed" w:sz="12" w:space="0" w:color="2563EB"/>
                <w:bottom w:val="double" w:sz="16" w:space="0" w:color="16A34A"/>
                <w:right w:val="dotted" w:sz="4" w:space="0" w:color="9333EA"/>
                <w:insideH w:val="single" w:sz="6" w:space="0" w:color="EA580C"/>
                <w:insideV w:val="dashed" w:sz="10" w:space="0" w:color="0891B2"/>
              </w:tblBorders>
            </w:tblPr>
          </w:style>
          <w:style w:type="table" w:styleId="ChildGrid">
            <w:name w:val="Child Grid"/>
            <w:basedOn w:val="BaseGrid"/>
            <w:tblPr>
              <w:tblBorders>
                <w:top w:val="double" w:sz="12" w:space="0" w:color="B91C1C"/>
              </w:tblBorders>
            </w:tblPr>
            <w:tblStylePr w:type="firstRow">
              <w:tcPr>
                <w:shd w:val="clear" w:color="auto" w:fill="DBEAFE"/>
                <w:tcBorders>
                  <w:bottom w:val="double" w:sz="16" w:space="0" w:color="1D4ED8"/>
                </w:tcBorders>
              </w:tcPr>
            </w:tblStylePr>
            <w:tblStylePr w:type="lastRow">
              <w:tcPr>
                <w:tcBorders>
                  <w:top w:val="single" w:sz="12" w:space="0" w:color="15803D"/>
                </w:tcBorders>
              </w:tcPr>
            </w:tblStylePr>
            <w:tblStylePr w:type="firstCol">
              <w:tcPr>
                <w:tcBorders>
                  <w:right w:val="dotted" w:sz="8" w:space="0" w:color="7C3AED"/>
                </w:tcBorders>
              </w:tcPr>
            </w:tblStylePr>
            <w:tblStylePr w:type="lastCol">
              <w:tcPr>
                <w:tcBorders>
                  <w:left w:val="dashed" w:sz="8" w:space="0" w:color="BE123C"/>
                </w:tcBorders>
              </w:tcPr>
            </w:tblStylePr>
          </w:style>
          <w:style w:type="table" w:styleId="NestedStyle">
            <w:name w:val="Nested Style"/>
            <w:tblPr>
              <w:tblBorders>
                <w:top w:val="dotted" w:sz="8" w:space="0" w:color="0F766E"/>
                <w:bottom w:val="dotted" w:sz="8" w:space="0" w:color="0F766E"/>
                <w:left w:val="dotted" w:sz="8" w:space="0" w:color="0F766E"/>
                <w:right w:val="dotted" w:sz="8" w:space="0" w:color="0F766E"/>
                <w:insideH w:val="none"/>
                <w:insideV w:val="single" w:sz="4" w:space="0" w:color="0F766E"/>
              </w:tblBorders>
            </w:tblPr>
          </w:style>
        </w:styles>
    """.trimIndent()

    @Test
    fun parseTable_resolvesInheritedBordersDirectOverridesNoneAndNestedStyles() {
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="BaseGrid"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>A2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>B2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>

                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="BaseGrid"/>
                    <w:tblBorders>
                      <w:top w:val="dotted" w:sz="24" w:space="0" w:color="111827"/>
                      <w:bottom w:val="none"/>
                    </w:tblBorders>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Override</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>

                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="ChildGrid"/>
                    <w:tblLook w:val="01E0" w:firstRow="1" w:lastRow="1" w:firstColumn="1" w:lastColumn="1"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc>
                      <w:tcPr>
                        <w:tcBorders>
                          <w:bottom w:val="single" w:sz="4" w:space="0" w:color="000000"/>
                        </w:tcBorders>
                      </w:tcPr>
                      <w:p><w:r><w:t>HeaderFirstCol</w:t></w:r></w:p>
                    </w:tc>
                    <w:tc><w:p><w:r><w:t>HeaderMid</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>HeaderLastCol</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc>
                      <w:p><w:r><w:t>LastRowFirstCol</w:t></w:r></w:p>
                      <w:tbl>
                        <w:tblPr>
                          <w:tblStyle w:val="NestedStyle"/>
                        </w:tblPr>
                        <w:tr>
                          <w:tc><w:p><w:r><w:t>N1</w:t></w:r></w:p></w:tc>
                          <w:tc><w:p><w:r><w:t>N2</w:t></w:r></w:p></w:tc>
                        </w:tr>
                      </w:tbl>
                    </w:tc>
                    <w:tc><w:p><w:r><w:t>LastRowMid</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>LastRowLastCol</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val docxFile = File(context.cacheDir, "table_style_inheritance.docx")
        writeSyntheticDocx(docxFile, sharedStylesXml, docXml)
        val parsed = DocxParser.parse(docxFile, context.cacheDir).getOrThrow()
        val tables = parsed.blocks.filterIsInstance<WordBlock.Table>()
        assertEquals(3, tables.size)

        // Table 1: Inherited BaseGrid borders
        val t1 = tables[0]
        assertTrue(t1.hasBorders)
        assertEquals(WordBorderStyle.SINGLE, t1.outerBorders?.top?.style)
        assertEquals(0xFFDC2626L, t1.outerBorders?.top?.colorArgb)
        assertEquals(1.0f, t1.outerBorders?.top?.widthPt ?: 0f, 0.01f)
        assertEquals(WordBorderStyle.DASHED, t1.outerBorders?.left?.style)
        assertEquals(0xFF2563EBL, t1.outerBorders?.left?.colorArgb)
        assertEquals(WordBorderStyle.DOUBLE, t1.outerBorders?.bottom?.style)
        assertEquals(0xFF16A34AL, t1.outerBorders?.bottom?.colorArgb)
        assertEquals(WordBorderStyle.DOTTED, t1.outerBorders?.right?.style)
        assertEquals(0xFF9333EAL, t1.outerBorders?.right?.colorArgb)
        assertEquals(WordBorderStyle.SINGLE, t1.insideHBorder?.style)
        assertEquals(0xFFEA580CL, t1.insideHBorder?.colorArgb)
        assertEquals(WordBorderStyle.DASHED, t1.insideVBorder?.style)
        assertEquals(0xFF0891B2L, t1.insideVBorder?.colorArgb)

        // Table 2: Direct override + explicit none
        val t2 = tables[1]
        assertEquals(WordBorderStyle.DOTTED, t2.outerBorders?.top?.style)
        assertEquals(0xFF111827L, t2.outerBorders?.top?.colorArgb)
        assertEquals(3.0f, t2.outerBorders?.top?.widthPt ?: 0f, 0.01f)
        assertEquals(WordBorderStyle.NONE, t2.outerBorders?.bottom?.style)
        assertEquals(WordBorderStyle.DASHED, t2.outerBorders?.left?.style)
        assertEquals(WordBorderStyle.DOTTED, t2.outerBorders?.right?.style)
        assertEquals(WordBorderStyle.SINGLE, t2.insideHBorder?.style)
        assertEquals(WordBorderStyle.DASHED, t2.insideVBorder?.style)

        // Table 3: ChildGrid (basedOn BaseGrid) + conditionals + nested table
        val t3 = tables[2]
        assertEquals(WordBorderStyle.DOUBLE, t3.outerBorders?.top?.style)
        assertEquals(0xFFB91C1CL, t3.outerBorders?.top?.colorArgb)
        assertEquals(WordBorderStyle.DASHED, t3.outerBorders?.left?.style)
        assertEquals(WordBorderStyle.SINGLE, t3.insideHBorder?.style)

        val r0c0 = t3.rows[0].cells[0]
        assertEquals(0xFFDBEAFEL, r0c0.backgroundColorArgb)
        assertEquals(WordBorderStyle.SINGLE, r0c0.borders?.bottom?.style)
        assertEquals(0xFF000000L, r0c0.borders?.bottom?.colorArgb)
        assertEquals(WordBorderStyle.DOTTED, r0c0.borders?.right?.style)

        val r0c1 = t3.rows[0].cells[1]
        assertEquals(0xFFDBEAFEL, r0c1.backgroundColorArgb)
        assertEquals(WordBorderStyle.DOUBLE, r0c1.borders?.bottom?.style)
        assertEquals(0xFF1D4ED8L, r0c1.borders?.bottom?.colorArgb)

        val r0c2 = t3.rows[0].cells[2]
        assertEquals(WordBorderStyle.DOUBLE, r0c2.borders?.bottom?.style)
        assertEquals(WordBorderStyle.DASHED, r0c2.borders?.left?.style)

        val r1c0 = t3.rows[1].cells[0]
        assertEquals(WordBorderStyle.SINGLE, r1c0.borders?.top?.style)
        assertEquals(0xFF15803DL, r1c0.borders?.top?.colorArgb)
        assertEquals(WordBorderStyle.DOTTED, r1c0.borders?.right?.style)

        assertEquals(1, r1c0.nestedTables.size)
        val nested = r1c0.nestedTables[0]
        assertEquals(WordBorderStyle.DOTTED, nested.outerBorders?.top?.style)
        assertEquals(0xFF0F766EL, nested.outerBorders?.top?.colorArgb)
        assertEquals(WordBorderStyle.NONE, nested.insideHBorder?.style)
        assertEquals(WordBorderStyle.SINGLE, nested.insideVBorder?.style)
    }

    @Test
    fun inheritedTableBorders_exportReopenAndRenderVisibly() = runBlocking {
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="ChildGrid"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>H1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>H2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>R1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val inFile = File(context.cacheDir, "style_inherit_in.docx")
        writeSyntheticDocx(inFile, sharedStylesXml, documentXml)

        val loaded = WordDocumentRepository.loadWordDocument(inFile, context.cacheDir).getOrThrow()
        val table = loaded.blocks.filterIsInstance<WordBlock.Table>().single()
        assertEquals(WordBorderStyle.DOUBLE, table.outerBorders?.top?.style)
        assertEquals(0xFFB91C1CL, table.outerBorders?.top?.colorArgb)
        assertEquals(WordBorderStyle.SINGLE, table.insideHBorder?.style)
        assertEquals(WordBorderStyle.DASHED, table.insideVBorder?.style)
        assertEquals(0xFFDBEAFEL, table.rows[0].cells[0].backgroundColorArgb)
        assertEquals(WordBorderStyle.DOUBLE, table.rows[0].cells[1].borders?.bottom?.style)

        val outFile = File(context.cacheDir, "style_inherit_out.docx")
        DocxWriter.writeDocx(loaded.copy(docxSnapshot = null), outFile).getOrThrow()

        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val reopenedTable = reopened.blocks.filterIsInstance<WordBlock.Table>().single()
        assertEquals(WordBorderStyle.DOUBLE, reopenedTable.outerBorders?.top?.style)
        assertEquals(0xFFB91C1CL, reopenedTable.outerBorders?.top?.colorArgb)
        assertEquals(WordBorderStyle.SINGLE, reopenedTable.insideHBorder?.style)
        assertEquals(WordBorderStyle.DASHED, reopenedTable.insideVBorder?.style)

        val layout = WordLayoutEngine.layout(reopened)
        assertTrue(layout.pages.isNotEmpty())

        val bmp = WordPageRenderer.renderPage("style_inherit_out", layout, 0, 1.5f)
        assertNotNull(bmp)
        bmp!!
        var hasNonWhite = false
        val w = bmp.width
        val h = bmp.height
        for (y in 0 until h step 4) {
            for (x in 0 until w step 4) {
                if (bmp.getPixel(x, y) != android.graphics.Color.WHITE) {
                    hasNonWhite = true
                    break
                }
            }
            if (hasNonWhite) break
        }
        assertTrue("Rendered table with inherited borders should draw non-white pixels", hasNonWhite)
    }

    @Test
    fun parseTable_appliesHorizontalVerticalBandingPrecedenceTblLookAndNestedTables() = runBlocking {
        val bandingStylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="table" w:styleId="HorzBandStyle">
                <w:name w:val="Horz Band"/>
                <w:tblStylePr w:type="band1Horz">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="F1F5F9"/>
                    <w:tcBorders>
                      <w:bottom w:val="single" w:sz="4" w:space="0" w:color="94A3B8"/>
                    </w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Horz">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="E2E8F0"/>
                    <w:tcBorders>
                      <w:bottom w:val="dashed" w:sz="4" w:space="0" w:color="64748B"/>
                    </w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="VertBandStyle">
                <w:name w:val="Vert Band"/>
                <w:tblStylePr w:type="band1Vert">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="ECFDF5"/>
                    <w:tcBorders>
                      <w:right w:val="dotted" w:sz="4" w:space="0" w:color="10B981"/>
                    </w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Vert">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="D1FAE5"/>
                  </w:tcPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="CombinedBandStyle">
                <w:name w:val="Combined Band"/>
                <w:tblStylePr w:type="firstRow">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="1D4ED8"/>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastRow">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="15803D"/>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="firstCol">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="7C3AED"/>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastCol">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="BE123C"/>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band1Horz">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="FEF3C7"/>
                    <w:tcBorders>
                      <w:bottom w:val="single" w:sz="6" w:space="0" w:color="D97706"/>
                    </w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Horz">
                  <w:tcPr>
                    <w:tcBorders>
                      <w:bottom w:val="double" w:sz="6" w:space="0" w:color="B45309"/>
                    </w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band1Vert">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="E0F2FE"/>
                    <w:tcBorders>
                      <w:right w:val="dashed" w:sz="4" w:space="0" w:color="0284C7"/>
                    </w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Vert">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="BAE6FD"/>
                  </w:tcPr>
                </w:tblStylePr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="HorzBandStyle"/></w:tblPr>
                  <w:tr><w:tc><w:p><w:r><w:t>H0</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>H1</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>H2</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>

                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="VertBandStyle"/></w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>V0</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>V1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>V2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>

                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="CombinedBandStyle"/>
                    <w:tblLook w:firstRow="1" w:lastRow="1" w:firstColumn="1" w:lastColumn="1" w:noHBand="0" w:noVBand="0"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>R0C0</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R0C1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R0C2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R0C3</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>R1C0</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R1C1</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="EF4444"/></w:tcPr>
                      <w:p><w:r><w:t>R1C2Direct</w:t></w:r></w:p>
                    </w:tc>
                    <w:tc><w:p><w:r><w:t>R1C3</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>R2C0</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:p><w:r><w:t>R2C1</w:t></w:r></w:p>
                      <w:tbl>
                        <w:tblPr>
                          <w:tblStyle w:val="HorzBandStyle"/>
                          <w:tblLook w:noHBand="0"/>
                        </w:tblPr>
                        <w:tr><w:tc><w:p><w:r><w:t>N0</w:t></w:r></w:p></w:tc></w:tr>
                        <w:tr><w:tc><w:p><w:r><w:t>N1</w:t></w:r></w:p></w:tc></w:tr>
                      </w:tbl>
                    </w:tc>
                    <w:tc><w:p><w:r><w:t>R2C2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R2C3</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>R3C0</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R3C1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R3C2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R3C3</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>

                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="CombinedBandStyle"/>
                    <w:tblLook w:val="0600" w:firstRow="0" w:lastRow="0" w:firstColumn="0" w:lastColumn="0" w:noHBand="1" w:noVBand="1"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>D0</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>D1</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>D2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>D3</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val inFile = File(context.cacheDir, "table_banding_in.docx")
        writeSyntheticDocx(inFile, bandingStylesXml, docXml)

        val parsed = DocxParser.parse(inFile, context.cacheDir).getOrThrow()
        val tables = parsed.blocks.filterIsInstance<WordBlock.Table>()
        assertEquals(4, tables.size)

        val t1 = tables[0]
        assertEquals(0xFFF1F5F9L, t1.rows[0].cells[0].backgroundColorArgb)
        assertEquals(WordBorderStyle.SINGLE, t1.rows[0].cells[0].borders?.bottom?.style)
        assertEquals(0xFFE2E8F0L, t1.rows[1].cells[0].backgroundColorArgb)
        assertEquals(WordBorderStyle.DASHED, t1.rows[1].cells[0].borders?.bottom?.style)
        assertEquals(0xFFF1F5F9L, t1.rows[2].cells[0].backgroundColorArgb)

        val t2 = tables[1]
        assertEquals(0xFFECFDF5L, t2.rows[0].cells[0].backgroundColorArgb)
        assertEquals(WordBorderStyle.DOTTED, t2.rows[0].cells[0].borders?.right?.style)
        assertEquals(0xFFD1FAE5L, t2.rows[0].cells[1].backgroundColorArgb)
        assertEquals(0xFFECFDF5L, t2.rows[0].cells[2].backgroundColorArgb)

        val t3 = tables[2]
        assertEquals(0xFF1D4ED8L, t3.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFF1D4ED8L, t3.rows[0].cells[1].backgroundColorArgb)
        assertEquals(0xFF7C3AEDL, t3.rows[1].cells[0].backgroundColorArgb)
        assertEquals(0xFFFEF3C7L, t3.rows[1].cells[1].backgroundColorArgb)
        assertEquals(WordBorderStyle.SINGLE, t3.rows[1].cells[1].borders?.bottom?.style)
        assertEquals(WordBorderStyle.DASHED, t3.rows[1].cells[1].borders?.right?.style)
        assertEquals(0xFFEF4444L, t3.rows[1].cells[2].backgroundColorArgb)
        assertEquals(0xFFBE123CL, t3.rows[1].cells[3].backgroundColorArgb)
        assertEquals(0xFFE0F2FEL, t3.rows[2].cells[1].backgroundColorArgb)
        assertEquals(WordBorderStyle.DOUBLE, t3.rows[2].cells[1].borders?.bottom?.style)
        assertEquals(WordBorderStyle.DASHED, t3.rows[2].cells[1].borders?.right?.style)
        assertEquals(0xFF15803DL, t3.rows[3].cells[0].backgroundColorArgb)
        assertEquals(0xFF15803DL, t3.rows[3].cells[3].backgroundColorArgb)

        val nested = t3.rows[2].cells[1].nestedTables.single()
        assertEquals(0xFFF1F5F9L, nested.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFFE2E8F0L, nested.rows[1].cells[0].backgroundColorArgb)

        val t4 = tables[3]
        assertNull(t4.rows[0].cells[0].backgroundColorArgb)
        assertNull(t4.rows[1].cells[1].backgroundColorArgb)

        val outFile = File(context.cacheDir, "table_banding_out.docx")
        DocxWriter.writeDocx(parsed.copy(docxSnapshot = null), outFile).getOrThrow()
        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val reopenedTables = reopened.blocks.filterIsInstance<WordBlock.Table>()
        assertEquals(4, reopenedTables.size)
        assertEquals(0xFFFEF3C7L, reopenedTables[2].rows[1].cells[1].backgroundColorArgb)
        assertEquals(0xFFEF4444L, reopenedTables[2].rows[1].cells[2].backgroundColorArgb)
        assertNull(reopenedTables[3].rows[0].cells[0].backgroundColorArgb)

        val layout = WordLayoutEngine.layout(reopened)
        assertTrue(layout.pages.isNotEmpty())
        val bmp = WordPageRenderer.renderPage("table_banding_out", layout, 0, 1.5f)
        assertNotNull(bmp)
    }

    @Test
    fun parseTable_appliesCustomRowAndColBandSizesWithFirstLastNoBandAndNestedTables() = runBlocking {
        val customBandStylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="table" w:styleId="RowBand2">
                <w:name w:val="Row Band 2"/>
                <w:tblPr><w:tblStyleRowBandSize w:val="2"/></w:tblPr>
                <w:tblStylePr w:type="band1Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="F1F5F9"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="E2E8F0"/></w:tcPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="RowBand3">
                <w:name w:val="Row Band 3"/>
                <w:tblPr><w:tblStyleRowBandSize w:val="3"/></w:tblPr>
                <w:tblStylePr w:type="band1Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="FEF3C7"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="FDE68A"/></w:tcPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="ColBand2">
                <w:name w:val="Col Band 2"/>
                <w:tblPr><w:tblStyleColBandSize w:val="2"/></w:tblPr>
                <w:tblStylePr w:type="band1Vert">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="ECFDF5"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Vert">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="A7F3D0"/></w:tcPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="ColBand3">
                <w:name w:val="Col Band 3"/>
                <w:tblPr><w:tblStyleColBandSize w:val="3"/></w:tblPr>
                <w:tblStylePr w:type="band1Vert">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="E0F2FE"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Vert">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="BAE6FD"/></w:tcPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="CombinedCustomBand">
                <w:name w:val="Combined Custom Band"/>
                <w:tblPr>
                  <w:tblStyleRowBandSize w:val="2"/>
                  <w:tblStyleColBandSize w:val="2"/>
                </w:tblPr>
                <w:tblStylePr w:type="firstRow">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="1D4ED8"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastRow">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="15803D"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="firstCol">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="7C3AED"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastCol">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="BE123C"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band1Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="FEF3C7"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Horz">
                  <w:tcPr><w:tcBorders><w:bottom w:val="dashed" w:sz="4" w:space="0" w:color="B45309"/></w:tcBorders></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band1Vert">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="E0F2FE"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Vert">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="BAE6FD"/></w:tcPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="InvalidBandSizeFallback">
                <w:name w:val="Invalid Band Size"/>
                <w:tblPr>
                  <w:tblStyleRowBandSize w:val="0"/>
                  <w:tblStyleColBandSize w:val="-2"/>
                </w:tblPr>
                <w:tblStylePr w:type="band1Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="F1F5F9"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band2Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="E2E8F0"/></w:tcPr>
                </w:tblStylePr>
              </w:style>
            </w:styles>
        """.trimIndent()

        fun rowXml(cols: Int, prefix: String): String {
            val cells = (0 until cols).joinToString("") { c ->
                "<w:tc><w:p><w:r><w:t>${prefix}C$c</w:t></w:r></w:p></w:tc>"
            }
            return "<w:tr>$cells</w:tr>"
        }

        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="RowBand2"/></w:tblPr>
                  ${(0 until 5).joinToString("") { rowXml(1, "RB2R$it") }}
                </w:tbl>

                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="RowBand3"/></w:tblPr>
                  ${(0 until 7).joinToString("") { rowXml(1, "RB3R$it") }}
                </w:tbl>

                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="ColBand2"/></w:tblPr>
                  ${rowXml(5, "CB2")}
                </w:tbl>

                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="ColBand3"/></w:tblPr>
                  ${rowXml(7, "CB3")}
                </w:tbl>

                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="CombinedCustomBand"/>
                    <w:tblLook w:firstRow="1" w:lastRow="1" w:firstColumn="1" w:lastColumn="1" w:noHBand="0" w:noVBand="0"/>
                  </w:tblPr>
                  ${rowXml(6, "R0")}
                  ${rowXml(6, "R1")}
                  ${rowXml(6, "R2")}
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>R3C0</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:p><w:r><w:t>R3C1</w:t></w:r></w:p>
                      <w:tbl>
                        <w:tblPr><w:tblStyle w:val="RowBand3"/></w:tblPr>
                        ${(0 until 4).joinToString("") { rowXml(1, "NR$it") }}
                      </w:tbl>
                    </w:tc>
                    <w:tc><w:p><w:r><w:t>R3C2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R3C3</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R3C4</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R3C5</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  ${rowXml(6, "R4")}
                  ${rowXml(6, "R5")}
                </w:tbl>

                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="CombinedCustomBand"/>
                    <w:tblLook w:firstRow="0" w:lastRow="0" w:firstColumn="0" w:lastColumn="0" w:noHBand="1" w:noVBand="1"/>
                  </w:tblPr>
                  ${(0 until 3).joinToString("") { rowXml(3, "NB$it") }}
                </w:tbl>

                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="InvalidBandSizeFallback"/></w:tblPr>
                  ${(0 until 3).joinToString("") { rowXml(1, "Inv$it") }}
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val inFile = File(context.cacheDir, "custom_band_sizes_in.docx")
        writeSyntheticDocx(inFile, customBandStylesXml, docXml)

        val parsed = DocxParser.parse(inFile, context.cacheDir).getOrThrow()
        val tables = parsed.blocks.filterIsInstance<WordBlock.Table>()
        assertEquals(7, tables.size)

        val t1 = tables[0]
        assertEquals(0xFFF1F5F9L, t1.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFFF1F5F9L, t1.rows[1].cells[0].backgroundColorArgb)
        assertEquals(0xFFE2E8F0L, t1.rows[2].cells[0].backgroundColorArgb)
        assertEquals(0xFFE2E8F0L, t1.rows[3].cells[0].backgroundColorArgb)
        assertEquals(0xFFF1F5F9L, t1.rows[4].cells[0].backgroundColorArgb)

        val t2 = tables[1]
        assertEquals(0xFFFEF3C7L, t2.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFFFEF3C7L, t2.rows[2].cells[0].backgroundColorArgb)
        assertEquals(0xFFFDE68AL, t2.rows[3].cells[0].backgroundColorArgb)
        assertEquals(0xFFFDE68AL, t2.rows[5].cells[0].backgroundColorArgb)
        assertEquals(0xFFFEF3C7L, t2.rows[6].cells[0].backgroundColorArgb)

        val t3 = tables[2]
        assertEquals(0xFFECFDF5L, t3.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFFECFDF5L, t3.rows[0].cells[1].backgroundColorArgb)
        assertEquals(0xFFA7F3D0L, t3.rows[0].cells[2].backgroundColorArgb)
        assertEquals(0xFFA7F3D0L, t3.rows[0].cells[3].backgroundColorArgb)
        assertEquals(0xFFECFDF5L, t3.rows[0].cells[4].backgroundColorArgb)

        val t4 = tables[3]
        assertEquals(0xFFE0F2FEL, t4.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFFE0F2FEL, t4.rows[0].cells[2].backgroundColorArgb)
        assertEquals(0xFFBAE6FDL, t4.rows[0].cells[3].backgroundColorArgb)
        assertEquals(0xFFBAE6FDL, t4.rows[0].cells[5].backgroundColorArgb)
        assertEquals(0xFFE0F2FEL, t4.rows[0].cells[6].backgroundColorArgb)

        val t5 = tables[4]
        assertEquals(0xFF1D4ED8L, t5.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFF7C3AEDL, t5.rows[1].cells[0].backgroundColorArgb)
        assertEquals(0xFFBE123CL, t5.rows[1].cells[5].backgroundColorArgb)
        assertEquals(0xFFFEF3C7L, t5.rows[1].cells[1].backgroundColorArgb)
        assertEquals(0xFFFEF3C7L, t5.rows[2].cells[3].backgroundColorArgb)
        assertEquals(0xFFE0F2FEL, t5.rows[3].cells[1].backgroundColorArgb)
        assertEquals(0xFFE0F2FEL, t5.rows[3].cells[2].backgroundColorArgb)
        assertEquals(0xFFBAE6FDL, t5.rows[3].cells[3].backgroundColorArgb)
        assertEquals(0xFFBAE6FDL, t5.rows[4].cells[4].backgroundColorArgb)
        assertEquals(WordBorderStyle.DASHED, t5.rows[3].cells[1].borders?.bottom?.style)
        assertEquals(0xFF15803DL, t5.rows[5].cells[2].backgroundColorArgb)

        val nested = t5.rows[3].cells[1].nestedTables.single()
        assertEquals(0xFFFEF3C7L, nested.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFFFEF3C7L, nested.rows[2].cells[0].backgroundColorArgb)
        assertEquals(0xFFFDE68AL, nested.rows[3].cells[0].backgroundColorArgb)

        assertNull(tables[5].rows[1].cells[1].backgroundColorArgb)

        val t7 = tables[6]
        assertEquals(0xFFF1F5F9L, t7.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFFE2E8F0L, t7.rows[1].cells[0].backgroundColorArgb)
        assertEquals(0xFFF1F5F9L, t7.rows[2].cells[0].backgroundColorArgb)

        val outFile = File(context.cacheDir, "custom_band_sizes_out.docx")
        DocxWriter.writeDocx(parsed.copy(docxSnapshot = null), outFile).getOrThrow()
        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val reopenedT5 = reopened.blocks.filterIsInstance<WordBlock.Table>()[4]
        assertEquals(0xFFFEF3C7L, reopenedT5.rows[1].cells[1].backgroundColorArgb)
        assertEquals(0xFFBAE6FDL, reopenedT5.rows[3].cells[3].backgroundColorArgb)

        val layout = WordLayoutEngine.layout(reopened)
        assertTrue(layout.pages.isNotEmpty())
        val bmp = WordPageRenderer.renderPage("custom_band_sizes_out", layout, 0, 1.5f)
        assertNotNull(bmp)
    }

    @Test
    fun parseTable_appliesCornerCellStylesWithMergesPrecedenceTblLookAndNestedTables() = runBlocking {
        val cornerStylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="table" w:styleId="FourCornerStyle">
                <w:name w:val="Four Corner Style"/>
                <w:tblPr><w:tblStyleRowBandSize w:val="2"/></w:tblPr>
                <w:tblStylePr w:type="firstRow">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="DBEAFE"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastRow">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="DCFCE7"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="firstCol">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="EDE9FE"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastCol">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="FFE4E6"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band1Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="F1F5F9"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="nwCell">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="DC2626"/>
                    <w:tcBorders><w:top w:val="double" w:sz="12" w:space="0" w:color="991B1B"/></w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="neCell">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="2563EB"/>
                    <w:tcBorders><w:right w:val="dashed" w:sz="8" w:space="0" w:color="1E40AF"/></w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="swCell">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="16A34A"/>
                    <w:tcBorders><w:left w:val="dotted" w:sz="8" w:space="0" w:color="166534"/></w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="seCell">
                  <w:tcPr>
                    <w:shd w:val="clear" w:color="auto" w:fill="9333EA"/>
                    <w:tcBorders><w:bottom w:val="single" w:sz="16" w:space="0" w:color="6B21A8"/></w:tcBorders>
                  </w:tcPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="TwoCornerStyle">
                <w:name w:val="Two Corner Style"/>
                <w:tblStylePr w:type="nwCell">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="F59E0B"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="seCell">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="0D9488"/></w:tcPr>
                </w:tblStylePr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <!-- Table 1: 4 corners + first/last row/col + direct cell override on NE -->
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="FourCornerStyle"/>
                    <w:tblLook w:firstRow="1" w:lastRow="1" w:firstColumn="1" w:lastColumn="1"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>NW</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>TopMid</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="111827"/></w:tcPr>
                      <w:p><w:r><w:t>NEDirect</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>MidLeft</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Center</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>MidRight</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>SW</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>BotMid</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>SE</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>

                <!-- Table 2: Two corners only -->
                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="TwoCornerStyle"/></w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>NW2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>NE2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>SW2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>SE2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>

                <!-- Table 3: Merged corners (gridSpan on top-right, vMerge on bottom-right) + nested table -->
                <w:tbl>
                  <w:tblPr><w:tblStyle w:val="FourCornerStyle"/></w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>NW3</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:gridSpan w:val="2"/></w:tcPr>
                      <w:p><w:r><w:t>MergedNE</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Mid3</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:p><w:r><w:t>NestedHost</w:t></w:r></w:p>
                      <w:tbl>
                        <w:tblPr><w:tblStyle w:val="TwoCornerStyle"/></w:tblPr>
                        <w:tr>
                          <w:tc><w:p><w:r><w:t>NNW</w:t></w:r></w:p></w:tc>
                          <w:tc><w:p><w:r><w:t>NNE</w:t></w:r></w:p></w:tc>
                        </w:tr>
                        <w:tr>
                          <w:tc><w:p><w:r><w:t>NSW</w:t></w:r></w:p></w:tc>
                          <w:tc><w:p><w:r><w:t>NSE</w:t></w:r></w:p></w:tc>
                        </w:tr>
                      </w:tbl>
                    </w:tc>
                    <w:tc>
                      <w:tcPr><w:vMerge w:val="restart"/></w:tcPr>
                      <w:p><w:r><w:t>MergedSERestart</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>SW3</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Bot3</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:vMerge/></w:tcPr>
                      <w:p/>
                    </w:tc>
                  </w:tr>
                </w:tbl>

                <!-- Table 4: tblLook disables lastRow and lastColumn -> only nwCell applies -->
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="FourCornerStyle"/>
                    <w:tblLook w:firstRow="1" w:lastRow="0" w:firstColumn="1" w:lastColumn="0"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>NW4</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>NE4</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>SW4</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>SE4</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val inFile = File(context.cacheDir, "corner_styles_in.docx")
        writeSyntheticDocx(inFile, cornerStylesXml, docXml)

        val parsed = DocxParser.parse(inFile, context.cacheDir).getOrThrow()
        val tables = parsed.blocks.filterIsInstance<WordBlock.Table>()
        assertEquals(4, tables.size)

        // Table 1: 4 corners + precedence + direct override
        val t1 = tables[0]
        assertEquals(0xFFDC2626L, t1.rows[0].cells[0].backgroundColorArgb) // nwCell
        assertEquals(WordBorderStyle.DOUBLE, t1.rows[0].cells[0].borders?.top?.style)
        assertEquals(0xFFDBEAFEL, t1.rows[0].cells[1].backgroundColorArgb) // firstRow
        assertEquals(0xFF111827L, t1.rows[0].cells[2].backgroundColorArgb) // direct overrides neCell
        assertEquals(WordBorderStyle.DASHED, t1.rows[0].cells[2].borders?.right?.style) // neCell border still applies when direct tcBorders is null
        assertEquals(0xFFEDE9FEL, t1.rows[1].cells[0].backgroundColorArgb) // firstCol
        assertEquals(0xFFF1F5F9L, t1.rows[1].cells[1].backgroundColorArgb) // band1Horz
        assertEquals(0xFFFFE4E6L, t1.rows[1].cells[2].backgroundColorArgb) // lastCol
        assertEquals(0xFF16A34AL, t1.rows[2].cells[0].backgroundColorArgb) // swCell
        assertEquals(WordBorderStyle.DOTTED, t1.rows[2].cells[0].borders?.left?.style)
        assertEquals(0xFFDCFCE7L, t1.rows[2].cells[1].backgroundColorArgb) // lastRow
        assertEquals(0xFF9333EAL, t1.rows[2].cells[2].backgroundColorArgb) // seCell
        assertEquals(WordBorderStyle.SINGLE, t1.rows[2].cells[2].borders?.bottom?.style)

        // Table 2: Two corners only
        val t2 = tables[1]
        assertEquals(0xFFF59E0BL, t2.rows[0].cells[0].backgroundColorArgb)
        assertNull(t2.rows[0].cells[1].backgroundColorArgb)
        assertNull(t2.rows[1].cells[0].backgroundColorArgb)
        assertEquals(0xFF0D9488L, t2.rows[1].cells[1].backgroundColorArgb)

        // Table 3: Merged corners + nested table
        val t3 = tables[2]
        assertEquals(0xFFDC2626L, t3.rows[0].cells[0].backgroundColorArgb) // NW
        assertEquals(0xFF2563EBL, t3.rows[0].cells[1].backgroundColorArgb) // Merged NE via gridSpan=2
        assertEquals(0xFF9333EAL, t3.rows[1].cells[2].backgroundColorArgb) // Merged SE via vMerge restart->continue
        assertEquals(0xFF16A34AL, t3.rows[2].cells[0].backgroundColorArgb) // SW

        val nested = t3.rows[1].cells[1].nestedTables.single()
        assertEquals(0xFFF59E0BL, nested.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFF0D9488L, nested.rows[1].cells[1].backgroundColorArgb)

        // Table 4: tblLook suppresses neCell, swCell, seCell; keeps nwCell
        val t4 = tables[3]
        assertEquals(0xFFDC2626L, t4.rows[0].cells[0].backgroundColorArgb) // nwCell
        assertEquals(0xFFDBEAFEL, t4.rows[0].cells[1].backgroundColorArgb) // firstRow (not neCell)
        assertEquals(0xFFEDE9FEL, t4.rows[1].cells[0].backgroundColorArgb) // firstCol (not swCell)
        assertEquals(0xFFF1F5F9L, t4.rows[1].cells[1].backgroundColorArgb) // band1Horz (not seCell)

        // Export, reopen, layout, and render verification
        val outFile = File(context.cacheDir, "corner_styles_out.docx")
        DocxWriter.writeDocx(parsed.copy(docxSnapshot = null), outFile).getOrThrow()
        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val reopenedT1 = reopened.blocks.filterIsInstance<WordBlock.Table>()[0]
        assertEquals(0xFFDC2626L, reopenedT1.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFF9333EAL, reopenedT1.rows[2].cells[2].backgroundColorArgb)

        val layout = WordLayoutEngine.layout(reopened)
        assertTrue(layout.pages.isNotEmpty())
        val bmp = WordPageRenderer.renderPage("corner_styles_out", layout, 0, 1.5f)
        assertNotNull(bmp)
    }

    @Test
    fun parseTable_appliesConditionalTblBordersInsideTblStylePrWithPrecedenceMergesAndNestedTables() = runBlocking {
        val condTblBordersStylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="table" w:styleId="CondTblBordersStyle">
                <w:name w:val="Cond Tbl Borders"/>
                <w:tblPr>
                  <w:tblStyleRowBandSize w:val="2"/>
                  <w:tblBorders>
                    <w:top w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
                    <w:bottom w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
                    <w:left w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
                    <w:right w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
                  </w:tblBorders>
                </w:tblPr>
                <w:tblStylePr w:type="firstRow">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:top w:val="double" w:sz="12" w:space="0" w:color="DC2626"/>
                      <w:bottom w:val="single" w:sz="16" w:space="0" w:color="2563EB"/>
                      <w:left w:val="dashed" w:sz="8" w:space="0" w:color="16A34A"/>
                      <w:right w:val="dotted" w:sz="4" w:space="0" w:color="9333EA"/>
                      <w:insideV w:val="dashed" w:sz="6" w:space="0" w:color="EA580C"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastRow">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:top w:val="single" w:sz="8" w:space="0" w:color="15803D"/>
                      <w:bottom w:val="double" w:sz="16" w:space="0" w:color="166534"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="firstCol">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:left w:val="single" w:sz="12" w:space="0" w:color="7C3AED"/>
                      <w:insideH w:val="dotted" w:sz="6" w:space="0" w:color="6D28D9"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band1Horz">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:insideH w:val="dashed" w:sz="8" w:space="0" w:color="0891B2"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="nwCell">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:top w:val="dotted" w:sz="16" w:space="0" w:color="B91C1C"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
              </w:style>

              <w:style w:type="table" w:styleId="NestedCondTblBorderStyle">
                <w:name w:val="Nested Cond Tbl Border"/>
                <w:tblStylePr w:type="firstRow">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:bottom w:val="double" w:sz="8" w:space="0" w:color="0F766E"/>
                      <w:insideV w:val="single" w:sz="4" w:space="0" w:color="14B8A6"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <!-- Table 1: Conditional tblBorders with firstRow, lastRow, firstCol, band1Horz (size 2), nwCell, direct cell override, merged cells, and nested table -->
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="CondTblBordersStyle"/>
                    <w:tblLook w:firstRow="1" w:lastRow="1" w:firstColumn="1" w:lastColumn="1" w:noHBand="0" w:noVBand="0"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>NW</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>H2</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr>
                        <w:tcBorders><w:top w:val="single" w:sz="24" w:space="0" w:color="000000"/></w:tcBorders>
                      </w:tcPr>
                      <w:p><w:r><w:t>H3DirectTop</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>B1R1C0</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:p><w:r><w:t>B1R1C1</w:t></w:r></w:p>
                      <w:tbl>
                        <w:tblPr><w:tblStyle w:val="NestedCondTblBorderStyle"/></w:tblPr>
                        <w:tr>
                          <w:tc><w:p><w:r><w:t>NH1</w:t></w:r></w:p></w:tc>
                          <w:tc><w:p><w:r><w:t>NH2</w:t></w:r></w:p></w:tc>
                        </w:tr>
                      </w:tbl>
                    </w:tc>
                    <w:tc>
                      <w:tcPr><w:vMerge w:val="restart"/></w:tcPr>
                      <w:p><w:r><w:t>VMerge</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>B1R2C0</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>B1R2C1</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:vMerge/></w:tcPr>
                      <w:p/>
                    </w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>L0</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:gridSpan w:val="2"/></w:tcPr>
                      <w:p><w:r><w:t>LastSpan</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                </w:tbl>

                <!-- Table 2: Direct tblBorders (including explicit none on top and insideV) must NOT be overridden by conditional tblBorders -->
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="CondTblBordersStyle"/>
                    <w:tblBorders>
                      <w:top w:val="none"/>
                      <w:bottom w:val="single" w:sz="20" w:space="0" w:color="111827"/>
                      <w:insideV w:val="none"/>
                    </w:tblBorders>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>DT1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>DT2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val inFile = File(context.cacheDir, "cond_tbl_borders_in.docx")
        writeSyntheticDocx(inFile, condTblBordersStylesXml, docXml)

        val parsed = DocxParser.parse(inFile, context.cacheDir).getOrThrow()
        val tables = parsed.blocks.filterIsInstance<WordBlock.Table>()
        assertEquals(2, tables.size)

        val t1 = tables[0]
        // Row 0: nwCell overrides firstRow top on (0,0); firstRow sets bottom, left, right, insideV
        assertEquals(WordBorderStyle.DOTTED, t1.rows[0].cells[0].borders?.top?.style)
        assertEquals(0xFFB91C1CL, t1.rows[0].cells[0].borders?.top?.colorArgb)
        assertEquals(WordBorderStyle.SINGLE, t1.rows[0].cells[0].borders?.bottom?.style)
        assertEquals(0xFF2563EBL, t1.rows[0].cells[0].borders?.bottom?.colorArgb)
        assertEquals(WordBorderStyle.DASHED, t1.rows[0].cells[0].borders?.left?.style)
        assertEquals(WordBorderStyle.DASHED, t1.rows[0].cells[0].borders?.right?.style) // firstRow insideV
        assertEquals(0xFFEA580CL, t1.rows[0].cells[0].borders?.right?.colorArgb)

        assertEquals(WordBorderStyle.DOUBLE, t1.rows[0].cells[1].borders?.top?.style) // firstRow top
        assertEquals(WordBorderStyle.DASHED, t1.rows[0].cells[1].borders?.left?.style) // firstRow insideV
        assertEquals(WordBorderStyle.DASHED, t1.rows[0].cells[1].borders?.right?.style) // firstRow insideV

        // (0,2) direct tcBorders.top overrides firstRow top, while firstRow right (dotted) still applies
        assertEquals(WordBorderStyle.SINGLE, t1.rows[0].cells[2].borders?.top?.style)
        assertEquals(0xFF000000L, t1.rows[0].cells[2].borders?.top?.colorArgb)
        assertEquals(WordBorderStyle.DOTTED, t1.rows[0].cells[2].borders?.right?.style)
        assertEquals(0xFF9333EAL, t1.rows[0].cells[2].borders?.right?.colorArgb)

        // Row 1 & 2 (band1Horz size=2): band1Horz insideH on seam between R1 and R2; firstCol overrides insideH & left on C0
        assertEquals(WordBorderStyle.SINGLE, t1.rows[1].cells[0].borders?.left?.style)
        assertEquals(0xFF7C3AEDL, t1.rows[1].cells[0].borders?.left?.colorArgb)
        assertEquals(WordBorderStyle.DOTTED, t1.rows[1].cells[0].borders?.bottom?.style) // firstCol insideH
        assertEquals(WordBorderStyle.DASHED, t1.rows[1].cells[1].borders?.bottom?.style) // band1Horz insideH
        assertEquals(0xFF0891B2L, t1.rows[1].cells[1].borders?.bottom?.colorArgb)
        assertEquals(WordBorderStyle.DASHED, t1.rows[2].cells[1].borders?.top?.style) // band1Horz insideH

        // Last row: lastRow sets top (single 15803D) and bottom (double 166534)
        assertEquals(WordBorderStyle.SINGLE, t1.rows[3].cells[1].borders?.top?.style)
        assertEquals(0xFF15803DL, t1.rows[3].cells[1].borders?.top?.colorArgb)
        assertEquals(WordBorderStyle.DOUBLE, t1.rows[3].cells[1].borders?.bottom?.style)
        assertEquals(0xFF166534L, t1.rows[3].cells[1].borders?.bottom?.colorArgb)

        // Nested table uses NestedCondTblBorderStyle independently
        val nested = t1.rows[1].cells[1].nestedTables.single()
        assertEquals(WordBorderStyle.DOUBLE, nested.rows[0].cells[0].borders?.bottom?.style)
        assertEquals(0xFF0F766EL, nested.rows[0].cells[0].borders?.bottom?.colorArgb)
        assertEquals(WordBorderStyle.SINGLE, nested.rows[0].cells[0].borders?.right?.style)
        assertEquals(0xFF14B8A6L, nested.rows[0].cells[0].borders?.right?.colorArgb)

        // Table 2: direct tblBorders top=none and insideV=none are NOT overridden by conditional tblBorders
        val t2 = tables[1]
        assertEquals(WordBorderStyle.NONE, t2.outerBorders?.top?.style)
        assertEquals(WordBorderStyle.NONE, t2.insideVBorder?.style)
        assertNull(t2.rows[0].cells[0].borders?.top)
        assertNull(t2.rows[0].cells[0].borders?.right)
        assertNull(t2.rows[0].cells[0].borders?.bottom)
        assertEquals(0xFF111827L, t2.outerBorders?.bottom?.colorArgb)

        // Export, reopen, layout, and render verification
        val outFile = File(context.cacheDir, "cond_tbl_borders_out.docx")
        DocxWriter.writeDocx(parsed.copy(docxSnapshot = null), outFile).getOrThrow()
        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val reopenedT1 = reopened.blocks.filterIsInstance<WordBlock.Table>()[0]
        assertEquals(WordBorderStyle.DOTTED, reopenedT1.rows[0].cells[0].borders?.top?.style)
        assertEquals(WordBorderStyle.DASHED, reopenedT1.rows[1].cells[1].borders?.bottom?.style)

        val layout = WordLayoutEngine.layout(reopened)
        assertTrue(layout.pages.isNotEmpty())
        val bmp = WordPageRenderer.renderPage("cond_tbl_borders_out", layout, 0, 1.5f)
        assertNotNull(bmp)
    }

    @Test
    fun exportWithoutSnapshot_preservesConditionalTblBordersStructurallyInStylesXmlAndReopens() = runBlocking {
        val structuralStylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="table" w:styleId="BaseStruct">
                <w:name w:val="Base Struct"/>
                <w:tblPr>
                  <w:tblBorders>
                    <w:bottom w:val="single" w:sz="4" w:space="0" w:color="94A3B8"/>
                  </w:tblBorders>
                </w:tblPr>
              </w:style>
              <w:style w:type="table" w:styleId="ChildStruct">
                <w:name w:val="Child Struct"/>
                <w:basedOn w:val="BaseStruct"/>
                <w:tblPr><w:tblStyleRowBandSize w:val="2"/></w:tblPr>
                <w:tblStylePr w:type="firstRow">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:top w:val="double" w:sz="12" w:space="0" w:color="DC2626"/>
                      <w:bottom w:val="single" w:sz="16" w:space="0" w:color="2563EB"/>
                      <w:insideV w:val="dashed" w:sz="6" w:space="0" w:color="EA580C"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="band1Horz">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:insideH w:val="dotted" w:sz="6" w:space="0" w:color="0891B2"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="ChildStruct"/>
                    <w:tblLook w:firstRow="1" w:lastRow="0" w:firstColumn="0" w:lastColumn="0" w:noHBand="0" w:noVBand="1"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>H1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>H2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>B2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>B3</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>B4</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val inFile = File(context.cacheDir, "structural_reopen_in.docx")
        writeSyntheticDocx(inFile, structuralStylesXml, docXml)

        val parsed = DocxParser.parse(inFile, context.cacheDir).getOrThrow()
        assertTrue(parsed.tableStyles.containsKey("BaseStruct"))
        assertTrue(parsed.tableStyles.containsKey("ChildStruct"))

        val outFile = File(context.cacheDir, "structural_reopen_out.docx")
        DocxWriter.writeDocx(parsed.copy(docxSnapshot = null), outFile).getOrThrow()

        java.util.zip.ZipFile(outFile).use { zf ->
            val stylesOut = zf.getInputStream(zf.getEntry("word/styles.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            val docOut = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(stylesOut.contains("""<w:style w:type="table" w:styleId="ChildStruct">"""))
            assertTrue(stylesOut.contains("""<w:basedOn w:val="BaseStruct"/>"""))
            assertTrue(stylesOut.contains("""<w:tblStylePr w:type="firstRow">"""))
            assertTrue(stylesOut.contains("""<w:tblStylePr w:type="band1Horz">"""))
            assertTrue(stylesOut.contains("""<w:insideV w:val="dashed" w:sz="6" w:space="0" w:color="EA580C"/>"""))
            assertTrue(docOut.contains("""<w:tblStyle w:val="ChildStruct"/>"""))
            assertFalse("Projected borders should not be flattened into <w:tcBorders>", docOut.contains("<w:tcBorders>"))
        }

        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val childStyle = reopened.tableStyles["ChildStruct"]
        assertNotNull(childStyle)
        assertEquals("BaseStruct", childStyle?.basedOnId)
        assertEquals(WordBorderStyle.DOUBLE, childStyle?.firstRow?.tableBorders?.top?.style)
        assertEquals(WordBorderStyle.DOTTED, childStyle?.band1Horz?.tableBorders?.insideH?.style)

        val tbl = reopened.blocks.filterIsInstance<WordBlock.Table>().single()
        assertEquals(WordBorderStyle.DOUBLE, tbl.rows[0].cells[0].borders?.top?.style)
        assertEquals(WordBorderStyle.DASHED, tbl.rows[0].cells[0].borders?.right?.style)
        assertEquals(WordBorderStyle.DOTTED, tbl.rows[1].cells[0].borders?.bottom?.style)

        val layout = WordLayoutEngine.layout(reopened)
        assertTrue(layout.pages.isNotEmpty())
        val bmp = WordPageRenderer.renderPage("structural_reopen_out", layout, 0, 1.5f)
        assertNotNull(bmp)
    }

    @Test
    fun separateDirectAndConditionalShading_parsesExportsReopensAndRendersWithoutDuplication() = runBlocking {
        val shadingStylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="table" w:styleId="BaseShd">
                <w:name w:val="Base Shd"/>
                <w:tblStylePr w:type="band1Horz">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="F1F5F9"/></w:tcPr>
                </w:tblStylePr>
              </w:style>
              <w:style w:type="table" w:styleId="ChildShd">
                <w:name w:val="Child Shd"/>
                <w:basedOn w:val="BaseShd"/>
                <w:tblStylePr w:type="firstRow">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="DBEAFE"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastRow">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="DCFCE7"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="firstCol">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="EDE9FE"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="lastCol">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="FFE4E6"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="nwCell">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="DC2626"/></w:tcPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="seCell">
                  <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="9333EA"/></w:tcPr>
                </w:tblStylePr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="ChildShd"/>
                    <w:tblLook w:firstRow="1" w:lastRow="1" w:firstColumn="1" w:lastColumn="1" w:noHBand="0" w:noVBand="0"/>
                  </w:tblPr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>NW</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="111827"/></w:tcPr>
                      <w:p><w:r><w:t>FirstRowDirectOverride</w:t></w:r></w:p>
                    </w:tc>
                    <w:tc><w:p><w:r><w:t>NE</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>FirstCol</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:p><w:r><w:t>Band1Inherited</w:t></w:r></w:p>
                      <w:tbl>
                        <w:tblPr><w:tblStyle w:val="BaseShd"/></w:tblPr>
                        <w:tr><w:tc><w:p><w:r><w:t>NestedBand1</w:t></w:r></w:p></w:tc></w:tr>
                      </w:tbl>
                    </w:tc>
                    <w:tc><w:p><w:r><w:t>LastCol</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>SW</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:gridSpan w:val="2"/></w:tcPr>
                      <w:p><w:r><w:t>SEMergedSpan</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                </w:tbl>
                <w:tbl>
                  <w:tblPr><w:tblBorders><w:top w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/></w:tblBorders></w:tblPr>
                  <w:tr>
                    <w:tc>
                      <w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="FDE68A"/></w:tcPr>
                      <w:p><w:r><w:t>DirectOnlyCell</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val inFile = File(context.cacheDir, "sep_shading_in.docx")
        writeSyntheticDocx(inFile, shadingStylesXml, docXml)

        val parsed = DocxParser.parse(inFile, context.cacheDir).getOrThrow()
        val tables = parsed.blocks.filterIsInstance<WordBlock.Table>()
        val t1 = tables[0]

        // Conditional-only cells
        assertNull(t1.rows[0].cells[0].directBackgroundColorArgb)
        assertEquals(0xFFDC2626L, t1.rows[0].cells[0].conditionalBackgroundColorArgb)
        assertEquals(0xFFDC2626L, t1.rows[0].cells[0].backgroundColorArgb)

        assertNull(t1.rows[1].cells[1].directBackgroundColorArgb)
        assertEquals(0xFFF1F5F9L, t1.rows[1].cells[1].conditionalBackgroundColorArgb) // inherited band1Horz
        assertEquals(0xFFF1F5F9L, t1.rows[1].cells[1].backgroundColorArgb)

        // Direct overriding conditional
        assertEquals(0xFF111827L, t1.rows[0].cells[1].directBackgroundColorArgb)
        assertEquals(0xFFDBEAFEL, t1.rows[0].cells[1].conditionalBackgroundColorArgb)
        assertEquals(0xFF111827L, t1.rows[0].cells[1].backgroundColorArgb)

        // Direct-only cell in unstyled table
        val t2 = tables[1]
        assertEquals(0xFFFDE68AL, t2.rows[0].cells[0].directBackgroundColorArgb)
        assertNull(t2.rows[0].cells[0].conditionalBackgroundColorArgb)
        assertEquals(0xFFFDE68AL, t2.rows[0].cells[0].backgroundColorArgb)

        // Export without snapshot
        val outFile = File(context.cacheDir, "sep_shading_out.docx")
        DocxWriter.writeDocx(parsed.copy(docxSnapshot = null), outFile).getOrThrow()

        java.util.zip.ZipFile(outFile).use { zf ->
            val stylesOut = zf.getInputStream(zf.getEntry("word/styles.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            val docOut = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }

            assertTrue(stylesOut.contains("""w:fill="DC2626""""))
            assertTrue(stylesOut.contains("""w:fill="F1F5F9""""))
            assertTrue(stylesOut.contains("""w:fill="DBEAFE""""))
            // Conditional shades must NOT be duplicated in document.xml
            assertFalse(docOut.contains("""w:fill="DC2626""""))
            assertFalse(docOut.contains("""w:fill="F1F5F9""""))
            assertFalse(docOut.contains("""w:fill="DBEAFE""""))
            // Direct shades MUST be in document.xml
            assertTrue(docOut.contains("""w:fill="111827""""))
            assertTrue(docOut.contains("""w:fill="FDE68A""""))
        }

        val reopened = WordDocumentRepository.loadWordDocument(outFile, context.cacheDir).getOrThrow()
        val rt1 = reopened.blocks.filterIsInstance<WordBlock.Table>()[0]
        assertEquals(0xFFDC2626L, rt1.rows[0].cells[0].backgroundColorArgb)
        assertEquals(0xFF111827L, rt1.rows[0].cells[1].backgroundColorArgb)
        assertEquals(0xFFF1F5F9L, rt1.rows[1].cells[1].backgroundColorArgb)
        assertEquals(0xFF9333EAL, rt1.rows[2].cells[1].backgroundColorArgb) // merged seCell
        assertEquals(0xFFF1F5F9L, rt1.rows[1].cells[1].nestedTables.single().rows[0].cells[0].backgroundColorArgb)

        val layout = WordLayoutEngine.layout(reopened)
        assertTrue(layout.pages.isNotEmpty())
        val bmp = WordPageRenderer.renderPage("sep_shading_out", layout, 0, 1.5f)
        assertNotNull(bmp)
    }
}
