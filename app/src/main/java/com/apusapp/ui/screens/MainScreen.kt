package com.apusapp.ui.screens

import com.apusapp.ui.components.ProcessingProgressDialog
import com.apusapp.ui.components.ExtractedTextPreviewDialog
import com.apusapp.utils.TrashManager
import com.apusapp.utils.FavoritesManager

import java.io.FileInputStream

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.verticalScroll
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.apusapp.utils.HomeSubSection
import com.apusapp.utils.PdfListFilter
import com.apusapp.utils.PdfSortOption
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.apusapp.R
import com.apusapp.ui.viewmodel.PdfUiState
import com.apusapp.ui.viewmodel.PdfViewModel
import com.apusapp.ui.viewmodel.ThemeMode
import com.apusapp.ui.viewmodel.ThemeViewModel
import com.apusapp.ui.components.*
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.AppLanguage
import com.apusapp.utils.PdfFileItem
import com.apusapp.utils.PdfHelper
import com.apusapp.utils.StoragePermissionManager
import com.apusapp.utils.StoragePermissionState
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/**
 * 4-Tab Bottom Navigation: Home (Recent), All Files, Tools, Settings.
 */
enum class NavTab(val title: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    AllFiles("All Files", Icons.Outlined.Folder),
    Tools("Tools", Icons.Default.Layers),
    Settings("Settings", Icons.Default.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: PdfViewModel = viewModel(
        factory = PdfViewModel.provideFactory(LocalContext.current),
    ),
    themeViewModel: ThemeViewModel = viewModel(),
    languageViewModel: LanguageViewModel = viewModel(),
    initialPdfFile: File? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var fileToSaveAs by remember { mutableStateOf<File?>(null) }
    val mainSaveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destinationUri ->
        val source = fileToSaveAs
        if (destinationUri != null && source != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                        FileInputStream(source).use { input ->
                            input.copyTo(output)
                        }
                    }
                    com.apusapp.utils.RecentFilesManager.recordFile(context, source)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Saved to selected location", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Failed to save file: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        fileToSaveAs = null
    }
    val uiState by viewModel.uiState.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val displayFiles by viewModel.displayFiles.collectAsState()
    val allDeviceFiles by viewModel.allFiles.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val isRecentLoading by viewModel.isRecentLoading.collectAsState()
    val activeFilter by viewModel.activeFilter.collectAsState()
    val sortOption by viewModel.sortOption.collectAsState()
    val recentSortOption by viewModel.recentSortOption.collectAsState()
    val isGridView by viewModel.isGridView.collectAsState()
    val hasStoragePermission by viewModel.hasStoragePermission.collectAsState()
    val currentLanguage by languageViewModel.currentLanguage.collectAsState()
    val lockType by com.apusapp.utils.AppLockManager.lockTypeFlow.collectAsState()

    var selectedTab by remember { mutableStateOf(NavTab.Home) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var lastBackPressTime by remember { mutableLongStateOf(0L) }

    BackHandler {
        val now = System.currentTimeMillis()
        if (now - lastBackPressTime <= 2000L) {
            (context as? android.app.Activity)?.finish()
        } else {
            lastBackPressTime = now
            Toast.makeText(
                context,
                languageViewModel.getString("press_back_again_exit"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // Dialog states for File Context Menu
    var fileToRename by remember { mutableStateOf<File?>(null) }
    var fileToDelete by remember { mutableStateOf<File?>(null) }
    var fileForDetails by remember { mutableStateOf<PdfFileItem?>(null) }
    var showSortDialog by remember { mutableStateOf(false) }

    var selectionBottomActive by remember { mutableStateOf(false) }
    var selectedFileItems by remember { mutableStateOf<List<PdfFileItem>>(emptyList()) }
    var selectionClearTrigger by remember { mutableIntStateOf(0) }
    var selectionSelectAllTrigger by remember { mutableIntStateOf(0) }
    var selectionBatchDeleteTrigger by remember { mutableIntStateOf(0) }
    var selectionBatchVaultTrigger by remember { mutableIntStateOf(0) }
    var selectionAllSelected by remember { mutableStateOf(false) }
    var showBottomSelectionMoreMenu by remember { mutableStateOf(false) }

    // Permission Launchers
    val manageStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.checkStoragePermissions(context)
        viewModel.loadAllFiles(context, forceRefresh = true)
    }

    // Observe StoragePermissionManager global state — DENIED nahi hai toh banner turant hatao
    val globalPermissionState by StoragePermissionManager.permissionStateFlow.collectAsState()
    LaunchedEffect(globalPermissionState) {
        val hasAccess = globalPermissionState != StoragePermissionState.DENIED
        viewModel.setStoragePermission(hasAccess)
        if (hasAccess) {
            viewModel.loadAllFiles(context, forceRefresh = true)
        }
    }

    val requestStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions.values.any { it }
        viewModel.setStoragePermission(granted)
        viewModel.loadAllFiles(context, forceRefresh = true)
    }

    fun requestPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                manageStorageLauncher.launch(intent)
            } catch (e: Exception) {
                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                manageStorageLauncher.launch(intent)
            }
        } else {
            requestStoragePermissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    // Reader, Merge, Compress, Scan, Sign, Protect, Unlock, ImageToPdf, PdfToImages, Rotate & Split Screen States
    var readerFile by remember { mutableStateOf<File?>(initialPdfFile) }
    var readerUri by remember { mutableStateOf<Uri?>(null) }
    val folderGroups by viewModel.folderGroups.collectAsState()
    val selectedFolderKey by viewModel.selectedFolderKey.collectAsState()
    val duplicateGroups by viewModel.duplicateGroups.collectAsState()
    var showFoldersDialog by remember { mutableStateOf(false) }
    var showDuplicatesDialog by remember { mutableStateOf(false) }
    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            val ok = viewModel.addSafFolder(context, treeUri)
            Toast.makeText(
                context,
                if (ok) "Folder added & scanning PDFs..." else "Could not access selected folder",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    LaunchedEffect(initialPdfFile) {
        if (initialPdfFile != null) {
            readerFile = initialPdfFile
        }
    }
    var isMergeScreenOpen by remember { mutableStateOf(false) }
    var mergeInitialFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var isCompressScreenOpen by remember { mutableStateOf(false) }
    var compressPdfFile by remember { mutableStateOf<File?>(null) }
    var isScanScreenOpen by remember { mutableStateOf(false) }
    var scanInitialImageUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var scanInitialExportFormat by remember { mutableStateOf(com.apusapp.data.model.ScanExportFormat.PDF) }
    var isProtectScreenOpen by remember { mutableStateOf(false) }
    var protectPdfFile by remember { mutableStateOf<File?>(null) }
    var isUnlockScreenOpen by remember { mutableStateOf(false) }
    var unlockPdfFile by remember { mutableStateOf<File?>(null) }
    var isImageToPdfScreenOpen by remember { mutableStateOf(false) }
    var imageToPdfUris by remember { mutableStateOf<List<Uri>?>(null) }
    var isPdfToImagesScreenOpen by remember { mutableStateOf(false) }
    var pdfToImagesFile by remember { mutableStateOf<File?>(null) }
    var isRotateScreenOpen by remember { mutableStateOf(false) }
    var rotatePdfFile by remember { mutableStateOf<File?>(null) }
    var isSplitScreenOpen by remember { mutableStateOf(false) }
    var splitPdfFile by remember { mutableStateOf<File?>(null) }
    var isDeletePagesScreenOpen by remember { mutableStateOf(false) }
    var deletePagesPdfFile by remember { mutableStateOf<File?>(null) }
    var isLanguageScreenOpen by remember { mutableStateOf(false) }
    var isSaveLocationScreenOpen by remember { mutableStateOf(false) }
    var isPrivacyPolicyScreenOpen by remember { mutableStateOf(false) }
    var isConvertScreenOpen by remember { mutableStateOf(false) }
    var convertDirection by remember { mutableStateOf(ConvertDirection.PDF_TO_WORD) }
    var convertInitialFile by remember { mutableStateOf<File?>(null) }
    var isAboutScreenOpen by remember { mutableStateOf(false) }
    var isAppLockVerifyScreenOpen by remember { mutableStateOf(false) }
    var isAppLockSettingsScreenOpen by remember { mutableStateOf(false) }
    var appLockAuthTarget by remember { mutableStateOf<String?>(null) }
    var isVaultScreenOpen by remember { mutableStateOf(false) }
    var isReorderScreenOpen by remember { mutableStateOf(false) }
    var reorderPdfFile by remember { mutableStateOf<File?>(null) }
    var isTrashScreenOpen by remember { mutableStateOf(false) }
    var processingTitle by remember { mutableStateOf<String?>(null) }
    var processingStatus by remember { mutableStateOf("") }
    var processingProgress by remember { mutableStateOf<Float?>(null) }
    var processingIcon by remember { mutableStateOf<ImageVector?>(null) }
    var extractedTextResult by remember { mutableStateOf<Pair<File, String>?>(null) }
    var showExtractedTextDialog by remember { mutableStateOf(false) }
    var showPdfToTextPicker by remember { mutableStateOf(false) }

    fun runPdfToTextFromUri(uri: Uri, fallbackBaseName: String? = null) {
        processingTitle = "Extracting Text (AI OCR)"
        processingStatus = "Reading document pages..."
        processingProgress = 0.1f
        processingIcon = Icons.Outlined.Description
        scope.launch(Dispatchers.IO) {
            val temp = File(context.cacheDir, "txt_in_${System.currentTimeMillis()}.pdf")
            try {
                var resolvedBaseName: String? = fallbackBaseName
                if (resolvedBaseName.isNullOrBlank()) {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (cursor.moveToFirst() && idx >= 0) {
                            resolvedBaseName = cursor.getString(idx)?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
                        }
                    }
                }
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    temp.outputStream().use { out -> inp.copyTo(out) }
                }
                val res = com.apusapp.data.PdfToTextService.extractAndSaveText(
                    context = context,
                    pdfFile = temp,
                    customBaseName = resolvedBaseName
                ) { prog, msg ->
                    scope.launch(Dispatchers.Main) {
                        processingProgress = prog
                        processingStatus = msg
                    }
                }
                withContext(Dispatchers.Main) {
                    processingTitle = null
                    res.fold(
                        onSuccess = { pair ->
                            extractedTextResult = pair
                            showExtractedTextDialog = true
                            viewModel.loadAllFiles(context, forceRefresh = true)
                        },
                        onFailure = { Toast.makeText(context, "Failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                    )
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    processingTitle = null
                    Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                try { temp.delete() } catch (_: Exception) {}
            }
        }
    }
    var fileToVault by remember { mutableStateOf<File?>(null) }
    var pendingVaultFiles by remember { mutableStateOf<List<File>?>(null) }
    var showVaultMandatoryPinDialog by remember { mutableStateOf(false) }

    if (readerFile != null) {
        val targetDocFile = readerFile!!
        val extLower = targetDocFile.extension.lowercase()
        val isWordFile = extLower == "doc" || extLower == "docx"
        val isExcelFile = extLower == "xls" || extLower == "xlsx" || extLower == "csv"
        val isPptFile = extLower == "ppt" || extLower == "pptx"
        BackHandler {
            readerFile = null
            readerUri = null
        }
        if (isPptFile) {
            PptViewerScreen(
                file = targetDocFile,
                sourceUri = readerUri,
                onBack = {
                    readerFile = null
                    readerUri = null
                },
                onOpenPdf = { pdf ->
                    viewModel.addToRecent(context, pdf)
                    viewModel.loadAllFiles(context, forceRefresh = true)
                    readerFile = pdf
                    readerUri = null
                },
                onLibraryUpdated = {
                    viewModel.loadAllFiles(context, forceRefresh = true)
                }
            )
            return
        }
        if (isExcelFile) {
            ExcelViewerScreen(
                file = targetDocFile,
                sourceUri = readerUri,
                onBack = {
                    readerFile = null
                    readerUri = null
                },
                onOpenPdf = { pdf ->
                    viewModel.addToRecent(context, pdf)
                    viewModel.loadAllFiles(context, forceRefresh = true)
                    readerFile = pdf
                    readerUri = null
                },
                onLibraryUpdated = {
                    viewModel.loadAllFiles(context, forceRefresh = true)
                }
            )
            return
        }
        if (isWordFile) {
            WordViewerScreen(
                file = targetDocFile,
                sourceUri = readerUri,
                onBack = {
                    readerFile = null
                    readerUri = null
                },
                onOpenPdf = { pdf ->
                    viewModel.addToRecent(context, pdf)
                    viewModel.loadAllFiles(context, forceRefresh = true)
                    readerFile = pdf
                    readerUri = null
                },
                onLibraryUpdated = {
                    viewModel.loadAllFiles(context, forceRefresh = true)
                }
            )
            return
        }
        PdfReaderScreen(
            file = readerFile!!,
            sourceUri = readerUri,
            onOpenPageTools = { tool, targetFile ->
                readerFile = null
                readerUri = null
                when (tool) {
                    "reorder" -> {
                        reorderPdfFile = targetFile
                        isReorderScreenOpen = true
                    }
                    "split" -> {
                        splitPdfFile = targetFile
                        isSplitScreenOpen = true
                    }
                    "merge" -> {
                        mergeInitialFiles = listOf(targetFile)
                        isMergeScreenOpen = true
                    }
                    "rotate" -> {
                        rotatePdfFile = targetFile
                        isRotateScreenOpen = true
                    }
                    "delete" -> {
                        deletePagesPdfFile = targetFile
                        isDeletePagesScreenOpen = true
                    }
                    "compress" -> {
                        compressPdfFile = targetFile
                        isCompressScreenOpen = true
                    }
                    "protect" -> {
                        protectPdfFile = targetFile
                        isProtectScreenOpen = true
                    }
                    "unlock" -> {
                        unlockPdfFile = targetFile
                        isUnlockScreenOpen = true
                    }
                }
            }
        ) {
            readerFile = null
            readerUri = null
        }
        return
    }

    if (isMergeScreenOpen) {
        BackHandler {
            isMergeScreenOpen = false
            mergeInitialFiles = emptyList()
        }
        MergePdfScreen(
            initialFiles = mergeInitialFiles,
            onNavigateBack = {
                isMergeScreenOpen = false
                mergeInitialFiles = emptyList()
            },
            onOpenMergedPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isMergeScreenOpen = false
                mergeInitialFiles = emptyList()
                readerFile = file
            },
        )
        return
    }

    if (isCompressScreenOpen) {
        BackHandler {
            isCompressScreenOpen = false
            compressPdfFile = null
        }
        CompressPdfScreen(
            initialPdfFile = compressPdfFile,
            onNavigateBack = {
                isCompressScreenOpen = false
                compressPdfFile = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isCompressScreenOpen = false
                compressPdfFile = null
                readerFile = file
            },
        )
        return
    }

    if (isScanScreenOpen) {
        BackHandler {
            isScanScreenOpen = false
            scanInitialImageUris = emptyList()
            scanInitialExportFormat = com.apusapp.data.model.ScanExportFormat.PDF
        }
        ScanPdfScreen(
            initialImageUris = scanInitialImageUris,
            initialExportFormat = scanInitialExportFormat,
            onNavigateBack = {
                isScanScreenOpen = false
                scanInitialImageUris = emptyList()
                scanInitialExportFormat = com.apusapp.data.model.ScanExportFormat.PDF
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isScanScreenOpen = false
                scanInitialImageUris = emptyList()
                scanInitialExportFormat = com.apusapp.data.model.ScanExportFormat.PDF
                readerFile = file
            },
        )
        return
    }

    if (isProtectScreenOpen) {
        BackHandler {
            isProtectScreenOpen = false
            protectPdfFile = null
        }
        ProtectPdfScreen(
            initialPdfFile = protectPdfFile,
            onNavigateBack = {
                isProtectScreenOpen = false
                protectPdfFile = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isProtectScreenOpen = false
                protectPdfFile = null
                readerFile = file
            },
        )
        return
    }

    if (isUnlockScreenOpen) {
        BackHandler {
            isUnlockScreenOpen = false
            unlockPdfFile = null
        }
        UnlockPdfScreen(
            initialPdfFile = unlockPdfFile,
            onNavigateBack = {
                isUnlockScreenOpen = false
                unlockPdfFile = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isUnlockScreenOpen = false
                unlockPdfFile = null
                readerFile = file
            },
        )
        return
    }

    if (isImageToPdfScreenOpen) {
        BackHandler {
            isImageToPdfScreenOpen = false
            imageToPdfUris = null
        }
        ImageToPdfScreen(
            initialUris = imageToPdfUris,
            onNavigateBack = {
                isImageToPdfScreenOpen = false
                imageToPdfUris = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isImageToPdfScreenOpen = false
                imageToPdfUris = null
                readerFile = file
            },
        )
        return
    }

    if (isPdfToImagesScreenOpen) {
        BackHandler {
            isPdfToImagesScreenOpen = false
            pdfToImagesFile = null
        }
        PdfToImagesScreen(
            initialPdfFile = pdfToImagesFile,
            onNavigateBack = {
                isPdfToImagesScreenOpen = false
                pdfToImagesFile = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isPdfToImagesScreenOpen = false
                pdfToImagesFile = null
                readerFile = file
            },
        )
        return
    }

    if (isConvertScreenOpen) {
        BackHandler {
            isConvertScreenOpen = false
            convertInitialFile = null
        }
        DocumentConvertScreen(
            initialDirection = convertDirection,
            initialFile = convertInitialFile,
            onNavigateBack = {
                isConvertScreenOpen = false
                convertInitialFile = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context, forceRefresh = true)
                isConvertScreenOpen = false
                convertInitialFile = null
                readerFile = file
            },
            onOpenWord = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context, forceRefresh = true)
                isConvertScreenOpen = false
                convertInitialFile = null
                readerFile = file
            },
            onOpenExcel = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context, forceRefresh = true)
                isConvertScreenOpen = false
                convertInitialFile = null
                readerFile = file
            },
            onOpenPpt = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context, forceRefresh = true)
                isConvertScreenOpen = false
                convertInitialFile = null
                readerFile = file
            },
            onLibraryUpdated = {
                viewModel.loadAllFiles(context, forceRefresh = true)
            }
        )
        return
    }

    if (isRotateScreenOpen) {
        BackHandler {
            isRotateScreenOpen = false
            rotatePdfFile = null
        }
        RotatePdfScreen(
            initialPdfFile = rotatePdfFile,
            onNavigateBack = {
                isRotateScreenOpen = false
                rotatePdfFile = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isRotateScreenOpen = false
                rotatePdfFile = null
                readerFile = file
            },
        )
        return
    }

    if (isSplitScreenOpen) {
        BackHandler {
            isSplitScreenOpen = false
            splitPdfFile = null
        }
        SplitPdfScreen(
            initialPdfFile = splitPdfFile,
            onNavigateBack = {
                isSplitScreenOpen = false
                splitPdfFile = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isSplitScreenOpen = false
                splitPdfFile = null
                readerFile = file
            },
        )
        return
    }

    if (isDeletePagesScreenOpen) {
        BackHandler {
            isDeletePagesScreenOpen = false
            deletePagesPdfFile = null
        }
        DeletePagesScreen(
            initialPdfFile = deletePagesPdfFile,
            onNavigateBack = {
                isDeletePagesScreenOpen = false
                deletePagesPdfFile = null
            },
            onOpenPdf = { file ->
                viewModel.addToRecent(context, file)
                viewModel.loadAllFiles(context)
                isDeletePagesScreenOpen = false
                deletePagesPdfFile = null
                readerFile = file
            },
        )
        return
    }

    if (isVaultScreenOpen) {
        BackHandler {
            com.apusapp.utils.VaultManager.clearVaultCache(context)
            isVaultScreenOpen = false
            viewModel.loadAllFiles(context, forceRefresh = true)
        }
        VaultScreen(
            onBack = {
                com.apusapp.utils.VaultManager.clearVaultCache(context)
                isVaultScreenOpen = false
                viewModel.loadAllFiles(context, forceRefresh = true)
            },
            onOpenPdf = { file ->
                readerFile = file
                isVaultScreenOpen = false
                viewModel.loadAllFiles(context, forceRefresh = true)
            },
            languageViewModel = languageViewModel,
            onSetupLock = {
                isAppLockSettingsScreenOpen = true
            }
        )
        return
    }

    if (isReorderScreenOpen) {
        BackHandler {
            isReorderScreenOpen = false
            reorderPdfFile = null
        }
        ReorderPagesScreen(
            initialPdfFile = reorderPdfFile,
            onNavigateBack = {
                isReorderScreenOpen = false
                reorderPdfFile = null
                viewModel.loadAllFiles(context, forceRefresh = true)
            },
            onOpenPdf = { file ->
                readerFile = file
                isReorderScreenOpen = false
                reorderPdfFile = null
            }
        )
        return
    }

    if (isTrashScreenOpen) {
        BackHandler { isTrashScreenOpen = false }
        TrashScreen(
            onNavigateBack = {
                isTrashScreenOpen = false
                viewModel.loadAllFiles(context, forceRefresh = true)
            },
            onFileRestored = {
                viewModel.loadAllFiles(context, forceRefresh = true)
            }
        )
        return
    }

    if (isLanguageScreenOpen) {
        BackHandler { isLanguageScreenOpen = false }
        LanguageSelectionScreen(
            currentLanguage = currentLanguage,
            onLanguageSelected = { newLang ->
                languageViewModel.setLanguage(newLang)
            },
            onNavigateBack = { isLanguageScreenOpen = false }
        )
        return
    }

    if (isSaveLocationScreenOpen) {
        BackHandler { isSaveLocationScreenOpen = false }
        val currentSaveLoc by com.apusapp.utils.StorageLocationManager.currentLocationFlow.collectAsState()
        com.apusapp.ui.components.SaveLocationSelectionScreen(
            currentLocation = currentSaveLoc,
            languageViewModel = languageViewModel,
            onLocationSelected = { isSaveLocationScreenOpen = false },
            onNavigateBack = { isSaveLocationScreenOpen = false }
        )
        return
    }

    if (isPrivacyPolicyScreenOpen) {
        BackHandler { isPrivacyPolicyScreenOpen = false }
        PrivacyPolicyScreen(
            onBack = { isPrivacyPolicyScreenOpen = false }
        )
        return
    }

    if (isAboutScreenOpen) {
        BackHandler { isAboutScreenOpen = false }
        AboutAppScreen(
            languageViewModel = languageViewModel,
            onBack = { isAboutScreenOpen = false }
        )
        return
    }

    if (isAppLockVerifyScreenOpen) {
        BackHandler { isAppLockVerifyScreenOpen = false }
        val isPrepTarget = appLockAuthTarget in listOf("restore_vault", "prep_uninstall", "prep_clear_data")
        val customSecurityTitle = if (isPrepTarget) {
            if (lockType == com.apusapp.utils.AppLockType.PATTERN) {
                "Draw pattern to Restore Vault & Proceed"
            } else {
                "Confirm Passcode to Restore Vault & Proceed"
            }
        } else null
        val customSecuritySubtitle = if (isPrepTarget) {
            "Restores all vault files to original folders & clears Recycle Bin"
        } else null

        AppLockScreen(
            languageViewModel = languageViewModel,
            customTitle = customSecurityTitle,
            customSubtitle = customSecuritySubtitle,
            onUnlocked = {
                val currentTarget = appLockAuthTarget
                isAppLockVerifyScreenOpen = false
                appLockAuthTarget = null
                when (currentTarget) {
                    "vault" -> isVaultScreenOpen = true
                    "restore_vault" -> {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            val count = com.apusapp.utils.VaultManager.restoreAllVaultFilesToOriginalPaths(context)
                            com.apusapp.utils.TrashManager.emptyTrash(context)
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                android.widget.Toast.makeText(context, "Successfully restored $count file(s) to original folders & cleared Recycle Bin", android.widget.Toast.LENGTH_LONG).show()
                                viewModel.loadAllFiles(context, forceRefresh = true)
                            }
                        }
                    }
                    else -> isAppLockSettingsScreenOpen = true
                }
            },
            onDismiss = {
                isAppLockVerifyScreenOpen = false
                appLockAuthTarget = null
            }
        )
        return
    }

    if (isAppLockSettingsScreenOpen) {
        BackHandler { isAppLockSettingsScreenOpen = false }
        com.apusapp.ui.components.AppLockSelectionDialog(
            currentType = lockType,
            languageViewModel = languageViewModel,
            onLockTypeChanged = { },
            onDismiss = { isAppLockSettingsScreenOpen = false }
        )
        return
    }

    // Root Back Handling for Main Screen
    var backPressedTime by remember { mutableLongStateOf(0L) }
    val rootFocusManager = LocalFocusManager.current
    BackHandler {
        if (isSearchActive) {
            rootFocusManager.clearFocus()
            isSearchActive = false
            searchQuery = ""
            viewModel.setSearchQuery("")
        } else if (searchQuery.isNotEmpty()) {
            rootFocusManager.clearFocus()
            searchQuery = ""
            viewModel.setSearchQuery("")
        } else if (selectedTab != NavTab.Home) {
            rootFocusManager.clearFocus()
            selectedTab = NavTab.Home
            selectionClearTrigger++
            viewModel.setHomeSubSection(HomeSubSection.RECENT)
            viewModel.loadRecentFiles(context)
        } else {
            val now = System.currentTimeMillis()
            if (now - backPressedTime < 2000) {
                (context as? android.app.Activity)?.finish()
            } else {
                backPressedTime = now
                Toast.makeText(
                    context,
                    languageViewModel.getString("press_back_again_exit"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // Load files
    LaunchedEffect(Unit) {
        viewModel.loadAllFiles(context)
    }

    // Search Debounce
    LaunchedEffect(searchQuery) {
        if (isSearchActive) {
            if (searchQuery.length >= 2) {
                delay(300.milliseconds)
                viewModel.searchDocuments(context, searchQuery)
            } else if (searchQuery.isEmpty()) {
                viewModel.searchDocuments(context, "")
            }
        }
    }

    // PDF Operation Launchers

    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val scanningResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val scannedPageUris = scanningResult?.pages?.mapNotNull { it.imageUri }.orEmpty()
            if (scannedPageUris.isNotEmpty()) {
                scanInitialImageUris = scannedPageUris
                isScanScreenOpen = true
            } else {
                scanningResult?.pdf?.let { pdf ->
                    val fileName = com.apusapp.utils.FileNamingManager.generateFileName("Scan")
                    val file = context.cacheDir.resolve(fileName)
                    context.contentResolver.openInputStream(pdf.uri)?.use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                    val savedFile = com.apusapp.utils.StorageLocationManager.savePdfToStorage(context, file, fileName)
                    viewModel.addToRecent(context, savedFile)
                    readerFile = savedFile
                }
            }
        }
    }

    var selectedPdfUri by remember { mutableStateOf<Uri?>(null) }
    var showRotateDialog by remember { mutableStateOf(false) }
    var showProtectDialog by remember { mutableStateOf(false) }
    var showUnlockDialog by remember { mutableStateOf(false) }
    var showWatermarkDialog by remember { mutableStateOf(false) }
    var showGrayscaleDialog by remember { mutableStateOf(false) }
    var showTextToPdfDialog by remember { mutableStateOf(false) }
    var showPageIndicesDialog by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }

    val genericPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            selectedPdfUri = it
        }
    }

    var currentAction by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedPdfUri) {
        selectedPdfUri?.let { uri ->
            when (currentAction) {
                "rotate" -> showRotateDialog = true
                "protect" -> {
                    scope.launch(Dispatchers.IO) {
                        val temp = File(context.cacheDir, "protect_pick_${System.currentTimeMillis()}.pdf")
                        val copied = runCatching {
                            context.contentResolver.openInputStream(uri)?.use { inp ->
                                temp.outputStream().use { out -> inp.copyTo(out) }
                            }
                            temp.exists() && temp.length() > 0L
                        }.getOrDefault(false)
                        withContext(Dispatchers.Main) {
                            if (copied) {
                                selectedPdfUri = null
                                protectPdfFile = temp
                                isProtectScreenOpen = true
                            } else {
                                showProtectDialog = true
                            }
                        }
                    }
                }
                "unlock" -> showUnlockDialog = true
                "watermark" -> showWatermarkDialog = true
                "grayscale" -> showGrayscaleDialog = true
                "compress" -> showCompressDialog = true
                "pdf_to_images" -> {
                    viewModel.pdfToImages(uri)
                    selectedPdfUri = null
                }
                "number_pages" -> {
                    processingTitle = "Adding Page Numbers"
                    processingStatus = "Stamping page numbers on document..."
                    processingProgress = null
                    processingIcon = Icons.Outlined.FormatListNumbered
                    scope.launch(Dispatchers.IO) {
                        try {
                            val temp = File(context.cacheDir, "num_in_${System.currentTimeMillis()}.pdf")
                            context.contentResolver.openInputStream(uri)?.use { inp ->
                                temp.outputStream().use { out -> inp.copyTo(out) }
                            }
                            val res = com.apusapp.utils.PdfHelper.addPageNumbersToPdf(context, temp)
                            temp.delete()
                            withContext(Dispatchers.Main) {
                                processingTitle = null
                                res.fold(
                                    onSuccess = {
                                        Toast.makeText(context, "Page numbers added: ${it.name}", Toast.LENGTH_SHORT).show()
                                        viewModel.loadAllFiles(context, forceRefresh = true)
                                    },
                                    onFailure = { Toast.makeText(context, "Failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                                )
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                processingTitle = null
                                Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    selectedPdfUri = null
                }
                "pdf_to_text" -> {
                    runPdfToTextFromUri(uri)
                    selectedPdfUri = null
                }
                "print" -> {
                    val printManager = context.getSystemService(Context.PRINT_SERVICE) as? android.print.PrintManager
                    if (printManager != null) {
                        try {
                            val printAdapter = object : android.print.PrintDocumentAdapter() {
                                override fun onLayout(
                                    oldAttributes: android.print.PrintAttributes?,
                                    newAttributes: android.print.PrintAttributes?,
                                    cancellationSignal: android.os.CancellationSignal?,
                                    callback: LayoutResultCallback?,
                                    extras: android.os.Bundle?
                                ) {
                                    if (cancellationSignal?.isCanceled == true) {
                                        callback?.onLayoutCancelled()
                                        return
                                    }
                                    val info = android.print.PrintDocumentInfo.Builder("Apus_Document.pdf")
                                        .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                                        .build()
                                    callback?.onLayoutFinished(info, true)
                                }

                                override fun onWrite(
                                    pages: Array<out android.print.PageRange>?,
                                    destination: android.os.ParcelFileDescriptor?,
                                    cancellationSignal: android.os.CancellationSignal?,
                                    callback: WriteResultCallback?
                                ) {
                                    try {
                                        context.contentResolver.openInputStream(uri)?.use { input ->
                                            java.io.FileOutputStream(destination?.fileDescriptor).use { output ->
                                                input.copyTo(output)
                                            }
                                        }
                                        callback?.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES))
                                    } catch (e: Exception) {
                                        callback?.onWriteFailed(e.message)
                                    }
                                }
                            }
                            printManager.print("Apus PDF Document", printAdapter, null)
                        } catch (e: Exception) {
                            Toast.makeText(context, "Print error: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    selectedPdfUri = null
                }
                "delete_pages", "extract_pages", "reorder_pages" -> {
                    val actionSnap = currentAction
                    scope.launch(Dispatchers.IO) {
                        val temp = File(context.cacheDir, "tool_pick_${System.currentTimeMillis()}.pdf")
                        val copied = runCatching {
                            context.contentResolver.openInputStream(uri)?.use { inp ->
                                temp.outputStream().use { out -> inp.copyTo(out) }
                            }
                            temp.exists() && temp.length() > 0L
                        }.getOrDefault(false)
                        withContext(Dispatchers.Main) {
                            selectedPdfUri = null
                            if (copied) {
                                when (actionSnap) {
                                    "delete_pages" -> {
                                        deletePagesPdfFile = temp
                                        isDeletePagesScreenOpen = true
                                    }
                                    "extract_pages" -> {
                                        splitPdfFile = temp
                                        isSplitScreenOpen = true
                                    }
                                    "reorder_pages" -> {
                                        reorderPdfFile = temp
                                        isReorderScreenOpen = true
                                    }
                                }
                            } else {
                                showPageIndicesDialog = true
                            }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(uiState) {
        if (uiState is PdfUiState.Success) {
            com.apusapp.utils.HapticManager.success()
            val successState = uiState as PdfUiState.Success
            val file = File(successState.filePath)
            viewModel.addToRecent(context, file)
            readerFile = file
            viewModel.loadAllFiles(context)
        } else if (uiState is PdfUiState.Error) {
            com.apusapp.utils.HapticManager.error()
        }
    }

    fun startScanning() {
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setGalleryImportAllowed(true)
            .build()

        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(context as android.app.Activity)
            .addOnSuccessListener { intentSender ->
                scannerLauncher.launch(
                    androidx.activity.result.IntentSenderRequest.Builder(intentSender).build()
                )
            }
            .addOnFailureListener {
                Toast.makeText(context, "Scanner unavailable: ${it.message}", Toast.LENGTH_SHORT).show()
            }
    }

    val coralContainer = MaterialTheme.colorScheme.primaryContainer
    val coralPrimary = MaterialTheme.colorScheme.primary

    val allTools = remember(coralContainer, coralPrimary, currentLanguage) {
        listOf(
            UtilityToolItem(
                id = "merge_pdf",
                title = languageViewModel.getString("tool_merge"),
                description = languageViewModel.getString("tool_merge_desc"),
                icon = Icons.AutoMirrored.Outlined.CallMerge,
                onClick = { isMergeScreenOpen = true },
            ),
            UtilityToolItem(
                id = "compress_pdf",
                title = languageViewModel.getString("tool_compress"),
                description = languageViewModel.getString("tool_compress_desc"),
                icon = Icons.Outlined.Compress,
                onClick = { isCompressScreenOpen = true },
            ),
            UtilityToolItem(
                id = "scan_pdf",
                title = languageViewModel.getString("tool_scan"),
                description = languageViewModel.getString("tool_scan_desc"),
                icon = com.apusapp.ui.components.ApusIcons.DocumentScanner,
                onClick = { isScanScreenOpen = true },
            ),
            UtilityToolItem(
                id = "rotate_pdf",
                title = languageViewModel.getString("tool_rotate"),
                description = languageViewModel.getString("tool_rotate_desc"),
                icon = Icons.AutoMirrored.Outlined.RotateRight,
                onClick = {
                    rotatePdfFile = null
                    isRotateScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "split_pdf",
                title = languageViewModel.getString("tool_split"),
                description = languageViewModel.getString("tool_split_desc"),
                icon = Icons.AutoMirrored.Outlined.CallSplit,
                onClick = {
                    splitPdfFile = null
                    isSplitScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "delete_pages",
                title = languageViewModel.getString("tool_delete_pages"),
                description = languageViewModel.getString("tool_delete_pages_desc"),
                icon = Icons.Outlined.DeleteSweep,
                onClick = {
                    deletePagesPdfFile = null
                    isDeletePagesScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "protect_pdf",
                title = languageViewModel.getString("tool_protect"),
                description = languageViewModel.getString("tool_protect_desc"),
                icon = Icons.Outlined.Lock,
                onClick = {
                    protectPdfFile = null
                    isProtectScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "unlock_pdf",
                title = languageViewModel.getString("tool_unlock"),
                description = languageViewModel.getString("tool_unlock_desc"),
                icon = com.apusapp.ui.components.ApusIcons.LockOpen,
                onClick = {
                    unlockPdfFile = null
                    isUnlockScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "image_to_pdf",
                title = languageViewModel.getString("tool_image_to_pdf"),
                description = languageViewModel.getString("tool_image_to_pdf_desc"),
                icon = Icons.Outlined.Collections,
                onClick = {
                    imageToPdfUris = null
                    isImageToPdfScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "pdf_to_images",
                title = languageViewModel.getString("tool_pdf_to_images"),
                description = languageViewModel.getString("tool_pdf_to_images_desc"),
                icon = Icons.Outlined.Image,
                onClick = {
                    pdfToImagesFile = null
                    isPdfToImagesScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "pdf_to_word",
                title = languageViewModel.getString("tool_pdf_to_word"),
                description = languageViewModel.getString("tool_pdf_to_word_desc"),
                icon = Icons.AutoMirrored.Outlined.Article,
                onClick = {
                    convertDirection = ConvertDirection.PDF_TO_WORD
                    convertInitialFile = null
                    isConvertScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "word_to_pdf",
                title = languageViewModel.getString("tool_word_to_pdf"),
                description = languageViewModel.getString("tool_word_to_pdf_desc"),
                icon = Icons.Outlined.TextSnippet,
                onClick = {
                    convertDirection = ConvertDirection.WORD_TO_PDF
                    convertInitialFile = null
                    isConvertScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "excel_to_pdf",
                title = languageViewModel.getString("tool_excel_to_pdf"),
                description = languageViewModel.getString("tool_excel_to_pdf_desc"),
                icon = Icons.Outlined.TableChart,
                onClick = {
                    convertDirection = ConvertDirection.EXCEL_TO_PDF
                    convertInitialFile = null
                    isConvertScreenOpen = true
                },
            ),
            UtilityToolItem(
                id = "ppt_to_pdf",
                title = languageViewModel.getString("tool_ppt_to_pdf"),
                description = languageViewModel.getString("tool_ppt_to_pdf_desc"),
                icon = Icons.Outlined.Slideshow,
                onClick = {
                    convertDirection = ConvertDirection.PPT_TO_PDF
                    convertInitialFile = null
                    isConvertScreenOpen = true
                },
            ),
        )
    }

    val handleSendToTool: (String, File) -> Unit = { toolId, file ->
        when (toolId) {
            "compress" -> {
                compressPdfFile = file
                isCompressScreenOpen = true
            }
            "protect" -> {
                protectPdfFile = file
                isProtectScreenOpen = true
            }
            "unlock" -> {
                unlockPdfFile = file
                isUnlockScreenOpen = true
            }
            "rotate" -> {
                rotatePdfFile = file
                isRotateScreenOpen = true
            }
            "split" -> {
                splitPdfFile = file
                isSplitScreenOpen = true
            }
            "delete_pages" -> {
                deletePagesPdfFile = file
                isDeletePagesScreenOpen = true
            }
            "pdf_to_images" -> {
                pdfToImagesFile = file
                isPdfToImagesScreenOpen = true
            }
            "vault" -> {
                fileToVault = file
            }
            "watermark" -> {
                currentAction = "watermark"
                selectedPdfUri = Uri.fromFile(file)
            }
            "number_pages" -> {
                scope.launch(Dispatchers.IO) {
                    val res = com.apusapp.utils.PdfHelper.addPageNumbersToPdf(context, file)
                    withContext(Dispatchers.Main) {
                        res.fold(
                            onSuccess = {
                                Toast.makeText(context, "Page numbers added: ${it.name}", Toast.LENGTH_SHORT).show()
                                viewModel.loadAllFiles(context, forceRefresh = true)
                            },
                            onFailure = { Toast.makeText(context, "Failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                        )
                    }
                }
            }
            "print" -> {
                printPdf(context, file)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButtonPosition = FabPosition.End,
        floatingActionButton = {
            if (selectedTab == NavTab.Home) {
                FloatingActionButton(
                    onClick = {
                        com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.MEDIUM)
                        isScanScreenOpen = true
                    },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = 6.dp,
                        pressedElevation = 10.dp
                    ),
                    modifier = Modifier.size(56.dp)
                ) {
                    Icon(
                        imageVector = com.apusapp.ui.components.ApusIcons.DocumentScanner,
                        contentDescription = "Scan PDF",
                        modifier = Modifier.size(26.dp),
                        tint = Color.White
                    )
                }
            }
        },
        bottomBar = {
            val showSelectionBar = selectionBottomActive &&
                (selectedTab == NavTab.Home || selectedTab == NavTab.AllFiles)
            LaunchedEffect(showSelectionBar) {
                if (!showSelectionBar) {
                    showBottomSelectionMoreMenu = false
                }
            }
            AnimatedContent(
                targetState = showSelectionBar,
                transitionSpec = {
                    (slideInVertically(animationSpec = tween(220)) { it } + fadeIn(animationSpec = tween(180)))
                        .togetherWith(slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(animationSpec = tween(140)))
                },
                label = "BottomBarSelectionTransition"
            ) { inSelectionBar ->
                if (inSelectionBar) {
                    val singleItem = selectedFileItems.singleOrNull()
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 8.dp
                    ) {
                        Column {
                            HorizontalDivider(
                                thickness = 0.7.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SelectionBottomBarAction(
                                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                                    label = "Open",
                                    enabled = singleItem != null,
                                    onClick = {
                                        singleItem?.let {
                                            val f = File(it.path)
                                            viewModel.addToRecent(context, f)
                                            readerUri = it.uri
                                            readerFile = f
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                SelectionBottomBarAction(
                                    icon = Icons.Outlined.Share,
                                    label = "Share",
                                    enabled = selectedFileItems.isNotEmpty(),
                                    onClick = {
                                        val files = selectedFileItems.map { File(it.path) }
                                        if (files.size == 1) {
                                            sharePdfFile(context, files.first().path)
                                        } else {
                                            shareMultipleFiles(context, files)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                SelectionBottomBarAction(
                                    icon = Icons.Outlined.DriveFileRenameOutline,
                                    label = "Rename",
                                    enabled = singleItem != null,
                                    onClick = {
                                        singleItem?.let {
                                            fileToRename = File(it.path)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                SelectionBottomBarAction(
                                    icon = com.apusapp.ui.components.ApusIcons.Delete,
                                    label = "Delete",
                                    enabled = selectedFileItems.isNotEmpty(),
                                    onClick = {
                                        if (singleItem != null) {
                                            fileToDelete = File(singleItem.path)
                                        } else {
                                            selectionBatchDeleteTrigger++
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    SelectionBottomBarAction(
                                        icon = Icons.Default.MoreVert,
                                        label = "More",
                                        enabled = true,
                                        onClick = { showBottomSelectionMoreMenu = !showBottomSelectionMoreMenu },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (singleItem != null) {
                                        PdfFileContextMenu(
                                            expanded = showBottomSelectionMoreMenu,
                                            file = singleItem,
                                            onDismiss = { showBottomSelectionMoreMenu = false },
                                            onOpen = {
                                                val f = File(singleItem.path)
                                                viewModel.addToRecent(context, f)
                                                readerUri = singleItem.uri
                                                readerFile = f
                                            },
                                            onSaveAs = {
                                                val f = File(singleItem.path)
                                                fileToSaveAs = f
                                                mainSaveAsLauncher.launch(f.name)
                                            },
                                            onShare = {
                                                sharePdfFile(context, singleItem.path)
                                            },
                                            onRename = {
                                                fileToRename = File(singleItem.path)
                                            },
                                            onDelete = {
                                                fileToDelete = File(singleItem.path)
                                            },
                                            onShowDetails = {
                                                fileForDetails = singleItem
                                            },
                                            onSendToTool = { toolId ->
                                                handleSendToTool(toolId, File(singleItem.path))
                                            },
                                            onRemoveFromRecent = if (selectedTab == NavTab.Home) {
                                                {
                                                    viewModel.removeFromRecent(context, File(singleItem.path))
                                                    selectionClearTrigger++
                                                }
                                            } else null,
                                            removeFromRecentLabel = languageViewModel.getString("remove_from_recent"),
                                            flattenMoreTools = true
                                        )
                                    } else {
                                        DropdownMenu(
                                            expanded = showBottomSelectionMoreMenu,
                                            onDismissRequest = { showBottomSelectionMoreMenu = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(if (selectionAllSelected) "Unselect All" else "Select All") },
                                                leadingIcon = { Icon(Icons.Outlined.DoneAll, null) },
                                                onClick = {
                                                    showBottomSelectionMoreMenu = false
                                                    selectionSelectAllTrigger++
                                                }
                                            )
                                            if (selectedFileItems.isNotEmpty()) {
                                                DropdownMenuItem(
                                                    text = { Text("Move to Private Vault") },
                                                    leadingIcon = { Icon(com.apusapp.ui.components.ApusIcons.PrivateVault, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showBottomSelectionMoreMenu = false
                                                        selectionBatchVaultTrigger++
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column {
                        HorizontalDivider(
                            thickness = 0.7.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                        ) {
                            NavTab.entries.forEach { tab ->
                                val tabLabel = when (tab) {
                                    NavTab.Home -> languageViewModel.getString("tab_home")
                                    NavTab.AllFiles -> languageViewModel.getString("tab_all_files").ifEmpty { languageViewModel.getString("subsection_all_files") }
                                    NavTab.Tools -> languageViewModel.getString("tab_tools")
                                    NavTab.Settings -> languageViewModel.getString("tab_settings")
                                }
                                NavigationBarItem(
                                    icon = { Icon(tab.icon, contentDescription = tabLabel) },
                                    label = { Text(tabLabel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    selected = selectedTab == tab,
                                    onClick = {
                                        com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                                        rootFocusManager.clearFocus()
                                        selectedTab = tab
                                        selectionClearTrigger++
                                        if (tab == NavTab.Home) {
                                            viewModel.setHomeSubSection(HomeSubSection.RECENT)
                                            viewModel.loadRecentFiles(context)
                                        } else if (tab == NavTab.AllFiles) {
                                            viewModel.setHomeSubSection(HomeSubSection.ALL_FILES)
                                        }
                                        isSearchActive = false
                                        searchQuery = ""
                                        viewModel.setSearchQuery("")
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState !is PdfUiState.Idle) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    StatusCards(
                        uiState = uiState,
                        onDismiss = { viewModel.resetState() },
                        context = context,
                        onOpen = {
                            viewModel.addToRecent(context, it)
                            readerFile = it
                        },
                    )
                }
            }

            if (isSearchActive && searchQuery.isNotEmpty()) {
                SearchResultsContent(
                    results = searchResults,
                    context = context,
                    onOpen = {
                        viewModel.addToRecent(context, it)
                        readerFile = it
                    },
                    onShare = { sharePdfFile(context, it.path) },
                    onSaveAs = { file ->
                        fileToSaveAs = file
                        mainSaveAsLauncher.launch(file.name)
                    },
                    onRename = { fileToRename = it },
                    onDelete = { fileToDelete = it },
                    onShowDetails = { fileForDetails = it },
                    onSendToTool = { toolId, file ->
                        when (toolId) {
                            "compress" -> { compressPdfFile = file; isCompressScreenOpen = true }
                            "protect" -> { protectPdfFile = file; isProtectScreenOpen = true }
                            "unlock" -> { unlockPdfFile = file; isUnlockScreenOpen = true }
                            "rotate" -> { rotatePdfFile = file; isRotateScreenOpen = true }
                            "split" -> { splitPdfFile = file; isSplitScreenOpen = true }
                            "delete_pages" -> { deletePagesPdfFile = file; isDeletePagesScreenOpen = true }
                            "pdf_to_images" -> { pdfToImagesFile = file; isPdfToImagesScreenOpen = true }
                            "vault" -> { fileToVault = file }
                            "watermark" -> {
                                currentAction = "watermark"
                                selectedPdfUri = Uri.fromFile(file)
                            }
                            "number_pages" -> {
                                scope.launch(Dispatchers.IO) {
                                    val res = com.apusapp.utils.PdfHelper.addPageNumbersToPdf(context, file)
                                    withContext(Dispatchers.Main) {
                                        res.fold(
                                            onSuccess = {
                                                Toast.makeText(context, "Page numbers added: ${it.name}", Toast.LENGTH_SHORT).show()
                                                viewModel.loadAllFiles(context, forceRefresh = true)
                                            },
                                            onFailure = { Toast.makeText(context, "Failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                                        )
                                    }
                                }
                            }
                            "print" -> {
                                printPdf(context, file)
                            }
                        }
                    }
                )
            } else {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        fadeIn(animationSpec = androidx.compose.animation.core.tween(100)) togetherWith
                            fadeOut(animationSpec = androidx.compose.animation.core.tween(80))
                    },
                    label = "TabTransition"
                ) { tab ->
                    when (tab) {
                        NavTab.Home, NavTab.AllFiles -> HomeDashboardContent(
                            displayFiles = displayFiles,
                            isScanning = isScanning,
                            isRecentLoading = isRecentLoading,
                            homeSubSection = if (tab == NavTab.AllFiles) HomeSubSection.ALL_FILES else HomeSubSection.RECENT,
                            activeFilter = activeFilter,
                            sortOption = if (tab == NavTab.Home) recentSortOption else sortOption,
                            isGridView = isGridView,
                            hasStoragePermission = hasStoragePermission,
                            searchQuery = searchQuery,
                            context = context,
                            languageViewModel = languageViewModel,
                            onSearchChange = {
                                searchQuery = it
                                viewModel.setSearchQuery(it)
                            },
                            onSubSectionSelected = { viewModel.setHomeSubSection(it) },
                            onFilterSelected = { viewModel.setFilter(it) },
                            onSortClick = { showSortDialog = true },
                            onSortSelected = { viewModel.setSortOption(it) },
                            onToggleViewMode = { viewModel.toggleViewMode() },
                            onRefresh = {
                                if (tab == NavTab.Home) {
                                    viewModel.loadRecentFiles(context)
                                    viewModel.loadAllFiles(context, forceRefresh = true, showScanningIndicator = false)
                                } else {
                                    viewModel.loadAllFiles(context, forceRefresh = true)
                                }
                            },
                            onRemoveFromRecent = if (tab == NavTab.Home) {
                                { file -> viewModel.removeFromRecent(context, file) }
                            } else null,
                            clearSelectionSignal = selectionClearTrigger,
                            selectAllSignal = selectionSelectAllTrigger,
                            batchDeleteSignal = selectionBatchDeleteTrigger,
                            batchVaultSignal = selectionBatchVaultTrigger,
                            isSelectionMoreMenuOpen = showBottomSelectionMoreMenu,
                            onSelectionChanged = { active, items, allSelected ->
                                selectionBottomActive = active
                                selectedFileItems = items
                                selectionAllSelected = allSelected
                            },
                            onBrowseAllFiles = {
                                selectedTab = NavTab.AllFiles
                                viewModel.setHomeSubSection(HomeSubSection.ALL_FILES)
                                searchQuery = ""
                                viewModel.setSearchQuery("")
                            },
                            onRequestPermissions = { requestPermissions() },
                            onOpen = {
                                viewModel.addToRecent(context, it)
                                readerUri = displayFiles.firstOrNull { item -> item.path == it.path }?.uri
                                readerFile = it
                            },
                            onShare = { sharePdfFile(context, it.path) },
                            onSaveAs = { file ->
                                fileToSaveAs = file
                                mainSaveAsLauncher.launch(file.name)
                            },
                            onRename = { fileToRename = it },
                            onDelete = { fileToDelete = it },
                            onShowDetails = { fileForDetails = it },
                            onSendToTool = handleSendToTool,
                            onBatchMerge = { files ->
                                mergeInitialFiles = files
                                isMergeScreenOpen = true
                            },
                            onBatchDelete = { files ->
                                scope.launch {
                                    val successfullyMoved = mutableListOf<File>()
                                    files.forEach { file ->
                                        val res = TrashManager.moveToTrash(context, file)
                                        if (res.isSuccess) successfullyMoved.add(file)
                                        else {
                                            PdfHelper.deletePdf(context, file)
                                        }
                                    }
                                    viewModel.onFilesMovedToTrash(context, files)
                                    Toast.makeText(context, "Moved ${successfullyMoved.size} files to Recycle Bin", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onBatchMoveToVault = { files ->
                                viewModel.onFilesMovedToVault(context, files)
                            },
                            onOpenVault = {
                                if (lockType != com.apusapp.utils.AppLockType.NONE) {
                                    appLockAuthTarget = "vault"
                                    isAppLockVerifyScreenOpen = true
                                } else {
                                    isVaultScreenOpen = true
                                }
                            },
                            onOpenTrash = {
                                isTrashScreenOpen = true
                            },
                            selectedFolderName = folderGroups.firstOrNull { it.folderKey == selectedFolderKey }?.folderName,
                            duplicateCount = duplicateGroups.size,
                            onOpenFolders = { showFoldersDialog = true },
                            onClearFolder = { viewModel.selectFolder(null) },
                            onAddSafFolder = { safFolderLauncher.launch(null) },
                            onOpenDuplicates = { showDuplicatesDialog = true },
                        )
                        NavTab.Tools -> ToolsContent(
                            allTools = allTools,
                            searchQuery = searchQuery,
                            onSearchChange = { searchQuery = it },
                            languageViewModel = languageViewModel,
                        )
                        NavTab.Settings -> SettingsContent(
                            themeViewModel = themeViewModel,
                            languageViewModel = languageViewModel,
                            onOpenLanguageScreen = { isLanguageScreenOpen = true },
                            onOpenSaveLocationScreen = { isSaveLocationScreenOpen = true },
                            onOpenPrivacyScreen = { isPrivacyPolicyScreenOpen = true },
                            onOpenAboutScreen = { isAboutScreenOpen = true },
                            onOpenAppLockVerify = { appLockAuthTarget = "settings"; isAppLockVerifyScreenOpen = true },
                            onOpenAppLockSettings = { isAppLockSettingsScreenOpen = true },
                            onPrintDocument = {
                                currentAction = "print"
                                com.apusapp.utils.AppLockManager.temporarilySuppressLock()
                                genericPdfLauncher.launch("application/pdf")
                            },
                            onClearRecent = { viewModel.clearRecentFiles(context) }
                        )
                    }
                }
            }
        }
    }

    if (uiState is PdfUiState.Loading) {
        ProcessingDialog(loadingState = uiState as PdfUiState.Loading)
    }

    if (showPdfToTextPicker) {
        val pdfFiles = remember(allDeviceFiles) {
            allDeviceFiles.filter { it.fileType == "PDF" || it.name.endsWith(".pdf", ignoreCase = true) }
        }
        AlertDialog(
            onDismissRequest = { showPdfToTextPicker = false },
            title = {
                Text(
                    text = languageViewModel.getString("select_pdf_file"),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                if (pdfFiles.isEmpty()) {
                    Text(
                        text = languageViewModel.getString("no_pdfs_on_device"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(pdfFiles, key = { it.path }) { item ->
                            Surface(
                                onClick = {
                                    showPdfToTextPicker = false
                                    val baseName = item.name.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
                                    runPdfToTextFromUri(item.uri, baseName)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PictureAsPdf,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = PdfHelper.formatFileSize(item.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPdfToTextPicker = false
                        currentAction = "pdf_to_text"
                        com.apusapp.utils.AppLockManager.temporarilySuppressLock()
                        genericPdfLauncher.launch("application/pdf")
                    }
                ) {
                    Text(languageViewModel.getString("browse_device"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPdfToTextPicker = false }) {
                    Text(languageViewModel.getString("btn_cancel"))
                }
            }
        )
    }

    if (showRotateDialog && (selectedPdfUri != null)) {
        val target = selectedPdfUri!!
        RotateDialog(
            onRotate = { rotation ->
                viewModel.rotatePdf(target, rotation)
                showRotateDialog = false
                selectedPdfUri = null
            },
            onDismiss = {
                showRotateDialog = false
                selectedPdfUri = null
            },
        )
    }

    if (showProtectDialog && (selectedPdfUri != null)) {
        val target = selectedPdfUri!!
        PasswordDialog(
            title = "Protect PDF",
            onConfirm = { password ->
                viewModel.protectPdf(target, password)
                showProtectDialog = false
                selectedPdfUri = null
            },
            onDismiss = {
                showProtectDialog = false
                selectedPdfUri = null
            },
        )
    }

    if (showUnlockDialog && (selectedPdfUri != null)) {
        val target = selectedPdfUri!!
        PasswordDialog(
            title = "Unlock PDF",
            onConfirm = { password ->
                viewModel.unlockPdf(target, password)
                showUnlockDialog = false
                selectedPdfUri = null
            },
            onDismiss = {
                showUnlockDialog = false
                selectedPdfUri = null
            },
        )
    }

    if (showWatermarkDialog && (selectedPdfUri != null)) {
        val target = selectedPdfUri!!
        WatermarkDialog(
            onConfirmText = { text ->
                viewModel.addWatermark(target, text)
                showWatermarkDialog = false
                selectedPdfUri = null
            },
            onConfirmImage = { imgUri, opacity ->
                viewModel.addImageWatermark(target, imgUri, opacity)
                showWatermarkDialog = false
                selectedPdfUri = null
            },
            onDismiss = {
                showWatermarkDialog = false
                selectedPdfUri = null
            },
        )
    }

    if (showGrayscaleDialog && (selectedPdfUri != null)) {
        val target = selectedPdfUri!!
        GrayscalePreviewDialog(
            pdfUri = target,
            onConfirm = { highContrast, customName ->
                showGrayscaleDialog = false
                selectedPdfUri = null
                processingTitle = "B&W / Ink Saver"
                processingStatus = "Converting document to ${if (highContrast) "high-contrast " else ""}monochrome..."
                processingProgress = null
                processingIcon = Icons.Outlined.PrintDisabled
                scope.launch(Dispatchers.IO) {
                    try {
                        val temp = File(context.cacheDir, "gray_in_${System.currentTimeMillis()}.pdf")
                        context.contentResolver.openInputStream(target)?.use { inp ->
                            temp.outputStream().use { out -> inp.copyTo(out) }
                        }
                        val res = com.apusapp.data.GrayscalePdfService.convertToGrayscale(
                            context = context,
                            inputFile = temp,
                            highContrast = highContrast,
                            customFileName = customName
                        )
                        temp.delete()
                        withContext(Dispatchers.Main) {
                            processingTitle = null
                            res.fold(
                                onSuccess = {
                                    Toast.makeText(context, "Converted to B&W: ${it.name}", Toast.LENGTH_LONG).show()
                                    viewModel.loadAllFiles(context, forceRefresh = true)
                                },
                                onFailure = { Toast.makeText(context, "Failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                            )
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            processingTitle = null
                            Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onDismiss = {
                showGrayscaleDialog = false
                selectedPdfUri = null
            }
        )
    }

    if (showCompressDialog && (selectedPdfUri != null)) {
        val target = selectedPdfUri!!
        CompressDialog(
            onConfirm = { level ->
                viewModel.compressPdf(target, level)
                showCompressDialog = false
                selectedPdfUri = null
            },
            onDismiss = {
                showCompressDialog = false
                selectedPdfUri = null
            },
        )
    }

    if (showTextToPdfDialog) {
        TextToPdfDialog(
            onConfirm = { text ->
                viewModel.convertTextToPdf(text)
                showTextToPdfDialog = false
            },
            onDismiss = { showTextToPdfDialog = false },
        )
    }

    if (showPageIndicesDialog && (selectedPdfUri != null)) {
        val title = when (currentAction) {
            "delete_pages" -> "Delete Pages"
            "reorder_pages" -> "Reorder Pages"
            else -> "Extract Pages"
        }
        PageIndicesDialog(
            title = title,
            onConfirm = { indices ->
                when (currentAction) {
                    "delete_pages" -> viewModel.deletePages(selectedPdfUri!!, indices)
                    "reorder_pages" -> viewModel.reorderPages(selectedPdfUri!!, indices)
                    else -> viewModel.extractPages(selectedPdfUri!!, indices)
                }
                showPageIndicesDialog = false
                selectedPdfUri = null
            },
            onDismiss = {
                showPageIndicesDialog = false
                selectedPdfUri = null
            },
        )
    }

    // File Operations Dialogs
    if (fileToRename != null) {
        RenamePdfDialog(
            file = fileToRename!!,
            onDismiss = { fileToRename = null },
            onConfirm = { newName ->
                val target = fileToRename!!
                fileToRename = null
                viewModel.renameFile(context, target, newName) { result ->
                    result.fold(
                        onSuccess = { Toast.makeText(context, "Renamed successfully", Toast.LENGTH_SHORT).show() },
                        onFailure = { Toast.makeText(context, "Rename failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                    )
                }
            }
        )
    }

    if (fileToDelete != null) {
        DeletePdfDialog(
            file = fileToDelete!!,
            onDismiss = { fileToDelete = null },
            onConfirm = {
                val target = fileToDelete!!
                fileToDelete = null
                scope.launch {
                    val res = TrashManager.moveToTrash(context, target)
                    res.fold(
                        onSuccess = {
                            viewModel.onFileMovedToTrash(context, target)
                            Toast.makeText(context, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        },
                        onFailure = {
                            viewModel.deleteFile(context, target) { _ ->
                                viewModel.loadAllFiles(context, forceRefresh = true)
                            }
                        }
                    )
                }
            }
        )
    }

    if (processingTitle != null) {
        ProcessingProgressDialog(
            title = processingTitle!!,
            statusText = processingStatus,
            progress = processingProgress,
            icon = processingIcon
        )
    }

    if (showExtractedTextDialog && extractedTextResult != null) {
        ExtractedTextPreviewDialog(
            file = extractedTextResult!!.first,
            extractedText = extractedTextResult!!.second,
            onDismiss = {
                showExtractedTextDialog = false
                extractedTextResult = null
            }
        )
    }

    if (fileToVault != null) {
        val targetVaultFile = fileToVault!!
        val folderName = targetVaultFile.parentFile?.name ?: "Storage"
        AlertDialog(
            onDismissRequest = { fileToVault = null },
            icon = { Icon(com.apusapp.ui.components.ApusIcons.PrivateVault, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Move to Private Vault?", fontWeight = FontWeight.Bold) },
            text = { Text("\"${targetVaultFile.name}\" will be encrypted and hidden from other apps. When restored, it will return directly to its original folder (\"$folderName\") with this exact name.") },
            confirmButton = {
                Button(
                    onClick = {
                        val target = targetVaultFile
                        fileToVault = null
                        val needsSecurity = !com.apusapp.utils.AppLockManager.isLockConfigured(context)
                        if (needsSecurity) {
                            pendingVaultFiles = listOf(target)
                            showVaultMandatoryPinDialog = true
                            Toast.makeText(context, "Please set a Vault security lock first (Mandatory)", Toast.LENGTH_SHORT).show()
                        } else {
                            val moved = com.apusapp.utils.VaultManager.moveToVault(context, target)
                            if (moved) {
                                Toast.makeText(context, "Moved to Private Vault", Toast.LENGTH_SHORT).show()
                                viewModel.onFilesMovedToVault(context, listOf(target))
                            } else {
                                Toast.makeText(context, "Failed to move file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Move to Vault")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToVault = null }) { Text("Cancel") }
            }
        )
    }

    if (showVaultMandatoryPinDialog) {
        com.apusapp.ui.components.PinSetupDialog(
            languageViewModel = languageViewModel,
            targetLength = 4,
            allowLengthToggle = true,
            titlePrefix = "Vault",
            onPinSetSuccess = { lengthSet ->
                val newLockType = if (lengthSet == 6) {
                    com.apusapp.utils.AppLockType.PIN_6
                } else {
                    com.apusapp.utils.AppLockType.PIN_4
                }
                com.apusapp.utils.AppLockManager.setLockType(context, newLockType)
                showVaultMandatoryPinDialog = false

                pendingVaultFiles?.let { files ->
                    var count = 0
                    files.forEach { f ->
                        if (com.apusapp.utils.VaultManager.moveToVault(context, f)) count++
                    }
                    Toast.makeText(context, "Passcode configured! Moved $count file(s) to Private Vault", Toast.LENGTH_SHORT).show()
                    viewModel.onFilesMovedToVault(context, files)
                    pendingVaultFiles = null
                }
            },
            onDismiss = {
                showVaultMandatoryPinDialog = false
                if (pendingVaultFiles != null) {
                    pendingVaultFiles = null
                    Toast.makeText(context, "Move cancelled. Passcode setup is mandatory for Private Vault.", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }


    if (fileForDetails != null) {
        val detailsItem = fileForDetails!!
        com.apusapp.ui.components.DocumentInfoDialog(
            file = File(detailsItem.path),
            typeOverride = detailsItem.fileType.takeIf { it.isNotBlank() }?.lowercase(),
            modifiedTimestampMillis = detailsItem.dateModified,
            sizeBytes = detailsItem.size,
            onDismiss = { fileForDetails = null }
        )
    }

    if (showSortDialog) {
        PdfSortBottomSheetDialog(
            currentSort = sortOption,
            onSortSelected = {
                viewModel.setSortOption(it)
                showSortDialog = false
            },
            onDismiss = { showSortDialog = false }
        )
    }

    // Folder Browser, Include/Exclude & SAF Folder Management Dialog
    if (showFoldersDialog) {
        AlertDialog(
            onDismissRequest = { showFoldersDialog = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Folders (${folderGroups.size})", fontWeight = FontWeight.Bold)
                    TextButton(onClick = { safFolderLauncher.launch(null) }) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add SAF")
                    }
                }
            },
            text = {
                if (folderGroups.isEmpty()) {
                    Text("No folders discovered yet. Tap Add SAF or Rescan.", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(folderGroups, key = { it.folderKey }) { group ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selectedFolderKey == group.folderKey) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !group.isExcluded) {
                                        viewModel.selectFolder(
                                            if (selectedFolderKey == group.folderKey) null else group.folderKey
                                        )
                                        showFoldersDialog = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = group.folderName + if (group.isSaf) " (SAF)" else "",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (group.isExcluded) "Excluded from scan" else "${group.files.size} PDF(s)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (group.isExcluded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(
                                            checked = !group.isExcluded,
                                            onCheckedChange = {
                                                viewModel.toggleFolderExcluded(context, group.folderKey)
                                            }
                                        )
                                        if (group.isSaf) {
                                            IconButton(
                                                onClick = {
                                                    runCatching { Uri.parse(group.folderKey) }.getOrNull()?.let { u ->
                                                        viewModel.removeSafFolder(context, u)
                                                    }
                                                },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(
                                                    imageVector = com.apusapp.ui.components.ApusIcons.Delete,
                                                    contentDescription = "Remove SAF Folder",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (selectedFolderKey != null) {
                    TextButton(onClick = {
                        viewModel.selectFolder(null)
                        showFoldersDialog = false
                    }) {
                        Text("Show All Folders")
                    }
                }
                Button(onClick = { showFoldersDialog = false }) {
                    Text("Done")
                }
            }
        )
    }

    // Possible Duplicates Inspector Dialog (Read-only inspection; never auto-deletes)
    if (showDuplicatesDialog) {
        AlertDialog(
            onDismissRequest = { showDuplicatesDialog = false },
            title = { Text("Possible Duplicates (${duplicateGroups.size})", fontWeight = FontWeight.Bold) },
            text = {
                if (duplicateGroups.isEmpty()) {
                    Text("No duplicate PDFs detected.", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(duplicateGroups.size) { gIdx ->
                            val grp = duplicateGroups[gIdx]
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "${grp.first().name} (${PdfHelper.formatFileSize(grp.first().size)}) • ${grp.size} copies",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    grp.forEach { dup ->
                                        Text(
                                            text = "• ${dup.folderName.ifBlank { dup.path }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    showDuplicatesDialog = false
                                                    val f = File(dup.path)
                                                    viewModel.addToRecent(context, f)
                                                    readerUri = dup.uri
                                                    readerFile = f
                                                }
                                                .padding(vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showDuplicatesDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

/**
 * Screen 2: Adobe Acrobat-Style Home Dashboard (All PDF Files Explorer)
 */
@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDashboardContent(
    displayFiles: List<PdfFileItem>,
    isScanning: Boolean,
    isRecentLoading: Boolean = false,
    homeSubSection: HomeSubSection,
    activeFilter: PdfListFilter,
    sortOption: PdfSortOption,
    isGridView: Boolean,
    hasStoragePermission: Boolean,
    searchQuery: String,
    context: Context,
    languageViewModel: LanguageViewModel,
    onSearchChange: (String) -> Unit,
    onSubSectionSelected: (HomeSubSection) -> Unit,
    onFilterSelected: (PdfListFilter) -> Unit,
    onSortClick: () -> Unit,
    onSortSelected: (PdfSortOption) -> Unit = {},
    onToggleViewMode: () -> Unit,
    onRefresh: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpen: (File) -> Unit,
    onShare: (PdfFileItem) -> Unit,
    onSaveAs: (File) -> Unit = {},
    onRename: (File) -> Unit,
    onDelete: (File) -> Unit,
    onShowDetails: (PdfFileItem) -> Unit,
    onSendToTool: (String, File) -> Unit,
    onBatchMerge: (List<File>) -> Unit = {},
    onBatchDelete: (List<File>) -> Unit = {},
    onBatchMoveToVault: (List<File>) -> Unit = {},
    onOpenVault: () -> Unit = {},
    onOpenTrash: () -> Unit = {},
    selectedFolderName: String? = null,
    duplicateCount: Int = 0,
    onOpenFolders: () -> Unit = {},
    onClearFolder: () -> Unit = {},
    onAddSafFolder: () -> Unit = {},
    onOpenDuplicates: () -> Unit = {},
    onRemoveFromRecent: ((File) -> Unit)? = null,
    onBrowseAllFiles: () -> Unit = {},
    clearSelectionSignal: Int = 0,
    selectAllSignal: Int = 0,
    batchDeleteSignal: Int = 0,
    batchVaultSignal: Int = 0,
    isSelectionMoreMenuOpen: Boolean = false,
    onSelectionChanged: (Boolean, List<PdfFileItem>, Boolean) -> Unit = { _, _, _ -> },
) {
    val pullToRefreshState = rememberPullToRefreshState()
    var showRefreshSucceeded by remember { mutableStateOf(false) }
    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val gridColumns = when {
        screenWidthDp >= 1000 -> 5
        screenWidthDp >= 600 -> 4
        else -> 3
    }
    val chunkedGridFiles = remember(displayFiles, gridColumns) { displayFiles.chunked(gridColumns) }
    val isCurrentSectionLoading = (homeSubSection == HomeSubSection.RECENT && isRecentLoading) ||
                                  (homeSubSection == HomeSubSection.ALL_FILES && isScanning)

    var isMultiSelectMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var pendingBatchVaultFiles by remember { mutableStateOf<List<File>?>(null) }
    var showBatchVaultMandatoryPinDialog by remember { mutableStateOf(false) }
    var showSelectionMoreMenu by remember { mutableStateOf(false) }

    BackHandler(enabled = isMultiSelectMode && !isSelectionMoreMenuOpen) {
        isMultiSelectMode = false
        selectedPaths = emptySet()
    }

    LaunchedEffect(displayFiles) {
        val currentSet = displayFiles.map { it.path }.toSet()
        selectedPaths = selectedPaths.intersect(currentSet)
        if (selectedPaths.isEmpty()) {
            isMultiSelectMode = false
        }
    }

    LaunchedEffect(isMultiSelectMode, selectedPaths, displayFiles) {
        onSelectionChanged(
            isMultiSelectMode,
            displayFiles.filter { it.path in selectedPaths },
            displayFiles.isNotEmpty() && selectedPaths.size == displayFiles.size
        )
    }
    var lastClearSignal by remember { mutableIntStateOf(clearSelectionSignal) }
    var lastSelectAllSignal by remember { mutableIntStateOf(selectAllSignal) }
    var lastBatchDeleteSignal by remember { mutableIntStateOf(batchDeleteSignal) }
    var lastBatchVaultSignal by remember { mutableIntStateOf(batchVaultSignal) }

    LaunchedEffect(clearSelectionSignal) {
        if (clearSelectionSignal > lastClearSignal) {
            lastClearSignal = clearSelectionSignal
            isMultiSelectMode = false
            selectedPaths = emptySet()
        }
    }
    LaunchedEffect(selectAllSignal) {
        if (selectAllSignal > lastSelectAllSignal) {
            lastSelectAllSignal = selectAllSignal
            if (displayFiles.isNotEmpty()) {
                isMultiSelectMode = true
                val allSelected = selectedPaths.size == displayFiles.size
                selectedPaths = if (allSelected) emptySet() else displayFiles.map { it.path }.toSet()
            }
        }
    }
    LaunchedEffect(batchDeleteSignal) {
        if (batchDeleteSignal > lastBatchDeleteSignal) {
            lastBatchDeleteSignal = batchDeleteSignal
            if (selectedPaths.isNotEmpty()) {
                showBatchDeleteConfirm = true
            }
        }
    }
    LaunchedEffect(batchVaultSignal) {
        if (batchVaultSignal > lastBatchVaultSignal) {
            lastBatchVaultSignal = batchVaultSignal
            if (selectedPaths.isNotEmpty()) {
                val filesToVault = displayFiles.filter { it.path in selectedPaths }.map { File(it.path) }
                val isVaultEmpty = com.apusapp.utils.VaultManager.getVaultFiles(context).isEmpty()
                val needsPin = isVaultEmpty || !com.apusapp.utils.AppLockManager.hasPinSet(context) || !com.apusapp.utils.AppLockManager.isLockConfigured(context)
                if (needsPin) {
                    pendingBatchVaultFiles = filesToVault
                    showBatchVaultMandatoryPinDialog = true
                    Toast.makeText(context, "Please set a Vault passcode first (Mandatory)", Toast.LENGTH_SHORT).show()
                } else {
                    var moved = 0
                    filesToVault.forEach { file ->
                        if (com.apusapp.utils.VaultManager.moveToVault(context, file)) {
                            moved++
                        }
                    }
                    Toast.makeText(context, "Moved $moved files to Private Vault", Toast.LENGTH_SHORT).show()
                    onBatchMoveToVault(filesToVault)
                    isMultiSelectMode = false
                    selectedPaths = emptySet()
                }
            }
        }
    }

    if (showBatchDeleteConfirm) {
        com.apusapp.ui.components.MoveToRecycleBinDialog(
            title = "${languageViewModel.getString("move_to_bin_prefix")} ${selectedPaths.size} ${languageViewModel.getString("move_to_bin_title")}",
            itemCount = selectedPaths.size,
            description = languageViewModel.getString("move_to_bin_desc"),
            confirmText = languageViewModel.getString("btn_move_to_bin"),
            cancelText = languageViewModel.getString("btn_cancel"),
            onDismiss = { showBatchDeleteConfirm = false },
            onConfirm = {
                val filesToDelete = displayFiles.filter { it.path in selectedPaths }.map { File(it.path) }
                showBatchDeleteConfirm = false
                isMultiSelectMode = false
                selectedPaths = emptySet()
                onBatchDelete(filesToDelete)
            }
        )
    }

    if (showBatchVaultMandatoryPinDialog) {
        com.apusapp.ui.components.PinSetupDialog(
            languageViewModel = languageViewModel,
            targetLength = 4,
            allowLengthToggle = true,
            titlePrefix = "Vault",
            onPinSetSuccess = { lengthSet ->
                val newLockType = if (lengthSet == 6) {
                    com.apusapp.utils.AppLockType.PIN_6
                } else {
                    com.apusapp.utils.AppLockType.PIN_4
                }
                com.apusapp.utils.AppLockManager.setLockType(context, newLockType)
                showBatchVaultMandatoryPinDialog = false

                pendingBatchVaultFiles?.let { files ->
                    var count = 0
                    files.forEach { f ->
                        if (com.apusapp.utils.VaultManager.moveToVault(context, f)) count++
                    }
                    Toast.makeText(context, "Passcode configured! Moved $count file(s) to Private Vault", Toast.LENGTH_SHORT).show()
                    onBatchMoveToVault(files)
                    pendingBatchVaultFiles = null
                    isMultiSelectMode = false
                    selectedPaths = emptySet()
                }
            },
            onDismiss = {
                showBatchVaultMandatoryPinDialog = false
                if (pendingBatchVaultFiles != null) {
                    pendingBatchVaultFiles = null
                    Toast.makeText(context, "Move cancelled. Passcode setup is mandatory for Private Vault.", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    val currentLoadingState by rememberUpdatedState(isCurrentSectionLoading)
    LaunchedEffect(pullToRefreshState.isRefreshing) {
        if (pullToRefreshState.isRefreshing) {
            showRefreshSucceeded = false
            onRefresh()
            delay(250L)
            while (currentLoadingState) {
                delay(50L)
            }
            showRefreshSucceeded = true
            pullToRefreshState.endRefresh()
        }
    }

    LaunchedEffect(showRefreshSucceeded) {
        if (showRefreshSucceeded) {
            delay(500L)
            showRefreshSucceeded = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(pullToRefreshState.nestedScrollConnection)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. TOP APP BAR: Crossfades in-place between Header Greeting and Multi-Select Action Bar
            var isSearchFieldOpen by remember { mutableStateOf(false) }
            var isSearchFocused by remember { mutableStateOf(false) }
            val focusManager = LocalFocusManager.current

            BackHandler(enabled = (isSearchFieldOpen || searchQuery.isNotEmpty()) && !isMultiSelectMode) {
                if (isSearchFocused) {
                    focusManager.clearFocus()
                } else {
                    focusManager.clearFocus()
                    isSearchFocused = false
                    onSearchChange("")
                    isSearchFieldOpen = false
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 2.dp)
            ) {
                AnimatedContent(
                    targetState = isMultiSelectMode,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(120))
                    },
                    label = "TopBarModeTransition"
                ) { inSelection ->
                    if (inSelection) {
                        val allSelected = displayFiles.isNotEmpty() && selectedPaths.size == displayFiles.size
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                modifier = Modifier
                                    .clickable {
                                        selectedPaths = if (allSelected) {
                                            emptySet()
                                        } else {
                                            displayFiles.map { it.path }.toSet()
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = if (allSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    border = if (allSelected) null else BorderStroke(1.8.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)),
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (allSelected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = "Select All",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "${selectedPaths.size} selected",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            IconButton(
                                onClick = {
                                    isMultiSelectMode = false
                                    selectedPaths = emptySet()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Exit Selection",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    } else {
                        AnimatedContent(
                            targetState = isSearchFieldOpen || searchQuery.isNotEmpty(),
                            transitionSpec = {
                                fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(150))
                            },
                            label = "HeaderSearchAnimation"
                        ) { isSearching ->
                            if (isSearching) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = onSearchChange,
                                    placeholder = { Text(languageViewModel.getString("search_files_placeholder")) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    trailingIcon = {
                                        IconButton(onClick = {
                                            focusManager.clearFocus()
                                            isSearchFocused = false
                                            onSearchChange("")
                                            isSearchFieldOpen = false
                                        }) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Close search",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { isSearchFocused = it.isFocused },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    ),
                                    singleLine = true,
                                )
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp, bottom = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (homeSubSection == HomeSubSection.ALL_FILES) {
                                        Text(
                                            text = languageViewModel.getString("tab_all_files"),
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .shadow(
                                                        elevation = 4.dp,
                                                        shape = RoundedCornerShape(10.dp),
                                                        spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                                    )
                                                    .clip(RoundedCornerShape(10.dp))
                                            ) {
                                                Image(
                                                    painter = painterResource(id = R.drawable.apus_icon_clean),
                                                    contentDescription = "Apus Logo",
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop
                                                )
                                            }
                                            Text(
                                                text = languageViewModel.getString("app_name"),
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                        }
                                    }

                                    CompositionLocalProvider(LocalMinimumInteractiveComponentEnforcement provides false) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (homeSubSection == HomeSubSection.ALL_FILES) {
                                            TactileIconButton(
                                                onClick = onOpenTrash,
                                                size = 36.dp,
                                                containerColor = Color.Transparent
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(
                                                            Brush.linearGradient(
                                                                listOf(Color(0xFFFF6B4A), Color(0xFFE11D48))
                                                            )
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = com.apusapp.ui.components.ApusIcons.Delete,
                                                        contentDescription = "Recycle Bin",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(17.dp)
                                                    )
                                                }
                                            }

                                            TactileIconButton(
                                                onClick = onOpenVault,
                                                size = 36.dp,
                                                containerColor = Color.Transparent
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(
                                                            Brush.linearGradient(
                                                                listOf(Color(0xFFFF6B4A), Color(0xFFE11D48))
                                                            )
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = com.apusapp.ui.components.ApusIcons.PrivateVault,
                                                        contentDescription = "Private Vault",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }

                                        TactileIconButton(
                                            onClick = { isSearchFieldOpen = true },
                                            size = 36.dp,
                                            containerColor = Color.Transparent
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Search,
                                                contentDescription = "Search",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val showAllFilesPermissionState = homeSubSection == HomeSubSection.ALL_FILES &&
                !hasStoragePermission &&
                displayFiles.isEmpty() &&
                !isCurrentSectionLoading

            if (showAllFilesPermissionState) {
                StoragePermissionRequiredEmptyState(
                    languageViewModel = languageViewModel,
                    onOpenSettings = onRequestPermissions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 0.dp, end = 0.dp, top = 0.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {

            // 3. Duplicates + Horizontal Category Filter Chips - shown in All Files
            if (homeSubSection == HomeSubSection.ALL_FILES) {
                if (duplicateCount > 0) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = false,
                                onClick = { onOpenDuplicates() },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.FileCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = "$duplicateCount ${languageViewModel.getString("duplicates_label")}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 0.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PdfListFilter.entries.forEach { filter ->
                            val isSelected = activeFilter == filter
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clickable { onFilterSelected(filter) }
                                    .padding(top = 2.dp, bottom = 0.dp)
                            ) {
                                Text(
                                    text = filter.title,
                                    fontSize = 15.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .width(22.dp)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                )
                            }
                        }
                    }
                }
            }

            // 4. Explorer Control Bar: Count + Sort + Grid/List Toggle (+ inline pull-to-refresh slot inside same item to avoid phantom gap)
            item(key = "explorer_controls_and_refresh") {
                Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isCurrentSectionLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Sort Trigger + Inline Dropdown Menu
                        var showSortMenu by remember { mutableStateOf(false) }
                        val isDarkThemeNow = MaterialTheme.colorScheme.surface.red < 0.3f
                        val activeSortColor = if (isDarkThemeNow) Color(0xFFF5B400) else MaterialTheme.colorScheme.primary
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                                        showSortMenu = true
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = sortOption.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Outlined.UnfoldMore,
                                    contentDescription = "Sort",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            val sortMenuItems = if (homeSubSection == HomeSubSection.RECENT) {
                                listOf(
                                    PdfSortOption.RECENTLY_OPENED,
                                    PdfSortOption.NAME_ASC,
                                    PdfSortOption.TYPE_ASC,
                                    PdfSortOption.SIZE_ASC,
                                    PdfSortOption.SIZE_DESC,
                                    PdfSortOption.DATE_ASC,
                                    PdfSortOption.DATE_DESC,
                                )
                            } else {
                                listOf(
                                    PdfSortOption.NAME_ASC,
                                    PdfSortOption.TYPE_ASC,
                                    PdfSortOption.SIZE_ASC,
                                    PdfSortOption.SIZE_DESC,
                                    PdfSortOption.DATE_ASC,
                                    PdfSortOption.DATE_DESC,
                                )
                            }
                            MaterialTheme(
                                shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(16.dp))
                            ) {
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    modifier = Modifier
                                        .widthIn(min = 210.dp)
                                        .background(if (isDarkThemeNow) Color(0xFF282828) else MaterialTheme.colorScheme.surface)
                                ) {
                                sortMenuItems.forEachIndexed { index, option ->
                                    val isSelected = sortOption == option
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = option.title,
                                                fontSize = 16.sp,
                                                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                                color = if (isSelected) activeSortColor else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        trailingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = activeSortColor,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                                            onSortSelected(option)
                                            showSortMenu = false
                                        }
                                    )
                                    if (index < sortMenuItems.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.6.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                        )
                                    }
                                }
                            }
                            }
                        }

                        // Grid / List View Toggle
                        CompositionLocalProvider(LocalMinimumInteractiveComponentEnforcement provides false) {
                        TactileIconButton(
                            onClick = onToggleViewMode,
                            size = 30.dp,
                            containerColor = Color.Transparent
                        ) {
                            if (isGridView) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_list_view_bold),
                                    contentDescription = "Toggle View",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.GridView,
                                    contentDescription = "Toggle View",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        }
                    }
                }

                // 4.5 Inline Pull-to-Refresh Status Header (Pull down -> Release -> Loading -> Refresh succeeded)
                val pullProgress = pullToRefreshState.progress.coerceIn(0f, 1f)
                val showInlineRefresh = pullProgress > 0.05f || pullToRefreshState.isRefreshing || showRefreshSucceeded
                val targetHeight = when {
                    pullToRefreshState.isRefreshing || showRefreshSucceeded -> 48.dp
                    pullProgress > 0.05f -> 48.dp * pullProgress
                    else -> 0.dp
                }
                val isActivelyDragging = pullProgress > 0.05f && !pullToRefreshState.isRefreshing && !showRefreshSucceeded
                val animatedHeight by animateDpAsState(
                    targetValue = targetHeight,
                    animationSpec = if (isActivelyDragging) snap() else tween(durationMillis = 320, easing = FastOutSlowInEasing),
                    label = "inline_refresh_height"
                )
                val animatedAlpha by animateFloatAsState(
                    targetValue = if (showInlineRefresh) 1f else 0f,
                    animationSpec = if (isActivelyDragging) snap() else tween(durationMillis = 200),
                    label = "inline_refresh_alpha"
                )

                if (animatedHeight > 0.dp) {
                    val ringBlue = Color(0xFF7D95D8)
                    val arcOrange = MaterialTheme.colorScheme.primary
                    val infiniteTransition = rememberInfiniteTransition(label = "inline_refresh_spin")
                    val spinAngle by infiniteTransition.animateFloat(
                        initialValue = 0f,
                        targetValue = 360f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 850, easing = LinearEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "inline_refresh_angle"
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(animatedHeight)
                            .graphicsLayer { alpha = animatedAlpha }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (showRefreshSucceeded || (!pullToRefreshState.isRefreshing && pullProgress <= 0.05f)) {
                                Text(
                                    text = languageViewModel.getString("refresh_succeeded"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (pullToRefreshState.isRefreshing) {
                                Canvas(modifier = Modifier.size(18.dp)) {
                                    val strokeWidthPx = 3.dp.toPx()
                                    drawArc(
                                        color = ringBlue,
                                        startAngle = 0f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                                    )
                                    drawArc(
                                        color = arcOrange,
                                        startAngle = spinAngle,
                                        sweepAngle = 95f,
                                        useCenter = false,
                                        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                                    )
                                }
                                Text(
                                    text = languageViewModel.getString("refresh_loading"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Canvas(modifier = Modifier.size(18.dp)) {
                                    val strokeWidthPx = 3.dp.toPx()
                                    drawArc(
                                        color = ringBlue.copy(alpha = 0.25f),
                                        startAngle = 0f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                                    )
                                    drawArc(
                                        color = ringBlue,
                                        startAngle = -90f,
                                        sweepAngle = 360f * pullProgress,
                                        useCenter = false,
                                        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                                    )
                                }
                                Text(
                                    text = if (pullProgress >= 1f) {
                                        languageViewModel.getString("release_to_refresh")
                                    } else {
                                        languageViewModel.getString("pull_down_to_refresh")
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                }
            }

            // 5. Content: Shimmer Skeleton | Empty State | Files (List / Grid)
            if (isCurrentSectionLoading && displayFiles.isEmpty()) {
                if (isGridView) {
                    items(3) {
                        ShimmerGridRowPlaceholder()
                    }
                } else {
                    items(6) {
                        ShimmerFilePlaceholder()
                    }
                }
            } else if (displayFiles.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                            modifier = Modifier.size(76.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = when {
                                        homeSubSection == HomeSubSection.RECENT -> Icons.Outlined.History
                                        else -> Icons.Outlined.Description
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = when {
                                searchQuery.isNotEmpty() -> "${languageViewModel.getString("no_files_matching")} \"$searchQuery\""
                                homeSubSection == HomeSubSection.RECENT -> languageViewModel.getString("no_recent_documents")
                                activeFilter != PdfListFilter.ALL -> languageViewModel.getString("no_filter_files")
                                else -> languageViewModel.getString("no_documents_found")
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center
                        )
                        if (searchQuery.isNotEmpty() || (homeSubSection == HomeSubSection.ALL_FILES && (activeFilter != PdfListFilter.ALL || selectedFolderName != null))) {
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedButton(
                                onClick = {
                                    onSearchChange("")
                                    onFilterSelected(PdfListFilter.ALL)
                                    onClearFolder()
                                }
                            ) {
                                Text(languageViewModel.getString("show_all_files"))
                            }
                        } else if (homeSubSection == HomeSubSection.RECENT) {
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedButton(onClick = onBrowseAllFiles) {
                                Text(languageViewModel.getString("browse_all_files"))
                            }
                        }
                    }
                }
            } else {
                if (isGridView) {
                    // 2-Column Grid Layout with stable keys
                    items(
                        items = chunkedGridFiles,
                        key = { row -> row.joinToString(separator = "_") { it.path } },
                        contentType = { "grid_row" }
                    ) { rowFiles ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowFiles.forEach { fileItem ->
                                Box(modifier = Modifier.weight(1f)) {
                                    GridPdfFileCard(
                                        file = fileItem,
                                        context = context,
                                        isSelectionMode = isMultiSelectMode,
                                        isSelected = fileItem.path in selectedPaths,
                                        onToggleSelect = {
                                            selectedPaths = if (fileItem.path in selectedPaths) {
                                                selectedPaths - fileItem.path
                                            } else {
                                                selectedPaths + fileItem.path
                                            }
                                            if (selectedPaths.isEmpty()) {
                                                isMultiSelectMode = false
                                            }
                                        },
                                        onLongClick = {
                                            isMultiSelectMode = true
                                            selectedPaths = setOf(fileItem.path)
                                        },
                                        onOpen = onOpen,
                                        onShare = { onShare(fileItem) },
                                        onSaveAs = { onSaveAs(File(fileItem.path)) },
                                        onRename = { onRename(File(fileItem.path)) },
                                        onDelete = { onDelete(File(fileItem.path)) },
                                        onShowDetails = { onShowDetails(fileItem) },
                                        onSendToTool = { tool -> onSendToTool(tool, File(fileItem.path)) },
                                        onRemoveFromRecent = onRemoveFromRecent?.let { cb -> { cb(File(fileItem.path)) } },
                                        removeFromRecentLabel = languageViewModel.getString("remove_from_recent")
                                    )
                                }
                            }
                            repeat(gridColumns - rowFiles.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    // List Layout with stable keys and recycling contentType
                    items(
                        items = displayFiles,
                        key = { it.path },
                        contentType = { "pdf_list_item" }
                    ) { fileItem ->
                        ListPdfFileCard(
                            file = fileItem,
                            context = context,
                            isSelectionMode = isMultiSelectMode,
                            isSelected = fileItem.path in selectedPaths,
                            onToggleSelect = {
                                selectedPaths = if (fileItem.path in selectedPaths) {
                                    selectedPaths - fileItem.path
                                } else {
                                    selectedPaths + fileItem.path
                                }
                                if (selectedPaths.isEmpty()) {
                                    isMultiSelectMode = false
                                }
                            },
                            onLongClick = {
                                isMultiSelectMode = true
                                selectedPaths = setOf(fileItem.path)
                            },
                            onOpen = onOpen,
                            onShare = { onShare(fileItem) },
                            onSaveAs = { onSaveAs(File(fileItem.path)) },
                            onRename = { onRename(File(fileItem.path)) },
                            onDelete = { onDelete(File(fileItem.path)) },
                            onShowDetails = { onShowDetails(fileItem) },
                            onSendToTool = { tool -> onSendToTool(tool, File(fileItem.path)) },
                            onRemoveFromRecent = onRemoveFromRecent?.let { cb -> { cb(File(fileItem.path)) } },
                            removeFromRecentLabel = languageViewModel.getString("remove_from_recent")
                        )
                    }
                }
            }
            }
        }
        }
    }
}

@Composable
private fun StoragePermissionRequiredEmptyState(
    languageViewModel: LanguageViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val backgroundColor = MaterialTheme.colorScheme.background
    val isDark = backgroundColor.luminance() < 0.5f
    val docStrokeColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF717680)
    val badgeBlue = if (isDark) Color(0xFF0A84FF) else Color(0xFF0A7AFF)
    val subtitleColor = if (isDark) Color(0xFF9CA3AF) else MaterialTheme.colorScheme.onSurfaceVariant

    val titleText = languageViewModel.getString("allow_files_access_title")
    val prefixText = languageViewModel.getString("allow_files_access_prefix")
    val linkText = languageViewModel.getString("allow_files_access_link")

    val subtitleAnnotated = remember(prefixText, linkText, subtitleColor, badgeBlue) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = subtitleColor)) {
                append(prefixText)
            }
            pushStringAnnotation(tag = "SETTINGS", annotation = "settings")
            withStyle(SpanStyle(color = badgeBlue, fontWeight = FontWeight.Medium)) {
                append(linkText)
            }
            pop()
        }
    }
    var subtitleLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(modifier = Modifier.size(112.dp)) {
            val w = size.width
            val h = size.height
            val docStrokePx = 3.dp.toPx()
            val badgeStrokePx = 3.dp.toPx()

            val frontLeft = 0.27f * w
            val frontTop = 0.10f * h
            val frontRight = 0.72f * w
            val frontBottom = 0.78f * h
            val cornerR = 0.065f * w
            val foldCut = 0.16f * w

            // Back stacked sheet (peeking right + bottom edge)
            val dx = 0.075f * w
            val dy = 0.075f * h
            val backRight = frontRight + dx
            val backBottom = frontBottom + dy
            val backPath = Path().apply {
                val startY = frontTop + foldCut + 0.04f * h
                moveTo(backRight - cornerR * 0.45f, startY)
                quadraticBezierTo(backRight, startY + 0.025f * h, backRight, startY + cornerR * 0.9f)
                lineTo(backRight, backBottom - cornerR)
                quadraticBezierTo(backRight, backBottom, backRight - cornerR, backBottom)
                lineTo(frontLeft + 0.11f * w, backBottom)
                quadraticBezierTo(frontLeft + 0.05f * w, backBottom, frontLeft + 0.03f * w, frontBottom + 0.035f * h)
            }
            drawPath(
                path = backPath,
                color = docStrokeColor,
                style = Stroke(width = docStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Front sheet with chamfered top-right folded corner
            val frontPath = Path().apply {
                moveTo(frontLeft + cornerR, frontTop)
                lineTo(frontRight - foldCut, frontTop)
                lineTo(frontRight, frontTop + foldCut)
                lineTo(frontRight, frontBottom - cornerR)
                quadraticBezierTo(frontRight, frontBottom, frontRight - cornerR, frontBottom)
                lineTo(frontLeft + cornerR, frontBottom)
                quadraticBezierTo(frontLeft, frontBottom, frontLeft, frontBottom - cornerR)
                lineTo(frontLeft, frontTop + cornerR)
                quadraticBezierTo(frontLeft, frontTop, frontLeft + cornerR, frontTop)
                close()
            }
            drawPath(
                path = frontPath,
                color = docStrokeColor,
                style = Stroke(width = docStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Two horizontal document text lines inside lower front sheet
            val lineStartX = frontLeft + 0.085f * w
            val lineEndX = frontRight - 0.085f * w
            val line1Y = frontBottom - 0.21f * h
            val line2Y = frontBottom - 0.12f * h
            drawLine(
                color = docStrokeColor,
                start = androidx.compose.ui.geometry.Offset(lineStartX, line1Y),
                end = androidx.compose.ui.geometry.Offset(lineEndX, line1Y),
                strokeWidth = docStrokePx * 0.85f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = docStrokeColor,
                start = androidx.compose.ui.geometry.Offset(lineStartX, line2Y),
                end = androidx.compose.ui.geometry.Offset(lineEndX, line2Y),
                strokeWidth = docStrokePx * 0.85f,
                cap = StrokeCap.Round
            )

            // Gap mask + Blue checkmark circle badge on top-left document border
            val badgeCenter = androidx.compose.ui.geometry.Offset(
                x = frontLeft,
                y = frontTop + 0.38f * (frontBottom - frontTop)
            )
            val badgeRadius = 0.135f * w
            val gapRadius = badgeRadius + 4.5.dp.toPx()

            drawCircle(
                color = backgroundColor,
                radius = gapRadius,
                center = badgeCenter
            )
            drawCircle(
                color = badgeBlue,
                radius = badgeRadius,
                center = badgeCenter,
                style = Stroke(width = badgeStrokePx)
            )

            val checkPath = Path().apply {
                moveTo(badgeCenter.x - 0.35f * badgeRadius, badgeCenter.y + 0.04f * badgeRadius)
                lineTo(badgeCenter.x - 0.07f * badgeRadius, badgeCenter.y + 0.30f * badgeRadius)
                lineTo(badgeCenter.x + 0.37f * badgeRadius, badgeCenter.y - 0.25f * badgeRadius)
            }
            drawPath(
                path = checkPath,
                color = badgeBlue,
                style = Stroke(width = badgeStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            text = titleText,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = subtitleAnnotated,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                lineHeight = 22.sp
            ),
            textAlign = TextAlign.Center,
            onTextLayout = { subtitleLayoutResult = it },
            modifier = Modifier
                .semantics {
                    onClick(label = linkText) {
                        onOpenSettings()
                        true
                    }
                }
                .pointerInput(subtitleAnnotated, onOpenSettings) {
                    detectTapGestures { tapOffset ->
                        subtitleLayoutResult?.let { layout ->
                            val offset = layout.getOffsetForPosition(tapOffset)
                            val hitLink = subtitleAnnotated
                                .getStringAnnotations(tag = "SETTINGS", start = offset, end = offset)
                                .isNotEmpty()
                            if (hitLink) {
                                onOpenSettings()
                            }
                        }
                    }
                }
        )
    }
}

private data class DocumentTypeVisual(
    val icon: ImageVector,
    val tint: Color,
    val containerColor: Color,
    val borderColor: Color,
    val badgeLabel: String,
    @androidx.annotation.DrawableRes val drawableRes: Int? = null
)

@Composable
private fun rememberDocumentTypeVisual(file: PdfFileItem): DocumentTypeVisual {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val isDark = MaterialTheme.colorScheme.surface.red < 0.3f
    return remember(file.fileType, file.name, primary, primaryContainer, isDark) {
        val ext = file.fileType.uppercase().ifBlank {
            PdfHelper.detectDocumentType(file.name) ?: "PDF"
        }
        when {
            file.isWordDocument || ext == "DOC" || ext == "DOCX" -> {
                val wordBlue = if (isDark) Color(0xFF60A5FA) else Color(0xFF185ABD)
                DocumentTypeVisual(
                    icon = Icons.Outlined.Description,
                    tint = wordBlue,
                    containerColor = wordBlue.copy(alpha = if (isDark) 0.18f else 0.12f),
                    borderColor = wordBlue.copy(alpha = if (isDark) 0.40f else 0.30f),
                    badgeLabel = "DOC",
                    drawableRes = R.drawable.ic_word_doc
                )
            }
            file.isExcelDocument || ext == "XLS" || ext == "XLSX" || ext == "CSV" -> {
                val excelGreen = if (isDark) Color(0xFF34D399) else Color(0xFF107C41)
                DocumentTypeVisual(
                    icon = Icons.Outlined.TableChart,
                    tint = excelGreen,
                    containerColor = excelGreen.copy(alpha = if (isDark) 0.18f else 0.12f),
                    borderColor = excelGreen.copy(alpha = if (isDark) 0.40f else 0.30f),
                    badgeLabel = ext,
                    drawableRes = R.drawable.ic_excel_doc
                )
            }
            file.isPowerPoint || ext == "PPT" || ext == "PPTX" -> {
                val pptOrange = if (isDark) Color(0xFFFB923C) else Color(0xFFC43E1C)
                DocumentTypeVisual(
                    icon = Icons.Outlined.Slideshow,
                    tint = pptOrange,
                    containerColor = pptOrange.copy(alpha = if (isDark) 0.18f else 0.12f),
                    borderColor = pptOrange.copy(alpha = if (isDark) 0.40f else 0.30f),
                    badgeLabel = if (ext == "PPT") "PPT" else "PPTX",
                    drawableRes = R.drawable.ic_ppt_doc
                )
            }
            else -> {
                val pdfRed = if (isDark) Color(0xFFF87171) else Color(0xFFD32F2F)
                DocumentTypeVisual(
                    icon = Icons.Default.PictureAsPdf,
                    tint = pdfRed,
                    containerColor = pdfRed.copy(alpha = if (isDark) 0.18f else 0.12f),
                    borderColor = pdfRed.copy(alpha = if (isDark) 0.40f else 0.30f),
                    badgeLabel = "PDF",
                    drawableRes = R.drawable.ic_pdf_doc
                )
            }
        }
    }
}

/**
 * List View Card with 3-Dot Dropdown Context Menu.
 */
@Composable
fun ListPdfFileCard(
    file: PdfFileItem,
    context: Context,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongClick: () -> Unit = {},
    onOpen: (File) -> Unit,
    onShare: () -> Unit,
    onSaveAs: () -> Unit = {},
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShowDetails: () -> Unit,
    onSendToTool: (String) -> Unit,
    onRemoveFromRecent: (() -> Unit)? = null,
    removeFromRecentLabel: String = "Remove from recent",
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var thumbnailBitmap by remember(file.path, file.dateModified) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(file.path, file.dateModified) {
        thumbnailBitmap = com.apusapp.utils.ThumbnailManager.getThumbnail(context, File(file.path), targetWidth = 140)
    }

    val formattedDateTime = remember(file.dateModified) {
        java.text.SimpleDateFormat("dd/MM/yyyy, HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(file.dateModified * 1000L))
    }

    TactileCard(
        onClick = {
            if (isSelectionMode) {
                onToggleSelect()
            } else {
                onOpen(File(file.path))
            }
        },
        onLongClick = {
            if (!isSelectionMode) {
                onLongClick()
            } else {
                onToggleSelect()
            }
        },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = null,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isSelectionMode) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    border = if (isSelected) null else BorderStroke(1.8.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)),
                    modifier = Modifier.size(20.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            val docVisual = rememberDocumentTypeVisual(file)

            val useCleanCustomDoc = docVisual.drawableRes != null
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (useCleanCustomDoc) Color.Transparent else docVisual.containerColor,
                border = if (useCleanCustomDoc) null else BorderStroke(0.8.dp, docVisual.borderColor),
                modifier = Modifier.size(44.dp),
            ) {
                if (docVisual.drawableRes != null) {
                    Box(contentAlignment = Alignment.Center) {
                        Image(
                            painter = androidx.compose.ui.res.painterResource(id = docVisual.drawableRes),
                            contentDescription = docVisual.badgeLabel,
                            modifier = Modifier.size(40.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                } else if (thumbnailBitmap != null) {
                    Image(
                        bitmap = thumbnailBitmap!!.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = docVisual.icon,
                            contentDescription = docVisual.badgeLabel,
                            tint = docVisual.tint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name.substringBeforeLast('.', file.name),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 16.sp,
                        letterSpacing = 0.1.sp
                    ),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "$formattedDateTime   ${formatFileSize(file.size)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        HorizontalDivider(
            thickness = 0.6.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            modifier = Modifier.padding(start = if (isSelectionMode) 108.dp else 74.dp, end = 16.dp)
        )
        }
    }
}

/**
 * 2-Column Grid View Card.
 */
@Composable
fun GridPdfFileCard(
    file: PdfFileItem,
    context: Context,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongClick: () -> Unit = {},
    onOpen: (File) -> Unit,
    onShare: () -> Unit,
    onSaveAs: () -> Unit = {},
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShowDetails: () -> Unit,
    onSendToTool: (String) -> Unit,
    onRemoveFromRecent: (() -> Unit)? = null,
    removeFromRecentLabel: String = "Remove from recent",
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var thumbnailBitmap by remember(file.path, file.dateModified) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(file.path, file.dateModified) {
        thumbnailBitmap = com.apusapp.utils.ThumbnailManager.getThumbnail(context, File(file.path), targetWidth = 280)
    }

    val isDark = MaterialTheme.colorScheme.surface.red < 0.3f
    val formattedDate = remember(file.dateModified) {
        java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault())
            .format(java.util.Date(file.dateModified * 1000L))
    }

    TactileCard(
        onClick = {
            if (isSelectionMode) {
                onToggleSelect()
            } else {
                onOpen(File(file.path))
            }
        },
        onLongClick = {
            if (!isSelectionMode) {
                onLongClick()
            } else {
                onToggleSelect()
            }
        },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.16f else 0.08f)
            } else {
                Color.Transparent
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = if (isSelected) {
            androidx.compose.foundation.BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        }
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            val cardContentWidth = maxWidth
            val responsiveIconSize = (cardContentWidth * 0.56f).coerceIn(58.dp, 88.dp)
            val responsiveTitleSize = (cardContentWidth.value * 0.115f).coerceIn(12.5f, 14.5f).sp
            val responsiveMetaSize = (cardContentWidth.value * 0.098f).coerceIn(11.0f, 12.5f).sp
            val gridDocVisual = rememberDocumentTypeVisual(file)
            val secondaryMetaColor = MaterialTheme.colorScheme.onBackground.copy(alpha = if (isDark) 0.62f else 0.58f)

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Clean Folded Document Icon (transparent canvas matching light/dark theme)
                Box(
                    modifier = Modifier
                        .size(responsiveIconSize + 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (gridDocVisual.drawableRes != null) {
                        Image(
                            painter = androidx.compose.ui.res.painterResource(id = gridDocVisual.drawableRes),
                            contentDescription = gridDocVisual.badgeLabel,
                            modifier = Modifier.size(responsiveIconSize),
                            contentScale = ContentScale.Fit
                        )
                    } else if (thumbnailBitmap != null) {
                        Image(
                            bitmap = thumbnailBitmap!!.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier
                                .size(responsiveIconSize)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = gridDocVisual.icon,
                            contentDescription = gridDocVisual.badgeLabel,
                            tint = gridDocVisual.tint,
                            modifier = Modifier.size(responsiveIconSize * 0.85f)
                        )
                    }

                    if (isSelectionMode) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                border = if (isSelected) null else androidx.compose.foundation.BorderStroke(
                                    1.2.dp,
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                ),
                                shadowElevation = 2.dp,
                                modifier = Modifier.size(22.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Centered File Name
                Text(
                    text = file.name.substringBeforeLast('.', file.name),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = responsiveTitleSize,
                        lineHeight = responsiveTitleSize * 1.28f,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(3.dp))

                // Centered Date
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = responsiveMetaSize,
                        lineHeight = responsiveMetaSize * 1.25f
                    ),
                    color = secondaryMetaColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Centered Size
                Text(
                    text = formatFileSize(file.size),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = responsiveMetaSize,
                        lineHeight = responsiveMetaSize * 1.25f
                    ),
                    color = secondaryMetaColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 3-Dot Context Menu with File Operations & Send to Tools.
 */
@Composable
fun PdfFileContextMenu(
    expanded: Boolean,
    file: PdfFileItem,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onSaveAs: () -> Unit = {},
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShowDetails: () -> Unit,
    onSendToTool: (String) -> Unit,
    onRemoveFromRecent: (() -> Unit)? = null,
    removeFromRecentLabel: String = "Remove from recent",
    flattenMoreTools: Boolean = false,
) {
    var showMoreTools by remember { mutableStateOf(false) }
    var isProtected by remember(file.path) { mutableStateOf(false) }

    LaunchedEffect(file.path, expanded) {
        if (!expanded) {
            showMoreTools = false
        } else if (file.fileType == "PDF") {
            withContext(Dispatchers.IO) {
                try {
                    val encrypted = try {
                        PDDocument.load(File(file.path)).use { doc ->
                            doc.isEncrypted
                        }
                    } catch (e: InvalidPasswordException) {
                        true
                    } catch (e: Exception) {
                        e.message?.contains("password", ignoreCase = true) == true ||
                        e.message?.contains("encrypted", ignoreCase = true) == true
                    }
                    withContext(Dispatchers.Main) {
                        isProtected = encrypted
                    }
                } catch (_: Exception) {
                    withContext(Dispatchers.Main) {
                        isProtected = false
                    }
                }
            }
        } else {
            isProtected = false
        }
    }

    val listMenuScrollState = androidx.compose.foundation.rememberScrollState()
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = {
            showMoreTools = false
            onDismiss()
        },
        scrollState = listMenuScrollState,
        modifier = Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.7f).dp)
    ) {
        if (flattenMoreTools || !showMoreTools) {
            if (!flattenMoreTools) {
                DropdownMenuItem(
                    text = { Text("Open") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        onDismiss()
                        onOpen()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("Save As") },
                leadingIcon = { Icon(Icons.Outlined.SaveAs, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onSaveAs()
                }
            )
            if (!flattenMoreTools) {
                DropdownMenuItem(
                    text = { Text("Share") },
                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        onDismiss()
                        onShare()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        onDismiss()
                        onRename()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text(if (flattenMoreTools) "File Info" else "Details") },
                leadingIcon = { Icon(if (flattenMoreTools) Icons.Outlined.Info else Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onShowDetails()
                }
            )
            DropdownMenuItem(
                text = { Text("Move to Private Vault") },
                leadingIcon = { Icon(com.apusapp.ui.components.ApusIcons.PrivateVault, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onSendToTool("vault")
                }
            )
            if (onRemoveFromRecent != null) {
                val isDarkMenu = MaterialTheme.colorScheme.surface.red < 0.3f
                val removeContentColor = if (isDarkMenu) Color(0xFFE3E3E6) else Color(0xFF1F2024)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = removeFromRecentLabel,
                            color = removeContentColor
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.RemoveCircleOutline,
                            contentDescription = null,
                            tint = removeContentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        onDismiss()
                        onRemoveFromRecent()
                    }
                )
            }
            if (!flattenMoreTools) {
                DropdownMenuItem(
                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(com.apusapp.ui.components.ApusIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        onDismiss()
                        onDelete()
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                DropdownMenuItem(
                    text = { Text("More", fontWeight = FontWeight.SemiBold) },
                    trailingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    onClick = {
                        showMoreTools = true
                    }
                )
            }
        }
        if (flattenMoreTools || showMoreTools) {
            if (!flattenMoreTools) {
                DropdownMenuItem(
                    text = { Text("Back", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        showMoreTools = false
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            }
            DropdownMenuItem(
                text = { Text("Compress") },
                leadingIcon = { Icon(Icons.Outlined.Compress, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    showMoreTools = false
                    onDismiss()
                    onSendToTool("compress")
                }
            )
            if (isProtected) {
                DropdownMenuItem(
                    text = { Text("Unlock") },
                    leadingIcon = { Icon(com.apusapp.ui.components.ApusIcons.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        showMoreTools = false
                        onDismiss()
                        onSendToTool("unlock")
                    }
                )
            } else {
                DropdownMenuItem(
                    text = { Text("Protect") },
                    leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        showMoreTools = false
                        onDismiss()
                        onSendToTool("protect")
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("PDF to Images") },
                leadingIcon = { Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    showMoreTools = false
                    onDismiss()
                    onSendToTool("pdf_to_images")
                }
            )
            DropdownMenuItem(
                text = { Text("Rotate") },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    showMoreTools = false
                    onDismiss()
                    onSendToTool("rotate")
                }
            )
            DropdownMenuItem(
                text = { Text("Split") },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CallSplit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    showMoreTools = false
                    onDismiss()
                    onSendToTool("split")
                }
            )
            DropdownMenuItem(
                text = { Text("Delete / Remove Pages") },
                leadingIcon = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    showMoreTools = false
                    onDismiss()
                    onSendToTool("delete_pages")
                }
            )
            DropdownMenuItem(
                text = { Text("Print") },
                leadingIcon = { Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    showMoreTools = false
                    onDismiss()
                    onSendToTool("print")
                }
            )
        }
    }
}

/**
 * Shimmer Loading Placeholder Card (List View).
 */
@Composable
fun ShimmerFilePlaceholder() {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer_alpha"
    )
    val shimmerColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha * 0.22f)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(shimmerColor)
            )
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(shimmerColor)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.4f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(shimmerColor)
                )
            }
        }
    }
}

/**
 * 2-Column Grid Shimmer Loading Placeholder Row.
 */
@Composable
fun ShimmerGridRowPlaceholder() {
    val transition = rememberInfiniteTransition(label = "shimmer_grid")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer_grid_alpha"
    )
    val shimmerColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha * 0.22f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        repeat(3) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(shimmerColor)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(shimmerColor)
                )
                Spacer(modifier = Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(shimmerColor)
                )
            }
        }
    }
}

@Composable
private fun SelectionBottomBarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 58.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (enabled && isPressed) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                else Color.Transparent
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = {
                    com.apusapp.utils.HapticManager.light()
                    onClick()
                }
            )
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Rename PDF Dialog.
 */
@Composable
fun RenamePdfDialog(
    file: File,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val ext = file.extension.lowercase()
    val dotExt = if (ext.isNotBlank()) ".$ext" else ""
    val titleLabel = when (ext) {
        "pdf" -> "Rename PDF"
        "doc", "docx" -> "Rename DOC"
        "xls", "xlsx", "csv" -> "Rename ${ext.uppercase()}"
        "ppt", "pptx" -> "Rename ${ext.uppercase()}"
        else -> if (ext.isNotBlank()) "Rename ${ext.uppercase()}" else "Rename File"
    }
    var nameInput by remember(file.path) { mutableStateOf(file.nameWithoutExtension) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleLabel, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    text = "Enter a new name for this document:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    suffix = if (dotExt.isNotEmpty()) ({ Text(dotExt) }) else null,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (nameInput.isNotBlank()) {
                        onConfirm(nameInput.trim())
                    }
                }
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Delete Confirmation Dialog.
 */
@Composable
fun DeletePdfDialog(
    file: File,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    com.apusapp.ui.components.MoveToRecycleBinDialog(
        title = "Move to Recycle Bin?",
        fileName = file.name,
        description = "Items in Recycle Bin are kept for 30 days before permanent deletion.",
        confirmText = "Move to Bin",
        cancelText = "Cancel",
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

/**
 * PDF Details / File Info Dialog.
 */
@Composable
fun PdfDetailsDialog(
    fileItem: PdfFileItem,
    onDismiss: () -> Unit,
    onMetadataUpdated: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var metadata by remember { mutableStateOf<com.apusapp.utils.PdfMetadata?>(null) }
    var isLoadingMeta by remember { mutableStateOf(true) }
    var showEditMetadataDialog by remember { mutableStateOf(false) }

    LaunchedEffect(fileItem.path) {
        isLoadingMeta = true
        metadata = com.apusapp.utils.PdfHelper.getPdfMetadata(File(fileItem.path))
        isLoadingMeta = false
    }

    if (showEditMetadataDialog && metadata != null) {
        EditPdfMetadataDialog(
            file = File(fileItem.path),
            currentMetadata = metadata!!,
            onDismiss = { showEditMetadataDialog = false },
            onSaved = { updatedFile ->
                showEditMetadataDialog = false
                Toast.makeText(context, "Metadata saved successfully", Toast.LENGTH_SHORT).show()
                scope.launch {
                    metadata = com.apusapp.utils.PdfHelper.getPdfMetadata(updatedFile)
                }
                onMetadataUpdated()
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        },
        title = { Text("Document Details", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailRow(label = "File Name", value = fileItem.name)
                val pCount = metadata?.pageCount?.takeIf { it > 0 } ?: fileItem.pageCount
                if (pCount != null && pCount > 0) {
                    DetailRow(label = "Page Count", value = "$pCount ${if (pCount == 1) "Page" else "Pages"}")
                }
                DetailRow(label = "File Size", value = "${formatFileSize(fileItem.size)} (${fileItem.size} bytes)")
                metadata?.pdfVersion?.takeIf { it.isNotBlank() }?.let {
                    DetailRow(label = "PDF Version", value = it)
                }
                if (metadata?.isEncrypted == true) {
                    DetailRow(label = "Security", value = "Password Encrypted 🔒")
                }
                metadata?.title?.takeIf { it.isNotBlank() }?.let {
                    DetailRow(label = "Title", value = it)
                }
                metadata?.author?.takeIf { it.isNotBlank() }?.let {
                    DetailRow(label = "Author", value = it)
                }
                metadata?.subject?.takeIf { it.isNotBlank() }?.let {
                    DetailRow(label = "Subject", value = it)
                }
                metadata?.keywords?.takeIf { it.isNotBlank() }?.let {
                    DetailRow(label = "Keywords", value = it)
                }
                DetailRow(label = "Modified", value = PdfHelper.formatRelativeDate(fileItem.dateModified))

                // Storage Path with 1-tap Copy
                Column {
                    Text(
                        text = "Storage Path",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = fileItem.path,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("PDF Path", fileItem.path)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Path copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy Path", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (metadata != null && metadata?.isEncrypted == false) {
                    OutlinedButton(onClick = { showEditMetadataDialog = true }) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Edit Metadata")
                    }
                }
                Button(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    )
}

@Composable
fun EditPdfMetadataDialog(
    file: File,
    currentMetadata: com.apusapp.utils.PdfMetadata,
    onDismiss: () -> Unit,
    onSaved: (File) -> Unit
) {
    var title by remember { mutableStateOf(currentMetadata.title) }
    var author by remember { mutableStateOf(currentMetadata.author) }
    var subject by remember { mutableStateOf(currentMetadata.subject) }
    var keywords by remember { mutableStateOf(currentMetadata.keywords) }
    var isSaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        icon = {
            Icon(Icons.Outlined.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        title = { Text("Edit Document Metadata", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("Author") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("Subject") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { keywords = it },
                    label = { Text("Keywords (comma separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    isSaving = true
                    scope.launch {
                        val res = com.apusapp.utils.PdfHelper.updatePdfMetadata(
                            file = file,
                            title = title.trim(),
                            author = author.trim(),
                            subject = subject.trim(),
                            keywords = keywords.trim()
                        )
                        isSaving = false
                        res.fold(
                            onSuccess = { onSaved(it) },
                            onFailure = { /* handled by caller */ }
                        )
                    }
                },
                enabled = !isSaving
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Sort Options Dialog / Sheet.
 */
@Composable
fun PdfSortBottomSheetDialog(
    currentSort: PdfSortOption,
    onSortSelected: (PdfSortOption) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort Documents", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PdfSortOption.entries.forEach { option ->
                    val isSelected = currentSort == option
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSortSelected(option) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = option.title,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

/**
 * Screen 3: Tools / All PDF Tools
 */
@Composable
fun ToolsContent(
    allTools: List<UtilityToolItem>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    languageViewModel: LanguageViewModel,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val toolsPrefs = remember { context.getSharedPreferences("tools_prefs", Context.MODE_PRIVATE) }
    var isToolsGridView by rememberSaveable { mutableStateOf(toolsPrefs.getBoolean("tools_grid_view", true)) }
    var isToolsSearchFocused by remember { mutableStateOf(false) }

    BackHandler(enabled = isToolsSearchFocused || searchQuery.isNotEmpty()) {
        if (isToolsSearchFocused) {
            focusManager.clearFocus()
        } else if (searchQuery.isNotEmpty()) {
            onSearchChange("")
        }
    }

    val filteredTools = remember(searchQuery, allTools) {
        if (searchQuery.isEmpty()) allTools
        else allTools.filter { it.title.contains(searchQuery, ignoreCase = true) || it.description.contains(searchQuery, ignoreCase = true) }
    }

    val spotlightTools = remember(filteredTools) {
        val scan = filteredTools.firstOrNull { it.id == "scan_pdf" }
        val wordToPdf = filteredTools.firstOrNull { it.id == "word_to_pdf" }
        listOfNotNull(scan, wordToPdf)
    }

    // Categorized Tools mapping (ordered per category)
    val organizeIds = remember { listOf("merge_pdf", "split_pdf", "compress_pdf", "rotate_pdf", "delete_pages") }
    val convertFromPdfIds = remember { listOf("pdf_to_images", "pdf_to_word") }
    val convertToPdfIds = remember { listOf("image_to_pdf", "excel_to_pdf", "ppt_to_pdf") }
    val securityIds = remember { listOf("protect_pdf", "unlock_pdf") }

    val organizeTools = remember(filteredTools) { organizeIds.mapNotNull { id -> filteredTools.firstOrNull { it.id == id } } }
    val convertFromPdfTools = remember(filteredTools) { convertFromPdfIds.mapNotNull { id -> filteredTools.firstOrNull { it.id == id } } }
    val convertToPdfTools = remember(filteredTools) { convertToPdfIds.mapNotNull { id -> filteredTools.firstOrNull { it.id == id } } }
    val securityTools = remember(filteredTools) { securityIds.mapNotNull { id -> filteredTools.firstOrNull { it.id == id } } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = languageViewModel.getString("tab_tools"),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                )
                Surface(
                    onClick = {
                        isToolsGridView = !isToolsGridView
                        toolsPrefs.edit().putBoolean("tools_grid_view", isToolsGridView).apply()
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isToolsGridView) {
                            Icon(
                                painter = painterResource(R.drawable.ic_list_view_bold),
                                contentDescription = "Switch to List View",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.GridView,
                                contentDescription = "Switch to Grid View",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        // Pill Search Bar
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(languageViewModel.getString("search_tools_placeholder")) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = languageViewModel.getString("clear_search"), modifier = Modifier.size(18.dp))
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isToolsSearchFocused = it.isFocused },
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                ),
                singleLine = true,
            )
        }

        if (searchQuery.isNotEmpty()) {
            // Flat list when searching
            item {
                Text(
                    text = "${languageViewModel.getString("matching_tools")} (${filteredTools.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (filteredTools.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SearchOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = languageViewModel.getString("no_tools_found"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = languageViewModel.getString("no_tools_found_desc"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(onClick = { onSearchChange("") }) {
                            Text(languageViewModel.getString("clear_search"))
                        }
                    }
                }
            } else {
                item {
                    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
                    val toolGridColumns = when {
                        screenWidthDp >= 840 -> 4
                        screenWidthDp >= 600 -> 3
                        else -> 2
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (isToolsGridView) {
                            for (row in filteredTools.chunked(toolGridColumns)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(androidx.compose.foundation.layout.IntrinsicSize.Max),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    for (tool in row) {
                                        ToolsGridCard(
                                            tool = tool,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                            isFullWidth = false
                                        )
                                    }
                                    repeat(toolGridColumns - row.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            ToolsGroupedListCard(tools = filteredTools)
                        }
                    }
                }
            }
        } else {
            // Hero Quick Actions Spotlight
            if (spotlightTools.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(androidx.compose.foundation.layout.IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        spotlightTools.forEach { tool ->
                            ToolHeroSpotlightCard(
                                tool = tool,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            }

            // Categorized Sections
            if (organizeTools.isNotEmpty()) {
                item {
                    ToolsCategorySection(
                        title = "Organize PDF",
                        icon = com.apusapp.ui.components.ApusIcons.CategoryOrganize,
                        tools = organizeTools,
                        isGridView = isToolsGridView
                    )
                }
            }

            if (convertFromPdfTools.isNotEmpty()) {
                item {
                    ToolsCategorySection(
                        title = "Convert from PDF",
                        icon = com.apusapp.ui.components.ApusIcons.CategoryConvertFrom,
                        tools = convertFromPdfTools,
                        isGridView = isToolsGridView
                    )
                }
            }

            if (convertToPdfTools.isNotEmpty()) {
                item {
                    ToolsCategorySection(
                        title = "Convert to PDF",
                        icon = com.apusapp.ui.components.ApusIcons.CategoryConvertTo,
                        tools = convertToPdfTools,
                        isGridView = isToolsGridView
                    )
                }
            }

            if (securityTools.isNotEmpty()) {
                item {
                    ToolsCategorySection(
                        title = "PDF Security",
                        icon = com.apusapp.ui.components.ApusIcons.CategorySecurity,
                        tools = securityTools,
                        isGridView = isToolsGridView
                    )
                }
            }
        }
    }
}

@Composable
fun ToolsCategorySection(
    title: String,
    icon: ImageVector,
    tools: List<UtilityToolItem>,
    isGridView: Boolean = false
) {
    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val toolGridColumns = when {
        screenWidthDp >= 840 -> 4
        screenWidthDp >= 600 -> 3
        else -> 2
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                fontWeight = FontWeight.Bold,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isGridView) {
                for (row in tools.chunked(toolGridColumns)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(androidx.compose.foundation.layout.IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for (tool in row) {
                            ToolsGridCard(
                                tool = tool,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                isFullWidth = false
                            )
                        }
                        repeat(toolGridColumns - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else {
                ToolsGroupedListCard(tools = tools)
            }
        }
    }
}

@Composable
private fun rememberToolGradientColors(toolId: String): Pair<Color, Color> {
    val primary = MaterialTheme.colorScheme.primary
    return remember(toolId, primary) {
        when (toolId) {
            "scan_pdf" -> Color(0xFFFF6B4A) to Color(0xFFE11D48)
            "merge_pdf" -> Color(0xFF6366F1) to Color(0xFF4338CA)
            "compress_pdf" -> Color(0xFF14B8A6) to Color(0xFF0F766E)
            "split_pdf" -> Color(0xFF38BDF8) to Color(0xFF0284C7)
            "rotate_pdf" -> Color(0xFF60A5FA) to Color(0xFF2563EB)
            "delete_pages" -> Color(0xFFFB7185) to Color(0xFFDC2626)
            "image_to_pdf" -> Color(0xFF34D399) to Color(0xFF059669)
            "pdf_to_images" -> Color(0xFFFBBF24) to Color(0xFFD97706)
            "pdf_to_word", "word_to_pdf" -> Color(0xFF3B82F6) to Color(0xFF1D4ED8)
            "excel_to_pdf" -> Color(0xFF22C55E) to Color(0xFF15803D)
            "ppt_to_pdf" -> Color(0xFFFB923C) to Color(0xFFEA580C)
            "pdf_to_text" -> Color(0xFF0EA5E9) to Color(0xFF0369A1)
            "protect_pdf" -> Color(0xFFA78BFA) to Color(0xFF7C3AED)
            "unlock_pdf" -> Color(0xFFF472B6) to Color(0xFFDB2777)
            else -> primary to primary
        }
    }
}

@Composable
private fun ToolHeroSpotlightCard(
    tool: UtilityToolItem,
    modifier: Modifier = Modifier
) {
    val (gradStart, gradEnd) = rememberToolGradientColors(tool.id)
    TactileCard(
        onClick = { tool.onClick() },
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = null
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        colors = listOf(gradStart, gradEnd)
                    )
                )
        ) {
            // Decorative translucent circles for depth
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 22.dp, y = (-22).dp)
                    .size(92.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 12.dp, y = 26.dp)
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = tool.icon,
                                contentDescription = tool.title,
                                tint = Color.White,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.20f),
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Column {
                    Text(
                        text = tool.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = tool.description,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        ),
                        color = Color.White.copy(alpha = 0.86f),
                        minLines = 2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolsGroupedListCard(tools: List<UtilityToolItem>) {
    val isDark = MaterialTheme.colorScheme.surface.red < 0.3f
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (isDark) MaterialTheme.colorScheme.surfaceContainer else Color.White,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = androidx.compose.foundation.BorderStroke(
            0.75.dp,
            if (isDark) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            else Color(0xFFE8ECF2)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            tools.forEachIndexed { index, tool ->
                val (gradStart, gradEnd) = rememberToolGradientColors(tool.id)
                val iconBrush = remember(gradStart, gradEnd) {
                    androidx.compose.ui.graphics.Brush.linearGradient(colors = listOf(gradStart, gradEnd))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                            tool.onClick()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(iconBrush),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = tool.icon,
                            contentDescription = tool.title,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tool.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = tool.description,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (index < tools.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 68.dp, end = 14.dp),
                        thickness = 0.6.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                }
            }
        }
    }
}

@Composable
fun ToolsGridCard(tool: UtilityToolItem, modifier: Modifier = Modifier, isFullWidth: Boolean = false) {
    val isDark = MaterialTheme.colorScheme.surface.red < 0.3f
    val (gradStart, gradEnd) = rememberToolGradientColors(tool.id)
    val iconBrush = remember(gradStart, gradEnd) {
        androidx.compose.ui.graphics.Brush.linearGradient(colors = listOf(gradStart, gradEnd))
    }

    TactileCard(
        onClick = { tool.onClick() },
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDark) MaterialTheme.colorScheme.surfaceContainer else Color.White
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 2.dp),
        border = androidx.compose.foundation.BorderStroke(
            0.6.dp,
            if (isDark) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            else Color(0xFFE5E9F0)
        ),
    ) {
        if (isFullWidth) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(iconBrush),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = tool.title,
                        tint = Color.White,
                        modifier = Modifier.size(23.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tool.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tool.description,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = gradStart.copy(alpha = if (isDark) 0.18f else 0.10f),
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = gradStart,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                // Subtle corner radial tint glow
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 18.dp, y = (-18).dp)
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(gradStart.copy(alpha = if (isDark) 0.10f else 0.065f))
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.Start,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(iconBrush),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = tool.icon,
                                contentDescription = tool.title,
                                tint = Color.White,
                                modifier = Modifier.size(23.dp),
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = gradStart.copy(alpha = if (isDark) 0.18f else 0.10f),
                            modifier = Modifier.size(24.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = gradStart,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Column {
                        Text(
                            text = tool.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = tool.description,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            minLines = 2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Screen 5: Settings (Design Screen 5)
 */
@Composable
fun SettingsContent(
    themeViewModel: ThemeViewModel,
    languageViewModel: LanguageViewModel,
    onOpenLanguageScreen: () -> Unit = {},
    onOpenSaveLocationScreen: () -> Unit = {},
    onOpenPrivacyScreen: () -> Unit = {},
    onOpenAboutScreen: () -> Unit = {},
    onOpenAppLockVerify: () -> Unit = {},
    onOpenAppLockSettings: () -> Unit = {},
    onPrintDocument: () -> Unit = {},
    onClearRecent: () -> Unit = {}
) {
    val context = LocalContext.current
    var showClearRecentConfirm by remember { mutableStateOf(false) }

    if (showClearRecentConfirm) {
        com.apusapp.ui.components.ClearRecentFilesDialog(
            title = languageViewModel.getString("clear_recent_title"),
            description = languageViewModel.getString("clear_recent_desc"),
            confirmText = languageViewModel.getString("btn_clear"),
            cancelText = languageViewModel.getString("btn_cancel"),
            onDismiss = {
                com.apusapp.utils.HapticManager.light()
                showClearRecentConfirm = false
            },
            onConfirm = {
                com.apusapp.utils.HapticManager.light()
                showClearRecentConfirm = false
                onClearRecent()
                Toast.makeText(
                    context,
                    languageViewModel.getString("recent_cleared_toast"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }
    val activity = context as? android.app.Activity
    val themeMode by themeViewModel.themeMode.collectAsState()
    val currentLanguage by languageViewModel.currentLanguage.collectAsState()
    val isHapticEnabled by com.apusapp.utils.HapticManager.isHapticEnabledFlow.collectAsState()
    val currentSaveLoc by com.apusapp.utils.StorageLocationManager.currentLocationFlow.collectAsState()
    val currentSaveLocationName by com.apusapp.utils.StorageLocationManager.folderDisplayNameFlow.collectAsState()
    val lockType by com.apusapp.utils.AppLockManager.lockTypeFlow.collectAsState()
    val isPrivacyShieldEnabled by com.apusapp.utils.AppLockManager.isPrivacyShieldEnabledFlow.collectAsState()
    val isShutterSoundEnabled by com.apusapp.utils.ScannerSettingsManager.isShutterSoundEnabledFlow.collectAsState()
    val isAutoEdgeDetectionEnabled by com.apusapp.utils.ScannerSettingsManager.autoEdgeDetectionFlow.collectAsState()

    val packageInfo = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (e: Exception) {
            null
        }
    }
    val versionName = packageInfo?.versionName ?: "1.0.0"
    val versionCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
        packageInfo?.longVersionCode ?: 102L
    } else {
        @Suppress("DEPRECATION")
        packageInfo?.versionCode?.toLong() ?: 102L
    }


    var showPinSetupDialog by remember { mutableStateOf(false) }
    var showContactDevDialog by remember { mutableStateOf(false) }
    var showBugReportDialog by remember { mutableStateOf(false) }

    if (showContactDevDialog) {
        com.apusapp.ui.components.ContactDeveloperDialog(
            versionName = versionName,
            languageViewModel = languageViewModel,
            onDismiss = { showContactDevDialog = false }
        )
    }

    if (showBugReportDialog) {
        com.apusapp.ui.components.BugReportDialog(
            versionName = versionName,
            versionCode = versionCode,
            languageViewModel = languageViewModel,
            onDismiss = { showBugReportDialog = false }
        )
    }

    if (showPinSetupDialog) {
        com.apusapp.ui.components.PinSetupDialog(
            languageViewModel = languageViewModel,
            targetLength = 4,
            onPinSetSuccess = { lengthSet ->
                showPinSetupDialog = false
                val newLockType = if (lengthSet == 6) {
                    com.apusapp.utils.AppLockType.PIN_6
                } else {
                    com.apusapp.utils.AppLockType.PIN_4
                }
                com.apusapp.utils.AppLockManager.setLockType(context, newLockType)
            },
            onDismiss = { showPinSetupDialog = false }
        )
    }

    val isDark = MaterialTheme.colorScheme.surface.red < 0.3f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Header
        Text(
            text = languageViewModel.getString("settings_title"),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 2.dp),
        )

        // Top Brand Showcase Card
        TactileCard(
            onClick = onOpenAboutScreen,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 2.dp),
            border = null
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            colors = listOf(Color(0xFFFF6B4A), Color(0xFFE11D48))
                        )
                    )
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 24.dp, y = (-24).dp)
                        .size(110.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.13f))
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 12.dp, y = 32.dp)
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(13.dp),
                        color = Color.White,
                        border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.65f)),
                        shadowElevation = 2.dp,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.apus_icon_clean),
                            contentDescription = "Apus Logo",
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(5.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Apus Document Studio",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "100% Offline • Private & Ad-Free",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // App Settings Group
        SettingsGroupCard(title = languageViewModel.getString("settings_app")) {
            val effectiveThemeMode = if (themeMode == ThemeMode.SCHEDULED) ThemeMode.SYSTEM else themeMode
            val themeOptions = listOf(
                Triple(ThemeMode.SYSTEM, "System", Icons.Outlined.BrightnessAuto),
                Triple(ThemeMode.LIGHT, "Light", Icons.Outlined.LightMode),
                Triple(ThemeMode.DARK, "Dark", Icons.Outlined.DarkMode),
            )

            // Appearance & Inline Theme Segmented Selector
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SettingsGradientBadge(
                        icon = Icons.Outlined.DarkMode,
                        gradStart = Color(0xFF6366F1),
                        gradEnd = Color(0xFF4338CA)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Appearance",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when (effectiveThemeMode) {
                                ThemeMode.LIGHT -> "Light mode"
                                ThemeMode.DARK -> "Dark mode"
                                else -> "System Default Theme"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isDark) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f) else Color(0xFFF3F5F8),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        themeOptions.forEach { (mode, label, icon) ->
                            val selected = effectiveThemeMode == mode
                            Surface(
                                onClick = {
                                    com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                                    themeViewModel.setThemeMode(mode)
                                },
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) {
                                    if (isDark) MaterialTheme.colorScheme.primary else Color.White
                                } else Color.Transparent,
                                shadowElevation = if (selected && !isDark) 1.dp else 0.dp,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) {
                                            if (isDark) Color.White else MaterialTheme.colorScheme.primary
                                        } else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            if (isDark) Color.White else MaterialTheme.colorScheme.onBackground
                                        } else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            SettingsInsetDivider()

            SettingsSwitchRowItem(
                icon = Icons.Outlined.Vibration,
                label = languageViewModel.getString("settings_haptic"),
                subtitle = languageViewModel.getString("settings_haptic_sub"),
                checked = isHapticEnabled,
                gradStart = Color(0xFF14B8A6),
                gradEnd = Color(0xFF0D9488),
                onCheckedChange = { isEnabled ->
                    com.apusapp.utils.HapticManager.setHapticEnabled(context, isEnabled)
                    com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                }
            )

            SettingsInsetDivider()

            SettingsRowItem(
                icon = Icons.Outlined.Language,
                label = languageViewModel.getString("settings_language"),
                subtitle = "${currentLanguage.nativeName} (${currentLanguage.englishName})",
                gradStart = Color(0xFF3B82F6),
                gradEnd = Color(0xFF1D4ED8),
                onClick = onOpenLanguageScreen,
            )

            SettingsInsetDivider()

            SettingsRowItem(
                icon = com.apusapp.ui.components.ApusIcons.ClearRecent,
                label = languageViewModel.getString("settings_clear_recent"),
                subtitle = languageViewModel.getString("settings_clear_recent_sub"),
                gradStart = Color(0xFFF59E0B),
                gradEnd = Color(0xFFD97706),
                onClick = { showClearRecentConfirm = true },
            )
        }

        // Scanner & Camera Settings Group
        SettingsGroupCard(title = languageViewModel.getString("settings_scanner_camera")) {
            SettingsSwitchRowItem(
                icon = Icons.AutoMirrored.Outlined.VolumeUp,
                label = languageViewModel.getString("settings_shutter_sound"),
                subtitle = languageViewModel.getString("settings_shutter_sound_sub"),
                checked = isShutterSoundEnabled,
                gradStart = Color(0xFF38BDF8),
                gradEnd = Color(0xFF0284C7),
                onCheckedChange = { isEnabled ->
                    com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                    com.apusapp.utils.ScannerSettingsManager.setShutterSoundEnabled(context, isEnabled)
                }
            )

            SettingsInsetDivider()

            SettingsSwitchRowItem(
                icon = Icons.Outlined.Crop,
                label = languageViewModel.getString("settings_auto_edge"),
                subtitle = languageViewModel.getString("settings_auto_edge_sub"),
                checked = isAutoEdgeDetectionEnabled,
                gradStart = Color(0xFF34D399),
                gradEnd = Color(0xFF059669),
                onCheckedChange = { isEnabled ->
                    com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                    com.apusapp.utils.ScannerSettingsManager.setAutoEdgeDetection(context, isEnabled)
                }
            )
        }

        // Storage Group
        SettingsGroupCard(title = languageViewModel.getString("settings_storage")) {
            SettingsRowItem(
                icon = Icons.Outlined.FolderSpecial,
                label = languageViewModel.getString("settings_save_location"),
                subtitle = currentSaveLocationName,
                gradStart = Color(0xFFFB923C),
                gradEnd = Color(0xFFEA580C),
                onClick = onOpenSaveLocationScreen,
            )

            SettingsInsetDivider()

            SettingsRowItem(
                icon = Icons.Outlined.Print,
                label = "Print",
                subtitle = "Print wirelessly to any Wi-Fi printer",
                gradStart = Color(0xFF6366F1),
                gradEnd = Color(0xFF4338CA),
                onClick = onPrintDocument,
            )
        }

        // Privacy & Security Group
        SettingsGroupCard(title = languageViewModel.getString("settings_privacy")) {
            val isLockActive = lockType != com.apusapp.utils.AppLockType.NONE
            val lockSubtitle = when (lockType) {
                com.apusapp.utils.AppLockType.NONE -> languageViewModel.getString("lock_type_none")
                com.apusapp.utils.AppLockType.PIN_4 -> languageViewModel.getString("lock_type_pin_4")
                com.apusapp.utils.AppLockType.PIN_6 -> languageViewModel.getString("lock_type_pin_6")
                com.apusapp.utils.AppLockType.PATTERN -> languageViewModel.getString("lock_type_pattern")
                com.apusapp.utils.AppLockType.BIOMETRIC_OR_PIN -> languageViewModel.getString("lock_type_bio_pin")
                com.apusapp.utils.AppLockType.DEVICE_CREDENTIAL -> languageViewModel.getString("lock_type_device")
            }

            SettingsRowItem(
                icon = com.apusapp.ui.components.ApusIcons.CategorySecurity,
                label = languageViewModel.getString("settings_app_lock"),
                subtitle = lockSubtitle,
                gradStart = Color(0xFFA78BFA),
                gradEnd = Color(0xFF7C3AED),
                onClick = {
                    if (isLockActive) {
                        onOpenAppLockVerify()
                    } else {
                        onOpenAppLockSettings()
                    }
                },
            )

            SettingsInsetDivider()

            SettingsSwitchRowItem(
                icon = Icons.Outlined.VisibilityOff,
                label = "Anti-Peep Privacy Shield",
                subtitle = "Hides preview in app switcher & blocks captures",
                checked = isPrivacyShieldEnabled,
                gradStart = Color(0xFFFB7185),
                gradEnd = Color(0xFFE11D48),
                onCheckedChange = { isEnabled ->
                    com.apusapp.utils.AppLockManager.setPrivacyShieldEnabled(activity, isEnabled)
                    com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                }
            )

            SettingsInsetDivider()

            SettingsRowItem(
                icon = Icons.Outlined.PrivacyTip,
                label = languageViewModel.getString("settings_privacy_terms"),
                subtitle = languageViewModel.getString("settings_privacy_terms_sub"),
                gradStart = Color(0xFF2DD4BF),
                gradEnd = Color(0xFF0F766E),
                onClick = onOpenPrivacyScreen,
            )
        }

        // About & Support Group
        SettingsGroupCard(title = languageViewModel.getString("settings_support_group")) {
            SettingsRowItem(
                icon = Icons.Outlined.Info,
                label = languageViewModel.getString("settings_about"),
                subtitle = "Apus v$versionName (Build $versionCode)",
                gradStart = Color(0xFFFF6B4A),
                gradEnd = Color(0xFFE11D48),
                onClick = onOpenAboutScreen,
            )

            SettingsInsetDivider()

            SettingsRowItem(
                icon = Icons.Outlined.Share,
                label = languageViewModel.getString("settings_share_app"),
                subtitle = languageViewModel.getString("settings_share_app_sub"),
                gradStart = Color(0xFF22C55E),
                gradEnd = Color(0xFF15803D),
                onClick = {
                    val sendIntent = Intent().apply {
                        action = Intent.ACTION_SEND
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "Check out Apus - All-in-one offline PDF tools for Android! Merge, Compress, Scan, E-Sign and Protect PDFs safely: https://github.com/alok706175/Apus"
                        )
                        type = "text/plain"
                    }
                    val shareIntent = Intent.createChooser(sendIntent, "Share Apus")
                    context.startActivity(shareIntent)
                },
            )

            SettingsInsetDivider()

            SettingsRowItem(
                icon = Icons.Outlined.Email,
                label = languageViewModel.getString("settings_contact_dev"),
                subtitle = languageViewModel.getString("settings_contact_dev_sub"),
                gradStart = Color(0xFF60A5FA),
                gradEnd = Color(0xFF2563EB),
                onClick = { showContactDevDialog = true },
            )

            SettingsInsetDivider()

            SettingsRowItem(
                icon = Icons.Outlined.BugReport,
                label = languageViewModel.getString("settings_bug_report"),
                subtitle = languageViewModel.getString("settings_bug_report_sub"),
                gradStart = Color(0xFFF472B6),
                gradEnd = Color(0xFFDB2777),
                onClick = { showBugReportDialog = true },
            )
        }
    }
}

@Composable
private fun SettingsGradientBadge(
    icon: ImageVector,
    gradStart: Color,
    gradEnd: Color
) {
    val brush = remember(gradStart, gradEnd) {
        androidx.compose.ui.graphics.Brush.linearGradient(colors = listOf(gradStart, gradEnd))
    }
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(brush),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsInsetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 64.dp, end = 14.dp),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    )
}

@Composable
fun SettingsGroupCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val isDark = MaterialTheme.colorScheme.surface.red < 0.3f
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = if (isDark) MaterialTheme.colorScheme.surfaceContainer else Color.White,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = androidx.compose.foundation.BorderStroke(
                0.75.dp,
                if (isDark) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                else Color(0xFFE8ECF2)
            ),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content,
            )
        }
    }
}

@Composable
fun SettingsRowItem(
    icon: ImageVector,
    label: String,
    subtitle: String? = null,
    gradStart: Color = MaterialTheme.colorScheme.primary,
    gradEnd: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                com.apusapp.utils.HapticManager.performHaptic(strength = com.apusapp.utils.HapticFeedbackStrength.LIGHT)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingsGradientBadge(icon = icon, gradStart = gradStart, gradEnd = gradEnd)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsSwitchRowItem(
    icon: ImageVector,
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    gradStart: Color,
    gradEnd: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingsGradientBadge(icon = icon, gradStart = gradStart, gradEnd = gradEnd)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = gradStart),
            modifier = Modifier.graphicsLayer {
                scaleX = 0.86f
                scaleY = 0.86f
            }
        )
    }
}


@Composable
fun CompressDialog(onConfirm: (Float) -> Unit, onDismiss: () -> Unit) {
    var compressionLevel by remember { mutableFloatStateOf(0.5f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compress PDF File", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Select compression strength:", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Compression: ${(compressionLevel * 100).toInt()}%",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Slider(
                    value = compressionLevel,
                    onValueChange = { compressionLevel = it },
                    valueRange = 0.2f..0.8f,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(compressionLevel) }, shape = RoundedCornerShape(10.dp)) {
                Text("Compress Now")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun SignDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("Jane Doe") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("E-Sign PDF", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Enter signature text:", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Signature Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(name) }, enabled = name.isNotEmpty(), shape = RoundedCornerShape(10.dp)) {
                Text("Add Signature")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun RotateDialog(onRotate: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rotate PDF") },
        text = { Text("Choose rotation angle:") },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onRotate(90) }, modifier = Modifier.fillMaxWidth()) { Text("90Â° Right") }
                Button(onClick = { onRotate(180) }, modifier = Modifier.fillMaxWidth()) { Text("180Â° Flip") }
                Button(onClick = { onRotate(270) }, modifier = Modifier.fillMaxWidth()) { Text("270Â° Left") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun PasswordDialog(title: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(password) }, enabled = password.isNotEmpty(), shape = RoundedCornerShape(10.dp)) { Text("Confirm") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun WatermarkDialog(
    onConfirmText: (String) -> Unit,
    onConfirmImage: (Uri, Float) -> Unit,
    onDismiss: () -> Unit
) {
    var watermarkMode by remember { mutableStateOf(0) } // 0 = Text, 1 = Image/Logo
    var text by remember { mutableStateOf("CONFIDENTIAL") }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var imageOpacity by remember { mutableFloatStateOf(0.35f) }
    val presets = listOf("CONFIDENTIAL", "DO NOT COPY", "SAMPLE", "DRAFT", "ORIGINAL", "URGENT")

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            selectedImageUri = uri
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Add Watermark",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Segmented Selector for Mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (watermarkMode == 0) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { watermarkMode = 0 }
                    ) {
                        Text(
                            text = "Text Watermark",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (watermarkMode == 0) FontWeight.Bold else FontWeight.Normal,
                            color = if (watermarkMode == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (watermarkMode == 1) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { watermarkMode = 1 }
                    ) {
                        Text(
                            text = "Logo / Image",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (watermarkMode == 1) FontWeight.Bold else FontWeight.Normal,
                            color = if (watermarkMode == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }

                if (watermarkMode == 0) {
                    Text(
                        "Select a preset or enter custom watermark text:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Preset Chips Row 1
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.take(3).forEach { preset ->
                            val isSelected = text.equals(preset, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = if (isSelected) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                                modifier = Modifier.clickable { text = preset }
                            ) {
                                Text(
                                    text = preset,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    // Preset Chips Row 2
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.drop(3).forEach { preset ->
                            val isSelected = text.equals(preset, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = if (isSelected) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                                modifier = Modifier.clickable { text = preset }
                            ) {
                                Text(
                                    text = preset,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Watermark Text") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Live Page Preview for Text Watermark
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(12.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                repeat(4) { idx ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(if (idx == 3) 0.6f else 0.9f)
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(Color(0xFFE2E8F0))
                                    )
                                }
                            }
                            Text(
                                text = text.ifBlank { "WATERMARK" },
                                color = Color(0xFF64748B).copy(alpha = 0.42f),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 18.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.graphicsLayer { rotationZ = -25f }
                            )
                        }
                    }
                } else {
                    // Image / Logo Mode
                    if (selectedImageUri != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(12.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    repeat(4) { idx ->
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(if (idx == 3) 0.6f else 0.9f)
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(Color(0xFFE2E8F0))
                                        )
                                    }
                                }
                                AsyncImage(
                                    model = selectedImageUri,
                                    contentDescription = "Watermark Logo Preview",
                                    alpha = imageOpacity,
                                    modifier = Modifier
                                        .size(86.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { imagePicker.launch("image/*") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                    ) {
                        Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (selectedImageUri == null) "Select Logo / Image" else "Change Logo / Image")
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Watermark Opacity", style = MaterialTheme.typography.labelMedium)
                            Text("${(imageOpacity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = imageOpacity,
                            onValueChange = { imageOpacity = it },
                            valueRange = 0.1f..0.9f
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (watermarkMode == 0) {
                        onConfirmText(text.trim())
                    } else if (selectedImageUri != null) {
                        onConfirmImage(selectedImageUri!!, imageOpacity)
                    }
                },
                enabled = if (watermarkMode == 0) text.isNotBlank() else (selectedImageUri != null),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Apply Watermark")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun GrayscalePreviewDialog(
    pdfUri: Uri,
    onConfirm: (highContrast: Boolean, customName: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var previewBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var isLoadingPreview by remember { mutableStateOf(true) }
    var highContrast by remember { mutableStateOf(false) }
    var showOriginal by remember { mutableStateOf(false) }
    var outputName by remember { mutableStateOf("document_bw") }

    LaunchedEffect(pdfUri) {
        withContext(Dispatchers.IO) {
            try {
                // Resolve base name
                context.contentResolver.query(pdfUri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (c.moveToFirst() && idx >= 0) {
                        val raw = c.getString(idx).replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
                        if (raw.isNotBlank()) {
                            withContext(Dispatchers.Main) { outputName = "${raw}_bw" }
                        }
                    }
                }
                val pfd = context.contentResolver.openFileDescriptor(pdfUri, "r")
                pfd?.use { descriptor ->
                    val renderer = android.graphics.pdf.PdfRenderer(descriptor)
                    renderer.use { r ->
                        if (r.pageCount > 0) {
                            val page = r.openPage(0)
                            page.use { p ->
                                val w = 360
                                val h = ((p.height.toFloat() / p.width.toFloat().coerceAtLeast(1f)) * w).toInt().coerceIn(200, 600)
                                val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                                val canvas = android.graphics.Canvas(bmp)
                                canvas.drawColor(android.graphics.Color.WHITE)
                                p.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                withContext(Dispatchers.Main) { previewBitmap = bmp }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                withContext(Dispatchers.Main) { isLoadingPreview = false }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { previewBitmap?.recycle() }
    }

    val grayscaleFilter = remember(showOriginal, highContrast) {
        if (showOriginal) null
        else {
            val matrix = androidx.compose.ui.graphics.ColorMatrix().apply {
                setToSaturation(0f)
                if (highContrast) {
                    val scale = 1.35f
                    val translate = -0.15f * 255f
                    val contrast = androidx.compose.ui.graphics.ColorMatrix(
                        floatArrayOf(
                            scale, 0f, 0f, 0f, translate,
                            0f, scale, 0f, 0f, translate,
                            0f, 0f, scale, 0f, translate,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                    timesAssign(contrast)
                }
            }
            androidx.compose.ui.graphics.ColorFilter.colorMatrix(matrix)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "B&W / Ink Saver Preview",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        if (isLoadingPreview) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        } else if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap!!.asImageBitmap(),
                                contentDescription = "B&W Page Preview",
                                colorFilter = grayscaleFilter,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .clickable { showOriginal = !showOriginal }
                            ) {
                                Text(
                                    text = if (showOriginal) "Original (Tap for B&W)" else "B&W Preview (Tap for Original)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        } else {
                            Text("Preview unavailable", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { highContrast = !highContrast }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("High-Contrast Ink Saver", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text("Sharper text & lighter background for printing", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = highContrast, onCheckedChange = { highContrast = it })
                }

                OutlinedTextField(
                    value = outputName,
                    onValueChange = { outputName = it },
                    label = { Text("Output File Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(highContrast, outputName.trim().ifBlank { "document_bw" }) },
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Convert to B&W")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun TextToPdfDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Text to PDF") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Type text here...") },
                modifier = Modifier.height(180.dp),
                maxLines = 10,
                shape = RoundedCornerShape(12.dp),
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(text) }, enabled = text.isNotEmpty(), shape = RoundedCornerShape(10.dp)) { Text("Convert") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun PageIndicesDialog(title: String, onConfirm: (List<Int>) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val description = when (title) {
                    "Reorder Pages" -> "Enter page numbers sequence (e.g. 3, 1, 2):"
                    "Delete Pages" -> "Enter page numbers to remove (e.g. 1, 2):"
                    else -> "Enter page numbers to extract (e.g. 1, 2):"
                }
                Text(description, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Page Numbers") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val indices = text.split(",")
                        .asSequence()
                        .mapNotNull { it.trim().toIntOrNull()?.minus(1) }
                        .filter { it >= 0 }
                        .toList()
                    if (indices.isNotEmpty()) onConfirm(indices)
                },
                enabled = text.isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
            ) { Text("Confirm") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun StatusCards(uiState: PdfUiState, onDismiss: () -> Unit, context: Context, onOpen: (File) -> Unit) {
    when (uiState) {
        is PdfUiState.Success -> SuccessCard(state = uiState, onDismiss = onDismiss, context = context, onOpen = onOpen)
        is PdfUiState.Error -> ErrorCard(state = uiState, onDismiss = onDismiss)
        else -> {}
    }
}

@Composable
fun SearchResultsContent(
    results: List<PdfFileItem>,
    context: Context,
    onOpen: (File) -> Unit,
    onShare: (PdfFileItem) -> Unit,
    onSaveAs: (File) -> Unit = {},
    onRename: (File) -> Unit,
    onDelete: (File) -> Unit,
    onShowDetails: (PdfFileItem) -> Unit,
    onSendToTool: (String, File) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 0.dp, end = 0.dp, top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                SectionHeader(icon = Icons.Default.Description, title = "Found PDF Documents (${results.size})")
            }
        }

        if (results.isEmpty()) {
            item {
                Text(
                    text = "No matching PDF files found.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                )
            }
        } else {
            items(results, key = { it.path }) { file ->
                ListPdfFileCard(
                    file = file,
                    context = context,
                    onOpen = onOpen,
                    onShare = { onShare(file) },
                    onSaveAs = { onSaveAs(File(file.path)) },
                    onRename = { onRename(File(file.path)) },
                    onDelete = { onDelete(File(file.path)) },
                    onShowDetails = { onShowDetails(file) },
                    onSendToTool = { toolId -> onSendToTool(toolId, File(file.path)) }
                )
            }
        }
    }
}

@Composable
fun SuccessCard(state: PdfUiState.Success, onDismiss: () -> Unit, context: Context, onOpen: (File) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AnimatedSuccessCheckmark(
                        size = 30.dp,
                        circleColor = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Operation Completed!",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f),
                modifier = Modifier.padding(vertical = 4.dp),
            )

            Text(
                text = "ðŸ“„ ${state.fileName}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = "ðŸ’¾ ${formatFileSize(state.fileSizeBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = { onOpen(File(state.filePath)) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Open PDF")
                }

                OutlinedButton(
                    onClick = { sharePdfFile(context, state.filePath) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Share")
                }
            }
        }
    }
}

@Composable
fun ErrorCard(state: PdfUiState.Error, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Operation Failed",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(
                text = state.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Dismiss")
            }
        }
    }
}

@Composable
fun ProcessingDialog(loadingState: PdfUiState.Loading) {
    Dialog(onDismissRequest = {}) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(52.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 4.dp,
                )
                Text(
                    text = "Processing PDF",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = loadingState.message,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

data class UtilityToolItem(
    val id: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@Composable
fun SectionHeader(icon: ImageVector, title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun shareMultipleFiles(context: Context, files: List<File>) {
    if (files.isEmpty()) return
    try {
        val uris = ArrayList<Uri>()
        files.forEach { file ->
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            uris.add(uri)
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/pdf"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${files.size} PDFs via..."))
    } catch (e: Exception) {
        Toast.makeText(context, "Cannot share files: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

private fun sharePdfFile(context: Context, filePath: String) {
    try {
        val file = File(filePath)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share PDF via..."))
    } catch (e: Exception) {
        Toast.makeText(context, "Cannot share PDF: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.2f MB", mb)
    } else {
        String.format(Locale.US, "%.1f KB", kb)
    }
}
