package com.apusapp.excel

import org.apache.poi.EncryptedDocumentException
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.BorderStyle
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.Font
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.usermodel.VerticalAlignment
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Legacy Excel (.xls, BIFF8 OLE2 binary) read-only parser using Apache POI HSSFWorkbook.
 */
object XlsParser {

    fun parse(file: File): Result<ExcelWorkbookModel> = runCatching {
        FileInputStream(file).use { fis ->
            val wb = try {
                HSSFWorkbook(fis)
            } catch (e: EncryptedDocumentException) {
                throw SecurityException("This .xls workbook is password-protected and cannot be opened.")
            }

            try {
                val formatter = DataFormatter(Locale.getDefault())
                val sheets = mutableListOf<ExcelSheetModel>()
                val summary = runCatching { wb.summaryInformation }.getOrNull()
                val author = runCatching { summary?.author.orEmpty() }.getOrDefault("")
                val title = runCatching { summary?.title?.takeIf { it.isNotBlank() } }.getOrNull()
                    ?: file.nameWithoutExtension

                val wbPictures = runCatching {
                    wb.allPictures.mapIndexedNotNull { idx, pic ->
                        val bytes = pic.data
                        if (bytes == null || bytes.isEmpty()) null
                        else {
                            val ext = pic.suggestFileExtension()?.ifBlank { "png" } ?: "png"
                            ExcelEmbeddedImage(
                                imageBytes = bytes,
                                extension = ext,
                                name = "Picture ${idx + 1}"
                            )
                        }
                    }
                }.getOrDefault(emptyList())

                for (sIdx in 0 until wb.numberOfSheets) {
                    val hSheet = wb.getSheetAt(sIdx)
                    val isHidden = wb.isSheetHidden(sIdx) || wb.isSheetVeryHidden(sIdx)
                    val cells = HashMap<Long, ExcelCell>()
                    val colWidths = mutableMapOf<Int, Float>()
                    val rowHeights = mutableMapOf<Int, Float>()
                    val hiddenRows = mutableSetOf<Int>()
                    val hiddenCols = mutableSetOf<Int>()
                    var maxRow = 0
                    var maxCol = 0

                    for (row in hSheet) {
                        val rIdx = row.rowNum
                        if (row.zeroHeight) {
                            hiddenRows.add(rIdx)
                        }
                        if (row.heightInPoints > 0f) {
                            rowHeights[rIdx] = (row.heightInPoints * 1.4f).coerceIn(24f, 160f)
                        }
                        for (cell in row) {
                            val cIdx = cell.columnIndex
                            maxRow = maxOf(maxRow, rIdx)
                            maxCol = maxOf(maxCol, cIdx)

                            if (!colWidths.containsKey(cIdx)) {
                                val wChars = (hSheet.getColumnWidth(cIdx) / 256f)
                                if (wChars > 0f) colWidths[cIdx] = (wChars * 8.5f).coerceIn(44f, 300f)
                            }
                            if (hSheet.isColumnHidden(cIdx)) {
                                hiddenCols.add(cIdx)
                            }

                            val formulaStr: String? = if (cell.cellType == CellType.FORMULA) {
                                runCatching { "=${cell.cellFormula}" }.getOrNull()
                            } else null

                            val effectiveType = if (cell.cellType == CellType.FORMULA) {
                                cell.cachedFormulaResultType
                            } else {
                                cell.cellType
                            }

                            val excelType = when (cell.cellType) {
                                CellType.FORMULA -> ExcelCellType.FORMULA
                                CellType.NUMERIC -> ExcelCellType.NUMBER
                                CellType.BOOLEAN -> ExcelCellType.BOOLEAN
                                CellType.ERROR -> ExcelCellType.ERROR
                                CellType.BLANK -> ExcelCellType.EMPTY
                                else -> ExcelCellType.STRING
                            }

                            val rawDisplay = when (effectiveType) {
                                CellType.NUMERIC -> {
                                    if (DateUtil.isCellDateFormatted(cell)) {
                                        runCatching {
                                            SimpleDateFormat("dd-MMM-yyyy", Locale.getDefault()).format(cell.dateCellValue)
                                        }.getOrDefault(formatter.formatCellValue(cell))
                                    } else {
                                        formatter.formatCellValue(cell)
                                    }
                                }
                                CellType.BOOLEAN -> if (cell.booleanCellValue) "TRUE" else "FALSE"
                                CellType.ERROR -> "#ERR!"
                                CellType.BLANK -> ""
                                else -> runCatching { formatter.formatCellValue(cell) }.getOrDefault("")
                            }
                            val display = if (rawDisplay.isEmpty() && formulaStr != null) {
                                formulaStr
                            } else {
                                rawDisplay
                            }

                            val cStyle = cell.cellStyle
                            val font = cStyle?.let { runCatching { wb.getFontAt(it.fontIndex) }.getOrNull() }
                            val align = when (cStyle?.alignment) {
                                HorizontalAlignment.CENTER, HorizontalAlignment.CENTER_SELECTION -> ExcelAlignment.CENTER
                                HorizontalAlignment.RIGHT -> ExcelAlignment.RIGHT
                                else -> if (effectiveType == CellType.NUMERIC) ExcelAlignment.RIGHT else ExcelAlignment.LEFT
                            }
                            val vAlign = when (cStyle?.verticalAlignment) {
                                VerticalAlignment.TOP -> ExcelVerticalAlignment.TOP
                                VerticalAlignment.BOTTOM -> ExcelVerticalAlignment.BOTTOM
                                else -> ExcelVerticalAlignment.CENTER
                            }

                            val palette = runCatching { wb.customPalette }.getOrNull()
                            val bgArgb = if (cStyle?.fillPattern == FillPatternType.SOLID_FOREGROUND) {
                                runCatching {
                                    palette?.getColor(cStyle.fillForegroundColor)?.triplet?.let { rgb ->
                                        if (!(rgb[0] == 0.toShort() && rgb[1] == 0.toShort() && rgb[2] == 0.toShort())) {
                                            (0xFFL shl 24) or ((rgb[0].toLong() and 0xFF) shl 16) or ((rgb[1].toLong() and 0xFF) shl 8) or (rgb[2].toLong() and 0xFF)
                                        } else null
                                    }
                                }.getOrNull()
                            } else null

                            val fontColorArgb = runCatching {
                                font?.let { palette?.getColor(it.color)?.triplet }?.let { rgb ->
                                    (0xFFL shl 24) or ((rgb[0].toLong() and 0xFF) shl 16) or ((rgb[1].toLong() and 0xFF) shl 8) or (rgb[2].toLong() and 0xFF)
                                }
                            }.getOrNull() ?: 0xFF111827L

                            val borders = if (cStyle != null) {
                                val top = if (cStyle.borderTop != BorderStyle.NONE) ExcelCellBorder() else null
                                val bot = if (cStyle.borderBottom != BorderStyle.NONE) ExcelCellBorder() else null
                                val left = if (cStyle.borderLeft != BorderStyle.NONE) ExcelCellBorder() else null
                                val right = if (cStyle.borderRight != BorderStyle.NONE) ExcelCellBorder() else null
                                if (top != null || bot != null || left != null || right != null) {
                                    ExcelCellBorders(top = top, bottom = bot, left = left, right = right)
                                } else null
                            } else null

                            if (display.isNotEmpty() || formulaStr != null || bgArgb != null || borders != null) {
                                cells[cellKey(rIdx, cIdx)] = ExcelCell(
                                    row = rIdx,
                                    col = cIdx,
                                    displayValue = display,
                                    rawValue = display,
                                    formula = formulaStr,
                                    type = excelType,
                                    style = ExcelCellStyle(
                                        isBold = font?.bold ?: false,
                                        isItalic = font?.italic ?: false,
                                        fontSizeSp = (font?.fontHeightInPoints?.toFloat() ?: 11f).coerceIn(8f, 28f),
                                        textColorArgb = fontColorArgb,
                                        backgroundColorArgb = bgArgb,
                                        alignment = align,
                                        wrapText = cStyle?.wrapText ?: false,
                                        hasBorder = true,
                                        numberFormat = runCatching { cStyle?.dataFormatString }.getOrNull(),
                                        isUnderline = (font?.underline ?: Font.U_NONE) != Font.U_NONE,
                                        isStrikethrough = font?.strikeout ?: false,
                                        fontFamily = font?.fontName,
                                        verticalAlignment = vAlign,
                                        textRotationDeg = (cStyle?.rotation?.toInt() ?: 0),
                                        indentLevel = (cStyle?.indention?.toInt() ?: 0).coerceIn(0, 8),
                                        borders = borders
                                    )
                                )
                            }
                        }
                    }

                    val merged = hSheet.mergedRegions.map { reg ->
                        ExcelMergedRange(
                            firstRow = reg.firstRow,
                            lastRow = reg.lastRow,
                            firstCol = reg.firstColumn,
                            lastCol = reg.lastColumn
                        )
                    }

                    val paneInfo = hSheet.paneInformation
                    val freezeCols = if (paneInfo != null && paneInfo.isFreezePane) paneInfo.verticalSplitPosition.toInt() else 0
                    val freezeRows = if (paneInfo != null && paneInfo.isFreezePane) paneInfo.horizontalSplitPosition.toInt() else 0

                    sheets.add(
                        ExcelSheetModel(
                            name = hSheet.sheetName ?: "Sheet${sIdx + 1}",
                            isHidden = isHidden,
                            rowCount = (maxRow + 1).coerceAtLeast(1),
                            colCount = (maxCol + 1).coerceAtLeast(1),
                            cells = cells,
                            mergedRanges = merged,
                            columnWidthsDp = colWidths,
                            rowHeightsDp = rowHeights,
                            freezeRows = freezeRows,
                            freezeCols = freezeCols,
                            embeddedImages = if (sIdx == 0) wbPictures else emptyList(),
                            hiddenRows = hiddenRows,
                            hiddenCols = hiddenCols,
                            showGridlines = runCatching { hSheet.isDisplayGridlines }.getOrDefault(true)
                        )
                    )
                }

                ExcelWorkbookModel(
                    title = title,
                    sheets = sheets.ifEmpty {
                        listOf(ExcelSheetModel(name = "Sheet1", rowCount = 1, colCount = 1, cells = emptyMap()))
                    },
                    format = "XLS",
                    isReadOnlyLegacy = true,
                    sourceFile = file,
                    author = author
                )
            } finally {
                wb.close()
            }
        }
    }
}
