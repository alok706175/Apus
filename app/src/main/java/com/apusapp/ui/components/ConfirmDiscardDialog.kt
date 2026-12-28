package com.apusapp.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.utils.HapticFeedbackStrength
import com.apusapp.utils.HapticManager

/**
 * Modern light/dark adaptive confirmation dialog for discarding changes or clearing lists.
 */
@Composable
fun ConfirmDiscardDialog(
    title: String = "Discard Changes?",
    message: String = "You have unsaved changes. Leaving now will discard your current progress.",
    confirmText: String = "Discard",
    dismissText: String = "Keep Editing",
    onConfirmDiscard: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val cardBg = if (isDark) Color(0xFF202227) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE8EAEE)
    val titleColor = if (isDark) Color(0xFFF3F4F6) else Color(0xFF111827)
    val bodyColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val messageCardBg = if (isDark) Color(0xFF2A2C33) else Color(0xFFF7F8FA)
    val messageCardBorder = if (isDark) Color.White.copy(alpha = 0.07f) else Color(0xFFE5E7EB)
    val cancelBg = if (isDark) Color(0xFF32343C) else Color(0xFFF1F3F6)
    val cancelTextColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151)

    val dangerAccent = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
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
            border = BorderStroke(0.85.dp, cardBorder),
            shadowElevation = if (isDark) 10.dp else 18.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .widthIn(max = 400.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Soft Halo Warning Icon Badge
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(outerHaloColor),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(innerBadgeColor)
                            .border(0.9.dp, innerBadgeBorder, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = dangerAccent,
                            modifier = Modifier.size(27.dp)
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

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    color = messageCardBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.75.dp, messageCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = message,
                        color = bodyColor,
                        fontSize = 13.5.sp,
                        lineHeight = 19.5.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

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
                                text = dismissText,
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
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.MEDIUM)
                            onConfirmDiscard()
                        },
                        shape = RoundedCornerShape(100.dp),
                        color = dangerButtonBg,
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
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
