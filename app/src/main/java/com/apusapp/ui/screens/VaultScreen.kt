package com.apusapp.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import com.apusapp.ui.components.PinSetupDialog
import com.apusapp.ui.components.TactileButton
import com.apusapp.ui.components.TactileCard
import com.apusapp.ui.components.TactileIconButton
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.AppLockManager
import com.apusapp.utils.AppLockType
import com.apusapp.utils.HapticManager
import com.apusapp.utils.TrashManager
import com.apusapp.utils.VaultManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class VaultFileUiItem(
    val file: File,
    val originalName: String,
    val originalFolderName: String
)

private val VaultCoralGradient = listOf(Color(0xFFFF6B4A), Color(0xFFE11D48))
private val VaultObsidianGradientLight = listOf(Color(0xFF141824), Color(0xFF1F2537))
private val VaultObsidianGradientDark = listOf(Color(0xFF181C28), Color(0xFF23293B))

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("UNUSED_PARAMETER")
@Composable
fun VaultScreen(
    onBack: () -> Unit,
    onOpenPdf: (File) -> Unit,
    languageViewModel: LanguageViewModel,
    onSetupLock: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    BackHandler {
        VaultManager.clearVaultCache(context)
        onBack()
    }

    var vaultFiles by remember { mutableStateOf(VaultManager.getVaultFiles(context)) }
    val lockType by AppLockManager.lockTypeFlow.collectAsState()
    val isLockConfigured = lockType != AppLockType.NONE || AppLockManager.isLockConfigured(context)

    var searchQuery by remember { mutableStateOf("") }
    var sortByName by remember { mutableStateOf(false) }

    var fileToDelete by remember { mutableStateOf<File?>(null) }
    var fileToRestore by remember { mutableStateOf<File?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedFiles by remember { mutableStateOf<Set<File>>(emptySet()) }
    var showBatchRestoreDialog by remember { mutableStateOf(false) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var showAddChooserSheet by remember { mutableStateOf(false) }
    var processingLabel by remember { mutableStateOf<String?>(null) }
    var showRestoreAllDialog by remember { mutableStateOf(false) }
    var showRestoreSecurityCheck by remember { mutableStateOf(false) }
    var showDataSafetyDialog by remember { mutableStateOf(false) }
    var showVaultMoreMenu by remember { mutableStateOf(false) }

    // Mandatory passcode setup states
    var pendingImportUris by remember { mutableStateOf<List<Uri>?>(null) }
    var pendingFolderUri by remember { mutableStateOf<Uri?>(null) }
    var showMandatoryPinDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedFiles = emptySet()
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

    fun refresh() {
        val updated = VaultManager.getVaultFiles(context)
        vaultFiles = updated
        selectedFiles = selectedFiles.intersect(updated.toSet())
        if (updated.isEmpty()) {
            isSelectionMode = false
            selectedFiles = emptySet()
        }
    }

    val vaultItems = remember(vaultFiles) {
        vaultFiles.map { f ->
            VaultFileUiItem(
                file = f,
                originalName = VaultManager.getOriginalFileName(context, f),
                originalFolderName = VaultManager.getOriginalFolderName(context, f)
            )
        }
    }

    val filteredItems = remember(vaultItems, searchQuery, sortByName) {
        val query = searchQuery.trim()
        val matched = if (query.isEmpty()) {
            vaultItems
        } else {
            vaultItems.filter {
                it.originalName.contains(query, ignoreCase = true) ||
                    it.originalFolderName.contains(query, ignoreCase = true)
            }
        }
        if (sortByName) {
            matched.sortedBy { it.originalName.lowercase(Locale.getDefault()) }
        } else {
            matched
        }
    }

    val totalVaultBytes = remember(vaultFiles) {
        vaultFiles.sumOf { it.length() }
    }

    fun openVaultItem(file: File) {
        scope.launch {
            processingLabel = "Decrypting document..."
            val decryptedTemp = withContext(Dispatchers.IO) {
                VaultManager.decryptVaultFileToTemp(context, file)
            }
            processingLabel = null
            if (decryptedTemp != null) {
                onOpenPdf(decryptedTemp)
            } else {
                Toast.makeText(context, "Failed to decrypt PDF preview", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun executeAddFiles(uris: List<Uri>) {
        scope.launch {
            processingLabel = "Encrypting & securing ${uris.size} file${if (uris.size == 1) "" else "s"}..."
            val imported = withContext(Dispatchers.IO) {
                var count = 0
                uris.forEach { uri ->
                    if (VaultManager.importDocumentUri(context, uri)) {
                        count++
                    }
                }
                count
            }
            processingLabel = null
            refresh()
            HapticManager.success()
            if (imported > 0) {
                Toast.makeText(context, "Added $imported PDF(s) to Private Vault", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Failed to import selected files", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun executeAddFolder(treeUri: Uri) {
        scope.launch {
            processingLabel = "Encrypting folder contents..."
            val count = withContext(Dispatchers.IO) {
                VaultManager.importFolderTree(context, treeUri)
            }
            processingLabel = null
            refresh()
            HapticManager.success()
            if (count > 0) {
                Toast.makeText(context, "Added $count PDF(s) from folder to Private Vault", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "No PDF documents found in selected folder", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val importMultiplePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri>? ->
        if (!uris.isNullOrEmpty()) {
            val needsSecurity = !AppLockManager.isLockConfigured(context)
            if (needsSecurity) {
                pendingImportUris = uris
                showMandatoryPinDialog = true
                Toast.makeText(context, "Please set a Vault security lock first (Mandatory)", Toast.LENGTH_SHORT).show()
            } else {
                executeAddFiles(uris)
            }
        }
    }

    val importFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        treeUri?.let {
            val needsSecurity = !AppLockManager.isLockConfigured(context)
            if (needsSecurity) {
                pendingFolderUri = it
                showMandatoryPinDialog = true
                Toast.makeText(context, "Please set a Vault security lock first (Mandatory)", Toast.LENGTH_SHORT).show()
            } else {
                executeAddFolder(it)
            }
        }
    }

    val cardBgColor = if (isDark) Color(0xFF17181E) else Color.White
    val cardBorderColor = if (isDark) Color(0xFF272934) else Color(0xFFE6EAF0)
    val subtleControlBg = if (isDark) Color(0xFF22242D) else Color(0xFFF1F4F8)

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
                        val allSelected = vaultFiles.isNotEmpty() && selectedFiles.size == vaultFiles.size
                        IconButton(
                            onClick = {
                                selectedFiles = if (allSelected) emptySet() else vaultFiles.toSet()
                                HapticManager.light()
                            }
                        ) {
                            Icon(
                                imageVector = if (allSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                contentDescription = if (allSelected) "Unselect All" else "Select All",
                                tint = if (allSelected) ApusCoral else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Box(modifier = Modifier.padding(start = 8.dp)) {
                            TactileIconButton(
                                onClick = {
                                    VaultManager.clearVaultCache(context)
                                    onBack()
                                },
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
                            text = "${selectedFiles.size} selected",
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
                                    .background(Brush.linearGradient(VaultCoralGradient)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = ApusIcons.PrivateVault,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Private Vault",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 18.sp,
                                        letterSpacing = (-0.2).sp
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isLockConfigured) "AES-256 Encrypted" else "Passcode Not Set",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = if (isLockConfigured) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        ApusCoral
                                    }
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
                                selectedFiles = emptySet()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Exit Selection"
                            )
                        }
                    } else {
                        // Lock & Exit pill button
                        TactileCard(
                            onClick = {
                                VaultManager.clearVaultCache(context)
                                onBack()
                            },
                            shape = RoundedCornerShape(100.dp),
                            colors = CardDefaults.cardColors(containerColor = subtleControlBg),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                            border = BorderStroke(0.75.dp, cardBorderColor)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = "Lock & Exit",
                                    tint = ApusCoral,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Lock",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Box(modifier = Modifier.padding(end = 6.dp)) {
                            TactileIconButton(
                                onClick = { showVaultMoreMenu = true },
                                icon = Icons.Default.MoreVert,
                                contentDescription = "More Options",
                                tint = MaterialTheme.colorScheme.onSurface,
                                containerColor = Color.Transparent,
                                size = 38.dp
                            )
                            DropdownMenu(
                                expanded = showVaultMoreMenu,
                                onDismissRequest = { showVaultMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Add Files / Folders") },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Add, contentDescription = null, tint = ApusCoral)
                                    },
                                    onClick = {
                                        showVaultMoreMenu = false
                                        showAddChooserSheet = true
                                    }
                                )
                                if (vaultFiles.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("Select Multiple") },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.Checklist, contentDescription = null)
                                        },
                                        onClick = {
                                            showVaultMoreMenu = false
                                            isSelectionMode = true
                                        }
                                    )
                                }
                                if (vaultFiles.size > 1) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(if (sortByName) "Sort by Newest" else "Sort by Name (A–Z)")
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.SwapVert, contentDescription = null)
                                        },
                                        onClick = {
                                            showVaultMoreMenu = false
                                            sortByName = !sortByName
                                        }
                                    )
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                if (!isLockConfigured) {
                                    DropdownMenuItem(
                                        text = { Text("Set Vault Passcode") },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = ApusCoral)
                                        },
                                        onClick = {
                                            showVaultMoreMenu = false
                                            showMandatoryPinDialog = true
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Restore All to Original Paths") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.Restore,
                                            contentDescription = null,
                                            tint = if (vaultFiles.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    onClick = {
                                        showVaultMoreMenu = false
                                        showRestoreAllDialog = true
                                    },
                                    enabled = vaultFiles.isNotEmpty()
                                )
                                DropdownMenuItem(
                                    text = { Text("Data Safety Advisory") },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Security, contentDescription = null)
                                    },
                                    onClick = {
                                        showVaultMoreMenu = false
                                        showDataSafetyDialog = true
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
            if (vaultFiles.isEmpty() && processingLabel == null) {
                VaultEmptyState(
                    isDark = isDark,
                    cardBgColor = cardBgColor,
                    cardBorderColor = cardBorderColor,
                    isLockConfigured = isLockConfigured,
                    onSetupPinClick = { showMandatoryPinDialog = true },
                    onAddClick = { showAddChooserSheet = true },
                    onSafetyInfoClick = { showDataSafetyDialog = true }
                )
            } else {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val isWide = maxWidth >= 700.dp

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (isWide) 2 else 1),
                        modifier = Modifier
                            .widthIn(max = 980.dp)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(
                            start = if (isWide) 24.dp else 16.dp,
                            end = if (isWide) 24.dp else 16.dp,
                            top = 12.dp,
                            bottom = if (isSelectionMode) 104.dp else 96.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // 1. Sleek Obsidian & Coral Security Hero Card
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            VaultHeroStatusCard(
                                isDark = isDark,
                                fileCount = vaultFiles.size,
                                totalBytes = totalVaultBytes,
                                isLockConfigured = isLockConfigured,
                                onSetLockClick = { showMandatoryPinDialog = true },
                                onSafetyInfoClick = { showDataSafetyDialog = true }
                            )
                        }

                        // 2. Search Bar (when vault has files)
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            VaultSearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                isDark = isDark,
                                bgColor = cardBgColor,
                                borderColor = cardBorderColor,
                                isFocused = isSearchFocused,
                                onFocusChange = { isSearchFocused = it }
                            )
                        }

                        // 3. Section Header Row
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "PROTECTED DOCUMENTS (${filteredItems.size})",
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
                                    if (vaultFiles.size > 1) {
                                        Surface(
                                            onClick = {
                                                sortByName = !sortByName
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
                                                    text = if (sortByName) "A–Z" else "Newest",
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

                        // 4. Empty search match state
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
                                            text = "No matching documents found",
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
                            // 5. Vault File Cards
                            items(filteredItems, key = { it.file.absolutePath }) { item ->
                                val isSelected = selectedFiles.contains(item.file)
                                VaultDocumentCard(
                                    item = item,
                                    isDark = isDark,
                                    cardBgColor = cardBgColor,
                                    cardBorderColor = cardBorderColor,
                                    subtleControlBg = subtleControlBg,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = isSelected,
                                    onClick = {
                                        if (isSelectionMode) {
                                            selectedFiles = if (isSelected) {
                                                selectedFiles - item.file
                                            } else {
                                                selectedFiles + item.file
                                            }
                                        } else {
                                            openVaultItem(item.file)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) {
                                            isSelectionMode = true
                                            selectedFiles = setOf(item.file)
                                        } else {
                                            selectedFiles = if (isSelected) {
                                                selectedFiles - item.file
                                            } else {
                                                selectedFiles + item.file
                                            }
                                        }
                                    },
                                    onRestoreClick = { fileToRestore = item.file },
                                    onDeleteClick = { fileToDelete = item.file }
                                )
                            }
                        }
                    }
                }
            }

            // Floating Add Pill when populated & not selecting
            AnimatedVisibility(
                visible = vaultFiles.isNotEmpty() && !isSelectionMode && processingLabel == null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(end = 20.dp, bottom = 20.dp)
            ) {
                TactileCard(
                    onClick = { showAddChooserSheet = true },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = ApusCoral),
                    elevation = CardDefaults.cardElevation(defaultElevation = 6.dp, pressedElevation = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add to Vault",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Add to Vault",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }

            // Bottom Selection Action Bar (matching Apus light/dark design)
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                VaultSelectionBottomBar(
                    isDark = isDark,
                    selectedCount = selectedFiles.size,
                    totalCount = vaultFiles.size,
                    onOpen = {
                        selectedFiles.singleOrNull()?.let { openVaultItem(it) }
                    },
                    onRestore = { showBatchRestoreDialog = true },
                    onDelete = { showBatchDeleteDialog = true },
                    onToggleSelectAll = {
                        selectedFiles = if (selectedFiles.size == vaultFiles.size) {
                            emptySet()
                        } else {
                            vaultFiles.toSet()
                        }
                        HapticManager.light()
                    }
                )
            }

            // Smooth Blocking Processing Overlay (Encrypting / Decrypting)
            AnimatedVisibility(
                visible = processingLabel != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (isDark) Color.Black.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.78f)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = cardBgColor,
                        border = BorderStroke(1.dp, cardBorderColor),
                        shadowElevation = 12.dp,
                        modifier = Modifier.widthIn(min = 240.dp, max = 310.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(52.dp),
                                    strokeWidth = 3.dp,
                                    color = ApusCoral
                                )
                                Icon(
                                    imageVector = ApusIcons.PrivateVault,
                                    contentDescription = null,
                                    tint = ApusCoral,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = processingLabel ?: "Processing...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "AES-256 GCM Hardware Encryption",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    // Chooser BottomSheet for Adding Files or Folders
    if (showAddChooserSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAddChooserSheet = false },
            sheetState = sheetState,
            containerColor = if (isDark) Color(0xFF17181E) else Color.White,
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
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(VaultCoralGradient)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ApusIcons.PrivateVault,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Add to Private Vault",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Files are encrypted and hidden from other apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                TactileCard(
                    onClick = {
                        showAddChooserSheet = false
                        importMultiplePicker.launch(arrayOf("application/pdf"))
                    },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = subtleControlBg),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    border = BorderStroke(0.75.dp, cardBorderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(ApusCoral.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PictureAsPdf,
                                contentDescription = null,
                                tint = ApusCoral,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Add PDF Files",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Select one or multiple documents from storage",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                TactileCard(
                    onClick = {
                        showAddChooserSheet = false
                        importFolderPicker.launch(null)
                    },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = subtleControlBg),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    border = BorderStroke(0.75.dp, cardBorderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color(0xFF3B82F6).copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CreateNewFolder,
                                contentDescription = null,
                                tint = Color(0xFF3B82F6),
                                modifier = Modifier.size(23.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Import Entire Folder",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Move all PDFs in a folder & subfolders into Vault",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        )
                    }
                }
            }
        }
    }

    // Mandatory PIN Setup Dialog when adding to vault without lock configured
    if (showMandatoryPinDialog) {
        PinSetupDialog(
            languageViewModel = languageViewModel,
            targetLength = 4,
            allowLengthToggle = true,
            titlePrefix = "Vault",
            onPinSetSuccess = { lengthSet ->
                val finalType = if (lengthSet == 6) AppLockType.PIN_6 else AppLockType.PIN_4
                AppLockManager.setLockType(context, finalType)
                showMandatoryPinDialog = false
                HapticManager.success()
                Toast.makeText(context, "Vault Passcode configured successfully!", Toast.LENGTH_SHORT).show()

                pendingImportUris?.let { uris ->
                    executeAddFiles(uris)
                    pendingImportUris = null
                }
                pendingFolderUri?.let { folderUri ->
                    executeAddFolder(folderUri)
                    pendingFolderUri = null
                }
            },
            onDismiss = {
                showMandatoryPinDialog = false
                if (pendingImportUris != null || pendingFolderUri != null) {
                    pendingImportUris = null
                    pendingFolderUri = null
                    Toast.makeText(context, "Cancelled. Setting a passcode is mandatory for Private Vault.", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // Direct Restore File Dialog
    if (fileToRestore != null) {
        val targetFile = fileToRestore!!
        val origName = VaultManager.getOriginalFileName(context, targetFile)
        val origFolder = VaultManager.getOriginalFolderName(context, targetFile)
        val origPath = VaultManager.getOriginalFolderPath(context, targetFile) ?: "Default Storage Location"

        AlertDialog(
            onDismissRequest = { fileToRestore = null },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(ApusCoral.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Restore,
                        contentDescription = null,
                        tint = ApusCoral,
                        modifier = Modifier.size(26.dp)
                    )
                }
            },
            title = { Text("Restore File?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "This file will be decrypted and returned to its original folder with its original file name:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = subtleControlBg,
                        border = BorderStroke(0.75.dp, cardBorderColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, tint = ApusCoral, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(origName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Folder, contentDescription = null, tint = Color(0xFF3B82F6), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(origFolder, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                text = origPath,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        fileToRestore = null
                        scope.launch {
                            processingLabel = "Restoring file..."
                            val restored = withContext(Dispatchers.IO) {
                                VaultManager.restoreFromVault(context, targetFile)
                            }
                            processingLabel = null
                            if (restored != null) {
                                Toast.makeText(context, "Restored \"${restored.name}\" to \"$origFolder\"", Toast.LENGTH_SHORT).show()
                                refresh()
                            } else {
                                Toast.makeText(context, "Restore failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ApusCoral),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Restore", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToRestore = null }) { Text("Cancel") }
            }
        )
    }

    // Batch Restore Dialog
    if (showBatchRestoreDialog && selectedFiles.isNotEmpty()) {
        val countToRestore = selectedFiles.size
        val targets = selectedFiles.toList()
        AlertDialog(
            onDismissRequest = { showBatchRestoreDialog = false },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(ApusCoral.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Restore, contentDescription = null, tint = ApusCoral, modifier = Modifier.size(26.dp))
                }
            },
            title = { Text("Restore $countToRestore Files?", fontWeight = FontWeight.Bold) },
            text = {
                Text("All selected files will be decrypted and restored directly back into their original folders with their exact original file and folder names.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatchRestoreDialog = false
                        scope.launch {
                            processingLabel = "Restoring $countToRestore files..."
                            val successCount = withContext(Dispatchers.IO) {
                                var count = 0
                                targets.forEach { vf ->
                                    if (VaultManager.restoreFromVault(context, vf) != null) {
                                        count++
                                    }
                                }
                                count
                            }
                            processingLabel = null
                            Toast.makeText(context, "Restored $successCount files to their original folders", Toast.LENGTH_SHORT).show()
                            selectedFiles = emptySet()
                            isSelectionMode = false
                            refresh()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ApusCoral),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Restore All", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchRestoreDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Batch Delete Dialog
    if (showBatchDeleteDialog && selectedFiles.isNotEmpty()) {
        val countToDelete = selectedFiles.size
        val targets = selectedFiles.toList()
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(ApusIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(24.dp))
                }
            },
            title = { Text("Delete $countToDelete Files?", fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to permanently delete the selected $countToDelete files from Vault? This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        showBatchDeleteDialog = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                targets.forEach { vf ->
                                    VaultManager.deleteFromVault(context, vf)
                                }
                            }
                            Toast.makeText(context, "Deleted $countToDelete files", Toast.LENGTH_SHORT).show()
                            selectedFiles = emptySet()
                            isSelectionMode = false
                            refresh()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete All", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Single Delete Dialog
    if (fileToDelete != null) {
        val targetDelete = fileToDelete!!
        val origName = VaultManager.getOriginalFileName(context, targetDelete)
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(ApusIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(24.dp))
                }
            },
            title = { Text("Delete Permanently?", fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to permanently delete \"$origName\" from Vault? This action cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        fileToDelete = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                VaultManager.deleteFromVault(context, targetDelete)
                            }
                            refresh()
                            HapticManager.light()
                            Toast.makeText(context, "File deleted", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) { Text("Cancel") }
            }
        )
    }

    // Security Gate before Restore All
    if (showRestoreSecurityCheck) {
        val customSecurityTitle = when (lockType) {
            AppLockType.PATTERN -> "Draw pattern to Restore All items From Vault"
            else -> "Confirm Passcode to Restore All items From Vault"
        }

        AppLockScreen(
            languageViewModel = languageViewModel,
            customTitle = customSecurityTitle,
            customSubtitle = "Restores all vault files to original folders and clears Recycle Bin",
            onUnlocked = {
                showRestoreSecurityCheck = false
                scope.launch {
                    processingLabel = "Restoring all vault files..."
                    val count = withContext(Dispatchers.IO) {
                        val restored = VaultManager.restoreAllVaultFilesToOriginalPaths(context)
                        TrashManager.emptyTrash(context)
                        restored
                    }
                    processingLabel = null
                    Toast.makeText(context, "Restored $count file(s) to original folders & cleared Recycle Bin", Toast.LENGTH_LONG).show()
                    refresh()
                }
            },
            onDismiss = {
                showRestoreSecurityCheck = false
            }
        )
        return
    }

    // Restore All Dialog
    if (showRestoreAllDialog && vaultFiles.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showRestoreAllDialog = false },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(ApusCoral.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Restore, contentDescription = null, tint = ApusCoral, modifier = Modifier.size(26.dp))
                }
            },
            title = { Text("Restore All Files to Original Paths?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("All ${vaultFiles.size} document(s) in your Private Vault will be decrypted and safely restored to the exact folders they came from.")
                    Text(
                        text = "Recycle Bin will also be emptied so your data is clean if you plan to clear data or uninstall Apus.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRestoreAllDialog = false
                        if (AppLockManager.getLockType(context) != AppLockType.NONE) {
                            showRestoreSecurityCheck = true
                        } else {
                            scope.launch {
                                processingLabel = "Restoring all vault files..."
                                val count = withContext(Dispatchers.IO) {
                                    val restored = VaultManager.restoreAllVaultFilesToOriginalPaths(context)
                                    TrashManager.emptyTrash(context)
                                    restored
                                }
                                processingLabel = null
                                Toast.makeText(context, "Restored $count file(s) to original folders & cleared Recycle Bin", Toast.LENGTH_LONG).show()
                                refresh()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ApusCoral),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Restore All", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreAllDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Data Safety Notice Dialog
    if (showDataSafetyDialog) {
        AlertDialog(
            onDismissRequest = { showDataSafetyDialog = false },
            shape = RoundedCornerShape(24.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(ApusCoral.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = ApusCoral, modifier = Modifier.size(26.dp))
                }
            },
            title = { Text("Vault Data Safety Notice", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "• Private Vault files are encrypted with AES-256 GCM exclusively on your phone for maximum privacy.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f))
                    ) {
                        Text(
                            text = "Important: If you uninstall Apus or clear app storage in Android Settings, Private Vault files will be erased by the operating system.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Text(
                        text = "• Tip: Before uninstalling Apus or switching devices, use 'Restore All to Original Paths' from the top menu to back up your files.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showDataSafetyDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = ApusCoral),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Understood", fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@Composable
private fun VaultHeroStatusCard(
    isDark: Boolean,
    fileCount: Int,
    totalBytes: Long,
    isLockConfigured: Boolean,
    onSetLockClick: () -> Unit,
    onSafetyInfoClick: () -> Unit
) {
    val gradient = if (isDark) VaultObsidianGradientDark else VaultObsidianGradientLight
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDark) Color(0xFF31384D) else Color(0xFF282F42)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (isDark) 4.dp else 10.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = Color(0xFF141824).copy(alpha = 0.35f),
                spotColor = Color(0xFF141824).copy(alpha = 0.35f)
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(gradient))
        ) {
            // Subtle decorative ambient circles for depth
            Box(
                modifier = Modifier
                    .size(140.dp)
                    .align(Alignment.TopEnd)
                    .offset(x = 38.dp, y = (-42).dp)
                    .clip(CircleShape)
                    .background(ApusCoral.copy(alpha = 0.14f))
            )
            Box(
                modifier = Modifier
                    .size(90.dp)
                    .align(Alignment.BottomStart)
                    .offset(x = (-24).dp, y = 32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.04f))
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
                            .background(Brush.linearGradient(VaultCoralGradient)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ApusIcons.PrivateVault,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(23.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Encrypted Storage",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp),
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$fileCount ${if (fileCount == 1) "document" else "documents"} • ${formatVaultFileSize(totalBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB8C1D6)
                        )
                    }

                    // Lock status / Set Passcode pill
                    if (isLockConfigured) {
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = Color(0xFF10B981).copy(alpha = 0.16f),
                            border = BorderStroke(0.75.dp, Color(0xFF10B981).copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF34D399))
                                )
                                Text(
                                    text = "Passcode On",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFA7F3D0)
                                )
                            }
                        }
                    } else {
                        TactileCard(
                            onClick = onSetLockClick,
                            shape = RoundedCornerShape(100.dp),
                            colors = CardDefaults.cardColors(containerColor = ApusCoral),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Set Lock",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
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
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = Color(0xFFFF8A78),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "AES-256 GCM • Local Hardware Key",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = Color(0xFF9AA5BE)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onSafetyInfoClick)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Safety Info",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFF8A78)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color(0xFFFF8A78),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultSearchBar(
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
                        text = "Search hidden documents...",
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
private fun VaultDocumentCard(
    item: VaultFileUiItem,
    isDark: Boolean,
    cardBgColor: Color,
    cardBorderColor: Color,
    subtleControlBg: Color,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val ext = remember(item.originalName) {
        item.originalName.substringAfterLast('.', "pdf").lowercase(Locale.ROOT)
    }
    val (docDrawableRes, badgeBgColor) = remember(ext, isDark) {
        when (ext) {
            "doc", "docx" -> R.drawable.ic_word_doc to Color(0xFF2B7CE9).copy(alpha = if (isDark) 0.16f else 0.09f)
            "xls", "xlsx" -> R.drawable.ic_excel_doc to Color(0xFF18A058).copy(alpha = if (isDark) 0.16f else 0.09f)
            "ppt", "pptx" -> R.drawable.ic_ppt_doc to Color(0xFFE67E22).copy(alpha = if (isDark) 0.16f else 0.09f)
            else -> R.drawable.ic_pdf_doc to ApusCoral.copy(alpha = if (isDark) 0.16f else 0.09f)
        }
    }

    TactileCard(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                ApusCoral.copy(alpha = if (isDark) 0.14f else 0.07f)
            } else {
                cardBgColor
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = if (isSelected) {
            BorderStroke(1.5.dp, ApusCoral)
        } else {
            BorderStroke(0.75.dp, cardBorderColor)
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = expandHorizontally() + fadeIn(),
                exit = shrinkHorizontally() + fadeOut()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) ApusCoral else Color.Transparent)
                            .border(
                                width = if (isSelected) 0.dp else 1.5.dp,
                                color = if (isSelected) Color.Transparent else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(6.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                }
            }

            // Document Type Badge
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(badgeBgColor),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = docDrawableRes),
                    contentDescription = null,
                    modifier = Modifier.size(26.dp)
                )
            }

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
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = ApusCoral.copy(alpha = 0.85f),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = item.originalFolderName,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${formatVaultFileSize(item.file.length())} • ${formatVaultDate(item.file.lastModified())}",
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
                        onClick = onRestoreClick,
                        icon = Icons.Outlined.Restore,
                        contentDescription = "Restore to Original Folder",
                        tint = MaterialTheme.colorScheme.primary,
                        containerColor = subtleControlBg,
                        size = 36.dp
                    )
                    TactileIconButton(
                        onClick = onDeleteClick,
                        icon = ApusIcons.Delete,
                        contentDescription = "Delete",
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
private fun VaultEmptyState(
    isDark: Boolean,
    cardBgColor: Color,
    cardBorderColor: Color,
    isLockConfigured: Boolean,
    onSetupPinClick: () -> Unit,
    onAddClick: () -> Unit,
    onSafetyInfoClick: () -> Unit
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
            // Layered Glowing Shield Emblem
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
                        .background(Brush.linearGradient(VaultCoralGradient)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ApusIcons.PrivateVault,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Your Vault is Empty",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 22.sp,
                    letterSpacing = (-0.3).sp
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Encrypt sensitive PDFs and hide them completely from gallery, Recent Files, and other apps.",
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Clean Grouped Feature Card (consistent with Apus Settings surface polish)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cardBgColor,
                border = BorderStroke(0.75.dp, cardBorderColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    VaultFeatureRow(
                        icon = Icons.Outlined.Shield,
                        iconTint = ApusCoral,
                        title = "AES-256 GCM Encryption",
                        subtitle = "Locked with Android hardware-backed Keystore"
                    )
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = cardBorderColor,
                        modifier = Modifier.padding(start = 62.dp)
                    )
                    VaultFeatureRow(
                        icon = Icons.Outlined.VisibilityOff,
                        iconTint = Color(0xFF3B82F6),
                        title = "Invisible to Other Apps",
                        subtitle = "Excluded from file managers and system media scans"
                    )
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = cardBorderColor,
                        modifier = Modifier.padding(start = 62.dp)
                    )
                    VaultFeatureRow(
                        icon = Icons.Outlined.Restore,
                        iconTint = Color(0xFF10B981),
                        title = "Exact Folder Restore",
                        subtitle = "Restores documents to their original path & filename"
                    )

                    if (!isLockConfigured) {
                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = cardBorderColor
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ApusCoral.copy(alpha = if (isDark) 0.10f else 0.06f))
                                .clickable(onClick = onSetupPinClick)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = ApusCoral,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Set Vault Passcode first",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ApusCoral,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Set Lock",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = ApusCoral
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            TactileButton(
                onClick = onAddClick,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ApusCoral,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 15.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Add Files or Folders",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            TextButton(onClick = onSafetyInfoClick) {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "How Vault keeps your data safe",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun VaultFeatureRow(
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
private fun VaultSelectionBottomBar(
    isDark: Boolean,
    selectedCount: Int,
    totalCount: Int,
    onOpen: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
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
                VaultSelectionBarAction(
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    label = "Open",
                    enabled = selectedCount == 1,
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = onOpen,
                    modifier = Modifier.weight(1f)
                )
                VaultSelectionBarAction(
                    icon = Icons.Outlined.Restore,
                    label = "Restore",
                    enabled = selectedCount > 0,
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = onRestore,
                    modifier = Modifier.weight(1f)
                )
                VaultSelectionBarAction(
                    icon = ApusIcons.Delete,
                    label = "Delete",
                    enabled = selectedCount > 0,
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onDelete,
                    modifier = Modifier.weight(1f)
                )
                VaultSelectionBarAction(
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
private fun VaultSelectionBarAction(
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

private fun formatVaultFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val df = DecimalFormat("#.#")
    return when {
        bytes >= 1024 * 1024 -> "${df.format(bytes / (1024.0 * 1024.0))} MB"
        bytes >= 1024 -> "${df.format(bytes / 1024.0)} KB"
        else -> "$bytes B"
    }
}

private fun formatVaultDate(timestamp: Long): String {
    return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(timestamp))
}
