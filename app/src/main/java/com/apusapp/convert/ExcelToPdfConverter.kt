package com.apusapp.convert

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.apusapp.excel.*
import com.apusapp.utils.StorageLocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

enum class ExcelPdfScope {
    ALL_SHEETS,
    SELECTED_SHEET,
    CELL_RANGE
}

enum class ExcelPdfPaperSize(val label: String, val widthPt: Int, val heightPt: Int) {
    A4("A4", 595, 842),
    LETTER("Letter", 612, 792)
}

data class ExcelPdfExportConfig(
    val scope: ExcelPdfScope = ExcelPdfScope.ALL_SHEETS,
    val selectedSheetIndex: Int = 0,
    val cellRange: String = "",
    val landscape: Boolean = true,
    val paperSize: ExcelPdfPaperSize = ExcelPdfPaperSize.A4,
    val fitAllColumnsOnOnePage: Boolean = true,
    val repeatHeaderRow: Boolean = true,
    val showGridlines: Boolean = true,
    val includeSheetNames: Boolean = true,
    val marginPt: Float = 28f,
    val showPageNumbers: Boolean = true
)

data class ExcelToPdfResult(
    val outputFile: File,
    val pageCount: Int
)

/**
 * Offline Excel (.xls / .xlsx / .csv) -> Vector PDF converter.
 * Supports multi-sheet / selected-sheet / cell-range export, portrait/landscape, A4/Letter,
 * fit-columns-to-width, repeating header rows, gridlines, sheet titles, borders, colors, and page numbers.
 */
object ExcelToPdfConverter {

