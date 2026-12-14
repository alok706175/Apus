package com.apusapp.excel

import org.apache.poi.EncryptedDocumentException
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.HorizontalAlignment
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Legacy Excel (.xls, BIFF8 OLE2 binary) parser using Apache POI HSSFWorkbook.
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

                for (sIdx in 0 until wb.numberOfSheets) {
                    val hSheet = wb.getSheetAt(sIdx)
                    val isHidden = wb.isSheetHidden(sIdx) || wb.isSheetVeryHidden(sIdx)
                    val cells = HashMap<Long, ExcelCell>()
                    val colWidths = mutableMapOf<Int, Float>()
                    val rowHeights = mutableMapOf<Int, Float>()
                    var maxRow = 0
                    var maxCol = 0

                    for (row in hSheet) {
                        val rIdx = row.rowNum
                        if (row.heightInPoints > 0f) {
                            rowHeights[rIdx] = (row.heightInPoints * 1.4f).coerceIn(28f, 140f)
                        }
                        for (cell in row) {
                            val cIdx = cell.columnIndex
                            maxRow = maxOf(maxRow, rIdx)
                            maxCol = maxOf(maxCol, cIdx)

                            if (!colWidths.containsKey(cIdx)) {
                                val wChars = (hSheet.getColumnWidth(cIdx) / 256f)
                                if (wChars > 0f) colWidths[cIdx] = (wChars * 8.5f).coerceIn(48f, 280f)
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

                            val display = when (effectiveType) {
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
                                else -> formatter.formatCellValue(cell)
                            }

                            val cStyle = cell.cellStyle
                            val font = cStyle?.let { wb.getFontAt(it.fontIndex) }
                            val align = when (cStyle?.alignment) {
                                HorizontalAlignment.CENTER, HorizontalAlignment.CENTER_SELECTION -> ExcelAlignment.CENTER
                                HorizontalAlignment.RIGHT -> ExcelAlignment.RIGHT
                                else -> if (excelType == ExcelCellType.NUMBER) ExcelAlignment.RIGHT else ExcelAlignment.LEFT
                            }

                            if (display.isNotEmpty() || formulaStr != null) {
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
                                        alignment = align,
                                        wrapText = cStyle?.wrapText ?: false,
                                        hasBorder = true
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
                            freezeCols = freezeCols
                        )
                    )
                }

                ExcelWorkbookModel(
                    title = file.nameWithoutExtension,
                    sheets = sheets.ifEmpty {
                        listOf(ExcelSheetModel(name = "Sheet1", rowCount = 1, colCount = 1, cells = emptyMap()))
                    },
                    format = "XLS",
                    isReadOnlyLegacy = true,
                    sourceFile = file
                )
            } finally {
                wb.close()
            }
        }
    }
}
