package com.apusapp.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderDelete
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.R

/**
 * Light/Dark adaptive confirmation dialog for moving single or multiple files to Recycle Bin.
 */
@Composable
fun MoveToRecycleBinDialog(
    title: String = "Move to Recycle Bin?",
    fileName: String? = null,
    itemCount: Int = 1,
    description: String = "Items in Recycle Bin are kept for 30 days before permanent deletion.",
    confirmText: String = "Move to Bin",
    cancelText: String = "Cancel",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val cardBg = if (isDark) Color(0xFF202227) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE8EAEE)
    val titleColor = if (isDark) Color(0xFFF3F4F6) else Color(0xFF111827)
    val bodyColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val chipBg = if (isDark) Color(0xFF2B2D34) else Color(0xFFF5F6F8)
    val chipBorder = if (isDark) Color.White.copy(alpha = 0.07f) else Color(0xFFE5E7EB)
    val chipTextColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF1F2937)
    val cancelBg = if (isDark) Color(0xFF32343C) else Color(0xFFF1F3F6)
    val cancelTextColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151)

    val dangerAccent = if (isDark) Color(0xFFF05252) else Color(0xFFDC2626)
    val dangerButtonBg = Color(0xFFE13D3D)
    val outerHaloColor = dangerAccent.copy(alpha = if (isDark) 0.14f else 0.08f)
    val innerBadgeColor = dangerAccent.copy(alpha = if (isDark) 0.22f else 0.14f)
    val innerBadgeBorder = dangerAccent.copy(alpha = if (isDark) 0.28f else 0.18f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cardBg,
            border = BorderStroke(0.8.dp, cardBorder),
            shadowElevation = if (isDark) 10.dp else 16.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 390.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Layered Soft Halo Trash Icon Badge
                Box(
                    modifier = Modifier
                        .size(74.dp)
                        .clip(CircleShape)
                        .background(outerHaloColor),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(innerBadgeColor)
                            .border(0.9.dp, innerBadgeBorder, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = dangerAccent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = title,
                    color = titleColor,
                    fontSize = 19.5.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = 25.sp
                )

                if (!fileName.isNullOrBlank() || itemCount > 1) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        color = chipBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.75.dp, chipBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (!fileName.isNullOrBlank()) {
                                val ext = fileName.substringAfterLast('.', "").lowercase()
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
                                        "xls", "xlsx" -> Color(0xFF16A34A)
                                        "ppt", "pptx" -> Color(0xFFEA580C)
                                        else -> bodyColor
                                    }
                                    Icon(
                                        imageVector = Icons.Outlined.InsertDriveFile,
                                        contentDescription = null,
                                        tint = iconTint,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = fileName,
                                    color = chipTextColor,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.FolderDelete,
                                    contentDescription = null,
                                    tint = dangerAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "$itemCount selected items",
                                    color = chipTextColor,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = description,
                    color = bodyColor,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                Spacer(modifier = Modifier.height(22.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(100.dp),
                        color = cancelBg,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = cancelText,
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
                        onClick = onConfirm,
                        shape = RoundedCornerShape(100.dp),
                        color = dangerButtonBg,
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = confirmText,
                                color = Color.White,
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
