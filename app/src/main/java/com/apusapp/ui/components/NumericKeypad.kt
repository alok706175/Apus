package com.apusapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apusapp.utils.HapticManager
import kotlinx.coroutines.launch

/**
 * Ultra-responsive Light/Dark adaptive passcode keypad that triggers immediately
 * on pointer down (<5ms feedback) with zero ripple/tap-timeout delay.
 */
@Composable
fun NumericKeypad(
    onDigitClick: (String) -> Unit,
    onBackspaceClick: () -> Unit,
    onBiometricClick: (() -> Unit)? = null,
    onNextClick: (() -> Unit)? = null,
    isNextEnabled: Boolean = false,
    nextIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowForward,
    biometricIcon: ImageVector = Icons.Outlined.Fingerprint,
    backspaceOnLeft: Boolean = false,
    enabled: Boolean = true,
    keySize: Dp = 74.dp,
    rowSpacing: Dp = 14.dp,
    columnSpacing: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val lastRow = if (onNextClick != null || backspaceOnLeft) {
        listOf("back" to "", "0" to "+", "next" to "")
    } else {
        listOf("bio" to "", "0" to "+", "back" to "")
    }

    val keypadRows = listOf(
        listOf("1" to "", "2" to "ABC", "3" to "DEF"),
        listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
        listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
        lastRow
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(rowSpacing),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxWidth()
    ) {
        for (row in keypadRows) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(columnSpacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for ((key, sub) in row) {
                    when (key) {
                        "back" -> {
                            KeypadKeyDisc(
                                size = keySize,
                                enabled = enabled,
                                idleBg = if (isDark) Color.White.copy(alpha = 0.06f) else Color(0xFFEDF0F5),
                                pressedBg = if (isDark) Color.White.copy(alpha = 0.18f) else Color(0xFFDFE4EE),
                                borderColor = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE3E7EE),
                                elevation = 0.dp,
                                contentDescription = "Backspace",
                                onPress = onBackspaceClick
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151),
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                        }

                        "bio" -> {
                            if (onBiometricClick != null) {
                                val accent = MaterialTheme.colorScheme.primary
                                KeypadKeyDisc(
                                    size = keySize,
                                    enabled = enabled,
                                    idleBg = accent.copy(alpha = if (isDark) 0.16f else 0.10f),
                                    pressedBg = accent.copy(alpha = if (isDark) 0.30f else 0.20f),
                                    borderColor = accent.copy(alpha = if (isDark) 0.35f else 0.24f),
                                    elevation = 0.dp,
                                    contentDescription = "Biometric Unlock",
                                    onPress = onBiometricClick
                                ) {
                                    Icon(
                                        imageVector = biometricIcon,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.size(keySize))
                            }
                        }

                        "next" -> {
                            if (onNextClick != null) {
                                val accent = MaterialTheme.colorScheme.primary
                                KeypadKeyDisc(
                                    size = keySize,
                                    enabled = enabled && isNextEnabled,
                                    idleBg = if (isNextEnabled) accent else if (isDark) Color.White.copy(alpha = 0.05f) else Color(0xFFF1F3F7),
                                    pressedBg = accent.copy(alpha = 0.85f),
                                    borderColor = if (isNextEnabled) accent else if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFE5E7EB),
                                    elevation = if (isNextEnabled) 4.dp else 0.dp,
                                    contentDescription = "Next",
                                    onPress = onNextClick
                                ) {
                                    Icon(
                                        imageVector = nextIcon,
                                        contentDescription = null,
                                        tint = if (isNextEnabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.size(keySize))
                            }
                        }

                        else -> {
                            KeypadKeyDisc(
                                size = keySize,
                                enabled = enabled,
                                idleBg = if (isDark) Color.White.copy(alpha = 0.09f) else Color.White,
                                pressedBg = if (isDark) Color.White.copy(alpha = 0.22f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                borderColor = if (isDark) Color.White.copy(alpha = 0.13f) else Color(0xFFE5E7EB),
                                elevation = if (isDark) 0.dp else 2.dp,
                                contentDescription = key,
                                onPress = { onDigitClick(key) }
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = key,
                                        fontSize = if (keySize >= 70.dp) 27.sp else 24.sp,
                                        fontWeight = FontWeight.Normal,
                                        color = if (isDark) Color(0xFFF9FAFB) else Color(0xFF111827),
                                        lineHeight = 30.sp
                                    )
                                    if (sub.isNotEmpty()) {
                                        Text(
                                            text = sub,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 1.5.sp,
                                            color = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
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
}

@Composable
private fun KeypadKeyDisc(
    size: Dp,
    enabled: Boolean,
    idleBg: Color,
    pressedBg: Color,
    borderColor: Color,
    elevation: Dp,
    contentDescription: String,
    onPress: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val currentOnPress by rememberUpdatedState(onPress)
    val scaleAnim = remember { Animatable(1f) }
    var isPressed by remember { mutableStateOf(false) }

    val bgColor by animateColorAsState(
        targetValue = if (isPressed && enabled) pressedBg else idleBg,
        animationSpec = tween(durationMillis = 60),
        label = "KeypadKeyBg"
    )

    Surface(
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(0.8.dp, borderColor),
        shadowElevation = elevation,
        tonalElevation = 0.dp,
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scaleAnim.value
                scaleY = scaleAnim.value
            }
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
                this.role = Role.Button
                if (enabled) {
                    onClick {
                        currentOnPress()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isPressed = true
                    HapticManager.light(view, haptic)
                    currentOnPress()
                    scope.launch {
                        scaleAnim.animateTo(
                            targetValue = 0.90f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessHigh
                            )
                        )
                    }
                    waitForUpOrCancellation()
                    isPressed = false
                    scope.launch {
                        scaleAnim.animateTo(
                            targetValue = 1.0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}
