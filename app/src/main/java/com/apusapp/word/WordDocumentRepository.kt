package com.apusapp.word

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Unified loader for .doc (OLE2 binary) and .docx (OOXML ZIP) files.
 * Inspects file magic bytes so misnamed or password-protected documents are handled gracefully.
 */
object WordDocumentRepository {

    suspend fun loadWordDocument(file: File, cacheDir: File? = null): Result<WordDocumentModel> = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() <= 0L) {
            return@withContext Result.failure(IllegalArgumentException("Word file not found or empty."))
        }
        val header = ByteArray(8)
        val readCount = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)

        if (readCount < 4) {
            return@withContext Result.failure(IllegalArgumentException("Corrupted or unreadable Word document."))
        }

        val isZip = header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        val isOle2 = header[0] == 0xD0.toByte() && header[1] == 0xCF.toByte() &&
            header[2] == 0x11.toByte() && header[3] == 0xE0.toByte()

        return@withContext when {
            isZip -> DocxParser.parse(file, cacheDir)
            isOle2 -> {
                if (file.extension.equals("docx", ignoreCase = true)) {
                    Result.failure(SecurityException("This .docx file is encrypted/password-protected and cannot be opened."))
                } else {
                    LegacyDocParser.parse(file)
                }
            }
            else -> Result.failure(IllegalArgumentException("Unsupported or corrupted Word document format."))
        }
    }

    suspend fun copyUriToCacheWordFile(context: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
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

            val safeName = displayName ?: "word_${System.currentTimeMillis()}.docx"
            val pickerDir = File(context.cacheDir, "word_picker_${System.currentTimeMillis()}").apply { mkdirs() }
            val dest = File(pickerDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(dest).use { out -> inp.copyTo(out) }
            } ?: return@runCatching null
            dest
        }.getOrNull()
    }
}
