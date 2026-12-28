package com.apusapp.ui.screens

import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apusapp.R
import com.apusapp.ui.components.ApusIcons
import com.apusapp.ui.components.TactileButton
import com.apusapp.ui.components.TactileCard
import com.apusapp.ui.components.TactileIconButton
import com.apusapp.ui.components.TactileOutlinedButton
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.utils.HapticManager
import com.apusapp.utils.TrashItem
import com.apusapp.utils.TrashManager
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

private val TrashCoralGradient = listOf(Color(0xFFFF6B4A), Color(0xFFE11D48))
private val TrashSlateGradientLight = listOf(Color(0xFF171923), Color(0xFF232736))
private val TrashSlateGradientDark = listOf(Color(0xFF191C27), Color(0xFF25293A))
private val TrashRestoreEmerald = Color(0xFF10B981)
private val TrashWarningAmber = Color(0xFFF59E0B)

private enum class TrashSortOrder {
    RECENT,
    NAME,
    EXPIRING_SOON
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    onNavigateBack: () -> Unit,
    onFileRestored: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val trashItems by TrashManager.trashItemsFlow.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(TrashSortOrder.RECENT) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var showRestoreAllConfirm by remember { mutableStateOf(false) }
    var showBatchRestoreConfirm by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var itemToDeleteForever by remember { mutableStateOf<TrashItem?>(null) }
    var inspectedItem by remember { mutableStateOf<TrashItem?>(null) }
    var showMoreMenu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        TrashManager.init(context)
    }

    LaunchedEffect(trashItems) {
        val validIds = trashItems.map { it.id }.toSet()
        selectedIds = selectedIds.intersect(validIds)
        if (trashItems.isEmpty()) {
            isSelectionMode = false
            selectedIds = emptySet()
        }
    }

    BackHandler {
        onNavigateBack()
    }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedIds = emptySet()
    }

    val focusManager = LocalFocusManager.current
    var isSearchFocused by remember { mutableStateOf(false) }

    BackHandler(enabled = !isSelectionMode && (isSearchFocused || searchQuery.isNotEmpty())) {
        if (isSearchFocused) {
            focusManager.clearFocus()
        } else if (searchQuery.isNotEmpty()) {
            searchQuery = ""
        }
    }

    val filteredItems = remember(trashItems, searchQuery, sortOrder) {
        val query = searchQuery.trim()
        val matched = if (query.isEmpty()) {
            trashItems
        } else {
            trashItems.filter {
                it.originalName.contains(query, ignoreCase = true) ||
                    it.originalPath.contains(query, ignoreCase = true)
            }
        }
        when (sortOrder) {
            TrashSortOrder.RECENT -> matched.sortedByDescending { it.deletedTimestamp }
            TrashSortOrder.NAME -> matched.sortedBy { it.originalName.lowercase(Locale.getDefault()) }
            TrashSortOrder.EXPIRING_SOON -> matched.sortedBy { it.deletedTimestamp }
        }
    }

    val totalSizeBytes = remember(trashItems) {
        trashItems.sumOf { it.sizeBytes }
    }

    val cardBgColor = if (isDark) Color(0xFF17181E) else Color.White
    val cardBorderColor = if (isDark) Color(0xFF272934) else Color(0xFFE6EAF0)
    val subtleControlBg = if (isDark) Color(0xFF22242D) else Color(0xFFF1F4F8)

    fun restoreSingleItem(item: TrashItem) {
        scope.launch {
            val res = TrashManager.restoreFromTrash(context, item)
            res.fold(
                onSuccess = {
                    HapticManager.success()
                    Toast.makeText(context, "Restored: ${it.name}", Toast.LENGTH_SHORT).show()
                    onFileRestored()
                },
                onFailure = {
                    Toast.makeText(context, "Failed: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    if (isSelectionMode) {
                        val allSelected = trashItems.isNotEmpty() && selectedIds.size == trashItems.size
                        Box(
                            modifier = Modifier
                                .padding(start = 16.dp)
                                .clickable {
                                    selectedIds = if (allSelected) emptySet() else trashItems.map { it.id }.toSet()
                                    HapticManager.light()
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = if (allSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                border = if (allSelected) null else BorderStroke(
                                    1.8.dp,
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                ),
                                modifier = Modifier.size(20.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (allSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = if (allSelected) "Unselect All" else "Select All",
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Box(modifier = Modifier.padding(start = 8.dp)) {
                            TactileIconButton(
                                onClick = onNavigateBack,
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface,
                                containerColor = subtleControlBg,
                                size = 38.dp
                            )
                        }
                    }
                },
                title = {
                    if (isSelectionMode) {
                        Text(
                            text = "${selectedIds.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Brush.linearGradient(TrashCoralGradient)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = ApusIcons.Delete,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Recycle Bin",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 18.sp,
                                        letterSpacing = (-0.2).sp
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (trashItems.isEmpty()) {
                                        "30-day safety retention"
                                    } else {
                                        "${trashItems.size} ${if (trashItems.size == 1) "file" else "files"} • Auto-clears in 30d"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (isSelectionMode) {
                        IconButton(
                            onClick = {
                                isSelectionMode = false
                                selectedIds = emptySet()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Exit Selection"
                            )
                        }
                    } else if (trashItems.isNotEmpty()) {
                        TactileCard(
                            onClick = { showRestoreAllConfirm = true },
                            shape = RoundedCornerShape(100.dp),
                            colors = CardDefaults.cardColors(containerColor = subtleControlBg),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                            border = BorderStroke(0.75.dp, cardBorderColor)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Restore,
                                    contentDescription = "Restore All",
                                    tint = TrashRestoreEmerald,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Restore All",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        Box(modifier = Modifier.padding(end = 6.dp)) {
                            TactileIconButton(
                                onClick = { showMoreMenu = true },
                                icon = Icons.Default.MoreVert,
                                contentDescription = "More Options",
                                tint = MaterialTheme.colorScheme.onSurface,
                                containerColor = Color.Transparent,
                                size = 38.dp
                            )
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Select Multiple") },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Checklist, contentDescription = null)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        isSelectionMode = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Restore All Files") },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Restore, contentDescription = null, tint = TrashRestoreEmerald)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showRestoreAllConfirm = true
                                    }
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                DropdownMenuItem(
                                    text = { Text("Empty Recycle Bin", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(ApusIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showEmptyTrashConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (trashItems.isEmpty()) {
                TrashEmptyState(
                    isDark = isDark,
                    cardBgColor = cardBgColor,
                    cardBorderColor = cardBorderColor
                )
            } else {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val isWide = maxWidth >= 700.dp
                    val sidePad = if (isWide) 24.dp else 16.dp
                    val selectionEdgePadding = if (isSelectionMode && !isWide) {
                        Modifier.padding(horizontal = 16.dp)
                    } else {
                        Modifier
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (isWide && !isSelectionMode) 2 else 1),
                        modifier = Modifier
                            .widthIn(max = 980.dp)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(
                            start = if (isSelectionMode && !isWide) 0.dp else sidePad,
                            end = if (isSelectionMode && !isWide) 0.dp else sidePad,
                            top = 12.dp,
                            bottom = if (isSelectionMode) 104.dp else 28.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(if (isSelectionMode) 0.dp else 12.dp),
                        verticalArrangement = Arrangement.spacedBy(if (isSelectionMode) 0.dp else 10.dp)
                    ) {
                        // 1. Recycle Bin Summary Hero Card
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = selectionEdgePadding.padding(
                                    bottom = if (isSelectionMode) 10.dp else 0.dp
                                )
                            ) {
                                TrashSummaryHeroCard(
                                    isDark = isDark,
                                    itemCount = trashItems.size,
                                    totalSizeFormatted = Formatter.formatFileSize(context, totalSizeBytes),
                                    onRestoreAllClick = { showRestoreAllConfirm = true },
                                    onEmptyTrashClick = { showEmptyTrashConfirm = true }
                                )
                            }
                        }

                        // 2. Search Bar
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = selectionEdgePadding.padding(
                                    bottom = if (isSelectionMode) 10.dp else 0.dp
                                )
                            ) {
                                TrashSearchBar(
                                    query = searchQuery,
                                    onQueryChange = { searchQuery = it },
                                    isDark = isDark,
                                    bgColor = cardBgColor,
                                    borderColor = cardBorderColor,
                                    isFocused = isSearchFocused,
                                    onFocusChange = { isSearchFocused = it }
                                )
                            }
                        }

                        // 3. Section Header Row
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(selectionEdgePadding)
                                    .padding(
                                        top = 4.dp,
                                        bottom = if (isSelectionMode) 6.dp else 2.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "DELETED FILES (${filteredItems.size})",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.5.sp,
                                        letterSpacing = 0.8.sp
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (trashItems.size > 1) {
                                        Surface(
                                            onClick = {
                                                sortOrder = when (sortOrder) {
                                                    TrashSortOrder.RECENT -> TrashSortOrder.NAME
                                                    TrashSortOrder.NAME -> TrashSortOrder.EXPIRING_SOON
                                                    TrashSortOrder.EXPIRING_SOON -> TrashSortOrder.RECENT
                                                }
                                                HapticManager.light()
                                            },
                                            shape = RoundedCornerShape(100.dp),
                                            color = subtleControlBg,
                                            border = BorderStroke(0.75.dp, cardBorderColor)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.SwapVert,
                                                    contentDescription = "Sort",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = when (sortOrder) {
                                                        TrashSortOrder.RECENT -> "Recent"
                                                        TrashSortOrder.NAME -> "A–Z"
                                                        TrashSortOrder.EXPIRING_SOON -> "Expiring"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }

                                    if (!isSelectionMode && filteredItems.isNotEmpty()) {
                                        Surface(
                                            onClick = {
                                                isSelectionMode = true
                                                HapticManager.light()
                                            },
                                            shape = RoundedCornerShape(100.dp),
                                            color = subtleControlBg,
                                            border = BorderStroke(0.75.dp, cardBorderColor)
                                        ) {
                                            Text(
                                                text = "Select",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Search empty match state
                        if (filteredItems.isEmpty() && searchQuery.isNotBlank()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = cardBgColor,
                                    border = BorderStroke(0.75.dp, cardBorderColor),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 28.dp, horizontal = 20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "No matching deleted files",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        TextButton(onClick = { searchQuery = "" }) {
                                            Text("Clear search", color = ApusCoral, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        } else {
                            // 5. Trashed Document Cards
                            items(filteredItems, key = { it.id }) { item ->
                                val isSelected = selectedIds.contains(item.id)
                                TrashDocumentCard(
                                    item = item,
                                    isDark = isDark,
                                    cardBgColor = cardBgColor,
                                    cardBorderColor = cardBorderColor,
                                    subtleControlBg = subtleControlBg,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = isSelected,
                                    onClick = {
                                        if (isSelectionMode) {
                                            selectedIds = if (isSelected) {
                                                selectedIds - item.id
                                            } else {
                                                selectedIds + item.id
                                            }
                                        } else {
                                            inspectedItem = item
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) {
                                            isSelectionMode = true
                                            selectedIds = setOf(item.id)
                                        } else {
                                            selectedIds = if (isSelected) {
                                                selectedIds - item.id
                                            } else {
                                                selectedIds + item.id
                                            }
                                        }
                                    },
                                    onRestore = { restoreSingleItem(item) },
                                    onDeletePermanently = { itemToDeleteForever = item }
                                )
                            }
                        }
                    }
                }
            }

            // Smooth Bottom Selection Bar
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                TrashSelectionBottomBar(
                    isDark = isDark,
                    selectedCount = selectedIds.size,
                    totalCount = trashItems.size,
                    onRestoreSelected = { showBatchRestoreConfirm = true },
                    onDeleteSelected = { showBatchDeleteConfirm = true },
                    onToggleSelectAll = {
                        selectedIds = if (selectedIds.size == trashItems.size) {
                            emptySet()
                        } else {
                            trashItems.map { it.id }.toSet()
                        }
                        HapticManager.light()
                    }
                )
            }
        }
    }

    // Bottom sheet when tapping a trashed item
    if (inspectedItem != null) {
        val target = inspectedItem!!
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val folderName = remember(target.originalPath) {
            File(target.originalPath).parentFile?.name ?: "Device Storage"
        }
        val formattedDate = remember(target.deletedTimestamp) {
            SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(target.deletedTimestamp))
        }
        val daysLeft = remember(target.deletedTimestamp) { calculateDaysRemaining(target.deletedTimestamp) }

        ModalBottomSheet(
            onDismissRequest = { inspectedItem = null },
            sheetState = sheetState,
            containerColor = cardBgColor,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 34.dp, top = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrashDocBadge(originalName = target.originalName, isDark = isDark)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = target.originalName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${Formatter.formatFileSize(context, target.sizeBytes)} • $daysLeft days remaining",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (daysLeft <= 7) TrashWarningAmber else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = subtleControlBg,
                    border = BorderStroke(0.75.dp, cardBorderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = ApusCoral,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Original Folder: $folderName",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = target.originalPath,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Deleted on $formattedDate",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TactileOutlinedButton(
                        onClick = {
                            inspectedItem = null
                            itemToDeleteForever = target
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = ApusIcons.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete Forever", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    TactileButton(
                        onClick = {
                            inspectedItem = null
                            restoreSingleItem(target)
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TrashRestoreEmerald,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Restore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Single Delete Forever Confirmation Dialog
    if (itemToDeleteForever != null) {
        val target = itemToDeleteForever!!
        AlertDialog(
            onDismissRequest = { itemToDeleteForever = null },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ApusIcons.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(26.dp)
                    )
                }
            },
            title = { Text("Delete Permanently?", fontWeight = FontWeight.Bold) },
            text = {
                Text("\"${target.originalName}\" will be erased from your phone permanently. This cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        itemToDeleteForever = null
                        scope.launch {
                            TrashManager.deletePermanently(context, target)
                            HapticManager.light()
                            Toast.makeText(context, "Permanently deleted", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete Forever", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToDeleteForever = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Batch Restore Confirmation Dialog
    if (showBatchRestoreConfirm && selectedIds.isNotEmpty()) {
        val targets = trashItems.filter { it.id in selectedIds }
        AlertDialog(
            onDismissRequest = { showBatchRestoreConfirm = false },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(TrashRestoreEmerald.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Restore,
                        contentDescription = null,
                        tint = TrashRestoreEmerald,
                        modifier = Modifier.size(26.dp)
                    )
                }
            },
            title = { Text("Restore ${targets.size} Files?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Selected documents will be restored directly to their original storage locations.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatchRestoreConfirm = false
                        scope.launch {
                            var count = 0
                            targets.forEach { item ->
                                if (TrashManager.restoreFromTrash(context, item).isSuccess) {
                                    count++
                                }
                            }
                            HapticManager.success()
                            Toast.makeText(context, "$count files restored successfully", Toast.LENGTH_SHORT).show()
                            selectedIds = emptySet()
                            isSelectionMode = false
                            if (count > 0) onFileRestored()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TrashRestoreEmerald),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Restore", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchRestoreConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Batch Delete Permanently Confirmation Dialog
    if (showBatchDeleteConfirm && selectedIds.isNotEmpty()) {
        val targets = trashItems.filter { it.id in selectedIds }
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ApusIcons.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(26.dp)
                    )
                }
            },
            title = { Text("Delete ${targets.size} Files Forever?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Selected ${targets.size} file(s) will be permanently deleted from your phone. This action cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatchDeleteConfirm = false
                        scope.launch {
                            targets.forEach { item ->
                                TrashManager.deletePermanently(context, item)
                            }
                            HapticManager.light()
                            Toast.makeText(context, "${targets.size} files deleted permanently", Toast.LENGTH_SHORT).show()
                            selectedIds = emptySet()
                            isSelectionMode = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete Forever", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Restore All Dialog
    if (showRestoreAllConfirm && trashItems.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showRestoreAllConfirm = false },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(TrashRestoreEmerald.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Restore,
                        contentDescription = null,
                        tint = TrashRestoreEmerald,
                        modifier = Modifier.size(26.dp)
                    )
                }
            },
            title = { Text("Restore All Files?", fontWeight = FontWeight.Bold) },
            text = {
                Text("All ${trashItems.size} document(s) will be restored back to their original folders.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRestoreAllConfirm = false
                        scope.launch {
                            val count = TrashManager.restoreAll(context)
                            HapticManager.success()
                            Toast.makeText(context, "$count files restored successfully", Toast.LENGTH_SHORT).show()
                            onFileRestored()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TrashRestoreEmerald),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Restore All", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreAllConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Empty Recycle Bin Dialog
    if (showEmptyTrashConfirm && trashItems.isNotEmpty()) {
        val reclaimText = Formatter.formatFileSize(context, totalSizeBytes)
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ApusIcons.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(26.dp)
                    )
                }
            },
            title = { Text("Empty Recycle Bin?", fontWeight = FontWeight.Bold) },
            text = {
                Text("All ${trashItems.size} files ($reclaimText) will be permanently deleted from your phone. This action cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEmptyTrashConfirm = false
                        scope.launch {
                            val count = TrashManager.emptyTrash(context)
                            HapticManager.light()
                            Toast.makeText(context, "$count files deleted permanently", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete All", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TrashSummaryHeroCard(
    isDark: Boolean,
    itemCount: Int,
    totalSizeFormatted: String,
    onRestoreAllClick: () -> Unit,
    onEmptyTrashClick: () -> Unit
) {
    val gradient = if (isDark) TrashSlateGradientDark else TrashSlateGradientLight
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDark) Color(0xFF31364A) else Color(0xFF282C3C)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (isDark) 4.dp else 10.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = Color(0xFF171923).copy(alpha = 0.35f),
                spotColor = Color(0xFF171923).copy(alpha = 0.35f)
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(gradient))
        ) {
            Box(
                modifier = Modifier
                    .size(140.dp)
                    .align(Alignment.TopEnd)
                    .offset(x = 40.dp, y = (-42).dp)
                    .clip(CircleShape)
                    .background(ApusCoral.copy(alpha = 0.14f))
            )
            Box(
                modifier = Modifier
                    .size(86.dp)
                    .align(Alignment.BottomStart)
                    .offset(x = (-24).dp, y = 30.dp)
                    .clip(CircleShape)
                    .background(TrashRestoreEmerald.copy(alpha = 0.08f))
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(TrashCoralGradient)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ApusIcons.Delete,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Deleted Documents",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp),
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$itemCount ${if (itemCount == 1) "file" else "files"} • $totalSizeFormatted reclaimable",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB8C1D6)
                        )
                    }

                    TactileCard(
                        onClick = onEmptyTrashClick,
                        shape = RoundedCornerShape(100.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFEF4444).copy(alpha = 0.18f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        border = BorderStroke(0.75.dp, Color(0xFFEF4444).copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = ApusIcons.Delete,
                                contentDescription = "Empty Trash",
                                tint = Color(0xFFFCA5A5),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Empty Bin",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFFEE2E2)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = Color.White.copy(alpha = 0.10f)
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Items auto-delete permanently after 30 days",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = Color(0xFF9AA5BE)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onRestoreAllClick)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Restore All",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF6EE7B7)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color(0xFF6EE7B7),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isDark: Boolean,
    bgColor: Color,
    borderColor: Color,
    isFocused: Boolean = false,
    onFocusChange: (Boolean) -> Unit = {}
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (isFocused) 1.25.dp else 0.75.dp,
            color = if (isFocused) ApusCoral else borderColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search deleted documents...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = if (isDark) Color.White else Color(0xFF111827),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(ApusCoral),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocusChange(it.isFocused) }
                )
            }
            if (query.isNotEmpty()) {
                TactileIconButton(
                    onClick = { onQueryChange("") },
                    icon = Icons.Outlined.Close,
                    contentDescription = "Clear search",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 30.dp
                )
            }
        }
    }
}

@Composable
private fun TrashDocumentCard(
    item: TrashItem,
    isDark: Boolean,
    cardBgColor: Color,
    cardBorderColor: Color,
    subtleControlBg: Color,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRestore: () -> Unit,
    onDeletePermanently: () -> Unit
) {
    val context = LocalContext.current
    val formattedDate = remember(item.deletedTimestamp) {
        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(item.deletedTimestamp))
    }
    val selectionDateTime = remember(item.deletedTimestamp) {
        SimpleDateFormat("dd/MM/yyyy, HH:mm", Locale.getDefault()).format(Date(item.deletedTimestamp))
    }
    val formattedSize = remember(item.sizeBytes) {
        Formatter.formatFileSize(context, item.sizeBytes)
    }
    val folderName = remember(item.originalPath) {
        File(item.originalPath).parentFile?.name ?: "Storage"
    }
    val daysRemaining = remember(item.deletedTimestamp) {
        calculateDaysRemaining(item.deletedTimestamp)
    }
    val isUrgent = daysRemaining <= 7

    if (isSelectionMode) {
        val ext = remember(item.originalName) {
            item.originalName.substringAfterLast('.', "pdf").lowercase(Locale.ROOT)
        }
        val drawableRes = remember(ext) {
            when (ext) {
                "doc", "docx" -> R.drawable.ic_word_doc
                "xls", "xlsx" -> R.drawable.ic_excel_doc
                "ppt", "pptx" -> R.drawable.ic_ppt_doc
                else -> R.drawable.ic_pdf_doc
            }
        }
        TactileCard(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(0.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            border = null
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        border = if (isSelected) null else BorderStroke(
                            1.8.dp,
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        ),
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

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Transparent,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Image(
                                painter = painterResource(id = drawableRes),
                                contentDescription = ext.uppercase(Locale.ROOT),
                                modifier = Modifier.size(40.dp),
                                contentScale = ContentScale.Fit
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.originalName.substringBeforeLast('.', item.originalName).ifBlank { item.originalName },
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                letterSpacing = 0.1.sp
                            ),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$selectionDateTime   $formattedSize   •   ${daysRemaining}d left",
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
                    modifier = Modifier.padding(start = 108.dp, end = 16.dp)
                )
            }
        }
        return
    }

    TactileCard(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = cardBgColor
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(0.75.dp, cardBorderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrashDocBadge(originalName = item.originalName, isDark = isDark)

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.originalName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isUrgent) {
                            TrashWarningAmber.copy(alpha = if (isDark) 0.18f else 0.14f)
                        } else {
                            subtleControlBg
                        }
                    ) {
                        Text(
                            text = "${daysRemaining}d left",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = if (isUrgent) TrashWarningAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = folderName,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$formattedSize • Deleted $formattedDate",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSelectionMode) {
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TactileIconButton(
                        onClick = onRestore,
                        icon = Icons.Outlined.Restore,
                        contentDescription = "Restore",
                        tint = TrashRestoreEmerald,
                        containerColor = TrashRestoreEmerald.copy(alpha = if (isDark) 0.14f else 0.10f),
                        size = 36.dp
                    )
                    TactileIconButton(
                        onClick = onDeletePermanently,
                        icon = ApusIcons.Delete,
                        contentDescription = "Delete Forever",
                        tint = MaterialTheme.colorScheme.error,
                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = if (isDark) 0.14f else 0.08f),
                        size = 36.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun TrashDocBadge(originalName: String, isDark: Boolean) {
    val ext = remember(originalName) {
        originalName.substringAfterLast('.', "pdf").lowercase(Locale.ROOT)
    }
    val (drawableRes, bgTint) = remember(ext, isDark) {
        when (ext) {
            "doc", "docx" -> R.drawable.ic_word_doc to Color(0xFF2B7CE9).copy(alpha = if (isDark) 0.16f else 0.09f)
            "xls", "xlsx" -> R.drawable.ic_excel_doc to Color(0xFF18A058).copy(alpha = if (isDark) 0.16f else 0.09f)
            "ppt", "pptx" -> R.drawable.ic_ppt_doc to Color(0xFFE67E22).copy(alpha = if (isDark) 0.16f else 0.09f)
            else -> R.drawable.ic_pdf_doc to ApusCoral.copy(alpha = if (isDark) 0.16f else 0.09f)
        }
    }
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgTint),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = null,
            modifier = Modifier.size(26.dp)
        )
    }
}

@Composable
private fun TrashEmptyState(
    isDark: Boolean,
    cardBgColor: Color,
    cardBorderColor: Color
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(122.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(122.dp)
                        .clip(CircleShape)
                        .background(ApusCoral.copy(alpha = if (isDark) 0.08f else 0.07f))
                )
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(ApusCoral.copy(alpha = if (isDark) 0.14f else 0.12f))
                )
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .shadow(
                            elevation = 12.dp,
                            shape = RoundedCornerShape(22.dp),
                            ambientColor = ApusCoral.copy(alpha = 0.45f),
                            spotColor = ApusCoral.copy(alpha = 0.45f)
                        )
                        .clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(TrashCoralGradient)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ApusIcons.Delete,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Recycle Bin is Empty",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 22.sp,
                    letterSpacing = (-0.3).sp
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Deleted documents stay protected here so you can recover accidentally removed files anytime.",
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(22.dp))

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cardBgColor,
                border = BorderStroke(0.75.dp, cardBorderColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TrashFeatureRow(
                        icon = Icons.Outlined.Restore,
                        iconTint = TrashRestoreEmerald,
                        title = "One-Tap Recovery",
                        subtitle = "Restore deleted documents back to their exact original folder"
                    )
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = cardBorderColor,
                        modifier = Modifier.padding(start = 62.dp)
                    )
                    TrashFeatureRow(
                        icon = Icons.Outlined.Schedule,
                        iconTint = TrashWarningAmber,
                        title = "30-Day Safety Retention",
                        subtitle = "Items remain recoverable for 30 days before auto-deletion"
                    )
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = cardBorderColor,
                        modifier = Modifier.padding(start = 62.dp)
                    )
                    TrashFeatureRow(
                        icon = ApusIcons.Delete,
                        iconTint = ApusCoral,
                        title = "Instant Storage Cleanup",
                        subtitle = "Permanently purge individual files or empty the bin anytime"
                    )
                }
            }
        }
    }
}

@Composable
private fun TrashFeatureRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconTint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TrashSelectionBottomBar(
    isDark: Boolean,
    selectedCount: Int,
    totalCount: Int,
    onRestoreSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onToggleSelectAll: () -> Unit
) {
    val barBg = if (isDark) Color(0xFF15161C) else Color.White
    val borderCol = if (isDark) Color(0xFF282A36) else Color(0xFFE6EAF0)
    val allSelected = totalCount > 0 && selectedCount == totalCount

    Surface(
        color = barBg,
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            HorizontalDivider(thickness = 0.75.dp, color = borderCol)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TrashSelectionBarAction(
                    icon = Icons.Outlined.Restore,
                    label = "Restore",
                    enabled = selectedCount > 0,
                    tint = TrashRestoreEmerald,
                    onClick = onRestoreSelected,
                    modifier = Modifier.weight(1f)
                )
                TrashSelectionBarAction(
                    icon = ApusIcons.Delete,
                    label = "Delete Forever",
                    enabled = selectedCount > 0,
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onDeleteSelected,
                    modifier = Modifier.weight(1f)
                )
                TrashSelectionBarAction(
                    icon = if (allSelected) Icons.Filled.DoneAll else Icons.Outlined.DoneAll,
                    label = if (allSelected) "Unselect All" else "Select All",
                    enabled = totalCount > 0,
                    tint = if (allSelected) ApusCoral else MaterialTheme.colorScheme.onSurface,
                    onClick = onToggleSelectAll,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun TrashSelectionBarAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp)
            .alpha(if (enabled) 1f else 0.35f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun calculateDaysRemaining(deletedTimestamp: Long): Int {
    val retentionMs = 30L * 24 * 60 * 60 * 1000L
    val remainingMs = (deletedTimestamp + retentionMs) - System.currentTimeMillis()
    if (remainingMs <= 0L) return 0
    return ceil(remainingMs / (24.0 * 60 * 60 * 1000.0)).toInt().coerceIn(0, 30)
}
