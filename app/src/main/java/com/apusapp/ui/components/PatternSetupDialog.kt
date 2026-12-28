package com.apusapp.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.AppLockManager
import com.apusapp.utils.AppLockType
import com.apusapp.utils.HapticManager
import kotlinx.coroutines.launch

@Composable
fun PatternSetupDialog(
    languageViewModel: LanguageViewModel,
    onPatternSetSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val hasExistingPattern = remember {
        AppLockManager.hasPatternSet(context) && AppLockManager.lockTypeFlow.value == AppLockType.PATTERN
    }
    // Step: 0 = Verify Current Pattern, 1 = Draw New Pattern, 2 = Confirm Pattern
    var step by remember { mutableIntStateOf(if (hasExistingPattern) 0 else 1) }
    var firstPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isErrorPattern by remember { mutableStateOf(false) }
    var patternResetTrigger by remember { mutableIntStateOf(0) }

    val shakeOffset = remember { Animatable(0f) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            shakeOffset.snapTo(0f)
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 260
                    0f at 0
                    (-14f) at 45
                    14f at 95
                    (-10f) at 145
                    8f at 195
                    0f at 260
                }
            )
        }
    }

    fun handlePattern(pattern: List<Int>) {
        if (isProcessing) return
        errorMessage = null
        isErrorPattern = false

        when (step) {
            0 -> {
                isProcessing = true
                scope.launch {
                    val ok = AppLockManager.verifyPatternAsync(pattern)
                    if (ok) {
                        HapticManager.success()
                        step = 1
                        patternResetTrigger++
                    } else {
                        HapticManager.error()
                        isErrorPattern = true
                        errorMessage = "Incorrect pattern. Try again."
                        shakeTrigger++
                    }
                    isProcessing = false
                }
            }

            1 -> {
                if (pattern.size < 4) {
                    HapticManager.error()
                    isErrorPattern = true
                    errorMessage = "Connect at least 4 dots to create pattern."
                    firstPattern = emptyList()
                    shakeTrigger++
                } else {
                    HapticManager.light()
                    firstPattern = pattern
                    errorMessage = null
                    isErrorPattern = false
                }
            }

            2 -> {
                if (pattern.size < 4) {
                    HapticManager.error()
                    isErrorPattern = true
                    errorMessage = languageViewModel.getString("pattern_min_dots").takeIf { it != "pattern_min_dots" }
                        ?: "Connect at least 4 dots."
                    shakeTrigger++
                } else if (pattern == firstPattern) {
                    isProcessing = true
                    scope.launch {
                        AppLockManager.setPatternAsync(context, pattern)
                        HapticManager.success()
                        onPatternSetSuccess()
                        onDismiss()
                        isProcessing = false
                    }
                } else {
                    HapticManager.error()
                    isErrorPattern = true
                    errorMessage = languageViewModel.getString("pattern_mismatch").takeIf { it != "pattern_mismatch" }
                        ?: "Patterns do not match. Draw again."
                    shakeTrigger++
                }
            }
        }
    }

    val cardBg = if (isDark) Color(0xFF1B1D24) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE5E7EB)
    val primaryText = if (isDark) Color(0xFFF9FAFB) else Color(0xFF111827)
    val secondaryText = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val subtleBg = if (isDark) Color(0xFF2D303A) else Color(0xFFF1F3F7)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 410.dp),
            shape = RoundedCornerShape(28.dp),
            color = cardBg,
            border = BorderStroke(0.8.dp, cardBorder),
            shadowElevation = if (isDark) 10.dp else 16.dp,
            tonalElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp)
                    .graphicsLayer { translationX = shakeOffset.value },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = ApusCoral.copy(alpha = if (isDark) 0.16f else 0.10f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Gesture,
                                contentDescription = null,
                                tint = ApusCoral,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = when (step) {
                                    0 -> "VERIFY CURRENT"
                                    1 -> "STEP 1 OF 2"
                                    else -> "STEP 2 OF 2"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = ApusCoral
                            )
                        }
                    }

                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = subtleBg,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = secondaryText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                val title = when (step) {
                    0 -> "Draw Current Pattern"
                    1 -> "Draw New Pattern"
                    else -> "Confirm New Pattern"
                }
                val desc = when (step) {
                    0 -> "Verify your existing pattern to continue"
                    1 -> if (firstPattern.size >= 4) "Pattern recorded. Tap Continue or redraw" else "Connect at least 4 dots"
                    else -> "Draw the same pattern again to save"
                }

                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = primaryText,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = desc,
                    fontSize = 13.sp,
                    color = secondaryText,
                    textAlign = TextAlign.Center
                )

                Box(
                    modifier = Modifier
                        .heightIn(min = 24.dp)
                        .padding(top = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (errorMessage != null) {
                        Text(
                            text = errorMessage ?: "",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                PatternLockView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    enabled = !isProcessing,
                    isError = isErrorPattern,
                    resetTrigger = patternResetTrigger,
                    onErrorCleared = { isErrorPattern = false },
                    onPatternCompleted = { handlePattern(it) }
                )

                if (step == 1 && firstPattern.size >= 4) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = {
                                HapticManager.light()
                                firstPattern = emptyList()
                                errorMessage = null
                                isErrorPattern = false
                                patternResetTrigger++
                            },
                            shape = RoundedCornerShape(100.dp),
                            color = subtleBg,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Redraw",
                                    color = primaryText,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                HapticManager.light()
                                step = 2
                                errorMessage = null
                                isErrorPattern = false
                                patternResetTrigger++
                            },
                            shape = RoundedCornerShape(100.dp),
                            color = ApusCoral,
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Continue",
                                    color = Color.White,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                } else if (step == 2) {
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = {
                            HapticManager.light()
                            step = 1
                            firstPattern = emptyList()
                            errorMessage = null
                            isErrorPattern = false
                            patternResetTrigger++
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            tint = ApusCoral,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Change Pattern",
                            color = ApusCoral,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
