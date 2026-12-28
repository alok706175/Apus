package com.apusapp.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.apusapp.data.model.EncryptionStatus
import com.apusapp.data.model.UnlockPdfItem
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object UnlockPdfService {

    /**
     * Inspects a PDF document to determine its exact encryption status and metadata,
     * falling back to [uri] stream access if [file] is not directly readable.
     */
    suspend fun inspectPdfFile(context: Context, file: File, uri: Uri? = null): UnlockPdfItem = withContext(Dispatchers.IO) {
        var status: EncryptionStatus
        var pageCount = 0

        try {
            val doc = when {
                file.exists() && file.canRead() -> PDDocument.load(file)
                uri != null -> context.contentResolver.openInputStream(uri)?.use { input ->
                    PDDocument.load(input)
                }
                else -> null
            }
            if (doc == null) {
                status = EncryptionStatus.CORRUPT_OR_UNREADABLE
            } else {
                doc.use { opened ->
                    status = if (opened.isEncrypted) {
                        // Document is encrypted with owner restrictions only (opens with blank password)
                        EncryptionStatus.RESTRICTIONS_ONLY
                    } else {
                        EncryptionStatus.NOT_ENCRYPTED
                    }
                    pageCount = opened.numberOfPages
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidPasswordException) {
            status = EncryptionStatus.PASSWORD_PROTECTED
        } catch (e: Exception) {
            if (e.message?.contains("password", ignoreCase = true) == true ||
                e.message?.contains("encrypted", ignoreCase = true) == true
            ) {
                status = EncryptionStatus.PASSWORD_PROTECTED
            } else {
                status = EncryptionStatus.CORRUPT_OR_UNREADABLE
            }
        }

        UnlockPdfItem(
            file = file,
            name = file.name,
            size = if (file.exists()) file.length() else 0L,
            pageCount = pageCount,
            encryptionStatus = status,
            uri = uri
        )
    }

    /**
     * Decrypts the PDF with the provided password and completely strips all security restrictions.
     */
    suspend fun unlockAndStripSecurity(
        context: Context,
        sourcePdf: File,
        password: String?,
        customFileName: String? = null,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        var document: PDDocument? = null
        try {
            onProgress(0.2f)

            // Attempt opening with provided password or blank password
            document = if (!password.isNullOrEmpty()) {
                PDDocument.load(sourcePdf, password)
            } else {
                PDDocument.load(sourcePdf)
            }

            ensureActive()
            onProgress(0.5f)

            // Completely remove all security dictionaries and permission restrictions
            document.setAllSecurityToBeRemoved(true)

            ensureActive()
            onProgress(0.8f)

            // Save clean, permanently unlocked output file
            val outputDir = File(context.cacheDir, "unlocked_pdfs").apply { if (!exists()) mkdirs() }
            val baseName = sourcePdf.nameWithoutExtension.removeSuffix("_protected")
            val outFileName = if (!customFileName.isNullOrBlank()) {
                if (customFileName.endsWith(".pdf", ignoreCase = true)) customFileName else "$customFileName.pdf"
            } else {
                "${baseName}_unlocked.pdf"
            }
            val tempOutputFile = File(outputDir, outFileName)

            FileOutputStream(tempOutputFile).use { fos ->
                document.save(fos)
            }

            val savedFile = com.apusapp.utils.StorageLocationManager.savePdfToStorage(context, tempOutputFile, outFileName)
            try { tempOutputFile.delete() } catch (_: Exception) {}

            onProgress(1.0f)
            Result.success(savedFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidPasswordException) {
            Result.failure(IllegalArgumentException("Incorrect password. Please verify and try again."))
        } catch (e: Exception) {
            if (e.message?.contains("password", ignoreCase = true) == true) {
                Result.failure(IllegalArgumentException("Incorrect password. Please verify and try again."))
            } else {
                e.printStackTrace()
                Result.failure(e)
            }
        } finally {
            try {
                document?.close()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /**
     * Saves the unlocked PDF file to public Downloads folder.
     */
    suspend fun savePdfToDownloads(context: Context, file: File, fileName: String = file.name): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val savedFile = com.apusapp.utils.StorageLocationManager.savePdfToStorage(context, file, fileName)
            "Saved to ${savedFile.absolutePath}"
        }
    }

    /**
     * Verifies whether the given password opens the PDF without creating an output file.
     */
    suspend fun verifyPassword(sourcePdf: File, password: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            PDDocument.load(sourcePdf, password).use { }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidPasswordException) {
            Result.failure(IllegalArgumentException("Incorrect password. Please verify and try again."))
        } catch (e: Exception) {
            if (e.message?.contains("password", ignoreCase = true) == true) {
                Result.failure(IllegalArgumentException("Incorrect password. Please verify and try again."))
            } else {
                Result.failure(e)
            }
        }
    }

    /**
     * Decrypts a password-protected PDF into a temporary cache file for viewing in the reader,
     * without saving a duplicate unlocked copy to user storage. Supports [sourceUri] fallback
     * when [sourcePdf] is not directly readable (scoped storage / content:// URIs).
     */
    suspend fun decryptToTempFile(
        context: Context,
        sourcePdf: File,
        password: String,
        sourceUri: Uri? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        var document: PDDocument? = null
        try {
            val openedDoc = when {
                sourcePdf.exists() && sourcePdf.canRead() -> PDDocument.load(sourcePdf, password)
                sourceUri != null -> context.contentResolver.openInputStream(sourceUri)?.use { inp ->
                    PDDocument.load(inp, password)
                } ?: throw IllegalStateException("Cannot open URI stream for decryption")
                else -> PDDocument.load(sourcePdf, password)
            }
            document = openedDoc
            ensureActive()
            openedDoc.setAllSecurityToBeRemoved(true)
            ensureActive()

            val tempDir = File(context.cacheDir, "reader_decrypted").apply { if (!exists()) mkdirs() }
            val tempFile = File(tempDir, "${sourcePdf.nameWithoutExtension}_${System.currentTimeMillis()}.pdf")
            FileOutputStream(tempFile).use { fos ->
                openedDoc.save(fos)
            }
            Result.success(tempFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidPasswordException) {
            Result.failure(IllegalArgumentException("Incorrect password"))
        } catch (e: Exception) {
            if (e.message?.contains("password", ignoreCase = true) == true) {
                Result.failure(IllegalArgumentException("Incorrect password"))
            } else {
                Result.failure(e)
            }
        } finally {
            try {
                document?.close()
            } catch (_: Exception) {}
        }
    }

    /**
     * Copy selected Uri to local cache file while preserving its original display name.
     */
    suspend fun copyUriToCacheFile(context: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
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

            val safeName = when {
                displayName == null -> "unlock_raw_${System.currentTimeMillis()}.pdf"
                displayName.endsWith(".pdf", ignoreCase = true) -> displayName
                else -> "$displayName.pdf"
            }
            val pickerDir = File(context.cacheDir, "unlock_picker_${System.currentTimeMillis()}").apply { mkdirs() }
            val tempFile = File(pickerDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@runCatching null
            tempFile
        }.getOrNull()
    }
}
