package com.apusapp.word

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile

class DocxTableCellBordersMarginsUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeDocx_serializesPerCellBordersMarginsAndNestedTableCellProperties() = runBlocking {
        val customBorders = WordCellBorders(
            top = WordCellBorder(colorArgb = 0xFFDC2626L, widthPt = 1.5f, style = WordBorderStyle.DOUBLE),
            left = WordCellBorder(colorArgb = 0xFF2563EBL, widthPt = 1.0f, style = WordBorderStyle.DASHED),
            bottom = WordCellBorder(colorArgb = 0xFF16A34AL, widthPt = 2.0f, style = WordBorderStyle.DOTTED),
            right = WordCellBorder(colorArgb = 0xFF000000L, widthPt = 0f, style = WordBorderStyle.NONE)
        )
        val nestedBorders = WordCellBorders(
            top = WordCellBorder(colorArgb = 0xFF9333EAL, widthPt = 0.75f, style = WordBorderStyle.SINGLE),
            bottom = WordCellBorder(colorArgb = 0xFF9333EAL, widthPt = 0.75f, style = WordBorderStyle.SINGLE)
        )
        val nestedTable = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Nested")))),
                            borders = nestedBorders,
                            paddingTopPt = 3f,
                            paddingBottomPt = 5f,
                            paddingLeftPt = 7f,
                            paddingRightPt = 9f
                        )
                    )
                )
            )
        )

        val styledCell = TableCell(
            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Styled")))),
            borders = customBorders,
            paddingTopPt = 4f,
            paddingBottomPt = 8f,
            paddingLeftPt = 10f,
            paddingRightPt = 12f,
            backgroundColorArgb = 0xFFFEF3C7L,
            widthPt = 180f,
            gridSpan = 2,
            verticalMerge = "restart",
            verticalAlignment = WordVerticalAlignment.CENTER,
            nestedTables = listOf(nestedTable)
        )
        val plainCell = TableCell(
            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Plain"))))
        )

        val table = WordBlock.Table(
            rows = listOf(TableRow(cells = listOf(styledCell, plainCell)))
        )

        val outFile = tempFolder.newFile("cell_borders_margins.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "borders", blocks = listOf(table)), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }

            // Outer cell borders: DOUBLE (sz=12, DC2626), DASHED (sz=8, 2563EB), DOTTED (sz=16, 16A34A), NONE
            assertTrue(xml.contains("""<w:tcBorders>"""))
            assertTrue(xml.contains("""<w:top w:val="double" w:sz="12" w:space="0" w:color="DC2626"/>"""))
            assertTrue(xml.contains("""<w:left w:val="dashed" w:sz="8" w:space="0" w:color="2563EB"/>"""))
            assertTrue(xml.contains("""<w:bottom w:val="dotted" w:sz="16" w:space="0" w:color="16A34A"/>"""))
            assertTrue(xml.contains("""<w:right w:val="none" w:sz="0" w:space="0" w:color="auto"/>"""))

            // Outer cell margins in twips (4pt=80, 10pt=200, 8pt=160, 12pt=240)
            assertTrue(xml.contains("""<w:tcMar><w:top w:w="80" w:type="dxa"/><w:start w:w="200" w:type="dxa"/><w:bottom w:w="160" w:type="dxa"/><w:end w:w="240" w:type="dxa"/></w:tcMar>"""))

            // Nested cell borders & margins (3pt=60, 7pt=140, 5pt=100, 9pt=180)
            assertTrue(xml.contains("""<w:top w:val="single" w:sz="6" w:space="0" w:color="9333EA"/>"""))
            assertTrue(xml.contains("""<w:tcMar><w:top w:w="60" w:type="dxa"/><w:start w:w="140" w:type="dxa"/><w:bottom w:w="100" w:type="dxa"/><w:end w:w="180" w:type="dxa"/></w:tcMar>"""))

            // Plain cell has no <w:tcPr> / <w:tcBorders> / <w:tcMar>
            assertEquals(2, Regex("<w:tcBorders>").findAll(xml).count())
            assertEquals(2, Regex("<w:tcMar>").findAll(xml).count())
            assertTrue(xml.contains("""<w:tc><w:p><w:pPr>"""))
        }
    }

    @Test
    fun writeDocx_serializesInsideHAndInsideVBordersInSchemaOrder() = runBlocking {
        val nested = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("N1"))))), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("N2"))))))),
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("N3"))))), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("N4")))))))
            ),
            hasBorders = false,
            insideHBorder = WordCellBorder(colorArgb = 0xFF0EA5E9L, widthPt = 1.0f, style = WordBorderStyle.DASHED),
            insideVBorder = WordCellBorder(colorArgb = 0xFF000000L, widthPt = 0f, style = WordBorderStyle.NONE)
        )
        val outer = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("A")))), nestedTables = listOf(nested)), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("B"))))))),
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("C"))))), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("D")))))))
            ),
            borderColorArgb = 0xFF111827L,
            borderWidthPt = 1.0f,
            borderStyle = WordBorderStyle.SINGLE,
            insideHBorder = WordCellBorder(colorArgb = 0xFFDC2626L, widthPt = 1.5f, style = WordBorderStyle.DOUBLE),
            insideVBorder = WordCellBorder(colorArgb = 0xFF16A34AL, widthPt = 0.75f, style = WordBorderStyle.DOTTED)
        )

        val outFile = tempFolder.newFile("inside_hv.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "inside_hv", blocks = listOf(outer)), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(xml.contains("""<w:insideH w:val="double" w:sz="12" w:space="0" w:color="DC2626"/>"""))
            assertTrue(xml.contains("""<w:insideV w:val="dotted" w:sz="6" w:space="0" w:color="16A34A"/>"""))
            // Nested table insideH only + insideV none
            assertTrue(xml.contains("""<w:insideH w:val="dashed" w:sz="8" w:space="0" w:color="0EA5E9"/>"""))
            assertTrue(xml.contains("""<w:insideV w:val="none" w:sz="0" w:space="0" w:color="auto"/>"""))

            // Verify schema order inside first <w:tblBorders>: top, left, bottom, right, insideH, insideV
            val tblBordersStart = xml.indexOf("<w:tblBorders>")
            val tblBordersEnd = xml.indexOf("</w:tblBorders>", tblBordersStart)
            val block = xml.substring(tblBordersStart, tblBordersEnd)
            val iTop = block.indexOf("<w:top ")
            val iLeft = block.indexOf("<w:left ")
            val iBot = block.indexOf("<w:bottom ")
            val iRight = block.indexOf("<w:right ")
            val iH = block.indexOf("<w:insideH ")
            val iV = block.indexOf("<w:insideV ")
            assertTrue(iTop in 0 until iLeft && iLeft < iBot && iBot < iRight && iRight < iH && iH < iV)
        }
    }

    @Test
    fun writeDocx_serializesFourIndependentOuterTableBorders() = runBlocking {
        val outerBorders = WordCellBorders(
            top = WordCellBorder(colorArgb = 0xFFDC2626L, widthPt = 2.0f, style = WordBorderStyle.DOUBLE),
            left = WordCellBorder(colorArgb = 0xFF2563EBL, widthPt = 1.5f, style = WordBorderStyle.DASHED),
            bottom = WordCellBorder(colorArgb = 0xFF16A34AL, widthPt = 1.0f, style = WordBorderStyle.DOTTED),
            right = WordCellBorder(colorArgb = 0xFF9333EAL, widthPt = 0.75f, style = WordBorderStyle.SINGLE)
        )
        val table = WordBlock.Table(
            rows = listOf(
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("T1"))))), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("T2"))))))),
                TableRow(cells = listOf(TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("T3"))))), TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("T4")))))))
            ),
            outerBorders = outerBorders,
            insideHBorder = WordCellBorder(colorArgb = 0xFFF59E0BL, widthPt = 0.5f, style = WordBorderStyle.SINGLE),
            insideVBorder = WordCellBorder(colorArgb = 0xFF06B6D4L, widthPt = 0.5f, style = WordBorderStyle.SINGLE)
        )

        val outFile = tempFolder.newFile("four_outer_borders.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "four_outer", blocks = listOf(table)), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(xml.contains("""<w:top w:val="double" w:sz="16" w:space="0" w:color="DC2626"/>"""))
            assertTrue(xml.contains("""<w:left w:val="dashed" w:sz="12" w:space="0" w:color="2563EB"/>"""))
            assertTrue(xml.contains("""<w:bottom w:val="dotted" w:sz="8" w:space="0" w:color="16A34A"/>"""))
            assertTrue(xml.contains("""<w:right w:val="single" w:sz="6" w:space="0" w:color="9333EA"/>"""))
            assertTrue(xml.contains("""<w:insideH w:val="single" w:sz="4" w:space="0" w:color="F59E0B"/>"""))
            assertTrue(xml.contains("""<w:insideV w:val="single" w:sz="4" w:space="0" w:color="06B6D4"/>"""))
        }
    }
}
