package com.apusapp.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.theme.ApusCoralGradientStart
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.HapticFeedbackStrength
import com.apusapp.utils.HapticManager

data class BugAttachment(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String?
)

private enum class BugCategory(
    val label: String,
    val icon: ImageVector
) {
    CRASH("Crash", Icons.Outlined.WarningAmber),
    READER("PDF Reader", Icons.Outlined.Description),
    TOOLS("PDF Tools", Icons.Outlined.Build),
    UI("UI / Layout", Icons.Outlined.Palette),
    OTHER("Other", Icons.Outlined.MoreHoriz)
}

@Composable
fun BugReportDialog(
    versionName: String,
    versionCode: Long,
    languageViewModel: LanguageViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val recipientEmail = "deepaksinghrajput8747@gmail.com"

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val cardBgColor = if (isDark) Color(0xFF161820) else Color.White
    val cardBorderColor = if (isDark) Color(0xFF282B36) else Color(0xFFE6EAF0)
    val fieldBgColor = if (isDark) Color(0xFF1E212B) else Color(0xFFF6F7FA)
    val subtleControlBg = if (isDark) Color(0xFF232632) else Color(0xFFF1F4F8)
    val accentGradient = remember {
        Brush.linearGradient(listOf(ApusCoralGradientStart, Color(0xFFE11D48)))
    }

    val deviceModel = remember {
        val mfg = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        if (model.startsWith(mfg, ignoreCase = true)) model else "$mfg $model".trim()
    }
    val androidVersion = remember { "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" }

    var selectedCategory by remember { mutableStateOf<BugCategory?>(null) }
    var issueTitle by remember { mutableStateOf("") }
    var bugDescription by remember { mutableStateOf("") }
    var includeDiagnostics by remember { mutableStateOf(true) }
    var showEmptyError by remember { mutableStateOf(false) }
    val attachments = remember { mutableStateListOf<BugAttachment>() }

    var isTitleFocused by remember { mutableStateOf(false) }
    var isDescFocused by remember { mutableStateOf(false) }
    val isAnyFocused = isTitleFocused || isDescFocused

    fun hideKeyboardAndClearFocus() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Exception) {}
    }

    DisposableEffect(Unit) {
        onDispose {
            hideKeyboardAndClearFocus()
        }
    }

    fun handleDismiss() {
        hideKeyboardAndClearFocus()
        onDismiss()
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        uris.forEach { uri ->
            val nameAndSize = getFileNameAndSize(context, uri)
            val mime = context.contentResolver.getType(uri)
            if (attachments.none { it.uri == uri }) {
                attachments.add(
                    BugAttachment(
                        uri = uri,
                        name = nameAndSize.first,
                        sizeBytes = nameAndSize.second,
                        mimeType = mime
                    )
                )
            }
        }
    }

    val configuration = LocalConfiguration.current
    val maxDialogHeight = (configuration.screenHeightDp * 0.88f).dp

    Dialog(
        onDismissRequest = { handleDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        BackHandler {
            if (isAnyFocused) {
                hideKeyboardAndClearFocus()
            } else {
                handleDismiss()
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .widthIn(max = 520.dp)
                .wrapContentHeight()
                .heightIn(max = maxDialogHeight)
                .imePadding()
                .padding(vertical = 12.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    hideKeyboardAndClearFocus()
                },
            shape = RoundedCornerShape(28.dp),
            color = cardBgColor,
            border = BorderStroke(0.85.dp, cardBorderColor),
            shadowElevation = 16.dp,
            tonalElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .shadow(
                                    elevation = 6.dp,
                                    shape = RoundedCornerShape(13.dp),
                                    spotColor = ApusCoral.copy(alpha = 0.45f)
                                )
                                .clip(RoundedCornerShape(13.dp))
                                .background(accentGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.BugReport,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = languageViewModel.getString("bug_report_title"),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Spot an issue? Help us improve Apus",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            handleDismiss()
                        },
                        shape = CircleShape,
                        color = subtleControlBg,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(
                    thickness = 0.7.dp,
                    color = cardBorderColor
                )
                Spacer(modifier = Modifier.height(14.dp))

                // Scrollable Content
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Category Chips
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "CATEGORY",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(BugCategory.entries) { category ->
                                val isSelected = selectedCategory == category
                                Surface(
                                    onClick = {
                                        HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                        selectedCategory = if (isSelected) null else category
                                    },
                                    shape = RoundedCornerShape(100.dp),
                                    color = if (isSelected) {
                                        ApusCoral.copy(alpha = if (isDark) 0.18f else 0.10f)
                                    } else {
                                        fieldBgColor
                                    },
                                    border = BorderStroke(
                                        width = if (isSelected) 1.2.dp else 0.75.dp,
                                        color = if (isSelected) ApusCoral else cardBorderColor
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = category.icon,
                                            contentDescription = null,
                                            tint = if (isSelected) ApusCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = category.label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontSize = 12.5.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isSelected) ApusCoral else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. Issue Summary
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Issue Title",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OutlinedTextField(
                            value = issueTitle,
                            onValueChange = {
                                issueTitle = it
                                if (showEmptyError && it.isNotBlank()) showEmptyError = false
                            },
                            placeholder = {
                                Text(
                                    text = "e.g., Crash while compressing large PDF",
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingIcon = {
                                if (issueTitle.isNotEmpty()) {
                                    IconButton(
                                        onClick = { issueTitle = "" },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Clear title",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            },
                            isError = showEmptyError && issueTitle.isBlank() && bugDescription.isBlank(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = if (isDark) Color(0xFF1D202A) else Color.White,
                                unfocusedContainerColor = fieldBgColor,
                                errorContainerColor = fieldBgColor,
                                focusedBorderColor = ApusCoral,
                                unfocusedBorderColor = cardBorderColor,
                                cursorColor = ApusCoral
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isTitleFocused = it.isFocused }
                        )
                    }

                    // 3. Description / Steps
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "What happened / Steps to reproduce",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OutlinedTextField(
                            value = bugDescription,
                            onValueChange = {
                                bugDescription = it
                                if (showEmptyError && it.isNotBlank()) showEmptyError = false
                            },
                            placeholder = {
                                Text(
                                    text = languageViewModel.getString("bug_report_desc_hint"),
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            },
                            isError = showEmptyError && issueTitle.isBlank() && bugDescription.isBlank(),
                            minLines = 3,
                            maxLines = 5,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = if (isDark) Color(0xFF1D202A) else Color.White,
                                unfocusedContainerColor = fieldBgColor,
                                errorContainerColor = fieldBgColor,
                                focusedBorderColor = ApusCoral,
                                unfocusedBorderColor = cardBorderColor,
                                cursorColor = ApusCoral
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isDescFocused = it.isFocused }
                        )
                        AnimatedVisibility(
                            visible = showEmptyError && issueTitle.isBlank() && bugDescription.isBlank(),
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Text(
                                text = "Please enter an issue title or description before submitting.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    // 4. Attachments Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = fieldBgColor,
                        border = BorderStroke(0.85.dp, cardBorderColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(13.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ApusCoral.copy(alpha = if (isDark) 0.16f else 0.10f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.AttachFile,
                                            contentDescription = null,
                                            tint = ApusCoral,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Column {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "Attachments",
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            if (attachments.isNotEmpty()) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = ApusCoral.copy(alpha = 0.14f)
                                                ) {
                                                    Text(
                                                        text = "${attachments.size}",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 10.5.sp,
                                                            fontWeight = FontWeight.Bold
                                                        ),
                                                        color = ApusCoral,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = "Screenshots, videos, or PDFs (optional)",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                Surface(
                                    onClick = {
                                        HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                        filePickerLauncher.launch("*/*")
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isDark) Color(0xFF282B36) else Color.White,
                                    border = BorderStroke(0.75.dp, cardBorderColor)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Add,
                                            contentDescription = null,
                                            tint = ApusCoral,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "Add",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = ApusCoral
                                        )
                                    }
                                }
                            }

                            if (attachments.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    attachments.forEach { item ->
                                        val isImage = item.mimeType?.startsWith("image") == true
                                        val isVideo = item.mimeType?.startsWith("video") == true
                                        val isPdf = item.name.endsWith(".pdf", ignoreCase = true)
                                        val itemTint = when {
                                            isImage -> Color(0xFF3B82F6)
                                            isVideo -> Color(0xFFF59E0B)
                                            isPdf -> ApusCoral
                                            else -> Color(0xFF64748B)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = cardBgColor,
                                            border = BorderStroke(0.75.dp, cardBorderColor),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(28.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(itemTint.copy(alpha = 0.12f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = when {
                                                            isImage -> Icons.Outlined.Image
                                                            isVideo -> Icons.Outlined.VideoFile
                                                            isPdf -> Icons.Outlined.PictureAsPdf
                                                            else -> Icons.AutoMirrored.Filled.InsertDriveFile
                                                        },
                                                        contentDescription = null,
                                                        tint = itemTint,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.name,
                                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (item.sizeBytes > 0) {
                                                        Text(
                                                            text = formatFileSize(item.sizeBytes),
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                Surface(
                                                    onClick = { attachments.remove(item) },
                                                    shape = CircleShape,
                                                    color = subtleControlBg,
                                                    modifier = Modifier.size(24.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Close,
                                                            contentDescription = "Remove",
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(13.dp)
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

                    // 5. Device Diagnostics Card with Switch
                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            includeDiagnostics = !includeDiagnostics
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = fieldBgColor,
                        border = BorderStroke(0.75.dp, cardBorderColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF3B82F6).copy(alpha = if (isDark) 0.16f else 0.10f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Smartphone,
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Include Device Info",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "$deviceModel • $androidVersion • v$versionName",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = includeDiagnostics,
                                onCheckedChange = { includeDiagnostics = it },
                                modifier = Modifier.scale(0.8f),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = ApusCoral,
                                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    uncheckedTrackColor = subtleControlBg,
                                    uncheckedBorderColor = cardBorderColor
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Gradient Submit CTA Button
                fun submitReport() {
                    if (issueTitle.isBlank() && bugDescription.isBlank()) {
                        showEmptyError = true
                        HapticManager.error()
                        Toast.makeText(context, "Please enter an issue title or description", Toast.LENGTH_SHORT).show()
                        return
                    }
                    HapticManager.light()
                    hideKeyboardAndClearFocus()

                    val cleanTitle = if (issueTitle.isNotBlank()) issueTitle.trim() else "Bug Report"
                    val categoryPrefix = selectedCategory?.let { "[${it.label}] " } ?: ""
                    val subject = "[Apus PDF Bug] $categoryPrefix$cleanTitle (v$versionName)"

                    val emailBody = buildString {
                        selectedCategory?.let {
                            append("Category: ${it.label}\n")
                        }
                        append("Issue: $cleanTitle\n\n")
                        if (bugDescription.isNotBlank()) {
                            append("Description & Steps:\n")
                            append(bugDescription.trim())
                            append("\n\n")
                        }
                        if (includeDiagnostics) {
                            append("------------------------------\n")
                            append("Diagnostic Information:\n")
                            append("• App Version: v$versionName (Build $versionCode)\n")
                            append("• Device: $deviceModel\n")
                            append("• OS: $androidVersion\n")
                            append("• Package: ${context.packageName}\n")
                            append("------------------------------")
                        }
                        if (attachments.isNotEmpty()) {
                            append("\nAttached Files (${attachments.size}):\n")
                            attachments.forEach { append("• ${it.name}\n") }
                        }
                    }

                    if (attachments.isEmpty()) {
                        val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
                            data = Uri.parse("mailto:")
                            putExtra(Intent.EXTRA_EMAIL, arrayOf(recipientEmail))
                            putExtra(Intent.EXTRA_SUBJECT, subject)
                            putExtra(Intent.EXTRA_TEXT, emailBody)
                        }
                        try {
                            context.startActivity(Intent.createChooser(emailIntent, "Send Bug Report"))
                            onDismiss()
                        } catch (e: Exception) {
                            Toast.makeText(context, "No email client found", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val sendMultipleIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                            type = "*/*"
                            putExtra(Intent.EXTRA_EMAIL, arrayOf(recipientEmail))
                            putExtra(Intent.EXTRA_SUBJECT, subject)
                            putExtra(Intent.EXTRA_TEXT, emailBody)
                            val uriList = ArrayList<Uri>(attachments.map { it.uri })
                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uriList)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        try {
                            context.startActivity(Intent.createChooser(sendMultipleIntent, "Send Bug Report with Attachments"))
                            onDismiss()
                        } catch (e: Exception) {
                            Toast.makeText(context, "Cannot send email with attachments", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                Surface(
                    onClick = { submitReport() },
                    shape = RoundedCornerShape(15.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .shadow(
                            elevation = 8.dp,
                            shape = RoundedCornerShape(15.dp),
                            spotColor = ApusCoral.copy(alpha = 0.45f)
                        )
                        .clip(RoundedCornerShape(15.dp))
                        .background(accentGradient)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (attachments.isEmpty()) {
                                "Submit Report"
                            } else {
                                "Submit Report (${attachments.size})"
                            },
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }
        }
    }
}

private fun getFileNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
    var name = "attachment"
    var size = 0L
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIndex != -1) name = cursor.getString(nameIndex) ?: "attachment"
                if (sizeIndex != -1) size = cursor.getLong(sizeIndex)
            }
        }
    } catch (_: Exception) {
    }
    return Pair(name, size)
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
