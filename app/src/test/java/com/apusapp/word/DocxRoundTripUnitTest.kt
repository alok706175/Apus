package com.apusapp.word

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class DocxRoundTripUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildRichDocx(file: File): Map<String, ByteArray> {
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                        xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram"
                        xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:t>Original Title</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:drawing><wp:inline><wp:extent cx="4572000" cy="2540000"/><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart"><c:chart r:id="rIdChart1"/></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>
                </w:p>
                <w:p>
                  <w:r><w:drawing><wp:inline><wp:extent cx="4572000" cy="2286000"/><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/diagram"><dgm:relIds r:dm="rIdDm1" r:lo="rIdLo1"/></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>
                </w:p>
                <w:p>
                  <m:oMathPara><m:oMath><m:f><m:num><m:r><m:t>a</m:t></m:r></m:num><m:den><m:r><m:t>b</m:t></m:r></m:den></m:f></m:oMath></m:oMathPara>
                </w:p>
                <w:p>
                  <w:r><w:drawing><wp:inline><wp:extent cx="2000000" cy="1000000"/><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/3dmodel"/></a:graphic></wp:inline></w:drawing></w:r>
                </w:p>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val entries = linkedMapOf(
            "[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>".toByteArray(),
            "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"/>".toByteArray(),
            "word/_rels/document.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdChart1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="charts/chart1.xml"/></Relationships>""".toByteArray(),
            "word/charts/chart1.xml" to "<c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\"/>".toByteArray(),
            "word/diagrams/data1.xml" to "<dgm:dataModel xmlns:dgm=\"http://schemas.openxmlformats.org/drawingml/2006/diagram\"/>".toByteArray(),
            "word/diagrams/layout1.xml" to "<dgm:layoutDef xmlns:dgm=\"http://schemas.openxmlformats.org/drawingml/2006/diagram\"/>".toByteArray(),
            "word/fonts/custom.ttf" to byteArrayOf(0x00, 0x01, 0x00, 0x00),
            "customXml/item1.xml" to "<custom>keep-me</custom>".toByteArray(),
            "word/document.xml" to docXml
        )

        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (k, v) ->
                zos.putNextEntry(ZipEntry(k))
                zos.write(v)
                zos.closeEntry()
            }
        }
        return entries
    }

    @Test
    fun roundTrip_noEdits_preservesAllPackagePartsByteForByte() = runBlocking {
        val src = tempFolder.newFile("source.docx")
        val out = tempFolder.newFile("saved_unmodified.docx")
        val originalEntries = buildRichDocx(src)

        val p0 = WordBlock.Paragraph(id = 101L, runs = listOf(WordTextRun("Original Title")), headingLevel = 1)
        val snapshot = DocxSourceSnapshot(
            documentXmlBytes = originalEntries.getValue("word/document.xml"),
            blockOrigins = mapOf(
                101L to DocxBlockOrigin(0, p0),
                102L to DocxBlockOrigin(1),
                103L to DocxBlockOrigin(2),
                104L to DocxBlockOrigin(3),
                105L to DocxBlockOrigin(4)
            )
        )
        val model = WordDocumentModel(
            title = "source",
            blocks = listOf(
                p0,
                WordBlock.Fallback(id = 102L, title = "Chart"),
                WordBlock.Fallback(id = 103L, title = "SmartArt"),
                WordBlock.MathBlock(id = 104L, omml = OmmlNode.Run("a/b")),
                WordBlock.Fallback(id = 105L, title = "Unsupported")
            ),
            sourceFile = src,
            docxSnapshot = snapshot
        )

        DocxWriter.writeDocx(model, out).getOrThrow()

        ZipFile(out).use { zf ->
            originalEntries.forEach { (name, expectedBytes) ->
                val e = zf.getEntry(name)
                assertNotNull("Missing entry $name", e)
                val actualBytes = zf.getInputStream(e).use { it.readBytes() }
                assertArrayEquals("Entry $name differed", expectedBytes, actualBytes)
            }
        }
    }

    @Test
    fun roundTrip_editText_updatesOnlyEditedParagraphAndPreservesAdvancedElements() = runBlocking {
        val src = tempFolder.newFile("source_edit.docx")
        val out = tempFolder.newFile("saved_edited.docx")
        val originalEntries = buildRichDocx(src)

        val origP0 = WordBlock.Paragraph(id = 101L, runs = listOf(WordTextRun("Original Title")), headingLevel = 1)
        val editedP0 = origP0.copy(runs = listOf(WordTextRun("Updated Title", isBold = true)))
        val snapshot = DocxSourceSnapshot(
            documentXmlBytes = originalEntries.getValue("word/document.xml"),
            blockOrigins = mapOf(
                101L to DocxBlockOrigin(0, origP0),
                102L to DocxBlockOrigin(1),
                103L to DocxBlockOrigin(2),
                104L to DocxBlockOrigin(3),
                105L to DocxBlockOrigin(4)
            )
        )
        val model = WordDocumentModel(
            title = "source_edit",
            blocks = listOf(
                editedP0,
                WordBlock.Fallback(id = 102L, title = "Chart"),
                WordBlock.Fallback(id = 103L, title = "SmartArt"),
                WordBlock.MathBlock(id = 104L, omml = OmmlNode.Run("a/b")),
                WordBlock.Fallback(id = 105L, title = "Unsupported")
            ),
            sourceFile = src,
            docxSnapshot = snapshot
        )

        DocxWriter.writeDocx(model, out).getOrThrow()

        ZipFile(out).use { zf ->
            // All non-document.xml parts preserved verbatim
            listOf(
                "word/_rels/document.xml.rels",
                "word/charts/chart1.xml",
                "word/diagrams/data1.xml",
                "word/fonts/custom.ttf",
                "customXml/item1.xml"
            ).forEach { part ->
                val actual = zf.getInputStream(zf.getEntry(part)).use { it.readBytes() }
                assertArrayEquals("Part $part should be untouched", originalEntries.getValue(part), actual)
            }

            val updatedXml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(updatedXml.contains("Updated Title"))
            assertFalse(updatedXml.contains("Original Title"))
            assertTrue("Chart rel must be preserved", updatedXml.contains("rIdChart1"))
            assertTrue("SmartArt relIds must be preserved", updatedXml.contains("rIdDm1"))
            assertTrue("OMML equation must be preserved", updatedXml.contains("oMathPara"))
            assertTrue("Unsupported graphicData must be preserved", updatedXml.contains("3dmodel"))
            assertTrue("sectPr must be preserved", updatedXml.contains("pgSz"))
        }
    }

    @Test
    fun roundTrip_editAroundHyperlink_preservesHyperlinkWrapperAndRelId() = runBlocking {
        val src = tempFolder.newFile("hyperlink_src.docx")
        val out = tempFolder.newFile("hyperlink_out.docx")
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:r><w:t>Visit </w:t></w:r>
                  <w:hyperlink r:id="rIdLink1" w:history="1">
                    <w:r><w:rPr><w:u w:val="single"/></w:rPr><w:t>Apus</w:t></w:r>
                  </w:hyperlink>
                  <w:r><w:t> today.</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val relsXml = """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdLink1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="https://apus.example.com" TargetMode="External"/></Relationships>""".toByteArray(Charsets.UTF_8)

        ZipOutputStream(src.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml")); zos.write(docXml); zos.closeEntry()
            zos.putNextEntry(ZipEntry("word/_rels/document.xml.rels")); zos.write(relsXml); zos.closeEntry()
        }

        val origPara = WordBlock.Paragraph(
            id = 201L,
            runs = listOf(
                WordTextRun("Visit "),
                WordTextRun("Apus", isHyperlink = true, hyperlinkUrl = "https://apus.example.com", hyperlinkRelId = "rIdLink1", isUnderline = true),
                WordTextRun(" today.")
            )
        )
        val editedPara = origPara.copy(
            runs = listOf(
                WordTextRun("Please visit "),
                WordTextRun("Apus Docs", isHyperlink = true, hyperlinkUrl = "https://apus.example.com", hyperlinkRelId = "rIdLink1", isUnderline = true),
                WordTextRun(" right now!")
            )
        )
        val model = WordDocumentModel(
            title = "hyperlink_src",
            blocks = listOf(editedPara),
            sourceFile = src,
            docxSnapshot = DocxSourceSnapshot(docXml, mapOf(201L to DocxBlockOrigin(0, origPara)))
        )

        DocxWriter.writeDocx(model, out).getOrThrow()

        ZipFile(out).use { zf ->
            val savedXml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(savedXml.contains("Please visit "))
            assertTrue(savedXml.contains("Apus Docs"))
            assertTrue(savedXml.contains(" right now!"))
            assertTrue("Must preserve w:hyperlink wrapper", savedXml.contains("<w:hyperlink"))
            assertTrue("Must preserve rIdLink1", savedXml.contains("rIdLink1"))
            assertTrue("Must preserve w:history attribute", savedXml.contains("history=\"1\""))
            val savedRels = zf.getInputStream(zf.getEntry("word/_rels/document.xml.rels")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertEquals(1, Regex("rIdLink1").findAll(savedRels).count())
        }
    }
}
