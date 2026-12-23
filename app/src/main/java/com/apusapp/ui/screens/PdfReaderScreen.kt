package com.apusapp.ui.screens

import androidx.compose.foundation.lazy.items

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path as ComposePath

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.apusapp.pdf.annotations.PdfAnnotationStore
import com.apusapp.pdf.annotations.PdfStyledTextAnnotation
import com.apusapp.pdf.annotations.PdfTextMarkupAnnotation
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apusapp.data.UnlockPdfService
import com.apusapp.data.model.EncryptionStatus
import com.apusapp.ui.components.*
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.utils.HapticManager
import com.apusapp.utils.PdfHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.roundToInt

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.content.ContentValues
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.FileProvider
import com.apusapp.utils.PdfSearchMatch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class DrawStroke(
    val points: List<Offset>,
    val color: Color,
    val strokeWidthDp: Float,
    val kind: String = "PEN" // "PEN", "HIGHLIGHTER", "UNDERLINE", "STRIKETHROUGH"
)

data class PageWordBox(
    val text: String,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val lineIndex: Int = 0
)

private fun findNearestWordIndex(words: List<PageWordBox>, normX: Float, normY: Float): Int? {
    if (words.isEmpty()) return null
    val nx = normX.coerceIn(0f, 1f)
    val ny = normY.coerceIn(0f, 1f)
    var bestIdx = 0
    var bestDist = Float.MAX_VALUE
    words.forEachIndexed { idx, w ->
        val cx = nx.coerceIn(w.normLeft, w.normRight)
        val cy = ny.coerceIn(w.normTop, w.normBottom)
        val dx = cx - nx
        val dy = (cy - ny) * 1.6f
        val d = dx * dx + dy * dy
        if (d < bestDist) {
            bestDist = d
            bestIdx = idx
        }
    }
    return bestIdx
}

private fun buildSelectedText(words: List<PageWordBox>): String {
    if (words.isEmpty()) return ""
    val sb = StringBuilder()
    var prevLine = words.first().lineIndex
    words.forEachIndexed { i, w ->
        if (i > 0) {
            if (w.lineIndex != prevLine) sb.append('\n') else sb.append(' ')
        }
        sb.append(w.text)
        prevLine = w.lineIndex
    }
    return sb.toString()
}

private fun mergeSelectedWordBoxesByLine(words: List<PageWordBox>): List<PageWordBox> {
    if (words.isEmpty()) return emptyList()
    val grouped = mutableListOf<PageWordBox>()
    var cur = words.first()
    for (i in 1 until words.size) {
        val next = words[i]
        if (next.lineIndex == cur.lineIndex && next.normLeft >= cur.normLeft - 0.02f) {
            cur = cur.copy(
                text = "${cur.text} ${next.text}",
                normLeft = minOf(cur.normLeft, next.normLeft),
                normTop = minOf(cur.normTop, next.normTop),
                normRight = maxOf(cur.normRight, next.normRight),
                normBottom = maxOf(cur.normBottom, next.normBottom)
            )
        } else {
            grouped.add(cur)
            cur = next
        }
    }
    grouped.add(cur)
    return grouped
}

data class PageTextMarkup(
    val id: Long,
    val pageIndex: Int,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val kind: String, // "HIGHLIGHT", "UNDERLINE", "STRIKETHROUGH"
    val color: Color
)

private data class PageTextNote(
    val id: Long,
    val pageIndex: Int,
    val normX: Float,
    val normY: Float,
    val text: String,
    val color: Color
)

private data class PageSignaturePlacement(
    val id: Long,
    val pageIndex: Int,
    val normX: Float,
    val normY: Float,
    val signatureText: String? = null,
    val signatureBitmap: Bitmap? = null
)

enum class ExportRangeType {
    ALL_PAGES,
    CURRENT_PAGE,
    CUSTOM
}

