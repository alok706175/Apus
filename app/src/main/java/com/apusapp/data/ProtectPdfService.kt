package com.apusapp.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.apusapp.data.model.PasswordStrength
import com.apusapp.data.model.PdfPermissionsConfig
import com.apusapp.data.model.ProtectPdfItem
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ProtectPdfService {

    /**
     * Inspects a PDF file and extracts metadata, page count, and encryption state.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun inspectPdfFile(context: Context, file: File, uri: Uri? = null): ProtectPdfItem = withContext(Dispatchers.IO) {
        var isEncrypted = false
        var pageCount = 0

        try {
            PDDocument.load(file).use { doc ->
                isEncrypted = doc.isEncrypted
                pageCount = doc.numberOfPages
            }
        } catch (e: Exception) {
            // If encrypted with open password, PDDocument.load throws an exception
            if (e.message?.contains("encrypted", ignoreCase = true) == true ||
                e.message?.contains("password", ignoreCase = true) == true
            ) {
                isEncrypted = true
            }
        }

        ProtectPdfItem(
            file = file,
            name = file.name,
            size = file.length(),
            pageCount = pageCount,
            isAlreadyEncrypted = isEncrypted,
            uri = uri
        )
    }

    /**
     * Computes real-time password complexity score.
     */
    fun calculatePasswordStrength(password: String): PasswordStrength {
        if (password.isBlank()) return PasswordStrength.EMPTY

        var points = 0
        if (password.length >= 8) points += 1
        if (password.length >= 12) points += 1
        if (password.any { it.isUpperCase() }) points += 1
        if (password.any { it.isLowerCase() }) points += 1
        if (password.any { it.isDigit() }) points += 1
        if (password.any { !it.isLetterOrDigit() }) points += 1

        return when {
            points <= 2 -> PasswordStrength.WEAK
            points <= 4 -> PasswordStrength.MEDIUM
            else -> PasswordStrength.STRONG
        }
    }

    /**
     * Encrypts a PDF document with AES-256 standard encryption and custom access permissions.
     */
    suspend fun encryptPdf(
        context: Context,
        sourcePdf: File,
        userPassword: String,
        ownerPassword: String?,
        permissions: PdfPermissionsConfig,
        customFileName: String? = null,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (userPassword.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Password cannot be empty"))
        }

        var document: PDDocument? = null
        try {
            onProgress(0.15f)
            document = PDDocument.load(sourcePdf)

            if (document.isEncrypted) {
                return@withContext Result.failure(IllegalStateException("This document is already password-protected."))
            }

            onProgress(0.35f)

            // Configure Granular Permissions
            val accessPermission = AccessPermission().apply {
                setCanPrint(permissions.allowPrinting)
                setCanExtractContent(permissions.allowCopying)
                setCanModify(permissions.allowModifying)
                setCanModifyAnnotations(permissions.allowAnnotations)
                setCanAssembleDocument(permissions.allowPageAssembly)
                setCanFillInForm(permissions.allowFormFill)
            }

            onProgress(0.55f)

            // Owner password fallback: if owner password is not set, default to user password
            // so the creator is never permanently locked out of administrative permissions
            val effectiveOwnerPassword = if (!ownerPassword.isNullOrBlank()) {
                ownerPassword
            } else {
                userPassword
            }

            // Create Standard AES-256 Protection Policy
            val policy = StandardProtectionPolicy(
                effectiveOwnerPassword,
                userPassword,
                accessPermission
            ).apply {
                encryptionKeyLength = 256
                setPreferAES(true)
            }

            document.protect(policy)

            onProgress(0.80f)

            // Save encrypted output file
            val outputDir = File(context.cacheDir, "protected_pdfs").apply { if (!exists()) mkdirs() }
            val baseName = sourcePdf.nameWithoutExtension
            val outFileName = if (!customFileName.isNullOrBlank()) {
                if (customFileName.endsWith(".pdf", ignoreCase = true)) customFileName else "$customFileName.pdf"
            } else {
                "${baseName}_protected.pdf"
            }
            val tempOutputFile = File(outputDir, outFileName)

            FileOutputStream(tempOutputFile).use { fos ->
                document.save(fos)
            }

            val savedFile = com.apusapp.utils.StorageLocationManager.savePdfToStorage(context, tempOutputFile, outFileName)
            try { tempOutputFile.delete() } catch (_: Exception) {}

            onProgress(1.0f)
            Result.success(savedFile)
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        } finally {
            try {
                document?.close()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /**
     * Saves the protected PDF file to public Downloads folder.
     */
    suspend fun savePdfToDownloads(context: Context, file: File, fileName: String = file.name): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val savedFile = com.apusapp.utils.StorageLocationManager.savePdfToStorage(context, file, fileName)
            "Saved to ${savedFile.absolutePath}"
        }
    }

    /**
     * Copy selected Uri to cache file while preserving its original display name.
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
                displayName == null -> "protect_raw_${System.currentTimeMillis()}.pdf"
                displayName.endsWith(".pdf", ignoreCase = true) -> displayName
                else -> "$displayName.pdf"
            }
            val pickerDir = File(context.cacheDir, "protect_picker_${System.currentTimeMillis()}").apply { mkdirs() }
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
