package com.apusapp.utils

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * Robust cache and temporary file manager for Apus PDF.
 * Periodically purges stale temporary files, preview renders, intermediate export files,
 * and transient files created by tools (Compress, Delete Pages, Split, Rotate, Scan, etc.).
 * Guarantees that the app never bloats internal storage cache beyond reasonable thresholds.
 */
object CacheManager {
    private const val MAX_TEMP_AGE_MS = 24 * 60 * 60 * 1000L // 24 hours
    private const val MAX_CACHE_SIZE_BYTES = 100 * 1024 * 1024L // 100 MB threshold

    private val TEMP_PREFIXES = listOf(
        "temp_", "del_", "rot_", "rot_temp_", "gray_", "wm_", "text_conv_",
        "import_", "num_in_", "ocr_", "book_", "id_card_", "scan_", "preview_",
        "split_", "signed_", "unlocked_"
    )

    private val TEMP_DIR_NAMES = listOf(
        "signed_pdfs", "images_converted_pdfs", "protected_pdfs", "scans"
    )

    /**
     * Executes cache purge asynchronously on IO dispatcher to avoid any frame drops.
     */
    fun purgeOldTempFilesAsync(context: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                purgeOldTempFiles(context)
            } catch (_: Exception) {}
        }
    }

    /**
     * Synchronously purges expired temporary and cache files.
     */
    fun purgeOldTempFiles(context: Context, maxAgeMs: Long = MAX_TEMP_AGE_MS) {
        val cache = context.applicationContext.cacheDir ?: return
        val now = System.currentTimeMillis()

        // 1. Purge known temp subdirectories
        for (dirName in TEMP_DIR_NAMES) {
            val dir = File(cache, dirName)
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.forEach { f ->
                    if (now - f.lastModified() > maxAgeMs) {
                        try { f.delete() } catch (_: Exception) {}
                    }
                }
                if (dir.listFiles()?.isEmpty() == true) {
                    try { dir.delete() } catch (_: Exception) {}
                }
            }
        }

        // Dynamically named temp subdirectories (like pdf_converted_images_*)
        cache.listFiles()?.forEach { file ->
            if (file.isDirectory && file.name.startsWith("pdf_converted_images_")) {
                if (now - file.lastModified() > maxAgeMs) {
                    try { file.deleteRecursively() } catch (_: Exception) {}
                }
            }
        }

        // 2. Purge files with temp prefixes or files older than maxAgeMs
        val files = cache.listFiles()?.filter { it.isFile } ?: emptyList()
        for (file in files) {
            val isKnownTemp = TEMP_PREFIXES.any { file.name.startsWith(it, ignoreCase = true) }
            val isOld = (now - file.lastModified()) > maxAgeMs
            if (isKnownTemp || isOld) {
                try { file.delete() } catch (_: Exception) {}
            }
        }

        // 3. Size-based safeguard: trim cache if it exceeds threshold
        trimCacheIfNeeded(cache)
    }

    private fun trimCacheIfNeeded(cacheDir: File) {
        try {
            val allFiles = cacheDir.walkTopDown().filter { it.isFile }.toList()
            var totalSize = allFiles.sumOf { it.length() }
            if (totalSize > MAX_CACHE_SIZE_BYTES) {
                val sortedByOldest = allFiles.sortedBy { it.lastModified() }
                for (f in sortedByOldest) {
                    val size = f.length()
                    if (f.delete()) {
                        totalSize -= size
                        if (totalSize <= MAX_CACHE_SIZE_BYTES / 2) break
                    }
                }
            }
        } catch (_: Exception) {}
    }
}
