package com.apusapp.word

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile

class DocxTableStyleInheritanceUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeDocx_preservesResolvedOuterInsideAndConditionalCellBordersInXml() = runBlocking {
        val table = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Header")))),
                            backgroundColorArgb = 0xFFDBEAFEL,
                            borders = WordCellBorders(
                                bottom = WordCellBorder(0xFF1D4ED8L, 2.0f, WordBorderStyle.DOUBLE)
                            )
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Header2")))),
                            backgroundColorArgb = 0xFFDBEAFEL
                        )
                    )
                ),
                TableRow(
                    cells = listOf(
                        TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Body1"))))),
                        TableCell(paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Body2")))))
                    )
                )
            ),
            outerBorders = WordCellBorders(
                top = WordCellBorder(0xFFB91C1CL, 1.5f, WordBorderStyle.DOUBLE),
                left = WordCellBorder(0xFF2563EBL, 1.5f, WordBorderStyle.DASHED),
                bottom = WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE),
                right = WordCellBorder(0xFF9333EAL, 0.5f, WordBorderStyle.DOTTED)
            ),
            insideHBorder = WordCellBorder(0xFFEA580CL, 0.75f, WordBorderStyle.SINGLE),
            insideVBorder = WordCellBorder(0xFF0891B2L, 1.25f, WordBorderStyle.DASHED)
        )

        val outFile = tempFolder.newFile("resolved_style_borders.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "style_borders", blocks = listOf(table)), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(xml.contains("""<w:top w:val="double" w:sz="12" w:space="0" w:color="B91C1C"/>"""))
            assertTrue(xml.contains("""<w:left w:val="dashed" w:sz="12" w:space="0" w:color="2563EB"/>"""))
            assertTrue(xml.contains("""<w:bottom w:val="none" w:sz="0" w:space="0" w:color="auto"/>"""))
            assertTrue(xml.contains("""<w:right w:val="dotted" w:sz="4" w:space="0" w:color="9333EA"/>"""))
            assertTrue(xml.contains("""<w:insideH w:val="single" w:sz="6" w:space="0" w:color="EA580C"/>"""))
            assertTrue(xml.contains("""<w:insideV w:val="dashed" w:sz="10" w:space="0" w:color="0891B2"/>"""))
            assertTrue(xml.contains("""w:fill="DBEAFE""""))
            assertTrue(xml.contains("""<w:bottom w:val="double" w:sz="16" w:space="0" w:color="1D4ED8"/>"""))
        }
    }

    @Test
    fun writeDocx_preservesAlternatingBandedCellShadingAndBordersInXml() = runBlocking {
        val table = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Band1")))),
                            backgroundColorArgb = 0xFFF1F5F9L,
                            borders = WordCellBorders(bottom = WordCellBorder(0xFF94A3B8L, 0.5f, WordBorderStyle.SINGLE))
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Band1b")))),
                            backgroundColorArgb = 0xFFE2E8F0L
                        )
                    )
                ),
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Band2")))),
                            backgroundColorArgb = 0xFFFEF3C7L
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("Direct")))),
                            backgroundColorArgb = 0xFFFCA5A5L
                        )
                    )
                )
            )
        )

        val outFile = tempFolder.newFile("banded_cells.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "banded", blocks = listOf(table)), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(xml.contains("""w:fill="F1F5F9""""))
            assertTrue(xml.contains("""w:fill="E2E8F0""""))
            assertTrue(xml.contains("""w:fill="FEF3C7""""))
            assertTrue(xml.contains("""w:fill="FCA5A5""""))
            assertTrue(xml.contains("""<w:bottom w:val="single" w:sz="4" w:space="0" w:color="94A3B8"/>"""))
        }
    }

    @Test
    fun writeDocx_preservesCustomMultiRowAndMultiColumnBandGroupShading() = runBlocking {
        val rows = (0 until 4).map { r ->
            val fill = if (r / 2 == 0) 0xFFF1F5F9L else 0xFFE2E8F0L
            TableRow(
                cells = (0 until 4).map { c ->
                    TableCell(
                        paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("R${r}C${c}")))),
                        backgroundColorArgb = if (c / 2 == 1 && r / 2 == 0) 0xFFBAE6FDL else fill
                    )
                }
            )
        }
        val outFile = tempFolder.newFile("custom_band_size.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "custom_band", blocks = listOf(WordBlock.Table(rows = rows))), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(xml.contains("""w:fill="F1F5F9""""))
            assertTrue(xml.contains("""w:fill="E2E8F0""""))
            assertTrue(xml.contains("""w:fill="BAE6FD""""))
        }
    }

    @Test
    fun writeDocx_preservesFourCornerCellShadingAndBordersInXml() = runBlocking {
        val table = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("NW")))),
                            backgroundColorArgb = 0xFFDC2626L,
                            borders = WordCellBorders(top = WordCellBorder(0xFF991B1BL, 1.5f, WordBorderStyle.DOUBLE))
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("NE")))),
                            backgroundColorArgb = 0xFF2563EBL,
                            borders = WordCellBorders(right = WordCellBorder(0xFF1E40AFL, 1.0f, WordBorderStyle.DASHED))
                        )
                    )
                ),
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("SW")))),
                            backgroundColorArgb = 0xFF16A34AL,
                            borders = WordCellBorders(left = WordCellBorder(0xFF166534L, 1.0f, WordBorderStyle.DOTTED))
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("SE")))),
                            backgroundColorArgb = 0xFF9333EAL,
                            borders = WordCellBorders(bottom = WordCellBorder(0xFF6B21A8L, 2.0f, WordBorderStyle.SINGLE))
                        )
                    )
                )
            )
        )

        val outFile = tempFolder.newFile("corner_cells.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "corners", blocks = listOf(table)), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(xml.contains("""w:fill="DC2626""""))
            assertTrue(xml.contains("""w:fill="2563EB""""))
            assertTrue(xml.contains("""w:fill="16A34A""""))
            assertTrue(xml.contains("""w:fill="9333EA""""))
            assertTrue(xml.contains("""<w:top w:val="double" w:sz="12" w:space="0" w:color="991B1B"/>"""))
            assertTrue(xml.contains("""<w:right w:val="dashed" w:sz="8" w:space="0" w:color="1E40AF"/>"""))
            assertTrue(xml.contains("""<w:left w:val="dotted" w:sz="8" w:space="0" w:color="166534"/>"""))
            assertTrue(xml.contains("""<w:bottom w:val="single" w:sz="16" w:space="0" w:color="6B21A8"/>"""))
        }
    }

    @Test
    fun writeDocx_preservesProjectedConditionalTableBordersAcrossCells() = runBlocking {
        val table = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("H1")))),
                            borders = WordCellBorders(
                                top = WordCellBorder(0xFFDC2626L, 1.5f, WordBorderStyle.DOUBLE),
                                bottom = WordCellBorder(0xFF2563EBL, 1.0f, WordBorderStyle.SINGLE),
                                left = WordCellBorder(0xFF16A34AL, 1.0f, WordBorderStyle.DASHED),
                                right = WordCellBorder(0xFF9333EAL, 0.5f, WordBorderStyle.DOTTED)
                            )
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("H2")))),
                            borders = WordCellBorders(
                                top = WordCellBorder(0xFFDC2626L, 1.5f, WordBorderStyle.DOUBLE),
                                bottom = WordCellBorder(0xFF2563EBL, 1.0f, WordBorderStyle.SINGLE),
                                left = WordCellBorder(0xFF9333EAL, 0.5f, WordBorderStyle.DOTTED),
                                right = WordCellBorder(0xFF16A34AL, 1.0f, WordBorderStyle.DASHED)
                            )
                        )
                    )
                )
            )
        )
        val outFile = tempFolder.newFile("cond_tbl_borders.docx")
        DocxWriter.writeDocx(WordDocumentModel(title = "cond_tbl_borders", blocks = listOf(table)), outFile).getOrThrow()

        ZipFile(outFile).use { zf ->
            val xml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            assertTrue(xml.contains("""<w:top w:val="double" w:sz="12" w:space="0" w:color="DC2626"/>"""))
            assertTrue(xml.contains("""<w:bottom w:val="single" w:sz="8" w:space="0" w:color="2563EB"/>"""))
            assertTrue(xml.contains("""<w:left w:val="dashed" w:sz="8" w:space="0" w:color="16A34A"/>"""))
            assertTrue(xml.contains("""<w:right w:val="dotted" w:sz="4" w:space="0" w:color="9333EA"/>"""))
        }
    }

    @Test
    fun writeDocx_preservesStructuralConditionalTblBordersAndBasedOnInStylesXml() = runBlocking {
        val baseStyle = WordTableStyle(
            styleId = "BaseStructural",
            name = "Base Structural",
            outerBorders = WordCellBorders(
                top = WordCellBorder(0xFFCBD5E1L, 0.5f, WordBorderStyle.SINGLE),
                bottom = WordCellBorder(0xFFCBD5E1L, 0.5f, WordBorderStyle.SINGLE)
            ),
            insideHBorder = WordCellBorder(0xFFE2E8F0L, 0.5f, WordBorderStyle.SINGLE)
        )
        val allCond = WordTableStyleConditional(
            tableBorders = WordTableBorderSet(
                top = WordCellBorder(0xFFDC2626L, 1.5f, WordBorderStyle.DOUBLE),
                bottom = WordCellBorder(0xFF2563EBL, 1.0f, WordBorderStyle.SINGLE),
                left = WordCellBorder(0xFF16A34AL, 1.0f, WordBorderStyle.DASHED),
                right = WordCellBorder(0xFF9333EAL, 0.5f, WordBorderStyle.DOTTED),
                insideH = WordCellBorder(0xFFEA580CL, 0.75f, WordBorderStyle.SINGLE),
                insideV = WordCellBorder(0xFF0891B2L, 1.25f, WordBorderStyle.DASHED)
            )
        )
        val childStyle = WordTableStyle(
            styleId = "ChildStructural",
            name = "Child Structural",
            basedOnId = "BaseStructural",
            firstRow = allCond,
            lastRow = allCond,
            firstCol = allCond,
            lastCol = allCond,
            band1Horz = allCond,
            band2Horz = allCond,
            band1Vert = allCond,
            band2Vert = allCond,
            nwCell = allCond,
            neCell = allCond,
            swCell = allCond,
            seCell = allCond,
            rowBandSize = 2,
            colBandSize = 3
        )

        val table = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("PlainStyled")))),
                            borders = WordCellBorders(top = WordCellBorder(0xFFDC2626L, 1.5f, WordBorderStyle.DOUBLE)) // projected only
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("DirectCell")))),
                            borders = WordCellBorders(top = WordCellBorder(0xFF000000L, 2.0f, WordBorderStyle.SINGLE)),
                            directBorders = WordCellBorders(top = WordCellBorder(0xFF000000L, 2.0f, WordBorderStyle.SINGLE))
                        )
                    )
                )
            ),
            tableStyleId = "ChildStructural",
            tableLook = WordTableLook(firstRow = true, lastRow = true, firstColumn = true, lastColumn = false, noHBand = false, noVBand = true),
            directOuterBorders = WordCellBorders(top = WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE))
        )

        val outFile = tempFolder.newFile("structural_cond_styles.docx")
        DocxWriter.writeDocx(
            WordDocumentModel(
                title = "structural",
                blocks = listOf(table),
                tableStyles = linkedMapOf("BaseStructural" to baseStyle, "ChildStructural" to childStyle)
            ),
            outFile
        ).getOrThrow()

        ZipFile(outFile).use { zf ->
            val stylesXml = zf.getInputStream(zf.getEntry("word/styles.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            val docXml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }

            assertTrue(stylesXml.contains("""<w:style w:type="table" w:styleId="BaseStructural">"""))
            assertTrue(stylesXml.contains("""<w:style w:type="table" w:styleId="ChildStructural">"""))
            assertTrue(stylesXml.contains("""<w:basedOn w:val="BaseStructural"/>"""))
            assertTrue(stylesXml.contains("""<w:tblStyleRowBandSize w:val="2"/>"""))
            assertTrue(stylesXml.contains("""<w:tblStyleColBandSize w:val="3"/>"""))
            listOf(
                "firstRow", "lastRow", "firstCol", "lastCol",
                "band1Horz", "band2Horz", "band1Vert", "band2Vert",
                "nwCell", "neCell", "swCell", "seCell"
            ).forEach { condType ->
                assertTrue("Missing tblStylePr $condType", stylesXml.contains("""<w:tblStylePr w:type="$condType">"""))
            }
            assertTrue(stylesXml.contains("""<w:top w:val="double" w:sz="12" w:space="0" w:color="DC2626"/>"""))
            assertTrue(stylesXml.contains("""<w:insideH w:val="single" w:sz="6" w:space="0" w:color="EA580C"/>"""))
            assertTrue(stylesXml.contains("""<w:insideV w:val="dashed" w:sz="10" w:space="0" w:color="0891B2"/>"""))

            // document.xml keeps tblStyle, tblLook, direct none top border, and avoids flattening projected cell borders
            assertTrue(docXml.contains("""<w:tblStyle w:val="ChildStructural"/>"""))
            assertTrue(docXml.contains("""w:noVBand="1""""))
            assertTrue(docXml.contains("""<w:tblBorders><w:top w:val="none" w:sz="0" w:space="0" w:color="auto"/></w:tblBorders>"""))
            // Only the cell with directBorders has <w:tcBorders>
            assertEquals(1, docXml.split("<w:tcBorders>").size - 1)
            assertTrue(docXml.contains("""<w:top w:val="single" w:sz="16" w:space="0" w:color="000000"/>"""))
        }
    }

    @Test
    fun writeDocx_separatesDirectAndConditionalCellShadingWithoutDuplication() = runBlocking {
        val style = WordTableStyle(
            styleId = "ShadedStyle",
            firstRow = WordTableStyleConditional(shadingArgb = 0xFFDBEAFEL)
        )
        val styledTable = WordBlock.Table(
            tableStyleId = "ShadedStyle",
            tableLook = WordTableLook(firstRow = true),
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("CondOnly")))),
                            backgroundColorArgb = 0xFFDBEAFEL,
                            directBackgroundColorArgb = null,
                            conditionalBackgroundColorArgb = 0xFFDBEAFEL
                        ),
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("DirectOverride")))),
                            backgroundColorArgb = 0xFFEF4444L,
                            directBackgroundColorArgb = 0xFFEF4444L,
                            conditionalBackgroundColorArgb = 0xFFDBEAFEL
                        )
                    )
                )
            )
        )
        val plainTable = WordBlock.Table(
            rows = listOf(
                TableRow(
                    cells = listOf(
                        TableCell(
                            paragraphs = listOf(WordBlock.Paragraph(runs = listOf(WordTextRun("DirectOnly")))),
                            backgroundColorArgb = 0xFFFEF3C7L,
                            directBackgroundColorArgb = 0xFFFEF3C7L
                        )
                    )
                )
            )
        )

        val outFile = tempFolder.newFile("separate_shading.docx")
        DocxWriter.writeDocx(
            WordDocumentModel(
                title = "shading",
                blocks = listOf(styledTable, plainTable),
                tableStyles = mapOf("ShadedStyle" to style)
            ),
            outFile
        ).getOrThrow()

        ZipFile(outFile).use { zf ->
            val stylesXml = zf.getInputStream(zf.getEntry("word/styles.xml")).use { String(it.readBytes(), Charsets.UTF_8) }
            val docXml = zf.getInputStream(zf.getEntry("word/document.xml")).use { String(it.readBytes(), Charsets.UTF_8) }

            assertTrue(stylesXml.contains("""<w:tblStylePr w:type="firstRow"><w:tcPr><w:shd w:val="clear" w:color="auto" w:fill="DBEAFE"/></w:tcPr></w:tblStylePr>"""))
            assertFalse("Conditional shading must not be duplicated as direct tcPr/shd", docXml.contains("""w:fill="DBEAFE""""))
            assertTrue(docXml.contains("""w:fill="EF4444""""))
            assertTrue(docXml.contains("""w:fill="FEF3C7""""))
        }
    }
}
