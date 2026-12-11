package com.apusapp.ui.viewmodel

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.apusapp.utils.PdfFolderGroup
import com.apusapp.utils.SafFolderManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import android.os.Build
import android.os.Environment
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.apusapp.data.PdfRepository
import com.apusapp.data.PdfRepositoryImpl
import com.apusapp.utils.HomeSubSection
import com.apusapp.utils.PdfFileItem
import com.apusapp.utils.FavoritesManager
import com.apusapp.utils.PdfHelper
import com.apusapp.utils.PdfListFilter
import com.apusapp.utils.PdfSortOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.apusapp.utils.StoragePermissionManager
import com.apusapp.utils.StoragePermissionState
import java.io.File

sealed interface PdfUiState {
    data object Idle : PdfUiState
    data class Loading(val message: String = "Processing...", val progress: Float? = null) : PdfUiState
    data class Success(val filePath: String, val fileName: String, val fileSizeBytes: Long) : PdfUiState
    data class Error(val message: String) : PdfUiState
}

class PdfViewModel(
    private val pdfRepository: PdfRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow<PdfUiState>(PdfUiState.Idle)
    val uiState: StateFlow<PdfUiState> = _uiState.asStateFlow()

    private val _allFiles = MutableStateFlow<List<PdfFileItem>>(emptyList())
    val allFiles: StateFlow<List<PdfFileItem>> = _allFiles.asStateFlow()

    private val _recentlyOpened = MutableStateFlow<List<PdfFileItem>>(emptyList())
    val recentlyOpened: StateFlow<List<PdfFileItem>> = _recentlyOpened.asStateFlow()

    private val _isScanning = MutableStateFlow(true)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isRecentLoading = MutableStateFlow(true)
    val isRecentLoading: StateFlow<Boolean> = _isRecentLoading.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _homeSubSection = MutableStateFlow(HomeSubSection.RECENT)
    val homeSubSection: StateFlow<HomeSubSection> = _homeSubSection.asStateFlow()

    private val _activeFilter = MutableStateFlow(PdfListFilter.ALL)
    val activeFilter: StateFlow<PdfListFilter> = _activeFilter.asStateFlow()

    private val _sortOption = MutableStateFlow(PdfSortOption.DATE_DESC)
    val sortOption: StateFlow<PdfSortOption> = _sortOption.asStateFlow()

    private val _recentSortOption = MutableStateFlow(PdfSortOption.RECENTLY_OPENED)
    val recentSortOption: StateFlow<PdfSortOption> = _recentSortOption.asStateFlow()

    private val _isGridView = MutableStateFlow(false)
    val isGridView: StateFlow<Boolean> = _isGridView.asStateFlow()

    private val _selectedFolderKey = MutableStateFlow<String?>(null)
    val selectedFolderKey: StateFlow<String?> = _selectedFolderKey.asStateFlow()

    private val _protectedPaths = MutableStateFlow<Set<String>>(emptySet())

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _allFiles.collect { files ->
                val detected = HashSet<String>()
                for (item in files) {
                    if (item.fileType == "PDF" && isPdfEncryptedQuick(File(item.path))) {
                        detected.add(item.path)
                    }
                }
                _protectedPaths.value = detected
            }
        }
    }

    private fun isPdfEncryptedQuick(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 16L) return false
        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val len = raf.length()
                val tailSize = minOf(len, 8192L).toInt()
                raf.seek(len - tailSize)
                val buf = ByteArray(tailSize)
                raf.readFully(buf)
                val tail = String(buf, Charsets.ISO_8859_1)
                tail.contains("/Encrypt")
            }
        } catch (_: Exception) {
            false
        }
    }

    private val _excludedFolders = MutableStateFlow<Set<String>>(emptySet())
    val excludedFolders: StateFlow<Set<String>> = _excludedFolders.asStateFlow()

    private val _safFolders = MutableStateFlow<List<Uri>>(emptyList())
    val safFolders: StateFlow<List<Uri>> = _safFolders.asStateFlow()

    private var mediaObserver: ContentObserver? = null
    private var observedContext: Context? = null
    private var observerRefreshJob: Job? = null

    // Actual current permission state se initialize karo — DENIED hone par hi banner dikhe
    private val _hasStoragePermission = MutableStateFlow(
        StoragePermissionManager.permissionStateFlow.value != StoragePermissionState.DENIED
    )
    val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

    private val _searchResults = MutableStateFlow<List<PdfFileItem>>(emptyList())
    val searchResults: StateFlow<List<PdfFileItem>> = _searchResults.asStateFlow()

    /**
     * Reactively filtered and sorted PDF list based on active Home subsection (Recent vs All Files).
     */
    val favorites: StateFlow<Set<String>> = FavoritesManager.favoritesFlow

    fun toggleFavorite(context: Context, path: String) {
        FavoritesManager.toggleFavorite(context, path)
    }

    val folderGroups: StateFlow<List<PdfFolderGroup>> = combine(_allFiles, _excludedFolders, _safFolders) { files, excluded, safUris ->
        val safKeySet = safUris.map { it.toString() }.toSet()
        val activeGroups = files
            .groupBy { it.folderKey.ifBlank { it.folderName.ifBlank { "Internal Storage" } } }
            .map { (key, list) ->
                val sample = list.first()
                PdfFolderGroup(
                    folderKey = key,
                    folderName = sample.folderName.ifBlank { key.substringAfterLast('/') },
                    files = list,
                    isSaf = sample.isSafDocument || safKeySet.contains(key),
                    isExcluded = excluded.contains(key)
                )
            }
            .toMutableList()

        // Also include excluded SAF folders or empty SAF folders so user can toggle/remove them
        safUris.forEach { uri ->
            val key = uri.toString()
            if (activeGroups.none { it.folderKey == key }) {
                activeGroups.add(
                    PdfFolderGroup(
                        folderKey = key,
                        folderName = uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "Selected Folder",
                        files = emptyList(),
                        isSaf = true,
                        isExcluded = excluded.contains(key)
                    )
                )
            }
        }
        // Also include excluded non-SAF folders so user can re-include them
        excluded.forEach { exKey ->
            if (activeGroups.none { it.folderKey == exKey }) {
                activeGroups.add(
                    PdfFolderGroup(
                        folderKey = exKey,
                        folderName = exKey.substringAfterLast('/').ifBlank { exKey },
                        files = emptyList(),
                        isSaf = safKeySet.contains(exKey),
                        isExcluded = true
                    )
                )
            }
        }
        activeGroups.sortedByDescending { it.files.size }
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val duplicateGroups: StateFlow<List<List<PdfFileItem>>> = _allFiles
        .combine(_searchQuery) { files, _ -> PdfHelper.findDuplicateGroups(files) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val displayFiles: StateFlow<List<PdfFileItem>> = combine(
        combine(_allFiles, _recentlyOpened, _searchQuery) { all, recent, query -> Triple(all, recent, query) },
        combine(_homeSubSection, _activeFilter, combine(_sortOption, _recentSortOption) { s, r -> s to r }) { section, filter, sorts -> Triple(section, filter, sorts) },
        combine(_selectedFolderKey, _protectedPaths) { folderKey, protected -> folderKey to protected }
    ) { (all, recent, query), (section, filter, sorts), (folderKey, protectedPaths) ->
        val (sort, recentSort) = sorts
        var list = when (section) {
            HomeSubSection.RECENT -> recent
            HomeSubSection.ALL_FILES -> all
        }

        // 0. Folder Filter (when browsing a specific folder)
        if (!folderKey.isNullOrBlank() && section == HomeSubSection.ALL_FILES) {
            list = list.filter { it.folderKey == folderKey }
        }

        // 1. Search Query Filter
        if (query.isNotBlank()) {
            list = list.filter { it.name.contains(query.trim(), ignoreCase = true) }
        }

        // 2. Active Filter Chip (All, Scanned, Merged, Compressed, Protected) - All Files only
        if (section == HomeSubSection.ALL_FILES) {
            list = when (filter) {
                PdfListFilter.ALL -> list
                PdfListFilter.PDF_ONLY -> list.filter { it.fileType == "PDF" }
                PdfListFilter.WORD -> list.filter { it.isWordDocument }
                PdfListFilter.EXCEL -> list.filter { it.isExcelDocument }
                PdfListFilter.PPT -> list.filter { it.isPowerPoint }
                PdfListFilter.SCANNED -> list.filter {
                    it.name.contains("Scan", ignoreCase = true) ||
                        it.name.contains("Scanned", ignoreCase = true) ||
                        it.path.contains("/Scanned", ignoreCase = true) ||
                        it.path.contains("\\Scanned", ignoreCase = true)
                }
                PdfListFilter.MERGED -> list.filter {
                    it.name.contains("Merge", ignoreCase = true) ||
                        it.name.contains("Merged", ignoreCase = true) ||
                        it.path.contains("/Merged", ignoreCase = true) ||
                        it.path.contains("\\Merged", ignoreCase = true)
                }
                PdfListFilter.COMPRESSED -> list.filter {
                    it.name.contains("Compress", ignoreCase = true) ||
                        it.name.contains("Compressed", ignoreCase = true) ||
                        it.path.contains("/Compressed", ignoreCase = true) ||
                        it.path.contains("\\Compressed", ignoreCase = true)
                }
                PdfListFilter.PROTECTED -> list.filter {
                    it.path in protectedPaths ||
                        it.name.contains("Protect", ignoreCase = true) ||
                        it.name.contains("Protected", ignoreCase = true) ||
                        it.name.contains("Encrypted", ignoreCase = true)
                }
            }
        }

        // 3. Sorting
        val activeSort = if (section == HomeSubSection.RECENT) recentSort else sort
        val recentOrderMap = recent.mapIndexed { idx, item -> item.path to idx }.toMap()
        when (activeSort) {
            PdfSortOption.DATE_DESC -> list.sortedByDescending { it.dateModified }
            PdfSortOption.DATE_ASC -> list.sortedBy { it.dateModified }
            PdfSortOption.NAME_ASC -> list.sortedBy { it.name.lowercase() }
            PdfSortOption.TYPE_ASC -> list.sortedWith(compareBy<PdfFileItem> { it.fileType.uppercase() }.thenBy { it.name.lowercase() })
            PdfSortOption.NAME_DESC -> list.sortedByDescending { it.name.lowercase() }
            PdfSortOption.SIZE_DESC -> list.sortedByDescending { it.size }
            PdfSortOption.SIZE_ASC -> list.sortedBy { it.size }
            PdfSortOption.RECENTLY_OPENED -> list.sortedBy { recentOrderMap[it.path] ?: Int.MAX_VALUE }
            PdfSortOption.PAGE_COUNT_DESC -> list.sortedByDescending { it.pageCount ?: 0 }
        }
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun selectFolder(folderKey: String?) {
        _selectedFolderKey.value = folderKey
    }

    fun addSafFolder(context: Context, treeUri: Uri): Boolean {
        val ok = SafFolderManager.addSafFolder(context, treeUri)
        if (ok) {
            _safFolders.value = SafFolderManager.getSafFolders(context)
            loadAllFiles(context, forceRefresh = true)
        }
        return ok
    }

    fun removeSafFolder(context: Context, treeUri: Uri) {
        SafFolderManager.removeSafFolder(context, treeUri)
        _safFolders.value = SafFolderManager.getSafFolders(context)
        if (_selectedFolderKey.value == treeUri.toString()) {
            _selectedFolderKey.value = null
        }
        loadAllFiles(context, forceRefresh = true)
    }

    fun toggleFolderExcluded(context: Context, folderKey: String) {
        _excludedFolders.value = SafFolderManager.toggleFolderExcluded(context, folderKey)
        if (_selectedFolderKey.value == folderKey) {
            _selectedFolderKey.value = null
        }
        loadAllFiles(context, forceRefresh = true)
    }

    fun startObservingMediaStore(context: Context) {
        if (mediaObserver != null) return
        val appCtx = context.applicationContext
        observedContext = appCtx
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                observerRefreshJob?.cancel()
                observerRefreshJob = viewModelScope.launch {
                    delay(1200L)
                    loadAllFiles(appCtx, forceRefresh = true, showScanningIndicator = false)
                }
            }
        }
        mediaObserver = observer
        runCatching {
            appCtx.contentResolver.registerContentObserver(
                MediaStore.Files.getContentUri("external"),
                true,
                observer
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        observerRefreshJob?.cancel()
        mediaObserver?.let { obs ->
            runCatching { observedContext?.contentResolver?.unregisterContentObserver(obs) }
        }
        mediaObserver = null
        observedContext = null
    }

    fun setHomeSubSection(section: HomeSubSection) {
        _homeSubSection.value = section
    }

    fun checkStoragePermissions(context: Context) {
        // StoragePermissionManager se sync rakho — GRANTED ya LIMITED dono mein banner nahi
        val state = StoragePermissionManager.checkPermission(context)
        _hasStoragePermission.value = (state != StoragePermissionState.DENIED)
    }

    fun setStoragePermission(granted: Boolean) {
        _hasStoragePermission.value = granted
    }

    fun loadAllFiles(context: Context, forceRefresh: Boolean = false, showScanningIndicator: Boolean = true) {
        _excludedFolders.value = SafFolderManager.getExcludedFolders(context)
        _safFolders.value = SafFolderManager.getSafFolders(context)
        startObservingMediaStore(context)
        // Immediately load recent files in parallel to prevent any delay on the Home tab
        loadRecentFiles(context)
        viewModelScope.launch {
            if (showScanningIndicator || _allFiles.value.isEmpty()) {
                _isScanning.value = true
            }
            checkStoragePermissions(context)
            try {
                val scanned = PdfHelper.searchPdfFiles(context, "", forceRefresh = forceRefresh)
                _allFiles.value = scanned
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun loadRecentFiles(context: Context) {
        val appContext = context.applicationContext
        _isRecentLoading.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val files = com.apusapp.utils.RecentFilesManager.loadRecent(appContext)
                _recentlyOpened.value = files
            } finally {
                _isRecentLoading.value = false
            }
        }
    }

    fun addToRecent(context: Context, file: File) {
        val appContext = context.applicationContext
        if (com.apusapp.utils.VaultManager.isVaultFile(appContext, file)) return
        viewModelScope.launch(Dispatchers.IO) {
            com.apusapp.utils.RecentFilesManager.recordFile(appContext, file)
            val files = com.apusapp.utils.RecentFilesManager.loadRecent(appContext)
            _recentlyOpened.value = files
        }
    }

    fun removeFromRecent(context: Context, file: File) {
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            com.apusapp.utils.RecentFilesManager.removeFile(appContext, file)
            val files = com.apusapp.utils.RecentFilesManager.loadRecent(appContext)
            _recentlyOpened.value = files
        }
    }

    fun clearRecentFiles(context: Context) {
        val appContext = context.applicationContext
        _recentlyOpened.value = emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            com.apusapp.utils.RecentFilesManager.clearAll(appContext)
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilter(filter: PdfListFilter) {
        _activeFilter.value = filter
    }

    fun setSortOption(sort: PdfSortOption) {
        if (_homeSubSection.value == HomeSubSection.RECENT) {
            _recentSortOption.value = sort
        } else {
            _sortOption.value = sort
        }
    }

    fun toggleViewMode() {
        _isGridView.value = !_isGridView.value
    }

    fun renameFile(context: Context, file: File, newName: String, onResult: (Result<File>) -> Unit) {
        viewModelScope.launch {
            val result = PdfHelper.renamePdf(file, newName)
            result.onSuccess { renamedFile ->
                com.apusapp.utils.RecentFilesManager.removeFile(context.applicationContext, file)
                loadAllFiles(context, forceRefresh = true, showScanningIndicator = false)
                addToRecent(context, renamedFile)
            }
            onResult(result)
        }
    }

    fun deleteFile(context: Context, file: File, onResult: (Result<Boolean>) -> Unit) {
        val targetPath = file.absolutePath
        val canonicalPath = try { file.canonicalPath } catch (_: Exception) { targetPath }

        // 1. Instantly update in-memory state so UI PDF count and list update with 0ms delay
        _allFiles.value = _allFiles.value.filter { it.path != targetPath && it.path != canonicalPath }
        _recentlyOpened.value = _recentlyOpened.value.filter { it.path != targetPath && it.path != canonicalPath }
        _searchResults.value = _searchResults.value.filter { it.path != targetPath && it.path != canonicalPath }

        // 2. Remove immediately from recent preferences
        try {
            com.apusapp.utils.RecentFilesManager.removeFile(context, file)
            val prefs = context.getSharedPreferences("recent_files", Context.MODE_PRIVATE)
            val currentPaths = prefs.getStringSet("paths", emptySet())?.toMutableSet() ?: mutableSetOf()
            if (currentPaths.remove(targetPath) || currentPaths.remove(canonicalPath)) {
                prefs.edit { putStringSet("paths", currentPaths) }
            }
        } catch (_: Exception) {}

        // 3. Perform asynchronous file deletion and background sync
        viewModelScope.launch {
            val result = PdfHelper.deletePdf(context, file)
            if (result.isSuccess) {
                // Background silent sync to ensure exact filesystem parity without showing "Scanning..." flicker
                loadAllFiles(context, forceRefresh = true, showScanningIndicator = false)
            } else {
                // In the rare case deletion failed on disk, rescan to restore accurate list
                loadAllFiles(context, forceRefresh = true, showScanningIndicator = false)
            }
            onResult(result)
        }
    }

    fun onFilesMovedToVault(context: Context, files: List<File>) {
        val targetPaths = files.map { it.absolutePath }.toSet()
        val canPaths = files.map { try { it.canonicalPath } catch (_: Exception) { it.absolutePath } }.toSet()

        // 1. Instantly remove moved files from in-memory state with 0ms delay
        _allFiles.value = _allFiles.value.filter { it.path !in targetPaths && it.path !in canPaths }
        _recentlyOpened.value = _recentlyOpened.value.filter { it.path !in targetPaths && it.path !in canPaths }
        _searchResults.value = _searchResults.value.filter { it.path !in targetPaths && it.path !in canPaths }

        // 2. Remove immediately from recent manager and cache
        files.forEach { file ->
            try {
                com.apusapp.utils.RecentFilesManager.removeFile(context, file)
                com.apusapp.utils.PdfHelper.removeFileFromCache(file)
            } catch (_: Exception) {}
        }
        com.apusapp.utils.PdfHelper.invalidateCache()

        // 3. Rescan to ensure exact synchronization
        loadAllFiles(context, forceRefresh = true, showScanningIndicator = false)
    }

    fun onFileMovedToTrash(context: Context, file: File) {
        val targetPath = file.absolutePath
        val canPath = try { file.canonicalPath } catch (_: Exception) { targetPath }

        _allFiles.value = _allFiles.value.filter { it.path != targetPath && it.path != canPath }
        _recentlyOpened.value = _recentlyOpened.value.filter { it.path != targetPath && it.path != canPath }
        _searchResults.value = _searchResults.value.filter { it.path != targetPath && it.path != canPath }

        try {
            com.apusapp.utils.RecentFilesManager.removeFile(context, file)
            com.apusapp.utils.PdfHelper.removeFileFromCache(file)
        } catch (_: Exception) {}
        com.apusapp.utils.PdfHelper.invalidateCache()

        loadAllFiles(context, forceRefresh = true, showScanningIndicator = false)
    }

    fun onFilesMovedToTrash(context: Context, files: List<File>) {
        val targetPaths = files.map { it.absolutePath }.toSet()
        val canPaths = files.map { try { it.canonicalPath } catch (_: Exception) { it.absolutePath } }.toSet()

        _allFiles.value = _allFiles.value.filter { it.path !in targetPaths && it.path !in canPaths }
        _recentlyOpened.value = _recentlyOpened.value.filter { it.path !in targetPaths && it.path !in canPaths }
        _searchResults.value = _searchResults.value.filter { it.path !in targetPaths && it.path !in canPaths }

        files.forEach { file ->
            try {
                com.apusapp.utils.RecentFilesManager.removeFile(context, file)
                com.apusapp.utils.PdfHelper.removeFileFromCache(file)
            } catch (_: Exception) {}
        }
        com.apusapp.utils.PdfHelper.invalidateCache()

        loadAllFiles(context, forceRefresh = true, showScanningIndicator = false)
    }

    fun deleteMultipleFiles(context: Context, files: List<File>, onResult: (Int) -> Unit) {
        if (files.isEmpty()) {
            onResult(0)
            return
        }
        val targetPaths = files.map { it.absolutePath }.toSet()
        val canonicalPaths = files.mapNotNull { try { it.canonicalPath } catch (_: Exception) { null } }.toSet()
        val allTargetPaths = targetPaths + canonicalPaths

        _allFiles.value = _allFiles.value.filter { it.path !in allTargetPaths }
        _recentlyOpened.value = _recentlyOpened.value.filter { it.path !in allTargetPaths }
        _searchResults.value = _searchResults.value.filter { it.path !in allTargetPaths }

        files.forEach { file ->
            try {
                com.apusapp.utils.RecentFilesManager.removeFile(context, file)
            } catch (_: Exception) {}
        }

        viewModelScope.launch {
            var successCount = 0
            for (file in files) {
                try {
                    val result = PdfHelper.deletePdf(context, file)
                    if (result.isSuccess) successCount++
                } catch (_: Exception) {}
            }
            loadAllFiles(context, forceRefresh = true, showScanningIndicator = false)
            onResult(successCount)
        }
    }

    fun searchDocuments(context: Context, query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            _searchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _searchResults.value = PdfHelper.searchPdfFiles(context, query)
        }
    }

    fun mergeFiles(pdfUris: List<Uri>, outputFile: File? = null) {
        if (pdfUris.isEmpty()) {
            _uiState.value = PdfUiState.Error("No PDF files selected for merging.")
            return
        }
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Merging ${pdfUris.size} PDF files...")
            val result = pdfRepository.mergePdfFiles(pdfUris, outputFile)
            handleResult(result, "Failed to merge PDF files.")
        }
    }

    fun convertImagesToPdf(imageUris: List<Uri>, outputFile: File? = null) {
        if (imageUris.isEmpty()) {
            _uiState.value = PdfUiState.Error("No images selected for conversion.")
            return
        }
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Converting ${imageUris.size} images to PDF...")
            val result = pdfRepository.convertImagesToPdf(imageUris, outputFile)
            handleResult(result, "Failed to convert images to PDF.")
        }
    }

    fun splitFiles(pdfUris: List<Uri>, outputDir: File? = null) {
        if (pdfUris.isEmpty()) {
            _uiState.value = PdfUiState.Error("No PDF file selected for splitting.")
            return
        }
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Splitting PDF into individual pages...")
            val result = pdfRepository.splitPdf(pdfUris.first(), outputDir)
            handleResult(result, "Failed to split PDF file.")
        }
    }

    fun rotatePdf(pdfUri: Uri, rotation: Int) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Rotating PDF by $rotation degrees...")
            val result = pdfRepository.rotatePdf(pdfUri, rotation)
            handleResult(result, "Failed to rotate PDF.")
        }
    }

    fun protectPdf(pdfUri: Uri, password: String) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Protecting PDF with password...")
            val result = pdfRepository.protectPdf(pdfUri, password)
            handleResult(result, "Failed to protect PDF.")
        }
    }

    fun unlockPdf(pdfUri: Uri, password: String) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Unlocking PDF...")
            val result = pdfRepository.unlockPdf(pdfUri, password)
            handleResult(result, "Failed to unlock PDF.")
        }
    }

    fun addWatermark(pdfUri: Uri, watermarkText: String) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Adding watermark to PDF...")
            val result = pdfRepository.addWatermark(pdfUri, watermarkText)
            handleResult(result, "Failed to add watermark.")
        }
    }

    fun addImageWatermark(pdfUri: Uri, imageUri: Uri, opacity: Float = 0.35f) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Adding image watermark to PDF...")
            val result = pdfRepository.addImageWatermark(pdfUri, imageUri, opacity)
            handleResult(result, "Failed to add image watermark.")
        }
    }

    fun pdfToImages(pdfUri: Uri) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Extracting images from PDF...")
            val result = pdfRepository.pdfToImages(pdfUri)
            result.fold(
                onSuccess = { files ->
                    if (files.isNotEmpty()) {
                        _uiState.value = PdfUiState.Success(files.first().absolutePath, "Extracted images", files.sumOf { it.length() })
                    } else {
                        _uiState.value = PdfUiState.Error("No images extracted.")
                    }
                },
                onFailure = { _uiState.value = PdfUiState.Error(it.localizedMessage ?: "Failed to extract images.") },
            )
        }
    }

    fun convertTextToPdf(text: String) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Converting text to PDF...")
            val result = pdfRepository.textToPdf(text)
            handleResult(result, "Failed to convert text to PDF.")
        }
    }

    fun deletePages(pdfUri: Uri, pageIndices: List<Int>) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Deleting pages...")
            val result = pdfRepository.deletePages(pdfUri, pageIndices)
            handleResult(result, "Failed to delete pages.")
        }
    }

    fun reorderPages(pdfUri: Uri, newOrder: List<Int>) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Reordering pages...")
            val result = pdfRepository.reorderPages(pdfUri, newOrder)
            handleResult(result, "Failed to reorder pages.")
        }
    }

    fun extractPages(pdfUri: Uri, pageIndices: List<Int>) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Extracting pages...")
            val result = pdfRepository.extractPages(pdfUri, pageIndices)
            handleResult(result, "Failed to extract pages.")
        }
    }

    fun compressPdf(pdfUri: Uri, compressionLevel: Float = 0.5f) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Compressing PDF file...")
            val result = pdfRepository.compressPdf(pdfUri, compressionLevel)
            handleResult(result, "Failed to compress PDF.")
        }
    }

    fun signPdf(pdfUri: Uri, signatureText: String) {
        viewModelScope.launch {
            _uiState.value = PdfUiState.Loading(message = "Adding digital signature...")
            val result = pdfRepository.signPdf(pdfUri, signatureText)
            handleResult(result, "Failed to sign PDF.")
        }
    }

    private fun handleResult(result: Result<File>, defaultErrorMessage: String) {
        result.fold(
            onSuccess = { _uiState.value = PdfUiState.Success(it.absolutePath, it.name, it.length()) },
            onFailure = { _uiState.value = PdfUiState.Error(it.localizedMessage ?: defaultErrorMessage) },
        )
    }

    fun resetState() { _uiState.value = PdfUiState.Idle }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PdfViewModel(PdfRepositoryImpl(context.applicationContext)) as T
                }
            }
    }
}
