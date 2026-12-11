package com.apusapp.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.apusapp.convert.*
import com.apusapp.excel.*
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

private data class ExcelSearchHit(
    val sheetIndex: Int,
    val row: Int,
    val col: Int
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExcelViewerScreen(
    file: File,
    sourceUri: Uri? = null,
    onBack: () -> Unit,
    onOpenPdf: (File) -> Unit,
    onLibraryUpdated: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vListState = rememberLazyListState()
    val hScrollState = rememberScrollState()

    var activeFile by remember(file.path) { mutableStateOf(file) }
    var workbook by remember(activeFile.path) { mutableStateOf<ExcelWorkbookModel?>(null) }
    var activeSheetIndex by remember(activeFile.path) { mutableIntStateOf(0) }
    var isLoading by remember(activeFile.path) { mutableStateOf(true) }
    var errorMessage by remember(activeFile.path) { mutableStateOf<String?>(null) }

    var selectedRow by remember { mutableIntStateOf(0) }
    var selectedCol by remember { mutableIntStateOf(0) }
    var isEditMode by remember { mutableStateOf(false) }
    var hasUnsavedChanges by remember { mutableStateOf(false) }
    var formulaBarInput by remember { mutableStateOf("") }

    var isDarkTheme by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchAllSheets by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var currentSearchHitIdx by remember { mutableIntStateOf(0) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showGoToCellDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showSaveConfirmDialog by remember { mutableStateOf(false) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var showAddSheetDialog by remember { mutableStateOf(false) }
    var showExportPdfDialog by remember { mutableStateOf(false) }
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
                hasUnsavedChanges = false
                isLoading = false
            },
            onFailure = { err ->
                errorMessage = err.localizedMessage ?: "Failed to open spreadsheet."
                isLoading = false
            }
        )
    }

    val currentSheet = workbook?.sheets?.getOrNull(activeSheetIndex)

    LaunchedEffect(selectedRow, selectedCol, activeSheetIndex, currentSheet) {
        val c = currentSheet?.getCell(selectedRow, selectedCol)
        formulaBarInput = c?.formula ?: c?.rawValue ?: c?.displayValue ?: ""
    }

    val searchHits = remember(workbook, activeSheetIndex, searchQuery, searchAllSheets) {
        val wb = workbook
        if (wb == null || searchQuery.isBlank()) emptyList()
        else {
            val hits = mutableListOf<ExcelSearchHit>()
            val sheetIndices = if (searchAllSheets) wb.sheets.indices else listOf(activeSheetIndex)
            for (sIdx in sheetIndices) {
                val sh = wb.sheets.getOrNull(sIdx) ?: continue
                sh.cells.values
                    .filter { it.displayValue.contains(searchQuery, ignoreCase = true) }
                    .sortedWith(compareBy({ it.row }, { it.col }))
                    .forEach { cell ->
                        hits.add(ExcelSearchHit(sIdx, cell.row, cell.col))
                    }
            }
            hits
        }
    }

    LaunchedEffect(searchHits, currentSearchHitIdx) {
        if (searchHits.isNotEmpty()) {
            val hit = searchHits[currentSearchHitIdx.coerceIn(0, searchHits.lastIndex)]
            activeSheetIndex = hit.sheetIndex
            selectedRow = hit.row
            selectedCol = hit.col
            vListState.animateScrollToItem(hit.row.coerceAtLeast(0))
        }
    }

    fun mutateActiveSheet(transform: (ExcelSheetModel) -> ExcelSheetModel) {
        val wb = workbook ?: return
        val cur = wb.sheets.getOrNull(activeSheetIndex) ?: return
        val updatedSheets = wb.sheets.toMutableList().apply { set(activeSheetIndex, transform(cur)) }
        workbook = wb.copy(sheets = updatedSheets)
        hasUnsavedChanges = true
    }

    fun updateSelectedCellValue(newText: String) {
        mutateActiveSheet { sh ->
            val map = sh.cells.toMutableMap()
            val key = cellKey(selectedRow, selectedCol)
            val prev = map[key]
            val isFormula = newText.startsWith("=")
            val isNum = !isFormula && newText.replace(",", "").toDoubleOrNull() != null
            map[key] = ExcelCell(
                row = selectedRow,
                col = selectedCol,
                displayValue = newText,
                rawValue = newText,
                formula = if (isFormula) newText else null,
                type = when {
                    isFormula -> ExcelCellType.FORMULA
                    isNum -> ExcelCellType.NUMBER
                    else -> ExcelCellType.STRING
                },
                style = prev?.style ?: ExcelCellStyle(
                    alignment = if (isNum) ExcelAlignment.RIGHT else ExcelAlignment.LEFT
                )
            )
            sh.copy(
                rowCount = maxOf(sh.rowCount, selectedRow + 1),
                colCount = maxOf(sh.colCount, selectedCol + 1),
                cells = map
            )
        }
    }

    fun updateSelectedCellStyle(transform: (ExcelCellStyle) -> ExcelCellStyle) {
        mutateActiveSheet { sh ->
            val map = sh.cells.toMutableMap()
            val key = cellKey(selectedRow, selectedCol)
            val prev = map[key] ?: ExcelCell(selectedRow, selectedCol, "", "", type = ExcelCellType.EMPTY)
            map[key] = prev.copy(style = transform(prev.style))
            sh.copy(cells = map)
        }
    }

    fun saveWorkbook(destFile: File, overwriteOriginal: Boolean) {
        val wb = workbook ?: return
        scope.launch {
            val temp = File(context.cacheDir, "excel_save_${System.currentTimeMillis()}.xlsx")
            val res = XlsxWriter.writeXlsx(wb, temp)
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
                            extension = "xlsx",
                            mimeType = ExcelWorkbookRepository.XLSX_MIME
                        )
                        temp.delete()
                        out
                    }
                    activeFile = saved
                    workbook = wb.copy(format = "XLSX", isReadOnlyLegacy = false, sourceFile = saved)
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
        if (isEditMode) isEditMode = false else onBack()
    }

    val bgColor = if (isDarkTheme) Color(0xFF111318) else Color(0xFFF8FAFC)
    val cellBgDefault = if (isDarkTheme) Color(0xFF1E222A) else Color.White
    val headerBg = if (isDarkTheme) Color(0xFF282D37) else Color(0xFFF1F5F9)
    val gridLineColor = if (isDarkTheme) Color(0xFF374151) else Color(0xFFCBD5E1)
    val textPrimary = if (isDarkTheme) Color(0xFFE5E7EB) else Color(0xFF111827)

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
                                color = Color(0xFF15803D).copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = activeFile.extension.uppercase().ifBlank { "XLSX" },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF15803D),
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
                        IconButton(onClick = { showGoToCellDialog = true }) {
                            Icon(Icons.Outlined.GridOn, contentDescription = "Go To Cell")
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
                                    text = { Text("Export to PDF") },
                                    leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showExportPdfDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Save As XLSX") },
                                    leadingIcon = { Icon(Icons.Outlined.SaveAs, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showSaveAsDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (isDarkTheme) "Light Theme" else "Dark Theme") },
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
                                        shareExcelFile(context, activeFile)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Workbook Info") },
                                    leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showInfoDialog = true
                                    }
                                )
                            }
                        }
                    }
                )

                // Formula & Selected Cell Bar
                if (currentSheet != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF15803D).copy(alpha = 0.12f),
                                modifier = Modifier.clickable { showGoToCellDialog = true }
                            ) {
                                Text(
                                    text = formatCellAddress(selectedRow, selectedCol),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = Color(0xFF15803D),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            if (isEditMode) {
                                OutlinedTextField(
                                    value = formulaBarInput,
                                    onValueChange = {
                                        formulaBarInput = it
                                        updateSelectedCellValue(it)
                                    },
                                    placeholder = { Text("Value or =FORMULA") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                            } else {
                                Text(
                                    text = formulaBarInput.ifBlank { "(empty)" },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (formulaBarInput.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Search Bar
                AnimatedVisibility(visible = isSearchActive) {
                    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = {
                                        searchQuery = it
                                        currentSearchHitIdx = 0
                                    },
                                    placeholder = { Text("Search cells...") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                FilterChip(
                                    selected = searchAllSheets,
                                    onClick = { searchAllSheets = !searchAllSheets },
                                    label = { Text(if (searchAllSheets) "All" else "Sheet", fontSize = 11.sp) }
                                )
                                if (searchHits.isNotEmpty()) {
                                    Text("${currentSearchHitIdx + 1}/${searchHits.size}", fontSize = 12.sp)
                                    IconButton(
                                        onClick = { currentSearchHitIdx = (currentSearchHitIdx - 1 + searchHits.size) % searchHits.size },
                                        modifier = Modifier.size(30.dp)
                                    ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Prev") }
                                    IconButton(
                                        onClick = { currentSearchHitIdx = (currentSearchHitIdx + 1) % searchHits.size },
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
                }

                // Edit Mode Toolbar
                AnimatedVisibility(visible = isEditMode && currentSheet != null) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 2.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(onClick = { updateSelectedCellStyle { it.copy(isBold = !it.isBold) } }) {
                                Icon(Icons.Outlined.FormatBold, contentDescription = "Bold")
                            }
                            IconButton(onClick = { updateSelectedCellStyle { it.copy(isItalic = !it.isItalic) } }) {
                                Icon(Icons.Outlined.FormatItalic, contentDescription = "Italic")
                            }
                            IconButton(onClick = { updateSelectedCellStyle { it.copy(alignment = ExcelAlignment.LEFT) } }) {
                                Icon(Icons.AutoMirrored.Outlined.FormatAlignLeft, contentDescription = "Left")
                            }
                            IconButton(onClick = { updateSelectedCellStyle { it.copy(alignment = ExcelAlignment.CENTER) } }) {
                                Icon(Icons.Outlined.FormatAlignCenter, contentDescription = "Center")
                            }
                            IconButton(onClick = { updateSelectedCellStyle { it.copy(alignment = ExcelAlignment.RIGHT) } }) {
                                Icon(Icons.AutoMirrored.Outlined.FormatAlignRight, contentDescription = "Right")
                            }
                            IconButton(onClick = {
                                updateSelectedCellStyle {
                                    val nextBg = if (it.backgroundColorArgb == null) 0xFFFEF3C7L else null
                                    it.copy(backgroundColorArgb = nextBg)
                                }
                            }) {
                                Icon(Icons.Outlined.FormatColorFill, contentDescription = "Fill Color")
                            }
                            OutlinedButton(
                                onClick = { mutateActiveSheet { it.copy(rowCount = it.rowCount + 1) } },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("+Row", fontSize = 11.sp) }
                            OutlinedButton(
                                onClick = { mutateActiveSheet { it.copy(colCount = it.colCount + 1) } },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("+Col", fontSize = 11.sp) }
                            Button(
                                onClick = {
                                    if (workbook?.isReadOnlyLegacy == true || workbook?.format == "CSV") {
                                        showSaveAsDialog = true
                                    } else {
                                        showSaveConfirmDialog = true
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                            ) {
                                Text(if (workbook?.isReadOnlyLegacy == true) "Save XLSX" else "Save", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            val wb = workbook
            if (!isLoading && errorMessage == null && wb != null) {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        wb.sheets.forEachIndexed { idx, sheet ->
                            val isSelected = idx == activeSheetIndex
                            FilterChip(
                                selected = isSelected,
                                onClick = { activeSheetIndex = idx },
                                label = {
                                    Text(
                                        text = sheet.name + if (sheet.isHidden) " (Hidden)" else "",
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 12.sp
                                    )
                                }
                            )
                        }
                        if (isEditMode) {
                            IconButton(
                                onClick = { showAddSheetDialog = true },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Add Worksheet")
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = { zoomScale = (zoomScale - 0.15f).coerceAtLeast(0.75f) },
                            modifier = Modifier.size(28.dp)
                        ) { Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom Out", modifier = Modifier.size(16.dp)) }
                        Text("${(zoomScale * 100).toInt()}%", fontSize = 11.sp)
                        IconButton(
                            onClick = { zoomScale = (zoomScale + 0.15f).coerceAtMost(2.0f) },
                            modifier = Modifier.size(28.dp)
                        ) { Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom In", modifier = Modifier.size(16.dp)) }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        var prevSpan = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                val centroid = pressed.fold(Offset.Zero) { acc, c -> acc + c.position } / pressed.size.toFloat()
                                val span = pressed.fold(0f) { acc, c -> acc + (c.position - centroid).getDistance() } / pressed.size.toFloat()
                                if (prevSpan > 8f && span > 8f) {
                                    zoomScale = (zoomScale * (span / prevSpan)).coerceIn(0.75f, 2.0f)
                                }
                                prevSpan = span
                                pressed.forEach { it.consume() }
                            } else {
                                prevSpan = 0f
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
                        Text("Loading spreadsheet...")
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
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(44.dp))
                            Text("Unable to Open Spreadsheet", fontWeight = FontWeight.Bold)
                            Text(errorMessage ?: "", textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = onBack) { Text("Go Back") }
                        }
                    }
                }

                currentSheet != null -> {
                    val sheet = currentSheet
                    val displayCols = sheet.colCount.coerceAtLeast(8)
                    val displayRows = sheet.rowCount.coerceAtLeast(20)
                    val rowHeaderW = (44f * zoomScale).dp

                    Column(modifier = Modifier.fillMaxSize()) {
                        // Column Letters Header (A, B, C...)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(headerBg)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(rowHeaderW)
                                    .height((32f * zoomScale).dp)
                                    .border(0.5.dp, gridLineColor)
                            )
                            Row(modifier = Modifier.horizontalScroll(hScrollState)) {
                                for (c in 0 until displayCols) {
                                    val colW = ((sheet.columnWidthsDp[c] ?: 96f) * zoomScale).dp
                                    Box(
                                        modifier = Modifier
                                            .width(colW)
                                            .height((32f * zoomScale).dp)
                                            .border(0.5.dp, gridLineColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = colIndexToLetter(c),
                                            fontSize = (11f * zoomScale).sp,
                                            fontWeight = FontWeight.Bold,
                                            color = textPrimary
                                        )
                                    }
                                }
                            }
                        }

                        // Frozen Header Rows (if freezeRows > 0)
                        for (fr in 0 until sheet.freezeRows.coerceAtMost(displayRows)) {
                            ExcelGridRow(
                                rowIdx = fr,
                                sheet = sheet,
                                displayCols = displayCols,
                                rowHeaderW = rowHeaderW,
                                zoomScale = zoomScale,
                                hScrollState = hScrollState,
                                headerBg = headerBg,
                                cellBgDefault = cellBgDefault,
                                gridLineColor = gridLineColor,
                                textPrimary = textPrimary,
                                isDarkTheme = isDarkTheme,
                                selectedRow = selectedRow,
                                selectedCol = selectedCol,
                                searchQuery = searchQuery,
                                onCellClick = { r, c -> selectedRow = r; selectedCol = c }
                            )
                        }

                        // Lazy Virtualized Rows
                        LazyColumn(
                            state = vListState,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(
                                count = (displayRows - sheet.freezeRows).coerceAtLeast(0),
                                key = { it + sheet.freezeRows }
                            ) { offsetIdx ->
                                val rIdx = offsetIdx + sheet.freezeRows
                                ExcelGridRow(
                                    rowIdx = rIdx,
                                    sheet = sheet,
                                    displayCols = displayCols,
                                    rowHeaderW = rowHeaderW,
                                    zoomScale = zoomScale,
                                    hScrollState = hScrollState,
                                    headerBg = headerBg,
                                    cellBgDefault = cellBgDefault,
                                    gridLineColor = gridLineColor,
                                    textPrimary = textPrimary,
                                    isDarkTheme = isDarkTheme,
                                    selectedRow = selectedRow,
                                    selectedCol = selectedCol,
                                    searchQuery = searchQuery,
                                    onCellClick = { r, c -> selectedRow = r; selectedCol = c }
                                )
                            }
                        }
                    }
                }
            }

            if (isExportingPdf) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color.Black.copy(alpha = 0.35f)) {
                    Box(contentAlignment = Alignment.Center) {
                        Card(shape = RoundedCornerShape(16.dp)) {
                            Row(
                                modifier = Modifier.padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text("Exporting spreadsheet to PDF...")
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
                    onValueChange = { addrInput = it.uppercase() },
                    label = { Text("Cell Address (e.g. C25)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = parseCellAddress(addrInput)
                        if (parsed != null) {
                            selectedRow = parsed.first
                            selectedCol = parsed.second
                            showGoToCellDialog = false
                            scope.launch { vListState.animateScrollToItem(parsed.first.coerceAtLeast(0)) }
                        } else {
                            Toast.makeText(context, "Invalid cell address (use e.g. C25)", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text("Go") }
            },
            dismissButton = { TextButton(onClick = { showGoToCellDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddSheetDialog) {
        var sheetNameInput by remember { mutableStateOf("Sheet${(workbook?.sheets?.size ?: 1) + 1}") }
        AlertDialog(
            onDismissRequest = { showAddSheetDialog = false },
            title = { Text("Add Worksheet") },
            text = {
                OutlinedTextField(
                    value = sheetNameInput,
                    onValueChange = { sheetNameInput = it },
                    label = { Text("Worksheet Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val wb = workbook ?: return@TextButton
                        val clean = sheetNameInput.trim().take(31).ifBlank { "Sheet${wb.sheets.size + 1}" }
                        val newSheet = ExcelSheetModel(name = clean, rowCount = 20, colCount = 8, cells = emptyMap())
                        workbook = wb.copy(sheets = wb.sheets + newSheet)
                        activeSheetIndex = wb.sheets.size
                        hasUnsavedChanges = true
                        showAddSheetDialog = false
                    }
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddSheetDialog = false }) { Text("Cancel") } }
        )
    }

    if (showSaveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSaveConfirmDialog = false },
            title = { Text("Save Workbook?") },
            text = { Text("Overwrite '${activeFile.name}' or save as a new XLSX copy?") },
            confirmButton = {
                TextButton(onClick = { showSaveConfirmDialog = false; saveWorkbook(activeFile, true) }) {
                    Text("Overwrite")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveConfirmDialog = false; showSaveAsDialog = true }) {
                    Text("Save As Copy")
                }
            }
        )
    }

    if (showSaveAsDialog) {
        CommonFileNameDialog(
            initialFileName = "${activeFile.nameWithoutExtension}_edited.xlsx",
            title = "Save Spreadsheet (.xlsx)",
            confirmButtonText = "Save",
            confirmButtonIcon = Icons.Default.Save,
            onDismiss = { showSaveAsDialog = false },
            onConfirm = { name ->
                showSaveAsDialog = false
                val clean = if (name.endsWith(".xlsx", true)) name else "$name.xlsx"
                saveWorkbook(File(activeFile.parentFile ?: context.cacheDir, clean), overwriteOriginal = false)
            }
        )
    }

    if (showExportPdfDialog && workbook != null) {
        ExcelPdfSettingsDialog(
            workbook = workbook!!,
            activeSheetIndex = activeSheetIndex,
            onDismiss = { showExportPdfDialog = false },
            onExport = { cfg ->
                showExportPdfDialog = false
                isExportingPdf = true
                scope.launch {
                    val res = ExcelToPdfConverter.convertWorkbookToPdf(context, workbook!!, cfg)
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
    }

    if (showInfoDialog) {
        val df = DecimalFormat("#,##0.#")
        val kb = activeFile.length() / 1024.0
        val sizeStr = if (kb >= 1024.0) "${df.format(kb / 1024.0)} MB" else "${df.format(kb)} KB"
        val dateStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(activeFile.lastModified()))
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("Workbook Information") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${activeFile.name}")
                    Text("Format: ${workbook?.format ?: activeFile.extension.uppercase()}")
                    Text("Size: $sizeStr")
                    Text("Modified: $dateStr")
                    Text("Worksheets: ${workbook?.sheets?.size ?: 0}")
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun ExcelGridRow(
    rowIdx: Int,
    sheet: ExcelSheetModel,
    displayCols: Int,
    rowHeaderW: androidx.compose.ui.unit.Dp,
    zoomScale: Float,
    hScrollState: ScrollState,
    headerBg: Color,
    cellBgDefault: Color,
    gridLineColor: Color,
    textPrimary: Color,
    isDarkTheme: Boolean,
    selectedRow: Int,
    selectedCol: Int,
    searchQuery: String,
    onCellClick: (Int, Int) -> Unit
) {
    val rowH = ((sheet.rowHeightsDp[rowIdx] ?: 34f) * zoomScale).dp
    Row(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .width(rowHeaderW)
                .height(rowH)
                .background(headerBg)
                .border(0.5.dp, gridLineColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${rowIdx + 1}",
                fontSize = (10.5f * zoomScale).sp,
                fontWeight = FontWeight.Medium,
                color = textPrimary.copy(alpha = 0.75f)
            )
        }
        Row(modifier = Modifier.horizontalScroll(hScrollState)) {
            for (c in 0 until displayCols) {
                val cell = sheet.getCell(rowIdx, c)
                val colW = ((sheet.columnWidthsDp[c] ?: 96f) * zoomScale).dp
                val isSelected = (rowIdx == selectedRow && c == selectedCol)
                val isMatch = searchQuery.isNotBlank() && cell?.displayValue?.contains(searchQuery, ignoreCase = true) == true
                val bg = when {
                    isMatch -> Color(0xFFFEF08A)
                    cell?.style?.backgroundColorArgb != null && !isDarkTheme -> Color(cell.style.backgroundColorArgb)
                    else -> cellBgDefault
                }
                val align = when (cell?.style?.alignment) {
                    ExcelAlignment.CENTER -> Alignment.Center
                    ExcelAlignment.RIGHT -> Alignment.CenterEnd
                    else -> Alignment.CenterStart
                }
                val textColor = when {
                    isMatch -> Color.Black
                    cell?.style?.textColorArgb != null && !(isDarkTheme && cell.style.textColorArgb == 0xFF111827L) -> Color(cell.style.textColorArgb)
                    else -> textPrimary
                }
                Box(
                    modifier = Modifier
                        .width(colW)
                        .height(rowH)
                        .background(bg)
                        .border(
                            width = if (isSelected) 2.dp else 0.5.dp,
                            color = if (isSelected) Color(0xFF15803D) else gridLineColor
                        )
                        .clickable { onCellClick(rowIdx, c) }
                        .padding(horizontal = 6.dp),
                    contentAlignment = align
                ) {
                    if (cell != null && cell.displayValue.isNotEmpty()) {
                        Text(
                            text = cell.displayValue,
                            fontSize = (cell.style.fontSizeSp * zoomScale).sp,
                            fontWeight = if (cell.style.isBold) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (cell.style.isItalic) FontStyle.Italic else FontStyle.Normal,
                            color = textColor,
                            maxLines = if (cell.style.wrapText) 3 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Suppress("UNUSED_PARAMETER")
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

private fun shareExcelFile(context: android.content.Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val mime = when (file.extension.lowercase()) {
            "xls" -> ExcelWorkbookRepository.XLS_MIME
            "csv" -> ExcelWorkbookRepository.CSV_MIME
            else -> ExcelWorkbookRepository.XLSX_MIME
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Spreadsheet"))
    }
}
