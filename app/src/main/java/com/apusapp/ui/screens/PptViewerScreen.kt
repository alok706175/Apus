package com.apusapp.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.apusapp.convert.PptPdfExportConfig
import com.apusapp.convert.PptPdfScope
import com.apusapp.convert.PptToPdfConverter
import com.apusapp.ppt.*
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

/**
 * Strictly READ-ONLY PowerPoint (.ppt / .pptx) Viewer.
 * Never modifies or overwrites the source presentation file.
 */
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
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density

    val activeFile = file
    var presentation by remember(activeFile.path) { mutableStateOf<PptPresentationModel?>(null) }
    var isLoading by remember(activeFile.path) { mutableStateOf(true) }
    var errorMessage by remember(activeFile.path) { mutableStateOf<String?>(null) }

    var fitMode by rememberSaveable { mutableStateOf(PptLayoutEngine.FitMode.FIT_SCREEN) }
    var slideZoom by rememberSaveable { mutableFloatStateOf(1f) }
    var panOffsetX by remember { mutableFloatStateOf(0f) }
    var panOffsetY by remember { mutableFloatStateOf(0f) }
    var isFullScreen by rememberSaveable { mutableStateOf(false) }

    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchCaseSensitive by remember { mutableStateOf(false) }
    var currentMatchIdx by remember { mutableIntStateOf(0) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showGoToSlideDialog by remember { mutableStateOf(false) }
    var showOverviewSheet by remember { mutableStateOf(false) }
    var showTextCopySheet by remember { mutableStateOf(false) }
    var showNotesSheet by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showPropertiesDialog by remember { mutableStateOf(false) }
    var isExportingPdf by remember { mutableStateOf(false) }

    var viewportWPt by remember { mutableFloatStateOf(360f) }
    var viewportHPt by remember { mutableFloatStateOf(520f) }

    DisposableEffect(activeFile.path) {
        onDispose {
            PptSlideRenderer.clearThumbnailCache()
        }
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
                isLoading = false
            },
            onFailure = { err ->
                errorMessage = err.localizedMessage ?: "Failed to open presentation."
                isLoading = false
            }
        )
    }

    val slides = presentation?.slides ?: emptyList()
    val pagerState = rememberPagerState(pageCount = { slides.size.coerceAtLeast(1) })
    val thumbListState = rememberLazyListState()
    val activeSlideIndex = pagerState.currentPage.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
    val activeSlide = slides.getOrNull(activeSlideIndex)

    val searchMatches = remember(presentation, searchQuery, searchCaseSensitive) {
        val pres = presentation ?: return@remember emptyList()
        PptSearchEngine.search(pres, searchQuery, searchCaseSensitive)
    }

    LaunchedEffect(activeSlideIndex) {
        slideZoom = 1f
        panOffsetX = 0f
        panOffsetY = 0f
        if (slides.isNotEmpty() && activeSlideIndex in slides.indices) {
            thumbListState.animateScrollToItem(activeSlideIndex)
        }
    }

    LaunchedEffect(searchMatches, currentMatchIdx) {
        if (searchMatches.isNotEmpty()) {
            val target = searchMatches[currentMatchIdx.coerceIn(0, searchMatches.lastIndex)]
            if (target.slideIndex != pagerState.currentPage) {
                pagerState.animateScrollToPage(target.slideIndex)
            }
        }
    }

    val view = LocalView.current
    DisposableEffect(isFullScreen, view) {
        val window = generateSequence(view.context) { ctx ->
            (ctx as? ContextWrapper)?.baseContext
        }.filterIsInstance<Activity>().firstOrNull()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isFullScreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    BackHandler {
        when {
            showOverviewSheet -> showOverviewSheet = false
            showTextCopySheet -> showTextCopySheet = false
            showNotesSheet -> showNotesSheet = false
            isSearchActive -> {
                isSearchActive = false
                searchQuery = ""
            }
            isFullScreen -> isFullScreen = false
            else -> onBack()
        }
    }

    val accentOrange = Color(0xFFD97706)
    val darkBg = Color(0xFF111827)

    Scaffold(
        containerColor = darkBg,
        topBar = {
            AnimatedVisibility(visible = !isFullScreen) {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = presentation?.title ?: activeFile.nameWithoutExtension,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${presentation?.format ?: activeFile.extension.uppercase()} • Read-Only • ${(slideZoom * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                        actions = {
                            IconButton(onClick = { isSearchActive = !isSearchActive }) {
                                Icon(Icons.Default.Search, contentDescription = "Find in presentation")
                            }
                            IconButton(onClick = { isFullScreen = true }) {
                                Icon(Icons.Outlined.Fullscreen, contentDescription = "Full screen")
                            }
                            Box {
                                IconButton(onClick = { showMoreMenu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "More options")
                                }
                                DropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Find in Presentation") },
                                        leadingIcon = { Icon(Icons.Default.Search, null) },
                                        onClick = { showMoreMenu = false; isSearchActive = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Go to Slide") },
                                        leadingIcon = { Icon(Icons.Outlined.MyLocation, null) },
                                        onClick = { showMoreMenu = false; showGoToSlideDialog = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Slide Overview") },
                                        leadingIcon = { Icon(Icons.Outlined.GridView, null) },
                                        onClick = { showMoreMenu = false; showOverviewSheet = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Select & Copy Text") },
                                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                                        onClick = { showMoreMenu = false; showTextCopySheet = true }
                                    )
                                    if (!activeSlide?.notesText.isNullOrBlank()) {
                                        DropdownMenuItem(
                                            text = { Text("Speaker Notes") },
                                            leadingIcon = { Icon(Icons.Outlined.SpeakerNotes, null) },
                                            onClick = { showMoreMenu = false; showNotesSheet = true }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Fit to Screen") },
                                        onClick = { showMoreMenu = false; fitMode = PptLayoutEngine.FitMode.FIT_SCREEN; slideZoom = 1f; panOffsetX = 0f; panOffsetY = 0f }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Fit Width") },
                                        onClick = { showMoreMenu = false; fitMode = PptLayoutEngine.FitMode.FIT_WIDTH; slideZoom = 1f; panOffsetX = 0f; panOffsetY = 0f }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Fit Height") },
                                        onClick = { showMoreMenu = false; fitMode = PptLayoutEngine.FitMode.FIT_HEIGHT; slideZoom = 1f; panOffsetX = 0f; panOffsetY = 0f }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Reset Zoom") },
                                        onClick = { showMoreMenu = false; slideZoom = 1f; panOffsetX = 0f; panOffsetY = 0f }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Open With") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                        onClick = { showMoreMenu = false; openPptWithOtherApp(context, activeFile) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Print") },
                                        leadingIcon = { Icon(Icons.Outlined.Print, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            val pres = presentation ?: return@DropdownMenuItem
                                            scope.launch {
                                                isExportingPdf = true
                                                val res = PptToPdfConverter.convertPresentationToPdf(context, pres)
                                                isExportingPdf = false
                                                res.onSuccess { printPptPdfFile(context, it.outputFile) }
                                                    .onFailure { Toast.makeText(context, it.message ?: "Print failed", Toast.LENGTH_LONG).show() }
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Export to PDF") },
                                        leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            val pres = presentation ?: return@DropdownMenuItem
                                            scope.launch {
                                                isExportingPdf = true
                                                val res = PptToPdfConverter.convertPresentationToPdf(context, pres)
                                                isExportingPdf = false
                                                res.onSuccess {
                                                    onLibraryUpdated()
                                                    Toast.makeText(context, "Exported ${it.outputFile.name}", Toast.LENGTH_SHORT).show()
                                                    onOpenPdf(it.outputFile)
                                                }.onFailure {
                                                    Toast.makeText(context, it.message ?: "Export failed", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share") },
                                        leadingIcon = { Icon(Icons.Outlined.Share, null) },
                                        onClick = { showMoreMenu = false; sharePptFile(context, activeFile) }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("File Information") },
                                        leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                        onClick = { showMoreMenu = false; showInfoDialog = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Presentation Properties") },
                                        leadingIcon = { Icon(Icons.Outlined.Description, null) },
                                        onClick = { showMoreMenu = false; showPropertiesDialog = true }
                                    )
                                }
                            }
                        }
                    )

                    AnimatedVisibility(visible = isSearchActive) {
                        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it; currentMatchIdx = 0 },
                                    placeholder = { Text("Find in presentation...") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                FilterChip(
                                    selected = searchCaseSensitive,
                                    onClick = { searchCaseSensitive = !searchCaseSensitive; currentMatchIdx = 0 },
                                    label = { Text("Aa", fontSize = 11.sp) }
                                )
                                if (searchMatches.isNotEmpty()) {
                                    Text("${currentMatchIdx + 1}/${searchMatches.size}", style = MaterialTheme.typography.labelMedium)
                                    IconButton(
                                        onClick = { currentMatchIdx = (currentMatchIdx - 1 + searchMatches.size) % searchMatches.size },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous")
                                    }
                                    IconButton(
                                        onClick = { currentMatchIdx = (currentMatchIdx + 1) % searchMatches.size },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next")
                                    }
                                }
                                IconButton(
                                    onClick = { isSearchActive = false; searchQuery = "" },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Close search")
                                }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            AnimatedVisibility(visible = !isFullScreen && !isLoading && errorMessage == null && slides.isNotEmpty()) {
                val pres = presentation!!
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        // Slide Thumbnail Strip
                        LazyRow(
                            state = thumbListState,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        ) {
                            itemsIndexed(slides) { idx, slide ->
                                val isCurrent = idx == activeSlideIndex
                                val thumbKey = "${activeFile.path}#${slide.id}#thumb"
                                var thumbBmp by remember(thumbKey) { mutableStateOf<Bitmap?>(PptSlideRenderer.getCachedThumbnail(thumbKey)) }
                                LaunchedEffect(thumbKey) {
                                    if (thumbBmp == null) {
                                        thumbBmp = PptSlideRenderer.renderThumbnailBitmap(
                                            cacheKey = thumbKey,
                                            slide = slide,
                                            slideWidthPt = pres.slideWidthPt,
                                            slideHeightPt = pres.slideHeightPt,
                                            targetWidthPx = 200
                                        )
                                    }
                                }
                                val aspect = (pres.slideWidthPt / pres.slideHeightPt.coerceAtLeast(1f)).coerceIn(0.5f, 2.5f)
                                Box(
                                    modifier = Modifier
                                        .height(48.dp)
                                        .aspectRatio(aspect)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(slide.backgroundColorArgb))
                                        .border(
                                            width = if (isCurrent) 2.dp else 1.dp,
                                            color = if (isCurrent) accentOrange else Color(0xFFCBD5E1),
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                                ) {
                                    if (thumbBmp != null && !thumbBmp!!.isRecycled) {
                                        Image(
                                            bitmap = thumbBmp!!.asImageBitmap(),
                                            contentDescription = "Slide ${idx + 1}",
                                            contentScale = ContentScale.FillBounds,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Surface(
                                        color = if (isCurrent) accentOrange else Color.Black.copy(alpha = 0.55f),
                                        shape = RoundedCornerShape(topEnd = 4.dp),
                                        modifier = Modifier.align(Alignment.BottomStart)
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            color = Color.White,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Compact Navigation & Zoom Bar
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    enabled = activeSlideIndex > 0,
                                    onClick = { scope.launch { pagerState.animateScrollToPage(activeSlideIndex - 1) } },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous slide")
                                }
                                Text(
                                    text = "Slide ${activeSlideIndex + 1} / ${slides.size}" + if (activeSlide?.isHidden == true) " (Hidden)" else "",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clickable { showGoToSlideDialog = true }
                                        .padding(horizontal = 8.dp)
                                )
                                IconButton(
                                    enabled = activeSlideIndex < slides.lastIndex,
                                    onClick = { scope.launch { pagerState.animateScrollToPage(activeSlideIndex + 1) } },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next slide")
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                IconButton(
                                    onClick = {
                                        slideZoom = (slideZoom - 0.25f).coerceIn(1f, 3f)
                                        if (slideZoom <= 1.02f) { panOffsetX = 0f; panOffsetY = 0f }
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = "Zoom out", modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = "${(slideZoom * 100).toInt()}%",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clickable { slideZoom = 1f; panOffsetX = 0f; panOffsetY = 0f }
                                        .padding(horizontal = 4.dp)
                                )
                                IconButton(
                                    onClick = { slideZoom = (slideZoom + 0.25f).coerceIn(1f, 3f) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Zoom in", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .onSizeChanged { sz ->
                    viewportWPt = sz.width / density
                    viewportHPt = sz.height / density
                }
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        when (keyEvent.key) {
                            Key.DirectionRight, Key.PageDown -> {
                                if (activeSlideIndex < slides.lastIndex) {
                                    scope.launch { pagerState.animateScrollToPage(activeSlideIndex + 1) }
                                    true
                                } else false
                            }
                            Key.DirectionLeft, Key.PageUp -> {
                                if (activeSlideIndex > 0) {
                                    scope.launch { pagerState.animateScrollToPage(activeSlideIndex - 1) }
                                    true
                                } else false
                            }
                            else -> false
                        }
                    } else false
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        var prevDist = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                val d = hypot(
                                    pressed[0].position.x - pressed[1].position.x,
                                    pressed[0].position.y - pressed[1].position.y
                                )
                                if (prevDist > 10f && d > 10f) {
                                    slideZoom = (slideZoom * (d / prevDist)).coerceIn(1f, 3f)
                                    if (slideZoom <= 1.02f) { panOffsetX = 0f; panOffsetY = 0f }
                                }
                                prevDist = d
                                pressed.forEach { it.consume() }
                            } else {
                                prevDist = 0f
                                if (pressed.isEmpty()) break
                            }
                        }
                    }
                }
                .pointerInput(slideZoom) {
                    if (slideZoom > 1.05f) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val maxPan = 500f * slideZoom
                            panOffsetX = (panOffsetX + dragAmount.x).coerceIn(-maxPan, maxPan)
                            panOffsetY = (panOffsetY + dragAmount.y).coerceIn(-maxPan, maxPan)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (slideZoom > 1.15f) {
                                slideZoom = 1f
                                panOffsetX = 0f
                                panOffsetY = 0f
                            } else {
                                slideZoom = 1.75f
                            }
                        }
                    )
                }
        ) {
            when {
                isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = accentOrange)
                        Text("Loading presentation...", color = Color.White)
                    }
                }
                errorMessage != null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                        Text(errorMessage!!, color = Color.White, textAlign = TextAlign.Center)
                        Button(onClick = onBack) { Text("Go Back") }
                    }
                }
                presentation != null && slides.isNotEmpty() -> {
                    val pres = presentation!!
                    val metrics = PptLayoutEngine.computeFitMetrics(
                        slideWidthPt = pres.slideWidthPt,
                        slideHeightPt = pres.slideHeightPt,
                        availableWidthPt = (viewportWPt - 24f).coerceAtLeast(100f),
                        availableHeightPt = (viewportHPt - 24f).coerceAtLeast(100f),
                        fitMode = fitMode
                    )
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = slideZoom <= 1.05f,
                        modifier = Modifier.fillMaxSize()
                    ) { pIdx ->
                        val s = slides[pIdx]
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            PptSlideCanvas(
                                slide = s,
                                slideWidthPt = pres.slideWidthPt,
                                slideHeightPt = pres.slideHeightPt,
                                searchQuery = searchQuery,
                                searchCaseSensitive = searchCaseSensitive,
                                modifier = Modifier
                                    .size(width = metrics.displayWidthPt.dp, height = metrics.displayHeightPt.dp)
                                    .graphicsLayer(
                                        scaleX = slideZoom,
                                        scaleY = slideZoom,
                                        translationX = panOffsetX,
                                        translationY = panOffsetY
                                    )
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }

                    if (isFullScreen) {
                        SmallFloatingActionButton(
                            onClick = { isFullScreen = false },
                            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                        ) {
                            Icon(Icons.Outlined.FullscreenExit, contentDescription = "Exit full screen")
                        }
                    }
                }
            }

            if (isExportingPdf) {
                Surface(color = Color.Black.copy(alpha = 0.5f), modifier = Modifier.fillMaxSize()) {
                    Box(contentAlignment = Alignment.Center) {
                        Card(shape = RoundedCornerShape(14.dp)) {
                            Row(
                                modifier = Modifier.padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = accentOrange, modifier = Modifier.size(24.dp))
                                Text("Exporting PDF...")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGoToSlideDialog) {
        var slideInput by remember { mutableStateOf("${activeSlideIndex + 1}") }
        AlertDialog(
            onDismissRequest = { showGoToSlideDialog = false },
            title = { Text("Go To Slide") },
            text = {
                OutlinedTextField(
                    value = slideInput,
                    onValueChange = { slideInput = it.filter(Char::isDigit) },
                    label = { Text("Slide Number (1..${slides.size})") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    val num = slideInput.toIntOrNull()?.minus(1)
                    if (num != null && num in slides.indices) {
                        showGoToSlideDialog = false
                        scope.launch { pagerState.animateScrollToPage(num) }
                    } else {
                        Toast.makeText(context, "Invalid slide number", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Go") }
            },
            dismissButton = { TextButton(onClick = { showGoToSlideDialog = false }) { Text("Cancel") } }
        )
    }

    if (showOverviewSheet && presentation != null) {
        val pres = presentation!!
        ModalBottomSheet(onDismissRequest = { showOverviewSheet = false }) {
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.8f).padding(16.dp)) {
                Text("Slide Overview (${slides.size} slides)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                val aspect = (pres.slideWidthPt / pres.slideHeightPt.coerceAtLeast(1f)).coerceIn(0.5f, 2.5f)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 140.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(slides) { idx, slide ->
                        val isCur = idx == activeSlideIndex
                        val thumbKey = "${activeFile.path}#${slide.id}#thumb"
                        var bmp by remember(thumbKey) { mutableStateOf<Bitmap?>(PptSlideRenderer.getCachedThumbnail(thumbKey)) }
                        LaunchedEffect(thumbKey) {
                            if (bmp == null) {
                                bmp = PptSlideRenderer.renderThumbnailBitmap(thumbKey, slide, pres.slideWidthPt, pres.slideHeightPt, 240)
                            }
                        }
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .border(BorderStroke(if (isCur) 2.dp else 1.dp, if (isCur) accentOrange else Color(0xFFCBD5E1)), RoundedCornerShape(8.dp))
                                .clickable {
                                    showOverviewSheet = false
                                    scope.launch { pagerState.animateScrollToPage(idx) }
                                }
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(aspect)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(slide.backgroundColorArgb))
                            ) {
                                if (bmp != null && !bmp!!.isRecycled) {
                                    Image(bmp!!.asImageBitmap(), contentDescription = "Slide ${idx + 1}", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                                }
                            }
                            Text(
                                text = "Slide ${idx + 1}" + if (slide.isHidden) " (Hidden)" else "",
                                fontSize = 11.sp,
                                fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTextCopySheet && presentation != null) {
        val slideText = activeSlide?.extractAllText().orEmpty()
        val allText = presentation!!.slides.mapIndexedNotNull { idx, s ->
            val t = s.extractAllText()
            if (t.isBlank()) null else "— Slide ${idx + 1} —\n$t"
        }.joinToString("\n\n")

        ModalBottomSheet(onDismissRequest = { showTextCopySheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Slide Text (Read-Only)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(slideText))
                            Toast.makeText(context, "Copied Slide ${activeSlideIndex + 1} text", Toast.LENGTH_SHORT).show()
                        },
                        enabled = slideText.isNotBlank()
                    ) { Text("Copy Slide") }
                    OutlinedButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(allText))
                            Toast.makeText(context, "Copied presentation text", Toast.LENGTH_SHORT).show()
                        },
                        enabled = allText.isNotBlank()
                    ) { Text("Copy All") }
                }
                SelectionContainer {
                    Text(
                        text = slideText.ifBlank { "No text on this slide." },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showNotesSheet && activeSlide != null) {
        ModalBottomSheet(onDismissRequest = { showNotesSheet = false }) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Speaker Notes — Slide ${activeSlideIndex + 1}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                SelectionContainer {
                    Text(activeSlide.notesText, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showInfoDialog) {
        val bytes = activeFile.length()
        val sizeStr = if (bytes >= 1024 * 1024) String.format(Locale.US, "%.2f MB", bytes / (1024f * 1024f)) else String.format(Locale.US, "%.1f KB", bytes / 1024f)
        val dateStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(activeFile.lastModified()))
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("File Information") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("File Name: ${activeFile.name}")
                    Text("File Type: ${presentation?.format ?: activeFile.extension.uppercase()} Presentation")
                    Text("File Size: $sizeStr")
                    Text("Modified: $dateStr")
                    Text("Location: ${activeFile.parent.orEmpty()}")
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close") } }
        )
    }

    if (showPropertiesDialog && presentation != null) {
        val pres = presentation!!
        val bytes = activeFile.length()
        val sizeStr = if (bytes >= 1024 * 1024) String.format(Locale.US, "%.2f MB", bytes / (1024f * 1024f)) else String.format(Locale.US, "%.1f KB", bytes / 1024f)
        val hiddenCount = pres.slides.count { it.isHidden }
        AlertDialog(
            onDismissRequest = { showPropertiesDialog = false },
            title = { Text("Presentation Properties") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("File Name: ${activeFile.name}")
                    Text("File Type: ${pres.format}")
                    Text("File Size: $sizeStr")
                    Text("Title: ${pres.title}")
                    if (pres.author.isNotBlank()) Text("Author: ${pres.author}")
                    if (pres.subject.isNotBlank()) Text("Subject: ${pres.subject}")
                    if (pres.createdAt.isNotBlank()) Text("Created: ${pres.createdAt}")
                    if (pres.modifiedAt.isNotBlank()) Text("Modified: ${pres.modifiedAt}")
                    Text("Total Slides: ${pres.slides.size} (Hidden: $hiddenCount)")
                    Text("Slide Dimensions: ${pres.slideWidthPt.toInt()} × ${pres.slideHeightPt.toInt()} pt")
                }
            },
            confirmButton = { TextButton(onClick = { showPropertiesDialog = false }) { Text("Close") } }
        )
    }
}

private fun openPptWithOtherApp(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val mime = if (file.extension.equals("ppt", true)) PptPresentationRepository.PPT_MIME else PptPresentationRepository.PPTX_MIME
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open With"))
    }.onFailure {
        Toast.makeText(context, "No compatible app found", Toast.LENGTH_SHORT).show()
    }
}

private fun sharePptFile(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Presentation"))
    }.onFailure {
        Toast.makeText(context, "Unable to share file", Toast.LENGTH_SHORT).show()
    }
}

private fun printPptPdfFile(context: Context, pdfFile: File) {
    val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
    val jobName = pdfFile.nameWithoutExtension
    val adapter = object : android.print.PrintDocumentAdapter() {
        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: android.os.CancellationSignal?,
            callback: LayoutResultCallback?,
            extras: android.os.Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback?.onLayoutCancelled()
                return
            }
            val info = android.print.PrintDocumentInfo.Builder("$jobName.pdf")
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
                java.io.FileInputStream(pdfFile).use { input ->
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
    printManager.print(jobName, adapter, null)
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
