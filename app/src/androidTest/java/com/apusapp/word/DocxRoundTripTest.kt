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
class DocxRoundTripTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createTinyPng(): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.BLUE)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun findSystemFontBytes(): ByteArray {
        val dirs = listOf(File("/system/fonts"), File("/system/product/fonts"))
        for (dir in dirs) {
            val f = dir.listFiles()?.firstOrNull {
                it.isFile && it.canRead() && it.extension.equals("ttf", true) && it.length() > 100
            }
            if (f != null) return f.readBytes()
        }
        error("No system TTF found")
    }

    private fun createComprehensiveFixture(file: File) {
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"
                        xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                        xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram"
                        xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p>
                  <w:r><w:rPr><w:rFonts w:ascii="RoundTripFont"/></w:rPr><w:t>Editable intro paragraph.</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:t>Inline math </w:t></w:r>
                  <m:oMath><m:sSup><m:e><m:r><m:t>x</m:t></m:r></m:e><m:sup><m:r><m:t>2</m:t></m:r></m:sup></m:sSup></m:oMath>
                  <w:r><w:t> stays intact.</w:t></w:r>
                </w:p>
                <w:p>
                  <m:oMathPara><m:oMath><m:f><m:num><m:r><m:t>a</m:t></m:r></m:num><m:den><m:r><m:t>b</m:t></m:r></m:den></m:f></m:oMath></m:oMathPara>
                </w:p>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline>
                        <wp:extent cx="4572000" cy="2540000"/>
                        <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart"><c:chart r:id="rIdChart1"/></a:graphicData></a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline>
                        <wp:extent cx="4572000" cy="2286000"/>
                        <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/diagram"><dgm:relIds r:dm="rIdDm1" r:lo="rIdLo1"/></a:graphicData></a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline>
                        <wp:extent cx="914400" cy="914400"/>
                        <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic></a:graphicData></a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
                <w:tbl>
                  <w:tr><w:tc><w:p><w:r><w:t>Cell A1</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
                <w:sectPr>
                  <w:headerReference w:type="default" r:id="rIdHdr1"/>
                  <w:pgSz w:w="11906" w:h="16838"/>
                </w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()

        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdChart1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="charts/chart1.xml"/>
              <Relationship Id="rIdDm1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/diagramData" Target="diagrams/data1.xml"/>
              <Relationship Id="rIdLo1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/diagramLayout" Target="diagrams/layout1.xml"/>
              <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/img1.png"/>
              <Relationship Id="rIdHdr1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>
              <Relationship Id="rIdFontTbl" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/fontTable" Target="fontTable.xml"/>
            </Relationships>
        """.trimIndent()

        val chartXml = """
            <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <c:chart>
                <c:title><c:tx><c:rich><a:p><a:r><a:t>RT Chart</a:t></a:r></a:p></c:rich></c:tx></c:title>
                <c:plotArea><c:barChart><c:barDir val="col"/><c:ser><c:tx><c:v>S1</c:v></c:tx><c:cat><c:strRef><c:strCache><c:pt idx="0"><c:v>A</c:v></c:pt></c:strCache></c:strRef></c:cat><c:val><c:numRef><c:numCache><c:pt idx="0"><c:v>42</c:v></c:pt></c:numCache></c:numRef></c:val></c:ser></c:barChart></c:plotArea>
              </c:chart>
            </c:chartSpace>
        """.trimIndent()

        val dataXml = """
            <dgm:dataModel xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <dgm:ptLst>
                <dgm:pt modelId="1" type="node"><dgm:t><a:p><a:r><a:t>Step 1</a:t></a:r></a:p></dgm:t></dgm:pt>
                <dgm:pt modelId="2" type="node"><dgm:t><a:p><a:r><a:t>Step 2</a:t></a:r></a:p></dgm:t></dgm:pt>
              </dgm:ptLst>
            </dgm:dataModel>
        """.trimIndent()

        val layoutXml = """
            <dgm:layoutDef xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram" uniqueId="process1">
              <dgm:catLst><dgm:cat type="process"/></dgm:catLst>
            </dgm:layoutDef>
        """.trimIndent()

        val fontTableXml = """
            <w:fonts xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:font w:name="RoundTripFont"><w:embedRegular r:id="rIdF1"/></w:font>
            </w:fonts>
        """.trimIndent()

        val fontRelsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdF1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/font" Target="fonts/rt.ttf"/>
            </Relationships>
        """.trimIndent()

        ZipOutputStream(file.outputStream()).use { zos ->
            fun put(path: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
            put("[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/><Default Extension=\"ttf\" ContentType=\"application/x-font-ttf\"/></Types>".toByteArray())
            put("_rels/.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>".toByteArray())
            put("word/document.xml", docXml.toByteArray())
            put("word/_rels/document.xml.rels", relsXml.toByteArray())
            put("word/charts/chart1.xml", chartXml.toByteArray())
            put("word/diagrams/data1.xml", dataXml.toByteArray())
            put("word/diagrams/layout1.xml", layoutXml.toByteArray())
            put("word/media/img1.png", createTinyPng())
            put("word/header1.xml", "<w:hdr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:p><w:r><w:t>Header Text</w:t></w:r></w:p></w:hdr>".toByteArray())
            put("word/fontTable.xml", fontTableXml.toByteArray())
            put("word/_rels/fontTable.xml.rels", fontRelsXml.toByteArray())
            put("word/fonts/rt.ttf", findSystemFontBytes())
        }
    }

    @Test
    fun openAndSaveWithoutEditing_reopensWithAllElementsIntact() = runBlocking {
        val src = File(context.cacheDir, "rt_src_unmodified.docx")
        val out = File(context.cacheDir, "rt_out_unmodified.docx")
        createComprehensiveFixture(src)

        val model = WordDocumentRepository.loadWordDocument(src, context.cacheDir).getOrThrow()
        try {
            DocxWriter.writeDocx(model, out).getOrThrow()
        } finally {
            model.embeddedFontRegistry?.release()
        }

        val reopened = WordDocumentRepository.loadWordDocument(out, context.cacheDir).getOrThrow()
        try {
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.Chart>().size)
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.SmartArt>().size)
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.MathBlock>().size)
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.Image>().size)
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.Table>().size)
            assertTrue(reopened.embeddedFontRegistry?.hasFontFamily("RoundTripFont") == true)
            assertEquals("Header Text", reopened.headerText)
        } finally {
            reopened.embeddedFontRegistry?.release()
        }
    }

    @Test
    fun editTextAndSave_preservesAdvancedElementsAndReopensInApus() = runBlocking {
        val src = File(context.cacheDir, "rt_src_edited.docx")
        val out = File(context.cacheDir, "rt_out_edited.docx")
        createComprehensiveFixture(src)

        val model = WordDocumentRepository.loadWordDocument(src, context.cacheDir).getOrThrow()
        try {
            val editedBlocks = model.blocks.toMutableList()
            val firstPara = editedBlocks[0] as WordBlock.Paragraph
            editedBlocks[0] = firstPara.copy(
                runs = listOf(WordTextRun(text = "Edited intro paragraph.", isBold = true)),
                alignment = WordAlignment.CENTER
            )
            // Also insert a brand-new paragraph
            editedBlocks.add(WordBlock.Paragraph(runs = listOf(WordTextRun(text = "Newly added paragraph."))))

            val updated = model.copy(blocks = editedBlocks)
            DocxWriter.writeDocx(updated, out).getOrThrow()
        } finally {
            model.embeddedFontRegistry?.release()
        }

        // Verify ZIP parts and relationships
        ZipFile(out).use { zf ->
            assertNotNull(zf.getEntry("word/charts/chart1.xml"))
            assertNotNull(zf.getEntry("word/diagrams/data1.xml"))
            assertNotNull(zf.getEntry("word/fonts/rt.ttf"))
            assertNotNull(zf.getEntry("word/media/img1.png"))
            val rels = zf.getInputStream(zf.getEntry("word/_rels/document.xml.rels")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(rels.contains("rIdChart1"))
            assertTrue(rels.contains("rIdDm1"))
            assertTrue(rels.contains("rIdImg1"))
        }

        // Reopen in APUS and verify layout + rendering succeed with all elements intact
        val reopened = WordDocumentRepository.loadWordDocument(out, context.cacheDir).getOrThrow()
        try {
            val paras = reopened.blocks.filterIsInstance<WordBlock.Paragraph>()
            assertTrue(paras.any { it.plainText() == "Edited intro paragraph." && it.alignment == WordAlignment.CENTER })
            assertTrue(paras.any { it.plainText() == "Newly added paragraph." })
            assertTrue(paras.any { it.runs.any { r -> r.inlineMath != null } })

            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.Chart>().size)
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.SmartArt>().size)
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.MathBlock>().size)
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.Image>().size)
            assertEquals(1, reopened.blocks.filterIsInstance<WordBlock.Table>().size)
            assertTrue(reopened.embeddedFontRegistry?.hasFontFamily("RoundTripFont") == true)

            val layout = WordLayoutEngine.layout(reopened)
            val bmp = WordPageRenderer.renderPage("rt_reopened", layout, 0, 1.0f)
            assertNotNull(bmp)
        } finally {
            reopened.embeddedFontRegistry?.release()
        }
    }

    @Test
    fun multipleConsecutiveSaves_andHyperlinkEdits_preserveAllStructuresAndRelationships() = runBlocking {
        val docFile = File(context.cacheDir, "rt_multi_save.docx")
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                        xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p>
                  <w:r><w:t>Visit </w:t></w:r>
                  <w:hyperlink r:id="rIdLink1" w:history="1">
                    <w:r><w:rPr><w:u w:val="single"/></w:rPr><w:t>Apus</w:t></w:r>
                  </w:hyperlink>
                  <w:r><w:t> today.</w:t></w:r>
                </w:p>
                <w:p>
                  <m:oMathPara><m:oMath><m:f><m:num><m:r><m:t>1</m:t></m:r></m:num><m:den><m:r><m:t>2</m:t></m:r></m:den></m:f></m:oMath></m:oMathPara>
                </w:p>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdLink1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="https://apus.example.com" TargetMode="External"/>
            </Relationships>
        """.trimIndent()

        ZipOutputStream(docFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("[Content_Types].xml"))
            zos.write("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("_rels/.rels"))
            zos.write("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("word/document.xml")); zos.write(docXml.toByteArray()); zos.closeEntry()
            zos.putNextEntry(ZipEntry("word/_rels/document.xml.rels")); zos.write(relsXml.toByteArray()); zos.closeEntry()
        }

        // Save 1: Add text before and after existing hyperlink
        val temp1 = File(context.cacheDir, "rt_multi_1.docx")
        val model1 = WordDocumentRepository.loadWordDocument(docFile, context.cacheDir).getOrThrow()
        val p1 = model1.blocks[0] as WordBlock.Paragraph
        val edited1 = p1.copy(
            runs = listOf(
                p1.runs[0].copy(text = "Please visit "),
                p1.runs[1],
                p1.runs[2].copy(text = " right now.")
            )
        )
        DocxWriter.writeDocx(model1.copy(blocks = listOf(edited1, model1.blocks[1])), temp1).getOrThrow()
        temp1.copyTo(docFile, overwrite = true)
        temp1.delete()

        // Save 2 (simulating refreshed snapshot after Save 1): Edit text inside hyperlink + add new paragraph
        val model2 = WordDocumentRepository.loadWordDocument(docFile, context.cacheDir).getOrThrow()
        val p2 = model2.blocks[0] as WordBlock.Paragraph
        val edited2 = p2.copy(
            runs = listOf(
                p2.runs[0],
                p2.runs[1].copy(text = "Apus Viewer"),
                p2.runs[2]
            )
        )
        val newPara = WordBlock.Paragraph(runs = listOf(WordTextRun(text = "Second save paragraph.")))
        val temp2 = File(context.cacheDir, "rt_multi_2.docx")
        DocxWriter.writeDocx(model2.copy(blocks = listOf(edited2, model2.blocks[1], newPara)), temp2).getOrThrow()
        temp2.copyTo(docFile, overwrite = true)
        temp2.delete()

        // Save 3 (refresh snapshot again): Edit newly added paragraph
        val model3 = WordDocumentRepository.loadWordDocument(docFile, context.cacheDir).getOrThrow()
        val p3New = model3.blocks[2] as WordBlock.Paragraph
        val edited3New = p3New.copy(runs = listOf(WordTextRun(text = "Third save paragraph.")))
        val temp3 = File(context.cacheDir, "rt_multi_3.docx")
        DocxWriter.writeDocx(model3.copy(blocks = listOf(model3.blocks[0], model3.blocks[1], edited3New)), temp3).getOrThrow()
        temp3.copyTo(docFile, overwrite = true)
        temp3.delete()

        // Reopen final DOCX and verify content, hyperlink wrapper, relationships, and math
        val finalDoc = WordDocumentRepository.loadWordDocument(docFile, context.cacheDir).getOrThrow()
        val finalParas = finalDoc.blocks.filterIsInstance<WordBlock.Paragraph>()
        assertEquals(2, finalParas.size)
        assertEquals("Please visit Apus Viewer right now.", finalParas[0].plainText())
        val linkRun = finalParas[0].runs.firstOrNull { it.isHyperlink }
        assertNotNull(linkRun)
        assertEquals("https://apus.example.com", linkRun!!.hyperlinkUrl)
        assertEquals("rIdLink1", linkRun.hyperlinkRelId)
        assertEquals("Apus Viewer", linkRun.text)
        assertEquals("Third save paragraph.", finalParas[1].plainText())
        assertEquals(1, finalDoc.blocks.filterIsInstance<WordBlock.MathBlock>().size)

        ZipFile(docFile).use { zf ->
            val savedXml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(savedXml.contains("<w:hyperlink"))
            assertTrue(savedXml.contains("rIdLink1"))
            val savedRels = zf.getInputStream(zf.getEntry("word/_rels/document.xml.rels")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertEquals(1, Regex("rIdLink1").findAll(savedRels).count())
        }
    }
}
