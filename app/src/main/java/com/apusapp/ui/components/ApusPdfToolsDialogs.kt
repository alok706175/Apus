package com.apusapp.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ui.screens.ExportRangeType
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.theme.ApusCoralGradientStart
import com.apusapp.utils.HapticFeedbackStrength
import com.apusapp.utils.HapticManager

private data class ToolSheetOption(
    val action: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
)

private data class ImageFormatSpec(
    val id: String,
    val badge: String,
)

private val FORMAT_SPECS = listOf(
    ImageFormatSpec("PNG", "Lossless"),
    ImageFormatSpec("JPG", "Compact"),
    ImageFormatSpec("JPEG", "Standard"),
)

private val SIGNATURE_INK_COLORS = listOf(
    Color(0xFF0D2B52),
    Color(0xFF111827),
    Color(0xFF1D4ED8),
    ApusCoral,
)

@Composable
private fun ModernDialogHeader(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClose: () -> Unit,
    titleColor: Color,
    mutedColor: Color,
    closeBg: Color,
    closeEnabled: Boolean = true,
) {
    val accentGradient = Brush.linearGradient(colors = listOf(ApusCoralGradientStart, ApusCoral))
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
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Surface(
            onClick = {
                if (closeEnabled) {
                    HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                    onClose()
                }
            },
            enabled = closeEnabled,
            shape = CircleShape,
            color = closeBg,
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close",
                    tint = if (closeEnabled) mutedColor else mutedColor.copy(alpha = 0.35f),
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

/**
 * Modern light/dark adaptive Save as Images export dialog for PDF Reader.
 */
@Composable
fun ApusSaveAsImagesDialog(
    pageCount: Int,
    currentPageNumber: Int,
    selectedFormat: String,
    exportRangeType: ExportRangeType,
    customRangeInput: String,
    parsedCustomCount: Int,
    isSavingImages: Boolean,
    onFormatSelected: (String) -> Unit,
    onRangeTypeSelected: (ExportRangeType) -> Unit,
    onCustomRangeChanged: (String) -> Unit,
    onConfirmSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardBg = if (isDark) Color(0xFF202227) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE8EAEE)
    val subtleControlBg = if (isDark) Color(0xFF2E3037) else Color(0xFFF3F4F6)
    val optionBg = if (isDark) Color(0xFF2A2C33) else Color(0xFFF7F8FA)
    val optionBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFE5E7EB)
    val inputFillBg = if (isDark) Color(0xFF262830) else Color(0xFFF8F9FB)
    val titleColor = if (isDark) Color(0xFFF3F4F6) else Color(0xFF111827)
    val mutedColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val cancelBg = if (isDark) Color(0xFF32343C) else Color(0xFFF1F3F6)
    val cancelTextColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151)
    val disabledCtaBg = if (isDark) Color(0xFF2F3139) else Color(0xFFE5E7EB)
    val disabledCtaContent = if (isDark) Color(0xFF6B7280) else Color(0xFF9CA3AF)

    val focusManager = LocalFocusManager.current
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.86f).dp
    val accentGradient = Brush.linearGradient(colors = listOf(ApusCoralGradientStart, ApusCoral))

    val isCustomValid = exportRangeType != ExportRangeType.CUSTOM || parsedCustomCount > 0
    val canConfirm = !isSavingImages && pageCount > 0 && isCustomValid

    Dialog(
        onDismissRequest = { if (!isSavingImages) onDismiss() },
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
                .widthIn(max = 440.dp)
                .wrapContentHeight()
                .heightIn(max = maxDialogHeight)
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
                ModernDialogHeader(
                    icon = Icons.Outlined.Image,
                    title = "Save as Images",
                    subtitle = "Export high-clarity pages to Pictures/ApusPDF",
                    onClose = onDismiss,
                    titleColor = titleColor,
                    mutedColor = mutedColor,
                    closeBg = subtleControlBg,
                    closeEnabled = !isSavingImages,
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.7.dp, color = cardBorder)
                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Format Picker
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "IMAGE FORMAT",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            ),
                            color = mutedColor
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FORMAT_SPECS.forEach { spec ->
                                val isSelected = selectedFormat == spec.id
                                Surface(
                                    onClick = {
                                        if (!isSavingImages) {
                                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                            onFormatSelected(spec.id)
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) ApusCoral.copy(alpha = if (isDark) 0.18f else 0.10f) else optionBg,
                                    border = BorderStroke(
                                        width = if (isSelected) 1.5.dp else 0.8.dp,
                                        color = if (isSelected) ApusCoral else optionBorder
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = spec.id,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) ApusCoral else titleColor,
                                        )
                                        Text(
                                            text = spec.badge,
                                            fontSize = 10.5.sp,
                                            color = if (isSelected) ApusCoral.copy(alpha = 0.85f) else mutedColor,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Export Range Picker
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "EXPORT RANGE",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            ),
                            color = mutedColor
                        )

                        RangeOptionCard(
                            icon = Icons.Outlined.Layers,
                            title = "All Pages",
                            subtitle = "$pageCount ${if (pageCount == 1) "page" else "pages"}",
                            selected = exportRangeType == ExportRangeType.ALL_PAGES,
                            enabled = !isSavingImages,
                            isDark = isDark,
                            optionBg = optionBg,
                            optionBorder = optionBorder,
                            titleColor = titleColor,
                            mutedColor = mutedColor,
                            onClick = { onRangeTypeSelected(ExportRangeType.ALL_PAGES) },
                        )

                        RangeOptionCard(
                            icon = Icons.Outlined.FileCopy,
                            title = "Current Page Only",
                            subtitle = "Page $currentPageNumber",
                            selected = exportRangeType == ExportRangeType.CURRENT_PAGE,
                            enabled = !isSavingImages,
                            isDark = isDark,
                            optionBg = optionBg,
                            optionBorder = optionBorder,
                            titleColor = titleColor,
                            mutedColor = mutedColor,
                            onClick = { onRangeTypeSelected(ExportRangeType.CURRENT_PAGE) },
                        )

                        Surface(
                            onClick = {
                                if (!isSavingImages) {
                                    HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                    onRangeTypeSelected(ExportRangeType.CUSTOM)
                                }
                            },
                            shape = RoundedCornerShape(15.dp),
                            color = if (exportRangeType == ExportRangeType.CUSTOM) {
                                ApusCoral.copy(alpha = if (isDark) 0.16f else 0.08f)
                            } else optionBg,
                            border = BorderStroke(
                                width = if (exportRangeType == ExportRangeType.CUSTOM) 1.5.dp else 0.8.dp,
                                color = if (exportRangeType == ExportRangeType.CUSTOM) ApusCoral else optionBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Tune,
                                            contentDescription = null,
                                            tint = if (exportRangeType == ExportRangeType.CUSTOM) ApusCoral else mutedColor,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Column {
                                            Text(
                                                text = "Custom Range",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = titleColor
                                            )
                                            Text(
                                                text = "Specify pages like 1-3, 5",
                                                fontSize = 12.sp,
                                                color = mutedColor
                                            )
                                        }
                                    }
                                    ModernSelectionDot(
                                        selected = exportRangeType == ExportRangeType.CUSTOM,
                                        borderColor = optionBorder
                                    )
                                }

                                AnimatedVisibility(
                                    visible = exportRangeType == ExportRangeType.CUSTOM,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = customRangeInput,
                                            onValueChange = onCustomRangeChanged,
                                            enabled = !isSavingImages,
                                            label = { Text("Pages (e.g. 1-3, 5)") },
                                            placeholder = { Text("1-$pageCount") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(14.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedContainerColor = inputFillBg,
                                                unfocusedContainerColor = inputFillBg,
                                                focusedBorderColor = ApusCoral,
                                                unfocusedBorderColor = optionBorder,
                                                focusedLabelColor = ApusCoral,
                                                cursorColor = ApusCoral,
                                                focusedTextColor = titleColor,
                                                unfocusedTextColor = titleColor,
                                            ),
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Text,
                                                imeAction = ImeAction.Done
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        if (customRangeInput.isNotBlank()) {
                                            Text(
                                                text = if (parsedCustomCount > 0) {
                                                    "$parsedCustomCount page(s) selected"
                                                } else {
                                                    "Enter valid page numbers between 1 and $pageCount"
                                                },
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (parsedCustomCount > 0) ApusCoral else MaterialTheme.colorScheme.error,
                                                modifier = Modifier.padding(start = 4.dp, top = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isSavingImages) {
                        Surface(
                            color = ApusCoral.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = ApusCoral
                                )
                                Text(
                                    text = "Rendering and saving images...",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = titleColor
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Bottom Balanced Action Pill Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            if (!isSavingImages) {
                                HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                onDismiss()
                            }
                        },
                        enabled = !isSavingImages,
                        shape = RoundedCornerShape(100.dp),
                        color = cancelBg,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Cancel",
                                color = if (!isSavingImages) cancelTextColor else disabledCtaContent,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            if (canConfirm) {
                                HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                onConfirmSave()
                            }
                        },
                        enabled = canConfirm,
                        shape = RoundedCornerShape(100.dp),
                        color = if (canConfirm) Color.Transparent else disabledCtaBg,
                        shadowElevation = if (canConfirm) 4.dp else 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .then(
                                if (canConfirm) {
                                    Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(accentGradient)
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSavingImages) "Saving..." else "Save Images",
                                color = if (canConfirm) Color.White else disabledCtaContent,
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

@Composable
private fun RangeOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    isDark: Boolean,
    optionBg: Color,
    optionBorder: Color,
    titleColor: Color,
    mutedColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = {
            if (enabled) {
                HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                onClick()
            }
        },
        shape = RoundedCornerShape(15.dp),
        color = if (selected) ApusCoral.copy(alpha = if (isDark) 0.16f else 0.08f) else optionBg,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 0.8.dp,
            color = if (selected) ApusCoral else optionBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) ApusCoral else mutedColor,
                    modifier = Modifier.size(19.dp)
                )
                Column {
                    Text(
                        text = title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor
                    )
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = mutedColor
                    )
                }
            }
            ModernSelectionDot(selected = selected, borderColor = optionBorder)
        }
    }
}

