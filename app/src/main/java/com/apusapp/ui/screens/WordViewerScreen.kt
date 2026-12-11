package com.apusapp.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.apusapp.convert.WordToPdfConverter
import com.apusapp.ui.components.CommonFileNameDialog
import com.apusapp.utils.FavoritesManager
import com.apusapp.utils.StorageLocationManager
import com.apusapp.word.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var activeFile by remember(file.path) { mutableStateOf(file) }
    var docModel by remember(activeFile.path) { mutableStateOf<WordDocumentModel?>(null) }
    var editableBlocks by remember(activeFile.path) { mutableStateOf<List<WordBlock>>(emptyList()) }
    var isLoading by remember(activeFile.path) { mutableStateOf(true) }
    var errorMessage by remember(activeFile.path) { mutableStateOf<String?>(null) }

    var isEditMode by remember { mutableStateOf(false) }
    var hasUnsavedEdits by remember { mutableStateOf(false) }
    var selectedBlockIndex by remember { mutableStateOf<Int?>(null) }

    var isDarkTheme by remember { mutableStateOf(false) }
    var zoomScale by rememberSaveable { mutableFloatStateOf(1f) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var currentSearchMatchIdx by remember { mutableIntStateOf(0) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showOutlineSheet by remember { mutableStateOf(false) }
    var showDocInfoDialog by remember { mutableStateOf(false) }
    var showDocPropertiesDialog by remember { mutableStateOf(false) }
    var showJumpToPageDialog by remember { mutableStateOf(false) }
    var showSaveOverwriteConfirm by remember { mutableStateOf(false) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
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
        val res = WordDocumentRepository.loadWordDocument(readableFile)
        res.fold(
            onSuccess = { loaded ->
                docModel = loaded
                editableBlocks = loaded.blocks
                hasUnsavedEdits = false
                isLoading = false
            },
            onFailure = { err ->
                errorMessage = err.localizedMessage ?: "Failed to open Word document."
                isLoading = false
            }
        )
    }

    val imageInsertLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val bytes = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    val w = bmp?.width?.toFloat() ?: 320f
                    val h = bmp?.height?.toFloat() ?: 200f
                    val maxW = 420f
                    val sc = if (w > maxW) maxW / w else 1f
                    bmp?.recycle()
                    val imgBlock = WordBlock.Image(
                        imageBytes = bytes,
                        extension = "png",
                        widthPt = w * sc,
                        heightPt = h * sc
                    )
                    withContext(Dispatchers.Main) {
                        val insertAt = ((selectedBlockIndex ?: editableBlocks.lastIndex) + 1)
                            .coerceIn(0, editableBlocks.size)
                        editableBlocks = editableBlocks.toMutableList().apply { add(insertAt, imgBlock) }
                        hasUnsavedEdits = true
                    }
                }
            }
        }
    }

    DisposableEffect(activeFile.path) {
        onDispose {
            WordPageRenderer.clearAll()
        }
    }

    // True metric pagination using StaticLayout and font metrics
    val layoutResult by produceState<WordLayoutEngine.WordLayoutResult?>(
        initialValue = null,
        key1 = docModel,
        key2 = editableBlocks
    ) {
        val model = docModel
        if (model == null) {
            value = null
        } else {
            val updatedDoc = if (model.blocks === editableBlocks) model else model.copy(blocks = editableBlocks)
            value = withContext(Dispatchers.Default) {
                WordLayoutEngine.layout(updatedDoc)
            }
        }
    }
    val pages = layoutResult?.pages ?: emptyList()

    val searchMatches = remember(pages, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) emptyList()
        else buildList {
            pages.forEachIndexed { pIdx, laidOutPage ->
                val txt = laidOutPage.searchableText
                var idx = 0
                var matchOnPage = 0
                while (true) {
                    val found = txt.indexOf(q, startIndex = idx, ignoreCase = true)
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

    fun updateSelectedParagraph(transform: (WordBlock.Paragraph) -> WordBlock.Paragraph) {
        val idx = selectedBlockIndex ?: return
        val current = editableBlocks.getOrNull(idx) as? WordBlock.Paragraph ?: return
        editableBlocks = editableBlocks.toMutableList().apply {
            set(idx, transform(current))
        }
        hasUnsavedEdits = true
    }

    fun saveToTarget(destFile: File, overwriteOriginal: Boolean) {
        val model = docModel ?: return
        scope.launch {
            val updated = model.copy(blocks = editableBlocks, title = destFile.nameWithoutExtension)
            if (overwriteOriginal) {
                val temp = File(context.cacheDir, "word_save_${System.currentTimeMillis()}.docx")
                val res = DocxWriter.writeDocx(updated, temp)
                if (res.isSuccess) {
                    val savedOk = withContext(Dispatchers.IO) {
                        var ok = false
                        if (destFile.exists() && destFile.canWrite()) {
                            runCatching {
                                temp.copyTo(destFile, overwrite = true)
                                ok = true
                            }
                        }
                        if (!ok && sourceUri != null) {
                            runCatching {
                                val os = context.contentResolver.openOutputStream(sourceUri, "wt")
                                    ?: context.contentResolver.openOutputStream(sourceUri, "w")
                                os?.use { out ->
                                    temp.inputStream().use { inp -> inp.copyTo(out) }
                                    ok = true
                                }
                            }
                        }
                        temp.delete()
                        ok
                    }
                    if (savedOk) {
                        hasUnsavedEdits = false
                        onLibraryUpdated()
                        Toast.makeText(context, "Saved ${destFile.name}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Read-only file. Use Save As to save a copy.", Toast.LENGTH_LONG).show()
                        showSaveAsDialog = true
                    }
                } else {
                    Toast.makeText(context, "Save failed: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                }
            } else {
                val temp = File(context.cacheDir, "word_saveas_${System.currentTimeMillis()}.docx")
                val res = DocxWriter.writeDocx(updated, temp)
                if (res.isSuccess) {
                    val saved = withContext(Dispatchers.IO) {
                        val out = StorageLocationManager.saveDocumentToStorage(
                            context = context,
                            sourceFile = temp,
                            outputFileName = destFile.name,
                            extension = "docx",
                            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                        )
                        temp.delete()
                        out
                    }
                    activeFile = saved
                    hasUnsavedEdits = false
                    onLibraryUpdated()
                    Toast.makeText(context, "Saved as ${saved.name}", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Save failed: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    BackHandler {
        when {
            showOutlineSheet -> showOutlineSheet = false
            isSearchActive -> {
                isSearchActive = false
                searchQuery = ""
            }
            isEditMode -> isEditMode = false
            else -> onBack()
        }
    }

    val bgColor = if (isDarkTheme) Color(0xFF111318) else Color(0xFFF3F4F6)
    val pageColor = if (isDarkTheme) Color(0xFF1E222A) else Color.White
    val textColorPrimary = if (isDarkTheme) Color(0xFFE5E7EB) else Color(0xFF111827)
    val textColorSecondary = if (isDarkTheme) Color(0xFF9CA3AF) else Color(0xFF6B7280)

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
                                    text = { Text("Save") },
                                    leadingIcon = { Icon(Icons.Outlined.Save, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        if (docModel?.isLegacyDoc == true) {
                                            showSaveAsDialog = true
                                        } else {
                                            showSaveOverwriteConfirm = true
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Save As") },
                                    leadingIcon = { Icon(Icons.Outlined.SaveAs, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showSaveAsDialog = true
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
                                            val updated = model.copy(blocks = editableBlocks)
                                            val res = WordToPdfConverter.convertModelToPdf(context, updated, saveToStorage = false)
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
                                            val updated = model.copy(blocks = editableBlocks)
                                            val res = WordToPdfConverter.convertModelToPdf(context, updated, saveToStorage = false)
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
                                    text = { Text(if (isDarkTheme) "Light Reading Theme" else "Dark Reading Theme") },
                                    leadingIcon = { Icon(if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        isDarkTheme = !isDarkTheme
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

                // Edit Mode Formatting Toolbar
                AnimatedVisibility(visible = isEditMode && docModel != null) {
                    val activePara = selectedBlockIndex?.let { editableBlocks.getOrNull(it) as? WordBlock.Paragraph }
                    val firstRun = activePara?.runs?.firstOrNull()
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = 3.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(onClick = {
                                updateSelectedParagraph { p ->
                                    val targetBold = !(firstRun?.isBold ?: false)
                                    p.copy(runs = p.runs.map { it.copy(isBold = targetBold) })
                                }
                            }) {
                                Icon(Icons.Outlined.FormatBold, contentDescription = "Bold")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p ->
                                    val targetItalic = !(firstRun?.isItalic ?: false)
                                    p.copy(runs = p.runs.map { it.copy(isItalic = targetItalic) })
                                }
                            }) {
                                Icon(Icons.Outlined.FormatItalic, contentDescription = "Italic")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p ->
                                    val targetU = !(firstRun?.isUnderline ?: false)
                                    p.copy(runs = p.runs.map { it.copy(isUnderline = targetU) })
                                }
                            }) {
                                Icon(Icons.Outlined.FormatUnderlined, contentDescription = "Underline")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p ->
                                    p.copy(runs = p.runs.map { it.copy(fontSizeSp = (it.fontSizeSp - 1f).coerceAtLeast(9f)) })
                                }
                            }) {
                                Icon(Icons.Outlined.TextDecrease, contentDescription = "Decrease Font")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p ->
                                    p.copy(runs = p.runs.map { it.copy(fontSizeSp = (it.fontSizeSp + 1f).coerceAtMost(28f)) })
                                }
                            }) {
                                Icon(Icons.Outlined.TextIncrease, contentDescription = "Increase Font")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p -> p.copy(alignment = WordAlignment.LEFT) }
                            }) {
                                Icon(Icons.AutoMirrored.Outlined.FormatAlignLeft, contentDescription = "Align Left")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p -> p.copy(alignment = WordAlignment.CENTER) }
                            }) {
                                Icon(Icons.Outlined.FormatAlignCenter, contentDescription = "Align Center")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p -> p.copy(alignment = WordAlignment.RIGHT) }
                            }) {
                                Icon(Icons.AutoMirrored.Outlined.FormatAlignRight, contentDescription = "Align Right")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p ->
                                    val next = if (p.listType == WordListType.BULLET) WordListType.NONE else WordListType.BULLET
                                    p.copy(listType = next)
                                }
                            }) {
                                Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = "Bullet List")
                            }
                            IconButton(onClick = {
                                updateSelectedParagraph { p ->
                                    val next = if (p.listType == WordListType.NUMBERED) WordListType.NONE else WordListType.NUMBERED
                                    p.copy(listType = next)
                                }
                            }) {
                                Icon(Icons.Outlined.FormatListNumbered, contentDescription = "Numbered List")
                            }
                            FilledTonalButton(
                                onClick = {
                                    val newPara = WordBlock.Paragraph(runs = listOf(WordTextRun(text = "New paragraph")))
                                    val insertAt = ((selectedBlockIndex ?: editableBlocks.lastIndex) + 1)
                                        .coerceIn(0, editableBlocks.size)
                                    editableBlocks = editableBlocks.toMutableList().apply { add(insertAt, newPara) }
                                    selectedBlockIndex = insertAt
                                    hasUnsavedEdits = true
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("+ Paragraph", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { imageInsertLauncher.launch(arrayOf("image/*")) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("+ Image", fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    if (docModel?.isLegacyDoc == true) {
                                        showSaveAsDialog = true
                                    } else {
                                        showSaveOverwriteConfirm = true
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(if (docModel?.isLegacyDoc == true) "Save As DOCX" else "Save", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (!isLoading && errorMessage == null && pages.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    tonalElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val visiblePage = (listState.firstVisibleItemIndex + 1).coerceIn(1, pages.size)
                        Surface(
                            onClick = { showJumpToPageDialog = true },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ) {
                            Text(
                                text = "Page $visiblePage of ${pages.size}" + if (hasUnsavedEdits) " • Unsaved" else "",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            TextButton(
                                onClick = { zoomScale = 1f },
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
                                    zoomScale = (targetH / naturalH).coerceIn(0.5f, 1.0f)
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
                                    zoomScale = (actualDp / baseW).coerceIn(0.5f, 3.0f)
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Actual", fontSize = 11.sp)
                            }
                            IconButton(
                                onClick = { zoomScale = (zoomScale - 0.15f).coerceAtLeast(0.5f) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom Out", modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "${(zoomScale * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.clickable { zoomScale = 1f }
                            )
                            IconButton(
                                onClick = { zoomScale = (zoomScale + 0.15f).coerceAtMost(3.0f) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom In", modifier = Modifier.size(18.dp))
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
            .pointerInput(isEditMode) {
                if (!isEditMode) {
                    awaitEachGesture {
                        var prevSpan = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                val centroid = pressed.fold(androidx.compose.ui.geometry.Offset.Zero) { acc, c -> acc + c.position } / pressed.size.toFloat()
                                val span = pressed.fold(0f) { acc, c -> acc + (c.position - centroid).getDistance() } / pressed.size.toFloat()
                                if (prevSpan > 8f && span > 8f) {
                                    val factor = span / prevSpan
                                    zoomScale = (zoomScale * factor).coerceIn(0.5f, 3.0f)
                                }
                                prevSpan = span
                                pressed.forEach { it.consume() }
                            } else {
                                prevSpan = 0f
                            }
                        }
                    }
                }
            }
        ) {
            when {
                isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("Loading Word document...", color = textColorSecondary)
                    }
                }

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

                else -> {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        viewportWidthDp = maxWidth.value
                        viewportHeightDp = maxHeight.value
                        val pw = (docModel?.pageWidthPt ?: 595f).coerceAtLeast(100f)
                        val ph = (docModel?.pageHeightPt ?: 842f).coerceAtLeast(100f)
                        val animatedZoom by animateFloatAsState(
                            targetValue = zoomScale,
                            animationSpec = tween(durationMillis = 150),
                            label = "wordZoom"
                        )
                        val basePageW = (maxWidth - 24.dp).coerceAtLeast(180.dp)
                        val scaledPageW = basePageW * animatedZoom
                        val minPageH = scaledPageW * (ph / pw)
                        val scaleRatio = scaledPageW.value / pw
                        val padLeft = ((docModel?.marginLeftPt ?: 54f) * scaleRatio).coerceIn(10f, 96f).dp
                        val padRight = ((docModel?.marginRightPt ?: 54f) * scaleRatio).coerceIn(10f, 96f).dp
                        val padTop = ((docModel?.marginTopPt ?: 54f) * scaleRatio).coerceIn(10f, 96f).dp
                        val padBottom = ((docModel?.marginBottomPt ?: 54f) * scaleRatio).coerceIn(10f, 96f).dp

                        val density = LocalDensity.current.density
                        val targetScaleRatio = (basePageW.value * zoomScale) / pw
                        val renderScale = ((targetScaleRatio * density).coerceIn(1.2f, 3.2f) * 5f).toInt() / 5f
                        val docCacheKey = remember(activeFile.path, editableBlocks.hashCode()) {
                            "${activeFile.path}#${editableBlocks.hashCode()}"
                        }
                        val activeMatchPair = if (searchMatches.isNotEmpty()) {
                            searchMatches[currentSearchMatchIdx.coerceIn(0, searchMatches.lastIndex)]
                        } else null

                        // Pre-render adjacent pages in background for smooth scrolling
                        LaunchedEffect(listState.firstVisibleItemIndex, renderScale, docCacheKey, searchQuery, layoutResult) {
                            val res = layoutResult ?: return@LaunchedEffect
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
                                        activeMatchIndexOnPage = adjActive
                                    )
                                }
                            }
                        }

                        SelectionContainer {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (zoomScale > 1.01f) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                                    ),
                                contentPadding = PaddingValues(12.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                itemsIndexed(pages, key = { idx, _ -> idx }) { pIdx, laidOutPage ->
                                    if (!isEditMode && layoutResult != null) {
                                        val res = layoutResult!!
                                        val pageW = laidOutPage.pageWidthPt.coerceAtLeast(100f)
                                        val pageH = laidOutPage.pageHeightPt.coerceAtLeast(100f)
                                        val pageMinH = scaledPageW * (pageH / pageW)
                                        val pageScaleRatio = scaledPageW.value / pageW
                                        val pageRenderScale = (((basePageW.value * zoomScale / pageW) * density).coerceIn(1.2f, 3.2f) * 5f).toInt() / 5f
                                        val pageActiveMatch = if (activeMatchPair?.first == pIdx) activeMatchPair.second else -1
                                        val cachedBmp = WordPageRenderer.getCached(
                                            docCacheKey, pIdx, pageRenderScale, searchQuery, pageActiveMatch
                                        )
                                        var displayedBmp by remember(docCacheKey, pIdx) { mutableStateOf(cachedBmp) }
                                        LaunchedEffect(docCacheKey, pIdx, pageRenderScale, searchQuery, pageActiveMatch, res) {
                                            val rendered = WordPageRenderer.renderPage(
                                                docKey = docCacheKey,
                                                layoutResult = res,
                                                pageIndex = pIdx,
                                                renderScale = pageRenderScale,
                                                searchQuery = searchQuery,
                                                activeMatchIndexOnPage = pageActiveMatch
                                            )
                                            if (rendered != null) {
                                                displayedBmp = rendered
                                            }
                                        }
                                        Surface(
                                            modifier = Modifier
                                                .width(scaledPageW)
                                                .height(pageMinH)
                                                .pointerInput(laidOutPage, pageScaleRatio, density) {
                                                    detectTapGestures(
                                                        onDoubleTap = {
                                                            zoomScale = if (zoomScale > 1.15f) 1f else 2.0f
                                                        },
                                                        onTap = { tapOffset ->
                                                            if (laidOutPage.hyperlinks.isNotEmpty() && pageScaleRatio > 0f) {
                                                                val xPt = tapOffset.x / density / pageScaleRatio
                                                                val yPt = tapOffset.y / density / pageScaleRatio
                                                                val hit = laidOutPage.hyperlinks.firstOrNull { link ->
                                                                    xPt in (link.xPt - 4f)..(link.xPt + link.widthPt + 4f) &&
                                                                        yPt in (link.yPt - 4f)..(link.yPt + link.heightPt + 4f)
                                                                }
                                                                if (hit != null) {
                                                                    runCatching {
                                                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(hit.url))
                                                                        context.startActivity(intent)
                                                                    }.onFailure {
                                                                        Toast.makeText(context, "Unable to open link: ${hit.url}", Toast.LENGTH_SHORT).show()
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    )
                                                },
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color.White,
                                            tonalElevation = 0.dp,
                                            shadowElevation = 3.dp
                                        ) {
                                            val bmp = displayedBmp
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
                                        }
                                    } else {
                                    val pageBlocks = remember(laidOutPage) {
                                        laidOutPage.elements.mapNotNull { el ->
                                            when (el) {
                                                is WordLayoutEngine.LaidOutElement.Paragraph -> el.block
                                                is WordLayoutEngine.LaidOutElement.Image -> el.block
                                                is WordLayoutEngine.LaidOutElement.Table -> el.block
                                            }
                                        }.distinctBy { it.id }
                                    }
                                    Surface(
                                        modifier = Modifier
                                            .width(scaledPageW)
                                            .heightIn(min = minPageH),
                                        shape = RoundedCornerShape(8.dp),
                                        color = pageColor,
                                        border = docModel?.pageBorderColorArgb?.let {
                                            BorderStroke(1.2.dp, Color(it))
                                        },
                                        tonalElevation = 0.dp,
                                        shadowElevation = 3.dp
                                    ) {
                                        Box(modifier = Modifier.fillMaxWidth()) {
                                            if (!docModel?.watermarkText.isNullOrBlank()) {
                                                Text(
                                                    text = docModel!!.watermarkText,
                                                    fontSize = (34f * zoomScale).sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = textColorSecondary.copy(alpha = 0.14f),
                                                    modifier = Modifier
                                                        .align(Alignment.Center)
                                                        .rotate(-35f)
                                                )
                                            }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = padLeft, end = padRight, top = padTop, bottom = padBottom),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                        if (docModel?.headerText?.isNotBlank() == true) {
                                            Text(
                                                text = docModel!!.headerText,
                                                fontSize = 10.sp,
                                                color = textColorSecondary,
                                                modifier = Modifier.fillMaxWidth(),
                                                textAlign = TextAlign.Center
                                            )
                                        }

                                        var numberedIndex = 1
                                        pageBlocks.forEach { block ->
                                            val globalIdx = editableBlocks.indexOfFirst { it.id == block.id }
                                            when (block) {
                                                is WordBlock.Paragraph -> {
                                                    if (block.listType != WordListType.NUMBERED) numberedIndex = 1
                                                    val prefix = when (block.listType) {
                                                        WordListType.BULLET -> "•  "
                                                        WordListType.NUMBERED -> "${numberedIndex++}.  "
                                                        WordListType.NONE -> ""
                                                    }
                                                    val isSelected = isEditMode && selectedBlockIndex == globalIdx
                                                    val textAlign = when (block.alignment) {
                                                        WordAlignment.CENTER -> TextAlign.Center
                                                        WordAlignment.RIGHT -> TextAlign.End
                                                        WordAlignment.JUSTIFY -> TextAlign.Justify
                                                        WordAlignment.LEFT -> TextAlign.Start
                                                    }

                                                    if (isSelected) {
                                                        Column(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                                                .padding(8.dp),
                                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            var draftText by remember(block.id) { mutableStateOf(block.plainText()) }
                                                            OutlinedTextField(
                                                                value = draftText,
                                                                onValueChange = { newText ->
                                                                    draftText = newText
                                                                    updateSelectedParagraph { p ->
                                                                        p.copy(runs = updateRunsPreservingStyles(p.runs, newText))
                                                                    }
                                                                },
                                                                modifier = Modifier.fillMaxWidth(),
                                                                label = { Text("Edit Paragraph") }
                                                            )
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.End
                                                            ) {
                                                                TextButton(
                                                                    onClick = {
                                                                        if (globalIdx in editableBlocks.indices) {
                                                                            editableBlocks = editableBlocks.toMutableList().apply { removeAt(globalIdx) }
                                                                            selectedBlockIndex = null
                                                                            hasUnsavedEdits = true
                                                                        }
                                                                    }
                                                                ) {
                                                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                                                }
                                                                TextButton(onClick = { selectedBlockIndex = null }) {
                                                                    Text("Done")
                                                                }
                                                            }
                                                        }
                                                    } else {
                                                        val annotated = buildWordAnnotatedString(
                                                            prefix = prefix,
                                                            block = block,
                                                            zoomScale = zoomScale,
                                                            isDarkTheme = isDarkTheme,
                                                            defaultColor = textColorPrimary,
                                                            searchQuery = searchQuery
                                                        )
                                                        val maxFontSp = block.runs.maxOfOrNull { it.fontSizeSp } ?: 12f
                                                        val paraBg = if (!isDarkTheme && block.backgroundColorArgb != null) Color(block.backgroundColorArgb) else Color.Transparent
                                                        val indentMod = Modifier.padding(
                                                            start = (block.listLevel * 12f + block.indentLeftPt).coerceAtLeast(0f).dp,
                                                            end = block.indentRightPt.coerceAtLeast(0f).dp,
                                                            top = block.spaceBeforePt.dp,
                                                            bottom = block.spaceAfterPt.dp
                                                        )
                                                        Text(
                                                            text = annotated,
                                                            textAlign = textAlign,
                                                            lineHeight = (maxFontSp * block.lineSpacingMultiplier * zoomScale).sp,
                                                            style = LocalTextStyle.current.copy(
                                                                textIndent = if (block.firstLineIndentPt > 0f) {
                                                                    TextIndent(firstLine = (block.firstLineIndentPt * zoomScale).sp)
                                                                } else {
                                                                    TextIndent.None
                                                                }
                                                            ),
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .background(paraBg)
                                                                .then(indentMod)
                                                                .then(
                                                                    if (isEditMode && globalIdx >= 0) {
                                                                        Modifier.clickable { selectedBlockIndex = globalIdx }
                                                                    } else Modifier
                                                                )
                                                        )
                                                    }
                                                }

                                                is WordBlock.Table -> {
                                                    numberedIndex = 1
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .horizontalScroll(rememberScrollState())
                                                            .padding(vertical = 6.dp)
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.border(
                                                                1.dp,
                                                                if (isDarkTheme) Color(0xFF374151) else Color(0xFFCBD5E1)
                                                            )
                                                        ) {
                                                            block.rows.forEach { row ->
                                                                Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                                                                    row.cells.forEachIndexed { cIdx, cell ->
                                                                        val cellBg = when {
                                                                            cell.backgroundColorArgb != null && !isDarkTheme -> Color(cell.backgroundColorArgb)
                                                                            row.isHeader -> if (isDarkTheme) Color(0xFF28303D) else Color(0xFFF1F5F9)
                                                                            else -> Color.Transparent
                                                                        }
                                                                        val targetColPt = cell.widthPt ?: block.columnWidthsPt.getOrNull(cIdx)
                                                                        val widthModifier = if (targetColPt != null) {
                                                                            Modifier.width((targetColPt * scaleRatio).coerceIn(56f, 340f).dp)
                                                                        } else {
                                                                            Modifier.widthIn(min = 90.dp, max = 220.dp)
                                                                        }
                                                                        Box(
                                                                            modifier = widthModifier
                                                                                .fillMaxHeight()
                                                                                .background(cellBg)
                                                                                .border(
                                                                                    0.5.dp,
                                                                                    if (isDarkTheme) Color(0xFF374151) else Color(0xFFE2E8F0)
                                                                                )
                                                                                .padding(8.dp)
                                                                        ) {
                                                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                                                cell.paragraphs.forEach { cp ->
                                                                                    Text(
                                                                                        text = buildWordAnnotatedString(
                                                                                            prefix = "",
                                                                                            block = cp,
                                                                                            zoomScale = zoomScale,
                                                                                            isDarkTheme = isDarkTheme,
                                                                                            defaultColor = textColorPrimary,
                                                                                            searchQuery = searchQuery
                                                                                        ),
                                                                                        fontWeight = if (row.isHeader) FontWeight.Bold else FontWeight.Normal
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

                                                is WordBlock.Image -> {
                                                    numberedIndex = 1
                                                    val bmp = remember(block.id) {
                                                        BitmapFactory.decodeByteArray(block.imageBytes, 0, block.imageBytes.size)
                                                    }
                                                    if (bmp != null) {
                                                        val imgAlign = when (block.alignment) {
                                                            WordAlignment.LEFT -> Alignment.CenterStart
                                                            WordAlignment.RIGHT -> Alignment.CenterEnd
                                                            else -> Alignment.Center
                                                        }
                                                        val maxImgW = (scaledPageW - padLeft - padRight).coerceAtLeast(80.dp)
                                                        val targetImgW = (block.widthPt * scaleRatio).dp.coerceIn(48.dp, maxImgW)
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(vertical = 6.dp),
                                                            contentAlignment = imgAlign
                                                        ) {
                                                            Image(
                                                                bitmap = bmp.asImageBitmap(),
                                                                contentDescription = null,
                                                                contentScale = ContentScale.Fit,
                                                                modifier = Modifier
                                                                    .width(targetImgW)
                                                                    .heightIn(max = (320f * zoomScale).dp)
                                                                    .clip(RoundedCornerShape(6.dp))
                                                            )
                                                        }
                                                    }
                                                }

                                                is WordBlock.PageBreak, is WordBlock.SectionBreak -> Unit
                                            }
                                        }

                                        if (docModel?.footerText?.isNotBlank() == true) {
                                            Text(
                                                text = docModel!!.footerText,
                                                fontSize = 10.sp,
                                                color = textColorSecondary,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 8.dp),
                                                textAlign = TextAlign.Center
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

    if (showSaveOverwriteConfirm) {
        AlertDialog(
            onDismissRequest = { showSaveOverwriteConfirm = false },
            title = { Text("Save Changes?") },
            text = { Text("Do you want to overwrite '${activeFile.name}' or save as a new DOCX copy?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSaveOverwriteConfirm = false
                        saveToTarget(activeFile, overwriteOriginal = true)
                    }
                ) { Text("Overwrite") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSaveOverwriteConfirm = false
                        showSaveAsDialog = true
                    }
                ) { Text("Save As Copy") }
            }
        )
    }

    if (showSaveAsDialog) {
        CommonFileNameDialog(
            initialFileName = "${activeFile.nameWithoutExtension}_edited.docx",
            title = "Save Word Document (.docx)",
            confirmButtonText = "Save",
            confirmButtonIcon = Icons.Default.Save,
            onDismiss = { showSaveAsDialog = false },
            onConfirm = { name ->
                showSaveAsDialog = false
                val clean = if (name.endsWith(".docx", ignoreCase = true)) name else "$name.docx"
                saveToTarget(File(activeFile.parentFile ?: context.cacheDir, clean), overwriteOriginal = false)
            }
        )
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
        val paraCount = editableBlocks.count { it is WordBlock.Paragraph }
        val tableCount = editableBlocks.count { it is WordBlock.Table }
        val imgCount = editableBlocks.count { it is WordBlock.Image }
        AlertDialog(
            onDismissRequest = { showDocPropertiesDialog = false },
            title = { Text("Document Properties") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Title: ${m?.title ?: activeFile.nameWithoutExtension}")
                    if (!m?.author.isNullOrBlank()) Text("Author: ${m?.author}")
                    if (!m?.subject.isNullOrBlank()) Text("Subject: ${m?.subject}")
                    Text("Pages: ${pages.size}")
                    Text("Page Size: ${pw} × ${ph} pt ($orient)")
                    Text("Margins (L/R/T/B): ${m?.marginLeftPt?.toInt() ?: 54}/${m?.marginRightPt?.toInt() ?: 54}/${m?.marginTopPt?.toInt() ?: 54}/${m?.marginBottomPt?.toInt() ?: 54} pt")
                    Text("Content: $paraCount paragraphs, $tableCount tables, $imgCount images")
                }
            },
            confirmButton = {
                TextButton(onClick = { showDocPropertiesDialog = false }) { Text("Close") }
            }
        )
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

private fun buildWordAnnotatedString(
    prefix: String,
    block: WordBlock.Paragraph,
    zoomScale: Float,
    isDarkTheme: Boolean,
    defaultColor: Color,
    searchQuery: String
): AnnotatedString = buildAnnotatedString {
    if (prefix.isNotEmpty()) {
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = (12f * zoomScale).sp, color = defaultColor))
        append(prefix)
        pop()
    }
    block.runs.forEach { run ->
        val runColor = if (isDarkTheme && run.colorArgb == 0xFF111827L) defaultColor else Color(run.colorArgb)
        val deco = when {
            run.isUnderline && run.isStrikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
            run.isUnderline -> TextDecoration.Underline
            run.isStrikethrough -> TextDecoration.LineThrough
            else -> TextDecoration.None
        }
        val family = when (run.fontFamily) {
            "Serif" -> FontFamily.Serif
            "Mono" -> FontFamily.Monospace
            else -> FontFamily.SansSerif
        }
        val scaledSize = when {
            run.isSuperscript || run.isSubscript -> (run.fontSizeSp * 0.72f * zoomScale).sp
            else -> (run.fontSizeSp * zoomScale).sp
        }
        val baseline = when {
            run.isSuperscript -> BaselineShift.Superscript
            run.isSubscript -> BaselineShift.Subscript
            else -> BaselineShift.None
        }
        val bg = run.highlightColorArgb?.let { Color(it) }
            ?: run.backgroundColorArgb?.takeIf { !isDarkTheme }?.let { Color(it) }
            ?: Color.Unspecified
        pushStyle(
            SpanStyle(
                fontWeight = if (run.isBold || block.headingLevel in 1..3) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (run.isItalic) FontStyle.Italic else FontStyle.Normal,
                textDecoration = deco,
                fontSize = scaledSize,
                fontFamily = family,
                color = runColor,
                background = bg,
                baselineShift = baseline,
                letterSpacing = run.letterSpacingSp?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified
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

private fun updateRunsPreservingStyles(runs: List<WordTextRun>, newText: String): List<WordTextRun> {
    if (runs.size <= 1) {
        val base = runs.firstOrNull() ?: WordTextRun(text = "")
        return listOf(base.copy(text = newText))
    }
    val oldText = runs.joinToString("") { it.text }
    if (oldText == newText) return runs
    var prefixLen = 0
    val minLen = minOf(oldText.length, newText.length)
    while (prefixLen < minLen && oldText[prefixLen] == newText[prefixLen]) {
        prefixLen++
    }
    var suffixLen = 0
    while (suffixLen < minLen - prefixLen &&
        oldText[oldText.length - 1 - suffixLen] == newText[newText.length - 1 - suffixLen]
    ) {
        suffixLen++
    }
    val inserted = newText.substring(prefixLen, newText.length - suffixLen)
    val result = mutableListOf<WordTextRun>()
    var cursor = 0
    var insertedDone = false
    for (r in runs) {
        val rEnd = cursor + r.text.length
        if (rEnd <= prefixLen) {
            if (r.text.isNotEmpty()) result.add(r)
        } else if (!insertedDone && cursor <= prefixLen) {
            val keepPrefix = r.text.substring(0, (prefixLen - cursor).coerceIn(0, r.text.length))
            val tailStartInRun = ((oldText.length - suffixLen) - cursor).coerceIn(0, r.text.length)
            val keepSuffix = if (rEnd > oldText.length - suffixLen) r.text.substring(tailStartInRun) else ""
            val combined = keepPrefix + inserted + keepSuffix
            if (combined.isNotEmpty()) result.add(r.copy(text = combined))
            insertedDone = true
        } else if (rEnd > oldText.length - suffixLen) {
            val tailStartInRun = ((oldText.length - suffixLen) - cursor).coerceIn(0, r.text.length)
            val keepSuffix = r.text.substring(tailStartInRun)
            if (keepSuffix.isNotEmpty()) result.add(r.copy(text = keepSuffix))
        }
        cursor = rEnd
    }
    if (!insertedDone) {
        val base = runs.firstOrNull() ?: WordTextRun(text = "")
        result.add(base.copy(text = inserted))
    }
    return if (result.isEmpty()) listOf((runs.firstOrNull() ?: WordTextRun(text = "")).copy(text = newText)) else result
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
