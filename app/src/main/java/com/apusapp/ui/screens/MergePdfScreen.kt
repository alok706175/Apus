package com.apusapp.ui.screens

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apusapp.data.MergePdfService
import com.apusapp.data.model.MergeConfig
import com.apusapp.data.model.MergePdfItem
import com.apusapp.data.model.MergeUiState
import com.apusapp.data.model.PageOrientationMode
import com.apusapp.ui.components.*
import com.apusapp.ui.viewmodel.MergePdfViewModel
import com.apusapp.utils.AppLockManager
import com.apusapp.utils.HapticManager
import java.io.File
import java.text.DecimalFormat

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MergePdfScreen(
    initialFiles: List<File> = emptyList(),
    onNavigateBack: () -> Unit,
    onOpenMergedPdf: (File) -> Unit,
    mergeViewModel: MergePdfViewModel = viewModel(),
) {
    val items by mergeViewModel.items.collectAsState()
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var previewPdfFile by remember { mutableStateOf<File?>(null) }

    if (previewPdfFile != null) {
        PdfReaderScreen(
            file = previewPdfFile!!,
            recordRecent = false,
            onBack = { previewPdfFile = null }
        )
        return
    }

    fun attemptBack() {
        if (items.isNotEmpty()) {
            showDiscardConfirm = true
        } else {
            onNavigateBack()
        }
    }

    BackHandler { attemptBack() }

    val context = LocalContext.current
    val config by mergeViewModel.config.collectAsState()
    val uiState by mergeViewModel.uiState.collectAsState()


    LaunchedEffect(initialFiles) {
        if (initialFiles.isNotEmpty() && items.isEmpty()) {
            val uris = initialFiles.mapNotNull { file ->
                try {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                } catch (_: Exception) {
                    Uri.fromFile(file)
                }
            }
            if (uris.isNotEmpty()) {
                mergeViewModel.addUris(context, uris)
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        AppLockManager.markSystemActivityFinished()
        if (uris.isNotEmpty()) {
            mergeViewModel.addUris(context, uris)
        }
    }

    var selectedItemForRange by remember { mutableStateOf<MergePdfItem?>(null) }
    var selectedItemForUnlock by remember { mutableStateOf<MergePdfItem?>(null) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var showNameInputDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Merge File",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        if (items.isNotEmpty()) {
                            val totalPages = items.sumOf { it.pageCount }
                            val totalBytes = items.sumOf { it.fileSizeBytes }
                            Text(
                                text = "${items.size} Documents • $totalPages pages • ${formatFileSize(totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    TactileIconButton(onClick = { attemptBack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    if (items.isNotEmpty()) {
                        ClearAllPillButton(onClick = { showClearConfirmDialog = true })
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (items.isEmpty()) {
                EmptyMergeDropzone(
                    onSelectFiles = {
                        AppLockManager.markSystemActivityStarting()
                        filePickerLauncher.launch(arrayOf("application/pdf"))
                    }
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // List of PDF items with Swipe to Dismiss (right-to-left)
                    itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                        val currentItem by rememberUpdatedState(item)
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { dismissValue ->
                                if (dismissValue == SwipeToDismissBoxValue.EndToStart) {
                                    HapticManager.medium()
                                    mergeViewModel.removeItem(currentItem.id)
                                    true
                                } else {
                                    false
                                }
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = true,
                            backgroundContent = {
                                val isSwipingDelete = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
                                val bgColor by animateColorAsState(
                                    targetValue = if (isSwipingDelete) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                    },
                                    label = "swipeBgColor"
                                )
                                val iconTint by animateColorAsState(
                                    targetValue = if (isSwipingDelete) {
                                        MaterialTheme.colorScheme.onError
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                    label = "swipeIconTint"
                                )
                                val iconScale by animateFloatAsState(
                                    targetValue = if (isSwipingDelete) 1.25f else 0.9f,
                                    label = "swipeIconScale"
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(bgColor)
                                        .padding(end = 24.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(
                                        imageVector = com.apusapp.ui.components.ApusIcons.Delete,
                                        contentDescription = "Clear",
                                        tint = iconTint,
                                        modifier = Modifier
                                            .size(26.dp)
                                            .scale(iconScale)
                                    )
                                }
                            },
                            modifier = Modifier.animateItemPlacement()
                        ) {
                            MergeItemCard(
                                index = index,
                                totalCount = items.size,
                                item = item,
                                onMoveUp = { mergeViewModel.moveUp(index) },
                                onMoveDown = { mergeViewModel.moveDown(index) },
                                onMoveToTop = { mergeViewModel.moveToTop(index) },
                                onMoveToBottom = { mergeViewModel.moveToBottom(index) },
                                onEditRange = { selectedItemForRange = item },
                                onUnlock = { selectedItemForUnlock = item },
                                onCardClick = {
                                    if (item.isEncrypted && !item.isUnlocked) {
                                        selectedItemForUnlock = item
                                    } else {
                                        openItemPdf(context, item) { file ->
                                            previewPdfFile = file
                                        }
                                    }
                                },
                            )
                        }
                    }

                    // Add More Files Button (below PDF items and above Merge Options)
                    item {
                        OutlinedButton(
                            onClick = {
                                AppLockManager.markSystemActivityStarting()
                                filePickerLauncher.launch(arrayOf("application/pdf"))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.05f),
                                contentColor = MaterialTheme.colorScheme.primary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Add More Files",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    // Advanced Output Configuration
                    item {
                        MergeOutputConfigCard(
                            config = config,
                            onOrientationChange = { mergeViewModel.setOrientation(it) },
                        )
                    }

                    // Merge Action Button at bottom of scrolling content
                    item {
                        val validCount = items.count { it.isValid }
                        val isReady = validCount >= 2

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TactileButton(
                                onClick = { showNameInputDialog = true },
                                enabled = isReady,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.CallMerge,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isReady) "Merge" else "Add at least 2 valid Files",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (!isReady) {
                                Text(
                                    text = "You need at least 2 valid and unlocked files to proceed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Page Range Selector Dialog
    selectedItemForRange?.let { item ->
        PageRangeDialog(
            item = item,
            onDismiss = { selectedItemForRange = null },
            onApply = { newRange ->
                mergeViewModel.updatePageRange(item.id, newRange)
                selectedItemForRange = null
            },
        )
    }

    // Unlock Password Dialog
    selectedItemForUnlock?.let { item ->
        UnlockPasswordDialog(
            item = item,
            onDismiss = { selectedItemForUnlock = null },
            onUnlock = { password ->
                mergeViewModel.unlockItem(context, item.id, password)
                selectedItemForUnlock = null
            },
        )
    }

    // Clear All Confirmation Dialog
    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Clear All Files?") },
            text = { Text("Are you sure you want to remove all selected PDF documents from the merge queue?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        mergeViewModel.clearAll()
                        showClearConfirmDialog = false
                    },
                ) {
                    Text("Clear All", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Output File Name Dialog before merging
    if (showNameInputDialog) {
        CommonFileNameDialog(
            initialFileName = config.outputFileName,
            title = "Merge Files",
            confirmButtonText = "Merge",
            confirmButtonIcon = Icons.AutoMirrored.Outlined.CallMerge,
            onDismiss = { showNameInputDialog = false },
            onConfirm = { finalName ->
                showNameInputDialog = false
                mergeViewModel.setOutputFileName(finalName)
                mergeViewModel.startMerge(context)
            }
        )
    }

    // UI States: Loading / Processing / Success / Error
    when (val state = uiState) {
        is MergeUiState.LoadingMetadata -> {
            AnalyzingFilesDialog(
                currentCount = state.currentCount,
                totalCount = state.totalCount
            )
        }
        is MergeUiState.Processing -> {
            MergeProcessingDialog(state = state)
        }
        is MergeUiState.Success -> {
            LaunchedEffect(state) {
                HapticManager.success()
            }
            MergeSuccessDialog(
                state = state,
                context = context,
                onOpen = { file ->
                    mergeViewModel.dismissState()
                    onOpenMergedPdf(file)
                },
                onDismiss = {
                    mergeViewModel.resetMerge()
                },
            )
        }
        is MergeUiState.Error -> {
            LaunchedEffect(state) {
                HapticManager.error()
            }
            AlertDialog(
                onDismissRequest = { mergeViewModel.dismissState() },
                title = { Text("Merge Failed", color = MaterialTheme.colorScheme.error) },
                text = { Text(state.message) },
                confirmButton = {
                    Button(onClick = { mergeViewModel.dismissState() }) {
                        Text("OK")
                    }
                },
            )
        }
        MergeUiState.Idle -> {}
    }

    if (showDiscardConfirm) {
        com.apusapp.ui.components.ConfirmDiscardDialog(
            title = "Clear All Files?",
            message = "You have ${items.size} file(s) in your merge list. Do you want to clear all and exit?",
            confirmText = "Clear All",
            dismissText = "Cancel",
            onConfirmDiscard = {
                showDiscardConfirm = false
                mergeViewModel.clearAll()
                onNavigateBack()
            },
            onDismiss = {
                showDiscardConfirm = false
            }
        )
    }
}

@Composable
fun EmptyMergeDropzone(onSelectFiles: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(96.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.CallMerge,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Merge Files",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Combine multiple PDF documents into a single organized file with custom page ranges and ordering.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(28.dp))

        TactileButton(
            onClick = onSelectFiles,
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .height(50.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.UploadFile, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Select Files",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Reorderable PDF Item Card
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MergeItemCard(
    index: Int,
    totalCount: Int,
    item: MergePdfItem,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToTop: () -> Unit,
    onMoveToBottom: () -> Unit,
    onEditRange: () -> Unit,
    onUnlock: () -> Unit,
    onCardClick: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isCorrupted) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .bounceClick { onCardClick() },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Thumbnail with Corner Index Badge Overlay
            Box(
                modifier = Modifier.size(54.dp, 72.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (item.thumbnail != null) {
                        Image(
                            bitmap = item.thumbnail.asImageBitmap(),
                            contentDescription = "Thumbnail",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                imageVector = if (item.isEncrypted && !item.isUnlocked) {
                                    Icons.Outlined.Lock
                                } else {
                                    Icons.Outlined.PictureAsPdf
                                },
                                contentDescription = null,
                                tint = if (item.isEncrypted && !item.isUnlocked) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }

                // Index Tag Badge
                Surface(
                    shape = RoundedCornerShape(topStart = 10.dp, bottomEnd = 8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopStart),
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Details Column (Name, Size, Pages, Page Range Chip)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.fileName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatFileSize(item.fileSizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (item.pageCount > 0) "${item.pageCount} pages" else "Unknown pages",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Status Chips
                if (item.isCorrupted) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = item.errorMessage ?: "Corrupted file",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                } else if (item.isEncrypted && !item.isUnlocked) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.clickable { onUnlock() },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(12.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Password Protected (Tap to Unlock)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                } else {
                    // Page Range Chip
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.clickable { onEditRange() },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FilterFrames,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Pages: ${item.pageRange}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Reorder Controls (Up/Top and Down/Bottom with Long-Press Conversion)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                var isTopIcon by remember(item.id) { mutableStateOf(false) }
                var isBottomIcon by remember(item.id) { mutableStateOf(false) }

                val upEnabled = index > 0
                val downEnabled = index < totalCount - 1

                // 1. Up / Top Action Button
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            enabled = upEnabled,
                            onClick = {
                                HapticManager.light()
                                if (isTopIcon) {
                                    isTopIcon = false
                                    onMoveToTop()
                                } else {
                                    onMoveUp()
                                }
                            },
                            onLongClick = {
                                HapticManager.medium()
                                isTopIcon = !isTopIcon
                                isBottomIcon = false
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Crossfade(
                        targetState = isTopIcon,
                        animationSpec = tween(durationMillis = 200),
                        label = "upIconTransition"
                    ) { showTop ->
                        Icon(
                            imageVector = if (showTop) Icons.Default.VerticalAlignTop else Icons.Default.KeyboardArrowUp,
                            contentDescription = if (showTop) "Move to Top" else "Move Up",
                            tint = if (upEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(if (showTop) 16.dp else 18.dp),
                        )
                    }
                }

                // 2. Down / Bottom Action Button
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            enabled = downEnabled,
                            onClick = {
                                HapticManager.light()
                                if (isBottomIcon) {
                                    isBottomIcon = false
                                    onMoveToBottom()
                                } else {
                                    onMoveDown()
                                }
                            },
                            onLongClick = {
                                HapticManager.medium()
                                isBottomIcon = !isBottomIcon
                                isTopIcon = false
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Crossfade(
                        targetState = isBottomIcon,
                        animationSpec = tween(durationMillis = 200),
                        label = "downIconTransition"
                    ) { showBottom ->
                        Icon(
                            imageVector = if (showBottom) Icons.Default.VerticalAlignBottom else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (showBottom) "Move to Bottom" else "Move Down",
                            tint = if (downEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(if (showBottom) 16.dp else 18.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Output Configuration Card
 */
@Composable
fun MergeOutputConfigCard(
    config: MergeConfig,
    onOrientationChange: (PageOrientationMode) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Merge Options",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Orientation Selection
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Page Orientation",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                var orientationExpanded by remember { mutableStateOf(false) }
                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { orientationExpanded = true }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = config.orientationMode.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Icon(
                                imageVector = if (orientationExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = "Select Page Orientation",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = orientationExpanded,
                        onDismissRequest = { orientationExpanded = false },
                        modifier = Modifier.fillMaxWidth(0.75f)
                    ) {
                        PageOrientationMode.entries.forEach { mode ->
                            val isSelected = config.orientationMode == mode
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = mode.displayName,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                trailingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    onOrientationChange(mode)
                                    orientationExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dialog to configure output file name before merging
 */
@Composable
fun MergeFileNameDialog(
    initialFileName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var rawInput by remember {
        mutableStateOf(initialFileName.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), ""))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Text(
                        text = "File Name",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                // File Name Input
                OutlinedTextField(
                    value = rawInput,
                    onValueChange = { input ->
                        rawInput = input.replace(".pdf", "", ignoreCase = true)
                    },
                    label = { Text("File Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        Text(
                            text = ".pdf",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                // Actions: Cancel & Merge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Cancel")
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Button(
                        onClick = {
                            val clean = rawInput.trim()
                            val finalName = if (clean.isBlank()) {
                                initialFileName
                            } else {
                                "$clean.pdf"
                            }
                            onConfirm(finalName)
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.CallMerge,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Merge",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Bottom Sticky Bar
 */
@Composable
fun MergeBottomActionBar(
    items: List<MergePdfItem>,
    onMergeClick: () -> Unit,
) {
    val validCount = items.count { it.isValid }
    val isReady = validCount >= 2

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TactileButton(
                onClick = onMergeClick,
                enabled = isReady,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(imageVector = Icons.AutoMirrored.Outlined.CallMerge, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isReady) "Merge" else "Add at least 2 valid Files",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isReady) {
                Text(
                    text = "You need at least 2 valid and unlocked files to proceed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Page Range Customization Dialog
 */
@Composable
fun PageRangeDialog(
    item: MergePdfItem,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    var rangeType by remember { mutableStateOf(if (item.pageRange.equals("All", ignoreCase = true)) "all" else "custom") }
    var customRangeText by remember { mutableStateOf(if (item.pageRange.equals("All", ignoreCase = true)) "" else item.pageRange) }

    val totalPages = item.pageCount
    val parsedIndices = remember(customRangeText, totalPages) {
        MergePdfService.parsePageRange(if (rangeType == "all") "All" else customRangeText, totalPages)
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.padding(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "Select Page Range",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                Text(
                    text = "${item.fileName} (${totalPages} pages total)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Radio Options
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { rangeType = "all" },
                    ) {
                        RadioButton(
                            selected = rangeType == "all",
                            onClick = { rangeType = "all" },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("All Pages (1 - $totalPages)", fontWeight = FontWeight.Medium)
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { rangeType = "custom" },
                    ) {
                        RadioButton(
                            selected = rangeType == "custom",
                            onClick = { rangeType = "custom" },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Custom Page Range", fontWeight = FontWeight.Medium)
                    }
                }

                if (rangeType == "custom") {
                    OutlinedTextField(
                        value = customRangeText,
                        onValueChange = { customRangeText = it },
                        label = { Text("e.g. 1-3, 5, 8-$totalPages") },
                        placeholder = { Text("1-$totalPages") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )

                    Text(
                        text = "Selected ${parsedIndices.size} of $totalPages pages",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val finalRange = if (rangeType == "all" || customRangeText.isBlank()) "All" else customRangeText
                            onApply(finalRange)
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Apply Range")
                    }
                }
            }
        }
    }
}

/**
 * Unlock Password Dialog
 */
@Composable
fun UnlockPasswordDialog(
    item: MergePdfItem,
    onDismiss: () -> Unit,
    onUnlock: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var isPasswordVisible by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.padding(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Unlock Document",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Text(
                    text = "'${item.fileName}' is password protected. Enter the password to include it in the merge.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                            Icon(
                                imageVector = if (isPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { if (password.isNotEmpty()) onUnlock(password) },
                        enabled = password.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Unlock")
                    }
                }
            }
        }
    }
}

/**
 * Animated Progress Dialog
 */
@Composable
fun MergeProcessingDialog(state: MergeUiState.Processing) {
    Dialog(onDismissRequest = {}) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.padding(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.size(56.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 5.dp,
                )

                Text(
                    text = "Merging Documents",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )

                Text(
                    text = state.stepDescription,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                )

                Text(
                    text = "${(state.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Success Dialog with Preview & Share Actions
 */
@Composable
fun MergeSuccessDialog(
    state: MergeUiState.Success,
    context: Context,
    onOpen: (File) -> Unit,
    onDismiss: () -> Unit,
) {
    var showSaveLocationDialog by remember { mutableStateOf(false) }
    var showApusSaveDialog by remember { mutableStateOf(false) }

    if (showApusSaveDialog) {
        CommonFileNameDialog(
            initialFileName = state.file.nameWithoutExtension,
            title = "Save Merged PDF",
            confirmButtonText = "Save",
            confirmButtonIcon = Icons.Default.Save,
            onDismiss = { showApusSaveDialog = false },
            onConfirm = { finalFileName ->
                showApusSaveDialog = false
                savePdfToDownloads(context, state.file, finalFileName)
            }
        )
    }

    if (showSaveLocationDialog) {
        com.apusapp.ui.components.SaveLocationSelectionDialog(
            currentLocation = com.apusapp.utils.StorageLocationManager.getLocation(context),
            languageViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
            onLocationSelected = {
                showSaveLocationDialog = false
                savePdfToDownloads(context, state.file)
            },
            onDismiss = { showSaveLocationDialog = false }
        )
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top-right close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Green Success Checkmark
                AnimatedSuccessCheckmark(
                    size = 64.dp,
                    modifier = Modifier.padding(vertical = 4.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "PDF Merged Successfully!",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Your merged PDF has been saved to your device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Summary Badge Card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Output File", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = state.fileName,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).padding(start = 12.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Total Pages", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${state.totalPages} pages", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Total Size", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatFileSize(state.fileSizeBytes), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // 3 Vertically Stacked Action Buttons
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Open PDF (Filled button, no left icon)
                    Button(
                        onClick = { onOpen(state.file) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text(
                            text = "Open PDF",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        )
                    }

                    // 2. Share (Outlined button like Save to Device, with share icon)
                    OutlinedButton(
                        onClick = { sharePdfFile(context, state.file) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Share",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                        )
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, 3)
    return DecimalFormat("#,##0.#").format(bytes / Math.pow(1024.0, digitGroups.toDouble())) + " " + units[digitGroups]
}

private fun sharePdfFile(context: Context, file: File) {
    try {
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(context, "File does not exist or is empty", Toast.LENGTH_SHORT).show()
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
            clipData = android.content.ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share Merged PDF").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val resInfoList = context.packageManager.queryIntentActivities(chooser, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        for (resolveInfo in resInfoList) {
            val pkg = resolveInfo.activityInfo.packageName
            context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(context, "Failed to share: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

private fun savePdfToDownloads(context: Context, file: File, finalName: String = file.name): Boolean {
    return try {
        val savedFile = com.apusapp.utils.StorageLocationManager.savePdfToStorage(context, file, finalName)
        val folderName = com.apusapp.utils.StorageLocationManager.getFolderDisplayName(context)
        Toast.makeText(context, "Saved to $folderName: ${savedFile.name}", Toast.LENGTH_LONG).show()
        true
    } catch (e: Exception) {
        Toast.makeText(context, "Failed to save: ${e.message}", Toast.LENGTH_SHORT).show()
        false
    }
}

private fun openItemPdf(context: Context, item: MergePdfItem, onFileReady: (File) -> Unit) {
    if (item.isCorrupted) {
        Toast.makeText(context, item.errorMessage ?: "This PDF file is corrupted", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        if (item.uri.scheme == "file") {
            val f = item.uri.path?.let { File(it) }
            if (f != null && f.exists() && f.length() > 0L) {
                onFileReady(f)
                return
            }
        }
        val previewDir = File(context.cacheDir, "previews").apply { mkdirs() }
        val cached = File(previewDir, item.fileName)
        if (cached.exists() && cached.length() > 0L) {
            onFileReady(cached)
            return
        }

        context.contentResolver.openInputStream(item.uri)?.use { input ->
            cached.outputStream().use { output -> input.copyTo(output) }
        }
        if (cached.exists() && cached.length() > 0L) {
            onFileReady(cached)
        } else {
            Toast.makeText(context, "Cannot open PDF file", Toast.LENGTH_SHORT).show()
        }
    } catch (e: Exception) {
        Toast.makeText(context, "Failed to open PDF: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}
