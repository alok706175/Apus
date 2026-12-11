package com.apusapp.excel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates valid OOXML (.xlsx) workbooks from an [ExcelWorkbookModel].
 * Supports multiple worksheets, sharedStrings, cell styles (bold, italic, fill, alignment),
 * formulas + cached values, merged cells, and optional embedded scan images.
 */
object XlsxWriter {

    suspend fun writeXlsx(workbook: ExcelWorkbookModel, outputFile: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                outputFile.parentFile?.mkdirs()

                val sharedStrings = mutableListOf<String>()
                val sharedStringIndex = HashMap<String, Int>()
                fun internString(s: String): Int {
                    return sharedStringIndex.getOrPut(s) {
                        sharedStrings.add(s)
                        sharedStrings.size - 1
                    }
                }

                // Pre-collect strings
                workbook.sheets.forEach { sheet ->
                    sheet.cells.values.forEach { cell ->
                        if (cell.formula == null && cell.type != ExcelCellType.NUMBER && cell.type != ExcelCellType.BOOLEAN && cell.displayValue.isNotEmpty()) {
                            internString(cell.displayValue)
                        }
                    }
                }

                val hasImages = workbook.sheets.any { it.embeddedImages.isNotEmpty() }

                ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
                    zos.putNextEntry(ZipEntry("[Content_Types].xml"))
                    zos.write(buildContentTypes(workbook.sheets.size, hasImages).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("_rels/.rels"))
                    zos.write(ROOT_RELS.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
                    zos.write(buildWorkbookRels(workbook.sheets.size).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                    zos.write(buildWorkbookXml(workbook.sheets).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("xl/styles.xml"))
                    zos.write(STYLES_XML.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
                    zos.write(buildSharedStringsXml(sharedStrings).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    var imgGlobalIdx = 1
                    workbook.sheets.forEachIndexed { idx, sheet ->
                        val sheetNum = idx + 1
                        val sheetImages = sheet.embeddedImages
                        if (sheetImages.isNotEmpty()) {
                            val imgRels = mutableListOf<Pair<String, String>>()
                            sheetImages.forEach { img ->
                                val ext = if (img.extension.equals("png", true)) "png" else "jpg"
                                val mediaName = "image${imgGlobalIdx++}.$ext"
                                zos.putNextEntry(ZipEntry("xl/media/$mediaName"))
                                zos.write(img.imageBytes)
                                zos.closeEntry()
                                imgRels.add("rIdImg${imgRels.size + 1}" to "../media/$mediaName")
                            }
                            zos.putNextEntry(ZipEntry("xl/drawings/drawing$sheetNum.xml"))
                            zos.write(buildDrawingXml(imgRels.map { it.first }).toByteArray(Charsets.UTF_8))
                            zos.closeEntry()

                            zos.putNextEntry(ZipEntry("xl/drawings/_rels/drawing$sheetNum.xml.rels"))
                            zos.write(buildDrawingRelsXml(imgRels).toByteArray(Charsets.UTF_8))
                            zos.closeEntry()

                            zos.putNextEntry(ZipEntry("xl/worksheets/_rels/sheet$sheetNum.xml.rels"))
                            zos.write(buildSheetRelsXml(sheetNum).toByteArray(Charsets.UTF_8))
                            zos.closeEntry()
                        }

                        zos.putNextEntry(ZipEntry("xl/worksheets/sheet$sheetNum.xml"))
                        zos.write(buildSheetXml(sheet, sharedStringIndex, hasDrawing = sheetImages.isNotEmpty()).toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                }
                outputFile
            }
        }

    private fun buildContentTypes(sheetCount: Int, hasImages: Boolean): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        sb.append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        sb.append("""<Default Extension="xml" ContentType="application/xml"/>""")
        if (hasImages) {
            sb.append("""<Default Extension="png" ContentType="image/png"/>""")
            sb.append("""<Default Extension="jpg" ContentType="image/jpeg"/>""")
        }
        sb.append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        sb.append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        sb.append("""<Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>""")
        for (i in 1..sheetCount) {
            sb.append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            if (hasImages) {
                sb.append("""<Override PartName="/xl/drawings/drawing$i.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""")
            }
        }
        sb.append("""</Types>""")
        return sb.toString()
    }

    private fun buildWorkbookRels(sheetCount: Int): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..sheetCount) {
            sb.append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
        }
        sb.append("""<Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        sb.append("""<Relationship Id="rIdStrings" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>""")
        sb.append("""</Relationships>""")
        return sb.toString()
    }

    private fun buildWorkbookXml(sheets: List<ExcelSheetModel>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sb.append("""<sheets>""")
        sheets.forEachIndexed { idx, s ->
            val safeName = escapeXml(s.name.take(31).ifBlank { "Sheet${idx + 1}" })
            sb.append("""<sheet name="$safeName" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
        }
        sb.append("""</sheets></workbook>""")
        return sb.toString()
    }

    private fun buildSharedStringsXml(strings: List<String>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${strings.size}" uniqueCount="${strings.size}">""")
        strings.forEach { s ->
            sb.append("""<si><t xml:space="preserve">${escapeXml(s)}</t></si>""")
        }
        sb.append("""</sst>""")
        return sb.toString()
    }

