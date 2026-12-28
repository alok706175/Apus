package com.apusapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.AppLockManager
import com.apusapp.utils.HapticManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PinSetupDialog(
    languageViewModel: LanguageViewModel,
    targetLength: Int = 4,
    allowLengthToggle: Boolean = false,
    isBioPin: Boolean = false,
    titlePrefix: String? = null,
    onPinSetSuccess: (Int) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    var selectedLength by remember(targetLength) { mutableIntStateOf(targetLength) }
    var step by remember(targetLength) { mutableIntStateOf(1) }
    var firstPin by remember(targetLength) { mutableStateOf("") }
    var confirmPin by remember(targetLength) { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val currentPin = if (step == 1) firstPin else confirmPin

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

    fun submitConfirmPin(entered: String) {
        if (isProcessing) return
        isProcessing = true
        scope.launch {
            if (entered == firstPin) {
                if (isBioPin) {
                    AppLockManager.setBioPinAsync(context, entered, selectedLength)
                } else {
                    AppLockManager.setPinAsync(context, entered, selectedLength)
                }
                HapticManager.success()
                onPinSetSuccess(selectedLength)
                onDismiss()
            } else {
                delay(70L)
                HapticManager.error()
                errorMessage = languageViewModel.getString("pin_mismatch_error")
                confirmPin = ""
                shakeTrigger++
            }
            isProcessing = false
        }
    }

    fun handleDigit(digit: String) {
        if (isProcessing) return
        errorMessage = null

        if (step == 1) {
            if (firstPin.length < selectedLength) {
                val updated = firstPin + digit
                firstPin = updated
                if (updated.length == selectedLength) {
                    isProcessing = true
                    scope.launch {
                        delay(110L)
                        step = 2
                        confirmPin = ""
                        errorMessage = null
                        isProcessing = false
                    }
                }
            }
        } else {
            if (confirmPin.length < selectedLength) {
                val updated = confirmPin + digit
                confirmPin = updated
                if (updated.length == selectedLength) {
                    submitConfirmPin(updated)
                }
            }
        }
    }

    fun handleBackspace() {
        if (isProcessing) return
        errorMessage = null
        if (step == 1) {
            if (firstPin.isNotEmpty()) {
                firstPin = firstPin.dropLast(1)
            }
        } else {
            if (confirmPin.isNotEmpty()) {
                confirmPin = confirmPin.dropLast(1)
            } else {
                step = 1
            }
        }
    }

    val cardBg = if (isDark) Color(0xFF1B1D24) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE5E7EB)
    val primaryText = if (isDark) Color(0xFFF9FAFB) else Color(0xFF111827)
    val secondaryText = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val toggleBg = if (isDark) Color.White.copy(alpha = 0.06f) else Color(0xFFF2F4F8)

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
                // Header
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
                                imageVector = if (isBioPin) Icons.Outlined.Fingerprint else Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = ApusCoral,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "STEP $step OF 2",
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
                        color = toggleBg,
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

                val pfx = if (!titlePrefix.isNullOrEmpty()) "$titlePrefix " else ""
                val title = if (step == 1) {
                    "${pfx}Set $selectedLength-Digit PIN"
                } else {
                    "${pfx}Confirm $selectedLength-Digit PIN"
                }
                val desc = if (step == 1) {
                    "Enter a $selectedLength-digit ${if (isBioPin) "backup " else ""}security PIN"
                } else {
                    "Re-enter your $selectedLength-digit ${if (isBioPin) "backup " else ""}PIN"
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

                // Length Selector Toggle (4 Digits vs 6 Digits)
                if (step == 1 && allowLengthToggle) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(100.dp))
                            .background(toggleBg)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(4, 6).forEach { len ->
                            val isSelected = selectedLength == len
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(100.dp))
                                    .clickable {
                                        if (selectedLength != len) {
                                            HapticManager.light()
                                            selectedLength = len
                                            firstPin = ""
                                            confirmPin = ""
                                            errorMessage = null
                                        }
                                    },
                                color = if (isSelected) ApusCoral else Color.Transparent,
                                shape = RoundedCornerShape(100.dp)
                            ) {
                                Text(
                                    text = "$len-Digit PIN",
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else secondaryText,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // PIN Dots Indicator
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (selectedLength >= 6) 14.dp else 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0 until selectedLength) {
                        val isFilled = i < currentPin.length
                        val scale by animateFloatAsState(
                            targetValue = if (isFilled) 1.25f else 1.0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "SetupPinDotScale_$i"
                        )
                        val dotColor by animateColorAsState(
                            targetValue = when {
                                errorMessage != null -> MaterialTheme.colorScheme.error
                                isFilled -> ApusCoral
                                else -> Color.Transparent
                            },
                            animationSpec = tween(100, easing = FastOutSlowInEasing),
                            label = "SetupPinDotColor_$i"
                        )
                        val ringColor = when {
                            errorMessage != null -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                            isFilled -> ApusCoral
                            isDark -> Color.White.copy(alpha = 0.30f)
                            else -> Color(0xFF9CA3AF)
                        }

                        Box(
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(
                                    width = if (isFilled) 0.dp else 1.6.dp,
                                    color = if (isFilled) Color.Transparent else ringColor,
                                    shape = CircleShape
                                )
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .heightIn(min = 28.dp)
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
                    } else if (step == 2) {
                        TextButton(
                            onClick = {
                                HapticManager.light()
                                step = 1
                                firstPin = ""
                                confirmPin = ""
                                errorMessage = null
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                tint = ApusCoral,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Change PIN",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ApusCoral
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                NumericKeypad(
                    onDigitClick = { handleDigit(it) },
                    onBackspaceClick = { handleBackspace() },
                    onNextClick = {
                        if (step == 1 && firstPin.length == selectedLength) {
                            step = 2
                            errorMessage = null
                        } else if (step == 2 && confirmPin.length == selectedLength) {
                            submitConfirmPin(confirmPin)
                        }
                    },
                    isNextEnabled = currentPin.length == selectedLength,
                    nextIcon = Icons.Default.Check,
                    backspaceOnLeft = true,
                    enabled = !isProcessing,
                    keySize = 64.dp,
                    rowSpacing = 12.dp,
                    columnSpacing = 18.dp
                )
            }
        }
    }
}
