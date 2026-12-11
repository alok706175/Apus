package com.apusapp.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.apusapp.convert.*
import com.apusapp.ppt.*
import com.apusapp.ui.components.CommonFileNameDialog
import com.apusapp.utils.StorageLocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PptViewerScreen(
    file: File,
    sourceUri: Uri? = null,
    onBack: () -> Unit,
    onOpenPdf: (File) -> Unit,
    onLibraryUpdated: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeFile by remember(file.path) { mutableStateOf(file) }
    var presentation by remember(activeFile.path) { mutableStateOf<PptPresentationModel?>(null) }
    var isLoading by remember(activeFile.path) { mutableStateOf(true) }
    var errorMessage by remember(activeFile.path) { mutableStateOf<String?>(null) }

    var isSlideshowMode by remember { mutableStateOf(false) }
    var showSlideshowControls by remember { mutableStateOf(true) }
    var isEditMode by remember { mutableStateOf(false) }
    var hasUnsavedChanges by remember { mutableStateOf(false) }
    var selectedElementId by remember { mutableStateOf<Long?>(null) }

    var isDarkTheme by remember { mutableStateOf(false) }
    var showThumbnails by remember { mutableStateOf(true) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var currentMatchIdx by remember { mutableIntStateOf(0) }

    var slideZoom by remember { mutableFloatStateOf(1f) }
    var slideOffset by remember { mutableStateOf(Offset.Zero) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showTextExtractDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showSaveConfirm by remember { mutableStateOf(false) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var showExportPdfDialog by remember { mutableStateOf(false) }
    var isExportingPdf by remember { mutableStateOf(false) }

    val thumbCache = remember(activeFile.path) {
        object : LruCache<Int, Bitmap>(40) {}
    }

    LaunchedEffect(activeFile.path, sourceUri) {
        isLoading = true
        errorMessage = null
        val readable = if (activeFile.exists() && activeFile.canRead() && activeFile.length() > 0L) {
            activeFile
        } else if (sourceUri != null) {
            PptPresentationRepository.copyUriToCachePptFile(context, sourceUri) ?: activeFile
        } else activeFile

        PptPresentationRepository.loadPresentation(readable).fold(
            onSuccess = { loaded ->
                presentation = loaded
                hasUnsavedChanges = false
                isLoading = false
            },
            onFailure = { err ->
                errorMessage = err.localizedMessage ?: "Failed to open presentation."
                isLoading = false
            }
        )
    }

    // Keep screen awake during slideshow
    DisposableEffect(isSlideshowMode) {
        val window = (context as? Activity)?.window
        if (isSlideshowMode) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val slides = presentation?.slides.orEmpty()
    val pagerState = rememberPagerState(pageCount = { slides.size.coerceAtLeast(1) })
    val activeSlideIndex = pagerState.currentPage.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
    val activeSlide = slides.getOrNull(activeSlideIndex)

    LaunchedEffect(activeSlideIndex) {
        slideZoom = 1f
        slideOffset = Offset.Zero
        selectedElementId = null
    }

    val searchMatchingSlides = remember(slides, searchQuery) {
        if (searchQuery.isBlank()) emptyList()
        else slides.mapIndexedNotNull { idx, sl ->
            if (sl.extractAllText().contains(searchQuery, ignoreCase = true)) idx else null
        }
    }

    LaunchedEffect(searchMatchingSlides, currentMatchIdx) {
        if (searchMatchingSlides.isNotEmpty()) {
            val target = searchMatchingSlides[currentMatchIdx.coerceIn(0, searchMatchingSlides.lastIndex)]
            pagerState.animateScrollToPage(target)
        }
    }

    val imageInsertLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && activeSlide != null) {
            scope.launch(Dispatchers.IO) {
                val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    val imgEl = PptSlideElement.ImageElement(
                        normLeft = 0.25f,
                        normTop = 0.25f,
                        normRight = 0.75f,
                        normBottom = 0.75f,
                        imageBytes = bytes,
                        extension = "png"
                    )
                    withContext(Dispatchers.Main) {
                        val pres = presentation ?: return@withContext
                        val updatedSlides = pres.slides.toMutableList()
                        updatedSlides[activeSlideIndex] = activeSlide.copy(elements = activeSlide.elements + imgEl)
                        presentation = pres.copy(slides = updatedSlides)
                        hasUnsavedChanges = true
                        thumbCache.remove(activeSlideIndex)
                    }
                }
            }
        }
    }

    fun mutateActiveSlide(transform: (PptSlideModel) -> PptSlideModel) {
        val pres = presentation ?: return
        val cur = pres.slides.getOrNull(activeSlideIndex) ?: return
        val updated = pres.slides.toMutableList().apply { set(activeSlideIndex, transform(cur)) }
        presentation = pres.copy(slides = updated)
        hasUnsavedChanges = true
        thumbCache.remove(activeSlideIndex)
    }

    fun mutateSelectedTextBox(transform: (PptSlideElement.TextBox) -> PptSlideElement.TextBox) {
        val selId = selectedElementId ?: return
        mutateActiveSlide { sl ->
            sl.copy(
                elements = sl.elements.map { el ->
                    if (el.id == selId && el is PptSlideElement.TextBox) transform(el) else el
                }
            )
        }
    }

    fun savePptx(destFile: File, overwriteOriginal: Boolean) {
        val pres = presentation ?: return
        scope.launch {
            val temp = File(context.cacheDir, "ppt_save_${System.currentTimeMillis()}.pptx")
            val res = PptxWriter.writePptx(pres, temp)
            if (res.isSuccess) {
                if (overwriteOriginal) {
                    withContext(Dispatchers.IO) {
                        temp.copyTo(destFile, overwrite = true)
                        temp.delete()
                    }
                    hasUnsavedChanges = false
                    onLibraryUpdated()
                    Toast.makeText(context, "Saved ${destFile.name}", Toast.LENGTH_SHORT).show()
                } else {
                    val saved = withContext(Dispatchers.IO) {
                        val out = StorageLocationManager.saveDocumentToStorage(
                            context = context,
                            sourceFile = temp,
                            outputFileName = destFile.name,
                            extension = "pptx",
                            mimeType = PptPresentationRepository.PPTX_MIME
                        )
                        temp.delete()
                        out
                    }
                    activeFile = saved
                    presentation = pres.copy(format = "PPTX", isReadOnlyLegacy = false, sourceFile = saved)
                    hasUnsavedChanges = false
                    onLibraryUpdated()
                    Toast.makeText(context, "Saved as ${saved.name}", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(context, "Save failed: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    BackHandler {
        when {
            isSlideshowMode -> isSlideshowMode = false
            isEditMode -> isEditMode = false
            else -> onBack()
        }
    }

    val slideAspectRatio = ((presentation?.slideWidthPt ?: 960f) / (presentation?.slideHeightPt ?: 540f).coerceAtLeast(1f))
        .coerceIn(0.6f, 2.0f)

    // Full-Screen Slideshow Mode
    if (isSlideshowMode && slides.isNotEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { showSlideshowControls = !showSlideshowControls })
                },
            contentAlignment = Alignment.Center
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { pageIdx ->
                val sl = slides[pageIdx]
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    PptSlideSurface(
                        slide = sl,
                        aspectRatio = slideAspectRatio,
                        searchQuery = "",
                        isEditMode = false,
                        selectedElementId = null,
                        onSelectElement = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = showSlideshowControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.Black.copy(alpha = 0.65f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Slide ${activeSlideIndex + 1} / ${slides.size}",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        TextButton(onClick = { isSlideshowMode = false }) {
                            Text("Exit", color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        return
    }

    val bgColor = if (isDarkTheme) Color(0xFF111318) else Color(0xFFF3F4F6)

    Scaffold(
        containerColor = bgColor,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = activeFile.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFEA580C).copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = activeFile.extension.uppercase().ifBlank { "PPTX" },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFEA580C),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = { isSearchActive = !isSearchActive }) {
                            Icon(Icons.Outlined.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = { isSlideshowMode = true; showSlideshowControls = true }) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Slideshow")
                        }
                        IconButton(onClick = { isEditMode = !isEditMode }) {
                            Icon(
                                imageVector = if (isEditMode) Icons.Filled.Edit else Icons.Outlined.Edit,
                                contentDescription = "Edit",
                                tint = if (isEditMode) MaterialTheme.colorScheme.primary else LocalContentColor.current
                            )
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Extract / Copy Slide Text") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.TextSnippet, contentDescription = null) },
                                    onClick = { showMoreMenu = false; showTextExtractDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export to PDF") },
                                    leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, contentDescription = null) },
                                    onClick = { showMoreMenu = false; showExportPdfDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Save As PPTX") },
                                    leadingIcon = { Icon(Icons.Outlined.SaveAs, contentDescription = null) },
                                    onClick = { showMoreMenu = false; showSaveAsDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (isDarkTheme) "Light Theme" else "Dark Theme") },
                                    leadingIcon = { Icon(if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, contentDescription = null) },
                                    onClick = { showMoreMenu = false; isDarkTheme = !isDarkTheme }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share") },
                                    leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                    onClick = { showMoreMenu = false; sharePptFile(context, activeFile) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Presentation Info") },
                                    leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                    onClick = { showMoreMenu = false; showInfoDialog = true }
                                )
                            }
                        }
                    }
                )

                // Search Bar
                AnimatedVisibility(visible = isSearchActive) {
                    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it; currentMatchIdx = 0 },
                                placeholder = { Text("Search across slides...") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            if (searchMatchingSlides.isNotEmpty()) {
                                Text("${currentMatchIdx + 1}/${searchMatchingSlides.size}", fontSize = 12.sp)
                                IconButton(
                                    onClick = { currentMatchIdx = (currentMatchIdx - 1 + searchMatchingSlides.size) % searchMatchingSlides.size },
                                    modifier = Modifier.size(30.dp)
                                ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Prev") }
                                IconButton(
                                    onClick = { currentMatchIdx = (currentMatchIdx + 1) % searchMatchingSlides.size },
                                    modifier = Modifier.size(30.dp)
                                ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next") }
                            }
                            IconButton(
                                onClick = { isSearchActive = false; searchQuery = "" },
                                modifier = Modifier.size(30.dp)
                            ) { Icon(Icons.Default.Close, contentDescription = "Close") }
                        }
                    }
                }

                // Edit Mode Toolbar
                AnimatedVisibility(visible = isEditMode && activeSlide != null) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 2.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val pres = presentation ?: return@OutlinedButton
                                    val newSlide = PptSlideModel(
                                        index = pres.slides.size,
                                        elements = listOf(
                                            PptSlideElement.TextBox(
                                                normLeft = 0.1f, normTop = 0.15f, normRight = 0.9f, normBottom = 0.35f,
                                                paragraphs = listOf(PptParagraph(runs = listOf(PptTextRun("New Slide Title", isBold = true, fontSizeSp = 24f))))
                                            )
                                        )
                                    )
                                    val insertAt = (activeSlideIndex + 1).coerceIn(0, pres.slides.size)
                                    val list = pres.slides.toMutableList().apply { add(insertAt, newSlide) }
                                    presentation = pres.copy(slides = list)
                                    hasUnsavedChanges = true
                                    scope.launch { pagerState.animateScrollToPage(insertAt) }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("+Slide", fontSize = 11.sp) }

                            OutlinedButton(
                                onClick = {
                                    val pres = presentation ?: return@OutlinedButton
                                    val cur = pres.slides.getOrNull(activeSlideIndex) ?: return@OutlinedButton
                                    val copySlide = cur.copy(id = System.nanoTime())
                                    val insertAt = activeSlideIndex + 1
                                    val list = pres.slides.toMutableList().apply { add(insertAt, copySlide) }
                                    presentation = pres.copy(slides = list)
                                    hasUnsavedChanges = true
                                    scope.launch { pagerState.animateScrollToPage(insertAt) }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("Dup", fontSize = 11.sp) }

                            if (slides.size > 1) {
                                OutlinedButton(
                                    onClick = {
                                        val pres = presentation ?: return@OutlinedButton
                                        val list = pres.slides.toMutableList().apply { removeAt(activeSlideIndex) }
                                        presentation = pres.copy(slides = list)
                                        hasUnsavedChanges = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) { Text("Del Slide", fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
                            }

                            OutlinedButton(
                                onClick = {
                                    val newBox = PptSlideElement.TextBox(
                                        normLeft = 0.15f, normTop = 0.40f, normRight = 0.85f, normBottom = 0.60f,
                                        paragraphs = listOf(PptParagraph(runs = listOf(PptTextRun("Tap to edit text", fontSizeSp = 16f))))
                                    )
                                    mutateActiveSlide { sl -> sl.copy(elements = sl.elements + newBox) }
                                    selectedElementId = newBox.id
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("+Text", fontSize = 11.sp) }

                            OutlinedButton(
                                onClick = { imageInsertLauncher.launch(arrayOf("image/*")) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("+Image", fontSize = 11.sp) }

                            OutlinedButton(
                                onClick = {
                                    val shape = PptSlideElement.ShapeElement(
                                        normLeft = 0.35f, normTop = 0.35f, normRight = 0.65f, normBottom = 0.65f,
                                        shapeType = PptShapeType.ROUNDED_RECT,
                                        fillColorArgb = 0xFFDBEAFEL,
                                        borderColorArgb = 0xFF2563EBL
                                    )
                                    mutateActiveSlide { sl -> sl.copy(elements = sl.elements + shape) }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("+Shape", fontSize = 11.sp) }

                            IconButton(onClick = {
                                mutateSelectedTextBox { tb ->
                                    tb.copy(paragraphs = tb.paragraphs.map { p -> p.copy(runs = p.runs.map { r -> r.copy(isBold = !r.isBold) }) })
                                }
                            }) { Icon(Icons.Outlined.FormatBold, contentDescription = "Bold") }

                            IconButton(onClick = {
                                mutateSelectedTextBox { tb ->
                                    tb.copy(paragraphs = tb.paragraphs.map { p -> p.copy(runs = p.runs.map { r -> r.copy(isItalic = !r.isItalic) }) })
                                }
                            }) { Icon(Icons.Outlined.FormatItalic, contentDescription = "Italic") }

                            IconButton(onClick = {
                                mutateSelectedTextBox { tb ->
                                    tb.copy(paragraphs = tb.paragraphs.map { p -> p.copy(alignment = PptAlignment.CENTER) })
                                }
                            }) { Icon(Icons.Outlined.FormatAlignCenter, contentDescription = "Center") }

                            IconButton(onClick = {
                                mutateActiveSlide { sl ->
                                    val nextBg = when (sl.backgroundColorArgb) {
                                        0xFFFFFFFFL -> 0xFFF0F9FFL
                                        0xFFF0F9FFL -> 0xFFFEFCE8L
                                        0xFFFEFCE8L -> 0xFF1E293BL
                                        else -> 0xFFFFFFFFL
                                    }
                                    sl.copy(backgroundColorArgb = nextBg, gradientEndColorArgb = null)
                                }
                            }) { Icon(Icons.Outlined.FormatColorFill, contentDescription = "Slide Background") }

                            Button(
                                onClick = {
                                    if (presentation?.isReadOnlyLegacy == true) showSaveAsDialog = true
                                    else showSaveConfirm = true
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                            ) { Text(if (presentation?.isReadOnlyLegacy == true) "Save PPTX" else "Save", fontSize = 12.sp) }
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (!isLoading && errorMessage == null && slides.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
                    Column(modifier = Modifier.navigationBarsPadding()) {
                        if (showThumbnails) {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(slides, key = { idx, s -> "${s.id}_$idx" }) { idx, sl ->
                                    val isCurrent = idx == activeSlideIndex
                                    var thumbBmp by remember(sl.id, idx) { mutableStateOf(thumbCache.get(idx)) }
                                    LaunchedEffect(sl.id, idx) {
                                        if (thumbBmp == null) {
                                            val bmp = withContext(Dispatchers.IO) {
                                                val w = 220
                                                val h = (w / slideAspectRatio).toInt().coerceIn(100, 260)
                                                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                                val c = android.graphics.Canvas(b)
                                                PptToPdfConverter.drawSlideOnCanvas(c, sl, 0f, 0f, w.toFloat(), h.toFloat(), true)
                                                thumbCache.put(idx, b)
                                                b
                                            }
                                            thumbBmp = bmp
                                        }
                                    }
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .width(88.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .border(
                                                width = if (isCurrent) 2.5.dp else 1.dp,
                                                color = if (isCurrent) Color(0xFFEA580C) else Color(0xFFCBD5E1),
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                            .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                                            .padding(3.dp)
                                    ) {
                                        if (thumbBmp != null) {
                                            Image(
                                                bitmap = thumbBmp!!.asImageBitmap(),
                                                contentDescription = "Slide ${idx + 1}",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(slideAspectRatio)
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(slideAspectRatio)
                                                    .background(Color(0xFFE2E8F0))
                                            )
                                        }
                                        Text("${idx + 1}", fontSize = 10.sp, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    enabled = activeSlideIndex > 0,
                                    onClick = { scope.launch { pagerState.animateScrollToPage(activeSlideIndex - 1) } },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Prev Slide", modifier = Modifier.size(18.dp)) }

                                Text(
                                    text = "Slide ${activeSlideIndex + 1} / ${slides.size}" + if (hasUnsavedChanges) " •" else "",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    modifier = Modifier
                                        .clickable { showJumpDialog = true }
                                        .padding(horizontal = 8.dp)
                                )

                                IconButton(
                                    enabled = activeSlideIndex < slides.lastIndex,
                                    onClick = { scope.launch { pagerState.animateScrollToPage(activeSlideIndex + 1) } },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next Slide", modifier = Modifier.size(18.dp)) }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { showThumbnails = !showThumbnails },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Outlined.ViewCarousel, contentDescription = "Thumbnails", modifier = Modifier.size(18.dp)) }

                                IconButton(
                                    onClick = {
                                        slideZoom = 1f
                                        slideOffset = Offset.Zero
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Outlined.FitScreen, contentDescription = "Reset Zoom", modifier = Modifier.size(18.dp)) }
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .clipToBounds()
                .pointerInput(isEditMode) {
                    if (!isEditMode) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (slideZoom > 1.2f) {
                                    slideZoom = 1f
                                    slideOffset = Offset.Zero
                                } else {
                                    slideZoom = 2.0f
                                }
                            }
                        )
                    }
                }
                .pointerInput(isEditMode) {
                    if (!isEditMode) {
                        awaitEachGesture {
                            var prevSpan = 0f
                            var prevCount = 0
                            while (true) {
                                val ev = awaitPointerEvent()
                                val pressed = ev.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2) {
                                    val centroid = pressed.fold(Offset.Zero) { acc, c -> acc + c.position } / pressed.size.toFloat()
                                    val span = pressed.fold(0f) { acc, c -> acc + (c.position - centroid).getDistance() } / pressed.size.toFloat()
                                    if (prevCount >= 2 && prevSpan > 8f && span > 8f) {
                                        slideZoom = (slideZoom * (span / prevSpan)).coerceIn(1f, 3f)
                                        if (slideZoom <= 1.02f) {
                                            slideZoom = 1f
                                            slideOffset = Offset.Zero
                                        }
                                    }
                                    prevSpan = span
                                    prevCount = pressed.size
                                    pressed.forEach { it.consume() }
                                } else if (slideZoom > 1.05f && pressed.size == 1) {
                                    val ch = pressed[0]
                                    val pan = ch.position - ch.previousPosition
                                    if (pan.getDistance() > 0.5f) {
                                        val maxX = (size.width * (slideZoom - 1f)) / 2f
                                        val maxY = (size.height * (slideZoom - 1f)) / 2f
                                        slideOffset = Offset(
                                            (slideOffset.x + pan.x).coerceIn(-maxX, maxX),
                                            (slideOffset.y + pan.y).coerceIn(-maxY, maxY)
                                        )
                                        ch.consume()
                                    }
                                    prevCount = 1
                                } else {
                                    prevCount = pressed.size
                                    prevSpan = 0f
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text("Loading presentation...")
                    }
                }

                errorMessage != null -> {
                    Card(modifier = Modifier.padding(24.dp), shape = RoundedCornerShape(16.dp)) {
                        Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(44.dp))
                            Text("Unable to Open Presentation", fontWeight = FontWeight.Bold)
                            Text(errorMessage ?: "", textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = onBack) { Text("Go Back") }
                        }
                    }
                }

                slides.isNotEmpty() -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Inline editor for selected TextBox in Edit Mode
                        if (isEditMode && selectedElementId != null && activeSlide != null) {
                            val tb = activeSlide.elements.find { it.id == selectedElementId } as? PptSlideElement.TextBox
                            if (tb != null) {
                                var draft by remember(tb.id) { mutableStateOf(tb.plainText()) }
                                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = draft,
                                            onValueChange = { newText ->
                                                draft = newText
                                                val baseRun = tb.paragraphs.firstOrNull()?.runs?.firstOrNull() ?: PptTextRun("")
                                                mutateSelectedTextBox { box ->
                                                    val lines = newText.split('\n')
                                                    box.copy(
                                                        paragraphs = lines.map { line ->
                                                            PptParagraph(runs = listOf(baseRun.copy(text = line)))
                                                        }
                                                    )
                                                }
                                            },
                                            label = { Text("Edit TextBox") },
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { selectedElementId = null }) {
                                            Icon(Icons.Default.Check, contentDescription = "Done")
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalPager(
                            state = pagerState,
                            userScrollEnabled = (!isEditMode && slideZoom <= 1.05f),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) { pageIdx ->
                            val sl = slides[pageIdx]
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp)
                                    .graphicsLayer {
                                        scaleX = slideZoom
                                        scaleY = slideZoom
                                        translationX = slideOffset.x
                                        translationY = slideOffset.y
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                SelectionContainer {
                                    PptSlideSurface(
                                        slide = sl,
                                        aspectRatio = slideAspectRatio,
                                        searchQuery = searchQuery,
                                        isEditMode = isEditMode,
                                        selectedElementId = selectedElementId,
                                        onSelectElement = { id -> selectedElementId = id },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isExportingPdf) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color.Black.copy(alpha = 0.35f)) {
                    Box(contentAlignment = Alignment.Center) {
                        Card(shape = RoundedCornerShape(16.dp)) {
                            Row(modifier = Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text("Exporting slides to PDF...")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showJumpDialog && slides.isNotEmpty()) {
        var pageInput by remember { mutableStateOf("${activeSlideIndex + 1}") }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Go To Slide", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { pageInput = it.filter(Char::isDigit) },
                    label = { Text("Slide (1 - ${slides.size})") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val num = pageInput.toIntOrNull()
                        if (num != null && num in 1..slides.size) {
                            showJumpDialog = false
                            scope.launch { pagerState.animateScrollToPage(num - 1) }
                        }
                    }
                ) { Text("Go") }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("Cancel") } }
        )
    }

    if (showTextExtractDialog && activeSlide != null) {
        val extracted = remember(activeSlide) {
            activeSlide.extractAllText().ifBlank { "No text content detected on this slide." }
        }
        AlertDialog(
            onDismissRequest = { showTextExtractDialog = false },
            title = { Text("Slide ${activeSlideIndex + 1} Text", fontWeight = FontWeight.Bold) },
            text = {
                SelectionContainer {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(extracted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Slide Text", extracted))
                        Toast.makeText(context, "Copied slide text", Toast.LENGTH_SHORT).show()
                        showTextExtractDialog = false
                    }
                ) { Text("Copy") }
            },
            dismissButton = { TextButton(onClick = { showTextExtractDialog = false }) { Text("Close") } }
        )
    }

    if (showSaveConfirm) {
        AlertDialog(
            onDismissRequest = { showSaveConfirm = false },
            title = { Text("Save Presentation?") },
            text = { Text("Overwrite '${activeFile.name}' or save as a new PPTX copy?") },
            confirmButton = { TextButton(onClick = { showSaveConfirm = false; savePptx(activeFile, true) }) { Text("Overwrite") } },
            dismissButton = { TextButton(onClick = { showSaveConfirm = false; showSaveAsDialog = true }) { Text("Save As Copy") } }
        )
    }

    if (showSaveAsDialog) {
        CommonFileNameDialog(
            initialFileName = "${activeFile.nameWithoutExtension}_edited.pptx",
            title = "Save Presentation (.pptx)",
            confirmButtonText = "Save",
            confirmButtonIcon = Icons.Default.Save,
            onDismiss = { showSaveAsDialog = false },
            onConfirm = { name ->
                showSaveAsDialog = false
                val clean = if (name.endsWith(".pptx", true)) name else "$name.pptx"
                savePptx(File(activeFile.parentFile ?: context.cacheDir, clean), overwriteOriginal = false)
            }
        )
    }

    if (showExportPdfDialog && presentation != null) {
        PptPdfSettingsDialog(
            slideCount = slides.size,
            activeSlideIndex = activeSlideIndex,
            onDismiss = { showExportPdfDialog = false },
            onExport = { cfg ->
                showExportPdfDialog = false
                isExportingPdf = true
                scope.launch {
                    val res = PptToPdfConverter.convertPresentationToPdf(context, presentation!!, cfg)
                    isExportingPdf = false
                    res.fold(
                        onSuccess = { pdfRes ->
                            onLibraryUpdated()
                            Toast.makeText(context, "Exported ${pdfRes.outputFile.name}", Toast.LENGTH_SHORT).show()
                            onOpenPdf(pdfRes.outputFile)
                        },
                        onFailure = { e -> Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_LONG).show() }
                    )
                }
            }
        )
    }

    if (showInfoDialog) {
        val df = DecimalFormat("#,##0.#")
        val kb = activeFile.length() / 1024.0
        val sizeStr = if (kb >= 1024.0) "${df.format(kb / 1024.0)} MB" else "${df.format(kb)} KB"
        val dateStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(activeFile.lastModified()))
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("Presentation Info") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${activeFile.name}")
                    Text("Format: ${presentation?.format ?: activeFile.extension.uppercase()}")
                    Text("Size: $sizeStr")
                    Text("Modified: $dateStr")
                    Text("Total Slides: ${slides.size}")
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
fun PptSlideSurface(
    slide: PptSlideModel,
    aspectRatio: Float,
    searchQuery: String,
    isEditMode: Boolean,
    selectedElementId: Long?,
    onSelectElement: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.aspectRatio(aspectRatio),
        shape = RoundedCornerShape(8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (slide.gradientEndColorArgb != null) {
                        Modifier.background(
                            Brush.linearGradient(
                                listOf(Color(slide.backgroundColorArgb), Color(slide.gradientEndColorArgb))
                            )
                        )
                    } else {
                        Modifier.background(Color(slide.backgroundColorArgb))
                    }
                )
        ) {
            val slideW = maxWidth
            val slideH = maxHeight
            val scaleRatio = (slideW.value / 360f).coerceIn(0.6f, 2.2f)

            if (slide.backgroundImageBytes != null) {
                val bgBmp = remember(slide.id) {
                    BitmapFactory.decodeByteArray(slide.backgroundImageBytes, 0, slide.backgroundImageBytes.size)
                }
                if (bgBmp != null) {
                    Image(
                        bitmap = bgBmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            slide.elements.forEach { el ->
                val xDp = slideW * el.normLeft
                val yDp = slideH * el.normTop
                val wDp = (slideW * (el.normRight - el.normLeft)).coerceAtLeast(16.dp)
                val hDp = (slideH * (el.normBottom - el.normTop)).coerceAtLeast(16.dp)
                val isSel = isEditMode && selectedElementId == el.id

                Box(
                    modifier = Modifier
                        .offset(x = xDp, y = yDp)
                        .size(width = wDp, height = hDp)
                        .then(if (isSel) Modifier.border(1.5.dp, Color(0xFFEA580C), RoundedCornerShape(4.dp)) else Modifier)
                        .then(if (isEditMode) Modifier.clickable { onSelectElement(el.id) } else Modifier)
                ) {
                    when (el) {
                        is PptSlideElement.ShapeElement -> {
                            val shape = when (el.shapeType) {
                                PptShapeType.OVAL -> CircleShape
                                PptShapeType.ROUNDED_RECT -> RoundedCornerShape(10.dp)
                                else -> RoundedCornerShape(0.dp)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(shape)
                                    .then(if (el.fillColorArgb != null) Modifier.background(Color(el.fillColorArgb)) else Modifier)
                                    .then(if (el.borderColorArgb != null) Modifier.border(1.dp, Color(el.borderColorArgb), shape) else Modifier)
                            )
                        }

                        is PptSlideElement.ImageElement -> {
                            val bmp = remember(el.id) {
                                BitmapFactory.decodeByteArray(el.imageBytes, 0, el.imageBytes.size)
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        is PptSlideElement.TextBox -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (el.fillColorArgb != null) Modifier.background(Color(el.fillColorArgb)) else Modifier)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                el.paragraphs.forEachIndexed { pIdx, para ->
                                    val prefix = when {
                                        para.isBullet -> "• "
                                        para.isNumbered -> "${pIdx + 1}. "
                                        else -> ""
                                    }
                                    val textAlign = when (para.alignment) {
                                        PptAlignment.CENTER -> TextAlign.Center
                                        PptAlignment.RIGHT -> TextAlign.End
                                        PptAlignment.LEFT -> TextAlign.Start
                                    }
                                    val annotated = buildSlideAnnotatedString(prefix, para, scaleRatio, searchQuery)
                                    Text(text = annotated, textAlign = textAlign, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }

                        is PptSlideElement.TableElement -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .border(1.dp, Color(0xFFCBD5E1))
                            ) {
                                el.rows.forEachIndexed { rIdx, row ->
                                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        row.forEach { cellText ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                                    .background(if (rIdx == 0) Color(0xFFF1F5F9) else Color.White.copy(alpha = 0.85f))
                                                    .border(0.5.dp, Color(0xFFCBD5E1))
                                                    .padding(3.dp),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                Text(
                                                    text = cellText,
                                                    fontSize = (9f * scaleRatio).sp,
                                                    fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                                    color = Color(0xFF111827),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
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
    }
}

private fun buildSlideAnnotatedString(
    prefix: String,
    para: PptParagraph,
    scaleRatio: Float,
    searchQuery: String
): AnnotatedString = buildAnnotatedString {
    if (prefix.isNotEmpty()) {
        val baseSz = para.runs.firstOrNull()?.fontSizeSp ?: 16f
        pushStyle(SpanStyle(fontSize = (baseSz * 0.65f * scaleRatio).coerceIn(8f, 36f).sp, fontWeight = FontWeight.Bold))
        append(prefix)
        pop()
    }
    para.runs.forEach { run ->
        pushStyle(
            SpanStyle(
                fontWeight = if (run.isBold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (run.isItalic) FontStyle.Italic else FontStyle.Normal,
                fontSize = (run.fontSizeSp * 0.65f * scaleRatio).coerceIn(8f, 36f).sp,
                color = Color(run.colorArgb)
            )
        )
        append(run.text)
        pop()
    }
    if (searchQuery.isNotBlank()) {
        val full = toAnnotatedString().text
        var start = 0
        while (true) {
            val idx = full.indexOf(searchQuery, startIndex = start, ignoreCase = true)
            if (idx < 0) break
            addStyle(SpanStyle(background = Color(0xFFFFEB3B), color = Color.Black), idx, idx + searchQuery.length)
            start = idx + searchQuery.length
        }
    }
}

@Composable
fun PptPdfSettingsDialog(
    slideCount: Int,
    activeSlideIndex: Int,
    onDismiss: () -> Unit,
    onExport: (PptPdfExportConfig) -> Unit
) {
    var scope by remember { mutableStateOf(PptPdfScope.ALL_SLIDES) }
    var slideRange by remember { mutableStateOf("1-$slideCount") }
    var landscape by remember { mutableStateOf(true) }
    var includeNumbers by remember { mutableStateOf(true) }
    var includeBg by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PowerPoint to PDF Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Slide Scope", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = scope == PptPdfScope.ALL_SLIDES, onClick = { scope = PptPdfScope.ALL_SLIDES }, label = { Text("All", fontSize = 11.sp) })
                    FilterChip(selected = scope == PptPdfScope.SELECTED_SLIDE, onClick = { scope = PptPdfScope.SELECTED_SLIDE }, label = { Text("Current", fontSize = 11.sp) })
                    FilterChip(selected = scope == PptPdfScope.SLIDE_RANGE, onClick = { scope = PptPdfScope.SLIDE_RANGE }, label = { Text("Range", fontSize = 11.sp) })
                }
                if (scope == PptPdfScope.SLIDE_RANGE) {
                    OutlinedTextField(value = slideRange, onValueChange = { slideRange = it }, label = { Text("Slides (e.g. 1-3, 5)") }, singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = landscape, onClick = { landscape = true }, label = { Text("Landscape") })
                    FilterChip(selected = !landscape, onClick = { landscape = false }, label = { Text("Portrait") })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Include Slide Numbers", fontSize = 13.sp)
                    Switch(checked = includeNumbers, onCheckedChange = { includeNumbers = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Include Slide Background", fontSize = 13.sp)
                    Switch(checked = includeBg, onCheckedChange = { includeBg = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onExport(
                        PptPdfExportConfig(
                            scope = scope,
                            selectedSlideIndex = activeSlideIndex,
                            slideRange = slideRange,
                            landscape = landscape,
                            includeSlideNumbers = includeNumbers,
                            includeBackground = includeBg
                        )
                    )
                }
            ) { Text("Export PDF") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun sharePptFile(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val mime = if (file.extension.equals("ppt", true)) PptPresentationRepository.PPT_MIME else PptPresentationRepository.PPTX_MIME
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Presentation"))
    }
}
