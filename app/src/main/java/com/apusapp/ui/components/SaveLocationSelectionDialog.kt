package com.apusapp.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.HapticFeedbackStrength
import com.apusapp.utils.HapticManager
import com.apusapp.utils.SaveLocation
import com.apusapp.utils.StorageLocationManager

@Composable
fun SaveLocationSelectionDialog(
    currentLocation: SaveLocation,
    languageViewModel: LanguageViewModel,
    onLocationSelected: (SaveLocation) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        SaveLocationSelectionScreen(
            currentLocation = currentLocation,
            languageViewModel = languageViewModel,
            onLocationSelected = onLocationSelected,
            onNavigateBack = onDismiss
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveLocationSelectionScreen(
    currentLocation: SaveLocation,
    languageViewModel: LanguageViewModel,
    onLocationSelected: (SaveLocation) -> Unit,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.surface.red < 0.3f
    val initialLocation = remember { currentLocation }
    val initialCustomUri = remember { StorageLocationManager.getCustomFolderUri(context)?.toString() }
    val initialCustomName = remember { StorageLocationManager.getSavedCustomFolderName(context) }

    var selectedLocation by remember { mutableStateOf(initialLocation) }
    var pendingCustomUri by remember { mutableStateOf(initialCustomUri) }
    var pendingCustomName by remember { mutableStateOf(initialCustomName) }

    val hasCustom = !pendingCustomUri.isNullOrBlank() && !pendingCustomName.isNullOrBlank()
    val hasChanges = when (selectedLocation) {
        SaveLocation.APUS_FOLDER -> initialLocation != SaveLocation.APUS_FOLDER
        SaveLocation.CUSTOM_FOLDER -> {
            pendingCustomUri != null &&
                (initialLocation != SaveLocation.CUSTOM_FOLDER || pendingCustomUri != initialCustomUri)
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            pendingCustomUri = uri.toString()
            pendingCustomName = StorageLocationManager.previewCustomFolderName(context, uri)
            selectedLocation = SaveLocation.CUSTOM_FOLDER
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = "Export Save Location",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            HapticManager.light()
                            onNavigateBack()
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
            }
        },
        bottomBar = {
            Surface(
                color = if (isDark) MaterialTheme.colorScheme.surface else Color.White,
                tonalElevation = 0.dp,
                shadowElevation = 6.dp
            ) {
                Column {
                    HorizontalDivider(
                        thickness = 0.7.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TactileOutlinedButton(
                            onClick = onNavigateBack,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = languageViewModel.getString("btn_cancel"),
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        TactileButton(
                            onClick = {
                                if (selectedLocation == SaveLocation.APUS_FOLDER) {
                                    StorageLocationManager.setPredefinedApusFolder(context)
                                } else if (pendingCustomUri != null) {
                                    StorageLocationManager.setCustomFolderUri(context, Uri.parse(pendingCustomUri))
                                } else {
                                    StorageLocationManager.setLocation(context, selectedLocation)
                                }
                                onLocationSelected(selectedLocation)
                                onNavigateBack()
                            },
                            enabled = hasChanges,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = languageViewModel.getString("btn_save"),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Intro Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (isDark) MaterialTheme.colorScheme.surfaceContainer else Color.White,
                tonalElevation = 0.dp,
                border = BorderStroke(
                    0.75.dp,
                    if (isDark) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    else Color(0xFFE8ECF2)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFFFB923C), Color(0xFFEA580C))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SaveAlt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Choose where to save exported PDFs",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "All scanned, merged, compressed, and converted documents will be saved to this folder.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Options
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Storage Options",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
                    modifier = Modifier.padding(start = 4.dp)
                )

                SaveLocationPageOptionCard(
                    title = "Apus Folder",
                    subtitle = "/Documents/Apus",
                    badge = "Recommended",
                    icon = Icons.Outlined.FolderSpecial,
                    gradStart = Color(0xFFFF6B4A),
                    gradEnd = Color(0xFFE11D48),
                    isSelected = selectedLocation == SaveLocation.APUS_FOLDER,
                    isDark = isDark,
                    onClick = {
                        HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                        selectedLocation = SaveLocation.APUS_FOLDER
                    }
                )

                SaveLocationPageOptionCard(
                    title = if (hasCustom && selectedLocation == SaveLocation.CUSTOM_FOLDER) pendingCustomName!! else "Choose Custom Folder",
                    subtitle = if (hasCustom && selectedLocation == SaveLocation.CUSTOM_FOLDER) "User-selected folder" else "Tap to browse and select any folder on your device",
                    badge = null,
                    icon = Icons.Outlined.CreateNewFolder,
                    gradStart = Color(0xFF3B82F6),
                    gradEnd = Color(0xFF1D4ED8),
                    isSelected = selectedLocation == SaveLocation.CUSTOM_FOLDER,
                    isDark = isDark,
                    onClick = {
                        HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                        folderPickerLauncher.launch(null)
                    }
                )
            }

            // Safe Storage Guarantee Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.14f else 0.06f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.30f else 0.18f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ApusIcons.CategorySecurity,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Safe Storage Guarantee",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Files saved in this location remain safe on your device even if you uninstall Apus. No files are stored in hidden app storage.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SaveLocationPageOptionCard(
    title: String,
    subtitle: String,
    badge: String?,
    icon: ImageVector,
    gradStart: Color,
    gradEnd: Color,
    isSelected: Boolean,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.15f else 0.06f)
        isDark -> MaterialTheme.colorScheme.surfaceContainer
        else -> Color.White
    }

    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else if (isDark) {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    } else {
        Color(0xFFE8ECF2)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() },
        color = containerColor,
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 0.dp,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 0.75.dp,
            color = borderColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Brush.linearGradient(colors = listOf(gradStart, gradEnd))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (badge != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            RadioButton(
                selected = isSelected,
                onClick = onClick,
                colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}