@Composable
private fun ModernSelectionDot(
    selected: Boolean,
    borderColor: Color,
) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(if (selected) ApusCoral else Color.Transparent)
            .border(
                width = if (selected) 0.dp else 1.5.dp,
                color = if (selected) ApusCoral else borderColor,
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * Modern Draw & Type E-Signature dialog matching the Apus design system.
 */
@Composable
fun ApusSignatureDialog(
    currentPageNumber: Int,
    totalPages: Int,
    initialTypedName: String,
    savedSignatureBitmap: Bitmap?,
    onPlaceBitmapSignature: (targetPageIndex: Int, bitmap: Bitmap, newlyDrawn: Boolean) -> Unit,
    onPlaceTypedSignature: (targetPageIndex: Int, text: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardBg = if (isDark) Color(0xFF202227) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE8EAEE)
    val subtleControlBg = if (isDark) Color(0xFF2E3037) else Color(0xFFF3F4F6)
    val optionBg = if (isDark) Color(0xFF2A2C33) else Color(0xFFF7F8FA)
    val optionBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFE5E7EB)
    val inputFillBg = if (isDark) Color(0xFF262830) else Color(0xFFF8F9FB)
    val titleColor = if (isDark) Color(0xFFF3F4F6) else Color(0xFF111827)
    val mutedColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val cancelBg = if (isDark) Color(0xFF32343C) else Color(0xFFF1F3F6)
    val cancelTextColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151)
    val disabledCtaBg = if (isDark) Color(0xFF2F3139) else Color(0xFFE5E7EB)
    val disabledCtaContent = if (isDark) Color(0xFF6B7280) else Color(0xFF9CA3AF)

    val safeCurrentIdx = (currentPageNumber - 1).coerceIn(0, (totalPages - 1).coerceAtLeast(0))
    val lastIdx = (totalPages - 1).coerceAtLeast(0)

    var signMode by remember { mutableStateOf("DRAW") }
    var sigStrokes by remember { mutableStateOf<List<List<Offset>>>(emptyList()) }
    var curSigStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var inkColor by remember { mutableStateOf(SIGNATURE_INK_COLORS.first()) }
    var padWidth by remember { mutableIntStateOf(600) }
    var padHeight by remember { mutableIntStateOf(260) }
    var typedName by remember { mutableStateOf(initialTypedName) }
    var placeOnLastPage by remember { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.86f).dp
    val accentGradient = Brush.linearGradient(colors = listOf(ApusCoralGradientStart, ApusCoral))

    val hasDrawnOrSaved = sigStrokes.isNotEmpty() || savedSignatureBitmap != null
    val canPlace = if (signMode == "DRAW") hasDrawnOrSaved else typedName.trim().isNotEmpty()

    Dialog(
        onDismissRequest = onDismiss,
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
                .widthIn(max = 440.dp)
                .wrapContentHeight()
                .heightIn(max = maxDialogHeight)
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
                ModernDialogHeader(
                    icon = Icons.Outlined.Draw,
                    title = "Signature",
                    subtitle = "Draw or type and place on your PDF",
                    onClose = onDismiss,
                    titleColor = titleColor,
                    mutedColor = mutedColor,
                    closeBg = subtleControlBg,
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.7.dp, color = cardBorder)
                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Segmented Draw / Type Switch
                    Surface(
                        color = optionBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.75.dp, optionBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                Triple("DRAW", "Draw", Icons.Outlined.Gesture),
                                Triple("TYPE", "Type", Icons.Outlined.Keyboard),
                            ).forEach { (mode, label, icon) ->
                                val selected = signMode == mode
                                Surface(
                                    onClick = {
                                        HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                        signMode = mode
                                    },
                                    shape = RoundedCornerShape(11.dp),
                                    color = if (selected) cardBg else Color.Transparent,
                                    shadowElevation = if (selected) 2.dp else 0.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 9.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (selected) ApusCoral else mutedColor,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = label,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) titleColor else mutedColor,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (signMode == "DRAW") {
                        // Optional Saved Signature Preview Chip
                        if (savedSignatureBitmap != null && sigStrokes.isEmpty()) {
                            Surface(
                                color = optionBg,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(0.75.dp, optionBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Saved Signature Ready",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = titleColor
                                        )
                                        Text(
                                            text = "Place directly or sketch below",
                                            fontSize = 11.sp,
                                            color = mutedColor
                                        )
                                    }
                                    Surface(
                                        color = Color.White,
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(0.75.dp, optionBorder),
                                        modifier = Modifier.size(width = 104.dp, height = 44.dp)
                                    ) {
                                        Image(
                                            bitmap = savedSignatureBitmap.asImageBitmap(),
                                            contentDescription = "Saved Signature",
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Signature Drawing Pad
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, optionBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(156.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(inkColor) {
                                            detectDragGestures(
                                                onDragStart = { off -> curSigStroke = listOf(off) },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    curSigStroke = curSigStroke + change.position
                                                },
                                                onDragEnd = {
                                                    if (curSigStroke.size > 1) {
                                                        sigStrokes = sigStrokes + listOf(curSigStroke)
                                                    }
                                                    curSigStroke = emptyList()
                                                }
                                            )
                                        }
                                ) {
                                    padWidth = size.width.toInt().coerceAtLeast(200)
                                    padHeight = size.height.toInt().coerceAtLeast(100)
                                    val guideY = size.height * 0.78f
                                    drawLine(
                                        color = Color(0xFFE5E7EB),
                                        start = Offset(28.dp.toPx(), guideY),
                                        end = Offset(size.width - 28.dp.toPx(), guideY),
                                        strokeWidth = 1.dp.toPx()
                                    )
                                    (sigStrokes + listOf(curSigStroke)).forEach { pts ->
                                        if (pts.size > 1) {
                                            val p = ComposePath()
                                            p.moveTo(pts[0].x, pts[0].y)
                                            for (i in 1 until pts.size) p.lineTo(pts[i].x, pts[i].y)
                                            drawPath(
                                                path = p,
                                                color = inkColor,
                                                style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                            )
                                        }
                                    }
                                }
                                if (sigStrokes.isEmpty() && curSigStroke.isEmpty()) {
                                    Text(
                                        text = "Sign here",
                                        fontSize = 13.sp,
                                        color = Color(0xFF9CA3AF),
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .padding(bottom = 14.dp)
                                    )
                                }
                            }
                        }

                        // Ink Swatches & Clear Pad Pill Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Ink", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = mutedColor)
                                SIGNATURE_INK_COLORS.forEach { swatch ->
                                    val active = inkColor == swatch
                                    Surface(
                                        onClick = { inkColor = swatch },
                                        shape = CircleShape,
                                        color = swatch,
                                        border = if (active) BorderStroke(2.dp, titleColor) else BorderStroke(1.dp, cardBorder),
                                        modifier = Modifier.size(24.dp)
                                    ) {}
                                }
                            }

                            Surface(
                                onClick = {
                                    sigStrokes = emptyList()
                                    curSigStroke = emptyList()
                                },
                                enabled = sigStrokes.isNotEmpty(),
                                shape = RoundedCornerShape(10.dp),
                                color = if (sigStrokes.isNotEmpty()) ApusCoral.copy(alpha = 0.12f) else subtleControlBg
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        tint = if (sigStrokes.isNotEmpty()) ApusCoral else disabledCtaContent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Clear Pad",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (sigStrokes.isNotEmpty()) ApusCoral else disabledCtaContent
                                    )
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = typedName,
                            onValueChange = { typedName = it },
                            label = { Text("Full Name / Initials") },
                            placeholder = { Text("Enter your name") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = inputFillBg,
                                unfocusedContainerColor = inputFillBg,
                                focusedBorderColor = ApusCoral,
                                unfocusedBorderColor = optionBorder,
                                focusedLabelColor = ApusCoral,
                                cursorColor = ApusCoral,
                                focusedTextColor = titleColor,
                                unfocusedTextColor = titleColor,
                            ),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Done
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Live Handwritten Signature Preview
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(0.85.dp, optionBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                                Text(
                                    text = typedName.ifBlank { "Your signature preview" },
                                    fontSize = 26.sp,
                                    fontFamily = FontFamily.Cursive,
                                    fontStyle = FontStyle.Italic,
                                    fontWeight = FontWeight.Bold,
                                    color = if (typedName.isBlank()) Color(0xFF9CA3AF) else inkColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Page Placement Picker
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "PLACEMENT",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            ),
                            color = mutedColor
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                false to "Page $currentPageNumber",
                                true to "Last Page ($totalPages)",
                            ).forEach { (isLast, label) ->
                                val selected = placeOnLastPage == isLast
                                Surface(
                                    onClick = { placeOnLastPage = isLast },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) ApusCoral.copy(alpha = if (isDark) 0.18f else 0.10f) else optionBg,
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 0.8.dp,
                                        color = if (selected) ApusCoral else optionBorder
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) ApusCoral else titleColor
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Balanced Pill CTA Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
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
                        onClick = {
                            if (canPlace) {
                                val targetPage = if (placeOnLastPage) lastIdx else safeCurrentIdx
                                HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                if (signMode == "DRAW") {
                                    val bmpToUse = if (sigStrokes.isNotEmpty()) {
                                        val bmp = Bitmap.createBitmap(padWidth, padHeight, Bitmap.Config.ARGB_8888)
                                        val c = android.graphics.Canvas(bmp)
                                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                            color = inkColor.toArgb()
                                            style = Paint.Style.STROKE
                                            strokeWidth = 7f
                                            strokeCap = Paint.Cap.ROUND
                                            strokeJoin = Paint.Join.ROUND
                                        }
                                        sigStrokes.forEach { pts ->
                                            if (pts.size > 1) {
                                                val path = Path()
                                                path.moveTo(pts[0].x, pts[0].y)
                                                for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
                                                c.drawPath(path, paint)
                                            }
                                        }
                                        bmp
                                    } else {
                                        savedSignatureBitmap
                                    }
                                    if (bmpToUse != null) {
                                        onPlaceBitmapSignature(targetPage, bmpToUse, sigStrokes.isNotEmpty())
                                    }
                                } else {
                                    onPlaceTypedSignature(targetPage, typedName.trim())
                                }
                            }
                        },
                        enabled = canPlace,
                        shape = RoundedCornerShape(100.dp),
                        color = if (canPlace) Color.Transparent else disabledCtaBg,
                        shadowElevation = if (canPlace) 4.dp else 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .then(
                                if (canPlace) {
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
                                tint = if (canPlace) Color.White else disabledCtaContent,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Save & Place",
                                color = if (canPlace) Color.White else disabledCtaContent,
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

/**
 * Modern categorized Page Tools picker dialog for organizing PDF pages from inside Reader.
 */
@Composable
fun ApusPageToolsDialog(
    onSelectTool: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardBg = if (isDark) Color(0xFF202227) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE8EAEE)
    val subtleControlBg = if (isDark) Color(0xFF2E3037) else Color(0xFFF3F4F6)
    val itemBg = if (isDark) Color(0xFF2A2C33) else Color(0xFFF7F8FA)
    val itemBorder = if (isDark) Color.White.copy(alpha = 0.07f) else Color(0xFFE5E7EB)
    val titleColor = if (isDark) Color(0xFFF3F4F6) else Color(0xFF111827)
    val mutedColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val closeBtnBg = if (isDark) Color(0xFF32343C) else Color(0xFFF1F3F6)
    val closeTextColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151)

    val tools = remember {
        listOf(
            ToolSheetOption("reorder", "Organize / Reorder Pages", "Drag, rotate or delete multiple pages", Icons.Outlined.SwapVert, ApusCoral),
            ToolSheetOption("split", "Split / Extract Pages", "Save specific page ranges as new PDF", Icons.Outlined.ContentCut, Color(0xFF2563EB)),
            ToolSheetOption("merge", "Merge with Another PDF", "Combine documents seamlessly", Icons.AutoMirrored.Outlined.CallMerge, Color(0xFF7C3AED)),
            ToolSheetOption("rotate", "Rotate Pages", "Fix orientation of any page", Icons.AutoMirrored.Outlined.RotateRight, Color(0xFF0D9488)),
            ToolSheetOption("delete", "Delete Pages", "Remove unwanted pages cleanly", Icons.Outlined.DeleteSweep, Color(0xFFDC2626)),
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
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
                .widthIn(max = 440.dp)
                .wrapContentHeight()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 20.dp)
            ) {
                ModernDialogHeader(
                    icon = Icons.Outlined.DashboardCustomize,
                    title = "Page Tools",
                    subtitle = "Choose an action for this document",
                    onClose = onDismiss,
                    titleColor = titleColor,
                    mutedColor = mutedColor,
                    closeBg = subtleControlBg,
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.7.dp, color = cardBorder)
                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    tools.forEach { tool ->
                        Surface(
                            onClick = {
                                HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                onSelectTool(tool.action)
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = itemBg,
                            border = BorderStroke(0.75.dp, itemBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(tool.accent.copy(alpha = if (isDark) 0.20f else 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = tool.icon,
                                        contentDescription = null,
                                        tint = tool.accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tool.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = titleColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = tool.subtitle,
                                        fontSize = 11.5.sp,
                                        color = mutedColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = mutedColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Surface(
                    onClick = {
                        HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(100.dp),
                    color = closeBtnBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Close",
                            color = closeTextColor,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
