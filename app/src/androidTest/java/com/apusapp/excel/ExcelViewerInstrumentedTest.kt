package com.apusapp.excel

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.convert.ExcelPdfExportConfig
import com.apusapp.convert.ExcelToPdfConverter
import com.apusapp.ui.screens.ExcelViewerScreen
import kotlinx.coroutines.runBlocking
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.util.CellRangeAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ExcelViewerInstrumentedTest {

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

    private fun buildSyntheticXlsx(
        sheet1Xml: String,
        sheet2Xml: String? = null,
        includeChartAndImage: Boolean = false
    ): File {
        val file = File(context.cacheDir, "excel_test_${System.nanoTime()}.xlsx")
        val pngBytes = if (includeChartAndImage) createPngBytes(80, 60, Color.rgb(37, 99, 235)) else null
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            fun add(name: String, content: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
            add(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Default Extension="png" ContentType="image/png"/>
                </Types>""".trimIndent().toByteArray()
            )
            add(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
                </Relationships>""".trimIndent().toByteArray()
            )
            add(
                "docProps/core.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties"
                                   xmlns:dc="http://purl.org/dc/elements/1.1/">
                  <dc:title>Quarterly Report</dc:title>
                  <dc:creator>APUS QA</dc:creator>
                </cp:coreProperties>""".trimIndent().toByteArray()
            )
            val sheet2Rel = if (sheet2Xml != null) """<Relationship Id="rIdS2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>""" else ""
            val sheet2Tag = if (sheet2Xml != null) """<sheet name="HiddenData" sheetId="2" state="hidden" r:id="rIdS2"/>""" else ""
            add(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets>
                    <sheet name="Summary" sheetId="1" r:id="rIdS1"/>
                    $sheet2Tag
                  </sheets>
                </workbook>""".trimIndent().toByteArray()
            )
            add(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdS1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                  $sheet2Rel
                  <Relationship Id="rIdSt" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                  <Relationship Id="rIdSs" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
                </Relationships>""".trimIndent().toByteArray()
            )
            add(
                "xl/sharedStrings.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="2" uniqueCount="2">
                  <si><t>Revenue</t></si>
                  <si><t>Profit</t></si>
                </sst>""".trimIndent().toByteArray()
            )
            add(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <numFmts count="1">
                    <numFmt numFmtId="164" formatCode="₹#,##0.00"/>
                  </numFmts>
                  <fonts count="2">
                    <font><sz val="11"/><name val="Calibri"/><color rgb="FF111827"/></font>
                    <font><b/><i/><u/><strike/><sz val="13"/><name val="Times New Roman"/><color rgb="FF1D4ED8"/></font>
                  </fonts>
                  <fills count="2">
                    <fill><patternFill patternType="none"/></fill>
                    <fill><patternFill patternType="solid"><fgColor rgb="FFDBEAFE"/></patternFill></fill>
                  </fills>
                  <borders count="2">
                    <border><left/><right/><top/><bottom/></border>
                    <border><left style="thin"><color rgb="FF000000"/></left><top style="thin"/></border>
                  </borders>
                  <cellXfs count="3">
                    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
                    <xf numFmtId="164" fontId="1" fillId="1" borderId="1">
                      <alignment horizontal="center" vertical="top" wrapText="1" textRotation="15" indent="1"/>
                    </xf>
                    <xf numFmtId="14" fontId="0" fillId="0" borderId="0"/>
                  </cellXfs>
                </styleSheet>""".trimIndent().toByteArray()
            )
            add("xl/worksheets/sheet1.xml", sheet1Xml.toByteArray())
            if (sheet2Xml != null) add("xl/worksheets/sheet2.xml", sheet2Xml.toByteArray())
            if (includeChartAndImage && pngBytes != null) {
                add(
                    "xl/worksheets/_rels/sheet1.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rIdDr1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/>
                    </Relationships>""".trimIndent().toByteArray()
                )
                add(
                    "xl/drawings/drawing1.xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing"
                              xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <xdr:twoCellAnchor>
                        <xdr:from><xdr:col>2</xdr:col><xdr:row>3</xdr:row></xdr:from>
                        <xdr:pic><xdr:blipFill><a:blip r:embed="rIdImg1"/></xdr:blipFill></xdr:pic>
                      </xdr:twoCellAnchor>
                      <xdr:twoCellAnchor>
                        <xdr:from><xdr:col>0</xdr:col><xdr:row>6</xdr:row></xdr:from>
                        <xdr:graphicFrame><a:graphic><a:graphicData>
                          <c:chart xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" r:id="rIdCh1"/>
                        </a:graphicData></a:graphic></xdr:graphicFrame>
                      </xdr:twoCellAnchor>
                    </xdr:wsDr>""".trimIndent().toByteArray()
                )
                add(
                    "xl/drawings/_rels/drawing1.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/>
                      <Relationship Id="rIdCh1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="../charts/chart1.xml"/>
                    </Relationships>""".trimIndent().toByteArray()
                )
                add("xl/media/image1.png", pngBytes)
                add(
                    "xl/charts/chart1.xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <c:chart>
                        <c:title><c:tx><c:rich><a:p><a:r><a:t>Sales Chart</a:t></a:r></a:p></c:rich></c:tx></c:title>
                        <c:plotArea>
                          <c:barChart>
                            <c:barDir val="col"/>
                            <c:ser>
                              <c:tx><c:v>2026</c:v></c:tx>
                              <c:cat><c:strLit><c:pt idx="0"><c:v>Q1</c:v></c:pt><c:pt idx="1"><c:v>Q2</c:v></c:pt></c:strLit></c:cat>
                              <c:val><c:numLit><c:pt idx="0"><c:v>100</c:v></c:pt><c:pt idx="1"><c:v>250</c:v></c:pt></c:numLit></c:val>
                            </c:ser>
                          </c:barChart>
                        </c:plotArea>
                        <c:legend/>
                      </c:chart>
                    </c:chartSpace>""".trimIndent().toByteArray()
                )
            }
        }
        return file
    }

    @Test
    fun xlsxParser_readsRichStylesMergedFreezeHiddenChartsImagesAndIntegrity() = runBlocking {
        val sheet1 = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                   xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
          <sheetViews><sheetView workbookViewId="0"><pane xSplit="1" ySplit="1" state="frozen"/></sheetView></sheetViews>
          <cols>
            <col min="1" max="1" width="18"/>
            <col min="4" max="4" width="12" hidden="1"/>
          </cols>
          <sheetData>
            <row r="1" ht="24">
              <c r="A1" t="s" s="1"><v>0</v></c>
              <c r="B1" t="s"><v>1</v></c>
            </row>
            <row r="2">
              <c r="A2" s="1"><v>1250.5</v></c>
              <c r="B2"><f>A2*2</f><v>2501</v></c>
              <c r="C2"><f>SUM(A2:B2)</f></c>
            </row>
            <row r="3" hidden="1"><c r="A3"><v>999</v></c></row>
            <row r="4"><c r="A4" s="2"><v>45000</v></c></row>
          </sheetData>
          <mergeCells count="1"><mergeCell ref="A1:B1"/></mergeCells>
          <drawing r:id="rIdDr1"/>
        </worksheet>""".trimIndent()

        val sheet2 = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
          <sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Secret</t></is></c></row></sheetData>
        </worksheet>""".trimIndent()

        val xlsx = buildSyntheticXlsx(sheet1, sheet2, includeChartAndImage = true)
        var outPdf: File? = null
        try {
            val hashBefore = sha256(xlsx)
            val wb = ExcelWorkbookRepository.loadWorkbook(xlsx).getOrThrow()
            assertEquals("Quarterly Report", wb.title)
            assertEquals("APUS QA", wb.author)
            assertEquals(2, wb.sheets.size)
            assertTrue(wb.sheets[1].isHidden)

            val s1 = wb.sheets[0]
            assertEquals(1, s1.freezeRows)
            assertEquals(1, s1.freezeCols)
            assertTrue(2 in s1.hiddenRows) // row 3 (0-based 2)
            assertTrue(3 in s1.hiddenCols) // col D (0-based 3)
            assertEquals(1, s1.mergedRanges.size)

            val a1 = s1.getCell(0, 0)!!
            assertEquals("Revenue", a1.displayValue)
            assertTrue(a1.style.isBold && a1.style.isItalic && a1.style.isUnderline && a1.style.isStrikethrough)
            assertEquals(ExcelVerticalAlignment.TOP, a1.style.verticalAlignment)
            assertEquals(15, a1.style.textRotationDeg)
            assertEquals(1, a1.style.indentLevel)
            assertNotNull(a1.style.borders?.left)

            val a2 = s1.getCell(1, 0)!!
            assertTrue(a2.displayValue.startsWith("₹"))

            val b2 = s1.getCell(1, 1)!!
            assertEquals("=A2*2", b2.formula)
            assertEquals("2,501", b2.displayValue)

            // Missing cached value falls back cleanly to formula expression
            val c2 = s1.getCell(1, 2)!!
            assertEquals("=SUM(A2:B2)", c2.displayValue)

            // Chart & Image
            assertEquals(1, s1.embeddedImages.size)
            assertEquals(1, s1.charts.size)
            assertEquals("Sales Chart", s1.charts[0].title)
            assertEquals(ExcelChartType.COLUMN, s1.charts[0].type)

            // PDF Export + Read-Only SHA-256 check
            val pdfRes = ExcelToPdfConverter.convertWorkbookToPdf(context, wb, ExcelPdfExportConfig())
            assertTrue(pdfRes.isSuccess)
            outPdf = pdfRes.getOrNull()?.outputFile
            assertNotNull(outPdf)
            assertEquals(hashBefore, sha256(xlsx))
        } finally {
            xlsx.delete()
            outPdf?.delete()
        }
    }

    @Test
    fun xlsParser_readsRealHssfWorkbookWithMergedFreezeAndIntegrity() = runBlocking {
        val xls = File(context.cacheDir, "legacy_test_${System.nanoTime()}.xls")
        HSSFWorkbook().use { wb ->
            val s1 = wb.createSheet("Data")
            val s2 = wb.createSheet("Notes")
            s2.createRow(0).createCell(0).setCellValue("Second sheet")

            val r0 = s1.createRow(0)
            r0.createCell(0).setCellValue("Header")

            val r1 = s1.createRow(1)
            r1.createCell(0).setCellValue(10.0)
            r1.createCell(1).setCellFormula("A2*3")

            val r2 = s1.createRow(2)
            r2.zeroHeight = true
            r2.createCell(0).setCellValue("Hidden")

            s1.addMergedRegion(CellRangeAddress(0, 0, 0, 1))
            s1.createFreezePane(1, 1)

            FileOutputStream(xls).use { wb.write(it) }
        }

        try {
            val hashBefore = sha256(xls)
            val wb = ExcelWorkbookRepository.loadWorkbook(xls).getOrThrow()
            assertEquals("XLS", wb.format)
            assertEquals(2, wb.sheets.size)
            val s1 = wb.sheets[0]
            assertEquals(1, s1.freezeRows)
            assertEquals(1, s1.freezeCols)
            assertTrue(2 in s1.hiddenRows)
            assertEquals(1, s1.mergedRanges.size)
            assertEquals("Header", s1.getCell(0, 0)?.displayValue)
            assertEquals("=A2*3", s1.getCell(1, 1)?.formula)
            assertEquals(hashBefore, sha256(xls))
        } finally {
            xls.delete()
        }
    }

    @Test
    fun performanceBenchmark_100_1000_10000Rows() = runBlocking {
        suspend fun measureRows(label: String, rows: Int) {
            val rowXml = StringBuilder()
            for (r in 1..rows) {
                rowXml.append("<row r=\"$r\"><c r=\"A$r\"><v>$r</v></c><c r=\"B$r\"><v>${r * 1.5}</v></c></row>")
            }
            val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>$rowXml</sheetData>
            </worksheet>""".trimIndent()
            val xlsx = buildSyntheticXlsx(sheetXml)
            try {
                val t0 = System.nanoTime()
                val wb = ExcelWorkbookRepository.loadWorkbook(xlsx).getOrThrow()
                val t1 = System.nanoTime()
                val layout = ExcelLayoutEngine.buildLayout(wb.sheets[0])
                val t2 = System.nanoTime()
                val parseMs = (t1 - t0) / 1_000_000.0
                val layoutMs = (t2 - t1) / 1_000_000.0
                val rt = Runtime.getRuntime()
                val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
                Log.i("ExcelBench", "$label: rows=${layout.visibleRows.size} parse=${"%.1f".format(parseMs)}ms layout=${"%.1f".format(layoutMs)}ms heap=${"%.1f".format(usedMb)}MB")
                assertEquals(rows, layout.visibleRows.size)
            } finally {
                xlsx.delete()
            }
        }
        measureRows("100_ROWS", 100)
        measureRows("1000_ROWS", 1000)
        measureRows("10000_ROWS", 10000)
    }

    @Test
    fun excelViewerScreen_displaysReadOnlyGridAndNoEditOrSaveControls() {
        val sheet1 = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
          <sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c></row>
          </sheetData>
        </worksheet>""".trimIndent()
        val xlsx = buildSyntheticXlsx(sheet1)
        try {
            composeRule.setContent {
                ExcelViewerScreen(
                    file = xlsx,
                    onBack = {},
                    onOpenPdf = {}
                )
            }
            composeRule.waitUntil(timeoutMillis = 10_000) {
                runCatching {
                    composeRule.onAllNodesWithText("Revenue")[0].assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithText("Summary").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Copy cell").assertIsDisplayed()
            composeRule.onNodeWithText("Edit").assertDoesNotExist()
            composeRule.onNodeWithText("Save").assertDoesNotExist()
            composeRule.onNodeWithText("Save As").assertDoesNotExist()
        } finally {
            xlsx.delete()
        }
    }
}
