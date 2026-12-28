package com.apusapp.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.R
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.theme.ApusCoralGradientStart
import com.apusapp.utils.HapticFeedbackStrength
import com.apusapp.utils.HapticManager
import java.io.File

private val INVALID_FILENAME_CHARS = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

internal fun validateRenameInput(rawInput: String, file: File): String? {
    val clean = rawInput.trim()
    if (clean.isEmpty()) return null
    if (clean.any { it in INVALID_FILENAME_CHARS }) {
        return "File name cannot contain / \\ : * ? \" < > |"
    }
    if (clean.equals(".", ignoreCase = true) || clean.equals("..", ignoreCase = true)) {
        return "Please enter a valid file name"
    }
    val ext = file.extension.trim()
    val targetName = if (ext.isNotEmpty() && !clean.endsWith(".$ext", ignoreCase = true)) {
        "$clean.$ext"
    } else {
        clean
    }
    if (!targetName.equals(file.name, ignoreCase = false) &&
        file.parentFile?.let { parent -> File(parent, targetName).exists() } == true
    ) {
        return "A file with this name already exists"
    }
    return null
}

/**
 * Modern light/dark adaptive document rename dialog matching the Apus design system.
 */
@Composable
fun ApusRenameDialog(
    file: File,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardBg = if (isDark) Color(0xFF202227) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE8EAEE)
    val subtleControlBg = if (isDark) Color(0xFF2E3037) else Color(0xFFF3F4F6)
    val chipBg = if (isDark) Color(0xFF2A2C33) else Color(0xFFF7F8FA)
    val chipBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFE5E7EB)
    val inputFillBg = if (isDark) Color(0xFF262830) else Color(0xFFF8F9FB)
    val titleColor = if (isDark) Color(0xFFF3F4F6) else Color(0xFF111827)
    val mutedTextColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val cancelBg = if (isDark) Color(0xFF32343C) else Color(0xFFF1F3F6)
    val cancelTextColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151)
    val disabledCtaBg = if (isDark) Color(0xFF2F3139) else Color(0xFFE5E7EB)
    val disabledCtaContent = if (isDark) Color(0xFF6B7280) else Color(0xFF9CA3AF)

    val ext = file.extension.lowercase()
    val dotExt = if (ext.isNotBlank()) ".$ext" else ""
    val titleLabel = when (ext) {
        "pdf" -> "Rename PDF"
        "doc", "docx" -> "Rename DOC"
        "xls", "xlsx", "csv" -> "Rename ${ext.uppercase()}"
        "ppt", "pptx" -> "Rename ${ext.uppercase()}"
        else -> if (ext.isNotBlank()) "Rename ${ext.uppercase()}" else "Rename File"
    }

    val initialBaseName = file.nameWithoutExtension
    var nameState by remember(file.path) {
        mutableStateOf(
            TextFieldValue(
                text = initialBaseName,
                selection = TextRange(0, initialBaseName.length)
            )
        )
    }

    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val trimmed = nameState.text.trim()
    val cleanBase = if (dotExt.isNotEmpty() && trimmed.endsWith(dotExt, ignoreCase = true)) {
        trimmed.dropLast(dotExt.length)
    } else {
        trimmed
    }
    val validationError = remember(nameState.text, file.path) {
        validateRenameInput(cleanBase, file)
    }
    val isChanged = cleanBase.isNotEmpty() && cleanBase != initialBaseName
    val canSubmit = cleanBase.isNotEmpty() && isChanged && validationError == null

    val accentGradient = Brush.linearGradient(
        colors = listOf(ApusCoralGradientStart, ApusCoral)
    )

    fun submitIfValid() {
        if (!canSubmit) return
        HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onConfirm(cleanBase)
    }

    Dialog(
        onDismissRequest = {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cardBg,
            border = BorderStroke(0.85.dp, cardBorder),
            shadowElevation = if (isDark) 10.dp else 18.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 420.dp)
                .wrapContentHeight()
                .imePadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { focusManager.clearFocus(force = true) }
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 20.dp)
            ) {
                // Top Header with Glowing Coral Badge & Close Button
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
                                imageVector = Icons.Outlined.DriveFileRenameOutline,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = titleLabel,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = titleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Choose a clear name for this document",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = mutedTextColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            onDismiss()
                        },
                        shape = CircleShape,
                        color = subtleControlBg,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close",
                                tint = mutedTextColor,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.7.dp, color = cardBorder)
                Spacer(modifier = Modifier.height(14.dp))

                // Current File Pill
                Surface(
                    color = chipBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.75.dp, chipBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        if (ext == "pdf") {
                            Image(
                                painter = painterResource(id = R.drawable.ic_pdf_doc),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                contentScale = ContentScale.Fit
                            )
                        } else {
                            val iconTint = when (ext) {
                                "doc", "docx" -> Color(0xFF2563EB)
                                "xls", "xlsx", "csv" -> Color(0xFF16A34A)
                                "ppt", "pptx" -> Color(0xFFEA580C)
                                else -> mutedTextColor
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.InsertDriveFile,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = file.name,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Modern Outlined Input Field with Extension Pill & Clear Button
                OutlinedTextField(
                    value = nameState,
                    onValueChange = { updated -> nameState = updated },
                    label = { Text("New file name") },
                    placeholder = { Text("Enter document name") },
                    singleLine = true,
                    isError = validationError != null,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = inputFillBg,
                        unfocusedContainerColor = inputFillBg,
                        errorContainerColor = inputFillBg,
                        focusedBorderColor = ApusCoral,
                        unfocusedBorderColor = chipBorder,
                        focusedLabelColor = ApusCoral,
                        cursorColor = ApusCoral,
                        focusedTextColor = titleColor,
                        unfocusedTextColor = titleColor
                    ),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { submitIfValid() }
                    ),
                    trailingIcon = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            if (nameState.text.isNotEmpty()) {
                                IconButton(
                                    onClick = { nameState = TextFieldValue("") },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear name",
                                        tint = mutedTextColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            if (dotExt.isNotEmpty()) {
                                Surface(
                                    color = subtleControlBg,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.padding(start = 2.dp)
                                ) {
                                    Text(
                                        text = dotExt,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = mutedTextColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )

                LaunchedEffect(file.path) {
                    kotlinx.coroutines.delay(90)
                    runCatching {
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    }
                }

                if (validationError != null) {
                    Text(
                        text = validationError,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Dual Balanced Pill CTA Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(100.dp),
                        color = cancelBg,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Cancel",
                                color = cancelTextColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = { submitIfValid() },
                        enabled = canSubmit,
                        shape = RoundedCornerShape(100.dp),
                        color = if (canSubmit) Color.Transparent else disabledCtaBg,
                        shadowElevation = if (canSubmit) 4.dp else 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .then(
                                if (canSubmit) {
                                    Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(accentGradient)
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = if (canSubmit) Color.White else disabledCtaContent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Rename",
                                color = if (canSubmit) Color.White else disabledCtaContent,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
