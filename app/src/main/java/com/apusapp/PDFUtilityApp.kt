package com.apusapp

import android.content.Context
import androidx.multidex.MultiDex
import androidx.multidex.MultiDexApplication
import com.apusapp.utils.VaultManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

/**
 * Application class for PDFUtilityApp.
 * Initializes the PDFBox resource loader synchronously to ensure PDF operations
 * triggered via cold-start intents or immediate user actions never throw uninitialized errors.
 * Also cleans up any stale decrypted vault preview files.
 */
class PDFUtilityApp : MultiDexApplication() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        MultiDex.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        // Initialize PDFBox resource loader synchronously (fast, <15ms) to guarantee safety
        try {
            PDFBoxResourceLoader.init(applicationContext)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Clean up any lingering temporary decrypted vault previews and purge stale cache/temp files
        try {
            VaultManager.clearVaultCache(applicationContext)
            com.apusapp.utils.CacheManager.purgeOldTempFilesAsync(applicationContext)
        } catch (_: Exception) {}
    }
}
