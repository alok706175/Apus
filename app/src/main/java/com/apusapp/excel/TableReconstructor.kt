package com.apusapp.excel

import android.graphics.Bitmap
import android.graphics.Rect
import com.apusapp.pdf.parser.PdfPositionedRun
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class TableReconstructionResult(
    val sheet: ExcelSheetModel,
    val detectedColumns: Int,
    val detectedRows: Int,
    val isConfidentTable: Boolean
)

/**
 * Reconstructs structured spreadsheet rows and columns from either:
 * 1. ML Kit VisionText (for scanned physical tables & scanned PDFs)
 * 2. PDFBox positioned text runs (for text-based PDFs)
 */
object TableReconstructor {

    private data class BoxItem(
        val text: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val isBold: Boolean = false
    ) {
        val centerY: Float get() = (top + bottom) / 2f
        val height: Float get() = (bottom - top).coerceAtLeast(1f)
    }

    suspend fun runOcrWithLayout(bitmap: Bitmap): Result<Text> = withContext(Dispatchers.IO) {
        runCatching {
            val recognizer = try {
                TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            } catch (_: Exception) {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { runCatching { recognizer.close() } }
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        recognizer.close()
                        if (continuation.isActive) continuation.resume(visionText)
                    }
                    .addOnFailureListener { e ->
                        recognizer.close()
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
            }
        }
    }

