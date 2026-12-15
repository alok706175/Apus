package com.apusapp.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.apusapp.convert.ExcelPdfExportConfig
import com.apusapp.convert.ExcelPdfPaperSize
import com.apusapp.convert.ExcelPdfScope
import com.apusapp.convert.ExcelToPdfConverter
import com.apusapp.excel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private data class ExcelSearchHit(
    val sheetIndex: Int,
    val row: Int,
    val col: Int
)

/**
 * Strictly READ-ONLY Excel (.xls / .xlsx / .csv) Viewer.
 * Never modifies or overwrites the source spreadsheet file.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExcelViewerScreen(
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
    val vListState = rememberLazyListState()
    val hScrollState = rememberScrollState()

    val activeFile = file
    var workbook by remember(activeFile.path) { mutableStateOf<ExcelWorkbookModel?>(null) }
    var activeSheetIndex by remember(activeFile.path) { mutableIntStateOf(0) }
    var isLoading by remember(activeFile.path) { mutableStateOf(true) }
    var errorMessage by remember(activeFile.path) { mutableStateOf<String?>(null) }

    var selectedRow by remember { mutableIntStateOf(0) }
    var selectedCol by remember { mutableIntStateOf(0) }
    var rangeEndRow by remember { mutableStateOf<Int?>(null) }
    var rangeEndCol by remember { mutableStateOf<Int?>(null) }
    var isRangeSelectMode by remember { mutableStateOf(false) }

    var isDarkTheme by rememberSaveable { mutableStateOf(false) }
    var isFullScreen by rememberSaveable { mutableStateOf(false) }
    var showGridlines by rememberSaveable { mutableStateOf(true) }
    var showHeaders by rememberSaveable { mutableStateOf(true) }
    var zoomScale by rememberSaveable { mutableFloatStateOf(1f) }
    var viewportWidthDp by remember { mutableFloatStateOf(360f) }

    var isSearchActive by remember { mutableStateOf(false) }
    var searchAllSheets by remember { mutableStateOf(true) }
    var searchCaseSensitive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var currentSearchHitIdx by remember { mutableIntStateOf(0) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showGoToCellDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showPropertiesDialog by remember { mutableStateOf(false) }
    var showWorkbookOverview by remember { mutableStateOf(false) }
    var showChartsObjectsSheet by remember { mutableStateOf(false) }
    var isExportingPdf by remember { mutableStateOf(false) }

    LaunchedEffect(activeFile.path, sourceUri) {
        isLoading = true
        errorMessage = null
        val readable = if (activeFile.exists() && activeFile.canRead() && activeFile.length() > 0L) {
            activeFile
        } else if (sourceUri != null) {
            ExcelWorkbookRepository.copyUriToCacheExcelFile(context, sourceUri) ?: activeFile
        } else activeFile

        ExcelWorkbookRepository.loadWorkbook(readable).fold(
            onSuccess = { loaded ->
                workbook = loaded
                activeSheetIndex = loaded.sheets.indexOfFirst { !it.isHidden }.coerceAtLeast(0)
                selectedRow = 0
                selectedCol = 0
                rangeEndRow = null
                rangeEndCol = null
                showGridlines = loaded.sheets.getOrNull(activeSheetIndex)?.showGridlines ?: true
                isLoading = false
            },
            onFailure = { err ->
                errorMessage = err.localizedMessage ?: "Failed to open spreadsheet."
                isLoading = false
            }
        )
    }

    val currentSheet = workbook?.sheets?.getOrNull(activeSheetIndex)

    val sheetLayout by produceState<ExcelLayoutEngine.ExcelSheetLayout?>(
        initialValue = null,
        key1 = currentSheet
    ) {
        val sh = currentSheet
        value = if (sh == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                ExcelLayoutEngine.buildLayout(sh)
            }
        }
    }

    val searchHits = remember(workbook, activeSheetIndex, searchQuery, searchAllSheets, searchCaseSensitive) {
        val wb = workbook
        if (wb == null || searchQuery.isBlank()) emptyList()
        else {
            val hits = mutableListOf<ExcelSearchHit>()
            val sheetIndices = if (searchAllSheets) wb.sheets.indices else listOf(activeSheetIndex)
            for (sIdx in sheetIndices) {
                val sh = wb.sheets.getOrNull(sIdx) ?: continue
                sh.cells.values
                    .filter { it.displayValue.contains(searchQuery, ignoreCase = !searchCaseSensitive) }
                    .sortedWith(compareBy({ it.row }, { it.col }))
                    .forEach { cell ->
                        hits.add(ExcelSearchHit(sIdx, cell.row, cell.col))
                    }
            }
            hits
        }
    }

    suspend fun navigateToCell(row: Int, col: Int) {
        val lay = sheetLayout ?: return
        selectedRow = row.coerceIn(0, (lay.sheet.rowCount - 1).coerceAtLeast(0))
        selectedCol = col.coerceIn(0, (lay.sheet.colCount - 1).coerceAtLeast(0))
        rangeEndRow = null
        rangeEndCol = null
        val visR = lay.rowIndexToVisiblePos[selectedRow] ?: 0
        val scrollTargetRow = (visR - lay.frozenVisibleRowCount).coerceAtLeast(0)
        vListState.animateScrollToItem(scrollTargetRow)
        val visC = lay.colIndexToVisiblePos[selectedCol] ?: 0
        if (visC >= lay.frozenVisibleColCount) {
            val frozenW = if (lay.frozenVisibleColCount > 0) lay.colStartXDp[lay.frozenVisibleColCount] else 0f
            val targetXDp = (lay.colStartXDp[visC] - frozenW).coerceAtLeast(0f) * zoomScale
            hScrollState.animateScrollTo((targetXDp * density).toInt())
        }
    }

    LaunchedEffect(searchHits, currentSearchHitIdx) {
        if (searchHits.isNotEmpty()) {
            val hit = searchHits[currentSearchHitIdx.coerceIn(0, searchHits.lastIndex)]
            if (hit.sheetIndex != activeSheetIndex) {
                activeSheetIndex = hit.sheetIndex
            }
            navigateToCell(hit.row, hit.col)
        }
    }

    fun copySelectionToClipboard() {
        val sh = currentSheet ?: return
        val r1 = min(selectedRow, rangeEndRow ?: selectedRow)
        val r2 = max(selectedRow, rangeEndRow ?: selectedRow)
        val c1 = min(selectedCol, rangeEndCol ?: selectedCol)
        val c2 = max(selectedCol, rangeEndCol ?: selectedCol)
        val sb = StringBuilder()
        for (r in r1..r2) {
            if (r > r1) sb.append('\n')
            for (c in c1..c2) {
                if (c > c1) sb.append('\t')
                sb.append(sh.getCell(r, c)?.displayValue.orEmpty())
            }
        }
        val text = sb.toString()
        clipboardManager.setText(AnnotatedString(text))
        val msg = if (r1 == r2 && c1 == c2) {
            "Copied ${formatCellAddress(r1, c1)}"
        } else {
            "Copied ${formatCellAddress(r1, c1)}:${formatCellAddress(r2, c2)}"
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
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
            showChartsObjectsSheet -> showChartsObjectsSheet = false
            showWorkbookOverview -> showWorkbookOverview = false
            isSearchActive -> {
                isSearchActive = false
                searchQuery = ""
            }
            isFullScreen -> isFullScreen = false
            else -> onBack()
        }
    }

    val bgColor = if (isDarkTheme) Color(0xFF0F1116) else Color(0xFFF8FAFC)
    val cellBgDefault = if (isDarkTheme) Color(0xFF1B1F27) else Color.White
    val headerBg = if (isDarkTheme) Color(0xFF252A34) else Color(0xFFF1F5F9)
    val headerText = if (isDarkTheme) Color(0xFFD1D5DB) else Color(0xFF475569)
    val gridLineColor = if (isDarkTheme) Color(0xFF334155) else Color(0xFFE2E8F0)
    val accentGreen = Color(0xFF15803D)

    Scaffold(
        containerColor = bgColor,
        topBar = {
            AnimatedVisibility(visible = !isFullScreen) {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = workbook?.title ?: activeFile.nameWithoutExtension,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${workbook?.format ?: activeFile.extension.uppercase()} • Read-Only",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "${(zoomScale * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accentGreen,
                                        fontWeight = FontWeight.SemiBold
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
                                Icon(Icons.Default.Search, contentDescription = "Find in workbook")
                            }
                            IconButton(onClick = { isDarkTheme = !isDarkTheme }) {
                                Icon(
                                    if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                    contentDescription = "Toggle theme"
                                )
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
                                        text = { Text("Find in Workbook") },
                                        leadingIcon = { Icon(Icons.Default.Search, null) },
                                        onClick = { showMoreMenu = false; isSearchActive = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Go to Cell") },
                                        leadingIcon = { Icon(Icons.Outlined.MyLocation, null) },
                                        onClick = { showMoreMenu = false; showGoToCellDialog = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Workbook Overview") },
                                        leadingIcon = { Icon(Icons.Outlined.ViewList, null) },
                                        onClick = { showMoreMenu = false; showWorkbookOverview = true }
                                    )
                                    val objCount = (currentSheet?.charts?.size ?: 0) + (currentSheet?.embeddedImages?.size ?: 0)
                                    if (objCount > 0) {
                                        DropdownMenuItem(
                                            text = { Text("Charts & Images ($objCount)") },
                                            leadingIcon = { Icon(Icons.Outlined.BarChart, null) },
                                            onClick = { showMoreMenu = false; showChartsObjectsSheet = true }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(if (showGridlines) "Hide Gridlines" else "Show Gridlines") },
                                        leadingIcon = { Icon(Icons.Outlined.GridOn, null) },
                                        onClick = { showMoreMenu = false; showGridlines = !showGridlines }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (showHeaders) "Hide Row/Col Headers" else "Show Row/Col Headers") },
                                        leadingIcon = { Icon(Icons.Outlined.TableChart, null) },
                                        onClick = { showMoreMenu = false; showHeaders = !showHeaders }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Open With") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                        onClick = { showMoreMenu = false; openExcelWithOtherApp(context, activeFile) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Print") },
                                        leadingIcon = { Icon(Icons.Outlined.Print, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            val wb = workbook ?: return@DropdownMenuItem
                                            scope.launch {
                                                isExportingPdf = true
                                                val res = ExcelToPdfConverter.convertWorkbookToPdf(
                                                    context = context,
                                                    workbook = wb,
                                                    config = ExcelPdfExportConfig(scope = ExcelPdfScope.SELECTED_SHEET, selectedSheetIndex = activeSheetIndex)
                                                )
                                                isExportingPdf = false
                                                res.onSuccess { printPdfFile(context, it.outputFile) }
                                                    .onFailure { Toast.makeText(context, it.message ?: "Print failed", Toast.LENGTH_LONG).show() }
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Export to PDF") },
                                        leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            val wb = workbook ?: return@DropdownMenuItem
                                            scope.launch {
                                                isExportingPdf = true
                                                val res = ExcelToPdfConverter.convertWorkbookToPdf(
                                                    context = context,
                                                    workbook = wb,
                                                    config = ExcelPdfExportConfig(scope = ExcelPdfScope.ALL_SHEETS)
                                                )
                                                isExportingPdf = false
                                                res.onSuccess {
                                                    onLibraryUpdated()
                                                    Toast.makeText(context, "Exported ${it.outputFile.name}", Toast.LENGTH_SHORT).show()
                                                    onOpenPdf(it.outputFile)
                                                }.onFailure {
                                                    Toast.makeText(context, it.message ?: "PDF export failed", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share") },
                                        leadingIcon = { Icon(Icons.Outlined.Share, null) },
                                        onClick = { showMoreMenu = false; shareExcelFile(context, activeFile) }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("File Information") },
                                        leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                        onClick = { showMoreMenu = false; showInfoDialog = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Workbook Properties") },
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
                                    onValueChange = {
                                        searchQuery = it
                                        currentSearchHitIdx = 0
                                    },
                                    placeholder = { Text("Find in workbook...") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                FilterChip(
                                    selected = searchCaseSensitive,
                                    onClick = { searchCaseSensitive = !searchCaseSensitive; currentSearchHitIdx = 0 },
                                    label = { Text("Aa", fontSize = 11.sp) }
                                )
                                FilterChip(
                                    selected = searchAllSheets,
                                    onClick = { searchAllSheets = !searchAllSheets; currentSearchHitIdx = 0 },
                                    label = { Text(if (searchAllSheets) "All" else "Sheet", fontSize = 11.sp) }
                                )
                                if (searchHits.isNotEmpty()) {
                                    Text(
                                        "${currentSearchHitIdx + 1}/${searchHits.size}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    IconButton(
                                        onClick = { currentSearchHitIdx = (currentSearchHitIdx - 1 + searchHits.size) % searchHits.size },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous")
                                    }
                                    IconButton(
                                        onClick = { currentSearchHitIdx = (currentSearchHitIdx + 1) % searchHits.size },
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

                    // Read-Only Cell Address & Formula Bar
                    if (!isLoading && errorMessage == null && currentSheet != null) {
                        val activeCell = currentSheet.getCell(selectedRow, selectedCol)
                        val addrLabel = if (rangeEndRow != null && rangeEndCol != null) {
                            val r1 = min(selectedRow, rangeEndRow!!)
                            val r2 = max(selectedRow, rangeEndRow!!)
                            val c1 = min(selectedCol, rangeEndCol!!)
                            val c2 = max(selectedCol, rangeEndCol!!)
                            "${formatCellAddress(r1, c1)}:${formatCellAddress(r2, c2)}"
                        } else {
                            formatCellAddress(selectedRow, selectedCol)
                        }
                        val formulaOrValue = when {
                            activeCell == null -> ""
                            !activeCell.formula.isNullOrBlank() -> "${activeCell.formula}  →  ${activeCell.displayValue}"
                            else -> activeCell.displayValue
                        }
                        Surface(
                            color = if (isDarkTheme) Color(0xFF1A1E26) else Color(0xFFF1F5F9),
                            tonalElevation = 1.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = accentGreen.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = addrLabel,
                                        color = accentGreen,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .clickable { showGoToCellDialog = true }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = formulaOrValue.ifEmpty { " " },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isDarkTheme) Color(0xFFE5E7EB) else Color(0xFF1E293B),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = isRangeSelectMode,
                                    onClick = {
                                        isRangeSelectMode = !isRangeSelectMode
                                        if (!isRangeSelectMode) {
                                            rangeEndRow = null
                                            rangeEndCol = null
                                        }
                                    },
                                    label = { Text("Range", fontSize = 11.sp) },
                                    modifier = Modifier.height(28.dp)
                                )
                                IconButton(
                                    onClick = { copySelectionToClipboard() },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy cell", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            AnimatedVisibility(visible = !isFullScreen && !isLoading && errorMessage == null && workbook != null) {
                val wb = workbook!!
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Worksheet Tabs
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                itemsIndexed(wb.sheets) { idx, sh ->
                                    if (!sh.isHidden) {
                                        val isActive = idx == activeSheetIndex
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isActive) accentGreen.copy(alpha = 0.16f) else Color.Transparent,
                                            border = if (isActive) androidx.compose.foundation.BorderStroke(1.dp, accentGreen) else null,
                                            modifier = Modifier.clickable {
                                                activeSheetIndex = idx
                                                selectedRow = 0
                                                selectedCol = 0
                                                rangeEndRow = null
                                                rangeEndCol = null
                                                showGridlines = sh.showGridlines
                                            }
                                        ) {
                                            Text(
                                                text = sh.name,
                                                fontSize = 12.sp,
                                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isActive) accentGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                            // Compact Zoom Controls
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                IconButton(
                                    onClick = { zoomScale = (zoomScale - 0.15f).coerceIn(0.5f, 2.5f) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = "Zoom out", modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = "${(zoomScale * 100).toInt()}%",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clickable {
                                            val lay = sheetLayout
                                            zoomScale = if (lay != null && lay.totalWidthDp > 0f && viewportWidthDp > 60f) {
                                                ((viewportWidthDp - 44f) / lay.totalWidthDp).coerceIn(0.5f, 1.5f)
                                            } else 1f
                                        }
                                        .padding(horizontal = 4.dp)
                                )
                                IconButton(
                                    onClick = { zoomScale = (zoomScale + 0.15f).coerceIn(0.5f, 2.5f) },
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
                .onSizeChanged { size ->
                    viewportWidthDp = size.width / density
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
                                    zoomScale = (zoomScale * (d / prevDist)).coerceIn(0.5f, 2.5f)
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
                .pointerInput(isFullScreen) {
                    detectTapGestures(
                        onDoubleTap = {
                            zoomScale = if (zoomScale > 1.15f) 1f else 1.55f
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
                        CircularProgressIndicator(color = accentGreen)
                        Text("Loading spreadsheet...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                errorMessage != null -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        Button(onClick = onBack) { Text("Go Back") }
                    }
                }
                sheetLayout != null -> {
                    val lay = sheetLayout!!
                    val scrollXDp = hScrollState.value / density
                    val visibleScrollableColRange = remember(lay, scrollXDp, viewportWidthDp, zoomScale) {
                        lay.findVisibleScrollableColRange(scrollXDp, viewportWidthDp, zoomScale)
                    }
                    val rowHeaderW = if (showHeaders) (42f * zoomScale).dp else 0.dp
                    val colHeaderH = if (showHeaders) (28f * zoomScale).dp else 0.dp

                    val frozenCols = 0 until lay.frozenVisibleColCount
                    val frozenRows = 0 until lay.frozenVisibleRowCount
                    val scrollableRowsCount = (lay.visibleRows.size - lay.frozenVisibleRowCount).coerceAtLeast(0)

                    Column(modifier = Modifier.fillMaxSize()) {
                        // Column Header Row (Frozen Left + Scrollable Viewport Slice)
                        if (showHeaders) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(headerBg)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(rowHeaderW)
                                        .height(colHeaderH)
                                        .border(0.5.dp, gridLineColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("", fontSize = 10.sp)
                                }
                                for (vc in frozenCols) {
                                    val cIdx = lay.visibleCols[vc]
                                    val w = (lay.colWidthsDp[vc] * zoomScale).dp
                                    Box(
                                        modifier = Modifier
                                            .width(w)
                                            .height(colHeaderH)
                                            .border(0.5.dp, gridLineColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = colIndexToLetter(cIdx),
                                            fontSize = (10.5f * zoomScale).sp,
                                            fontWeight = if (selectedCol == cIdx) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selectedCol == cIdx) accentGreen else headerText
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .horizontalScroll(hScrollState)
                                ) {
                                    ExcelScrollableHeaderRow(
                                        layout = lay,
                                        visibleColRange = visibleScrollableColRange,
                                        zoomScale = zoomScale,
                                        colHeaderH = colHeaderH,
                                        headerText = headerText,
                                        gridLineColor = gridLineColor,
                                        selectedCol = selectedCol,
                                        accentGreen = accentGreen
                                    )
                                }
                            }
                        }

                        // Frozen Top Rows (if freezeRows > 0)
                        for (vr in frozenRows) {
                            ExcelVirtualizedGridRow(
                                layout = lay,
                                visRowIdx = vr,
                                visibleScrollableColRange = visibleScrollableColRange,
                                hScrollState = hScrollState,
                                zoomScale = zoomScale,
                                showHeaders = showHeaders,
                                showGridlines = showGridlines,
                                rowHeaderW = rowHeaderW,
                                headerBg = headerBg,
                                headerText = headerText,
                                cellBgDefault = cellBgDefault,
                                gridLineColor = gridLineColor,
                                isDarkTheme = isDarkTheme,
                                selectedRow = selectedRow,
                                selectedCol = selectedCol,
                                rangeEndRow = rangeEndRow,
                                rangeEndCol = rangeEndCol,
                                accentGreen = accentGreen,
                                searchQuery = searchQuery,
                                searchCaseSensitive = searchCaseSensitive,
                                onCellClick = { r, c ->
                                    if (isRangeSelectMode) {
                                        rangeEndRow = r
                                        rangeEndCol = c
                                    } else {
                                        selectedRow = r
                                        selectedCol = c
                                        rangeEndRow = null
                                        rangeEndCol = null
                                    }
                                },
                                onCellLongPress = { r, c ->
                                    selectedRow = r
                                    selectedCol = c
                                    copySelectionToClipboard()
                                }
                            )
                        }

                        // Scrollable Body Rows (Virtualized via LazyColumn)
                        LazyColumn(
                            state = vListState,
                            modifier = Modifier.weight(1f)
                        ) {
                            items(
                                count = scrollableRowsCount,
                                key = { idx -> lay.visibleRows[lay.frozenVisibleRowCount + idx] }
                            ) { idx ->
                                val vr = lay.frozenVisibleRowCount + idx
                                ExcelVirtualizedGridRow(
                                    layout = lay,
                                    visRowIdx = vr,
                                    visibleScrollableColRange = visibleScrollableColRange,
                                    hScrollState = hScrollState,
                                    zoomScale = zoomScale,
                                    showHeaders = showHeaders,
                                    showGridlines = showGridlines,
                                    rowHeaderW = rowHeaderW,
                                    headerBg = headerBg,
                                    headerText = headerText,
                                    cellBgDefault = cellBgDefault,
                                    gridLineColor = gridLineColor,
                                    isDarkTheme = isDarkTheme,
                                    selectedRow = selectedRow,
                                    selectedCol = selectedCol,
                                    rangeEndRow = rangeEndRow,
                                    rangeEndCol = rangeEndCol,
                                    accentGreen = accentGreen,
                                    searchQuery = searchQuery,
                                    searchCaseSensitive = searchCaseSensitive,
                                    onCellClick = { r, c ->
                                        if (isRangeSelectMode) {
                                            rangeEndRow = r
                                            rangeEndCol = c
                                        } else {
                                            selectedRow = r
                                            selectedCol = c
                                            rangeEndRow = null
                                            rangeEndCol = null
                                        }
                                    },
                                    onCellLongPress = { r, c ->
                                        selectedRow = r
                                        selectedCol = c
                                        copySelectionToClipboard()
                                    }
                                )
                            }
                        }
                    }

                    // Exit Full-Screen floating button
                    if (isFullScreen) {
                        SmallFloatingActionButton(
                            onClick = { isFullScreen = false },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                        ) {
                            Icon(Icons.Outlined.FullscreenExit, contentDescription = "Exit full screen")
                        }
                    }
                }
            }

            if (isExportingPdf) {
                Surface(
                    color = Color.Black.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Card(shape = RoundedCornerShape(14.dp)) {
                            Row(
                                modifier = Modifier.padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(color = accentGreen, modifier = Modifier.size(24.dp))
                                Text("Generating PDF...")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGoToCellDialog) {
        var addrInput by remember { mutableStateOf(formatCellAddress(selectedRow, selectedCol)) }
        AlertDialog(
            onDismissRequest = { showGoToCellDialog = false },
            title = { Text("Go To Cell", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = addrInput,
                    onValueChange = { addrInput = it },
                    label = { Text("Cell Address (e.g. A1, B25, AA100)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = parseCellAddress(addrInput)
                        if (parsed != null) {
                            showGoToCellDialog = false
                            scope.launch { navigateToCell(parsed.first, parsed.second) }
                        } else {
                            Toast.makeText(context, "Invalid cell address", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text("Go") }
            },
            dismissButton = {
                TextButton(onClick = { showGoToCellDialog = false }) { Text("Cancel") }
            }
        )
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
                    Text("Name: ${activeFile.name}")
                    Text("Type: ${workbook?.format ?: activeFile.extension.uppercase()} Spreadsheet")
                    Text("Size: $sizeStr")
                    Text("Modified: $dateStr")
                    Text("Path: ${activeFile.parent.orEmpty()}")
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) { Text("Close") }
            }
        )
    }

    if (showPropertiesDialog && workbook != null) {
        val wb = workbook!!
        val sh = currentSheet
        val bytes = activeFile.length()
        val sizeStr = if (bytes >= 1024 * 1024) String.format(Locale.US, "%.2f MB", bytes / (1024f * 1024f)) else String.format(Locale.US, "%.1f KB", bytes / 1024f)
        AlertDialog(
            onDismissRequest = { showPropertiesDialog = false },
            title = { Text("Workbook Properties") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("File Name: ${activeFile.name}")
                    Text("File Type: ${wb.format}")
                    Text("File Size: $sizeStr")
                    if (wb.author.isNotBlank()) Text("Author: ${wb.author}")
                    Text("Worksheets: ${wb.sheets.size}")
                    Text("Active Sheet: ${sh?.name ?: "-"}")
                    Text("Used Rows: ${sh?.rowCount ?: 0} | Used Columns: ${sh?.colCount ?: 0}")
                    Text("Non-Empty Cells: ${sh?.cells?.size ?: 0}")
                    if ((sh?.charts?.size ?: 0) > 0 || (sh?.embeddedImages?.size ?: 0) > 0) {
                        Text("Charts: ${sh?.charts?.size ?: 0} | Images: ${sh?.embeddedImages?.size ?: 0}")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPropertiesDialog = false }) { Text("Close") }
            }
        )
    }

    if (showWorkbookOverview && workbook != null) {
        val wb = workbook!!
        ModalBottomSheet(onDismissRequest = { showWorkbookOverview = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Workbook Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                wb.sheets.forEachIndexed { idx, sh ->
                    val isActive = idx == activeSheetIndex
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isActive) accentGreen.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                activeSheetIndex = idx
                                selectedRow = 0
                                selectedCol = 0
                                showGridlines = sh.showGridlines
                                showWorkbookOverview = false
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = sh.name + if (sh.isHidden) " (Hidden)" else "",
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    text = "${sh.rowCount} rows × ${sh.colCount} cols • ${sh.cells.size} cells",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isActive) {
                                Text("Active", color = accentGreen, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showChartsObjectsSheet && currentSheet != null) {
        val sh = currentSheet
        ModalBottomSheet(onDismissRequest = { showChartsObjectsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Charts & Embedded Objects", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                sh.charts.forEach { chart ->
                    ExcelChartCard(chart = chart, isDarkTheme = isDarkTheme)
                }
                sh.embeddedImages.forEach { img ->
                    val bmp = remember(img) {
                        android.graphics.BitmapFactory.decodeByteArray(img.imageBytes, 0, img.imageBytes.size)
                    }
                    if (bmp != null) {
                        Card(shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${img.name} (${formatCellAddress(img.row, img.col)})", style = MaterialTheme.typography.labelMedium)
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = img.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ExcelScrollableHeaderRow(
    layout: ExcelLayoutEngine.ExcelSheetLayout,
    visibleColRange: IntRange,
    zoomScale: Float,
    colHeaderH: androidx.compose.ui.unit.Dp,
    headerText: Color,
    gridLineColor: Color,
    selectedCol: Int,
    accentGreen: Color
) {
    val frozenW = if (layout.frozenVisibleColCount > 0) layout.colStartXDp[layout.frozenVisibleColCount] else 0f
    Row {
        if (!visibleColRange.isEmpty()) {
            val leadW = ((layout.colStartXDp[visibleColRange.first] - frozenW).coerceAtLeast(0f) * zoomScale).dp
            if (leadW > 0.dp) Spacer(Modifier.width(leadW))

            for (vc in visibleColRange) {
                val cIdx = layout.visibleCols[vc]
                val w = (layout.colWidthsDp[vc] * zoomScale).dp
                Box(
                    modifier = Modifier
                        .width(w)
                        .height(colHeaderH)
                        .border(0.5.dp, gridLineColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = colIndexToLetter(cIdx),
                        fontSize = (10.5f * zoomScale).sp,
                        fontWeight = if (selectedCol == cIdx) FontWeight.Bold else FontWeight.Medium,
                        color = if (selectedCol == cIdx) accentGreen else headerText
                    )
                }
            }

            val lastRight = layout.colStartXDp[visibleColRange.last] + layout.colWidthsDp[visibleColRange.last]
            val trailW = ((layout.totalWidthDp - lastRight).coerceAtLeast(0f) * zoomScale).dp
            if (trailW > 0.dp) Spacer(Modifier.width(trailW))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExcelVirtualizedGridRow(
    layout: ExcelLayoutEngine.ExcelSheetLayout,
    visRowIdx: Int,
    visibleScrollableColRange: IntRange,
    hScrollState: androidx.compose.foundation.ScrollState,
    zoomScale: Float,
    showHeaders: Boolean,
    showGridlines: Boolean,
    rowHeaderW: androidx.compose.ui.unit.Dp,
    headerBg: Color,
    headerText: Color,
    cellBgDefault: Color,
    gridLineColor: Color,
    isDarkTheme: Boolean,
    selectedRow: Int,
    selectedCol: Int,
    rangeEndRow: Int?,
    rangeEndCol: Int?,
    accentGreen: Color,
    searchQuery: String,
    searchCaseSensitive: Boolean,
    onCellClick: (Int, Int) -> Unit,
    onCellLongPress: (Int, Int) -> Unit
) {
    val sheet = layout.sheet
    val rIdx = layout.visibleRows[visRowIdx]
    val rowH = (layout.rowHeightsDp[visRowIdx] * zoomScale).dp

    Row(modifier = Modifier.fillMaxWidth()) {
        if (showHeaders) {
            Box(
                modifier = Modifier
                    .width(rowHeaderW)
                    .height(rowH)
                    .background(headerBg)
                    .border(0.5.dp, gridLineColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${rIdx + 1}",
                    fontSize = (10.5f * zoomScale).sp,
                    fontWeight = if (selectedRow == rIdx) FontWeight.Bold else FontWeight.Normal,
                    color = if (selectedRow == rIdx) accentGreen else headerText
                )
            }
        }

        // Frozen Left Columns
        for (vc in 0 until layout.frozenVisibleColCount) {
            val cIdx = layout.visibleCols[vc]
            ExcelGridCell(
                layout = layout,
                sheet = sheet,
                rIdx = rIdx,
                cIdx = cIdx,
                visColIdx = vc,
                rowH = rowH,
                zoomScale = zoomScale,
                showGridlines = showGridlines,
                cellBgDefault = cellBgDefault,
                gridLineColor = gridLineColor,
                isDarkTheme = isDarkTheme,
                selectedRow = selectedRow,
                selectedCol = selectedCol,
                rangeEndRow = rangeEndRow,
                rangeEndCol = rangeEndCol,
                accentGreen = accentGreen,
                searchQuery = searchQuery,
                searchCaseSensitive = searchCaseSensitive,
                onCellClick = onCellClick,
                onCellLongPress = onCellLongPress
            )
        }

        // Horizontally Scrollable Columns (Viewport-Culled)
        Box(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(hScrollState)
        ) {
            val frozenW = if (layout.frozenVisibleColCount > 0) layout.colStartXDp[layout.frozenVisibleColCount] else 0f
            Row {
                if (!visibleScrollableColRange.isEmpty()) {
                    val leadW = ((layout.colStartXDp[visibleScrollableColRange.first] - frozenW).coerceAtLeast(0f) * zoomScale).dp
                    if (leadW > 0.dp) Spacer(Modifier.width(leadW))

                    for (vc in visibleScrollableColRange) {
                        val cIdx = layout.visibleCols[vc]
                        ExcelGridCell(
                            layout = layout,
                            sheet = sheet,
                            rIdx = rIdx,
                            cIdx = cIdx,
                            visColIdx = vc,
                            rowH = rowH,
                            zoomScale = zoomScale,
                            showGridlines = showGridlines,
                            cellBgDefault = cellBgDefault,
                            gridLineColor = gridLineColor,
                            isDarkTheme = isDarkTheme,
                            selectedRow = selectedRow,
                            selectedCol = selectedCol,
                            rangeEndRow = rangeEndRow,
                            rangeEndCol = rangeEndCol,
                            accentGreen = accentGreen,
                            searchQuery = searchQuery,
                            searchCaseSensitive = searchCaseSensitive,
                            onCellClick = onCellClick,
                            onCellLongPress = onCellLongPress
                        )
                    }

                    val lastRight = layout.colStartXDp[visibleScrollableColRange.last] + layout.colWidthsDp[visibleScrollableColRange.last]
                    val trailW = ((layout.totalWidthDp - lastRight).coerceAtLeast(0f) * zoomScale).dp
                    if (trailW > 0.dp) Spacer(Modifier.width(trailW))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExcelGridCell(
    layout: ExcelLayoutEngine.ExcelSheetLayout,
    sheet: ExcelSheetModel,
    rIdx: Int,
    cIdx: Int,
    visColIdx: Int,
    rowH: androidx.compose.ui.unit.Dp,
    zoomScale: Float,
    showGridlines: Boolean,
    cellBgDefault: Color,
    gridLineColor: Color,
    isDarkTheme: Boolean,
    selectedRow: Int,
    selectedCol: Int,
    rangeEndRow: Int?,
    rangeEndCol: Int?,
    accentGreen: Color,
    searchQuery: String,
    searchCaseSensitive: Boolean,
    onCellClick: (Int, Int) -> Unit,
    onCellLongPress: (Int, Int) -> Unit
) {
    val key = cellKey(rIdx, cIdx)
    val baseW = (layout.colWidthsDp[visColIdx] * zoomScale).dp
    if (key in layout.mergedCovered) {
        // Reserve horizontal space without drawing covered cell
        Spacer(modifier = Modifier.width(baseW).height(rowH))
        return
    }

    val merged = layout.mergedTopLeft[key]
    val cellW = if (merged != null) (layout.mergedWidthDp(merged) * zoomScale).dp else baseW
    val cellH = if (merged != null) (layout.mergedHeightDp(merged) * zoomScale).dp else rowH

    val cell = sheet.getCell(rIdx, cIdx)
    val r1 = min(selectedRow, rangeEndRow ?: selectedRow)
    val r2 = max(selectedRow, rangeEndRow ?: selectedRow)
    val c1 = min(selectedCol, rangeEndCol ?: selectedCol)
    val c2 = max(selectedCol, rangeEndCol ?: selectedCol)
    val isSelected = rIdx in r1..r2 && cIdx in c1..c2
    val isMatch = searchQuery.isNotBlank() &&
        cell?.displayValue?.contains(searchQuery, ignoreCase = !searchCaseSensitive) == true

    val bg = when {
        isMatch -> Color(0xFFFEF08A)
        cell?.style?.backgroundColorArgb != null && !isDarkTheme -> Color(cell.style.backgroundColorArgb)
        isSelected -> accentGreen.copy(alpha = 0.14f)
        else -> cellBgDefault
    }

    val textColor = when {
        isMatch -> Color(0xFF111827)
        cell?.style?.textColorArgb != null && !(isDarkTheme && cell.style.textColorArgb == 0xFF111827L) ->
            Color(cell.style.textColorArgb)
        isDarkTheme -> Color(0xFFE5E7EB)
        else -> Color(0xFF111827)
    }

    val contentAlign = when (cell?.style?.verticalAlignment) {
        ExcelVerticalAlignment.TOP -> when (cell.style.alignment) {
            ExcelAlignment.CENTER -> Alignment.TopCenter
            ExcelAlignment.RIGHT -> Alignment.TopEnd
            ExcelAlignment.LEFT -> Alignment.TopStart
        }
        ExcelVerticalAlignment.BOTTOM -> when (cell.style.alignment) {
            ExcelAlignment.CENTER -> Alignment.BottomCenter
            ExcelAlignment.RIGHT -> Alignment.BottomEnd
            ExcelAlignment.LEFT -> Alignment.BottomStart
        }
        else -> when (cell?.style?.alignment) {
            ExcelAlignment.CENTER -> Alignment.Center
            ExcelAlignment.RIGHT -> Alignment.CenterEnd
            else -> Alignment.CenterStart
        }
    }

    val decor = when {
        cell?.style?.isUnderline == true && cell.style.isStrikethrough -> TextDecoration.combine(
            listOf(TextDecoration.Underline, TextDecoration.LineThrough)
        )
        cell?.style?.isUnderline == true -> TextDecoration.Underline
        cell?.style?.isStrikethrough == true -> TextDecoration.LineThrough
        else -> TextDecoration.None
    }

    Box(
        modifier = Modifier
            .width(cellW)
            .height(cellH)
            .background(bg)
            .then(
                if (isSelected) {
                    Modifier.border(1.5.dp, accentGreen)
                } else if (showGridlines) {
                    Modifier.border(0.5.dp, gridLineColor)
                } else {
                    Modifier
                }
            )
            .combinedClickable(
                onClick = { onCellClick(rIdx, cIdx) },
                onLongClick = { onCellLongPress(rIdx, cIdx) }
            )
            .padding(
                start = (6f + (cell?.style?.indentLevel ?: 0) * 6f).dp,
                end = 6.dp,
                top = 3.dp,
                bottom = 3.dp
            ),
        contentAlignment = contentAlign
    ) {
        if (cell != null && cell.displayValue.isNotEmpty()) {
            val rot = cell.style.textRotationDeg
            Text(
                text = cell.displayValue,
                color = textColor,
                style = TextStyle(
                    fontSize = (cell.style.fontSizeSp * zoomScale).sp,
                    fontWeight = if (cell.style.isBold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (cell.style.isItalic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = decor,
                    fontFamily = when {
                        cell.style.fontFamily?.contains("mono", true) == true ||
                            cell.style.fontFamily?.contains("courier", true) == true -> FontFamily.Monospace
                        cell.style.fontFamily?.contains("times", true) == true ||
                            cell.style.fontFamily?.contains("serif", true) == true -> FontFamily.Serif
                        else -> FontFamily.SansSerif
                    }
                ),
                textAlign = when (cell.style.alignment) {
                    ExcelAlignment.CENTER -> TextAlign.Center
                    ExcelAlignment.RIGHT -> TextAlign.End
                    ExcelAlignment.LEFT -> TextAlign.Start
                },
                maxLines = if (cell.style.wrapText || merged != null) 4 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (rot != 0 && rot in -90..90) Modifier.rotate(-rot.toFloat()) else Modifier
            )
        }
    }
}

private fun openExcelWithOtherApp(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val mime = when (file.extension.lowercase()) {
            "xls" -> ExcelWorkbookRepository.XLS_MIME
            "csv" -> ExcelWorkbookRepository.CSV_MIME
            else -> ExcelWorkbookRepository.XLSX_MIME
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open With"))
    }.onFailure {
        Toast.makeText(context, "No compatible app found", Toast.LENGTH_SHORT).show()
    }
}

private fun shareExcelFile(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Spreadsheet"))
    }.onFailure {
        Toast.makeText(context, "Unable to share file", Toast.LENGTH_SHORT).show()
    }
}

private fun printPdfFile(context: Context, pdfFile: File) {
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
fun ExcelPdfSettingsDialog(
    workbook: ExcelWorkbookModel,
    activeSheetIndex: Int,
    onDismiss: () -> Unit,
    onExport: (ExcelPdfExportConfig) -> Unit
) {
    var scope by remember { mutableStateOf(ExcelPdfScope.ALL_SHEETS) }
    var cellRange by remember { mutableStateOf("A1:F20") }
    var landscape by remember { mutableStateOf(true) }
    var paperSize by remember { mutableStateOf(ExcelPdfPaperSize.A4) }
    var fitColumns by remember { mutableStateOf(true) }
    var repeatHeader by remember { mutableStateOf(true) }
    var showGridlines by remember { mutableStateOf(true) }
    var includeSheetNames by remember { mutableStateOf(true) }
    var showPageNumbers by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Excel to PDF Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Export Scope", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = scope == ExcelPdfScope.ALL_SHEETS, onClick = { scope = ExcelPdfScope.ALL_SHEETS }, label = { Text("All Sheets", fontSize = 11.sp) })
                    FilterChip(selected = scope == ExcelPdfScope.SELECTED_SHEET, onClick = { scope = ExcelPdfScope.SELECTED_SHEET }, label = { Text("Current", fontSize = 11.sp) })
                    FilterChip(selected = scope == ExcelPdfScope.CELL_RANGE, onClick = { scope = ExcelPdfScope.CELL_RANGE }, label = { Text("Range", fontSize = 11.sp) })
                }
                if (scope == ExcelPdfScope.CELL_RANGE) {
                    OutlinedTextField(value = cellRange, onValueChange = { cellRange = it.uppercase() }, label = { Text("Cell Range (e.g. A1:F20)") }, singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = landscape, onClick = { landscape = true }, label = { Text("Landscape") })
                    FilterChip(selected = !landscape, onClick = { landscape = false }, label = { Text("Portrait") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = paperSize == ExcelPdfPaperSize.A4, onClick = { paperSize = ExcelPdfPaperSize.A4 }, label = { Text("A4") })
                    FilterChip(selected = paperSize == ExcelPdfPaperSize.LETTER, onClick = { paperSize = ExcelPdfPaperSize.LETTER }, label = { Text("Letter") })
                }
                SettingSwitchRow("Fit All Columns on Page", fitColumns) { fitColumns = it }
                SettingSwitchRow("Repeat Header Row", repeatHeader) { repeatHeader = it }
                SettingSwitchRow("Show Gridlines", showGridlines) { showGridlines = it }
                SettingSwitchRow("Include Sheet Names", includeSheetNames) { includeSheetNames = it }
                SettingSwitchRow("Page Numbers", showPageNumbers) { showPageNumbers = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onExport(
                        ExcelPdfExportConfig(
                            scope = scope,
                            selectedSheetIndex = activeSheetIndex,
                            cellRange = cellRange,
                            landscape = landscape,
                            paperSize = paperSize,
                            fitAllColumnsOnOnePage = fitColumns,
                            repeatHeaderRow = repeatHeader,
                            showGridlines = showGridlines,
                            includeSheetNames = includeSheetNames,
                            showPageNumbers = showPageNumbers
                        )
                    )
                }
            ) { Text("Export PDF") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SettingSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