enum class ReaderReadingMode(val label: String, val description: String) {
    NORMAL("Normal", "Default crisp white background"),
    NIGHT("Night (Invert)", "Dark background, white text for dark rooms"),
    SEPIA("Sepia (Warm Book)", "Warm amber tint like reading a real book"),
    EYE_COMFORT("Eye Comfort", "Reduced blue light and gentle contrast")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(
    file: File,
    sourceUri: android.net.Uri? = null,
    recordRecent: Boolean = true,
    onOpenPageTools: ((String, File) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activity = context as? Activity

    val handleBack: () -> Unit = {
        try {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } catch (_: Exception) {}
        onBack()
    }

    BackHandler { handleBack() }

    DisposableEffect(file) {
        onDispose {
            try {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } catch (_: Exception) {}
            if (com.apusapp.utils.VaultManager.isVaultFile(context, file)) {
                try {
                    if (file.name.startsWith("vault_preview_", ignoreCase = true) && file.exists()) {
                        file.delete()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    var activeFile by remember { mutableStateOf(file) }
    var pdfRenderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var fileDescriptor by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Password Protection State
    var isPasswordProtected by remember { mutableStateOf(false) }
    var isFileEncrypted by remember(activeFile.path) { mutableStateOf(false) }
    var enteredPassword by remember { mutableStateOf("") }
    var isPasswordVisible by remember { mutableStateOf(false) }
    var isUnlocking by remember { mutableStateOf(false) }
    var passwordError by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val horizontalListState = rememberLazyListState()

    // Zoom & Pan State
    var scale by rememberSaveable { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var showZoomIndicator by remember { mutableStateOf(false) }
    var zoomInteractionNonce by remember { mutableIntStateOf(0) }
    var doubleTapAnimJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(zoomInteractionNonce) {
        if (zoomInteractionNonce > 0) {
            showZoomIndicator = true
            delay(1200L)
            showZoomIndicator = false
        }
    }
    var showControls by remember { mutableStateOf(true) }
    var fitToScreen by rememberSaveable { mutableStateOf(false) }
    var viewRotation by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(activeFile.path) {
        doubleTapAnimJob?.cancel()
        scale = 1f
        offset = Offset.Zero
        fitToScreen = false
    }

    // UI & Search State
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchDetailedMatches by remember { mutableStateOf<List<PdfSearchMatch>>(emptyList()) }
    var currentSearchIndex by remember { mutableIntStateOf(0) }
    var isSearching by remember { mutableStateOf(false) }
    val searchHighlightRectsMap = remember { mutableStateMapOf<Int, List<android.graphics.RectF>>() }
    val readerPrefs = remember { context.getSharedPreferences("pdf_reader_prefs", Context.MODE_PRIVATE) }
    var readingMode by remember { mutableStateOf(ReaderReadingMode.NORMAL) }
    var isNightMode by remember { mutableStateOf(false) }
    var showReadingModeDialog by remember { mutableStateOf(false) }

    // 3-Dot Menu & Action Dialog States
    var showMenu by remember { mutableStateOf(false) }
    var showFileInfoDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showSaveAsImagesDialog by remember { mutableStateOf(false) }
    var selectedImageFormat by remember { mutableStateOf("PNG") }
    var exportRangeType by remember { mutableStateOf(ExportRangeType.ALL_PAGES) }
    var customRangeInput by remember { mutableStateOf("") }
    var isSavingImages by remember { mutableStateOf(false) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var signatureText by remember { mutableStateOf("Jane Doe") }
    var appliedSignature by remember { mutableStateOf<String?>(null) }
    var showJumpToPageDialog by remember { mutableStateOf(false) }
    var showTextSelectionDialog by remember { mutableStateOf(false) }

    // Freehand Pen, Highlighter, Text Markup, Notes & Signature Annotation State
    var isDrawMode by remember { mutableStateOf(false) }
    var drawTool by remember { mutableStateOf("PEN") } // "PEN", "HIGHLIGHTER", "UNDERLINE", "STRIKETHROUGH", "ERASER", "TEXT_NOTE"
    var penColor by remember { mutableStateOf(Color(0xFFE53935)) } // Default red
    var highlighterColor by remember { mutableStateOf(Color(0xFFFFEB3B)) } // Default yellow
    var penWidthDp by remember { mutableFloatStateOf(4f) }
    var highlighterWidthDp by remember { mutableFloatStateOf(22f) }
    val pageDrawings = remember { mutableStateMapOf<Int, MutableList<DrawStroke>>() }
    val pageHighlighters = remember { mutableStateMapOf<Int, MutableList<DrawStroke>>() }
    val redoDrawings = remember { mutableStateMapOf<Int, MutableList<DrawStroke>>() }
    val redoHighlighters = remember { mutableStateMapOf<Int, MutableList<DrawStroke>>() }
    val pageTextMarkups = remember(activeFile.path) { mutableStateMapOf<Int, MutableList<PageTextMarkup>>() }
    val pageStyledTexts = remember(activeFile.path) { mutableStateMapOf<Int, MutableList<PdfStyledTextAnnotation>>() }
    val pageWordBoxesCache = remember(activeFile.path) { mutableStateMapOf<Int, List<PageWordBox>>() }
    var selectedPageIndex by remember(activeFile.path) { mutableStateOf<Int?>(null) }
    var selectedWordStart by remember(activeFile.path) { mutableStateOf<Int?>(null) }
    var selectedWordEnd by remember(activeFile.path) { mutableStateOf<Int?>(null) }
    var showFontStylePanel by remember(activeFile.path) { mutableStateOf(false) }
    var selectedPageRootBounds by remember(activeFile.path) { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var readerRootBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var toolbarMeasuredSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }

    fun clearTextSelection() {
        selectedPageIndex = null
        selectedWordStart = null
        selectedWordEnd = null
        showFontStylePanel = false
        selectedPageRootBounds = null
    }

    fun persistAnnotationsNow() {
        val markupsSnapshot = pageTextMarkups.mapValues { (_, list) ->
            list.map { m ->
                val argb = (
                    ((m.color.alpha * 255f).toInt().coerceIn(0, 255).toLong() shl 24) or
                    ((m.color.red * 255f).toInt().coerceIn(0, 255).toLong() shl 16) or
                    ((m.color.green * 255f).toInt().coerceIn(0, 255).toLong() shl 8) or
                    (m.color.blue * 255f).toInt().coerceIn(0, 255).toLong()
                )
                PdfTextMarkupAnnotation(
                    id = m.id,
                    pageIndex = m.pageIndex,
                    normLeft = m.normLeft,
                    normTop = m.normTop,
                    normRight = m.normRight,
                    normBottom = m.normBottom,
                    kind = m.kind,
                    colorArgb = argb
                )
            }
        }
        val styledSnapshot = pageStyledTexts.mapValues { (_, list) -> list.toList() }
        val targetFile = activeFile
        scope.launch(Dispatchers.IO) {
            PdfAnnotationStore.saveAnnotations(context, targetFile, markupsSnapshot, styledSnapshot)
        }
    }

    LaunchedEffect(activeFile.path) {
        val bundle = PdfAnnotationStore.loadAnnotations(context, activeFile)
        pageTextMarkups.clear()
        bundle.markups.forEach { (pageIdx, items) ->
            pageTextMarkups[pageIdx] = items.map { m ->
                PageTextMarkup(
                    id = m.id,
                    pageIndex = m.pageIndex,
                    normLeft = m.normLeft,
                    normTop = m.normTop,
                    normRight = m.normRight,
                    normBottom = m.normBottom,
                    kind = m.kind,
                    color = Color(m.colorArgb)
                )
            }.toMutableList()
        }
        pageStyledTexts.clear()
        bundle.styledTexts.forEach { (pageIdx, items) ->
            pageStyledTexts[pageIdx] = items.toMutableList()
        }
    }
    val pageTextNotes = remember { mutableStateMapOf<Int, MutableList<PageTextNote>>() }
    val pageSignatures = remember { mutableStateMapOf<Int, MutableList<PageSignaturePlacement>>() }
    var savedSignatureBitmap by remember {
        mutableStateOf<Bitmap?>(
            runCatching {
                val f = File(context.filesDir, "saved_signature.png")
                if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.absolutePath) else null
            }.getOrNull()
        )
    }
    var showTextNoteDialog by remember { mutableStateOf(false) }
    var editingTextNote by remember { mutableStateOf<PageTextNote?>(null) }
    var pendingNoteTapNorm by remember { mutableStateOf(Offset(0.25f, 0.25f)) }
    var showSaveAnnotationChoiceDialog by remember { mutableStateOf(false) }
    var showPageToolsDialog by remember { mutableStateOf(false) }
    var currentDrawStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var isSavingAnnotations by remember { mutableStateOf(false) }
    var showSaveLocationDialogInReader by remember { mutableStateOf(false) }
    var showApusSaveDialogInReader by remember { mutableStateOf(false) }
    var pendingSaveAnnotationMode by remember { mutableStateOf(false) }


    if (showSaveLocationDialogInReader) {
        com.apusapp.ui.components.SaveLocationSelectionDialog(
            currentLocation = com.apusapp.utils.StorageLocationManager.getLocation(context),
            languageViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
            onLocationSelected = {
                showSaveLocationDialogInReader = false
                saveCurrentFile(context, activeFile, appliedSignature) { savedFile ->
                    activeFile = savedFile
                }
            },
            onDismiss = { showSaveLocationDialogInReader = false }
        )
    }

    // Read Aloud (TTS), Book Mode, and Document Watermarking
    var tts by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
    var isTtsActive by remember { mutableStateOf(false) }
    var isTtsSpeaking by remember { mutableStateOf(false) }
    var ttsCurrentPage by remember { mutableIntStateOf(1) }
    var isBookMode by remember { mutableStateOf(false) }
    var bookCurrentPage by remember { mutableIntStateOf(0) }
    var isHorizontalScroll by remember { mutableStateOf(readerPrefs.getBoolean("horizontal_scroll", false)) }
    var showThumbnailsSidebar by remember { mutableStateOf(false) }
    var showWatermarkDialog by remember { mutableStateOf(false) }
    var watermarkInput by remember { mutableStateOf("CONFIDENTIAL") }

    val readingProgressPrefs = remember { context.getSharedPreferences("pdf_reading_progress", Context.MODE_PRIVATE) }
    val initialSavedPage = remember(activeFile.absolutePath) {
        readingProgressPrefs.getInt("page_" + activeFile.absolutePath, 0)
    }

    val bookmarksPrefs = remember { context.getSharedPreferences("pdf_bookmarks", Context.MODE_PRIVATE) }
    var bookmarkedPages by remember(activeFile.absolutePath) {
        val saved = bookmarksPrefs.getStringSet("bm_" + activeFile.absolutePath, emptySet()) ?: emptySet()
        mutableStateOf(saved.mapNotNull { it.toIntOrNull() }.toSet())
    }
    var showBookmarksDialog by remember { mutableStateOf(false) }

    // Table of Contents (PDF Outline Tree) State
    var showTocDialog by remember { mutableStateOf(false) }
    var outlineItems by remember { mutableStateOf<List<com.apusapp.utils.PdfOutlineItem>>(emptyList()) }
    var isLoadingToc by remember { mutableStateOf(false) }

    // Text-to-Speech (Read Aloud) Engine
    DisposableEffect(context) {
        var ttsInstance: android.speech.tts.TextToSpeech? = null
        ttsInstance = android.speech.tts.TextToSpeech(context) { status ->
            if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                ttsInstance?.language = Locale.getDefault()
                tts = ttsInstance
            }
        }
        onDispose {
            try {
                ttsInstance.stop()
                ttsInstance.shutdown()
            } catch (_: Exception) {}
        }
    }

    fun speakPage(pageIdx1Based: Int) {
        ttsCurrentPage = pageIdx1Based
        scope.launch(Dispatchers.IO) {
            val text = com.apusapp.utils.PdfHelper.extractPageText(activeFile, pageIdx1Based)
            withContext(Dispatchers.Main) {
                if (text.isNotBlank()) {
                    isTtsSpeaking = true
                    tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "PDF_TTS_$pageIdx1Based")
                } else {
                    isTtsSpeaking = false
                    Toast.makeText(context, "No text detected on page $pageIdx1Based to read", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun readAloudCurrentPage() {
        if (isTtsSpeaking) {
            tts?.stop()
            isTtsSpeaking = false
            return
        }
        val curPageIdx = if (isBookMode) bookCurrentPage else listState.firstVisibleItemIndex
        isTtsActive = true
        speakPage(curPageIdx + 1)
    }

    fun loadAndShowToc() {
        showTocDialog = true
        isLoadingToc = true
        scope.launch(Dispatchers.IO) {
            val items = com.apusapp.utils.PdfHelper.extractPdfOutlines(activeFile)
            withContext(Dispatchers.Main) {
                outlineItems = items
                isLoadingToc = false
            }
        }
    }

    fun toggleBookmark(pageIndex: Int) {
        val updated = if (pageIndex in bookmarkedPages) {
            bookmarkedPages - pageIndex
        } else {
            bookmarkedPages + pageIndex
        }
        bookmarkedPages = updated
        bookmarksPrefs.edit().putStringSet("bm_" + activeFile.absolutePath, updated.map { it.toString() }.toSet()).apply()
        Toast.makeText(context, if (pageIndex in updated) "Page ${pageIndex + 1} Bookmarked" else "Bookmark Removed", Toast.LENGTH_SHORT).show()
    }
    var hasRestoredReadingPosition by remember(activeFile.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(pageCount, isLoading) {
        if (!isLoading && pageCount > 0 && !hasRestoredReadingPosition) {
            hasRestoredReadingPosition = true
            if (initialSavedPage in 1 until pageCount) {
                listState.scrollToItem(initialSavedPage)
                horizontalListState.scrollToItem(initialSavedPage)
                bookCurrentPage = initialSavedPage
                Toast.makeText(context, "Resumed reading at Page ${initialSavedPage + 1}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(
        listState.firstVisibleItemIndex,
        horizontalListState.firstVisibleItemIndex,
        isBookMode,
        isHorizontalScroll,
        bookCurrentPage
    ) {
        if (com.apusapp.utils.VaultManager.isVaultFile(context, activeFile)) return@LaunchedEffect
        val curPage = when {
            isBookMode -> bookCurrentPage
            isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
            else -> listState.firstVisibleItemIndex
        }
        if (curPage in 0 until pageCount) {
            readingProgressPrefs.edit().putInt("page_" + activeFile.absolutePath, curPage).apply()
        }
    }

    LaunchedEffect(activeFile.absolutePath) {
        if (recordRecent && !com.apusapp.utils.VaultManager.isVaultFile(context, activeFile)) {
            com.apusapp.utils.RecentFilesManager.recordFile(context, activeFile)
        }
    }

    // Save as Launcher (ACTION_CREATE_DOCUMENT)
    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destinationUri ->
        if (destinationUri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                        FileInputStream(activeFile).use { input ->
                            input.copyTo(output)
                        }
                    }
                    if (recordRecent && !com.apusapp.utils.VaultManager.isVaultFile(context, activeFile)) {
                        com.apusapp.utils.RecentFilesManager.recordFile(context, activeFile)
                    }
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
    }

    if (showPageToolsDialog && onOpenPageTools != null) {
        AlertDialog(
            onDismissRequest = { showPageToolsDialog = false },
            title = { Text("Page Tools", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple("reorder", "Organize / Reorder / Rotate / Delete", Icons.Outlined.SwapVert),
                        Triple("split", "Split / Extract Pages", Icons.Outlined.ContentCut),
                        Triple("merge", "Merge with Another PDF", Icons.AutoMirrored.Outlined.CallMerge),
                        Triple("rotate", "Rotate Pages", Icons.AutoMirrored.Outlined.RotateRight),
                        Triple("delete", "Delete Pages", Icons.Outlined.DeleteSweep)
                    ).forEach { (action, label, icon) ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showPageToolsDialog = false
                                    onOpenPageTools(action, activeFile)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPageToolsDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showSaveAnnotationChoiceDialog) {
        AlertDialog(
            onDismissRequest = { showSaveAnnotationChoiceDialog = false },
            title = { Text("Save Annotations", fontWeight = FontWeight.Bold) },
            text = { Text("Choose whether to update the current PDF or save a separate annotated copy.") },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveAnnotationChoiceDialog = false
                        isSavingAnnotations = true
                        saveCurrentFileWithAnnotations(
                            context = context,
                            file = activeFile,
                            appliedSignature = appliedSignature,
                            pageDrawings = pageDrawings,
                            pageHighlighters = pageHighlighters,
                            pageTextMarkups = pageTextMarkups,
                            pageTextNotes = pageTextNotes,
                            pageSignatures = pageSignatures,
                            customFileName = activeFile.name
                        ) { savedFile ->
                            activeFile = savedFile
                            pageDrawings.clear()
                            pageHighlighters.clear()
                            redoDrawings.clear()
                            redoHighlighters.clear()
                            pageTextMarkups.clear()
                            pageTextNotes.clear()
                            pageSignatures.clear()
                            isSavingAnnotations = false
                            isDrawMode = false
                            Toast.makeText(context, "Saved: ${savedFile.name}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = {
                            showSaveAnnotationChoiceDialog = false
                            pendingSaveAnnotationMode = true
                            showApusSaveDialogInReader = true
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Save as Copy")
                    }
                    TextButton(onClick = { showSaveAnnotationChoiceDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    if (showApusSaveDialogInReader) {
        CommonFileNameDialog(
            initialFileName = if (pendingSaveAnnotationMode) "${activeFile.nameWithoutExtension}_annotated" else activeFile.nameWithoutExtension,
            title = if (pendingSaveAnnotationMode) "Save Annotated Copy" else "Save PDF",
            confirmButtonText = "Save",
            confirmButtonIcon = Icons.Default.Save,
            onDismiss = {
                showApusSaveDialogInReader = false
                pendingSaveAnnotationMode = false
            },
            onConfirm = { finalFileName ->
                showApusSaveDialogInReader = false
                if (pendingSaveAnnotationMode) {
                    pendingSaveAnnotationMode = false
                    isSavingAnnotations = true
                    saveCurrentFileWithAnnotations(
                        context = context,
                        file = activeFile,
                        appliedSignature = appliedSignature,
                        pageDrawings = pageDrawings,
                        pageHighlighters = pageHighlighters,
                        pageTextMarkups = pageTextMarkups,
                        pageTextNotes = pageTextNotes,
                        pageSignatures = pageSignatures,
                        customFileName = finalFileName
                    ) { savedFile ->
                        activeFile = savedFile
                        pageDrawings.clear()
                        pageHighlighters.clear()
                        redoDrawings.clear()
                        redoHighlighters.clear()
                        pageTextMarkups.clear()
                        pageTextNotes.clear()
                        pageSignatures.clear()
                        isSavingAnnotations = false
                        isDrawMode = false
                        Toast.makeText(context, "Saved: ${savedFile.name}", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    saveCurrentFile(context, activeFile, appliedSignature, finalFileName) { savedFile ->
                        activeFile = savedFile
                    }
                }
            }
        )
    }

    val pageCache = remember(activeFile.path) {
        val maxMemory = (Runtime.getRuntime().maxMemory() / 1024).toInt()
        val cacheSize = (maxMemory / 8).coerceAtMost(64 * 1024) // Cap at 64MB or 1/8th of available runtime memory
        object : android.util.LruCache<Int, Bitmap>(cacheSize) {
            override fun sizeOf(key: Int, value: Bitmap): Int {
                return value.byteCount / 1024
            }
        }
    }
    val tileCache = remember(activeFile.path) { com.apusapp.pdf.render.PdfRenderEngine.createTileCache() }
    val pageAspectRatios = remember(activeFile.path) { mutableStateMapOf<Int, Float>() }
    val renderLock = remember(activeFile.path) { Any() }

    var prevScrollPage by remember(activeFile.path) { mutableIntStateOf(0) }
    var scrollDirection by remember(activeFile.path) { mutableIntStateOf(1) }

    LaunchedEffect(pdfRenderer) {
        val r = pdfRenderer ?: return@LaunchedEffect
        val ratios = com.apusapp.pdf.render.PdfRenderEngine.measurePageAspectRatios(r, renderLock)
        pageAspectRatios.putAll(ratios)
    }

    LaunchedEffect(
        pdfRenderer,
        listState.firstVisibleItemIndex,
        horizontalListState.firstVisibleItemIndex,
        bookCurrentPage,
        isBookMode,
        isHorizontalScroll,
        listState.isScrollInProgress,
        horizontalListState.isScrollInProgress
    ) {
        val r = pdfRenderer ?: return@LaunchedEffect
        val cur = when {
            isBookMode -> bookCurrentPage
            isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
            else -> listState.firstVisibleItemIndex
        }
        if (cur != prevScrollPage) {
            scrollDirection = if (cur > prevScrollPage) 1 else -1
            prevScrollPage = cur
        }
        // Wait for active fast-scroll to settle before speculative pre-rendering
        if (listState.isScrollInProgress || horizontalListState.isScrollInProgress) return@LaunchedEffect
        delay(160)
        com.apusapp.pdf.render.PdfRenderEngine.preRenderNearbyPages(
            context = context,
            renderer = r,
            centerPageIndex = cur,
            scrollDirection = scrollDirection,
            pageCache = pageCache,
            renderLock = renderLock
        )
    }

    // Load PDF Asynchronously
    LaunchedEffect(activeFile.path, sourceUri) {
        isLoading = true
        errorMessage = null
        withContext(Dispatchers.IO) {
            try {
                // Check if the file is encrypted with a user or owner password
                val inspect = UnlockPdfService.inspectPdfFile(context, activeFile, sourceUri)
                withContext(Dispatchers.Main) {
                    isFileEncrypted = inspect.encryptionStatus == EncryptionStatus.PASSWORD_PROTECTED ||
                        inspect.encryptionStatus == EncryptionStatus.RESTRICTIONS_ONLY
                }
                if (inspect.encryptionStatus == EncryptionStatus.PASSWORD_PROTECTED) {
                    withContext(Dispatchers.Main) {
                        isPasswordProtected = true
                        isLoading = false
                    }
                    return@withContext
                }

                var pfd: ParcelFileDescriptor? = null
                // Attempt 1: Open direct file descriptor
                try {
                    if (activeFile.exists() && activeFile.canRead()) {
                        pfd = ParcelFileDescriptor.open(activeFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    }
                } catch (_: Exception) {}

                // Attempt 1b: Direct ContentResolver FileDescriptor (zero copy for SAF / Scoped MediaStore URIs)
                if (pfd == null && sourceUri != null) {
                    try {
                        pfd = context.contentResolver.openFileDescriptor(sourceUri, "r")
                    } catch (_: Exception) {}
                }

                // Attempt 2: If direct open failed or restricted, make a local cache copy
                if (pfd == null) {
                    try {
                        val temp = File(context.cacheDir, "reader_cache_${System.currentTimeMillis()}.pdf")
                        FileInputStream(activeFile).use { input ->
                            FileOutputStream(temp).use { output ->
                                input.copyTo(output)
                            }
                        }
                        pfd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
                    } catch (_: Exception) {}
                }

                if (pfd == null) {
                    withContext(Dispatchers.Main) {
                        errorMessage = "Cannot access PDF file descriptor."
                        isLoading = false
                    }
                    return@withContext
                }

                val renderer = PdfRenderer(pfd)
                withContext(Dispatchers.Main) {
                    fileDescriptor = pfd
                    pdfRenderer = renderer
                    pageCount = renderer.pageCount
                    isPasswordProtected = false
                    isLoading = false
                }
            } catch (e: SecurityException) {
                withContext(Dispatchers.Main) {
                    isPasswordProtected = true
                    isLoading = false
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    errorMessage = e.localizedMessage ?: "Failed to open PDF document."
                    isLoading = false
                }
            }
        }
    }

    // Cleanup resources & handle Android memory pressure callbacks
    DisposableEffect(activeFile.path) {
        val memCallback = object : android.content.ComponentCallbacks2 {
            @Suppress("DEPRECATION")
            override fun onTrimMemory(level: Int) {
                if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                    tileCache.evictAll()
                    pageCache.trimToSize((pageCache.maxSize() / 2).coerceAtLeast(1024))
                }
            }
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                tileCache.evictAll()
                pageCache.trimToSize((pageCache.maxSize() / 3).coerceAtLeast(1024))
            }
        }
        context.registerComponentCallbacks(memCallback)
        onDispose {
            runCatching { context.unregisterComponentCallbacks(memCallback) }
            synchronized(renderLock) {
                try {
                    pdfRenderer?.close()
                } catch (_: Exception) {}
                try {
                    fileDescriptor?.close()
                } catch (_: Exception) {}
                pageCache.evictAll()
                tileCache.evictAll()
            }
        }
    }

    // Perform Detailed Text Search (debounced 300ms)
    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        searchHighlightRectsMap.clear()
        if (q.length >= 2) {
            isSearching = true
            delay(300L)
            val matches = withContext(Dispatchers.IO) {
                com.apusapp.pdf.parser.PDFParserEngine.searchDocument(
                    context = context,
                    file = activeFile,
                    sourceUri = sourceUri,
                    query = q,
                    includeOcrForScanned = true
                )
            }
            searchDetailedMatches = matches
            currentSearchIndex = 0
            if (matches.isNotEmpty()) {
                val firstMatchPage = matches[0].pageIndex
                when {
                    isBookMode -> bookCurrentPage = firstMatchPage
                    isHorizontalScroll -> horizontalListState.animateScrollToItem(firstMatchPage)
                    else -> listState.animateScrollToItem(firstMatchPage)
                }
            }
            isSearching = false
        } else {
            searchDetailedMatches = emptyList()
            currentSearchIndex = 0
            isSearching = false
        }
    }

    LaunchedEffect(isSearchActive, searchQuery, searchDetailedMatches, currentSearchIndex) {
        val q = searchQuery.trim()
        if (isSearchActive && q.length >= 2 && currentSearchIndex in searchDetailedMatches.indices) {
            val targetPage = searchDetailedMatches[currentSearchIndex].pageIndex
            if (!searchHighlightRectsMap.containsKey(targetPage)) {
                searchHighlightRectsMap[targetPage] = findTextBoundsOnPage(activeFile, targetPage, q)
            }
        }
    }

    Scaffold(
        topBar = {
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls || isSearchActive || isDrawMode || showThumbnailsSidebar,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it }
            ) {
            TopAppBar(
                title = {
                    if (isSearchActive) {
                        TextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                currentSearchIndex = 0
                            },
                            placeholder = {
                                Text(
                                    "Find in file...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            singleLine = true,
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isSearching) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else if (searchQuery.isNotBlank()) {
                                        val counterText = if (searchDetailedMatches.isNotEmpty()) {
                                            "${currentSearchIndex + 1}/${searchDetailedMatches.size}"
                                        } else {
                                            "0 matches"
                                        }
                                        Text(
                                            text = counterText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (searchDetailedMatches.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.padding(end = 4.dp)
                                        )
                                        IconButton(
                                            onClick = {
                                                searchQuery = ""
                                                searchDetailedMatches = emptyList()
                                                currentSearchIndex = 0
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Clear,
                                                contentDescription = "Clear search",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        Column {
                            Text(
                                text = activeFile.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (pageCount > 0) {
                                Text(
                                    text = "$pageCount ${if (pageCount == 1) "Page" else "Pages"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (isSearchActive) {
                                isSearchActive = false
                                searchQuery = ""
                                searchDetailedMatches = emptyList()
                                currentSearchIndex = 0
                            } else {
                                handleBack()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (isSearchActive) "Close Search" else "Back"
                        )
                    }
                },
                actions = {
                    if (isSearchActive) {
                        // Previous Match Button
                        IconButton(
                            onClick = {
                                if (searchDetailedMatches.isNotEmpty()) {
                                    currentSearchIndex = if (currentSearchIndex > 0) currentSearchIndex - 1 else searchDetailedMatches.size - 1
                                    val match = searchDetailedMatches[currentSearchIndex]
                                    when {
                                        isBookMode -> bookCurrentPage = match.pageIndex
                                        isHorizontalScroll -> scope.launch { horizontalListState.animateScrollToItem(match.pageIndex) }
                                        else -> scope.launch { listState.animateScrollToItem(match.pageIndex) }
                                    }
                                }
                            },
                            enabled = searchDetailedMatches.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "Previous Match"
                            )
                        }
                        // Next Match Button
                        IconButton(
                            onClick = {
                                if (searchDetailedMatches.isNotEmpty()) {
                                    currentSearchIndex = (currentSearchIndex + 1) % searchDetailedMatches.size
                                    val match = searchDetailedMatches[currentSearchIndex]
                                    when {
                                        isBookMode -> bookCurrentPage = match.pageIndex
                                        isHorizontalScroll -> scope.launch { horizontalListState.animateScrollToItem(match.pageIndex) }
                                        else -> scope.launch { listState.animateScrollToItem(match.pageIndex) }
                                    }
                                }
                            },
                            enabled = searchDetailedMatches.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Next Match"
                            )
                        }
                        // Close Search Button
                        IconButton(
                            onClick = {
                                isSearchActive = false
                                searchQuery = ""
                                searchDetailedMatches = emptyList()
                                currentSearchIndex = 0
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Exit Search"
                            )
                        }
                    } else {
                        // Search Button in Top Bar
                        IconButton(onClick = { isSearchActive = true }) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = "Search Document",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // Bookmark Button in Top Bar
                        val currentActivePage = if (isBookMode) bookCurrentPage else listState.firstVisibleItemIndex
                        val isBookmarked = currentActivePage in bookmarkedPages
                        IconButton(onClick = { toggleBookmark(currentActivePage) }) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Bookmark Page",
                                tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // Freehand Pen & Highlighter Toggle Button
                        IconButton(
                            onClick = {
                                HapticManager.light()
                                isDrawMode = !isDrawMode
                                if (isDrawMode) {
                                    Toast.makeText(context, "Draw Mode ON: Drag to draw notes or highlight text", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (isDrawMode) Icons.Default.Edit else Icons.Outlined.Edit,
                                contentDescription = "Annotate PDF",
                                tint = if (isDrawMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // 1. Screen Rotation Button (Left side of More Menu button)
                        IconButton(
                            onClick = {
                                HapticManager.light()
                                activity?.let { act ->
                                    act.requestedOrientation = if (isLandscape) {
                                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (isLandscape) Icons.Outlined.ScreenLockPortrait else Icons.Outlined.ScreenRotation,
                                contentDescription = if (isLandscape) "Switch to Portrait" else "Switch to Landscape",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // 2. Three-vertical-dots More menu button (Right side)
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More Options",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            val menuScrollState = rememberScrollState()
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                                scrollState = menuScrollState,
                                modifier = Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.7f).dp)
                            ) {
                                // 1. File info
                                DropdownMenuItem(
                                    text = { Text("File info", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showFileInfoDialog = true
                                    }
                                )

                                // 2. Rename
                                DropdownMenuItem(
                                    text = { Text("Rename", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.EditNote,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showRenameDialog = true
                                    }
                                )

                                // 3. Share
                                DropdownMenuItem(
                                    text = { Text("Share", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Share,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        sharePdfFile(context, activeFile)
                                    }
                                )

                                // 4. Find in file
                                DropdownMenuItem(
                                    text = { Text("Find in file", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        isSearchActive = true
                                    }
                                )

                                // 5. Open with
                                DropdownMenuItem(
                                    text = { Text("Open with", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        openWith(context, activeFile)
                                    }
                                )

                                // 6. Save
                                DropdownMenuItem(
                                    text = { Text("Save", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Save,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        pendingSaveAnnotationMode = false
                                        showApusSaveDialogInReader = true
                                    }
                                )

                                // 7. Save as
                                DropdownMenuItem(
                                    text = { Text("Save as", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.SaveAs,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        val defaultCopyName = com.apusapp.utils.FileNamingManager.getDefaultFileName()
                                        saveAsLauncher.launch(defaultCopyName)
                                    }
                                )

                                // 8. Print
                                DropdownMenuItem(
                                    text = { Text("Print", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Print,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        printPdf(context, activeFile)
                                    }
                                )

                                // 9. Go to page
                                DropdownMenuItem(
                                    text = { Text("Go To Page", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.TurnRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showJumpToPageDialog = true
                                    }
                                )

                                // 10. Delete
                                DropdownMenuItem(
                                    text = { Text("Delete", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = com.apusapp.ui.components.ApusIcons.Delete,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showDeleteDialog = true
                                    }
                                )

                                // 11. Save as images
                                DropdownMenuItem(
                                    text = { Text("Save as Images", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Image,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showSaveAsImagesDialog = true
                                    }
                                )

                                // 12. Add Password / Remove Password
                                if (onOpenPageTools != null) {
                                    if (isFileEncrypted || activeFile != file) {
                                        DropdownMenuItem(
                                            text = { Text("Remove Password", fontWeight = FontWeight.Medium) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = com.apusapp.ui.components.ApusIcons.LockOpen,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            },
                                            onClick = {
                                                showMenu = false
                                                onOpenPageTools("unlock", file)
                                            }
                                        )
                                    } else {
                                        DropdownMenuItem(
                                            text = { Text("Add Password", fontWeight = FontWeight.Medium) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.Lock,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            },
                                            onClick = {
                                                showMenu = false
                                                onOpenPageTools("protect", activeFile)
                                            }
                                        )
                                    }
                                }

                                // 13. Mode
                                DropdownMenuItem(
                                    text = { Text(if (isBookMode) "Mode: Continuous Scroll" else "Mode: Book Flip View", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (isBookMode) Icons.Outlined.ViewStream else Icons.Outlined.AutoStories,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        isBookMode = !isBookMode
                                        if (isBookMode) {
                                            val curIdx = if (isHorizontalScroll) {
                                                horizontalListState.firstVisibleItemIndex
                                            } else {
                                                listState.firstVisibleItemIndex
                                            }
                                            bookCurrentPage = curIdx.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                        } else {
                                            scope.launch {
                                                if (isHorizontalScroll) {
                                                    horizontalListState.scrollToItem(bookCurrentPage)
                                                } else {
                                                    listState.scrollToItem(bookCurrentPage)
                                                }
                                            }
                                        }
                                    }
                                )

                                // 14. Scroll
                                DropdownMenuItem(
                                    text = { Text(if (isHorizontalScroll) "Scroll: Vertical" else "Scroll: Horizontal", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (isHorizontalScroll) Icons.Outlined.SwapVert else Icons.Outlined.SwapHoriz,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        val curIdx = when {
                                            isBookMode -> bookCurrentPage
                                            isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
                                            else -> listState.firstVisibleItemIndex
                                        }.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                        isBookMode = false
                                        isHorizontalScroll = !isHorizontalScroll
                                        readerPrefs.edit().putBoolean("horizontal_scroll", isHorizontalScroll).apply()
                                        scope.launch {
                                            if (isHorizontalScroll) {
                                                horizontalListState.scrollToItem(curIdx)
                                            } else {
                                                listState.scrollToItem(curIdx)
                                            }
                                        }
                                    }
                                )

                                // 15. Rotate View
                                DropdownMenuItem(
                                    text = { Text("Rotate View (${(viewRotation + 90) % 360}°)", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.RotateRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        viewRotation = (viewRotation + 90) % 360
                                    }
                                )

                                // 16. Edit / Sign
                                DropdownMenuItem(
                                    text = { Text("Edit / Sign", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Draw,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showSignatureDialog = true
                                    }
                                )

                                // 17. Page Tools
                                if (onOpenPageTools != null) {
                                    DropdownMenuItem(
                                        text = { Text("Page Tools (Organize / Split)", fontWeight = FontWeight.Medium) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.DashboardCustomize,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        },
                                        onClick = {
                                            showMenu = false
                                            showPageToolsDialog = true
                                        }
                                    )

                                    // 18. Compress PDF
                                    DropdownMenuItem(
                                        text = { Text("Compress PDF", fontWeight = FontWeight.Medium) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.Compress,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        },
                                        onClick = {
                                            showMenu = false
                                            onOpenPageTools("compress", activeFile)
                                        }
                                    )
                                }

                                // 19. Export to Text (.txt)
                                DropdownMenuItem(
                                    text = { Text("Export to Text (.txt)", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Description,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        Toast.makeText(context, "Extracting text to .txt file...", Toast.LENGTH_SHORT).show()
                                        scope.launch(Dispatchers.IO) {
                                            val res = com.apusapp.data.PdfToTextService.extractAndSaveText(context, activeFile)
                                            withContext(Dispatchers.Main) {
                                                res.fold(
                                                    onSuccess = { (file, _) ->
                                                        Toast.makeText(context, "Text file exported: ${file.name}", Toast.LENGTH_LONG).show()
                                                    },
                                                    onFailure = { Toast.makeText(context, "Failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                                                )
                                            }
                                        }
                                    }
                                )

                                // 20. Select & Copy Text
                                DropdownMenuItem(
                                    text = { Text("Select & Copy Text", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showTextSelectionDialog = true
                                    }
                                )

                                // 21. Bookmarked Pages
                                DropdownMenuItem(
                                    text = { Text("Bookmarked Pages (${bookmarkedPages.size})", fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Bookmark,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showBookmarksDialog = true
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                )
            )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (isLoading) {
                var targetProgress by remember(activeFile.path) { mutableFloatStateOf(0.15f) }
                LaunchedEffect(activeFile.path, isLoading) {
                    targetProgress = 0.35f
                    kotlinx.coroutines.delay(90)
                    targetProgress = 0.68f
                    kotlinx.coroutines.delay(140)
                    targetProgress = 0.92f
                }
                val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = targetProgress,
                    animationSpec = androidx.compose.animation.core.tween(durationMillis = 260),
                    label = "pdfOpenProgress"
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(92.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = androidx.compose.ui.res.painterResource(id = com.apusapp.R.drawable.ic_pdf_doc),
                                contentDescription = "PDF",
                                modifier = Modifier.size(84.dp),
                                contentScale = ContentScale.Fit
                            )
                            Surface(
                                color = Color(0xFFE93556),
                                shape = RoundedCornerShape(4.dp),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .offset(x = (-2).dp, y = (-16).dp)
                            ) {
                                Text(
                                    text = "PDF",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "Opening...${activeFile.name}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .width(220.dp)
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = Color(0xFF3B82F6),
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                        Text(
                            text = "${(animatedProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (isPasswordProtected) {
                // Standard Password Prompt Dialog
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    try {
                        focusRequester.requestFocus()
                    } catch (_: Exception) {}
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(60.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Enter Password",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "This file is protected. Enter password to open.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }

                            OutlinedTextField(
                                value = enteredPassword,
                                onValueChange = {
                                    enteredPassword = it
                                    passwordError = null
                                },
                                label = { Text("Password") },
                                singleLine = true,
                                isError = passwordError != null,
                                supportingText = passwordError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                                visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = {
                                    if (enteredPassword.isNotBlank() && !isUnlocking) {
                                        scope.launch {
                                            isUnlocking = true
                                            passwordError = null
                                            val result = UnlockPdfService.decryptToTempFile(context, file, enteredPassword)
                                            result.fold(
                                                onSuccess = { unlockedFile ->
                                                    activeFile = unlockedFile
                                                    isPasswordProtected = false
                                                    isUnlocking = false
                                                },
                                                onFailure = {
                                                    isUnlocking = false
                                                    passwordError = "Incorrect password"
                                                }
                                            )
                                        }
                                    }
                                }),
                                trailingIcon = {
                                    IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                        Icon(
                                            imageVector = if (isPasswordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                            contentDescription = if (isPasswordVisible) "Hide password" else "Show password"
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onBack,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Cancel")
                                }

                                TactileButton(
                                    onClick = {
                                        if (enteredPassword.isNotBlank()) {
                                            scope.launch {
                                                isUnlocking = true
                                                passwordError = null
                                                val result = UnlockPdfService.decryptToTempFile(context, file, enteredPassword)
                                                result.fold(
                                                    onSuccess = { unlockedFile ->
                                                        activeFile = unlockedFile
                                                        isPasswordProtected = false
                                                        isUnlocking = false
                                                    },
                                                    onFailure = {
                                                        isUnlocking = false
                                                        passwordError = "Incorrect password"
                                                    }
                                                )
                                            }
                                        } else {
                                            passwordError = "Please enter password"
                                        }
                                    },
                                    isLoading = isUnlocking,
                                    enabled = enteredPassword.isNotBlank(),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Open")
                                }
                            }
                        }
                    }
                }
            } else if (errorMessage != null) {
                // Error State
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Unable to Open PDF",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = errorMessage ?: "Unknown error",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Button(
                                onClick = onBack,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Go Back")
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    val matchingPageSet = remember(searchDetailedMatches) {
                        searchDetailedMatches.map { it.pageIndex }.distinct()
                    }
                    val activeMatchPageIndex = if (searchDetailedMatches.isNotEmpty() && currentSearchIndex in searchDetailedMatches.indices) {
                        searchDetailedMatches[currentSearchIndex].pageIndex
                    } else -1

                    // Search Results Indicator Bar
                    if (isSearchActive && searchDetailedMatches.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
                            tonalElevation = 2.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                matchingPageSet.forEach { pIdx ->
                                    val isCurrentPageMatch = pIdx == activeMatchPageIndex
                                    AssistChip(
                                        onClick = { 
                                            val firstMatchOnPageIdx = searchDetailedMatches.indexOfFirst { it.pageIndex == pIdx }
                                            if (firstMatchOnPageIdx >= 0) {
                                                currentSearchIndex = firstMatchOnPageIdx
                                            }
                                            when {
                                                isBookMode -> bookCurrentPage = pIdx
                                                isHorizontalScroll -> scope.launch { horizontalListState.animateScrollToItem(pIdx) }
                                                else -> scope.launch { listState.animateScrollToItem(pIdx) }
                                            }
                                        },
                                        label = { Text("Page ${pIdx + 1}") },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = if (isCurrentPageMatch) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                            labelColor = if (isCurrentPageMatch) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                        ),
                                        border = if (isCurrentPageMatch) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                                    )
                                }
                            }
                        }
                    } else if (isSearchActive && searchQuery.trim().length >= 2 && !isSearching && searchDetailedMatches.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "No matches found for \"$searchQuery\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(if (isNightMode) Color.Black else Color(0xFFF4F5F9))
                            .clipToBounds()
                            .onGloballyPositioned { coords ->
                                readerRootBounds = coords.boundsInRoot()
                            }
                            .onSizeChanged { newSize ->
                                if (scale > 1.05f && newSize.width > 0 && newSize.height > 0) {
                                    val maxX = (newSize.width * (scale - 1f)) / 2f
                                    val maxY = (newSize.height * (scale - 1f)) / 2f
                                    offset = Offset(
                                        x = offset.x.coerceIn(-maxX, maxX),
                                        y = offset.y.coerceIn(-maxY, maxY)
                                    )
                                } else if (scale <= 1.05f) {
                                    offset = Offset.Zero
                                }
                            }
                            .pointerInput(isDrawMode) {
                                detectTapGestures(
                                    onTap = {
                                        if (selectedPageIndex != null) {
                                            clearTextSelection()
                                        } else if (!isDrawMode) {
                                            showControls = !showControls
                                        }
                                    },
                                    onDoubleTap = { tapOffset ->
                                        if (isDrawMode) return@detectTapGestures
                                        doubleTapAnimJob?.cancel()
                                        val startScale = scale
                                        val startOffset = offset
                                        val targetScale = when {
                                            startScale < 1.35f -> 1.5f
                                            startScale < 2.20f -> 2.5f
                                            else -> 1f
                                        }
                                        val centerX = size.width / 2f
                                        val centerY = size.height / 2f
                                        val targetOffset = if (targetScale <= 1.05f) {
                                            Offset.Zero
                                        } else {
                                            val maxX = (size.width * (targetScale - 1f)) / 2f
                                            val maxY = (size.height * (targetScale - 1f)) / 2f
                                            val scaleRatio = targetScale / startScale
                                            val relTapX = tapOffset.x - centerX
                                            val relTapY = tapOffset.y - centerY
                                            Offset(
                                                x = ((startOffset.x - relTapX) * scaleRatio + relTapX).coerceIn(-maxX, maxX),
                                                y = ((startOffset.y - relTapY) * scaleRatio + relTapY).coerceIn(-maxY, maxY)
                                            )
                                        }
                                        doubleTapAnimJob = scope.launch {
                                            androidx.compose.animation.core.animate(
                                                initialValue = 0f,
                                                targetValue = 1f,
                                                animationSpec = androidx.compose.animation.core.tween(220)
                                            ) { fraction, _ ->
                                                scale = startScale + (targetScale - startScale) * fraction
                                                offset = Offset(
                                                    x = startOffset.x + (targetOffset.x - startOffset.x) * fraction,
                                                    y = startOffset.y + (targetOffset.y - startOffset.y) * fraction
                                                )
                                                showZoomIndicator = true
                                                zoomInteractionNonce++
                                            }
                                        }
                                    }
                                )
                            }
                            .pointerInput(isDrawMode) {
                                if (isDrawMode) return@pointerInput
                                awaitEachGesture {
                                    var zoomGestureActive = false
                                    var prevPointerCount = 0
                                    var prevCentroid = Offset.Zero
                                    var prevSpan = 0f

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) break

                                        val count = pressed.size
                                        if (count >= 2) {
                                            zoomGestureActive = true
                                            doubleTapAnimJob?.cancel()
                                            val centroid = pressed.fold(Offset.Zero) { acc, c -> acc + c.position } / count.toFloat()
                                            val span = pressed.fold(0f) { acc, c -> acc + (c.position - centroid).getDistance() } / count.toFloat()

                                            if (prevPointerCount == count && prevSpan > 8f && span > 8f) {
                                                val zoomFactor = span / prevSpan
                                                val pan = centroid - prevCentroid
                                                val oldScale = scale
                                                val newScale = (oldScale * zoomFactor).coerceIn(1f, 5f)
                                                val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                                                val maxOffsetY = (size.height * (newScale - 1f)) / 2f

                                                if (newScale <= 1.03f) {
                                                    scale = 1f
                                                    offset = Offset.Zero
                                                } else {
                                                    val scaleFactor = newScale / oldScale
                                                    val centerX = size.width / 2f
                                                    val centerY = size.height / 2f
                                                    val relCx = centroid.x - centerX
                                                    val relCy = centroid.y - centerY
                                                    val focalX = (offset.x - relCx) * scaleFactor + relCx
                                                    val focalY = (offset.y - relCy) * scaleFactor + relCy
                                                    scale = newScale
                                                    offset = Offset(
                                                        x = (focalX + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                                        y = (focalY + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                                    )
                                                }
                                                if (kotlin.math.abs(zoomFactor - 1f) > 0.002f) {
                                                    showZoomIndicator = true
                                                    zoomInteractionNonce++
                                                }
                                            }
                                            prevCentroid = centroid
                                            prevSpan = span
                                            prevPointerCount = count
                                            pressed.forEach { it.consume() }
                                        } else if (count == 1 && scale > 1.05f) {
                                            // Single-finger pan when zoomed in (or smooth handoff after lifting 2nd finger)
                                            val change = pressed[0]
                                            if (prevPointerCount == 1 && zoomGestureActive) {
                                                val pan = change.position - change.previousPosition
                                                val maxOffsetX = (size.width * (scale - 1f)) / 2f
                                                val maxOffsetY = (size.height * (scale - 1f)) / 2f
                                                offset = Offset(
                                                    x = (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                                    y = (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                                )
                                                if (pan.getDistance() > 0.5f) change.consume()
                                            } else if (!zoomGestureActive) {
                                                // Normal 1-finger pan while zoomed in
                                                val pan = change.position - change.previousPosition
                                                if (!change.isConsumed && pan.getDistance() > 0.5f) {
                                                    val maxOffsetX = (size.width * (scale - 1f)) / 2f
                                                    val maxOffsetY = (size.height * (scale - 1f)) / 2f
                                                    offset = Offset(
                                                        x = (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                                        y = (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                                    )
                                                    change.consume()
                                                }
                                            }
                                            prevPointerCount = 1
                                            prevCentroid = change.position
                                            prevSpan = 0f
                                        } else {
                                            // Default zoom (1.0x) with 1 finger: do NOT consume so LazyColumn/LazyRow scrolls naturally
                                            prevPointerCount = count
                                            prevSpan = 0f
                                        }
                                    }
                                }
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                        ) {
                            if (isBookMode) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val bookPageIdx = bookCurrentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                    PdfPageItem(
                                        renderer = pdfRenderer,
                                        pageIndex = bookPageIdx,
                                        isNightMode = isNightMode,
                                        readingMode = readingMode,
                                        pageCache = pageCache,
                                        renderLock = renderLock,
                                        signatureStamp = if (bookCurrentPage == (pageCount - 1)) appliedSignature else null,
                                        isHighlighted = (isSearchActive && bookCurrentPage == activeMatchPageIndex),
                                        zoomScale = scale,
                                        isCurrentVisiblePage = true,
                                        fitToScreen = fitToScreen,
                                        viewRotation = viewRotation,
                                        tileCache = tileCache,
                                        panOffset = offset,
                                        searchHighlightRects = if (isSearchActive) searchHighlightRectsMap[bookCurrentPage].orEmpty() else emptyList(),
                                        activeSearchMatchIndex = if (isSearchActive && currentSearchIndex in searchDetailedMatches.indices && searchDetailedMatches[currentSearchIndex].pageIndex == bookCurrentPage) searchDetailedMatches[currentSearchIndex].matchIndexOnPage else -1,
                                        initialAspectRatio = pageAspectRatios[bookCurrentPage] ?: 0.707f,
                                        isScrollInProgress = false,
                                        textMarkups = pageTextMarkups[bookPageIdx].orEmpty(),
                                        styledTextOverlays = pageStyledTexts[bookPageIdx].orEmpty(),
                                        wordBoxes = pageWordBoxesCache[bookPageIdx].orEmpty(),
                                        isSelectionActiveOnThisPage = (selectedPageIndex == bookPageIdx),
                                        selectedWordStart = if (selectedPageIndex == bookPageIdx) selectedWordStart else null,
                                        selectedWordEnd = if (selectedPageIndex == bookPageIdx) selectedWordEnd else null,
                                        hasAnySelection = (selectedPageIndex != null),
                                        onTapToDismissSelection = { clearTextSelection() },
                                        enableLongPressTextSelect = !isDrawMode || drawTool == "SELECT_TEXT",
                                        onLongPressAtNorm = { nx, ny ->
                                            scope.launch {
                                                val words = pageWordBoxesCache[bookPageIdx]
                                                    ?: extractPageWordBoxes(activeFile, bookPageIdx).also {
                                                        pageWordBoxesCache[bookPageIdx] = it
                                                    }
                                                val idx = findNearestWordIndex(words, nx, ny)
                                                if (idx != null) {
                                                    selectedPageIndex = bookPageIdx
                                                    selectedWordStart = idx
                                                    selectedWordEnd = idx
                                                    showFontStylePanel = false
                                                    HapticManager.light()
                                                } else {
                                                    Toast.makeText(context, "No selectable text found here", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                        onSelectionDragStartHandle = { nx, ny ->
                                            findNearestWordIndex(pageWordBoxesCache[bookPageIdx].orEmpty(), nx, ny)?.let {
                                                selectedWordStart = it
                                            }
                                        },
                                        onSelectionDragEndHandle = { nx, ny ->
                                            findNearestWordIndex(pageWordBoxesCache[bookPageIdx].orEmpty(), nx, ny)?.let {
                                                selectedWordEnd = it
                                            }
                                        },
                                        onPageScreenBoundsChanged = { rect -> selectedPageRootBounds = rect },
                                    )
                                }
                            } else if (isHorizontalScroll) {
                                val visibleIndices by remember {
                                    derivedStateOf {
                                        val first = horizontalListState.firstVisibleItemIndex
                                        val count = horizontalListState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
                                        (first..(first + count)).toSet()
                                    }
                                }
                                LazyRow(
                                    state = horizontalListState,
                                    userScrollEnabled = (!isDrawMode && scale <= 1.05f),
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(16.dp),
                                ) {
                                    items(
                                        count = pageCount,
                                        key = { it },
                                        contentType = { "pdf_page" }
                                    ) { index ->
                                        Box(
                                            modifier = Modifier
                                                .fillParentMaxWidth()
                                                .fillMaxHeight(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            PdfPageItem(
                                                renderer = pdfRenderer,
                                                pageIndex = index,
                                                isNightMode = isNightMode,
                                                readingMode = readingMode,
                                                pageCache = pageCache,
                                                renderLock = renderLock,
                                                signatureStamp = if (index == (pageCount - 1)) appliedSignature else null,
                                                isHighlighted = (isSearchActive && index == activeMatchPageIndex),
                                                zoomScale = scale,
                                                isCurrentVisiblePage = (index in visibleIndices),
                                                fitToScreen = fitToScreen,
                                                viewRotation = viewRotation,
                                                tileCache = tileCache,
                                                panOffset = offset,
                                                searchHighlightRects = if (isSearchActive) searchHighlightRectsMap[index].orEmpty() else emptyList(),
                                                activeSearchMatchIndex = if (isSearchActive && currentSearchIndex in searchDetailedMatches.indices && searchDetailedMatches[currentSearchIndex].pageIndex == index) searchDetailedMatches[currentSearchIndex].matchIndexOnPage else -1,
                                                initialAspectRatio = pageAspectRatios[index] ?: 0.707f,
                                                isScrollInProgress = horizontalListState.isScrollInProgress,
                                                textMarkups = pageTextMarkups[index].orEmpty(),
                                                styledTextOverlays = pageStyledTexts[index].orEmpty(),
                                                wordBoxes = pageWordBoxesCache[index].orEmpty(),
                                                isSelectionActiveOnThisPage = (selectedPageIndex == index),
                                                selectedWordStart = if (selectedPageIndex == index) selectedWordStart else null,
                                                selectedWordEnd = if (selectedPageIndex == index) selectedWordEnd else null,
                                                hasAnySelection = (selectedPageIndex != null),
                                                onTapToDismissSelection = { clearTextSelection() },
                                                enableLongPressTextSelect = !isDrawMode || drawTool == "SELECT_TEXT",
                                                onLongPressAtNorm = { nx, ny ->
                                                    scope.launch {
                                                        val words = pageWordBoxesCache[index]
                                                            ?: extractPageWordBoxes(activeFile, index).also {
                                                                pageWordBoxesCache[index] = it
                                                            }
                                                        val idx = findNearestWordIndex(words, nx, ny)
                                                        if (idx != null) {
                                                            selectedPageIndex = index
                                                            selectedWordStart = idx
                                                            selectedWordEnd = idx
                                                            showFontStylePanel = false
                                                            HapticManager.light()
                                                        } else {
                                                            Toast.makeText(context, "No selectable text found here", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                                onSelectionDragStartHandle = { nx, ny ->
                                                    findNearestWordIndex(pageWordBoxesCache[index].orEmpty(), nx, ny)?.let {
                                                        selectedWordStart = it
                                                    }
                                                },
                                                onSelectionDragEndHandle = { nx, ny ->
                                                    findNearestWordIndex(pageWordBoxesCache[index].orEmpty(), nx, ny)?.let {
                                                        selectedWordEnd = it
                                                    }
                                                },
                                                onPageScreenBoundsChanged = { rect -> selectedPageRootBounds = rect },
                                            )
                                        }
                                    }
                                }
                            } else {
                                val visibleIndices by remember {
                                    derivedStateOf {
                                        val first = listState.firstVisibleItemIndex
                                        val count = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
                                        (first..(first + count)).toSet()
                                    }
                                }
                                LazyColumn(
                                    state = listState,
                                    userScrollEnabled = (!isDrawMode && scale <= 1.05f),
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(16.dp),
                                ) {
                                    items(
                                        count = pageCount,
                                        key = { it },
                                        contentType = { "pdf_page" }
                                    ) { index ->
                                        PdfPageItem(
                                            renderer = pdfRenderer,
                                            pageIndex = index,
                                            isNightMode = isNightMode,
                                            readingMode = readingMode,
                                            pageCache = pageCache,
                                            renderLock = renderLock,
                                            signatureStamp = if (index == (pageCount - 1)) appliedSignature else null,
                                            isHighlighted = (isSearchActive && index == activeMatchPageIndex),
                                            zoomScale = scale,
                                            isCurrentVisiblePage = (index in visibleIndices),
                                            fitToScreen = fitToScreen,
                                            viewRotation = viewRotation,
                                            tileCache = tileCache,
                                            panOffset = offset,
                                            searchHighlightRects = if (isSearchActive) searchHighlightRectsMap[index].orEmpty() else emptyList(),
                                            activeSearchMatchIndex = if (isSearchActive && currentSearchIndex in searchDetailedMatches.indices && searchDetailedMatches[currentSearchIndex].pageIndex == index) searchDetailedMatches[currentSearchIndex].matchIndexOnPage else -1,
                                            initialAspectRatio = pageAspectRatios[index] ?: 0.707f,
                                            isScrollInProgress = listState.isScrollInProgress,
                                            textMarkups = pageTextMarkups[index].orEmpty(),
                                            styledTextOverlays = pageStyledTexts[index].orEmpty(),
                                            wordBoxes = pageWordBoxesCache[index].orEmpty(),
                                            isSelectionActiveOnThisPage = (selectedPageIndex == index),
                                            selectedWordStart = if (selectedPageIndex == index) selectedWordStart else null,
                                            selectedWordEnd = if (selectedPageIndex == index) selectedWordEnd else null,
                                            hasAnySelection = (selectedPageIndex != null),
                                            onTapToDismissSelection = { clearTextSelection() },
                                            enableLongPressTextSelect = !isDrawMode || drawTool == "SELECT_TEXT",
                                            onLongPressAtNorm = { nx, ny ->
                                                scope.launch {
                                                    val words = pageWordBoxesCache[index]
                                                        ?: extractPageWordBoxes(activeFile, index).also {
                                                            pageWordBoxesCache[index] = it
                                                        }
                                                    val idx = findNearestWordIndex(words, nx, ny)
                                                    if (idx != null) {
                                                        selectedPageIndex = index
                                                        selectedWordStart = idx
                                                        selectedWordEnd = idx
                                                        showFontStylePanel = false
                                                        HapticManager.light()
                                                    } else {
                                                        Toast.makeText(context, "No selectable text found here", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            },
                                            onSelectionDragStartHandle = { nx, ny ->
                                                findNearestWordIndex(pageWordBoxesCache[index].orEmpty(), nx, ny)?.let {
                                                    selectedWordStart = it
                                                }
                                            },
                                            onSelectionDragEndHandle = { nx, ny ->
                                                findNearestWordIndex(pageWordBoxesCache[index].orEmpty(), nx, ny)?.let {
                                                    selectedWordEnd = it
                                                }
                                            },
                                            onPageScreenBoundsChanged = { rect -> selectedPageRootBounds = rect },
                                        )
                                    }
                                }
                            }

                            // Freehand Drawing, Highlighter, Text Markup, Notes & Signature Overlay
                            val activeDrawPage = when {
                                isBookMode -> bookCurrentPage
                                isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
                                else -> listState.firstVisibleItemIndex
                            }
                            LaunchedEffect(isDrawMode, drawTool, activeDrawPage, activeFile.path) {
                                if (isDrawMode && drawTool == "SELECT_TEXT" && !pageWordBoxesCache.containsKey(activeDrawPage)) {
                                    pageWordBoxesCache[activeDrawPage] = extractPageWordBoxes(activeFile, activeDrawPage)
                                }
                            }
                            var overlaySize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(1, 1)) }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (isDrawMode && drawTool == "TEXT_NOTE") {
                                            Modifier.pointerInput(activeDrawPage, overlaySize) {
                                                detectTapGestures { tapOffset ->
                                                    val w = overlaySize.width.coerceAtLeast(1).toFloat()
                                                    val h = overlaySize.height.coerceAtLeast(1).toFloat()
                                                    pendingNoteTapNorm = Offset(
                                                        (tapOffset.x / w).coerceIn(0.05f, 0.85f),
                                                        (tapOffset.y / h).coerceIn(0.05f, 0.85f)
                                                    )
                                                    editingTextNote = null
                                                    showTextNoteDialog = true
                                                }
                                            }
                                        } else Modifier
                                    )
                            ) {
                                androidx.compose.foundation.Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(
                                            if (isDrawMode && drawTool == "SELECT_TEXT") {
                                                Modifier.pointerInput(activeDrawPage, pageWordBoxesCache[activeDrawPage]) {
                                                    fun findNearestWord(pos: Offset): Int? {
                                                        val words = pageWordBoxesCache[activeDrawPage].orEmpty()
                                                        if (words.isEmpty() || size.width <= 0 || size.height <= 0) return null
                                                        val nx = (pos.x / size.width).coerceIn(0f, 1f)
                                                        val ny = (pos.y / size.height).coerceIn(0f, 1f)
                                                        var bestIdx = 0
                                                        var bestDist = Float.MAX_VALUE
                                                        words.forEachIndexed { idx, w ->
                                                            val cx = (w.normLeft + w.normRight) / 2f
                                                            val cy = (w.normTop + w.normBottom) / 2f
                                                            val dx = cx - nx
                                                            val dy = (cy - ny) * 1.4f
                                                            val d = dx * dx + dy * dy
                                                            if (d < bestDist) {
                                                                bestDist = d
                                                                bestIdx = idx
                                                            }
                                                        }
                                                        return bestIdx
                                                    }
                                                    detectDragGestures(
                                                        onDragStart = { offset ->
                                                            val idx = findNearestWord(offset)
                                                            selectedPageIndex = activeDrawPage
                                                            selectedWordStart = idx
                                                            selectedWordEnd = idx
                                                            showFontStylePanel = false
                                                        },
                                                        onDrag = { change, _ ->
                                                            change.consume()
                                                            val idx = findNearestWord(change.position)
                                                            if (idx != null) selectedWordEnd = idx
                                                        }
                                                    )
                                                }
                                            } else if (isDrawMode && drawTool != "TEXT_NOTE") {
                                                Modifier.pointerInput(
                                                    drawTool,
                                                    penColor,
                                                    highlighterColor,
                                                    penWidthDp,
                                                    highlighterWidthDp,
                                                    activeDrawPage
                                                ) {
                                                    detectDragGestures(
                                                        onDragStart = { offset ->
                                                            if (drawTool == "ERASER") {
                                                                val eraseRadius = 60f
                                                                pageDrawings[activeDrawPage]?.removeAll { stroke ->
                                                                    stroke.points.any { (it - offset).getDistance() < eraseRadius }
                                                                }
                                                                pageHighlighters[activeDrawPage]?.removeAll { stroke ->
                                                                    stroke.points.any { (it - offset).getDistance() < eraseRadius }
                                                                }
                                                            } else {
                                                                currentDrawStroke = listOf(offset)
                                                            }
                                                        },
                                                        onDrag = { change, _ ->
                                                            change.consume()
                                                            if (drawTool == "ERASER") {
                                                                val eraseRadius = 60f
                                                                pageDrawings[activeDrawPage]?.removeAll { stroke ->
                                                                    stroke.points.any { (it - change.position).getDistance() < eraseRadius }
                                                                }
                                                                pageHighlighters[activeDrawPage]?.removeAll { stroke ->
                                                                    stroke.points.any { (it - change.position).getDistance() < eraseRadius }
                                                                }
                                                            } else if (drawTool == "UNDERLINE" || drawTool == "STRIKETHROUGH") {
                                                                val start = currentDrawStroke.firstOrNull() ?: change.position
                                                                currentDrawStroke = listOf(start, Offset(change.position.x, start.y))
                                                            } else {
                                                                currentDrawStroke = currentDrawStroke + change.position
                                                            }
                                                        },
                                                        onDragEnd = {
                                                            if (drawTool != "ERASER" && currentDrawStroke.size > 1) {
                                                                if (drawTool == "HIGHLIGHTER") {
                                                                    val list = pageHighlighters.getOrPut(activeDrawPage) { mutableListOf() }
                                                                    list.add(
                                                                        DrawStroke(
                                                                            points = currentDrawStroke,
                                                                            color = highlighterColor.copy(alpha = 0.35f),
                                                                            strokeWidthDp = highlighterWidthDp,
                                                                            kind = "HIGHLIGHTER"
                                                                        )
                                                                    )
                                                                    redoHighlighters[activeDrawPage]?.clear()
                                                                } else {
                                                                    val width = if (drawTool == "PEN") penWidthDp else 2.5f
                                                                    val list = pageDrawings.getOrPut(activeDrawPage) { mutableListOf() }
                                                                    list.add(
                                                                        DrawStroke(
                                                                            points = currentDrawStroke,
                                                                            color = penColor,
                                                                            strokeWidthDp = width,
                                                                            kind = drawTool
                                                                        )
                                                                    )
                                                                    redoDrawings[activeDrawPage]?.clear()
                                                                }
                                                                currentDrawStroke = emptyList()
                                                            }
                                                        }
                                                    )
                                                }
                                            } else Modifier
                                        )
                                ) {
                                    overlaySize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())

                                    // 1. Render Highlighters
                                    pageHighlighters[activeDrawPage]?.forEach { stroke ->
                                        val points = stroke.points
                                        if (points.size > 1) {
                                            val p = ComposePath()
                                            p.moveTo(points[0].x, points[0].y)
                                            for (i in 1 until points.size) p.lineTo(points[i].x, points[i].y)
                                            drawPath(
                                                path = p,
                                                color = stroke.color,
                                                style = Stroke(width = stroke.strokeWidthDp.dp.toPx(), cap = StrokeCap.Square)
                                            )
                                        }
                                    }

                                    // 2. Render Pen, Underline & Strikethrough Strokes
                                    pageDrawings[activeDrawPage]?.forEach { stroke ->
                                        val points = stroke.points
                                        if (points.size > 1) {
                                            val p = ComposePath()
                                            p.moveTo(points[0].x, points[0].y)
                                            for (i in 1 until points.size) p.lineTo(points[i].x, points[i].y)
                                            drawPath(
                                                path = p,
                                                color = stroke.color,
                                                style = Stroke(
                                                    width = stroke.strokeWidthDp.dp.toPx(),
                                                    cap = StrokeCap.Round,
                                                    join = StrokeJoin.Round
                                                )
                                            )
                                        }
                                    }

                                    // 3. Render current active stroke
                                    if (currentDrawStroke.size > 1) {
                                        val p = ComposePath()
                                        p.moveTo(currentDrawStroke[0].x, currentDrawStroke[0].y)
                                        for (i in 1 until currentDrawStroke.size) p.lineTo(currentDrawStroke[i].x, currentDrawStroke[i].y)
                                        if (drawTool == "HIGHLIGHTER") {
                                            drawPath(
                                                path = p,
                                                color = highlighterColor.copy(alpha = 0.35f),
                                                style = Stroke(width = highlighterWidthDp.dp.toPx(), cap = StrokeCap.Square)
                                            )
                                        } else {
                                            val activeW = if (drawTool == "PEN") penWidthDp else 2.5f
                                            drawPath(
                                                path = p,
                                                color = penColor,
                                                style = Stroke(
                                                    width = activeW.dp.toPx(),
                                                    cap = StrokeCap.Round,
                                                    join = StrokeJoin.Round
                                                )
                                            )
                                        }
                                    }
                                }

                                // 4. Render Draggable Text Notes on active page
                                pageTextNotes[activeDrawPage]?.forEach { note ->
                                    val w = overlaySize.width.coerceAtLeast(1).toFloat()
                                    val h = overlaySize.height.coerceAtLeast(1).toFloat()
                                    Surface(
                                        color = note.color,
                                        shape = RoundedCornerShape(10.dp),
                                        shadowElevation = 4.dp,
                                        border = BorderStroke(1.dp, Color.Black.copy(alpha = 0.25f)),
                                        modifier = Modifier
                                            .offset {
                                                IntOffset(
                                                    (note.normX * w).roundToInt(),
                                                    (note.normY * h).roundToInt()
                                                )
                                            }
                                            .widthIn(min = 90.dp, max = 180.dp)
                                            .pointerInput(note.id, activeDrawPage) {
                                                detectDragGestures { change, dragAmount ->
                                                    change.consume()
                                                    val list = pageTextNotes[activeDrawPage] ?: return@detectDragGestures
                                                    val idx = list.indexOfFirst { it.id == note.id }
                                                    if (idx >= 0) {
                                                        val curNote = list[idx]
                                                        list[idx] = curNote.copy(
                                                            normX = (curNote.normX + dragAmount.x / w).coerceIn(0f, 0.85f),
                                                            normY = (curNote.normY + dragAmount.y / h).coerceIn(0f, 0.88f)
                                                        )
                                                    }
                                                }
                                            }
                                            .clickable {
                                                editingTextNote = note
                                                showTextNoteDialog = true
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.StickyNote2,
                                                contentDescription = null,
                                                tint = Color(0xFF333333),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = note.text,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF1F1F1F),
                                                maxLines = 3
                                            )
                                        }
                                    }
                                }

                                // 5. Render Draggable Signatures placed on active page
                                pageSignatures[activeDrawPage]?.forEach { sig ->
                                    val w = overlaySize.width.coerceAtLeast(1).toFloat()
                                    val h = overlaySize.height.coerceAtLeast(1).toFloat()
                                    Surface(
                                        color = Color.White.copy(alpha = 0.90f),
                                        shape = RoundedCornerShape(8.dp),
                                        shadowElevation = 3.dp,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                        modifier = Modifier
                                            .offset {
                                                IntOffset(
                                                    (sig.normX * w).roundToInt(),
                                                    (sig.normY * h).roundToInt()
                                                )
                                            }
                                            .pointerInput(sig.id, activeDrawPage) {
                                                detectDragGestures { change, dragAmount ->
                                                    change.consume()
                                                    val list = pageSignatures[activeDrawPage] ?: return@detectDragGestures
                                                    val idx = list.indexOfFirst { it.id == sig.id }
                                                    if (idx >= 0) {
                                                        val curSig = list[idx]
                                                        list[idx] = curSig.copy(
                                                            normX = (curSig.normX + dragAmount.x / w).coerceIn(0f, 0.80f),
                                                            normY = (curSig.normY + dragAmount.y / h).coerceIn(0f, 0.88f)
                                                        )
                                                    }
                                                }
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            if (sig.signatureBitmap != null) {
                                                Image(
                                                    bitmap = sig.signatureBitmap.asImageBitmap(),
                                                    contentDescription = "Placed Signature",
                                                    modifier = Modifier.size(width = 110.dp, height = 44.dp)
                                                )
                                            } else if (!sig.signatureText.isNullOrBlank()) {
                                                Text(
                                                    text = sig.signatureText,
                                                    color = Color(0xFF003366),
                                                    fontWeight = FontWeight.Bold,
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    pageSignatures[activeDrawPage]?.removeAll { it.id == sig.id }
                                                },
                                                modifier = Modifier.size(20.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Remove Signature",
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        
                        // Floating Drawing / Annotation Toolbar
                        if (isDrawMode) {
                            val penSwatches = listOf(
                                Color(0xFFE53935),
                                Color(0xFF1E88E5),
                                Color(0xFF43A047),
                                Color(0xFF212121),
                                Color(0xFFFB8C00),
                                Color(0xFF8E24AA)
                            )
                            val hlSwatches = listOf(
                                Color(0xFFFFEB3B),
                                Color(0xFF69F0AE),
                                Color(0xFF40C4FF),
                                Color(0xFFFF80AB),
                                Color(0xFFFFAB40)
                            )
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shadowElevation = 10.dp,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 12.dp, vertical = 68.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = drawTool == "SELECT_TEXT",
                                            onClick = {
                                                drawTool = "SELECT_TEXT"
                                                selectedWordStart = null
                                                selectedWordEnd = null
                                                Toast.makeText(context, "Drag across text on the page to select", Toast.LENGTH_SHORT).show()
                                            },
                                            label = { Text("Select") },
                                            leadingIcon = { Icon(Icons.Outlined.TextFields, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                        FilterChip(
                                            selected = drawTool == "PEN",
                                            onClick = { drawTool = "PEN" },
                                            label = { Text("Pen") },
                                            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                        FilterChip(
                                            selected = drawTool == "HIGHLIGHTER",
                                            onClick = { drawTool = "HIGHLIGHTER" },
                                            label = { Text("Highlight") },
                                            leadingIcon = { Icon(Icons.Outlined.BorderColor, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                        FilterChip(
                                            selected = drawTool == "UNDERLINE",
                                            onClick = { drawTool = "UNDERLINE" },
                                            label = { Text("Underline") },
                                            leadingIcon = { Icon(Icons.Outlined.FormatUnderlined, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                        FilterChip(
                                            selected = drawTool == "STRIKETHROUGH",
                                            onClick = { drawTool = "STRIKETHROUGH" },
                                            label = { Text("Strike") },
                                            leadingIcon = { Icon(Icons.Outlined.FormatStrikethrough, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                        FilterChip(
                                            selected = drawTool == "ERASER",
                                            onClick = { drawTool = "ERASER" },
                                            label = { Text("Eraser") },
                                            leadingIcon = { Icon(Icons.Outlined.AutoFixNormal, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                        FilterChip(
                                            selected = drawTool == "TEXT_NOTE",
                                            onClick = {
                                                drawTool = "TEXT_NOTE"
                                                Toast.makeText(context, "Tap anywhere on the page to add a note", Toast.LENGTH_SHORT).show()
                                            },
                                            label = { Text("Note") },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.StickyNote2, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                        AssistChip(
                                            onClick = { showSignatureDialog = true },
                                            label = { Text("Sign") },
                                            leadingIcon = { Icon(Icons.Outlined.Draw, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (drawTool == "HIGHLIGHTER") {
                                            hlSwatches.forEach { swatch ->
                                                Surface(
                                                    shape = CircleShape,
                                                    color = swatch,
                                                    border = if (highlighterColor == swatch) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else null,
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clickable { highlighterColor = swatch }
                                                ) {}
                                            }
                                        } else if (drawTool != "ERASER" && drawTool != "TEXT_NOTE") {
                                            penSwatches.forEach { swatch ->
                                                Surface(
                                                    shape = CircleShape,
                                                    color = swatch,
                                                    border = if (penColor == swatch) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else null,
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clickable { penColor = swatch }
                                                ) {}
                                            }
                                        }

                                        if (drawTool == "PEN") {
                                            listOf(2f to "S", 4f to "M", 8f to "L", 14f to "XL").forEach { (wVal, label) ->
                                                FilterChip(
                                                    selected = penWidthDp == wVal,
                                                    onClick = { penWidthDp = wVal },
                                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                                )
                                            }
                                        } else if (drawTool == "HIGHLIGHTER") {
                                            listOf(16f to "S", 22f to "M", 32f to "L").forEach { (wVal, label) ->
                                                FilterChip(
                                                    selected = highlighterWidthDp == wVal,
                                                    onClick = { highlighterWidthDp = wVal },
                                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                                )
                                            }
                                        }

                                        val curAnnotPage = when {
                                            isBookMode -> bookCurrentPage
                                            isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
                                            else -> listState.firstVisibleItemIndex
                                        }
                                        IconButton(
                                            onClick = {
                                                if (drawTool == "HIGHLIGHTER") {
                                                    val popped = pageHighlighters[curAnnotPage]?.removeLastOrNull()
                                                    if (popped != null) redoHighlighters.getOrPut(curAnnotPage) { mutableListOf() }.add(popped)
                                                } else {
                                                    val popped = pageDrawings[curAnnotPage]?.removeLastOrNull()
                                                    if (popped != null) redoDrawings.getOrPut(curAnnotPage) { mutableListOf() }.add(popped)
                                                }
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                if (drawTool == "HIGHLIGHTER") {
                                                    val restored = redoHighlighters[curAnnotPage]?.removeLastOrNull()
                                                    if (restored != null) pageHighlighters.getOrPut(curAnnotPage) { mutableListOf() }.add(restored)
                                                } else {
                                                    val restored = redoDrawings[curAnnotPage]?.removeLastOrNull()
                                                    if (restored != null) pageDrawings.getOrPut(curAnnotPage) { mutableListOf() }.add(restored)
                                                }
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                pageDrawings[curAnnotPage]?.clear()
                                                pageHighlighters[curAnnotPage]?.clear()
                                                pageTextMarkups[curAnnotPage]?.clear()
                                                pageStyledTexts[curAnnotPage]?.clear()
                                                persistAnnotationsNow()
                                                Toast.makeText(context, "Page annotations cleared", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(com.apusapp.ui.components.ApusIcons.Delete, contentDescription = "Clear Page", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = { showSaveAnnotationChoiceDialog = true },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Outlined.Save, contentDescription = "Save Annotations", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = { isDrawMode = false },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Close Draw Mode", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // Vivo DocMaster-Style Floating Text Selection Toolbar + Auto-Positioning
                        val activeSelPage = selectedPageIndex
                        val selWords = if (activeSelPage != null) pageWordBoxesCache[activeSelPage].orEmpty() else emptyList()
                        val hasValidSelection = activeSelPage != null &&
                            selectedWordStart != null &&
                            selectedWordEnd != null &&
                            selWords.isNotEmpty()

                        var lastToolbarOffset by remember { mutableStateOf(IntOffset.Zero) }
                        var lastActivePage by remember { mutableIntStateOf(0) }
                        var lastSelectedSlice by remember { mutableStateOf<List<PageWordBox>>(emptyList()) }
                        var lastMergedLines by remember { mutableStateOf<List<PageWordBox>>(emptyList()) }

                        if (hasValidSelection && activeSelPage != null) {
                            val lo = minOf(selectedWordStart!!, selectedWordEnd!!).coerceIn(0, selWords.lastIndex)
                            val hi = maxOf(selectedWordStart!!, selectedWordEnd!!).coerceIn(0, selWords.lastIndex)
                            val slice = selWords.subList(lo, hi + 1).toList()
                            lastActivePage = activeSelPage
                            lastSelectedSlice = slice
                            lastMergedLines = mergeSelectedWordBoxesByLine(slice)
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = hasValidSelection,
                            enter = fadeIn(
                                animationSpec = androidx.compose.animation.core.tween(180)
                            ) + scaleIn(
                                initialScale = 0.88f,
                                animationSpec = androidx.compose.animation.core.spring(
                                    dampingRatio = 0.78f,
                                    stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                                )
                            ),
                            exit = fadeOut(
                                animationSpec = androidx.compose.animation.core.tween(170)
                            ) + scaleOut(
                                targetScale = 0.90f,
                                animationSpec = androidx.compose.animation.core.tween(
                                    durationMillis = 170,
                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                )
                            )
                        ) {
                            if (lastSelectedSlice.isNotEmpty()) {
                                val targetPage = lastActivePage
                                val selectedSlice = lastSelectedSlice
                                val mergedLines = lastMergedLines
                                val selMinLeft = selectedSlice.minOf { it.normLeft }
                                val selMinTop = selectedSlice.minOf { it.normTop }
                                val selMaxRight = selectedSlice.maxOf { it.normRight }
                                val selMaxBottom = selectedSlice.maxOf { it.normBottom }

                                val density = androidx.compose.ui.platform.LocalDensity.current
                                val rootRect = readerRootBounds
                                val pageRect = selectedPageRootBounds

                                val toolbarOffsetPx = if (hasValidSelection && rootRect != null && pageRect != null && rootRect.width > 0f && rootRect.height > 0f) {
                                    val marginPx = with(density) { 12.dp.toPx() }
                                    val gapPx = with(density) { 14.dp.toPx() }
                                    val handleClearancePx = with(density) { 26.dp.toPx() }
                                    val tbW = toolbarMeasuredSize.width.takeIf { it > 0 }?.toFloat()
                                        ?: with(density) { 280.dp.toPx() }
                                    val tbH = toolbarMeasuredSize.height.takeIf { it > 0 }?.toFloat()
                                        ?: with(density) { 116.dp.toPx() }

                                    val selLeft = (pageRect.left - rootRect.left) + selMinLeft * pageRect.width
                                    val selTop = (pageRect.top - rootRect.top) + selMinTop * pageRect.height
                                    val selRight = (pageRect.left - rootRect.left) + selMaxRight * pageRect.width
                                    val selBottom = (pageRect.top - rootRect.top) + selMaxBottom * pageRect.height

                                    val desiredX = ((selLeft + selRight) / 2f) - (tbW / 2f)
                                    val clampedX = desiredX.coerceIn(
                                        marginPx,
                                        (rootRect.width - tbW - marginPx).coerceAtLeast(marginPx)
                                    )

                                    val aboveY = selTop - tbH - gapPx
                                    val belowY = selBottom + handleClearancePx + gapPx
                                    val chosenY = if (aboveY >= marginPx) {
                                        aboveY
                                    } else {
                                        belowY
                                    }.coerceIn(
                                        marginPx,
                                        (rootRect.height - tbH - marginPx).coerceAtLeast(marginPx)
                                    )
                                    IntOffset(clampedX.roundToInt(), chosenY.roundToInt()).also {
                                        lastToolbarOffset = it
                                    }
                                } else {
                                    lastToolbarOffset
                                }

                                fun applyLineMarkup(kind: String, color: Color) {
                                    val list = pageTextMarkups.getOrPut(targetPage) { mutableListOf() }
                                    mergedLines.forEach { lineBox ->
                                        list.add(
                                            PageTextMarkup(
                                                id = System.nanoTime(),
                                                pageIndex = targetPage,
                                                normLeft = lineBox.normLeft,
                                                normTop = lineBox.normTop,
                                                normRight = lineBox.normRight,
                                                normBottom = lineBox.normBottom,
                                                kind = kind,
                                                color = color
                                            )
                                        )
                                    }
                                    persistAnnotationsNow()
                                    clearTextSelection()
                                }

                                Box(
                                    modifier = Modifier
                                        .offset { toolbarOffsetPx }
                                ) {
                                    if (!showFontStylePanel) {
                                        PdfTextSelectionToolbar(
                                            onCopy = {
                                                val copied = buildSelectedText(selectedSlice)
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Selected PDF Text", copied))
                                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                                clearTextSelection()
                                            },
                                            onHighlight = {
                                                applyLineMarkup("HIGHLIGHT", Color(0xFFFFEB3B))
                                            },
                                            onUnderline = {
                                                applyLineMarkup("UNDERLINE", Color(0xFF1976D2))
                                            },
                                            onStrikethrough = {
                                                applyLineMarkup("STRIKETHROUGH", Color(0xFFE53935))
                                            },
                                            onBold = {
                                                val list = pageStyledTexts.getOrPut(targetPage) { mutableListOf() }
                                                mergedLines.forEach { lineBox ->
                                                    list.add(
                                                        PdfStyledTextAnnotation(
                                                            id = System.nanoTime(),
                                                            pageIndex = targetPage,
                                                            normLeft = lineBox.normLeft,
                                                            normTop = lineBox.normTop,
                                                            normRight = lineBox.normRight,
                                                            normBottom = lineBox.normBottom,
                                                            text = lineBox.text,
                                                            fontFamily = "Sans",
                                                            fontSizeSp = 13f,
                                                            isBold = true,
                                                            isItalic = false,
                                                            textColorArgb = 0xFF111827L
                                                        )
                                                    )
                                                }
                                                persistAnnotationsNow()
                                                Toast.makeText(context, "Bold text annotation applied", Toast.LENGTH_SHORT).show()
                                                clearTextSelection()
                                            },
                                            onFontStyle = {
                                                showFontStylePanel = true
                                            },
                                            onSizeMeasured = { toolbarMeasuredSize = it }
                                        )
                                    } else {
                                        PdfFontStylePanel(
                                            initialFontFamily = "Sans",
                                            initialFontSizeSp = 13f,
                                            initialIsBold = true,
                                            initialIsItalic = false,
                                            initialColorArgb = 0xFF111827L,
                                            onApply = { family, sizeSp, bold, italic, colorArgb ->
                                                val list = pageStyledTexts.getOrPut(targetPage) { mutableListOf() }
                                                mergedLines.forEach { lineBox ->
                                                    list.add(
                                                        PdfStyledTextAnnotation(
                                                            id = System.nanoTime(),
                                                            pageIndex = targetPage,
                                                            normLeft = lineBox.normLeft,
                                                            normTop = lineBox.normTop,
                                                            normRight = lineBox.normRight,
                                                            normBottom = lineBox.normBottom,
                                                            text = lineBox.text,
                                                            fontFamily = family,
                                                            fontSizeSp = sizeSp,
                                                            isBold = bold,
                                                            isItalic = italic,
                                                            textColorArgb = colorArgb
                                                        )
                                                    )
                                                }
                                                persistAnnotationsNow()
                                                Toast.makeText(context, "Text style annotation applied", Toast.LENGTH_SHORT).show()
                                                clearTextSelection()
                                            },
                                            onDismiss = { showFontStylePanel = false }
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom Controls Row: Page Indicator + Prev/Next (Left) & Fit/Zoom Controller (Right)
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showControls || isDrawMode || showThumbnailsSidebar,
                            enter = fadeIn() + slideInVertically { it },
                            exit = fadeOut() + slideOutVertically { it },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Page Indicator, Prev/Next & Thumbnails Toggle
                            if (pageCount > 0) {
                                val currentPageIdx by remember {
                                    derivedStateOf {
                                        (when {
                                            isBookMode -> bookCurrentPage
                                            isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
                                            else -> listState.firstVisibleItemIndex
                                        }).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                    }
                                }
                                val currentPage = currentPageIdx + 1
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                        shape = RoundedCornerShape(12.dp),
                                        shadowElevation = 4.dp,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                        ) {
                                            TactileIconButton(
                                                onClick = {
                                                    val prev = (currentPageIdx - 1).coerceAtLeast(0)
                                                    if (isBookMode) {
                                                        bookCurrentPage = prev
                                                    } else if (isHorizontalScroll) {
                                                        scope.launch { horizontalListState.animateScrollToItem(prev) }
                                                    } else {
                                                        scope.launch { listState.animateScrollToItem(prev) }
                                                    }
                                                },
                                                enabled = currentPageIdx > 0,
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.ChevronLeft,
                                                    contentDescription = "Previous Page",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            Text(
                                                text = "$currentPage / $pageCount",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clickable { showJumpToPageDialog = true }
                                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                            )
                                            TactileIconButton(
                                                onClick = {
                                                    val next = (currentPageIdx + 1).coerceAtMost(pageCount - 1)
                                                    if (isBookMode) {
                                                        bookCurrentPage = next
                                                    } else if (isHorizontalScroll) {
                                                        scope.launch { horizontalListState.animateScrollToItem(next) }
                                                    } else {
                                                        scope.launch { listState.animateScrollToItem(next) }
                                                    }
                                                },
                                                enabled = currentPageIdx < pageCount - 1,
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.ChevronRight,
                                                    contentDescription = "Next Page",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }

                            // Fit Mode + Quick Zoom Pill Controller
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (fitToScreen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    shape = RoundedCornerShape(12.dp),
                                    shadowElevation = 4.dp,
                                    modifier = Modifier.clickable {
                                        fitToScreen = !fitToScreen
                                        scale = 1f
                                        offset = Offset.Zero
                                        Toast.makeText(
                                            context,
                                            if (fitToScreen) "Fit to Screen" else "Fit to Width",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                ) {
                                    Text(
                                        text = if (fitToScreen) "Fit S" else "Fit W",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (fitToScreen) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                        }

                        // Fast-Scroll Page Scrubber for Large PDFs (vertical mode)
                        if (pageCount > 5 && !isBookMode && !isHorizontalScroll && !isDrawMode && scale <= 1.05f) {
                            var isScrubbing by remember { mutableStateOf(false) }
                            var scrubberTrackHeight by remember { mutableFloatStateOf(1f) }
                            var scrubberFraction by remember { mutableFloatStateOf(0f) }
                            val activeFraction by remember {
                                derivedStateOf {
                                    if (isScrubbing) scrubberFraction
                                    else (listState.firstVisibleItemIndex / (pageCount - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight(0.68f)
                                    .padding(end = 4.dp)
                                    .width(28.dp)
                                    .pointerInput(pageCount) {
                                        detectDragGestures(
                                            onDragStart = { startOffset ->
                                                isScrubbing = true
                                                scrubberTrackHeight = size.height.coerceAtLeast(1).toFloat()
                                                val frac = (startOffset.y / scrubberTrackHeight).coerceIn(0f, 1f)
                                                scrubberFraction = frac
                                                val target = (frac * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
                                                scope.launch { listState.scrollToItem(target) }
                                            },
                                            onDragEnd = { isScrubbing = false },
                                            onDragCancel = { isScrubbing = false },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val frac = (change.position.y / scrubberTrackHeight).coerceIn(0f, 1f)
                                                scrubberFraction = frac
                                                val target = (frac * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
                                                scope.launch { listState.scrollToItem(target) }
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.TopEnd
                            ) {
                                val thumbOffsetDp = (activeFraction * 260f).dp
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.offset(y = thumbOffsetDp)
                                ) {
                                    if (isScrubbing) {
                                        val scrubPage = (activeFraction * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1) + 1
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(10.dp),
                                            shadowElevation = 4.dp
                                        ) {
                                            Text(
                                                text = "$scrubPage / $pageCount",
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        color = if (isScrubbing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.size(width = 8.dp, height = 36.dp)
                                    ) {}
                                }
                            }
                        }

                        // Vivo DocMaster-style Bottom-Center Floating Zoom Percentage Indicator
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showZoomIndicator,
                            enter = fadeIn(animationSpec = androidx.compose.animation.core.tween(120)),
                            exit = fadeOut(animationSpec = androidx.compose.animation.core.tween(220)),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 64.dp)
                        ) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.74f),
                                shape = RoundedCornerShape(20.dp),
                                shadowElevation = 6.dp
                            ) {
                                Text(
                                    text = "${(scale * 100).roundToInt().coerceIn(100, 500)}%",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }

                        // Collapsible Page Thumbnails Sidebar
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showThumbnailsSidebar && pageCount > 0,
                            enter = slideInHorizontally { -it },
                            exit = slideOutHorizontally { -it },
                            modifier = Modifier.align(Alignment.CenterStart)
                        ) {
                            val thumbnailListState = rememberLazyListState()
                            val activeThumbPage by remember {
                                derivedStateOf {
                                    when {
                                        isBookMode -> bookCurrentPage
                                        isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
                                        else -> listState.firstVisibleItemIndex
                                    }.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                }
                            }
                            LaunchedEffect(showThumbnailsSidebar) {
                                if (showThumbnailsSidebar && pageCount > 0) {
                                    thumbnailListState.scrollToItem(activeThumbPage)
                                }
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                shape = RoundedCornerShape(16.dp),
                                shadowElevation = 8.dp,
                                tonalElevation = 4.dp,
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                                    .padding(start = 8.dp, top = 68.dp, bottom = 60.dp)
                                    .width(120.dp)
                                    .fillMaxHeight()
                            ) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Pages",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        IconButton(
                                            onClick = { showThumbnailsSidebar = false },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Close Thumbnails",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    LazyColumn(
                                        state = thumbnailListState,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        items(
                                            count = pageCount,
                                            key = { it }
                                        ) { index ->
                                            PdfThumbnailItem(
                                                renderer = pdfRenderer,
                                                pageIndex = index,
                                                renderLock = renderLock,
                                                isSelected = (index == activeThumbPage),
                                                readingMode = readingMode,
                                                onClick = {
                                                    if (isBookMode) {
                                                        bookCurrentPage = index
                                                    } else if (isHorizontalScroll) {
                                                        scope.launch { horizontalListState.animateScrollToItem(index) }
                                                    } else {
                                                        scope.launch { listState.animateScrollToItem(index) }
                                                    }
                                                }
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
    }

    if (showReadingModeDialog) {
        AlertDialog(
            onDismissRequest = { showReadingModeDialog = false },
            title = {
                Text("Select Reading Mode", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderReadingMode.entries.forEach { mode ->
                        val isSelected = (readingMode == mode)
                        Surface(
                            onClick = {
                                readingMode = mode
                                isNightMode = (mode == ReaderReadingMode.NIGHT)
                                readerPrefs.edit().putString("global_reading_mode", mode.name).apply()
                                showReadingModeDialog = false
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when (mode) {
                                        ReaderReadingMode.NORMAL -> "☀️"
                                        ReaderReadingMode.NIGHT -> "🌙"
                                        ReaderReadingMode.SEPIA -> "📜"
                                        ReaderReadingMode.EYE_COMFORT -> "👓"
                                    },
                                    fontSize = 20.sp
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReadingModeDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // File Info Dialog
    if (showFileInfoDialog) {
        FileInfoDialog(
            file = activeFile,
            pageCount = pageCount,
            onDismiss = { showFileInfoDialog = false }
        )
    }

    // Table of Contents Dialog (PDF Outline Tree)
    if (showTocDialog) {
        AlertDialog(
            onDismissRequest = { showTocDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Table of Contents", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                if (isLoadingToc) {
                    Box(modifier = Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 3.dp)
                    }
                } else if (outlineItems.isEmpty()) {
                    Text("This document does not contain an embedded Table of Contents / Outline tree.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp)) {
                        items(outlineItems) { item ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable {
                                        showTocDialog = false
                                        val p = item.pageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                        if (isBookMode) {
                                            bookCurrentPage = p
                                        } else {
                                            scope.launch { listState.animateScrollToItem(p) }
                                        }
                                    },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp).padding(start = (item.depth * 14).dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (item.depth == 0) FontWeight.SemiBold else FontWeight.Normal),
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "p. ${item.pageIndex + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTocDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showBookmarksDialog) {
        AlertDialog(
            onDismissRequest = { showBookmarksDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Bookmarked Pages", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                if (bookmarkedPages.isEmpty()) {
                    Text("No pages bookmarked yet. Tap the bookmark icon in the top bar to bookmark the current page.")
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(bookmarkedPages.sorted().toList()) { pIndex ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    showBookmarksDialog = false
                                    if (isBookMode) {
                                        bookCurrentPage = pIndex
                                    } else {
                                        scope.launch { listState.animateScrollToItem(pIndex) }
                                    }
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Page ${pIndex + 1}", fontWeight = FontWeight.SemiBold)
                                    IconButton(
                                        onClick = { toggleBookmark(pIndex) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(com.apusapp.ui.components.ApusIcons.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBookmarksDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showTextSelectionDialog) {
        val curPageIdx = when {
            isBookMode -> bookCurrentPage
            isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
            else -> listState.firstVisibleItemIndex
        }
        var extractedText by remember { mutableStateOf("Extracting page text...") }
        var isExtracting by remember { mutableStateOf(true) }
        var targetMarkupPhrase by remember { mutableStateOf("") }
        var markupKind by remember { mutableStateOf("HIGHLIGHT") } // "HIGHLIGHT", "UNDERLINE", "STRIKETHROUGH"
        var markupColor by remember { mutableStateOf(Color(0xFFFFEB3B)) }

        var usedOcrForSelection by remember { mutableStateOf(false) }

        LaunchedEffect(curPageIdx) {
            withContext(Dispatchers.IO) {
                val (txt, usedOcr) = com.apusapp.pdf.parser.PDFParserEngine.extractPageTextSmart(
                    context = context,
                    file = activeFile,
                    sourceUri = sourceUri,
                    pageIndex0Based = curPageIdx
                )
                withContext(Dispatchers.Main) {
                    usedOcrForSelection = usedOcr
                    extractedText = if (txt.isBlank()) "No selectable text found on Page ${curPageIdx + 1}." else txt
                    isExtracting = false
                }
            }
        }

        AlertDialog(
            onDismissRequest = { showTextSelectionDialog = false },
            icon = {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            },
            title = {
                Text("Page ${curPageIdx + 1} Select & Annotate Text", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isExtracting) {
                        Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    } else {
                        Text(
                            text = if (usedOcrForSelection) "OCR-extracted text from scanned page (select & copy):" else "Select & copy text below, or enter/paste a phrase to mark:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Box(modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 180.dp)) {
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                Text(
                                    text = extractedText,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.verticalScroll(rememberScrollState())
                                )
                            }
                        }
                        HorizontalDivider()
                        OutlinedTextField(
                            value = targetMarkupPhrase,
                            onValueChange = { targetMarkupPhrase = it },
                            label = { Text("Text to Highlight / Underline / Strike") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = markupKind == "HIGHLIGHT",
                                onClick = { markupKind = "HIGHLIGHT" },
                                label = { Text("Highlight") }
                            )
                            FilterChip(
                                selected = markupKind == "UNDERLINE",
                                onClick = { markupKind = "UNDERLINE" },
                                label = { Text("Underline") }
                            )
                            FilterChip(
                                selected = markupKind == "STRIKETHROUGH",
                                onClick = { markupKind = "STRIKETHROUGH" },
                                label = { Text("Strike") }
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(
                                Color(0xFFFFEB3B),
                                Color(0xFF69F0AE),
                                Color(0xFF40C4FF),
                                Color(0xFFFF80AB),
                                Color(0xFFE53935)
                            ).forEach { swatch ->
                                Surface(
                                    shape = CircleShape,
                                    color = swatch,
                                    border = if (markupColor == swatch) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else null,
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clickable { markupColor = swatch }
                                ) {}
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            FilledTonalButton(
                                enabled = targetMarkupPhrase.isNotBlank(),
                                onClick = {
                                    val phrase = targetMarkupPhrase.trim()
                                    scope.launch {
                                        val rects = findTextBoundsOnPage(activeFile, curPageIdx, phrase)
                                        if (rects.isEmpty()) {
                                            Toast.makeText(context, "Text not found on Page ${curPageIdx + 1}", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val list = pageTextMarkups.getOrPut(curPageIdx) { mutableListOf() }
                                            rects.forEach { r ->
                                                list.add(
                                                    PageTextMarkup(
                                                        id = System.nanoTime(),
                                                        pageIndex = curPageIdx,
                                                        normLeft = r.left,
                                                        normTop = r.top,
                                                        normRight = r.right,
                                                        normBottom = r.bottom,
                                                        kind = markupKind,
                                                        color = markupColor
                                                    )
                                                )
                                            }
                                            Toast.makeText(context, "Marked ${rects.size} match(es)", Toast.LENGTH_SHORT).show()
                                            showTextSelectionDialog = false
                                        }
                                    }
                                }
                            ) {
                                Text("Apply")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("PDF Text", extractedText))
                        Toast.makeText(context, "Page text copied to clipboard", Toast.LENGTH_SHORT).show()
                        showTextSelectionDialog = false
                    },
                    enabled = !isExtracting && extractedText.isNotBlank(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Copy All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTextSelectionDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // Text Note / Text Box Dialog
    if (showTextNoteDialog) {
        val curNotePage = when {
            isBookMode -> bookCurrentPage
            isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
            else -> listState.firstVisibleItemIndex
        }
        var noteText by remember(editingTextNote) { mutableStateOf(editingTextNote?.text ?: "") }
        var noteColor by remember(editingTextNote) { mutableStateOf(editingTextNote?.color ?: Color(0xFFFFF59D)) }
        AlertDialog(
            onDismissRequest = {
                showTextNoteDialog = false
                editingTextNote = null
            },
            title = { Text(if (editingTextNote != null) "Edit Text Note" else "Add Text Note", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Note / Comment") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Color(0xFFFFF59D),
                            Color(0xFFBBDEFB),
                            Color(0xFFC8E6C9),
                            Color(0xFFF8BBD0),
                            Color(0xFFFFFFFF)
                        ).forEach { swatch ->
                            Surface(
                                shape = CircleShape,
                                color = swatch,
                                border = BorderStroke(
                                    width = if (noteColor == swatch) 2.dp else 1.dp,
                                    color = if (noteColor == swatch) MaterialTheme.colorScheme.primary else Color.Gray
                                ),
                                modifier = Modifier
                                    .size(26.dp)
                                    .clickable { noteColor = swatch }
                            ) {}
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = noteText.isNotBlank(),
                    onClick = {
                        val targetPage = editingTextNote?.pageIndex ?: curNotePage
                        val list = pageTextNotes.getOrPut(targetPage) { mutableListOf() }
                        val existing = editingTextNote
                        if (existing != null) {
                            val idx = list.indexOfFirst { it.id == existing.id }
                            if (idx >= 0) {
                                list[idx] = existing.copy(text = noteText.trim(), color = noteColor)
                            }
                        } else {
                            list.add(
                                PageTextNote(
                                    id = System.nanoTime(),
                                    pageIndex = targetPage,
                                    normX = pendingNoteTapNorm.x,
                                    normY = pendingNoteTapNorm.y,
                                    text = noteText.trim(),
                                    color = noteColor
                                )
                            )
                        }
                        showTextNoteDialog = false
                        editingTextNote = null
                    }
                ) {
                    Text("Save Note")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (editingTextNote != null) {
                        TextButton(
                            onClick = {
                                val existing = editingTextNote
                                if (existing != null) {
                                    pageTextNotes[existing.pageIndex]?.removeAll { it.id == existing.id }
                                }
                                showTextNoteDialog = false
                                editingTextNote = null
                            }
                        ) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = {
                        showTextNoteDialog = false
                        editingTextNote = null
                    }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    // Jump to Page Dialog
    if (showJumpToPageDialog && pageCount > 0) {
        val currentPageNumber = if (isBookMode) bookCurrentPage + 1 else listState.firstVisibleItemIndex + 1
        JumpToPageDialog(
            currentPage = currentPageNumber,
            totalPages = pageCount,
            onJump = { targetPage ->
                val targetIndex = (targetPage - 1).coerceIn(0, pageCount - 1)
                if (isBookMode) {
                    bookCurrentPage = targetIndex
                } else {
                    scope.launch {
                        listState.scrollToItem(targetIndex)
                    }
                }
            },
            onDismiss = { showJumpToPageDialog = false }
        )
    }

    // Floating TTS Read Aloud Controller
    if (isTtsActive) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 8.dp,
            modifier = Modifier
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(
                    text = "Page $ttsCurrentPage",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                IconButton(
                    onClick = {
                        if (isTtsSpeaking) {
                            tts?.stop()
                            isTtsSpeaking = false
                        } else {
                            speakPage(ttsCurrentPage)
                        }
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (isTtsSpeaking) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = {
                        if (ttsCurrentPage < pageCount) {
                            ttsCurrentPage++
                            speakPage(ttsCurrentPage)
                            if (isBookMode) bookCurrentPage = ttsCurrentPage - 1
                            else scope.launch { listState.animateScrollToItem(ttsCurrentPage - 1) }
                        }
                    },
                    enabled = ttsCurrentPage < pageCount,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next Page")
                }
                IconButton(
                    onClick = {
                        tts?.stop()
                        isTtsSpeaking = false
                        isTtsActive = false
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close TTS", modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    // Advanced Watermark Dialog (Text + Image Logo, Opacity, Angle, Color)
    if (showWatermarkDialog) {
        var wmMode by remember { mutableStateOf("TEXT") } // "TEXT" or "IMAGE"
        var wmOpacity by remember { mutableFloatStateOf(0.30f) }
        var wmDiagonal by remember { mutableStateOf(true) }
        var wmColor by remember { mutableStateOf(Color(0xFF8C8C8C)) }
        var wmImageUri by remember { mutableStateOf<android.net.Uri?>(null) }
        val wmImagePicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri != null) wmImageUri = uri
        }
        val wmColors = listOf(
            Color(0xFF8C8C8C),
            Color(0xFFE53935),
            Color(0xFF1E88E5),
            Color(0xFF43A047),
            Color(0xFFFB8C00),
            Color(0xFF212121)
        )

        AlertDialog(
            onDismissRequest = { showWatermarkDialog = false },
            title = { Text("Add Watermark", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = wmMode == "TEXT",
                            onClick = { wmMode = "TEXT" },
                            label = { Text("Text") }
                        )
                        FilterChip(
                            selected = wmMode == "IMAGE",
                            onClick = { wmMode = "IMAGE" },
                            label = { Text("Image Logo") }
                        )
                    }

                    if (wmMode == "TEXT") {
                        OutlinedTextField(
                            value = watermarkInput,
                            onValueChange = { watermarkInput = it },
                            label = { Text("Watermark Text") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = wmDiagonal,
                                onClick = { wmDiagonal = true },
                                label = { Text("Diagonal") }
                            )
                            FilterChip(
                                selected = !wmDiagonal,
                                onClick = { wmDiagonal = false },
                                label = { Text("Horizontal") }
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            wmColors.forEach { swatch ->
                                Surface(
                                    shape = CircleShape,
                                    color = swatch,
                                    border = if (wmColor == swatch) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else null,
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clickable { wmColor = swatch }
                                ) {}
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { wmImagePicker.launch("image/*") },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (wmImageUri != null) "Change Logo Image" else "Choose Logo Image")
                        }
                    }

                    Column {
                        Text(
                            text = "Opacity: ${(wmOpacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = wmOpacity,
                            onValueChange = { wmOpacity = it },
                            valueRange = 0.10f..0.90f
                        )
                    }

                    // Live Mini Preview
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().height(72.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            if (wmMode == "TEXT") {
                                Text(
                                    text = watermarkInput.ifBlank { "WATERMARK" },
                                    color = wmColor.copy(alpha = wmOpacity),
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.rotate(if (wmDiagonal) -25f else 0f)
                                )
                            } else {
                                Text(
                                    text = if (wmImageUri != null) "Logo ready (${(wmOpacity * 100).roundToInt()}% opacity)" else "No logo selected",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWatermarkDialog = false
                        val argb = android.graphics.Color.rgb(
                            (wmColor.red * 255).toInt(),
                            (wmColor.green * 255).toInt(),
                            (wmColor.blue * 255).toInt()
                        )
                        scope.launch(Dispatchers.IO) {
                            val res = if (wmMode == "TEXT") {
                                com.apusapp.utils.PdfHelper.addWatermarkToPdf(
                                    context = context,
                                    inputFile = activeFile,
                                    watermarkText = watermarkInput,
                                    opacity = wmOpacity,
                                    isDiagonal = wmDiagonal,
                                    colorArgb = argb
                                )
                            } else {
                                com.apusapp.utils.PdfHelper.addImageWatermarkToPdf(
                                    context = context,
                                    inputFile = activeFile,
                                    imageUri = wmImageUri!!,
                                    opacity = wmOpacity
                                )
                            }
                            withContext(Dispatchers.Main) {
                                res.fold(
                                    onSuccess = { Toast.makeText(context, "Watermark added: ${it.name}", Toast.LENGTH_SHORT).show() },
                                    onFailure = { Toast.makeText(context, "Failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                                )
                            }
                        }
                    },
                    enabled = if (wmMode == "TEXT") watermarkInput.isNotBlank() else wmImageUri != null
                ) {
                    Text("Apply Watermark")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWatermarkDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Rename PDF Dialog
    if (showRenameDialog) {
        var newNameText by remember { mutableStateOf(activeFile.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename PDF", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter a new file name:", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = newNameText,
                        onValueChange = { newNameText = it },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newNameText.trim()
                        if (clean.isNotEmpty()) {
                            val newFileName = if (clean.endsWith(".pdf", ignoreCase = true)) clean else "$clean.pdf"
                            val newTarget = File(activeFile.parentFile, newFileName)
                            if (activeFile.renameTo(newTarget)) {
                                activeFile = newTarget
                                Toast.makeText(context, "Renamed successfully", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Rename failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                        showRenameDialog = false
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            },
            shape = RoundedCornerShape(20.dp)
        )
    }

    // Delete PDF Confirmation Dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            icon = {
                Icon(
                    imageVector = com.apusapp.ui.components.ApusIcons.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = { Text("Move to Recycle Bin?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Are you sure you want to move \"${activeFile.name}\" to the Recycle Bin? You can restore it anytime within 30 days.",
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        scope.launch {
                            val res = com.apusapp.utils.TrashManager.moveToTrash(context, activeFile)
                            res.fold(
                                onSuccess = {
                                    Toast.makeText(context, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                },
                                onFailure = {
                                    if (activeFile.delete()) {
                                        Toast.makeText(context, "File deleted", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                            com.apusapp.utils.RecentFilesManager.removeFile(context, activeFile)
                            onBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Move to Bin")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            },
            shape = RoundedCornerShape(20.dp)
        )
    }

    // Save as Images Dialog (JPG / JPEG / PNG)
    if (showSaveAsImagesDialog) {
        AlertDialog(
            onDismissRequest = { if (!isSavingImages) showSaveAsImagesDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Image,
                    contentDescription = null,
                    tint = ApusCoral,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = { Text("Save as Images", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Choose image format and export range:", style = MaterialTheme.typography.bodyMedium)

                    // Format Selector: JPG, JPEG, PNG
                    Text("Image Format", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, color = ApusCoral)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("PNG", "JPG", "JPEG").forEach { format ->
                            val isSelected = selectedImageFormat == format
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedImageFormat = format },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) ApusCoral else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                ),
                                color = if (isSelected) ApusCoral.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = format,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) ApusCoral else MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }

                    // Page Range Selector
                    Text("Export Range", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, color = ApusCoral)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // 1. All Pages
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { exportRangeType = ExportRangeType.ALL_PAGES },
                            shape = RoundedCornerShape(10.dp),
                            color = if (exportRangeType == ExportRangeType.ALL_PAGES) ApusCoral.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("All Pages ($pageCount ${if (pageCount == 1) "Page" else "Pages"})", style = MaterialTheme.typography.bodyMedium)
                                RadioButton(
                                    selected = exportRangeType == ExportRangeType.ALL_PAGES,
                                    onClick = { exportRangeType = ExportRangeType.ALL_PAGES },
                                    colors = RadioButtonDefaults.colors(selectedColor = ApusCoral)
                                )
                            }
                        }

                        // 2. Current Page Only
                        val currentPage = (listState.firstVisibleItemIndex + 1).coerceAtMost(pageCount.coerceAtLeast(1))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { exportRangeType = ExportRangeType.CURRENT_PAGE },
                            shape = RoundedCornerShape(10.dp),
                            color = if (exportRangeType == ExportRangeType.CURRENT_PAGE) ApusCoral.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Current Page Only (Page $currentPage)", style = MaterialTheme.typography.bodyMedium)
                                RadioButton(
                                    selected = exportRangeType == ExportRangeType.CURRENT_PAGE,
                                    onClick = { exportRangeType = ExportRangeType.CURRENT_PAGE },
                                    colors = RadioButtonDefaults.colors(selectedColor = ApusCoral)
                                )
                            }
                        }

                        // 3. Custom Range
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { exportRangeType = ExportRangeType.CUSTOM },
                            shape = RoundedCornerShape(10.dp),
                            color = if (exportRangeType == ExportRangeType.CUSTOM) ApusCoral.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Custom Range (e.g. 1-3, 5)", style = MaterialTheme.typography.bodyMedium)
                                    RadioButton(
                                        selected = exportRangeType == ExportRangeType.CUSTOM,
                                        onClick = { exportRangeType = ExportRangeType.CUSTOM },
                                        colors = RadioButtonDefaults.colors(selectedColor = ApusCoral)
                                    )
                                }

                                if (exportRangeType == ExportRangeType.CUSTOM) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = customRangeInput,
                                        onValueChange = { customRangeInput = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        placeholder = { Text("e.g. 1-3, 5 (Max $pageCount)", style = MaterialTheme.typography.bodySmall) },
                                        label = { Text("Pages (e.g. 1-3, 5)", style = MaterialTheme.typography.bodySmall) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = ApusCoral,
                                            focusedLabelColor = ApusCoral,
                                            cursorColor = ApusCoral
                                        ),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done)
                                    )
                                    val parsedCount = remember(customRangeInput, pageCount) {
                                        parseCustomPages(customRangeInput, pageCount).size
                                    }
                                    if (customRangeInput.isNotBlank()) {
                                        Text(
                                            text = if (parsedCount > 0) "$parsedCount page(s) will be exported" else "No valid pages in 1-$pageCount",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (parsedCount > 0) ApusCoral else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.padding(top = 4.dp, start = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isSavingImages) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = ApusCoral)
                            Text("Exporting and saving images...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isSavingImages) {
                            isSavingImages = true
                            scope.launch(Dispatchers.IO) {
                                try {
                                    var pfd: ParcelFileDescriptor? = null
                                    try {
                                        pfd = ParcelFileDescriptor.open(activeFile, ParcelFileDescriptor.MODE_READ_ONLY)
                                    } catch (_: Exception) {}

                                    if (pfd == null) {
                                        val temp = File(context.cacheDir, "temp_render_${System.currentTimeMillis()}.pdf")
                                        FileInputStream(activeFile).use { input ->
                                            FileOutputStream(temp).use { output -> input.copyTo(output) }
                                        }
                                        pfd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
                                    }

                                    val nonNullPfd = pfd ?: throw IllegalStateException("Could not open file descriptor")
                                    val renderer = PdfRenderer(nonNullPfd)
                                    val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                                    val outputDir = File(picturesDir, "ApusPDF").apply { if (!exists()) mkdirs() }

                                    val baseName = activeFile.nameWithoutExtension
                                    val timestamp = System.currentTimeMillis()
                                    val ext = if (selectedImageFormat == "PNG") "png" else if (selectedImageFormat == "JPEG") "jpeg" else "jpg"
                                    val compressFormat = if (selectedImageFormat == "PNG") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG

                                    val pagesToExport = when (exportRangeType) {
                                        ExportRangeType.ALL_PAGES -> (0 until renderer.pageCount).toList()
                                        ExportRangeType.CURRENT_PAGE -> listOf(listState.firstVisibleItemIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0)))
                                        ExportRangeType.CUSTOM -> {
                                            val custom = parseCustomPages(customRangeInput, renderer.pageCount)
                                            if (custom.isEmpty()) {
                                                withContext(Dispatchers.Main) {
                                                    isSavingImages = false
                                                    HapticManager.error()
                                                    Toast.makeText(context, "Please enter valid page numbers between 1 and ${renderer.pageCount}", Toast.LENGTH_LONG).show()
                                                }
                                                renderer.close()
                                                nonNullPfd.close()
                                                return@launch
                                            }
                                            custom
                                        }
                                    }
                                    val savedFiles = mutableListOf<String>()

                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        for (pageIdx in pagesToExport) {
                                            val page = renderer.openPage(pageIdx)
                                            val scaleFactor = 2
                                            val bitmap = Bitmap.createBitmap(page.width * scaleFactor, page.height * scaleFactor, Bitmap.Config.ARGB_8888)
                                            val canvas = android.graphics.Canvas(bitmap)
                                            canvas.drawColor(android.graphics.Color.WHITE)
                                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                            val imgFileName = "${baseName}_page_${pageIdx + 1}_$timestamp.$ext"
                                            val contentValues = ContentValues().apply {
                                                put(MediaStore.MediaColumns.DISPLAY_NAME, imgFileName)
                                                put(MediaStore.MediaColumns.MIME_TYPE, if (selectedImageFormat == "PNG") "image/png" else "image/jpeg")
                                                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ApusPDF")
                                                put(MediaStore.MediaColumns.IS_PENDING, 1)
                                            }
                                            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                                            if (uri != null) {
                                                context.contentResolver.openOutputStream(uri)?.use { out ->
                                                    bitmap.compress(compressFormat, 95, out)
                                                }
                                                contentValues.clear()
                                                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                                                context.contentResolver.update(uri, contentValues, null, null)
                                                savedFiles.add("Pictures/ApusPDF/$imgFileName")
                                            }
                                            page.close()
                                            bitmap.recycle()
                                        }
                                    } else {
                                        for (pageIdx in pagesToExport) {
                                            val page = renderer.openPage(pageIdx)
                                            val scaleFactor = 2
                                            val bitmap = Bitmap.createBitmap(page.width * scaleFactor, page.height * scaleFactor, Bitmap.Config.ARGB_8888)
                                            val canvas = android.graphics.Canvas(bitmap)
                                            canvas.drawColor(android.graphics.Color.WHITE)
                                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                            val outFile = File(outputDir, "${baseName}_page_${pageIdx + 1}_$timestamp.$ext")
                                            FileOutputStream(outFile).use { out ->
                                                bitmap.compress(compressFormat, 95, out)
                                            }
                                            savedFiles.add(outFile.absolutePath)
                                            page.close()
                                            bitmap.recycle()
                                        }
                                    }

                                    renderer.close()
                                    nonNullPfd.close()

                                    MediaScannerConnection.scanFile(
                                        context,
                                        savedFiles.toTypedArray(),
                                        arrayOf(if (selectedImageFormat == "PNG") "image/png" else "image/jpeg"),
                                        null
                                    )

                                    withContext(Dispatchers.Main) {
                                        isSavingImages = false
                                        showSaveAsImagesDialog = false
                                        HapticManager.success()
                                        Toast.makeText(context, "Saved ${savedFiles.size} image(s) to Pictures/ApusPDF", Toast.LENGTH_LONG).show()
                                    }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        isSavingImages = false
                                        HapticManager.error()
                                        Toast.makeText(context, "Failed to export images: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    },
                    enabled = !isSavingImages,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ApusCoral)
                ) {
                    Text("Save Images")
                }
            },
            dismissButton = {
                if (!isSavingImages) {
                    TextButton(onClick = { showSaveAsImagesDialog = false }) {
                        Text("Cancel")
                    }
                }
            },
            shape = RoundedCornerShape(20.dp)
        )
    }

    // Quick Sign / Draw Signature Dialog
    if (showSignatureDialog) {
        val curSignPage = when {
            isBookMode -> bookCurrentPage
            isHorizontalScroll -> horizontalListState.firstVisibleItemIndex
            else -> listState.firstVisibleItemIndex
        }.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        var signMode by remember { mutableStateOf("DRAW") } // "DRAW" or "TYPE"
        var sigStrokes by remember { mutableStateOf<List<List<Offset>>>(emptyList()) }
        var curSigStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
        var padWidth by remember { mutableIntStateOf(600) }
        var padHeight by remember { mutableIntStateOf(240) }
        var placeOnLastPage by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showSignatureDialog = false },
            title = { Text("Signature", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = signMode == "DRAW",
                            onClick = { signMode = "DRAW" },
                            label = { Text("Draw") }
                        )
                        FilterChip(
                            selected = signMode == "TYPE",
                            onClick = { signMode = "TYPE" },
                            label = { Text("Type") }
                        )
                    }

                    if (signMode == "DRAW") {
                        if (savedSignatureBitmap != null && sigStrokes.isEmpty()) {
                            Text(
                                text = "Saved signature ready (or draw a new one below):",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth().height(72.dp)
                            ) {
                                Image(
                                    bitmap = savedSignatureBitmap!!.asImageBitmap(),
                                    contentDescription = "Saved Signature",
                                    modifier = Modifier.fillMaxSize().padding(6.dp)
                                )
                            }
                        }
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth().height(140.dp)
                        ) {
                            androidx.compose.foundation.Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(Unit) {
                                        detectDragGestures(
                                            onDragStart = { off -> curSigStroke = listOf(off) },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                curSigStroke = curSigStroke + change.position
                                            },
                                            onDragEnd = {
                                                if (curSigStroke.size > 1) {
                                                    sigStrokes = sigStrokes + listOf(curSigStroke)
                                                }
                                                curSigStroke = emptyList()
                                            }
                                        )
                                    }
                            ) {
                                padWidth = size.width.toInt().coerceAtLeast(200)
                                padHeight = size.height.toInt().coerceAtLeast(100)
                                (sigStrokes + listOf(curSigStroke)).forEach { pts ->
                                    if (pts.size > 1) {
                                        val p = ComposePath()
                                        p.moveTo(pts[0].x, pts[0].y)
                                        for (i in 1 until pts.size) p.lineTo(pts[i].x, pts[i].y)
                                        drawPath(
                                            path = p,
                                            color = Color(0xFF0D2B52),
                                            style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = {
                                sigStrokes = emptyList()
                                curSigStroke = emptyList()
                            }) {
                                Text("Clear Pad")
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = signatureText,
                            onValueChange = { signatureText = it },
                            label = { Text("Full Name / Initials") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !placeOnLastPage,
                            onClick = { placeOnLastPage = false },
                            label = { Text("Page ${curSignPage + 1}") }
                        )
                        FilterChip(
                            selected = placeOnLastPage,
                            onClick = { placeOnLastPage = true },
                            label = { Text("Last Page") }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetPage = if (placeOnLastPage) (pageCount - 1).coerceAtLeast(0) else curSignPage
                        if (signMode == "DRAW") {
                            val bmpToUse = if (sigStrokes.isNotEmpty()) {
                                val bmp = Bitmap.createBitmap(padWidth, padHeight, Bitmap.Config.ARGB_8888)
                                val c = android.graphics.Canvas(bmp)
                                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    color = android.graphics.Color.rgb(13, 43, 82)
                                    style = android.graphics.Paint.Style.STROKE
                                    strokeWidth = 7f
                                    strokeCap = android.graphics.Paint.Cap.ROUND
                                    strokeJoin = android.graphics.Paint.Join.ROUND
                                }
                                sigStrokes.forEach { pts ->
                                    if (pts.size > 1) {
                                        val path = android.graphics.Path()
                                        path.moveTo(pts[0].x, pts[0].y)
                                        for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
                                        c.drawPath(path, paint)
                                    }
                                }
                                runCatching {
                                    FileOutputStream(File(context.filesDir, "saved_signature.png")).use { out ->
                                        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                                    }
                                }
                                savedSignatureBitmap = bmp
                                bmp
                            } else {
                                savedSignatureBitmap
                            }
                            if (bmpToUse != null) {
                                pageSignatures.getOrPut(targetPage) { mutableListOf() }.add(
                                    PageSignaturePlacement(
                                        id = System.nanoTime(),
                                        pageIndex = targetPage,
                                        normX = 0.55f,
                                        normY = 0.78f,
                                        signatureBitmap = bmpToUse
                                    )
                                )
                                showSignatureDialog = false
                                Toast.makeText(context, "Signature placed on Page ${targetPage + 1} (drag to move)", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Please draw a signature first", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            if (signatureText.isNotBlank()) {
                                pageSignatures.getOrPut(targetPage) { mutableListOf() }.add(
                                    PageSignaturePlacement(
                                        id = System.nanoTime(),
                                        pageIndex = targetPage,
                                        normX = 0.55f,
                                        normY = 0.78f,
                                        signatureText = signatureText.trim()
                                    )
                                )
                                appliedSignature = signatureText
                                showSignatureDialog = false
                                Toast.makeText(context, "Signature placed on Page ${targetPage + 1} (drag to move)", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save & Place")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignatureDialog = false }) {
                    Text("Cancel")
                }
            },
            shape = RoundedCornerShape(20.dp)
        )
    }
}

private fun sharePdfFile(context: Context, file: File) {
    try {
        if (!file.exists()) {
            Toast.makeText(context, "File does not exist or has been deleted", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share ${file.name} via...")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(context, "Cannot share PDF: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

private fun sharePdfFile(context: Context, filePath: String) {
    sharePdfFile(context, File(filePath))
}

private fun openWith(context: Context, file: File) {
    try {
        if (!file.exists()) {
            Toast.makeText(context, "File does not exist or has been deleted", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Open with")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(context, "No compatible application found to open this file", Toast.LENGTH_SHORT).show()
    }
}

private fun saveCurrentFile(
    context: Context,
    file: File,
    appliedSignature: String?,
    customFileName: String? = null,
    onFileSaved: (File) -> Unit,
) {
    try {
        if (!file.exists()) {
            Toast.makeText(context, "Cannot save: file not found", Toast.LENGTH_SHORT).show()
            return
        }
        val isCached = file.absolutePath.startsWith(context.cacheDir.absolutePath)
        val targetDir = if (isCached) {
            com.apusapp.utils.StorageLocationManager.getTargetDirectory(context)
        } else {
            file.parentFile ?: com.apusapp.utils.StorageLocationManager.getTargetDirectory(context)
        }

        val destFile = File(targetDir, customFileName ?: file.name)

        if (!appliedSignature.isNullOrBlank()) {
            // Embed signature onto the document using PDFBox
            runCatching {
                com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { doc ->
                    val lastPage = doc.getPage(doc.numberOfPages - 1)
                    val contentStream = com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
                        doc,
                        lastPage,
                        com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND,
                        true,
                        true
                    )
                    contentStream.use { cs ->
                        cs.beginText()
                        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD_OBLIQUE, 18f)
                        cs.setNonStrokingColor(0f, 51f / 255f, 102f / 255f)
                        cs.newLineAtOffset((lastPage.mediaBox.width - 220f).coerceAtLeast(20f), 50f)
                        cs.showText("Signed: $appliedSignature")
                        cs.endText()
                    }
                    doc.save(destFile)
                }
            }.onFailure {
                if (destFile != file) {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        } else if (destFile != file) {
            FileInputStream(file).use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
        }

        MediaScannerConnection.scanFile(context, arrayOf(destFile.absolutePath), arrayOf("application/pdf"), null)
        com.apusapp.utils.RecentFilesManager.recordFile(context, destFile)
        onFileSaved(destFile)
        val msg = if (!appliedSignature.isNullOrBlank()) {
            "File saved with edits: ${destFile.name}"
        } else {
            "File saved: ${destFile.name}"
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Failed to save file: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun FileInfoDialog(
    file: File,
    pageCount: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var metadata by remember { mutableStateOf<com.apusapp.utils.PdfMetadata?>(null) }
    var structureSummary by remember { mutableStateOf<com.apusapp.pdf.parser.PdfStructureSummary?>(null) }
    var parserMeta by remember { mutableStateOf<com.apusapp.pdf.parser.PdfDocumentMetadataInfo?>(null) }
    var showEditMeta by remember { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        metadata = PdfHelper.getPdfMetadata(file)
        structureSummary = com.apusapp.pdf.parser.PDFParserEngine.analyzeDocumentStructure(context, file)
        parserMeta = com.apusapp.pdf.parser.PDFParserEngine.extractMetadata(context, file)
    }

    val fileSizeFormatted = remember(file.length()) {
        try {
            Formatter.formatFileSize(context, file.length())
        } catch (_: Exception) {
            "${file.length() / 1024} KB"
        }
    }

    val lastModifiedFormatted = remember(file.lastModified()) {
        try {
            val date = Date(file.lastModified())
            SimpleDateFormat("MMM dd, yyyy  hh:mm a", Locale.getDefault()).format(date)
        } catch (_: Exception) {
            "Unknown"
        }
    }

    if (showEditMeta && metadata != null) {
        var editTitle by remember { mutableStateOf(metadata!!.title) }
        var editAuthor by remember { mutableStateOf(metadata!!.author) }
        var editSubject by remember { mutableStateOf(metadata!!.subject) }
        var editKeywords by remember { mutableStateOf(metadata!!.keywords) }
        var isSavingMeta by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isSavingMeta) showEditMeta = false },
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
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editAuthor,
                        onValueChange = { editAuthor = it },
                        label = { Text("Author") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editSubject,
                        onValueChange = { editSubject = it },
                        label = { Text("Subject") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editKeywords,
                        onValueChange = { editKeywords = it },
                        label = { Text("Keywords (comma separated)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isSavingMeta = true
                        scope.launch {
                            val res = PdfHelper.updatePdfMetadata(
                                file = file,
                                title = editTitle.trim(),
                                author = editAuthor.trim(),
                                subject = editSubject.trim(),
                                keywords = editKeywords.trim()
                            )
                            isSavingMeta = false
                            if (res.isSuccess) {
                                metadata = PdfHelper.getPdfMetadata(file)
                                showEditMeta = false
                                Toast.makeText(context, "Metadata updated successfully", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Failed to update metadata", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = !isSavingMeta
                ) {
                    if (isSavingMeta) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditMeta = false }, enabled = !isSavingMeta) {
                    Text("Cancel")
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = "File info",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FileInfoField(label = "File Name", value = file.name)
                val effectivePageCount = if (pageCount > 0) pageCount else (metadata?.pageCount ?: 0)
                if (effectivePageCount > 0) {
                    FileInfoField(label = "Number of Pages", value = "$effectivePageCount ${if (effectivePageCount == 1) "Page" else "Pages"}")
                }
                FileInfoField(label = "File Size", value = fileSizeFormatted)
                metadata?.pdfVersion?.takeIf { it.isNotBlank() }?.let {
                    FileInfoField(label = "PDF Version", value = it)
                }
                if (metadata?.isEncrypted == true) {
                    FileInfoField(label = "Security", value = "Password Encrypted 🔒")
                }
                metadata?.title?.takeIf { it.isNotBlank() }?.let {
                    FileInfoField(label = "Title", value = it)
                }
                metadata?.author?.takeIf { it.isNotBlank() }?.let {
                    FileInfoField(label = "Author", value = it)
                }
                metadata?.subject?.takeIf { it.isNotBlank() }?.let {
                    FileInfoField(label = "Subject", value = it)
                }
                metadata?.keywords?.takeIf { it.isNotBlank() }?.let {
                    FileInfoField(label = "Keywords", value = it)
                }
                structureSummary?.let { s ->
                    FileInfoField(
                        label = "PDF Internals",
                        value = "PDF ${s.headerVersion} • ${s.outlineCount} Outlines • ${s.annotationCount} Annotations • ${s.links.size} Links"
                    )
                    if (s.formFieldCount > 0 || s.signatureCount > 0 || s.embeddedFileNames.isNotEmpty()) {
                        FileInfoField(
                            label = "Forms / Signatures / Attachments",
                            value = "${s.formFieldCount} Fields • ${s.signatureCount} Signatures • ${s.embeddedFileNames.size} Embedded"
                        )
                    }
                }
                if (parserMeta?.hasXmpMetadata == true) {
                    FileInfoField(label = "XMP Metadata", value = "Embedded XMP stream present")
                }

                // Location with Copy Button
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Location",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = file.absolutePath,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .padding(top = 1.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("PDF Path", file.absolutePath)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Path copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy Path", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                FileInfoField(label = "Last Modified", value = lastModifiedFormatted)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (metadata != null && metadata?.isEncrypted == false) {
                    OutlinedButton(
                        onClick = { showEditMeta = true },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Edit Metadata")
                    }
                }
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Close")
                }
            }
        },
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
private fun FileInfoField(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

@Composable
fun AnnotationIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
        contentColor = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .size(38.dp)
            .bounceClick(scaleDownFactor = 0.90f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun PdfPageItem(
    renderer: PdfRenderer?,
    pageIndex: Int,
    isNightMode: Boolean,
    readingMode: ReaderReadingMode = ReaderReadingMode.NORMAL,
    pageCache: android.util.LruCache<Int, Bitmap>?,
    renderLock: Any?,
    signatureStamp: String? = null,
    isHighlighted: Boolean = false,
    zoomScale: Float = 1f,
    isCurrentVisiblePage: Boolean = true,
    fitToScreen: Boolean = false,
    viewRotation: Int = 0,
    tileCache: android.util.LruCache<String, Bitmap>? = null,
    panOffset: Offset = Offset.Zero,
    searchHighlightRects: List<android.graphics.RectF> = emptyList(),
    activeSearchMatchIndex: Int = -1,
    initialAspectRatio: Float = 0.707f,
    isScrollInProgress: Boolean = false,
    textMarkups: List<PageTextMarkup> = emptyList(),
    styledTextOverlays: List<PdfStyledTextAnnotation> = emptyList(),
    wordBoxes: List<PageWordBox> = emptyList(),
    isSelectionActiveOnThisPage: Boolean = false,
    selectedWordStart: Int? = null,
    selectedWordEnd: Int? = null,
    hasAnySelection: Boolean = false,
    onTapToDismissSelection: () -> Unit = {},
    enableLongPressTextSelect: Boolean = true,
    onLongPressAtNorm: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    onSelectionDragStartHandle: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    onSelectionDragEndHandle: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    onPageScreenBoundsChanged: (androidx.compose.ui.geometry.Rect) -> Unit = {},
) {
    val context = LocalContext.current
    val cachedBitmap = remember(pageIndex) { pageCache?.get(pageIndex) }
    var bitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(cachedBitmap) }
    var renderedTiles by remember(pageIndex) { mutableStateOf<List<com.apusapp.pdf.render.PdfRenderedTile>>(emptyList()) }
    var renderError by remember(pageIndex) { mutableStateOf(false) }
    var aspectRatio by remember(pageIndex, initialAspectRatio) {
        mutableFloatStateOf(
            if (cachedBitmap != null && cachedBitmap.height > 0) {
                cachedBitmap.width.toFloat() / cachedBitmap.height.toFloat()
            } else initialAspectRatio
        )
    }
    
    val nightModeMatrix = remember {
        ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ))
    }
    val sepiaMatrix = remember {
        ColorMatrix(floatArrayOf(
            0.393f * 1.15f, 0.769f * 1.15f, 0.189f * 1.15f, 0f, 15f,
            0.349f * 1.05f, 0.686f * 1.05f, 0.168f * 1.05f, 0f, 10f,
            0.272f * 0.90f, 0.534f * 0.90f, 0.131f * 0.90f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        ))
    }
    val eyeComfortMatrix = remember {
        ColorMatrix(floatArrayOf(
            1.0f, 0f, 0f, 0f, 0f,
            0f, 0.96f, 0f, 0f, 0f,
            0f, 0f, 0.82f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        ))
    }

    LaunchedEffect(renderer, pageIndex, isScrollInProgress) {
        val cached = pageCache?.get(pageIndex)
        if (cached != null) {
            bitmap = cached
            if (cached.height > 0) {
                aspectRatio = cached.width.toFloat() / cached.height.toFloat()
            }
            return@LaunchedEffect
        }
        if (renderer != null) {
            val lock = renderLock ?: renderer
            // Stage 1: Fast preview render for instant display during fast scrolling
            val preview = com.apusapp.pdf.render.PdfRenderEngine.renderFastPreview(renderer, pageIndex, lock)
            if (preview != null && bitmap == null) {
                bitmap = preview.first
                aspectRatio = preview.second
            }
            // During active fast scroll, defer heavy full-res Stage 2 render until scroll settles
            if (isScrollInProgress && !isCurrentVisiblePage) return@LaunchedEffect
            // Stage 2: Crisp screen-matched base render cached in LRU pageCache
            val base = com.apusapp.pdf.render.PdfRenderEngine.renderBasePage(context, renderer, pageIndex, pageCache, lock)
            if (base != null) {
                bitmap = base.first
                aspectRatio = base.second
            } else if (bitmap == null) {
                renderError = true
            }
        }
    }

    // Tile-Based High-Resolution Re-Rendering (quantized buckets prevent gesture-frame cancellations)
    val isTileZoomActive = zoomScale >= 1.12f
    val zoomBucket = (zoomScale * 3f).roundToInt()
    val panBucketX = (panOffset.x / 80f).roundToInt()
    val panBucketY = (panOffset.y / 80f).roundToInt()
    LaunchedEffect(isTileZoomActive, zoomBucket, panBucketX, panBucketY, pageIndex, renderer, isCurrentVisiblePage, tileCache) {
        if (!isTileZoomActive || !isCurrentVisiblePage || renderer == null || tileCache == null) {
            renderedTiles = emptyList()
            return@LaunchedEffect
        }
        delay(35)
        val tiles = com.apusapp.pdf.render.PdfRenderEngine.renderVisibleTiles(
            context = context,
            renderer = renderer,
            pageIndex = pageIndex,
            zoomScale = zoomScale,
            panOffsetX = panOffset.x,
            panOffsetY = panOffset.y,
            tileCache = tileCache,
            renderLock = renderLock ?: renderer
        )
        if (tiles.isNotEmpty()) {
            renderedTiles = tiles
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        shape = RoundedCornerShape(12.dp),
        border = if (isHighlighted) BorderStroke(3.dp, Color(0xFFFFB300)) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isHighlighted) 8.dp else 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = when (readingMode) {
                ReaderReadingMode.NIGHT -> Color.DarkGray
                ReaderReadingMode.SEPIA -> Color(0xFFF7F1E3)
                ReaderReadingMode.EYE_COMFORT -> Color(0xFFFBF8EE)
                ReaderReadingMode.NORMAL -> if (isNightMode) Color.DarkGray else Color.White
            }
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    if (isSelectionActiveOnThisPage) {
                        onPageScreenBoundsChanged(coords.boundsInRoot())
                    }
                }
        ) {
            var pageBoxSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(1, 1)) }
            val currentLongPressCallback by rememberUpdatedState(onLongPressAtNorm)
            val currentDismissCallback by rememberUpdatedState(onTapToDismissSelection)
            val displayBitmap = bitmap
            if (displayBitmap != null) {
                val colorFilter = when (readingMode) {
                    ReaderReadingMode.NIGHT -> ColorFilter.colorMatrix(nightModeMatrix)
                    ReaderReadingMode.SEPIA -> ColorFilter.colorMatrix(sepiaMatrix)
                    ReaderReadingMode.EYE_COMFORT -> ColorFilter.colorMatrix(eyeComfortMatrix)
                    ReaderReadingMode.NORMAL -> if (isNightMode) ColorFilter.colorMatrix(nightModeMatrix) else null
                }

                val maxFitHeight = (LocalConfiguration.current.screenHeightDp - 120).coerceAtLeast(240).dp
                Image(
                    bitmap = displayBitmap.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (fitToScreen) Modifier.heightIn(max = maxFitHeight) else Modifier)
                        .onSizeChanged { pageBoxSize = it }
                        .then(
                            if (enableLongPressTextSelect) {
                                Modifier.pointerInput(pageIndex, enableLongPressTextSelect, hasAnySelection) {
                                    detectTapGestures(
                                        onTap = if (hasAnySelection) { { currentDismissCallback() } } else null,
                                        onLongPress = { pos ->
                                            val w = pageBoxSize.width.coerceAtLeast(1).toFloat()
                                            val h = pageBoxSize.height.coerceAtLeast(1).toFloat()
                                            currentLongPressCallback(
                                                (pos.x / w).coerceIn(0f, 1f),
                                                (pos.y / h).coerceIn(0f, 1f)
                                            )
                                        }
                                    )
                                }
                            } else Modifier
                        )
                        .rotate(viewRotation.toFloat()),
                    contentScale = if (fitToScreen) ContentScale.Fit else ContentScale.FillWidth,
                    colorFilter = colorFilter,
                    filterQuality = FilterQuality.High,
                )

                if (renderedTiles.isNotEmpty() && !fitToScreen) {
                    androidx.compose.foundation.Canvas(
                        modifier = Modifier
                            .matchParentSize()
                            .rotate(viewRotation.toFloat())
                    ) {
                        for (tile in renderedTiles) {
                            val leftPx = (tile.normLeft * size.width).roundToInt()
                            val topPx = (tile.normTop * size.height).roundToInt()
                            val rightPx = (tile.normRight * size.width).roundToInt()
                            val bottomPx = (tile.normBottom * size.height).roundToInt()
                            drawImage(
                                image = tile.bitmap.asImageBitmap(),
                                dstOffset = IntOffset(leftPx, topPx),
                                dstSize = androidx.compose.ui.unit.IntSize(
                                    (rightPx - leftPx).coerceAtLeast(1),
                                    (bottomPx - topPx).coerceAtLeast(1)
                                ),
                                colorFilter = colorFilter,
                                filterQuality = FilterQuality.High
                            )
                        }
                    }
                }

                if (searchHighlightRects.isNotEmpty() && !fitToScreen) {
                    androidx.compose.foundation.Canvas(
                        modifier = Modifier
                            .matchParentSize()
                            .rotate(viewRotation.toFloat())
                    ) {
                        searchHighlightRects.forEachIndexed { idx, r ->
                            val isFocused = idx == activeSearchMatchIndex
                            val left = r.left * size.width
                            val top = r.top * size.height
                            val w = ((r.right - r.left) * size.width).coerceAtLeast(6f)
                            val h = ((r.bottom - r.top) * size.height).coerceAtLeast(6f)
                            drawRect(
                                color = if (isFocused) Color(0xFFFF9800).copy(alpha = 0.55f) else Color(0xFFFFEB3B).copy(alpha = 0.45f),
                                topLeft = Offset(left, top),
                                size = androidx.compose.ui.geometry.Size(w, h)
                            )
                        }
                    }
                }

                // Persistent Text Markups (Highlight / Underline / Strikethrough) & Active Blue Selection
                if (textMarkups.isNotEmpty() || (isSelectionActiveOnThisPage && selectedWordStart != null && selectedWordEnd != null && wordBoxes.isNotEmpty())) {
                    androidx.compose.foundation.Canvas(
                        modifier = Modifier
                            .matchParentSize()
                            .rotate(viewRotation.toFloat())
                    ) {
                        textMarkups.forEach { m ->
                            val left = m.normLeft * size.width
                            val top = m.normTop * size.height
                            val right = m.normRight * size.width
                            val bottom = m.normBottom * size.height
                            when (m.kind) {
                                "HIGHLIGHT" -> {
                                    drawRect(
                                        color = m.color.copy(alpha = 0.36f),
                                        topLeft = Offset(left, top),
                                        size = androidx.compose.ui.geometry.Size(
                                            (right - left).coerceAtLeast(4f),
                                            (bottom - top).coerceAtLeast(4f)
                                        )
                                    )
                                }
                                "UNDERLINE" -> {
                                    drawLine(
                                        color = m.color,
                                        start = Offset(left, bottom),
                                        end = Offset(right, bottom),
                                        strokeWidth = 2.dp.toPx()
                                    )
                                }
                                "STRIKETHROUGH" -> {
                                    val midY = (top + bottom) / 2f
                                    drawLine(
                                        color = m.color,
                                        start = Offset(left, midY),
                                        end = Offset(right, midY),
                                        strokeWidth = 2.dp.toPx()
                                    )
                                }
                            }
                        }

                        if (isSelectionActiveOnThisPage && selectedWordStart != null && selectedWordEnd != null && wordBoxes.isNotEmpty()) {
                            val lo = minOf(selectedWordStart, selectedWordEnd).coerceIn(0, wordBoxes.lastIndex)
                            val hi = maxOf(selectedWordStart, selectedWordEnd).coerceIn(0, wordBoxes.lastIndex)
                            val lineRects = mergeSelectedWordBoxesByLine(wordBoxes.subList(lo, hi + 1))
                            val isDarkPage = isNightMode || readingMode == ReaderReadingMode.NIGHT
                            val selectionBg = if (isDarkPage) {
                                Color(0xFF3B82F6).copy(alpha = 0.36f)
                            } else {
                                // Sky-blue tint multiplied onto the page so black text stays 100% dark and crisp
                                Color(0xFFCFE6FC)
                            }
                            val selectionBlend = if (isDarkPage) {
                                androidx.compose.ui.graphics.BlendMode.SrcOver
                            } else {
                                androidx.compose.ui.graphics.BlendMode.Multiply
                            }
                            val handleBlue = Color(0xFF2563EB)
                            val padY = 2.5.dp.toPx()
                            val padX = 1.5.dp.toPx()

                            lineRects.forEach { line ->
                                val l = (line.normLeft * size.width - padX).coerceAtLeast(0f)
                                val t = (line.normTop * size.height - padY).coerceAtLeast(0f)
                                val r = (line.normRight * size.width + padX).coerceAtMost(size.width)
                                val b = (line.normBottom * size.height + padY).coerceAtMost(size.height)
                                drawRect(
                                    color = selectionBg,
                                    topLeft = Offset(l, t),
                                    size = androidx.compose.ui.geometry.Size(
                                        (r - l).coerceAtLeast(4f),
                                        (b - t).coerceAtLeast(4f)
                                    ),
                                    blendMode = selectionBlend
                                )
                            }

                            val firstW = wordBoxes[lo]
                            val lastW = wordBoxes[hi]
                            val handleR = 6.5.dp.toPx()
                            val strokeW = 2.dp.toPx()

                            // Start Handle: vertical stem + left-tilted teardrop bulb
                            val startX = firstW.normLeft * size.width
                            val startTop = (firstW.normTop * size.height - padY).coerceAtLeast(0f)
                            val startBottom = (firstW.normBottom * size.height + padY).coerceAtMost(size.height)
                            drawLine(
                                color = handleBlue,
                                start = Offset(startX, startTop),
                                end = Offset(startX, startBottom),
                                strokeWidth = strokeW
                            )
                            val startCx = startX - handleR * 0.9f
                            val startCy = startBottom + handleR * 1.1f
                            val startDrop = ComposePath().apply {
                                moveTo(startX, startBottom - 0.5f)
                                lineTo(startX, startBottom + handleR * 1.1f)
                                arcTo(
                                    rect = androidx.compose.ui.geometry.Rect(
                                        left = startCx - handleR,
                                        top = startCy - handleR,
                                        right = startCx + handleR,
                                        bottom = startCy + handleR
                                    ),
                                    startAngleDegrees = 0f,
                                    sweepAngleDegrees = 270f,
                                    forceMoveTo = false
                                )
                                close()
                            }
                            drawPath(path = startDrop, color = handleBlue)

                            // End Handle: vertical stem + right-tilted teardrop bulb
                            val endX = lastW.normRight * size.width
                            val endTop = (lastW.normTop * size.height - padY).coerceAtLeast(0f)
                            val endBottom = (lastW.normBottom * size.height + padY).coerceAtMost(size.height)
                            drawLine(
                                color = handleBlue,
                                start = Offset(endX, endTop),
                                end = Offset(endX, endBottom),
                                strokeWidth = strokeW
                            )
                            val endCx = endX + handleR * 0.9f
                            val endCy = endBottom + handleR * 1.1f
                            val endDrop = ComposePath().apply {
                                moveTo(endX, endBottom - 0.5f)
                                lineTo(endX + handleR * 0.9f, endBottom)
                                arcTo(
                                    rect = androidx.compose.ui.geometry.Rect(
                                        left = endCx - handleR,
                                        top = endCy - handleR,
                                        right = endCx + handleR,
                                        bottom = endCy + handleR
                                    ),
                                    startAngleDegrees = -90f,
                                    sweepAngleDegrees = 270f,
                                    forceMoveTo = false
                                )
                                close()
                            }
                            drawPath(path = endDrop, color = handleBlue)
                        }
                    }
                }

                // Editable / Styled Text Annotation Overlays (Bold / Font Style)
                if (styledTextOverlays.isNotEmpty() && pageBoxSize.width > 1 && pageBoxSize.height > 1) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val overlayBg = when (readingMode) {
                        ReaderReadingMode.NIGHT -> Color(0xFF2B2B2B)
                        ReaderReadingMode.SEPIA -> Color(0xFFF7F1E3)
                        ReaderReadingMode.EYE_COMFORT -> Color(0xFFFBF8EE)
                        ReaderReadingMode.NORMAL -> if (isNightMode) Color(0xFF2B2B2B) else Color.White
                    }
                    styledTextOverlays.forEach { s ->
                        val leftPx = (s.normLeft * pageBoxSize.width).roundToInt()
                        val topPx = (s.normTop * pageBoxSize.height).roundToInt()
                        val widthDp = with(density) { ((s.normRight - s.normLeft) * pageBoxSize.width).coerceAtLeast(16f).toDp() }
                        val heightDp = with(density) { ((s.normBottom - s.normTop) * pageBoxSize.height).coerceAtLeast(14f).toDp() }
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(leftPx, topPx) }
                                .widthIn(min = widthDp)
                                .defaultMinSize(minHeight = heightDp)
                                .background(overlayBg.copy(alpha = 0.94f), RoundedCornerShape(3.dp))
                                .padding(horizontal = 2.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = s.text,
                                fontFamily = when (s.fontFamily) {
                                    "Serif" -> FontFamily.Serif
                                    "Mono" -> FontFamily.Monospace
                                    else -> FontFamily.SansSerif
                                },
                                fontSize = s.fontSizeSp.sp,
                                fontWeight = if (s.isBold) FontWeight.Bold else FontWeight.Normal,
                                fontStyle = if (s.isItalic) FontStyle.Italic else FontStyle.Normal,
                                color = if (isNightMode && s.textColorArgb == 0xFF111827L) Color.White else Color(s.textColorArgb),
                                lineHeight = (s.fontSizeSp * 1.2f).sp
                            )
                        }
                    }
                }

                // Draggable Start & End Selection Handle Touch Targets
                if (isSelectionActiveOnThisPage && selectedWordStart != null && selectedWordEnd != null && wordBoxes.isNotEmpty() && pageBoxSize.width > 1 && pageBoxSize.height > 1) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val touchHalfPx = with(density) { 19.dp.roundToPx() }
                    val lo = minOf(selectedWordStart, selectedWordEnd).coerceIn(0, wordBoxes.lastIndex)
                    val hi = maxOf(selectedWordStart, selectedWordEnd).coerceIn(0, wordBoxes.lastIndex)
                    val firstW = wordBoxes[lo]
                    val lastW = wordBoxes[hi]

                    val startHandleCenterX = firstW.normLeft * pageBoxSize.width - with(density) { 6.dp.toPx() }
                    val startHandleCenterY = firstW.normBottom * pageBoxSize.height + with(density) { 8.dp.toPx() }
                    val startOriginX by rememberUpdatedState(startHandleCenterX - touchHalfPx)
                    val startOriginY by rememberUpdatedState(startHandleCenterY - touchHalfPx)
                    val dragStartCb by rememberUpdatedState(onSelectionDragStartHandle)

                    Box(
                        modifier = Modifier
                            .offset { IntOffset((startHandleCenterX - touchHalfPx).roundToInt(), (startHandleCenterY - touchHalfPx).roundToInt()) }
                            .size(38.dp)
                            .pointerInput(pageIndex, wordBoxes.size) {
                                detectDragGestures(
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val px = startOriginX + change.position.x + with(density) { 6.dp.toPx() }
                                        val py = startOriginY + change.position.y - with(density) { 10.dp.toPx() }
                                        dragStartCb(
                                            (px / pageBoxSize.width.toFloat()).coerceIn(0f, 1f),
                                            (py / pageBoxSize.height.toFloat()).coerceIn(0f, 1f)
                                        )
                                    }
                                )
                            }
                    )

                    val endHandleCenterX = lastW.normRight * pageBoxSize.width + with(density) { 6.dp.toPx() }
                    val endHandleCenterY = lastW.normBottom * pageBoxSize.height + with(density) { 8.dp.toPx() }
                    val endOriginX by rememberUpdatedState(endHandleCenterX - touchHalfPx)
                    val endOriginY by rememberUpdatedState(endHandleCenterY - touchHalfPx)
                    val dragEndCb by rememberUpdatedState(onSelectionDragEndHandle)

                    Box(
                        modifier = Modifier
                            .offset { IntOffset((endHandleCenterX - touchHalfPx).roundToInt(), (endHandleCenterY - touchHalfPx).roundToInt()) }
                            .size(38.dp)
                            .pointerInput(pageIndex, wordBoxes.size) {
                                detectDragGestures(
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val px = endOriginX + change.position.x - with(density) { 6.dp.toPx() }
                                        val py = endOriginY + change.position.y - with(density) { 10.dp.toPx() }
                                        dragEndCb(
                                            (px / pageBoxSize.width.toFloat()).coerceIn(0f, 1f),
                                            (py / pageBoxSize.height.toFloat()).coerceIn(0f, 1f)
                                        )
                                    }
                                )
                            }
                    )
                }

                if (isHighlighted) {
                    Surface(
                        modifier = Modifier
                            .padding(10.dp)
                            .align(Alignment.TopCenter),
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xFFFFB300),
                        shadowElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Search Match on Page ${pageIndex + 1}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.Black
                            )
                        }
                    }
                }
            } else if (renderError) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio)
                        .background(if (isNightMode) Color.DarkGray else Color(0xFFEEEEEE)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Unable to render page ${pageIndex + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio)
                        .background(if (isNightMode) Color.Black else Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }

            // Search Match Badge
            if (isHighlighted) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(topStart = 12.dp, bottomEnd = 12.dp),
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Match on Page ${pageIndex + 1}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // E-Signature Stamp Overlay
            if (signatureStamp != null) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 32.dp, end = 24.dp),
                    color = Color.Transparent,
                ) {
                    Text(
                        text = signatureStamp,
                        fontSize = 32.sp,
                        fontStyle = FontStyle.Italic,
                        fontFamily = FontFamily.Cursive,
                        color = Color(0xFF003366),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0xFF003366), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

private fun parseCustomPages(input: String, totalPages: Int): List<Int> {
    if (input.isBlank()) return emptyList()
    val pages = mutableSetOf<Int>()
    val tokens = input.split(",", ";", " ", "\n")
    for (token in tokens) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) continue
        if (trimmed.contains("-")) {
            val parts = trimmed.split("-")
            if (parts.size == 2) {
                val start = parts[0].trim().toIntOrNull()
                val end = parts[1].trim().toIntOrNull()
                if (start != null && end != null) {
                    val min = minOf(start, end).coerceAtLeast(1)
                    val max = maxOf(start, end).coerceAtMost(totalPages)
                    for (p in min..max) {
                        pages.add(p - 1)
                    }
                }
            }
        } else {
            val page = trimmed.toIntOrNull()
            if (page != null && page in 1..totalPages) {
                pages.add(page - 1)
            }
        }
    }
    return pages.sorted()
}

@Composable
fun JumpToPageDialog(
    currentPage: Int,
    totalPages: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var pageInput by remember { mutableStateOf(currentPage.toString()) }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Go To Page",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    "Enter a page number between 1 and $totalPages:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { input ->
                        val clean = input.filter { it.isDigit() }
                        pageInput = clean
                        val num = clean.toIntOrNull()
                        if (num != null && num in 1..totalPages) {
                            isError = false
                        } else if (clean.isNotEmpty()) {
                            isError = true
                        }
                    },
                    label = { Text("Page Number") },
                    singleLine = true,
                    isError = isError,
                    supportingText = if (isError) {
                        { Text("Please enter 1 to $totalPages", color = MaterialTheme.colorScheme.error) }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val target = pageInput.toIntOrNull()
                    if (target != null && target in 1..totalPages) {
                        onJump(target)
                        onDismiss()
                    } else {
                        isError = true
                    }
                },
                enabled = !isError && (pageInput.toIntOrNull() in 1..totalPages),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Go to Page")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

fun printPdf(context: Context, file: File) {
    try {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? android.print.PrintManager
        if (printManager == null) {
            Toast.makeText(context, "Print service is not available on this device", Toast.LENGTH_SHORT).show()
            return
        }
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
                val pdi = android.print.PrintDocumentInfo.Builder(file.name)
                    .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback?.onLayoutFinished(pdi, true)
            }

            override fun onWrite(
                pages: Array<out android.print.PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: android.os.CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                try {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination?.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback?.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(
            file.nameWithoutExtension,
            printAdapter,
            android.print.PrintAttributes.Builder().build()
        )
    } catch (e: Exception) {
        Toast.makeText(context, "Error printing: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

private suspend fun extractPageWordBoxes(
    file: File,
    pageIndex0Based: Int
): List<PageWordBox> = withContext(Dispatchers.IO) {
    val words = mutableListOf<PageWordBox>()
    if (!file.exists()) return@withContext words
    try {
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { doc ->
            if (pageIndex0Based !in 0 until doc.numberOfPages) return@withContext words
            val page = doc.getPage(pageIndex0Based)
            val pw = page.mediaBox.width.coerceAtLeast(1f)
            val ph = page.mediaBox.height.coerceAtLeast(1f)
            var currentLineIndex = 0
            var lastBaselineY = -1f
            val stripper = object : com.tom_roush.pdfbox.text.PDFTextStripper() {
                init {
                    sortByPosition = true
                }
                override fun writeString(
                    text: String?,
                    textPositions: MutableList<com.tom_roush.pdfbox.text.TextPosition>?
                ) {
                    if (text.isNullOrEmpty() || textPositions.isNullOrEmpty()) return
                    var idx = 0
                    while (idx < text.length && idx < textPositions.size) {
                        while (idx < text.length && text[idx].isWhitespace()) idx++
                        if (idx >= text.length || idx >= textPositions.size) break
                        val start = idx
                        while (idx < text.length && idx < textPositions.size && !text[idx].isWhitespace()) idx++
                        val slice = textPositions.subList(start, idx)
                        val wordText = text.substring(start, idx)
                        if (slice.isNotEmpty() && wordText.isNotBlank()) {
                            val minX = slice.minOf { it.xDirAdj }
                            val maxX = slice.maxOf { it.xDirAdj + it.widthDirAdj }
                            val minY = slice.minOf { it.yDirAdj - it.heightDir }
                            val maxY = slice.maxOf { it.yDirAdj }
                            val avgH = (maxY - minY).coerceAtLeast(4f)
                            if (lastBaselineY >= 0f && kotlin.math.abs(maxY - lastBaselineY) > avgH * 0.55f) {
                                currentLineIndex++
                            }
                            lastBaselineY = maxY
                            words.add(
                                PageWordBox(
                                    text = wordText,
                                    normLeft = (minX / pw).coerceIn(0f, 1f),
                                    normTop = (minY / ph).coerceIn(0f, 1f),
                                    normRight = (maxX / pw).coerceIn(0f, 1f),
                                    normBottom = (maxY / ph).coerceIn(0f, 1f),
                                    lineIndex = currentLineIndex
                                )
                            )
                        }
                    }
                }
            }
            stripper.startPage = pageIndex0Based + 1
            stripper.endPage = pageIndex0Based + 1
            stripper.getText(doc)
        }
    } catch (_: Exception) {
    }
    words
}

private suspend fun findTextBoundsOnPage(
    file: File,
    pageIndex0Based: Int,
    query: String
): List<android.graphics.RectF> = withContext(Dispatchers.IO) {
    val results = mutableListOf<android.graphics.RectF>()
    if (query.isBlank() || !file.exists()) return@withContext results
    try {
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { doc ->
            if (pageIndex0Based !in 0 until doc.numberOfPages) return@withContext results
            val page = doc.getPage(pageIndex0Based)
            val pw = page.mediaBox.width.coerceAtLeast(1f)
            val ph = page.mediaBox.height.coerceAtLeast(1f)
            val lowerQuery = query.lowercase()
            val stripper = object : com.tom_roush.pdfbox.text.PDFTextStripper() {
                override fun writeString(
                    text: String?,
                    textPositions: MutableList<com.tom_roush.pdfbox.text.TextPosition>?
                ) {
                    if (text.isNullOrEmpty() || textPositions.isNullOrEmpty()) return
                    val lowerText = text.lowercase()
                    var start = lowerText.indexOf(lowerQuery)
                    while (start >= 0 && start < textPositions.size) {
                        val end = (start + lowerQuery.length - 1).coerceAtMost(textPositions.size - 1)
                        val slice = if (end >= start) textPositions.subList(start, end + 1) else emptyList()
                        if (slice.isNotEmpty()) {
                            val minX = slice.minOf { it.xDirAdj }
                            val maxX = slice.maxOf { it.xDirAdj + it.widthDirAdj }
                            val minY = slice.minOf { it.yDirAdj - it.heightDir }
                            val maxY = slice.maxOf { it.yDirAdj }
                            results.add(
                                android.graphics.RectF(
                                    (minX / pw).coerceIn(0f, 1f),
                                    (minY / ph).coerceIn(0f, 1f),
                                    (maxX / pw).coerceIn(0f, 1f),
                                    (maxY / ph).coerceIn(0f, 1f)
                                )
                            )
                        }
                        start = lowerText.indexOf(lowerQuery, start + lowerQuery.length)
                    }
                }
            }
            stripper.startPage = pageIndex0Based + 1
            stripper.endPage = pageIndex0Based + 1
            stripper.getText(doc)
        }
    } catch (_: Exception) {
    }
    results
}

private fun saveCurrentFileWithAnnotations(
    context: Context,
    file: File,
    appliedSignature: String?,
    pageDrawings: Map<Int, List<DrawStroke>>,
    pageHighlighters: Map<Int, List<DrawStroke>>,
    pageTextMarkups: Map<Int, List<PageTextMarkup>>,
    pageTextNotes: Map<Int, List<PageTextNote>>,
    pageSignatures: Map<Int, List<PageSignaturePlacement>>,
    customFileName: String? = null,
    onFileSaved: (File) -> Unit,
) {
    try {
        if (!file.exists()) {
            Toast.makeText(context, "Cannot save: file not found", Toast.LENGTH_SHORT).show()
            return
        }
        val isCached = file.absolutePath.startsWith(context.cacheDir.absolutePath)
        val targetDir = if (isCached) {
            com.apusapp.utils.StorageLocationManager.getTargetDirectory(context)
        } else {
            file.parentFile ?: com.apusapp.utils.StorageLocationManager.getTargetDirectory(context)
        }
        val normalizedName = customFileName?.let {
            if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf"
        } ?: file.name
        val destFile = File(targetDir, normalizedName)
        val tempOutput = File(context.cacheDir, "temp_annot_${System.currentTimeMillis()}.pdf")

        com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { doc ->
            // 1. Legacy Signature stamp if present
            if (!appliedSignature.isNullOrBlank() && pageSignatures.isEmpty()) {
                val lastPage = doc.getPage(doc.numberOfPages - 1)
                com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
                    doc,
                    lastPage,
                    com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    cs.beginText()
                    cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD_OBLIQUE, 18f)
                    cs.setNonStrokingColor(0f, 51f / 255f, 102f / 255f)
                    cs.newLineAtOffset((lastPage.mediaBox.width - 220f).coerceAtLeast(20f), 50f)
                    cs.showText("Signed: $appliedSignature")
                    cs.endText()
                }
            }

            // 2. Highlighters, Drawings, Text Markups, Text Notes & Placed Signatures
            val modifiedPages = (
                pageDrawings.keys +
                    pageHighlighters.keys +
                    pageTextMarkups.keys +
                    pageTextNotes.keys +
                    pageSignatures.keys
                ).distinct()
            for (pIndex in modifiedPages) {
                if (pIndex in 0 until doc.numberOfPages) {
                    val page = doc.getPage(pIndex)
                    val pw = page.mediaBox.width
                    val ph = page.mediaBox.height

                    val bmpW = (pw * 1.5f).toInt().coerceAtLeast(400)
                    val bmpH = (ph * 1.5f).toInt().coerceAtLeast(400)
                    val annotBitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(annotBitmap)
                    val scaleX = bmpW.toFloat() / pw

                    // Calculate exact on-screen rendered dimensions for pixel-perfect coordinate mapping
                    val displayMetrics = context.resources.displayMetrics
                    val screenW = displayMetrics.widthPixels.toFloat()
                    val density = displayMetrics.density
                    val renderedPageW = (screenW - 32f * density).coerceAtLeast(300f)
                    val renderedPageH = renderedPageW * (ph / pw)
                    val offsetX = ((screenW - renderedPageW) / 2f).coerceAtLeast(0f)
                    val offsetY = 16f * density

                    fun mapPdfX(touchX: Float): Float {
                        val rel = (touchX - offsetX) / renderedPageW
                        return (rel.coerceIn(0f, 1f)) * bmpW
                    }
                    fun mapPdfY(touchY: Float): Float {
                        val rel = (touchY - offsetY) / renderedPageH
                        return (rel.coerceIn(0f, 1f)) * bmpH
                    }

                    // 2a. Selected-Text Markups (Highlight / Underline / Strikethrough)
                    pageTextMarkups[pIndex]?.forEach { m ->
                        val left = m.normLeft * bmpW
                        val top = m.normTop * bmpH
                        val right = m.normRight * bmpW
                        val bottom = m.normBottom * bmpH
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.argb(
                                if (m.kind == "HIGHLIGHT") 95 else 255,
                                (m.color.red * 255).toInt(),
                                (m.color.green * 255).toInt(),
                                (m.color.blue * 255).toInt()
                            )
                            style = if (m.kind == "HIGHLIGHT") android.graphics.Paint.Style.FILL else android.graphics.Paint.Style.STROKE
                            strokeWidth = 3f * scaleX
                        }
                        when (m.kind) {
                            "HIGHLIGHT" -> canvas.drawRect(left, top, right, bottom, paint)
                            "UNDERLINE" -> canvas.drawLine(left, bottom, right, bottom, paint)
                            "STRIKETHROUGH" -> {
                                val midY = (top + bottom) / 2f
                                canvas.drawLine(left, midY, right, midY, paint)
                            }
                        }
                    }

                    // 2b. Draw Highlighters
                    pageHighlighters[pIndex]?.forEach { stroke ->
                        val points = stroke.points
                        val color = stroke.color
                        if (points.size > 1) {
                            val hlPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                this.color = android.graphics.Color.argb(
                                    85,
                                    (color.red * 255).toInt(),
                                    (color.green * 255).toInt(),
                                    (color.blue * 255).toInt()
                                )
                                style = android.graphics.Paint.Style.STROKE
                                strokeWidth = stroke.strokeWidthDp * scaleX
                                strokeCap = android.graphics.Paint.Cap.ROUND
                                strokeJoin = android.graphics.Paint.Join.ROUND
                            }
                            val path = android.graphics.Path()
                            path.moveTo(mapPdfX(points[0].x), mapPdfY(points[0].y))
                            for (i in 1 until points.size) {
                                path.lineTo(mapPdfX(points[i].x), mapPdfY(points[i].y))
                            }
                            canvas.drawPath(path, hlPaint)
                        }
                    }

                    // 2c. Draw Pen, Underline & Strikethrough Strokes
                    pageDrawings[pIndex]?.forEach { stroke ->
                        val points = stroke.points
                        val color = stroke.color
                        if (points.size > 1) {
                            val penPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                this.color = android.graphics.Color.argb(
                                    255,
                                    (color.red * 255).toInt(),
                                    (color.green * 255).toInt(),
                                    (color.blue * 255).toInt()
                                )
                                style = android.graphics.Paint.Style.STROKE
                                strokeWidth = stroke.strokeWidthDp * scaleX
                                strokeCap = android.graphics.Paint.Cap.ROUND
                                strokeJoin = android.graphics.Paint.Join.ROUND
                            }
                            val path = android.graphics.Path()
                            path.moveTo(mapPdfX(points[0].x), mapPdfY(points[0].y))
                            for (i in 1 until points.size) {
                                path.lineTo(mapPdfX(points[i].x), mapPdfY(points[i].y))
                            }
                            canvas.drawPath(path, penPaint)
                        }
                    }

                    // 2d. Text Notes
                    pageTextNotes[pIndex]?.forEach { note ->
                        val nx = note.normX * bmpW
                        val ny = note.normY * bmpH
                        val boxW = 160f * scaleX
                        val boxH = 44f * scaleX
                        val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.argb(
                                235,
                                (note.color.red * 255).toInt(),
                                (note.color.green * 255).toInt(),
                                (note.color.blue * 255).toInt()
                            )
                            style = android.graphics.Paint.Style.FILL
                        }
                        val borderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.DKGRAY
                            style = android.graphics.Paint.Style.STROKE
                            strokeWidth = 1.5f * scaleX
                        }
                        val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.BLACK
                            textSize = 11f * scaleX
                        }
                        val rect = android.graphics.RectF(nx, ny, (nx + boxW).coerceAtMost(bmpW.toFloat()), (ny + boxH).coerceAtMost(bmpH.toFloat()))
                        canvas.drawRoundRect(rect, 8f * scaleX, 8f * scaleX, bgPaint)
                        canvas.drawRoundRect(rect, 8f * scaleX, 8f * scaleX, borderPaint)
                        canvas.drawText(note.text.take(48), nx + 8f * scaleX, ny + 26f * scaleX, textPaint)
                    }

                    // 2e. Placed Signatures
                    pageSignatures[pIndex]?.forEach { sig ->
                        val sx = sig.normX * bmpW
                        val sy = sig.normY * bmpH
                        if (sig.signatureBitmap != null) {
                            val sigW = (130f * scaleX).toInt().coerceAtLeast(80)
                            val sigH = (52f * scaleX).toInt().coerceAtLeast(32)
                            val scaled = Bitmap.createScaledBitmap(sig.signatureBitmap, sigW, sigH, true)
                            canvas.drawBitmap(scaled, sx, sy, null)
                        } else if (!sig.signatureText.isNullOrBlank()) {
                            val sigPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                color = android.graphics.Color.rgb(0, 51, 102)
                                textSize = 18f * scaleX
                                typeface = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD_ITALIC)
                            }
                            canvas.drawText(sig.signatureText, sx, sy + 22f * scaleX, sigPaint)
                        }
                    }

                    val pdImage = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, annotBitmap)
                    com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
                        doc,
                        page,
                        com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND,
                        true,
                        true
                    ).use { cs ->
                        cs.drawImage(pdImage, 0f, 0f, pw, ph)
                    }
                    annotBitmap.recycle()
                }
            }

            doc.save(tempOutput)
        }

        // Copy tempOutput to destFile
        tempOutput.inputStream().use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        tempOutput.delete()
        onFileSaved(destFile)
    } catch (e: Exception) {
        Toast.makeText(context, "Failed to save annotations: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun PdfThumbnailItem(
    renderer: PdfRenderer?,
    pageIndex: Int,
    renderLock: Any,
    isSelected: Boolean,
    readingMode: ReaderReadingMode,
    onClick: () -> Unit,
) {
    var thumbBitmap by remember(renderer, pageIndex) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(renderer, pageIndex) {
        if (renderer == null) return@LaunchedEffect
        val rendered = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            ensureActive()
            synchronized(renderLock) {
                try {
                    val page = renderer.openPage(pageIndex)
                    val targetWidth = 180
                    val targetHeight = ((page.height.toFloat() / page.width.coerceAtLeast(1)) * targetWidth)
                        .toInt()
                        .coerceIn(100, 320)
                    val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(bmp)
                    canvas.drawColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    page.close()
                    bmp
                } catch (_: Exception) {
                    null
                }
            }
        }
        thumbBitmap = rendered
    }

    val colorFilter = remember(readingMode) {
        when (readingMode) {
            ReaderReadingMode.NIGHT -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            ReaderReadingMode.SEPIA -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        0.95f, 0f, 0f, 0f, 0f,
                        0f, 0.88f, 0f, 0f, 0f,
                        0f, 0f, 0.72f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            ReaderReadingMode.EYE_COMFORT -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, 0f,
                        0f, 0.94f, 0f, 0f, 0f,
                        0f, 0f, 0.80f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            ReaderReadingMode.NORMAL -> null
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else Color.Transparent
            )
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            val bmp = thumbBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    colorFilter = colorFilter,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${pageIndex + 1}",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
