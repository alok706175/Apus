package com.apusapp.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

/**
 * Manages user-selected Storage Access Framework (SAF) folder URIs with persistable permissions
 * as well as user-excluded folder keys for PDF discovery.
 */
object SafFolderManager {
    private const val PREFS_NAME = "apus_saf_folders_prefs"
    private const val KEY_SAF_TREE_URIS = "saf_tree_uris"
    private const val KEY_EXCLUDED_FOLDERS = "excluded_folder_keys"

    fun addSafFolder(context: Context, treeUri: Uri): Boolean {
        return try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val current = prefs.getStringSet(KEY_SAF_TREE_URIS, emptySet())?.toMutableSet() ?: mutableSetOf()
            current.add(treeUri.toString())
            prefs.edit().putStringSet(KEY_SAF_TREE_URIS, current).apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun removeSafFolder(context: Context, treeUri: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {}
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_SAF_TREE_URIS, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.remove(treeUri.toString())
        prefs.edit().putStringSet(KEY_SAF_TREE_URIS, current).apply()
    }

    fun getSafFolders(context: Context): List<Uri> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val persisted = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toSet()
        val stored = prefs.getStringSet(KEY_SAF_TREE_URIS, emptySet()) ?: emptySet()
        return (stored intersect persisted).mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
    }

    fun getSafFolderDisplayName(context: Context, treeUri: Uri): String {
        return runCatching {
            DocumentFile.fromTreeUri(context, treeUri)?.name
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { "Selected Folder" }
            ?: "Selected Folder"
    }

    fun getExcludedFolders(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_EXCLUDED_FOLDERS, emptySet()) ?: emptySet()
    }

    fun isFolderExcluded(context: Context, folderKey: String): Boolean {
        if (folderKey.isBlank()) return false
        return getExcludedFolders(context).contains(folderKey)
    }

    fun toggleFolderExcluded(context: Context, folderKey: String): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_EXCLUDED_FOLDERS, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (current.contains(folderKey)) {
            current.remove(folderKey)
        } else {
            current.add(folderKey)
        }
        prefs.edit().putStringSet(KEY_EXCLUDED_FOLDERS, current).apply()
        return current
    }
}
