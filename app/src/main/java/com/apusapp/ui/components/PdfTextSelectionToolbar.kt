package com.apusapp.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Compact Vivo DocMaster-inspired floating text selection toolbar (2 rows x 3 columns).
 */
@Composable
fun PdfTextSelectionToolbar(
    onCopy: () -> Unit,
    onHighlight: () -> Unit,
    onUnderline: () -> Unit,
    onStrikethrough: () -> Unit,
    onBold: () -> Unit,
    onFontStyle: () -> Unit,
    onSizeMeasured: (IntSize) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .widthIn(min = 246.dp, max = 304.dp)
            .onSizeChanged(onSizeMeasured),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        shadowElevation = 10.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(0.75.dp, Color(0xFFE5E7EB))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ToolbarGridAction(
                    icon = Icons.Outlined.ContentCopy,
                    label = "Copy",
                    onClick = onCopy,
                    modifier = Modifier.weight(1f)
                )
                ToolbarGridAction(
                    icon = Icons.Outlined.BorderColor,
                    label = "Highlight",
                    accentTint = Color(0xFFD97706),
                    onClick = onHighlight,
                    modifier = Modifier.weight(1f)
                )
                ToolbarGridAction(
                    icon = Icons.Outlined.FormatUnderlined,
                    label = "Underline",
                    onClick = onUnderline,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ToolbarGridAction(
                    icon = Icons.Outlined.FormatStrikethrough,
                    label = "Strikethrough",
                    onClick = onStrikethrough,
                    modifier = Modifier.weight(1f)
                )
                ToolbarGridAction(
                    icon = Icons.Outlined.FormatBold,
                    label = "Bold",
                    onClick = onBold,
                    modifier = Modifier.weight(1f)
                )
                ToolbarGridAction(
                    icon = Icons.Outlined.TextFormat,
                    label = "Font Style",
                    onClick = onFontStyle,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ToolbarGridAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentTint: Color = Color(0xFF1F2937)
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accentTint,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            color = Color(0xFF1F2937),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Secondary formatting panel opened from "Font Style" in the floating selection toolbar.
 * Configures an editable text annotation overlay over the selected region.
 */
@Composable
fun PdfFontStylePanel(
    initialFontFamily: String,
    initialFontSizeSp: Float,
    initialIsBold: Boolean,
    initialIsItalic: Boolean,
    initialColorArgb: Long,
    onApply: (
        fontFamily: String,
        fontSizeSp: Float,
        isBold: Boolean,
        isItalic: Boolean,
        colorArgb: Long
    ) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var fontFamily by remember { mutableStateOf(initialFontFamily) }
    var fontSizeSp by remember { mutableFloatStateOf(initialFontSizeSp.coerceIn(8f, 32f)) }
    var isBold by remember { mutableStateOf(initialIsBold) }
    var isItalic by remember { mutableStateOf(initialIsItalic) }
    var colorArgb by remember { mutableLongStateOf(initialColorArgb) }

    val colorChoices = remember {
        listOf(
            0xFF111827L, // Near Black
            0xFF4B5563L, // Slate
            0xFF1D4ED8L, // Blue
            0xFFDC2626L, // Red
            0xFF15803DL, // Green
            0xFF7E22CEL  // Purple
        )
    }

    Surface(
        modifier = modifier.widthIn(min = 272.dp, max = 336.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        shadowElevation = 14.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(0.75.dp, Color(0xFFE5E7EB))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Font Style",
                        color = Color(0xFF111827),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Editable text annotation overlay",
                        color = Color(0xFF6B7280),
                        fontSize = 10.5.sp
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Font Style",
                        tint = Color(0xFF4B5563),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Font Family
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Sans", "Serif", "Mono").forEach { family ->
                    val selected = fontFamily == family
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable { fontFamily = family },
                        shape = RoundedCornerShape(9.dp),
                        color = if (selected) Color(0xFFEFF6FF) else Color(0xFFF9FAFB),
                        border = BorderStroke(
                            1.dp,
                            if (selected) Color(0xFF2563EB) else Color(0xFFE5E7EB)
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = family,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                fontFamily = when (family) {
                                    "Serif" -> FontFamily.Serif
                                    "Mono" -> FontFamily.Monospace
                                    else -> FontFamily.SansSerif
                                },
                                color = if (selected) Color(0xFF1D4ED8) else Color(0xFF374151)
                            )
                        }
                    }
                }
            }

            // Font Size + Weight + Style
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = Color(0xFFF9FAFB),
                    border = BorderStroke(1.dp, Color(0xFFE5E7EB))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        IconButton(
                            onClick = { fontSizeSp = (fontSizeSp - 1f).coerceAtLeast(8f) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Text("-", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF374151))
                        }
                        Text(
                            text = "${fontSizeSp.toInt()}sp",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF111827),
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        IconButton(
                            onClick = { fontSizeSp = (fontSizeSp + 1f).coerceAtMost(32f) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Text("+", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFF374151))
                        }
                    }
                }

                // Bold toggle
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable { isBold = !isBold },
                    shape = RoundedCornerShape(9.dp),
                    color = if (isBold) Color(0xFFEFF6FF) else Color(0xFFF9FAFB),
                    border = BorderStroke(1.dp, if (isBold) Color(0xFF2563EB) else Color(0xFFE5E7EB))
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "B",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = if (isBold) Color(0xFF1D4ED8) else Color(0xFF374151)
                        )
                    }
                }

                // Italic toggle
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable { isItalic = !isItalic },
                    shape = RoundedCornerShape(9.dp),
                    color = if (isItalic) Color(0xFFEFF6FF) else Color(0xFFF9FAFB),
                    border = BorderStroke(1.dp, if (isItalic) Color(0xFF2563EB) else Color(0xFFE5E7EB))
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "I",
                            fontStyle = FontStyle.Italic,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = if (isItalic) Color(0xFF1D4ED8) else Color(0xFF374151)
                        )
                    }
                }
            }

            // Text Color swatches
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Color",
                    fontSize = 12.sp,
                    color = Color(0xFF4B5563),
                    fontWeight = FontWeight.Medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    colorChoices.forEach { argb ->
                        val selected = colorArgb == argb
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color(0xFF2563EB) else Color(0xFFD1D5DB),
                                    shape = CircleShape
                                )
                                .clickable { colorArgb = argb },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { onApply(fontFamily, fontSizeSp, isBold, isItalic, colorArgb) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                contentPadding = PaddingValues(vertical = 0.dp)
            ) {
                Text("Apply Text Style", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}
