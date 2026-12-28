package com.apusapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockPerson
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.apusapp.R
import com.apusapp.ui.components.NumericKeypad
import com.apusapp.ui.components.PatternLockView
import com.apusapp.ui.components.TactileButton
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.AppLockManager
import com.apusapp.utils.AppLockType
import com.apusapp.utils.HapticManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AppLockScreen(
    languageViewModel: LanguageViewModel,
    onUnlocked: () -> Unit,
    onDismiss: (() -> Unit)? = null,
    customTitle: String? = null,
    customSubtitle: String? = null
) {
    if (onDismiss != null) {
        BackHandler(onBack = onDismiss)
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lockType by AppLockManager.lockTypeFlow.collectAsState()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val pinLength = if (lockType == AppLockType.BIOMETRIC_OR_PIN) {
        AppLockManager.getBioPinLength(context)
    } else {
        AppLockManager.getPinLength(context)
    }
    val targetPinDigits = when (lockType) {
        AppLockType.PIN_6 -> 6
        AppLockType.PIN_4 -> 4
        else -> pinLength
    }
    val bioMode = remember(lockType) { AppLockManager.getBiometricMode(context) }
    val biometricIcon = if (bioMode == AppLockManager.BiometricMode.FACE) {
        Icons.Outlined.Face
    } else {
        Icons.Outlined.Fingerprint
    }

    var enteredPin by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isPatternError by remember { mutableStateOf(false) }
    var remainingLockoutSeconds by remember { mutableLongStateOf(AppLockManager.getRemainingLockoutSeconds()) }

    // Lockout countdown timer
    LaunchedEffect(remainingLockoutSeconds) {
        while (remainingLockoutSeconds > 0L) {
            delay(1000L)
            remainingLockoutSeconds = AppLockManager.getRemainingLockoutSeconds()
            if (remainingLockoutSeconds == 0L) {
                errorMessage = null
            }
        }
    }

    // Crisp horizontal shake animation on mismatch
    val shakeOffset = remember { Animatable(0f) }
    var errorShakeTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(errorShakeTrigger) {
        if (errorShakeTrigger > 0) {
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

    fun promptBiometrics() {
        if (remainingLockoutSeconds > 0L) return
        val activity = context as? FragmentActivity
        if (activity != null) {
            AppLockManager.authenticateWithBiometrics(
                activity = activity,
                title = languageViewModel.getString("app_name"),
                subtitle = languageViewModel.getString("lock_screen_subtitle"),
                negativeButtonText = languageViewModel.getString("btn_use_pin"),
                onSuccess = {
                    HapticManager.success()
                    onUnlocked()
                },
                onError = { err ->
                    HapticManager.error()
                    remainingLockoutSeconds = AppLockManager.getRemainingLockoutSeconds()
                    errorMessage = if (remainingLockoutSeconds > 0L) {
                        "Too many failed attempts. Locked for ${remainingLockoutSeconds}s."
                    } else {
                        err
                    }
                    errorShakeTrigger++
                }
            )
        }
    }

    fun promptDeviceCredential() {
        if (remainingLockoutSeconds > 0L) return
        val activity = context as? FragmentActivity
        if (activity != null) {
            AppLockManager.authenticateWithDeviceCredential(
                activity = activity,
                title = languageViewModel.getString("app_name"),
                subtitle = languageViewModel.getString("lock_type_device_desc"),
                onSuccess = {
                    HapticManager.success()
                    onUnlocked()
                },
                onError = { err ->
                    HapticManager.error()
                    remainingLockoutSeconds = AppLockManager.getRemainingLockoutSeconds()
                    errorMessage = if (remainingLockoutSeconds > 0L) {
                        "Too many failed attempts. Locked for ${remainingLockoutSeconds}s."
                    } else {
                        err
                    }
                    errorShakeTrigger++
                }
            )
        }
    }

    LaunchedEffect(lockType) {
        if (remainingLockoutSeconds == 0L) {
            when (lockType) {
                AppLockType.BIOMETRIC_OR_PIN -> promptBiometrics()
                AppLockType.DEVICE_CREDENTIAL -> promptDeviceCredential()
                else -> {}
            }
        }
    }

    fun handleDigit(digit: String) {
        if (remainingLockoutSeconds > 0L || isVerifying) return
        errorMessage = null
        if (enteredPin.length < targetPinDigits) {
            val updated = enteredPin + digit
            enteredPin = updated
            if (updated.length == targetPinDigits) {
                isVerifying = true
                scope.launch {
                    val isVerified = if (lockType == AppLockType.BIOMETRIC_OR_PIN) {
                        AppLockManager.verifyBioPinAsync(updated)
                    } else {
                        AppLockManager.verifyPinAsync(updated)
                    }
                    if (isVerified) {
                        HapticManager.success()
                        AppLockManager.unlockSession()
                        onUnlocked()
                    } else {
                        delay(70L)
                        HapticManager.error()
                        remainingLockoutSeconds = AppLockManager.getRemainingLockoutSeconds()
                        errorMessage = if (remainingLockoutSeconds > 0L) {
                            "${languageViewModel.getString("locked_try_again")} ${remainingLockoutSeconds}s"
                        } else {
                            val baseErr = languageViewModel.getString("pin_incorrect_error")
                            val remainingAttempts = AppLockManager.getRemainingAttemptsBeforeLockout()
                            if (AppLockManager.getFailedAttempts() >= 2 && remainingAttempts > 0) {
                                "$baseErr ($remainingAttempts ${languageViewModel.getString("attempts_remaining")})"
                            } else {
                                baseErr
                            }
                        }
                        enteredPin = ""
                        errorShakeTrigger++
                    }
                    isVerifying = false
                }
            }
        }
    }

    fun handleBackspace() {
        if (remainingLockoutSeconds > 0L || isVerifying) return
        errorMessage = null
        if (enteredPin.isNotEmpty()) {
            enteredPin = enteredPin.dropLast(1)
        }
    }

    fun handlePattern(pattern: List<Int>) {
        if (remainingLockoutSeconds > 0L || isVerifying) return
        errorMessage = null
        isPatternError = false
        isVerifying = true

        scope.launch {
            val isVerified = AppLockManager.verifyPatternAsync(pattern)
            if (isVerified) {
                HapticManager.success()
                AppLockManager.unlockSession()
                onUnlocked()
            } else {
                HapticManager.error()
                isPatternError = true
                remainingLockoutSeconds = AppLockManager.getRemainingLockoutSeconds()
                errorMessage = if (remainingLockoutSeconds > 0L) {
                    "${languageViewModel.getString("locked_try_again")} ${remainingLockoutSeconds}s"
                } else {
                    val baseErr = languageViewModel.getString("pattern_incorrect_error")
                    val remainingAttempts = AppLockManager.getRemainingAttemptsBeforeLockout()
                    if (AppLockManager.getFailedAttempts() >= 2 && remainingAttempts > 0) {
                        "$baseErr ($remainingAttempts ${languageViewModel.getString("attempts_remaining")})"
                    } else {
                        baseErr
                    }
                }
                errorShakeTrigger++
            }
            isVerifying = false
        }
    }

    val canvasTopColor = if (isDark) Color(0xFF0C0E14) else Color(0xFFF6F7FB)
    val canvasBottomColor = if (isDark) Color(0xFF10131C) else Color.White
    val primaryText = if (isDark) Color(0xFFF9FAFB) else Color(0xFF111827)
    val secondaryText = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val surfaceButtonBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White
    val surfaceButtonBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFFE5E7EB)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(canvasTopColor, canvasBottomColor)
                )
            )
    ) {
        val isCompactHeight = maxHeight < 680.dp
        val keySize = if (isCompactHeight) 64.dp else 74.dp
        val rowSpacing = if (isCompactHeight) 10.dp else 14.dp
        val patternSize = if (isCompactHeight) 270.dp else 308.dp

        // Soft ambient top coral aura
        Canvas(modifier = Modifier.fillMaxSize()) {
            val auraCenter = Offset(size.width / 2f, size.height * 0.18f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ApusCoral.copy(alpha = if (isDark) 0.15f else 0.09f),
                        Color.Transparent
                    ),
                    center = auraCenter,
                    radius = size.minDimension * 0.65f
                ),
                radius = size.minDimension * 0.65f,
                center = auraCenter
            )
        }

        if (onDismiss != null) {
            Surface(
                onClick = {
                    HapticManager.light()
                    onDismiss()
                },
                shape = CircleShape,
                color = surfaceButtonBg,
                border = BorderStroke(0.8.dp, surfaceButtonBorder),
                shadowElevation = if (isDark) 0.dp else 2.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cancel",
                        tint = primaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxSize()
                .align(Alignment.Center)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = if (isCompactHeight) 12.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header: Emblem + Eyebrow + Title + Subtitle
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = if (isCompactHeight) 12.dp else 28.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(if (isCompactHeight) 64.dp else 74.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isCompactHeight) 56.dp else 64.dp)
                            .shadow(
                                elevation = if (isDark) 10.dp else 14.dp,
                                shape = RoundedCornerShape(18.dp),
                                spotColor = ApusCoral.copy(alpha = 0.35f)
                            )
                            .clip(RoundedCornerShape(18.dp))
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.apus_icon_clean),
                            contentDescription = "Apus Logo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (isDark) Color(0xFF1F222A) else Color.White,
                        border = BorderStroke(1.dp, ApusCoral.copy(alpha = 0.35f)),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = ApusCoral,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (isCompactHeight) 10.dp else 14.dp))

                Text(
                    text = languageViewModel.getString("apus_secure"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp,
                    color = ApusCoral
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = customTitle ?: when (lockType) {
                        AppLockType.PATTERN -> languageViewModel.getString("draw_pattern")
                        AppLockType.DEVICE_CREDENTIAL -> languageViewModel.getString("device_unlock")
                        AppLockType.PIN_6 -> languageViewModel.getString("enter_pin_6")
                        AppLockType.PIN_4 -> languageViewModel.getString("enter_pin_4")
                        else -> if (targetPinDigits == 6) languageViewModel.getString("enter_pin_6") else languageViewModel.getString("enter_pin_4")
                    },
                    fontSize = if (customTitle != null) 19.sp else 23.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    color = primaryText,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = customSubtitle ?: languageViewModel.getString("lock_screen_subtitle"),
                    fontSize = 13.5.sp,
                    color = secondaryText,
                    textAlign = TextAlign.Center
                )
            }

            // Middle: Lockout / Animated PIN Dots / Error / Biometric Quick Pill
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .graphicsLayer { translationX = shakeOffset.value }
                    .padding(vertical = 6.dp)
            ) {
                if (remainingLockoutSeconds > 0L) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = if (isDark) 0.18f else 0.10f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(19.dp)
                            )
                            Text(
                                text = "${languageViewModel.getString("locked_try_again")} ${remainingLockoutSeconds}s",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else if (lockType == AppLockType.PIN_4 || lockType == AppLockType.PIN_6 || lockType == AppLockType.BIOMETRIC_OR_PIN) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (targetPinDigits >= 6) 15.dp else 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        for (i in 0 until targetPinDigits) {
                            val isFilled = i < enteredPin.length
                            val dotScale by animateFloatAsState(
                                targetValue = if (isFilled) 1.25f else 1.0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "PinDotScale_$i"
                            )
                            val dotColor by animateColorAsState(
                                targetValue = when {
                                    errorMessage != null -> MaterialTheme.colorScheme.error
                                    isFilled -> ApusCoral
                                    else -> Color.Transparent
                                },
                                animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
                                label = "PinDotColor_$i"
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
                                        scaleX = dotScale
                                        scaleY = dotScale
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
                }

                Box(
                    modifier = Modifier.heightIn(min = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (errorMessage != null && remainingLockoutSeconds == 0L) {
                        Text(
                            text = errorMessage ?: "",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
                    } else if (lockType == AppLockType.BIOMETRIC_OR_PIN && remainingLockoutSeconds == 0L) {
                        Surface(
                            onClick = {
                                HapticManager.light()
                                promptBiometrics()
                            },
                            shape = RoundedCornerShape(100.dp),
                            color = ApusCoral.copy(alpha = if (isDark) 0.14f else 0.08f),
                            border = BorderStroke(0.8.dp, ApusCoral.copy(alpha = 0.25f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = biometricIcon,
                                    contentDescription = null,
                                    tint = ApusCoral,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = languageViewModel.getString("tap_to_unlock_biometrics"),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ApusCoral
                                )
                            }
                        }
                    }
                }
            }

            // Bottom: Keypad / Pattern / Device Unlock
            when (lockType) {
                AppLockType.PATTERN -> {
                    Box(
                        modifier = Modifier
                            .padding(bottom = if (isCompactHeight) 8.dp else 18.dp)
                            .graphicsLayer { alpha = if (remainingLockoutSeconds > 0L) 0.35f else 1f },
                        contentAlignment = Alignment.Center
                    ) {
                        PatternLockView(
                            enabled = remainingLockoutSeconds == 0L && !isVerifying,
                            onPatternCompleted = { handlePattern(it) },
                            isError = isPatternError,
                            onErrorCleared = { isPatternError = false },
                            modifier = Modifier.size(patternSize)
                        )
                    }
                }

                AppLockType.DEVICE_CREDENTIAL -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 32.dp)
                    ) {
                        TactileButton(
                            onClick = { promptDeviceCredential() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(100.dp),
                            enabled = remainingLockoutSeconds == 0L
                        ) {
                            Icon(Icons.Outlined.LockPerson, contentDescription = null)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = languageViewModel.getString("btn_unlock_device"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                else -> {
                    Box(
                        modifier = Modifier
                            .padding(bottom = if (isCompactHeight) 8.dp else 16.dp)
                            .graphicsLayer { alpha = if (remainingLockoutSeconds > 0L) 0.35f else 1f },
                        contentAlignment = Alignment.Center
                    ) {
                        NumericKeypad(
                            onDigitClick = { handleDigit(it) },
                            onBackspaceClick = { handleBackspace() },
                            onBiometricClick = if (lockType == AppLockType.BIOMETRIC_OR_PIN) {
                                { promptBiometrics() }
                            } else null,
                            biometricIcon = biometricIcon,
                            enabled = remainingLockoutSeconds == 0L && !isVerifying,
                            keySize = keySize,
                            rowSpacing = rowSpacing
                        )
                    }
                }
            }
        }
    }
}