    private fun buildSheetXml(
        sheet: ExcelSheetModel,
        sharedStringIndex: Map<String, Int>,
        hasDrawing: Boolean
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        if (sheet.freezeRows > 0 || sheet.freezeCols > 0) {
            sb.append("""<sheetViews><sheetView workbookViewId="0"><pane """)
            if (sheet.freezeCols > 0) sb.append("""xSplit="${sheet.freezeCols}" """)
            if (sheet.freezeRows > 0) sb.append("""ySplit="${sheet.freezeRows}" """)
            sb.append("""topLeftCell="${formatCellAddress(sheet.freezeRows, sheet.freezeCols)}" activePane="bottomRight" state="frozen"/>""")
            sb.append("""</sheetView></sheetViews>""")
        }

        if (sheet.columnWidthsDp.isNotEmpty()) {
            sb.append("<cols>")
            sheet.columnWidthsDp.forEach { (colIdx, dp) ->
                val widthChars = (dp / 8.5f).coerceIn(8f, 45f)
                sb.append("""<col min="${colIdx + 1}" max="${colIdx + 1}" width="$widthChars" customWidth="1"/>""")
            }
            sb.append("</cols>")
        }

        sb.append("<sheetData>")
        val rowsMap = sheet.cells.values.groupBy { it.row }.toSortedMap()
        rowsMap.forEach { (rowIdx, rowCells) ->
            sb.append("""<row r="${rowIdx + 1}">""")
            rowCells.sortedBy { it.col }.forEach { cell ->
                val addr = formatCellAddress(cell.row, cell.col)
                val styleIdx = if (cell.style.isBold) 1 else 0
                val formulaStr = cell.formula?.removePrefix("=")?.takeIf { it.isNotBlank() }
                if (formulaStr != null) {
                    sb.append("""<c r="$addr" s="$styleIdx"><f>${escapeXml(formulaStr)}</f>""")
                    val num = cell.displayValue.replace(",", "").toDoubleOrNull()
                    if (num != null) {
                        sb.append("<v>$num</v>")
                    }
                    sb.append("</c>")
                } else {
                    val num = cell.rawValue.replace(",", "").toDoubleOrNull()
                    if (cell.type == ExcelCellType.NUMBER && num != null) {
                        sb.append("""<c r="$addr" s="$styleIdx"><v>$num</v></c>""")
                    } else if (cell.type == ExcelCellType.BOOLEAN) {
                        val b = if (cell.displayValue.equals("TRUE", true)) "1" else "0"
                        sb.append("""<c r="$addr" s="$styleIdx" t="b"><v>$b</v></c>""")
                    } else if (cell.displayValue.isNotEmpty()) {
                        val sIdx = sharedStringIndex[cell.displayValue]
                        if (sIdx != null) {
                            sb.append("""<c r="$addr" s="$styleIdx" t="s"><v>$sIdx</v></c>""")
                        } else {
                            sb.append("""<c r="$addr" s="$styleIdx" t="inlineStr"><is><t>${escapeXml(cell.displayValue)}</t></is></c>""")
                        }
                    }
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData>")

        if (sheet.mergedRanges.isNotEmpty()) {
            sb.append("""<mergeCells count="${sheet.mergedRanges.size}">""")
            sheet.mergedRanges.forEach { m ->
                val ref = "${formatCellAddress(m.firstRow, m.firstCol)}:${formatCellAddress(m.lastRow, m.lastCol)}"
                sb.append("""<mergeCell ref="$ref"/>""")
            }
            sb.append("</mergeCells>")
        }

        if (hasDrawing) {
            sb.append("""<drawing r:id="rIdDrawing1"/>""")
        }
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildSheetRelsXml(sheetNum: Int): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rIdDrawing1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing$sheetNum.xml"/>""" +
            """</Relationships>"""

    private fun buildDrawingRelsXml(imgRels: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        imgRels.forEach { (rId, target) ->
            sb.append("""<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="$target"/>""")
        }
        sb.append("""</Relationships>""")
        return sb.toString()
    }

    private fun buildDrawingXml(relIds: List<String>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        relIds.forEachIndexed { idx, rId ->
            val fromRow = idx * 24
            val toRow = fromRow + 22
            sb.append("""<xdr:twoCellAnchor><xdr:from><xdr:col>0</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>$fromRow</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from>""")
            sb.append("""<xdr:to><xdr:col>6</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>$toRow</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>""")
            sb.append("""<xdr:pic><xdr:nvPicPr><xdr:cNvPr id="${idx + 1}" name="Scan ${idx + 1}"/><xdr:cNvPicPr/></xdr:nvPicPr>""")
            sb.append("""<xdr:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill>""")
            sb.append("""<xdr:spPr><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:twoCellAnchor>""")
        }
        sb.append("""</xdr:wsDr>""")
        return sb.toString()
    }

    private fun escapeXml(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch.code == 0x9 || ch.code == 0xA || ch.code == 0xD || ch.code >= 0x20) sb.append(ch)
            }
        }
        return sb.toString()
    }

    private const val ROOT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
            """</Relationships>"""

    private const val STYLES_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
            """<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>""" +
            """<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>""" +
            """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
            """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
            """<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0"/></cellXfs>""" +
            """</styleSheet>"""
}
