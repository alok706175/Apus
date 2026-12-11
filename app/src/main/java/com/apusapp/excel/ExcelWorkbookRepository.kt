package com.apusapp.excel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Unified loader for .xlsx, .xls, and .csv spreadsheets.
 * Inspects file magic bytes so misnamed or encrypted files are handled gracefully.
 */
object ExcelWorkbookRepository {

    const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val XLS_MIME = "application/vnd.ms-excel"
    const val CSV_MIME = "text/csv"

    suspend fun loadWorkbook(file: File): Result<ExcelWorkbookModel> = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() <= 0L) {
            return@withContext Result.failure(IllegalArgumentException("Spreadsheet file not found or empty."))
        }
        val header = ByteArray(8)
        val readCount = runCatching { FileInputStream(file).use { it.read(header) } }.getOrDefault(0)
        if (readCount <= 0) {
            return@withContext Result.failure(IllegalArgumentException("Unable to read spreadsheet file."))
        }

        val isZip = readCount >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        val isOle2 = readCount >= 4 && header[0] == 0xD0.toByte() && header[1] == 0xCF.toByte() &&
            header[2] == 0x11.toByte() && header[3] == 0xE0.toByte()

        return@withContext when {
            isZip -> XlsxParser.parse(file)
            isOle2 -> {
                if (file.extension.equals("xlsx", ignoreCase = true)) {
                    Result.failure(SecurityException("This .xlsx file is encrypted/password-protected and cannot be opened."))
                } else {
                    XlsParser.parse(file)
                }
            }
            file.extension.equals("csv", ignoreCase = true) || file.extension.equals("tsv", ignoreCase = true) -> {
                CsvParser.parse(file)
            }
            else -> Result.failure(IllegalArgumentException("Unsupported or corrupted spreadsheet format."))
        }
    }

    suspend fun copyUriToCacheExcelFile(context: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }

            val safeName = displayName ?: "sheet_${System.currentTimeMillis()}.xlsx"
            val pickerDir = File(context.cacheDir, "excel_picker_${System.currentTimeMillis()}").apply { mkdirs() }
            val dest = File(pickerDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(dest).use { out -> inp.copyTo(out) }
            } ?: return@runCatching null
            dest
        }.getOrNull()
    }
}