    suspend fun convertExcelToPdf(
        context: Context,
        excelFile: File,
        config: ExcelPdfExportConfig = ExcelPdfExportConfig(),
        customFileName: String? = null,
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): Result<ExcelToPdfResult> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress("Reading spreadsheet...", 0.10f)
            val workbook = ExcelWorkbookRepository.loadWorkbook(excelFile).getOrThrow()
            convertWorkbookToPdf(context, workbook, config, customFileName, onProgress).getOrThrow()
        }
    }

    suspend fun convertWorkbookToPdf(
        context: Context,
        workbook: ExcelWorkbookModel,
        config: ExcelPdfExportConfig = ExcelPdfExportConfig(),
        customFileName: String? = null,
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): Result<ExcelToPdfResult> = withContext(Dispatchers.IO) {
        runCatching {
            val pageW = if (config.landscape) config.paperSize.heightPt else config.paperSize.widthPt
            val pageH = if (config.landscape) config.paperSize.widthPt else config.paperSize.heightPt
            val margin = config.marginPt.coerceIn(16f, 72f)
            val availW = (pageW - margin * 2).coerceAtLeast(200f)
            val bottomLimit = pageH - margin - (if (config.showPageNumbers) 18f else 0f)

            val targetSheets = when (config.scope) {
                ExcelPdfScope.ALL_SHEETS -> workbook.sheets.filter { !it.isHidden }.ifEmpty { workbook.sheets }
                ExcelPdfScope.SELECTED_SHEET, ExcelPdfScope.CELL_RANGE -> {
                    listOf(workbook.sheets.getOrElse(config.selectedSheetIndex) { workbook.sheets.first() })
                }
            }

            val pdfDoc = PdfDocument()
            var pageNum = 1
            var currentPage = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            var canvas = currentPage.canvas
            var cursorY = margin

            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CBD5E1")
                style = Paint.Style.STROKE
                strokeWidth = 0.7f
            }
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#111827")
                textSize = 13f
                isFakeBoldText = true
            }
            val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#6B7280")
                textSize = 8.5f
            }

            fun finishCurrentAndStartNew() {
                if (config.showPageNumbers) {
                    val pStr = "Page $pageNum"
                    val pw = footerPaint.measureText(pStr)
                    canvas.drawText(pStr, pageW - margin - pw, pageH - margin * 0.45f, footerPaint)
                }
                pdfDoc.finishPage(currentPage)
                pageNum++
                currentPage = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                canvas = currentPage.canvas
                cursorY = margin
            }

            try {
                targetSheets.forEachIndexed { sIdx, sheet ->
                    coroutineContext.ensureActive()
                    onProgress("Rendering '${sheet.name}'...", 0.2f + 0.65f * ((sIdx + 1).toFloat() / targetSheets.size))

                    if (sIdx > 0) finishCurrentAndStartNew()

                    if (config.includeSheetNames) {
                        canvas.drawText(sheet.name, margin, cursorY + 12f, titlePaint)
                        cursorY += 22f
                    }

                    val (startRow, endRow, startCol, endCol) = resolveRange(sheet, config)
                    val rawColWidths = (startCol..endCol).map { c ->
                        (sheet.columnWidthsDp[c] ?: 88f).coerceIn(48f, 220f)
                    }
                    val totalRawW = rawColWidths.sum().coerceAtLeast(1f)
                    val colWidths = if (config.fitAllColumnsOnOnePage || totalRawW > availW) {
                        val scale = availW / totalRawW
                        rawColWidths.map { it * scale }
                    } else {
                        rawColWidths
                    }

                    fun drawRow(rIdx: Int) {
                        val cellLayouts = (startCol..endCol).mapIndexed { offsetC, cIdx ->
                            val cell = sheet.getCell(rIdx, cIdx)
                            val txt = cell?.displayValue.orEmpty()
                            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = cell?.style?.textColorArgb?.toInt() ?: Color.parseColor("#111827")
                                textSize = ((cell?.style?.fontSizeSp ?: 10f) * 0.85f).coerceIn(7f, 16f)
                                isFakeBoldText = cell?.style?.isBold == true
                                if (cell?.style?.isItalic == true) textSkewX = -0.2f
                            }
                            val align = when (cell?.style?.alignment) {
                                ExcelAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                                ExcelAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                                else -> Layout.Alignment.ALIGN_NORMAL
                            }
                            val wPx = (colWidths[offsetC] - 8f).toInt().coerceAtLeast(16)
                            StaticLayout.Builder.obtain(txt, 0, txt.length, tp, wPx)
                                .setAlignment(align)
                                .setIncludePad(false)
                                .build()
                        }
                        val rowH = ((cellLayouts.maxOfOrNull { it.height } ?: 12) + 10f).coerceAtLeast(18f)
                        if (cursorY + rowH > bottomLimit) {
                            finishCurrentAndStartNew()
                            if (config.repeatHeaderRow && rIdx > startRow) {
                                drawRow(startRow)
                            }
                        }

                        var xCursor = margin
                        (startCol..endCol).forEachIndexed { offsetC, cIdx ->
                            val cw = colWidths[offsetC]
                            val cell = sheet.getCell(rIdx, cIdx)
                            val bg = cell?.style?.backgroundColorArgb
                            if (bg != null) {
                                val bgPaint = Paint().apply {
                                    color = bg.toInt()
                                    style = Paint.Style.FILL
                                }
                                canvas.drawRect(xCursor, cursorY, xCursor + cw, cursorY + rowH, bgPaint)
                            }
                            if (config.showGridlines || cell?.style?.hasBorder == true) {
                                canvas.drawRect(xCursor, cursorY, xCursor + cw, cursorY + rowH, gridPaint)
                            }
                            canvas.save()
                            canvas.translate(xCursor + 4f, cursorY + 5f)
                            cellLayouts[offsetC].draw(canvas)
                            canvas.restore()
                            xCursor += cw
                        }
                        cursorY += rowH
                    }

                    for (r in startRow..endRow) {
                        drawRow(r)
                    }
                }

                if (config.showPageNumbers) {
                    val pStr = "Page $pageNum"
                    val pw = footerPaint.measureText(pStr)
                    canvas.drawText(pStr, pageW - margin - pw, pageH - margin * 0.45f, footerPaint)
                }
                pdfDoc.finishPage(currentPage)

                onProgress("Saving PDF...", 0.94f)
                val baseName = if (!customFileName.isNullOrBlank()) {
                    customFileName.removeSuffix(".pdf")
                } else {
                    workbook.title.ifBlank { "Excel_Export" }
                }
                val tempPdf = File(context.cacheDir, "${baseName}_${System.currentTimeMillis()}.pdf")
                FileOutputStream(tempPdf).use { fos -> pdfDoc.writeTo(fos) }

                val savedFile = StorageLocationManager.saveDocumentToStorage(
                    context = context,
                    sourceFile = tempPdf,
                    outputFileName = "$baseName.pdf",
                    extension = "pdf",
                    mimeType = "application/pdf"
                )
                try { tempPdf.delete() } catch (_: Exception) {}

                onProgress("Conversion Complete!", 1.0f)
                ExcelToPdfResult(outputFile = savedFile, pageCount = pageNum)
            } finally {
                pdfDoc.close()
            }
        }
    }

    private fun resolveRange(sheet: ExcelSheetModel, config: ExcelPdfExportConfig): List<Int> {
        if (config.scope == ExcelPdfScope.CELL_RANGE && config.cellRange.contains(":")) {
            val parts = config.cellRange.split(":")
            val s = parseCellAddress(parts[0])
            val e = parseCellAddress(parts[1])
            if (s != null && e != null) {
                return listOf(
                    minOf(s.first, e.first).coerceIn(0, sheet.rowCount - 1),
                    maxOf(s.first, e.first).coerceIn(0, sheet.rowCount - 1),
                    minOf(s.second, e.second).coerceIn(0, sheet.colCount - 1),
                    maxOf(s.second, e.second).coerceIn(0, sheet.colCount - 1)
                )
            }
        }
        return listOf(0, (sheet.rowCount - 1).coerceAtLeast(0), 0, (sheet.colCount - 1).coerceAtLeast(0))
    }
}
