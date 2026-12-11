package com.apusapp.excel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader

/**
 * RFC-4180 compliant CSV parser and writer.
 */
object CsvParser {

    fun parse(file: File): Result<ExcelWorkbookModel> = runCatching {
        val cells = HashMap<Long, ExcelCell>()
        var rowIdx = 0
        var maxCol = 0

        BufferedReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
            var line = reader.readLine()
            while (line != null) {
                val parsedRow = parseCsvLine(line)
                parsedRow.forEachIndexed { colIdx, value ->
                    maxCol = maxOf(maxCol, colIdx)
                    val trimmed = value.trim()
                    if (trimmed.isNotEmpty()) {
                        val isNum = trimmed.replace(",", "").toDoubleOrNull() != null
                        cells[cellKey(rowIdx, colIdx)] = ExcelCell(
                            row = rowIdx,
                            col = colIdx,
                            displayValue = trimmed,
                            rawValue = trimmed,
                            type = if (isNum) ExcelCellType.NUMBER else ExcelCellType.STRING,
                            style = ExcelCellStyle(
                                isBold = rowIdx == 0,
                                alignment = if (isNum) ExcelAlignment.RIGHT else ExcelAlignment.LEFT
                            )
                        )
                    }
                }
                rowIdx++
                line = reader.readLine()
            }
        }

        val sheet = ExcelSheetModel(
            name = file.nameWithoutExtension.take(31).ifBlank { "Sheet1" },
            rowCount = rowIdx.coerceAtLeast(1),
            colCount = (maxCol + 1).coerceAtLeast(1),
            cells = cells
        )

        ExcelWorkbookModel(
            title = file.nameWithoutExtension,
            sheets = listOf(sheet),
            format = "CSV",
            isReadOnlyLegacy = false,
            sourceFile = file
        )
    }

    suspend fun writeCsv(sheet: ExcelSheetModel, outputFile: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            outputFile.parentFile?.mkdirs()
            outputFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                for (r in 0 until sheet.rowCount) {
                    val rowValues = (0 until sheet.colCount).map { c ->
                        val v = sheet.getCell(r, c)?.displayValue.orEmpty()
                        if (v.contains(',') || v.contains('"') || v.contains('\n')) {
                            "\"${v.replace("\"", "\"\"")}\""
                        } else v
                    }
                    writer.write(rowValues.joinToString(","))
                    writer.newLine()
                }
            }
            outputFile
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result.add(sb.toString())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        result.add(sb.toString())
        return result
    }
}