    fun fromVisionText(visionText: Text, sheetName: String = "ScannedTable"): TableReconstructionResult {
        val items = mutableListOf<BoxItem>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                // Split wide gaps within a single ML Kit line using elements if horizontal gap > 1.8 * avg char width
                val elements = line.elements
                if (elements.size > 1) {
                    var curGroupText = StringBuilder(elements.first().text)
                    var curBox = elements.first().boundingBox ?: Rect()
                    for (i in 1 until elements.size) {
                        val el = elements[i]
                        val elBox = el.boundingBox ?: continue
                        val gap = elBox.left - curBox.right
                        val charW = (curBox.width().toFloat() / curGroupText.length.coerceAtLeast(1)).coerceAtLeast(6f)
                        if (gap > charW * 2.1f) {
                            items.add(
                                BoxItem(
                                    text = curGroupText.toString().trim(),
                                    left = curBox.left.toFloat(),
                                    top = curBox.top.toFloat(),
                                    right = curBox.right.toFloat(),
                                    bottom = curBox.bottom.toFloat()
                                )
                            )
                            curGroupText = StringBuilder(el.text)
                            curBox = Rect(elBox)
                        } else {
                            curGroupText.append(' ').append(el.text)
                            curBox.union(elBox)
                        }
                    }
                    if (curGroupText.isNotBlank()) {
                        items.add(
                            BoxItem(
                                text = curGroupText.toString().trim(),
                                left = curBox.left.toFloat(),
                                top = curBox.top.toFloat(),
                                right = curBox.right.toFloat(),
                                bottom = curBox.bottom.toFloat()
                            )
                        )
                    }
                } else {
                    val b = line.boundingBox ?: continue
                    val t = line.text.trim()
                    if (t.isNotEmpty()) {
                        items.add(BoxItem(t, b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()))
                    }
                }
            }
        }
        return reconstructGrid(items, sheetName, isNormalized = false)
    }

    fun fromPositionedRuns(runs: List<PdfPositionedRun>, sheetName: String = "Page1"): TableReconstructionResult {
        val items = runs.mapNotNull { r ->
            val t = r.text.trim()
            if (t.isEmpty()) null
            else BoxItem(t, r.normLeft, r.normTop, r.normRight, r.normBottom, isBold = r.isBold)
        }
        return reconstructGrid(items, sheetName, isNormalized = true)
    }

    private fun reconstructGrid(
        items: List<BoxItem>,
        sheetName: String,
        isNormalized: Boolean
    ): TableReconstructionResult {
        if (items.isEmpty()) {
            return TableReconstructionResult(
                sheet = ExcelSheetModel(name = sheetName, rowCount = 1, colCount = 1, cells = emptyMap()),
                detectedColumns = 1,
                detectedRows = 0,
                isConfidentTable = false
            )
        }

        // 1. Group items into rows by Y-center proximity
        val sortedByY = items.sortedBy { it.centerY }
        val rows = mutableListOf<MutableList<BoxItem>>()
        for (item in sortedByY) {
            val lastRow = rows.lastOrNull()
            if (lastRow == null) {
                rows.add(mutableListOf(item))
            } else {
                val refY = lastRow.map { it.centerY }.average().toFloat()
                val refH = lastRow.map { it.height }.average().toFloat()
                val tol = if (isNormalized) (refH * 0.65f).coerceAtLeast(0.012f) else (refH * 0.6f).coerceAtLeast(10f)
                if (kotlin.math.abs(item.centerY - refY) <= tol) {
                    lastRow.add(item)
                } else {
                    rows.add(mutableListOf(item))
                }
            }
        }
        rows.forEach { r -> r.sortBy { it.left } }

        // 2. Cluster left-edge X positions across all rows to discover table columns
        val colTol = if (isNormalized) 0.045f else 36f
        val colAnchors = mutableListOf<Float>()
        val allLefts = items.map { it.left }.sorted()
        for (x in allLefts) {
            val existingIdx = colAnchors.indexOfFirst { kotlin.math.abs(it - x) <= colTol }
            if (existingIdx < 0) {
                colAnchors.add(x)
            }
        }
        colAnchors.sort()

        val cells = HashMap<Long, ExcelCell>()
        val colWidths = mutableMapOf<Int, Float>()
        var multiColRowCount = 0

        rows.forEachIndexed { rIdx, rowItems ->
            val usedColsInRow = HashSet<Int>()
            for (item in rowItems) {
                var cIdx = colAnchors.indices.minByOrNull { kotlin.math.abs(colAnchors[it] - item.left) } ?: 0
                while (usedColsInRow.contains(cIdx) && cIdx < colAnchors.size) {
                    cIdx++
                }
                usedColsInRow.add(cIdx)

                val key = cellKey(rIdx, cIdx)
                val existing = cells[key]
                val combinedText = if (existing != null) "${existing.displayValue} ${item.text}".trim() else item.text
                val isNum = combinedText.replace(",", "").replace("$", "").replace("₹", "").trim().toDoubleOrNull() != null

                cells[key] = ExcelCell(
                    row = rIdx,
                    col = cIdx,
                    displayValue = combinedText,
                    rawValue = combinedText,
                    type = if (isNum && rIdx > 0) ExcelCellType.NUMBER else ExcelCellType.STRING,
                    style = ExcelCellStyle(
                        isBold = (rIdx == 0) || item.isBold,
                        backgroundColorArgb = if (rIdx == 0) 0xFFEFF6FFL else null,
                        alignment = if (isNum && rIdx > 0) ExcelAlignment.RIGHT else ExcelAlignment.LEFT
                    )
                )
                val estDp = (combinedText.length * 8.5f + 24f).coerceIn(72f, 240f)
                colWidths[cIdx] = maxOf(colWidths[cIdx] ?: 72f, estDp)
            }
            if (usedColsInRow.size >= 2) multiColRowCount++
        }

        val numCols = (cells.values.maxOfOrNull { it.col } ?: 0) + 1
        val isConfident = numCols >= 2 && multiColRowCount >= 2

        val sheet = ExcelSheetModel(
            name = sheetName.take(31).ifBlank { "Sheet1" },
            rowCount = rows.size.coerceAtLeast(1),
            colCount = numCols.coerceAtLeast(1),
            cells = cells,
            columnWidthsDp = colWidths,
            freezeRows = if (isConfident) 1 else 0
        )

        return TableReconstructionResult(
            sheet = sheet,
            detectedColumns = numCols,
            detectedRows = rows.size,
            isConfidentTable = isConfident
        )
    }
}
