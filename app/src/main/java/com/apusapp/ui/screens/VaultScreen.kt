package com.apusapp.ui.screens

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apusapp.ui.components.PinSetupDialog
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.AppLockManager
import com.apusapp.utils.AppLockType
import com.apusapp.utils.HapticManager
import com.apusapp.utils.TrashManager
import com.apusapp.utils.VaultManager
import kotlinx.coroutines.launch
import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    BackHandler {
        VaultManager.clearVaultCache(context)
        onBack()
    }

    var vaultFiles by remember { mutableStateOf(VaultManager.getVaultFiles(context)) }
    var fileToDelete by remember { mutableStateOf<File?>(null) }
    var fileToRestore by remember { mutableStateOf<File?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedFiles by remember { mutableStateOf<Set<File>>(emptySet()) }
    var showBatchRestoreDialog by remember { mutableStateOf(false) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var showAddChooserSheet by remember { mutableStateOf(false) }
    var isProcessingImport by remember { mutableStateOf(false) }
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

    fun refresh() {
        vaultFiles = VaultManager.getVaultFiles(context)
    }

    fun executeAddFiles(uris: List<Uri>) {
        isProcessingImport = true
        var imported = 0
        uris.forEach { uri ->
            if (VaultManager.importDocumentUri(context, uri)) {
                imported++
            }
        }
        isProcessingImport = false
        refresh()
        HapticManager.success()
        if (imported > 0) {
            Toast.makeText(context, "Added $imported PDF(s) to Private Vault", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Failed to import selected files", Toast.LENGTH_SHORT).show()
        }
    }

    fun executeAddFolder(treeUri: Uri) {
        isProcessingImport = true
        val count = VaultManager.importFolderTree(context, treeUri)
        isProcessingImport = false
        refresh()
        HapticManager.success()
        if (count > 0) {
            Toast.makeText(context, "Added $count PDF(s) from folder to Private Vault", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "No PDF documents found in selected folder", Toast.LENGTH_SHORT).show()
        }
    }

    // Picker for multiple PDF files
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

    // Picker for an entire folder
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isSelectionMode) {
                        Text(
                            text = "${selectedFiles.size} of ${vaultFiles.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = com.apusapp.ui.components.ApusIcons.PrivateVault,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    "Private Vault",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Hidden & Protected PDFs",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (isSelectionMode) {
                        IconButton(onClick = {
                            isSelectionMode = false
                            selectedFiles = emptySet()
                        }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Exit Selection")
                        }
                    } else {
                        IconButton(onClick = {
                            VaultManager.clearVaultCache(context)
                            onBack()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (isSelectionMode) {
                        IconButton(onClick = {
                            selectedFiles = if (selectedFiles.size == vaultFiles.size) emptySet() else vaultFiles.toSet()
                        }) {
                            Icon(
                                imageVector = if (selectedFiles.size == vaultFiles.size && vaultFiles.isNotEmpty()) Icons.Filled.DoneAll else Icons.Outlined.DoneAll,
                                contentDescription = "Select All"
                            )
                        }
                        if (selectedFiles.isNotEmpty()) {
                            IconButton(onClick = { showBatchRestoreDialog = true }) {
                                Icon(Icons.Outlined.Restore, contentDescription = "Restore Selected", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { showBatchDeleteDialog = true }) {
                                Icon(com.apusapp.ui.components.ApusIcons.Delete, contentDescription = "Delete Selected", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    } else {
                        if (vaultFiles.isNotEmpty()) {
                            IconButton(onClick = { isSelectionMode = true }) {
                                Icon(Icons.Outlined.Checklist, contentDescription = "Select Multiple")
                            }
                        }
                        IconButton(onClick = { showAddChooserSheet = true }) {
                            Icon(Icons.Outlined.Add, contentDescription = "Add to Vault", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = {
                            VaultManager.clearVaultCache(context)
                            onBack()
                        }) {
                            Icon(Icons.Outlined.Lock, contentDescription = "Lock & Exit", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            IconButton(onClick = { showVaultMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More Options")
                            }
                            DropdownMenu(
                                expanded = showVaultMoreMenu,
                                onDismissRequest = { showVaultMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Restore All to Original Paths") },
                                    leadingIcon = { Icon(Icons.Outlined.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                    onClick = {
                                        showVaultMoreMenu = false
                                        showRestoreAllDialog = true
                                    },
                                    enabled = vaultFiles.isNotEmpty()
                                )
                                DropdownMenuItem(
                                    text = { Text("Data Safety Advisory") },
                                    leadingIcon = { Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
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
            if (isProcessingImport) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(strokeWidth = 3.dp)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            "Encrypting & Moving to Vault...",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else if (vaultFiles.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.size(80.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Your Vault is Empty",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Files & folders saved here are encrypted and hidden from other apps, gallery, and file managers. Adding files mandatorily sets up your security passcode. When restored, they return to their exact original names and folders without any hassle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = { showAddChooserSheet = true },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Add Files / Folders",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isLockConfigured = AppLockManager.isLockConfigured(context)
                    if (!isLockConfigured) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.Security,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Vault Passcode Recommended",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = "Set an app passcode or biometric lock to keep these private files safe.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    FilledTonalButton(
                                        onClick = { showMandatoryPinDialog = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Set Lock", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    item {
                        // Data Safety Warning Alert Banner
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = com.apusapp.ui.components.ApusIcons.PrivateVault,
                                    contentDescription = "Private Vault",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Protected with AES-256 GCM",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Files are encrypted securely. When you restore any file or folder, it returns directly to its original folder with its original name without any secondary password barrier.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    items(vaultFiles, key = { it.absolutePath }) { file ->
                        val isSelected = selectedFiles.contains(file)
                        val originalName = VaultManager.getOriginalFileName(context, file)
                        val originalFolderName = VaultManager.getOriginalFolderName(context, file)

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isSelectionMode) {
                                        selectedFiles = if (isSelected) selectedFiles - file else selectedFiles + file
                                    } else {
                                        val decryptedTemp = VaultManager.decryptVaultFileToTemp(context, file)
                                        if (decryptedTemp != null) {
                                            onOpenPdf(decryptedTemp)
                                        } else {
                                            Toast.makeText(context, "Failed to decrypt PDF preview", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                else MaterialTheme.colorScheme.surface
                            ),
                            border = if (isSelected) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                            else BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (isSelectionMode) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        border = if (isSelected) null else BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "Selected",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.PictureAsPdf,
                                            contentDescription = null,
                                            tint = Color(0xFFE53935),
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = originalName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(end = 6.dp)
                                        ) {
                                            Text(
                                                text = "AES-256",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                        Text(
                                            text = "${formatVaultFileSize(file.length())} • ${formatVaultDate(file.lastModified())}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Outlined.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = originalFolderName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    // Friction-free restore to original folder with original file name
                                    IconButton(
                                        onClick = { fileToRestore = file },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Restore,
                                            contentDescription = "Restore to Original Folder",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { fileToDelete = file },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            com.apusapp.ui.components.ApusIcons.Delete,
                                            contentDescription = "Delete",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp)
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

    // Chooser BottomSheet for Adding Files or Folders
    if (showAddChooserSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddChooserSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 36.dp, top = 8.dp)
            ) {
                Text(
                    text = "Add to Private Vault",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(16.dp))

                // Option 1: Add Files
                Surface(
                    onClick = {
                        showAddChooserSheet = false
                        importMultiplePicker.launch(arrayOf("application/pdf"))
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.PictureAsPdf,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = "Add Files",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Option 2: Add Folder
                Surface(
                    onClick = {
                        showAddChooserSheet = false
                        importFolderPicker.launch(null)
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.CreateNewFolder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = "Add Folder",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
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

                // Execute pending file/folder additions now that passcode is set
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

    // Direct seamless restore dialog (no security hurdles, pure confirmation)
    if (fileToRestore != null) {
        val targetFile = fileToRestore!!
        val origName = VaultManager.getOriginalFileName(context, targetFile)
        val origFolder = VaultManager.getOriginalFolderName(context, targetFile)
        val origPath = VaultManager.getOriginalFolderPath(context, targetFile) ?: "Default Storage Location"

        AlertDialog(
            onDismissRequest = { fileToRestore = null },
            icon = {
                Icon(
                    Icons.Outlined.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = { Text("Restore File?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This file will be decrypted and restored directly back into its original folder with its original file name:")
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, tint = Color(0xFFE53935), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(origName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(origFolder, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                text = origPath,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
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
                        val restored = VaultManager.restoreFromVault(context, targetFile)
                        if (restored != null) {
                            Toast.makeText(context, "Restored \"${restored.name}\" to \"$origFolder\"", Toast.LENGTH_SHORT).show()
                            refresh()
                        } else {
                            Toast.makeText(context, "Restore failed", Toast.LENGTH_SHORT).show()
                        }
                        fileToRestore = null
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToRestore = null }) { Text("Cancel") }
            }
        )
    }

    if (showBatchRestoreDialog && selectedFiles.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchRestoreDialog = false },
            icon = {
                Icon(Icons.Outlined.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            },
            title = { Text("Restore ${selectedFiles.size} Files?", fontWeight = FontWeight.Bold) },
            text = { Text("All selected files will be decrypted and restored directly back into their original folders with their exact original file and folder names.") },
            confirmButton = {
                Button(
                    onClick = {
                        var successCount = 0
                        selectedFiles.forEach { vf ->
                            if (VaultManager.restoreFromVault(context, vf) != null) {
                                successCount++
                            }
                        }
                        Toast.makeText(context, "Restored $successCount files to their original folders", Toast.LENGTH_SHORT).show()
                        selectedFiles = emptySet()
                        isSelectionMode = false
                        showBatchRestoreDialog = false
                        refresh()
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Restore All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchRestoreDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showBatchDeleteDialog && selectedFiles.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            icon = {
                Icon(com.apusapp.ui.components.ApusIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(28.dp))
            },
            title = { Text("Delete ${selectedFiles.size} Files?", fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to permanently delete the selected ${selectedFiles.size} files from Vault? This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        selectedFiles.forEach { vf ->
                            VaultManager.deleteFromVault(context, vf)
                        }
                        Toast.makeText(context, "Deleted ${selectedFiles.size} files", Toast.LENGTH_SHORT).show()
                        selectedFiles = emptySet()
                        isSelectionMode = false
                        showBatchDeleteDialog = false
                        refresh()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Delete All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (fileToDelete != null) {
        val targetDelete = fileToDelete!!
        val origName = VaultManager.getOriginalFileName(context, targetDelete)
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = { Text("Delete Permanently?", fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to permanently delete \"$origName\" from Vault? This action cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        VaultManager.deleteFromVault(context, targetDelete)
                        refresh()
                        HapticManager.light()
                        Toast.makeText(context, "File deleted", Toast.LENGTH_SHORT).show()
                        fileToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) { Text("Cancel") }
            }
        )
    }

    if (showRestoreSecurityCheck) {
        val lockType by AppLockManager.lockTypeFlow.collectAsState()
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
                    val count = VaultManager.restoreAllVaultFilesToOriginalPaths(context)
                    TrashManager.emptyTrash(context)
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

    if (showRestoreAllDialog && vaultFiles.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showRestoreAllDialog = false },
            icon = {
                Icon(Icons.Outlined.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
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
                                val count = VaultManager.restoreAllVaultFilesToOriginalPaths(context)
                                TrashManager.emptyTrash(context)
                                Toast.makeText(context, "Restored $count file(s) to original folders & cleared Recycle Bin", Toast.LENGTH_LONG).show()
                                refresh()
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Restore All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreAllDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDataSafetyDialog) {
        AlertDialog(
            onDismissRequest = { showDataSafetyDialog = false },
            icon = {
                Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            },
            title = { Text("Vault Data Safety Notice", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• Private Vault files are encrypted exclusively on your phone for maximum privacy.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "• Important: If you uninstall the app or clear app storage in Android Settings, private vault files will be erased by the operating system.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "• Recommendation: Before uninstalling Apus or switching devices, use 'Restore All to Storage' to safely back up your files.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showDataSafetyDialog = false },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Understood")
                }
            }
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
