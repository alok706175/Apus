package com.apusapp.ui.screens

import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import com.apusapp.convert.WordToPdfConverter
import com.apusapp.utils.FavoritesManager
import com.apusapp.word.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordViewerScreen(
    file: File,
    sourceUri: Uri? = null,
    onBack: () -> Unit,
    onOpenPdf: (File) -> Unit,
    onLibraryUpdated: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val horizontalScrollState = rememberScrollState()

    val activeFile = file
    var docModel by remember(activeFile.path) { mutableStateOf<WordDocumentModel?>(null) }
    var isLoading by remember(activeFile.path) { mutableStateOf(true) }
    var errorMessage by remember(activeFile.path) { mutableStateOf<String?>(null) }

    var readingTheme by rememberSaveable { mutableStateOf(WordReadingTheme.LIGHT) }
    var showThemeMenu by remember { mutableStateOf(false) }
    var isImmersive by rememberSaveable { mutableStateOf(false) }
    var isDraggingScrubber by remember { mutableStateOf(false) }
    var scrubberPageIndex by remember { mutableIntStateOf(0) }
    var zoomScale by rememberSaveable { mutableFloatStateOf(1f) }
    var lastFitZoomScale by rememberSaveable { mutableFloatStateOf(1f) }
    var isPinching by remember { mutableStateOf(false) }
    var textSelection by remember(activeFile.path) { mutableStateOf<WordTextSelection?>(null) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchCaseSensitive by remember { mutableStateOf(false) }
    var currentSearchMatchIdx by remember { mutableIntStateOf(0) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showOutlineSheet by remember { mutableStateOf(false) }
    var showThumbnailOverview by remember { mutableStateOf(false) }
    var showDocInfoDialog by remember { mutableStateOf(false) }
    var showDocPropertiesDialog by remember { mutableStateOf(false) }
    var showJumpToPageDialog by remember { mutableStateOf(false) }
    var isExportingPdf by remember { mutableStateOf(false) }
    var viewportWidthDp by remember { mutableFloatStateOf(360f) }
    var viewportHeightDp by remember { mutableFloatStateOf(640f) }

    val favorites by FavoritesManager.favoritesFlow.collectAsState()
    val isBookmarked = favorites.contains(activeFile.absolutePath)

    LaunchedEffect(activeFile.path, sourceUri) {
        isLoading = true
        errorMessage = null
        val readableFile = if (activeFile.exists() && activeFile.canRead() && activeFile.length() > 0L) {
            activeFile
        } else if (sourceUri != null) {
            WordDocumentRepository.copyUriToCacheWordFile(context, sourceUri) ?: activeFile
        } else {
            activeFile
        }
        val res = WordDocumentRepository.loadWordDocument(readableFile, context.cacheDir)
        res.fold(
            onSuccess = { loaded ->
                docModel = loaded
                isLoading = false
            },
            onFailure = { err ->
                errorMessage = err.localizedMessage ?: "Failed to open Word document."
                isLoading = false
            }
        )
    }

    DisposableEffect(activeFile.path) {
        onDispose {
            WordPageRenderer.clearAll()
        }
    }

    DisposableEffect(docModel) {
        val currentDoc = docModel
        onDispose {
            currentDoc?.embeddedFontRegistry?.release()
        }
    }

    // True metric pagination using StaticLayout and font metrics
    val layoutResult by produceState<WordLayoutEngine.WordLayoutResult?>(
        initialValue = null,
        key1 = docModel
    ) {
        val model = docModel
        if (model == null) {
            value = null
        } else {
            value = withContext(Dispatchers.Default) {
                WordLayoutEngine.layout(model)
            }
        }
    }
    val pages = layoutResult?.pages ?: emptyList()

    val searchMatches = remember(pages, searchQuery, searchCaseSensitive) {
        val q = searchQuery.trim()
        if (q.isBlank()) emptyList()
        else buildList {
            pages.forEachIndexed { pIdx, laidOutPage ->
                val txt = laidOutPage.searchableText
                var idx = 0
                var matchOnPage = 0
                while (true) {
                    val found = txt.indexOf(q, startIndex = idx, ignoreCase = !searchCaseSensitive)
                    if (found < 0) break
                    add(pIdx to matchOnPage)
                    matchOnPage++
                    idx = found + q.length.coerceAtLeast(1)
                }
            }
        }
    }
    val searchMatchingPages = remember(searchMatches) {
        searchMatches.map { it.first }
    }

    LaunchedEffect(searchMatchingPages, currentSearchMatchIdx) {
        if (searchMatchingPages.isNotEmpty()) {
            val targetPage = searchMatchingPages[currentSearchMatchIdx.coerceIn(0, searchMatchingPages.lastIndex)]
            listState.animateScrollToItem(targetPage)
        }
    }

    val canEnterImmersive = !isSearchActive && !showMoreMenu && !showThemeMenu &&
        !showOutlineSheet && !showThumbnailOverview && !showDocInfoDialog && !showDocPropertiesDialog &&
        !showJumpToPageDialog && !isDraggingScrubber && textSelection == null
    val showChrome = !isImmersive || !canEnterImmersive

    val view = LocalView.current
    DisposableEffect(showChrome, view) {
        val window = generateSequence(view.context) { ctx ->
            (ctx as? ContextWrapper)?.baseContext
        }.filterIsInstance<Activity>().firstOrNull()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (showChrome) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    BackHandler {
        when {
            textSelection != null -> textSelection = null
            showThumbnailOverview -> showThumbnailOverview = false
            showOutlineSheet -> showOutlineSheet = false
            isSearchActive -> {
                isSearchActive = false
                searchQuery = ""
            }
            isImmersive -> isImmersive = false
            else -> onBack()
        }
    }

    val bgColor = when (readingTheme) {
        WordReadingTheme.LIGHT -> Color(0xFFF3F4F6)
        WordReadingTheme.SEPIA -> Color(0xFFE8DFC8)
        WordReadingTheme.DARK -> Color(0xFF0F1116)
    }
    val textColorSecondary = when (readingTheme) {
        WordReadingTheme.LIGHT -> Color(0xFF6B7280)
        WordReadingTheme.SEPIA -> Color(0xFF6E5842)
        WordReadingTheme.DARK -> Color(0xFF9CA3AF)
    }

    Scaffold(
        containerColor = bgColor,
        topBar = {
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it }
            ) {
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
                                color = Color(0xFF1D4ED8).copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = activeFile.extension.uppercase().ifBlank { "DOCX" },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1D4ED8),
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
                        IconButton(
                            onClick = { showThumbnailOverview = true },
                            enabled = !isLoading && errorMessage == null && pages.isNotEmpty()
                        ) {
                            Icon(Icons.Outlined.GridView, contentDescription = "Page Overview")
                        }
                        IconButton(
                            onClick = { showOutlineSheet = true },
                            enabled = !isLoading && errorMessage == null
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = "Document Outline")
                        }
                        IconButton(onClick = { isSearchActive = !isSearchActive }) {
                            Icon(Icons.Outlined.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = { FavoritesManager.toggleFavorite(context, activeFile.absolutePath) }) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Bookmark",
                                tint = if (isBookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current
                            )
                        }
                        Box {
                            IconButton(onClick = { showThemeMenu = true }) {
                                Icon(
                                    imageVector = when (readingTheme) {
                                        WordReadingTheme.LIGHT -> Icons.Outlined.LightMode
                                        WordReadingTheme.SEPIA -> Icons.Outlined.MenuBook
                                        WordReadingTheme.DARK -> Icons.Outlined.DarkMode
                                    },
                                    contentDescription = "Reading Theme"
                                )
                            }
                            DropdownMenu(
                                expanded = showThemeMenu,
                                onDismissRequest = { showThemeMenu = false }
                            ) {
                                WordReadingTheme.entries.forEach { themeOption ->
                                    val swatchColor = Color(WordPageRenderer.pageBackgroundColor(themeOption))
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .background(swatchColor, RoundedCornerShape(4.dp))
                                                        .border(1.dp, Color(0xFF9CA3AF), RoundedCornerShape(4.dp))
                                                )
                                                Text(
                                                    text = themeOption.label,
                                                    fontWeight = if (readingTheme == themeOption) FontWeight.Bold else FontWeight.Normal
                                                )
                                            }
                                        },
                                        trailingIcon = {
                                            if (readingTheme == themeOption) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        },
                                        onClick = {
                                            readingTheme = themeOption
                                            showThemeMenu = false
                                        }
                                    )
                                }
                            }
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
                                    text = { Text("Find in Document") },
                                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        isSearchActive = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Document Outline") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showOutlineSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Go to Page") },
                                    leadingIcon = { Icon(Icons.Outlined.FindInPage, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showJumpToPageDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Open With") },
                                    leadingIcon = { Icon(Icons.Outlined.OpenInNew, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        openWordWithExternalApp(context, activeFile)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Print") },
                                    leadingIcon = { Icon(Icons.Outlined.Print, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        val model = docModel ?: return@DropdownMenuItem
                                        isExportingPdf = true
                                        scope.launch {
                                            val res = WordToPdfConverter.convertModelToPdf(context, model, saveToStorage = false)
                                            isExportingPdf = false
                                            res.fold(
                                                onSuccess = { pdfRes ->
                                                    printWordPdfFile(context, pdfRes.outputFile, activeFile.nameWithoutExtension)
                                                },
                                                onFailure = { e ->
                                                    Toast.makeText(context, "Print failed: ${e.message}", Toast.LENGTH_LONG).show()
                                                }
                                            )
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export to PDF") },
                                    leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        val model = docModel ?: return@DropdownMenuItem
                                        isExportingPdf = true
                                        scope.launch {
                                            val res = WordToPdfConverter.convertModelToPdf(context, model, saveToStorage = false)
                                            isExportingPdf = false
                                            res.fold(
                                                onSuccess = { pdfRes ->
                                                    onLibraryUpdated()
                                                    Toast.makeText(context, "Exported ${pdfRes.outputFile.name}", Toast.LENGTH_SHORT).show()
                                                    onOpenPdf(pdfRes.outputFile)
                                                },
                                                onFailure = { e ->
                                                    Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                                                }
                                            )
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Reading Theme: ${readingTheme.label}") },
                                    leadingIcon = {
                                        Icon(
                                            when (readingTheme) {
                                                WordReadingTheme.LIGHT -> Icons.Outlined.LightMode
                                                WordReadingTheme.SEPIA -> Icons.Outlined.MenuBook
                                                WordReadingTheme.DARK -> Icons.Outlined.DarkMode
                                            },
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showThemeMenu = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share") },
                                    leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        shareWordFile(context, activeFile)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("File Information") },
                                    leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showDocInfoDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Document Properties") },
                                    leadingIcon = { Icon(Icons.Outlined.Description, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showDocPropertiesDialog = true
                                    }
                                )
                            }
                        }
                    }
                )

                // Search Bar
                AnimatedVisibility(visible = isSearchActive) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    currentSearchMatchIdx = 0
                                },
                                placeholder = { Text("Find in document...") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            TextButton(
                                onClick = {
                                    searchCaseSensitive = !searchCaseSensitive
                                    currentSearchMatchIdx = 0
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.defaultMinSize(minWidth = 34.dp, minHeight = 32.dp)
                            ) {
                                Text(
                                    text = "Aa",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (searchCaseSensitive) FontWeight.Bold else FontWeight.Normal,
                                    color = if (searchCaseSensitive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (searchMatchingPages.isNotEmpty()) {
                                Text(
                                    text = "${currentSearchMatchIdx + 1}/${searchMatchingPages.size}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                IconButton(
                                    onClick = {
                                        currentSearchMatchIdx = (currentSearchMatchIdx - 1 + searchMatchingPages.size) % searchMatchingPages.size
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous")
                                }
                                IconButton(
                                    onClick = {
                                        currentSearchMatchIdx = (currentSearchMatchIdx + 1) % searchMatchingPages.size
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next")
                                }
                            }
                            IconButton(
                                onClick = {
                                    isSearchActive = false
                                    searchQuery = ""
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close Search")
                            }
                        }
                    }
                }
            }
            }
        },
        bottomBar = {
            AnimatedVisibility(
                visible = showChrome && !isLoading && errorMessage == null && pages.isNotEmpty(),
                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it }
            ) {
                val visiblePage = (listState.firstVisibleItemIndex + 1).coerceIn(1, pages.size)
                val displayedPage = if (isDraggingScrubber) (scrubberPageIndex + 1).coerceIn(1, pages.size) else visiblePage
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AnimatedVisibility(visible = isDraggingScrubber && pages.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.inverseSurface,
                            tonalElevation = 4.dp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            Text(
                                text = "Page $displayedPage of ${pages.size}",
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        tonalElevation = 4.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (pages.size > 1) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Surface(
                                        onClick = { showJumpToPageDialog = true },
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    ) {
                                        Text(
                                            text = "$displayedPage / ${pages.size}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                    Slider(
                                        value = if (isDraggingScrubber) {
                                            scrubberPageIndex.toFloat()
                                        } else {
                                            listState.firstVisibleItemIndex.toFloat().coerceIn(0f, (pages.size - 1).toFloat())
                                        },
                                        onValueChange = { raw ->
                                            isDraggingScrubber = true
                                            scrubberPageIndex = computeScrubberPageIndex(raw, pages.size)
                                        },
                                        onValueChangeFinished = {
                                            val target = scrubberPageIndex.coerceIn(0, pages.size - 1)
                                            isDraggingScrubber = false
                                            scope.launch {
                                                listState.scrollToItem(target)
                                            }
                                        },
                                        valueRange = 0f..(pages.size - 1).toFloat(),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(28.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (pages.size == 1) {
                                    Surface(
                                        onClick = { showJumpToPageDialog = true },
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    ) {
                                        Text(
                                            text = "Page 1 of 1",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                ) {
                            TextButton(
                                onClick = {
                                    zoomScale = 1f
                                    lastFitZoomScale = 1f
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Fit Width", fontSize = 11.sp)
                            }
                            TextButton(
                                onClick = {
                                    val pw = docModel?.pageWidthPt ?: 595f
                                    val ph = docModel?.pageHeightPt ?: 842f
                                    val baseW = (viewportWidthDp - 24f).coerceAtLeast(180f)
                                    val naturalH = baseW * (ph / pw.coerceAtLeast(1f))
                                    val targetH = (viewportHeightDp - 24f).coerceAtLeast(240f)
                                    val fit = clampWordZoom(targetH / naturalH).coerceAtMost(1.0f)
                                    zoomScale = fit
                                    lastFitZoomScale = fit
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Fit Page", fontSize = 11.sp)
                            }
                            TextButton(
                                onClick = {
                                    val pw = docModel?.pageWidthPt ?: 595f
                                    val baseW = (viewportWidthDp - 24f).coerceAtLeast(180f)
                                    val actualDp = pw * (160f / 72f)
                                    val actual = clampWordZoom(actualDp / baseW)
                                    zoomScale = actual
                                    lastFitZoomScale = actual
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Actual", fontSize = 11.sp)
                            }
                            IconButton(
                                onClick = { zoomScale = clampWordZoom(zoomScale - 0.15f) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom Out", modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "${(zoomScale * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.clickable {
                                    zoomScale = 1f
                                    lastFitZoomScale = 1f
                                }
                            )
                            IconButton(
                                onClick = { zoomScale = clampWordZoom(zoomScale + 0.15f) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom In", modifier = Modifier.size(18.dp))
                            }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        val densityPx = LocalDensity.current.density
        LaunchedEffect(zoomScale) {
            if (zoomScale <= 1.01f && horizontalScrollState.value != 0) {
                horizontalScrollState.scrollTo(0)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .pointerInput(densityPx) {
                    awaitEachGesture {
                        var prevSpan = 0f
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2) {
                                    isPinching = true
                                    val centroid = pressed.fold(androidx.compose.ui.geometry.Offset.Zero) { acc, c -> acc + c.position } / pressed.size.toFloat()
                                    val span = pressed.fold(0f) { acc, c -> acc + (c.position - centroid).getDistance() } / pressed.size.toFloat()
                                    if (prevSpan > 8f && span > 8f) {
                                        val factor = span / prevSpan
                                        val viewportWPx = (viewportWidthDp * densityPx).coerceAtLeast(1f)
                                        val paddingPx = 24f * densityPx
                                        val basePageWPx = (viewportWPx - paddingPx).coerceAtLeast(180f * densityPx)
                                        val update = computePinchZoomUpdate(
                                            currentZoom = zoomScale,
                                            zoomFactor = factor,
                                            currentScrollX = horizontalScrollState.value.toFloat(),
                                            centroidX = centroid.x,
                                            centroidY = centroid.y,
                                            viewportWidthPx = viewportWPx,
                                            basePageWidthPx = basePageWPx,
                                            horizontalPaddingPx = paddingPx
                                        )
                                        zoomScale = update.newZoom
                                        if (update.scrollDeltaX != 0f) {
                                            horizontalScrollState.dispatchRawDelta(update.scrollDeltaX)
                                        }
                                        if (update.scrollDeltaY != 0f) {
                                            listState.dispatchRawDelta(update.scrollDeltaY)
                                        }
                                    }
                                    prevSpan = span
                                    pressed.forEach { it.consume() }
                                } else {
                                    isPinching = false
                                    prevSpan = 0f
                                }
                            }
                        } finally {
                            isPinching = false
                        }
                    }
                }
        ) {
            when {
                errorMessage != null -> {
                    Card(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(44.dp)
                            )
                            Text("Unable to Open Document", fontWeight = FontWeight.Bold)
                            Text(errorMessage ?: "", textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = onBack) { Text("Go Back") }
                        }
                    }
                }

                isLoading || layoutResult == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = if (isLoading) "Parsing Word document..." else "Laying out pages...",
                            color = textColorSecondary
                        )
                    }
                }

                else -> {
                    val res = layoutResult!!
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(canEnterImmersive) {
                                detectTapGestures(
                                    onTap = {
                                        if (canEnterImmersive && !isPinching) {
                                            isImmersive = !isImmersive
                                        }
                                    }
                                )
                            }
                    ) {
                        viewportWidthDp = maxWidth.value
                        viewportHeightDp = maxHeight.value
                        val pw = (docModel?.pageWidthPt ?: 595f).coerceAtLeast(100f)
                        val animatedZoom by animateFloatAsState(
                            targetValue = zoomScale,
                            animationSpec = tween(durationMillis = 150),
                            label = "wordZoom"
                        )
                        val effectiveZoom = if (isPinching) zoomScale else animatedZoom
                        val basePageW = (maxWidth - 24.dp).coerceAtLeast(180.dp)
                        val scaledPageW = basePageW * effectiveZoom

                        var settledZoomForRender by remember { mutableFloatStateOf(zoomScale) }
                        LaunchedEffect(zoomScale, isPinching) {
                            if (!isPinching) {
                                settledZoomForRender = zoomScale
                            }
                        }

                        val density = LocalDensity.current.density
                        val targetScaleRatio = (basePageW.value * settledZoomForRender) / pw
                        val renderScale = ((targetScaleRatio * density).coerceIn(1.2f, 3.2f) * 5f).toInt() / 5f
                        val docCacheKey = remember(activeFile.path, docModel) {
                            "${activeFile.path}#${System.identityHashCode(docModel)}"
                        }
                        val activeMatchPair = if (searchMatches.isNotEmpty()) {
                            searchMatches[currentSearchMatchIdx.coerceIn(0, searchMatches.lastIndex)]
                        } else null

                        // Pre-render adjacent pages in background for smooth scrolling
                        LaunchedEffect(listState.firstVisibleItemIndex, renderScale, docCacheKey, searchQuery, searchCaseSensitive, res, readingTheme, isPinching, showThumbnailOverview) {
                            if (isPinching || showThumbnailOverview) return@LaunchedEffect
                            val cur = listState.firstVisibleItemIndex
                            listOf(cur + 1, cur - 1).forEach { adj ->
                                if (adj in res.pages.indices) {
                                    val adjActive = if (activeMatchPair?.first == adj) activeMatchPair.second else -1
                                    WordPageRenderer.renderPage(
                                        docKey = docCacheKey,
                                        layoutResult = res,
                                        pageIndex = adj,
                                        renderScale = renderScale,
                                        searchQuery = searchQuery,
                                        activeMatchIndexOnPage = adjActive,
                                        readingTheme = readingTheme,
                                        searchCaseSensitive = searchCaseSensitive
                                    )
                                }
                            }
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalScroll(
                                    state = horizontalScrollState,
                                    enabled = zoomScale > 1.01f && !isPinching
                                ),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            itemsIndexed(pages, key = { idx, _ -> idx }) { pIdx, laidOutPage ->
                                val pageW = laidOutPage.pageWidthPt.coerceAtLeast(100f)
                                val pageH = laidOutPage.pageHeightPt.coerceAtLeast(100f)
                                val pageMinH = scaledPageW * (pageH / pageW)
                                val pageScaleRatio = scaledPageW.value / pageW
                                val pageRenderScale = (((basePageW.value * settledZoomForRender / pageW) * density).coerceIn(1.2f, 3.2f) * 5f).toInt() / 5f
                                val pageActiveMatch = if (activeMatchPair?.first == pIdx) activeMatchPair.second else -1
                                val cachedBmp = WordPageRenderer.getCached(
                                    docCacheKey, pIdx, pageRenderScale, searchQuery, pageActiveMatch, readingTheme, searchCaseSensitive
                                )
                                var displayedBmp by remember(docCacheKey, pIdx, readingTheme) { mutableStateOf(cachedBmp) }
                                LaunchedEffect(docCacheKey, pIdx, pageRenderScale, searchQuery, searchCaseSensitive, pageActiveMatch, res, readingTheme) {
                                    val rendered = WordPageRenderer.renderPage(
                                        docKey = docCacheKey,
                                        layoutResult = res,
                                        pageIndex = pIdx,
                                        renderScale = pageRenderScale,
                                        searchQuery = searchQuery,
                                        activeMatchIndexOnPage = pageActiveMatch,
                                        readingTheme = readingTheme,
                                        searchCaseSensitive = searchCaseSensitive
                                    )
                                    if (rendered != null) {
                                        displayedBmp = rendered
                                    }
                                }
                                val pxScale = pageScaleRatio * density
                                val selectionOverlay = remember(textSelection, pIdx, laidOutPage) {
                                    textSelection?.let { WordTextSelectionHelper.computePageOverlay(pIdx, laidOutPage, it) }
                                }
                                val selectionPrimaryColor = MaterialTheme.colorScheme.primary
                                Surface(
                                    modifier = Modifier
                                        .width(scaledPageW)
                                        .height(pageMinH)
                                        .pointerInput(selectionOverlay, pxScale, pIdx, laidOutPage) {
                                            val overlay = selectionOverlay ?: return@pointerInput
                                            if (overlay.startHandle == null && overlay.endHandle == null) return@pointerInput
                                            val hitRadiusPx = 28f * density
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                val startH = overlay.startHandle
                                                val endH = overlay.endHandle
                                                val distStart = startH?.let { h ->
                                                    val hx = h.xPt * pxScale
                                                    val hy = h.bottomYPt * pxScale + 8f * density
                                                    kotlin.math.hypot(down.position.x - hx, down.position.y - hy)
                                                } ?: Float.MAX_VALUE
                                                val distEnd = endH?.let { h ->
                                                    val hx = h.xPt * pxScale
                                                    val hy = h.bottomYPt * pxScale + 8f * density
                                                    kotlin.math.hypot(down.position.x - hx, down.position.y - hy)
                                                } ?: Float.MAX_VALUE

                                                val minDist = minOf(distStart, distEnd)
                                                if (minDist > hitRadiusPx) return@awaitEachGesture

                                                val draggingStart = distStart <= distEnd
                                                val currentSel = textSelection?.normalized() ?: return@awaitEachGesture
                                                val anchorPos = if (draggingStart) currentSel.end else currentSel.start
                                                down.consume()

                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val pressed = event.changes.filter { it.pressed }
                                                    if (pressed.isEmpty() || pressed.size >= 2) break
                                                    val pointer = pressed.first()
                                                    val xPt = (pointer.position.x / pxScale).coerceAtLeast(0f)
                                                    val yPt = ((pointer.position.y - 10f * density) / pxScale).coerceAtLeast(0f)
                                                    val hitPos = WordTextSelectionHelper.hitTestPosition(
                                                        pageIndex = pIdx,
                                                        page = laidOutPage,
                                                        xPt = xPt,
                                                        yPt = yPt
                                                    )
                                                    if (hitPos != null && hitPos != anchorPos) {
                                                        textSelection = WordTextSelection(anchorPos, hitPos).normalized()
                                                    }
                                                    pointer.consume()
                                                }
                                            }
                                        }
                                        .pointerInput(laidOutPage, pageScaleRatio, density, canEnterImmersive, textSelection) {
                                            detectTapGestures(
                                                onLongPress = { tapOffset ->
                                                    if (!isPinching && pxScale > 0f) {
                                                        val xPt = tapOffset.x / pxScale
                                                        val yPt = tapOffset.y / pxScale
                                                        val wordSel = WordTextSelectionHelper.selectWordAt(
                                                            pageIndex = pIdx,
                                                            page = laidOutPage,
                                                            xPt = xPt,
                                                            yPt = yPt
                                                        )
                                                        if (wordSel != null) {
                                                            textSelection = wordSel
                                                            isImmersive = false
                                                        }
                                                    }
                                                },
                                                onDoubleTap = { tapOffset ->
                                                    val oldZoom = zoomScale
                                                    val newZoom = computeWordDoubleTapZoom(oldZoom, lastFitZoomScale)
                                                    zoomScale = newZoom
                                                    if (newZoom > 1.01f && oldZoom > 0f) {
                                                        val scaleChange = newZoom / oldZoom
                                                        val paddingPx = 24f * density
                                                        val viewportWPx = (viewportWidthDp * density).coerceAtLeast(1f)
                                                        val basePageWPx = basePageW.value * density
                                                        val newMaxScrollX = ((basePageWPx * newZoom + paddingPx) - viewportWPx).coerceAtLeast(0f)
                                                        val currentPageWPx = basePageWPx * oldZoom
                                                        val screenTapX = if (oldZoom <= 1.01f) {
                                                            tapOffset.x + ((viewportWPx - currentPageWPx) / 2f)
                                                        } else {
                                                            tapOffset.x + (12f * density) - horizontalScrollState.value.toFloat()
                                                        }
                                                        val targetScrollX = (tapOffset.x * scaleChange + (12f * density) - screenTapX)
                                                            .coerceIn(0f, newMaxScrollX)
                                                        val verticalDelta = tapOffset.y * (scaleChange - 1f)
                                                        scope.launch {
                                                            horizontalScrollState.scrollTo(targetScrollX.roundToInt())
                                                            if (verticalDelta != 0f) {
                                                                listState.scrollBy(verticalDelta)
                                                            }
                                                        }
                                                    } else {
                                                        scope.launch {
                                                            horizontalScrollState.scrollTo(0)
                                                        }
                                                    }
                                                },
                                                onTap = { tapOffset ->
                                                    if (textSelection != null) {
                                                        textSelection = null
                                                        return@detectTapGestures
                                                    }
                                                    val hit = findTappedHyperlink(
                                                        hyperlinks = laidOutPage.hyperlinks,
                                                        tapXPx = tapOffset.x,
                                                        tapYPx = tapOffset.y,
                                                        density = density,
                                                        pageScaleRatio = pageScaleRatio
                                                    )
                                                    if (hit != null) {
                                                        if (!hit.anchor.isNullOrBlank()) {
                                                            val target = res.resolveBookmarkTarget(hit.anchor)
                                                            if (target != null && pages.isNotEmpty()) {
                                                                val targetPageIdx = target.pageIndex.coerceIn(0, pages.lastIndex)
                                                                val scrollOffsetPx = (target.yPt * pageScaleRatio * density).toInt().coerceAtLeast(0)
                                                                scope.launch {
                                                                    listState.animateScrollToItem(targetPageIdx, scrollOffsetPx)
                                                                }
                                                            } else {
                                                                Toast.makeText(context, "Bookmark not found: ${hit.anchor}", Toast.LENGTH_SHORT).show()
                                                            }
                                                        } else if (hit.url.isNotBlank()) {
                                                            runCatching {
                                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(hit.url))
                                                                context.startActivity(intent)
                                                            }.onFailure {
                                                                Toast.makeText(context, "Unable to open link: ${hit.url}", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    } else if (canEnterImmersive && !isPinching) {
                                                        isImmersive = !isImmersive
                                                    }
                                                }
                                            )
                                        },
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(WordPageRenderer.pageBackgroundColor(readingTheme)),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 3.dp
                                ) {
                                    val bmp = displayedBmp
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        if (bmp != null && !bmp.isRecycled) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "Page ${pIdx + 1}",
                                                contentScale = ContentScale.FillBounds,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier.fillMaxSize(),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                            }
                                        }
                                        if (selectionOverlay != null &&
                                            (selectionOverlay.highlightRects.isNotEmpty() ||
                                                selectionOverlay.startHandle != null ||
                                                selectionOverlay.endHandle != null)
                                        ) {
                                            Canvas(modifier = Modifier.fillMaxSize()) {
                                                val highlightColor = selectionPrimaryColor.copy(alpha = 0.28f)
                                                selectionOverlay.highlightRects.forEach { r ->
                                                    drawRect(
                                                        color = highlightColor,
                                                        topLeft = Offset(r.left * pxScale, r.top * pxScale),
                                                        size = Size(
                                                            ((r.right - r.left) * pxScale).coerceAtLeast(2f),
                                                            ((r.bottom - r.top) * pxScale).coerceAtLeast(2f)
                                                        )
                                                    )
                                                }
                                                val handleRadius = 7.dp.toPx()
                                                val caretStroke = 2.dp.toPx()
                                                listOfNotNull(
                                                    selectionOverlay.startHandle,
                                                    selectionOverlay.endHandle
                                                ).forEach { handle ->
                                                    val hx = handle.xPt * pxScale
                                                    val hTop = handle.topYPt * pxScale
                                                    val hBottom = handle.bottomYPt * pxScale
                                                    drawLine(
                                                        color = selectionPrimaryColor,
                                                        start = Offset(hx, hTop),
                                                        end = Offset(hx, hBottom),
                                                        strokeWidth = caretStroke
                                                    )
                                                    val center = Offset(hx, hBottom + handleRadius)
                                                    drawCircle(
                                                        color = selectionPrimaryColor,
                                                        radius = handleRadius,
                                                        center = center
                                                    )
                                                    drawCircle(
                                                        color = Color.White,
                                                        radius = handleRadius,
                                                        center = center,
                                                        style = Stroke(width = 1.5.dp.toPx())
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

            androidx.compose.animation.AnimatedVisibility(
                visible = textSelection != null && !textSelection!!.isEmpty && !isLoading && errorMessage == null,
                enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        TextButton(
                            onClick = {
                                val sel = textSelection ?: return@TextButton
                                val copied = WordTextSelectionHelper.extractSelectedText(pages, sel)
                                if (copied.isNotEmpty()) {
                                    clipboardManager.setText(AnnotatedString(copied))
                                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                }
                                textSelection = null
                            }
                        ) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy")
                        }
                        TextButton(
                            onClick = {
                                val all = WordTextSelectionHelper.selectAll(pages)
                                if (all != null) {
                                    textSelection = all
                                }
                            }
                        ) {
                            Icon(
                                Icons.Default.SelectAll,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Select All")
                        }
                        TextButton(
                            onClick = { textSelection = null }
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Deselect")
                        }
                    }
                }
            }

            if (isExportingPdf) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black.copy(alpha = 0.35f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Card(shape = RoundedCornerShape(16.dp)) {
                            Row(
                                modifier = Modifier.padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text("Converting to PDF...")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDocInfoDialog) {
        val df = DecimalFormat("#,##0.#")
        val kb = activeFile.length() / 1024.0
        val sizeStr = if (kb >= 1024.0) "${df.format(kb / 1024.0)} MB" else "${df.format(kb)} KB"
        val dateStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(activeFile.lastModified()))
        AlertDialog(
            onDismissRequest = { showDocInfoDialog = false },
            title = { Text("File Information") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${activeFile.name}")
                    Text("Format: ${if (docModel?.isLegacyDoc == true) "Microsoft Word 97-2003 (.doc)" else "Word Document (.docx)"}")
                    Text("Size: $sizeStr")
                    Text("Modified: $dateStr")
                    Text("Location: ${activeFile.parent ?: ""}")
                }
            },
            confirmButton = {
                TextButton(onClick = { showDocInfoDialog = false }) { Text("Close") }
            }
        )
    }

    if (showDocPropertiesDialog) {
        val m = docModel
        val pw = (m?.pageWidthPt ?: 595f).toInt()
        val ph = (m?.pageHeightPt ?: 842f).toInt()
        val orient = if (pw > ph) "Landscape" else "Portrait"
        val blocks = m?.blocks ?: emptyList()
        val paraCount = blocks.count { it is WordBlock.Paragraph }
        val tableCount = blocks.count { it is WordBlock.Table }
        val imgCount = blocks.count { it is WordBlock.Image }
        val bytes = activeFile.length()
        val sizeStr = if (bytes >= 1024 * 1024) String.format(Locale.US, "%.2f MB", bytes / (1024f * 1024f)) else String.format(Locale.US, "%.1f KB", bytes / 1024f)
        val fileTypeStr = if (m?.isLegacyDoc == true) "Microsoft Word 97-2003 (.doc)" else "Word Document (.docx)"
        val (wordCount, charCount) = remember(blocks) {
            var words = 0
            var chars = 0
            fun countParagraph(p: WordBlock.Paragraph) {
                val t = p.plainText()
                chars += t.length
                val trimmed = t.trim()
                if (trimmed.isNotEmpty()) {
                    words += trimmed.split(Regex("\\s+")).size
                }
            }
            fun countTable(tbl: WordBlock.Table) {
                tbl.rows.forEach { r ->
                    r.cells.forEach { c ->
                        c.paragraphs.forEach { countParagraph(it) }
                        c.nestedTables.forEach { countTable(it) }
                    }
                }
            }
            blocks.forEach { b ->
                when (b) {
                    is WordBlock.Paragraph -> countParagraph(b)
                    is WordBlock.Table -> countTable(b)
                    is WordBlock.TextBox -> b.paragraphs.forEach { countParagraph(it) }
                    else -> Unit
                }
            }
            words to chars
        }
        AlertDialog(
            onDismissRequest = { showDocPropertiesDialog = false },
            title = { Text("Document Properties") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("File Name: ${activeFile.name}")
                    Text("File Type: $fileTypeStr")
                    Text("File Size: $sizeStr")
                    Text("Title: ${m?.title ?: activeFile.nameWithoutExtension}")
                    if (!m?.author.isNullOrBlank()) Text("Author: ${m?.author}")
                    if (!m?.subject.isNullOrBlank()) Text("Subject: ${m?.subject}")
                    Text("Pages: ${pages.size}")
                    Text("Words: $wordCount | Characters: $charCount")
                    Text("Content: $paraCount paragraphs, $tableCount tables, $imgCount images")
                    Text("Page Size: ${pw} × ${ph} pt ($orient)")
                    Text("Margins (L/R/T/B): ${m?.marginLeftPt?.toInt() ?: 54}/${m?.marginRightPt?.toInt() ?: 54}/${m?.marginTopPt?.toInt() ?: 54}/${m?.marginBottomPt?.toInt() ?: 54} pt")
                }
            },
            confirmButton = {
                TextButton(onClick = { showDocPropertiesDialog = false }) { Text("Close") }
            }
        )
    }

    if (showThumbnailOverview && layoutResult != null && pages.isNotEmpty()) {
        val res = layoutResult!!
        val currentPageIndex = listState.firstVisibleItemIndex.coerceIn(0, pages.lastIndex)
        val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = currentPageIndex)
        val thumbDocKey = remember(activeFile.path, docModel) {
            "${activeFile.path}#${System.identityHashCode(docModel)}"
        }
        LaunchedEffect(showThumbnailOverview) {
            gridState.scrollToItem(currentPageIndex)
        }
        DisposableEffect(Unit) {
            onDispose {
                WordPageRenderer.clearThumbnails()
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showThumbnailOverview = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f)
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Page Overview",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${pages.size} pages · Current: Page ${currentPageIndex + 1}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { showThumbnailOverview = false }) {
                        Icon(Icons.Default.Close, contentDescription = "Close Page Overview")
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 132.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    gridItemsIndexed(pages, key = { idx, _ -> idx }) { pIdx, page ->
                        val isCurrent = pIdx == currentPageIndex
                        val aspectRatio = (page.pageWidthPt.coerceAtLeast(100f) / page.pageHeightPt.coerceAtLeast(100f))
                            .coerceIn(0.45f, 2.2f)
                        val cachedThumb = WordPageRenderer.getCachedThumbnail(
                            docKey = thumbDocKey,
                            pageIndex = pIdx,
                            thumbnailScale = 0.35f,
                            readingTheme = readingTheme
                        )
                        var thumbBmp by remember(thumbDocKey, pIdx, readingTheme) { mutableStateOf(cachedThumb) }
                        LaunchedEffect(thumbDocKey, pIdx, readingTheme, res) {
                            val rendered = WordPageRenderer.renderThumbnail(
                                docKey = thumbDocKey,
                                layoutResult = res,
                                pageIndex = pIdx,
                                thumbnailScale = 0.35f,
                                readingTheme = readingTheme
                            )
                            if (rendered != null) {
                                thumbBmp = rendered
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    showThumbnailOverview = false
                                    scope.launch {
                                        listState.scrollToItem(pIdx)
                                    }
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            },
                            border = BorderStroke(
                                width = if (isCurrent) 2.5.dp else 1.dp,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(aspectRatio),
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(WordPageRenderer.pageBackgroundColor(readingTheme)),
                                    shadowElevation = 2.dp
                                ) {
                                    val bmp = thumbBmp
                                    if (bmp != null && !bmp.isRecycled) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Thumbnail Page ${pIdx + 1}",
                                            contentScale = ContentScale.FillBounds,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = if (isCurrent) "Page ${pIdx + 1} · Current" else "Page ${pIdx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOutlineSheet) {
        val outline = layoutResult?.outline ?: emptyList()
        ModalBottomSheet(
            onDismissRequest = { showOutlineSheet = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Document Outline",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                HorizontalDivider()
                if (outline.isEmpty()) {
                    Text(
                        text = "No headings found in this document.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(outline) { _, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        showOutlineSheet = false
                                        scope.launch {
                                            listState.animateScrollToItem(entry.pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
                                        }
                                    }
                                    .padding(
                                        start = ((entry.headingLevel - 1) * 14 + 8).dp,
                                        end = 8.dp,
                                        top = 8.dp,
                                        bottom = 8.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = entry.title,
                                    style = if (entry.headingLevel == 1) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (entry.headingLevel <= 2) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Page ${entry.pageIndex + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showJumpToPageDialog) {
        var pageInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showJumpToPageDialog = false },
            title = { Text("Go to Page (1 - ${pages.size})") },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { ch -> pageInput = ch.filter { it.isDigit() } },
                    label = { Text("Page number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = pageInput.toIntOrNull()
                        if (target != null && target in 1..pages.size) {
                            showJumpToPageDialog = false
                            scope.launch { listState.animateScrollToItem(target - 1) }
                        } else {
                            Toast.makeText(context, "Enter page between 1 and ${pages.size}", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text("Go") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpToPageDialog = false }) { Text("Cancel") }
            }
        )
    }
}

internal const val WORD_ZOOM_MIN = 0.5f
internal const val WORD_ZOOM_MAX = 3.0f
internal const val WORD_DOUBLE_TAP_ZOOM = 2.0f

internal data class PinchZoomUpdate(
    val newZoom: Float,
    val scrollDeltaX: Float,
    val scrollDeltaY: Float
)

internal fun clampWordZoom(zoom: Float): Float =
    zoom.coerceIn(WORD_ZOOM_MIN, WORD_ZOOM_MAX)

internal fun computeWordDoubleTapZoom(currentZoom: Float, lastFitZoom: Float): Float =
    if (currentZoom > 1.15f) clampWordZoom(lastFitZoom) else WORD_DOUBLE_TAP_ZOOM

internal fun computePinchZoomUpdate(
    currentZoom: Float,
    zoomFactor: Float,
    currentScrollX: Float,
    centroidX: Float,
    centroidY: Float,
    viewportWidthPx: Float,
    basePageWidthPx: Float,
    horizontalPaddingPx: Float
): PinchZoomUpdate {
    val safeCurrent = currentZoom.coerceAtLeast(WORD_ZOOM_MIN)
    val newZoom = clampWordZoom(safeCurrent * zoomFactor)
    if (newZoom == safeCurrent) {
        return PinchZoomUpdate(newZoom = newZoom, scrollDeltaX = 0f, scrollDeltaY = 0f)
    }
    val scaleChange = newZoom / safeCurrent
    val maxScrollX = ((basePageWidthPx * newZoom + horizontalPaddingPx) - viewportWidthPx).coerceAtLeast(0f)
    val targetScrollX = if (newZoom > 1.01f) {
        ((currentScrollX + centroidX) * scaleChange - centroidX).coerceIn(0f, maxScrollX)
    } else {
        0f
    }
    val scrollDeltaX = targetScrollX - currentScrollX
    val scrollDeltaY = centroidY * (scaleChange - 1f)
    return PinchZoomUpdate(
        newZoom = newZoom,
        scrollDeltaX = scrollDeltaX,
        scrollDeltaY = scrollDeltaY
    )
}

internal fun computeScrubberPageIndex(rawSliderValue: Float, pageCount: Int): Int {
    if (pageCount <= 1) return 0
    return rawSliderValue.roundToInt().coerceIn(0, pageCount - 1)
}

internal fun findTappedHyperlink(
    hyperlinks: List<WordLayoutEngine.LaidOutHyperlink>,
    tapXPx: Float,
    tapYPx: Float,
    density: Float,
    pageScaleRatio: Float
): WordLayoutEngine.LaidOutHyperlink? {
    if (hyperlinks.isEmpty() || density <= 0f || pageScaleRatio <= 0f) return null
    val xPt = tapXPx / density / pageScaleRatio
    val yPt = tapYPx / density / pageScaleRatio
    return hyperlinks.firstOrNull { link ->
        xPt in (link.xPt - 4f)..(link.xPt + link.widthPt + 4f) &&
            yPt in (link.yPt - 4f)..(link.yPt + link.heightPt + 4f)
    }
}

private fun openWordWithExternalApp(context: android.content.Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val mime = if (file.extension.equals("doc", ignoreCase = true)) {
            "application/msword"
        } else {
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open With"))
    }.onFailure {
        Toast.makeText(context, "No compatible app found to open this file.", Toast.LENGTH_SHORT).show()
    }
}

private fun printWordPdfFile(context: android.content.Context, pdfFile: File, jobName: String) {
    val printManager = context.getSystemService(android.content.Context.PRINT_SERVICE) as? android.print.PrintManager ?: return
    val adapter = object : android.print.PrintDocumentAdapter() {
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

private fun shareWordFile(context: android.content.Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val mime = if (file.extension.equals("doc", ignoreCase = true)) {
            "application/msword"
        } else {
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Word Document"))
    }
}
