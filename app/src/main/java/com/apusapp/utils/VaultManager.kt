package com.apusapp.utils

import android.content.Context
import android.content.SharedPreferences
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object VaultManager {

    private const val VAULT_DIR_NAME = "secure_vault"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val VAULT_KEY_ALIAS = "ApusVaultMasterKey_AES256"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_LENGTH = 128
    private const val METADATA_PREFS = "apus_vault_metadata"

    private fun getMetadataPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(METADATA_PREFS, Context.MODE_PRIVATE)
    }

    fun getVaultDir(context: Context): File {
        val dir = File(context.filesDir, VAULT_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val noMedia = File(dir, ".nomedia")
        if (!noMedia.exists()) {
            try {
                noMedia.createNewFile()
            } catch (_: Exception) {}
        }
        return dir
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER)
        keyStore.load(null)

        if (keyStore.containsAlias(VAULT_KEY_ALIAS)) {
            val entry = keyStore.getEntry(VAULT_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) return entry.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val keyGenSpec = KeyGenParameterSpec.Builder(
            VAULT_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        keyGenerator.init(keyGenSpec)
        return keyGenerator.generateKey()
    }

    fun getVaultFiles(context: Context): List<File> {
        val dir = getVaultDir(context)
        return dir.listFiles { file ->
            file.isFile && (file.extension.equals("enc", ignoreCase = true) || file.extension.equals("pdf", ignoreCase = true))
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    /**
     * Retrieves the true original file name that the document had before entering the vault.
     */
    fun getOriginalFileName(context: Context, vaultFile: File): String {
        val stored = getMetadataPrefs(context).getString("orig_name_" + vaultFile.name, null)
        if (!stored.isNullOrBlank()) return stored

        return if (vaultFile.name.endsWith(".enc", ignoreCase = true)) {
            vaultFile.name.removeSuffix(".enc")
        } else {
            vaultFile.name
        }
    }

    fun getOriginalFileName(vaultFile: File): String {
        return if (vaultFile.name.endsWith(".enc", ignoreCase = true)) {
            vaultFile.name.removeSuffix(".enc")
        } else {
            vaultFile.name
        }
    }

    /**
     * Retrieves the full original folder path where the file was originally stored.
     */
    fun getOriginalFolderPath(context: Context, vaultFile: File): String? {
        return getMetadataPrefs(context).getString("orig_folder_" + vaultFile.name, null)
    }

    /**
     * Retrieves a friendly display name for the original folder (e.g. "Banking", "Download", etc.).
     */
    fun getOriginalFolderName(context: Context, vaultFile: File): String {
        val folderPath = getOriginalFolderPath(context, vaultFile)
        if (!folderPath.isNullOrBlank()) {
            val f = File(folderPath)
            val name = f.name
            if (name.isNotBlank()) return name
            return folderPath
        }
        return "Default Storage"
    }

    /**
     * Extracts the real file name and directory location from an incoming content/file Uri.
     */
    fun resolveUriDetails(context: Context, uri: Uri): Pair<String, String?> {
        var displayName: String? = null
        var folderPath: String? = null

        // 1. Query ContentResolver for OpenableColumns.DISPLAY_NAME and MediaStore DATA path
        try {
            val projection = arrayOf(OpenableColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATA)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                if (cursor.moveToFirst()) {
                    if (nameIdx != -1) displayName = cursor.getString(nameIdx)
                    if (dataIdx != -1) {
                        val path = cursor.getString(dataIdx)
                        if (!path.isNullOrBlank()) {
                            val f = File(path)
                            if (f.parentFile != null) {
                                folderPath = f.parentFile?.absolutePath
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. If name not found via cursor, fallback to lastPathSegment
        if (displayName.isNullOrBlank()) {
            val segment = uri.lastPathSegment
            if (!segment.isNullOrBlank()) {
                val cleaned = if (segment.contains("/")) segment.substringAfterLast("/") else segment
                displayName = if (cleaned.contains(":")) cleaned.substringAfterLast(":") else cleaned
            }
        }

        if (displayName.isNullOrBlank()) {
            displayName = "Document_${System.currentTimeMillis()}.pdf"
        } else if (!displayName!!.endsWith(".pdf", ignoreCase = true)) {
            displayName = "$displayName.pdf"
        }

        // 3. DocumentsContract ID extraction for primary storage paths
        if (folderPath.isNullOrBlank() && DocumentsContract.isDocumentUri(context, uri)) {
            try {
                val docId = DocumentsContract.getDocumentId(uri)
                if (docId.startsWith("primary:")) {
                    val relPath = docId.removePrefix("primary:")
                    val targetFile = File(Environment.getExternalStorageDirectory(), relPath)
                    if (displayName.isNullOrBlank()) displayName = targetFile.name
                    folderPath = targetFile.parentFile?.absolutePath
                } else if (docId.startsWith("raw:")) {
                    val targetFile = File(docId.removePrefix("raw:"))
                    if (displayName.isNullOrBlank()) displayName = targetFile.name
                    folderPath = targetFile.parentFile?.absolutePath
                }
            } catch (_: Exception) {}
        }

        // 4. Fallback resolution for folder path from Uri
        if (folderPath.isNullOrBlank()) {
            try {
                val uriPath = uri.path
                if (!uriPath.isNullOrBlank()) {
                    val decoded = java.net.URLDecoder.decode(uriPath, "UTF-8")
                    if (decoded.contains("/storage/emulated/0/")) {
                        val fullPath = "/storage/emulated/0/" + decoded.substringAfter("/storage/emulated/0/")
                        val f = File(fullPath)
                        folderPath = f.parentFile?.absolutePath
                    } else if (decoded.contains(":")) {
                        val relative = decoded.substringAfterLast(":")
                        if (relative.contains("/")) {
                            val relFolder = relative.substringBeforeLast("/")
                            folderPath = File(android.os.Environment.getExternalStorageDirectory(), relFolder).absolutePath
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // 5. MediaStore query by displayName to find existing disk folder
        if (folderPath.isNullOrBlank() && !displayName.isNullOrBlank()) {
            try {
                val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
                val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} = ?"
                context.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    projection,
                    selection,
                    arrayOf(displayName),
                    "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val p = cursor.getString(0)
                        if (!p.isNullOrBlank()) {
                            val f = File(p)
                            if (f.exists()) {
                                folderPath = f.parentFile?.absolutePath
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        return Pair(displayName!!, folderPath)
    }

    /**
     * Checks whether a file is stored in Vault or is a temporary decrypted vault preview.
     * Vault files must never be recorded in Recent Files, reading progress, or gallery.
     */
    fun isVaultFile(context: Context, file: File?): Boolean {
        if (file == null) return false
        val name = file.name
        if (name.startsWith("vault_preview_", ignoreCase = true)) return true
        if (name.endsWith(".enc", ignoreCase = true)) return true
        val path = file.absolutePath
        val vaultDir = getVaultDir(context).absolutePath
        if (path.startsWith(vaultDir)) return true
        if (file.parentFile?.name.equals(VAULT_DIR_NAME, ignoreCase = true)) return true
        return false
    }

    /**
     * Checks whether a path string points to a vault file or temporary vault preview.
     */
    fun isVaultPath(context: Context?, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        if (path.contains("vault_preview_", ignoreCase = true)) return true
        if (path.endsWith(".enc", ignoreCase = true)) return true
        if (context != null) {
            val vaultDir = getVaultDir(context).absolutePath
            if (path.startsWith(vaultDir)) return true
        }
        return false
    }

    /**
     * Encrypts and moves source file into secure vault, saving its original location and file name
     * so it can be restored to the exact same folder with the exact same name.
     * Enforces strict AES-GCM encryption with NO unencrypted fallback.
     */
    fun moveToVault(
        context: Context,
        sourceFile: File,
        originalFolderOverride: String? = null,
        originalNameOverride: String? = null
    ): Boolean {
        var destFile: File? = null
        return try {
            val vaultDir = getVaultDir(context)

            // Determine true original file name
            val trueOriginalName = when {
                !originalNameOverride.isNullOrBlank() -> originalNameOverride
                else -> sourceFile.name
            }

            val safeBaseName = if (trueOriginalName.endsWith(".pdf", ignoreCase = true)) {
                trueOriginalName
            } else {
                "$trueOriginalName.pdf"
            }

            var target = File(vaultDir, "$safeBaseName.enc")
            if (target.exists()) {
                val cleanWithoutExt = if (safeBaseName.endsWith(".pdf", ignoreCase = true)) {
                    safeBaseName.substring(0, safeBaseName.length - 4)
                } else {
                    safeBaseName
                }
                target = File(vaultDir, "${cleanWithoutExt}_${System.currentTimeMillis()}.pdf.enc")
            }
            destFile = target

            // Determine true original folder path
            val origFolder = when {
                !originalFolderOverride.isNullOrBlank() -> originalFolderOverride
                sourceFile.parentFile != null && !sourceFile.absolutePath.startsWith(context.cacheDir.absolutePath) -> sourceFile.parentFile?.absolutePath
                else -> StorageLocationManager.getTargetDirectory(context).absolutePath
            }

            val secretKey = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv

            FileOutputStream(target).use { out ->
                // Write IV first
                out.write(iv)
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        val outputChunk = cipher.update(buffer, 0, bytesRead)
                        if (outputChunk != null) out.write(outputChunk)
                    }
                    val finalChunk = cipher.doFinal()
                    if (finalChunk != null) out.write(finalChunk)
                }
            }

            // Record original folder path and file name for exact restore to the exact same directory and file name
            getMetadataPrefs(context).edit()
                .putString("orig_folder_" + target.name, origFolder)
                .putString("orig_name_" + target.name, trueOriginalName)
                .apply()

            // Safely delete source file from external storage and clear MediaStore & Cache
            try {
                val uri = MediaStore.Files.getContentUri("external")
                context.contentResolver.delete(
                    uri,
                    "${MediaStore.Files.FileColumns.DATA} = ?",
                    arrayOf(sourceFile.canonicalPath)
                )
            } catch (_: Exception) {}

            RecentFilesManager.removeFile(context, sourceFile)
            PdfHelper.removeFileFromCache(sourceFile)
            PdfHelper.invalidateCache()
            sourceFile.delete()

            try {
                MediaScannerConnection.scanFile(context, arrayOf(sourceFile.absolutePath), null, null)
            } catch (_: Exception) {}

            true
        } catch (e: Exception) {
            e.printStackTrace()
            // Strictly delete any incomplete encrypted file; never fallback to unencrypted plain copy
            try {
                destFile?.let { if (it.exists()) it.delete() }
            } catch (_: Exception) {}
            false
        }
    }

    /**
     * Imports a document Uri into the vault, preserving its original file name and folder path.
     */
    fun importDocumentUri(context: Context, uri: Uri): Boolean {
        return try {
            val (originalName, originalFolder) = resolveUriDetails(context, uri)
            val input = context.contentResolver.openInputStream(uri) ?: return false

            val tempFile = File(context.cacheDir, "vault_in_${System.currentTimeMillis()}.pdf")
            tempFile.outputStream().use { out -> input.copyTo(out) }

            val moved = moveToVault(
                context = context,
                sourceFile = tempFile,
                originalFolderOverride = originalFolder,
                originalNameOverride = originalName
            )

            // If move succeeded, clean up original location, SAF doc, MediaStore & recent caches
            if (moved) {
                // 1. Delete document through SAF if supported
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                } catch (_: Exception) {
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {}
                }

                // 2. Discover and delete any matching physical disk file in candidate folders
                val candidateFolders = mutableListOf<String>()
                if (!originalFolder.isNullOrBlank()) {
                    candidateFolders.add(originalFolder)
                }
                try {
                    candidateFolders.add(StorageLocationManager.getTargetDirectory(context).absolutePath)
                    candidateFolders.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath)
                    candidateFolders.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).absolutePath)
                    candidateFolders.add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ApusPDF").absolutePath)
                    candidateFolders.add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "Apus").absolutePath)
                    candidateFolders.add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "ApusPDF").absolutePath)
                } catch (_: Exception) {}

                for (folder in candidateFolders.distinct()) {
                    val diskFile = File(folder, originalName)
                    if (diskFile.exists()) {
                        try {
                            val mediaUri = MediaStore.Files.getContentUri("external")
                            context.contentResolver.delete(
                                mediaUri,
                                "${MediaStore.Files.FileColumns.DATA} = ?",
                                arrayOf(diskFile.canonicalPath)
                            )
                        } catch (_: Exception) {}
                        diskFile.delete()
                        try {
                            MediaScannerConnection.scanFile(context, arrayOf(diskFile.absolutePath), null, null)
                        } catch (_: Exception) {}
                        PdfHelper.removeFileFromCache(diskFile)
                        RecentFilesManager.removeFile(context, diskFile)
                    }
                }
                PdfHelper.invalidateCache()
            }

            moved
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Imports an entire folder into the vault, preserving the folder structure and all PDF file names.
     */
    fun importFolderTree(context: Context, treeUri: Uri): Int {
        var count = 0
        try {
            val folderDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return 0
            val folderName = folderDoc.name ?: "ImportedFolder"

            // Try to resolve root folder path
            var baseFolderPath: String? = null
            val path = treeUri.path
            if (!path.isNullOrBlank()) {
                val decoded = java.net.URLDecoder.decode(path, "UTF-8")
                if (decoded.contains(":")) {
                    val rel = decoded.substringAfterLast(":")
                    baseFolderPath = File(android.os.Environment.getExternalStorageDirectory(), rel).absolutePath
                }
            }

            val resolvedBasePath = if (!baseFolderPath.isNullOrBlank()) {
                baseFolderPath
            } else {
                File(StorageLocationManager.getTargetDirectory(context), folderName).absolutePath
            }

            fun processDoc(doc: DocumentFile, currentFolderPath: String) {
                if (doc.isDirectory) {
                    val subFolder = File(currentFolderPath, doc.name ?: "SubFolder").absolutePath
                    doc.listFiles().forEach { child -> processDoc(child, subFolder) }
                    try { doc.delete() } catch (_: Exception) {}
                    try { File(subFolder).delete() } catch (_: Exception) {}
                } else if (doc.isFile && (doc.name?.endsWith(".pdf", ignoreCase = true) == true || doc.type == "application/pdf")) {
                    val fileName = doc.name ?: "Document_${System.currentTimeMillis()}.pdf"
                    val input = context.contentResolver.openInputStream(doc.uri)
                    if (input != null) {
                        val temp = File(context.cacheDir, "vault_folder_${System.currentTimeMillis()}.pdf")
                        temp.outputStream().use { out -> input.copyTo(out) }
                        val success = moveToVault(
                            context = context,
                            sourceFile = temp,
                            originalFolderOverride = currentFolderPath,
                            originalNameOverride = fileName
                        )
                        if (success) {
                            count++
                            try {
                                doc.delete()
                            } catch (_: Exception) {}
                            val sourceDiskFile = File(currentFolderPath, fileName)
                            if (sourceDiskFile.exists()) {
                                try {
                                    val mediaUri = MediaStore.Files.getContentUri("external")
                                    context.contentResolver.delete(
                                        mediaUri,
                                        "${MediaStore.Files.FileColumns.DATA} = ?",
                                        arrayOf(sourceDiskFile.canonicalPath)
                                    )
                                } catch (_: Exception) {}
                                sourceDiskFile.delete()
                                try {
                                    MediaScannerConnection.scanFile(context, arrayOf(sourceDiskFile.absolutePath), null, null)
                                } catch (_: Exception) {}
                            }
                            RecentFilesManager.removeFile(context, sourceDiskFile)
                            PdfHelper.removeFileFromCache(sourceDiskFile)
                        }
                    }
                }
            }

            folderDoc.listFiles().forEach { child ->
                processDoc(child, resolvedBasePath)
            }
            try { folderDoc.delete() } catch (_: Exception) {}
            try { File(resolvedBasePath).delete() } catch (_: Exception) {}
            PdfHelper.invalidateCache()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return count
    }

    /**
     * Deletes all temporary decrypted vault previews from cache directory to prevent disk leakage.
     */
    fun clearVaultCache(context: Context) {
        try {
            val cache = context.cacheDir
            cache.listFiles { f ->
                f.isFile && f.name.startsWith("vault_preview_", ignoreCase = true)
            }?.forEach { it.delete() }
        } catch (_: Exception) {}
    }

    /**
     * Decrypts encrypted vault file into a temporary cache PDF for viewing.
     */
    fun decryptVaultFileToTemp(context: Context, vaultFile: File): File? {
        return try {
            if (!vaultFile.name.endsWith(".enc", ignoreCase = true)) {
                return vaultFile
            }

            val secretKey = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)

            val tempFile = File(context.cacheDir, "vault_preview_${System.currentTimeMillis()}.pdf")

            FileInputStream(vaultFile).use { input ->
                val iv = ByteArray(GCM_IV_LENGTH)
                val readIv = input.read(iv)
                if (readIv != GCM_IV_LENGTH) throw IllegalStateException("Invalid IV length in encrypted vault file")

                val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)

                FileOutputStream(tempFile).use { out ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        val outputChunk = cipher.update(buffer, 0, bytesRead)
                        if (outputChunk != null) out.write(outputChunk)
                    }
                    val finalChunk = cipher.doFinal()
                    if (finalChunk != null) out.write(finalChunk)
                }
            }
            tempFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Decrypts and restores all vault files back to their exact original folder paths.
     * If an original folder is unavailable, falls back to Documents/Apus.
     */
    fun restoreAllVaultFilesToOriginalPaths(context: Context): Int {
        val vaultFiles = getVaultFiles(context)
        var restoredCount = 0
        vaultFiles.forEach { vf ->
            if (restoreFromVault(context, vf) != null) {
                restoredCount++
            }
        }
        PdfHelper.invalidateCache()
        return restoredCount
    }

    /**
     * Decrypts and safely restores all vault files into storage,
     * maintaining their exact original folder paths.
     */
    fun restoreAllVaultFilesToApusDirectory(context: Context): Int {
        return restoreAllVaultFilesToOriginalPaths(context)
    }

    /**
     * Decrypts and restores vault file directly back into its original folder where it came from,
     * maintaining the EXACT same original file name and recreating the exact same folder structure.
     */
    fun restoreFromVault(context: Context, vaultFile: File): File? {
        val originalFolderPath = getOriginalFolderPath(context, vaultFile)
        val targetDir = if (!originalFolderPath.isNullOrBlank()) {
            val f = File(originalFolderPath)
            if (!f.exists()) {
                f.mkdirs()
            }
            if (f.exists()) f else StorageLocationManager.getTargetDirectory(context)
        } else {
            StorageLocationManager.getTargetDirectory(context)
        }
        return restoreFromVaultToDir(context, vaultFile, targetDir)
    }

    /**
     * Decrypts and restores an individual vault file into a specified destination directory.
     */
    fun restoreFromVaultToDir(context: Context, vaultFile: File, targetDir: File): File? {
        return try {
            val decryptedTemp = decryptVaultFileToTemp(context, vaultFile) ?: return null
            val originalName = getOriginalFileName(context, vaultFile)

            // Ensure destination directory exists
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }

            val destFile = File(targetDir, originalName)

            // If a duplicate or stale file exists with the same name, remove it so restored file retains its exact original name!
            if (destFile.exists()) {
                try {
                    val uri = MediaStore.Files.getContentUri("external")
                    context.contentResolver.delete(
                        uri,
                        "${MediaStore.Files.FileColumns.DATA} = ?",
                        arrayOf(destFile.canonicalPath)
                    )
                } catch (_: Exception) {}
                destFile.delete()
            }

            var finalFile = destFile
            try {
                FileInputStream(decryptedTemp).use { input ->
                    FileOutputStream(finalFile).use { output ->
                        input.copyTo(output)
                    }
                }
            } catch (_: Exception) {
                // In rare case direct path write is blocked by OS permissions, resolve non-colliding name
                val baseName = if (originalName.endsWith(".pdf", ignoreCase = true)) {
                    originalName.substring(0, originalName.length - 4)
                } else {
                    originalName
                }
                var count = 1
                while (finalFile.exists() && count < 100) {
                    finalFile = File(targetDir, "${baseName}_$count.pdf")
                    count++
                }
                FileInputStream(decryptedTemp).use { input ->
                    FileOutputStream(finalFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }

            MediaScannerConnection.scanFile(context, arrayOf(finalFile.absolutePath), arrayOf("application/pdf"), null)
            RecentFilesManager.recordFile(context, finalFile)

            decryptedTemp.delete()
            vaultFile.delete()

            getMetadataPrefs(context).edit()
                .remove("orig_folder_" + vaultFile.name)
                .remove("orig_name_" + vaultFile.name)
                .apply()

            finalFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun deleteFromVault(context: Context, vaultFile: File): Boolean {
        return try {
            getMetadataPrefs(context).edit()
                .remove("orig_folder_" + vaultFile.name)
                .remove("orig_name_" + vaultFile.name)
                .apply()
            vaultFile.delete()
        } catch (_: Exception) {
            false
        }
    }

    fun deleteFromVault(vaultFile: File): Boolean {
        return try {
            vaultFile.delete()
        } catch (_: Exception) {
            false
        }
    }
}
