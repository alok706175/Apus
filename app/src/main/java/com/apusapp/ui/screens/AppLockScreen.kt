package com.apusapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockPerson
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.AppLockManager
import com.apusapp.utils.AppLockType
import com.apusapp.utils.HapticManager
import kotlinx.coroutines.delay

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
    val lockType by AppLockManager.lockTypeFlow.collectAsState()
    val pinLength = if (lockType == AppLockType.BIOMETRIC_OR_PIN) {
        AppLockManager.getBioPinLength(context)
    } else {
        AppLockManager.getPinLength(context)
    }
    val targetPinDigits = if (lockType == AppLockType.PIN_6) 6 else if (lockType == AppLockType.PIN_4) 4 else pinLength

    var enteredPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isPatternError by remember { mutableStateOf(false) }
    var remainingLockoutSeconds by remember { mutableLongStateOf(AppLockManager.getRemainingLockoutSeconds()) }

    // Lockout countdown timer loop
    LaunchedEffect(remainingLockoutSeconds) {
        while (remainingLockoutSeconds > 0L) {
            delay(1000L)
            remainingLockoutSeconds = AppLockManager.getRemainingLockoutSeconds()
            if (remainingLockoutSeconds == 0L) {
                errorMessage = null
            }
        }
    }

    // Shake animation on error
    val shakeOffset = remember { Animatable(0f) }
    LaunchedEffect(errorMessage) {
        if (errorMessage != null && remainingLockoutSeconds == 0L) {
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 350
                    0f at 0
                    (-14f) at 50
                    14f at 100
                    (-10f) at 150
                    10f at 200
                    (-5f) at 250
                    5f at 300
                    0f at 350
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
                    if (remainingLockoutSeconds > 0L) {
                        errorMessage = "Too many failed attempts. Locked for ${remainingLockoutSeconds}s."
                    } else {
                        errorMessage = err
                    }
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
                    if (remainingLockoutSeconds > 0L) {
                        errorMessage = "Too many failed attempts. Locked for ${remainingLockoutSeconds}s."
                    } else {
                        errorMessage = err
                    }
                }
            )
        }
    }

    // Auto-prompt biometrics or device lock on initial screen display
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
        if (remainingLockoutSeconds > 0L) return
        errorMessage = null
        HapticManager.light()
        if (enteredPin.length < targetPinDigits) {
            val updated = enteredPin + digit
            enteredPin = updated
            if (updated.length == targetPinDigits) {
                val isVerified = if (lockType == AppLockType.BIOMETRIC_OR_PIN) {
                    AppLockManager.verifyBioPin(updated)
                } else {
                    AppLockManager.verifyPin(updated)
                }
                if (isVerified) {
                    HapticManager.success()
                    AppLockManager.unlockSession()
                    onUnlocked()
                } else {
                    HapticManager.error()
                    remainingLockoutSeconds = AppLockManager.getRemainingLockoutSeconds()
                    if (remainingLockoutSeconds > 0L) {
                        errorMessage = "${languageViewModel.getString("locked_try_again")} ${remainingLockoutSeconds}s"
                    } else {
                        val baseErr = languageViewModel.getString("pin_incorrect_error")
                        val remainingAttempts = AppLockManager.getRemainingAttemptsBeforeLockout()
                        errorMessage = if (AppLockManager.getFailedAttempts() >= 2 && remainingAttempts > 0) {
                            "$baseErr ($remainingAttempts ${languageViewModel.getString("attempts_remaining")})"
                        } else {
                            baseErr
                        }
                    }
                    enteredPin = ""
                }
            }
        }
    }

    fun handleBackspace() {
        if (remainingLockoutSeconds > 0L) return
        errorMessage = null
        HapticManager.light()
        if (enteredPin.isNotEmpty()) {
            enteredPin = enteredPin.dropLast(1)
        }
    }

    fun handlePattern(pattern: List<Int>) {
        if (remainingLockoutSeconds > 0L) return
        errorMessage = null
        isPatternError = false

        if (AppLockManager.verifyPattern(pattern)) {
            HapticManager.success()
            AppLockManager.unlockSession()
            onUnlocked()
        } else {
            HapticManager.error()
            isPatternError = true
            remainingLockoutSeconds = AppLockManager.getRemainingLockoutSeconds()
            if (remainingLockoutSeconds > 0L) {
                errorMessage = "${languageViewModel.getString("locked_try_again")} ${remainingLockoutSeconds}s"
            } else {
                val baseErr = languageViewModel.getString("pattern_incorrect_error")
                val remainingAttempts = AppLockManager.getRemainingAttemptsBeforeLockout()
                errorMessage = if (AppLockManager.getFailedAttempts() >= 2 && remainingAttempts > 0) {
                    "$baseErr ($remainingAttempts ${languageViewModel.getString("attempts_remaining")})"
                } else {
                    baseErr
                }
            }
        }
    }

    val backgroundGradient = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.background
        )
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundGradient),
        contentAlignment = Alignment.Center
    ) {
        if (onDismiss != null) {
            IconButton(
                onClick = {
                    HapticManager.light()
                    onDismiss()
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cancel",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header Section
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 12.dp)
            ) {
                // Security Badge Pill
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    border = androidx.compose.foundation.BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = languageViewModel.getString("apus_secure"),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.2.sp
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // App Icon / Original Apus Logo with subtle elevation & brand glow
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .shadow(
                            elevation = 14.dp,
                            shape = RoundedCornerShape(22.dp),
                            spotColor = Color(0xFFFF5E38).copy(alpha = 0.35f),
                            ambientColor = Color(0xFFFF5E38).copy(alpha = 0.15f)
                        )
                        .clip(RoundedCornerShape(22.dp))
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.apus_icon_clean),
                        contentDescription = "Apus Logo",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                Text(
                    text = customTitle ?: when (lockType) {
                        AppLockType.PATTERN -> languageViewModel.getString("draw_pattern")
                        AppLockType.DEVICE_CREDENTIAL -> languageViewModel.getString("device_unlock")
                        AppLockType.PIN_6 -> languageViewModel.getString("enter_pin_6")
                        AppLockType.PIN_4 -> languageViewModel.getString("enter_pin_4")
                        else -> if (targetPinDigits == 6) languageViewModel.getString("enter_pin_6") else languageViewModel.getString("enter_pin_4")
                    },
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = if (customTitle != null) 18.sp else 22.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )

                if (customSubtitle != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = customSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }

            // Middle Section (Lockout Banner, Error Message, Indicators)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .graphicsLayer { translationX = shakeOffset.value }
                    .padding(vertical = 8.dp)
            ) {
                if (remainingLockoutSeconds > 0L) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        border = androidx.compose.foundation.BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.padding(horizontal = 16.dp)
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
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "${languageViewModel.getString("locked_try_again")} ${remainingLockoutSeconds}s",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else if (lockType == AppLockType.PIN_4 || lockType == AppLockType.PIN_6 || lockType == AppLockType.BIOMETRIC_OR_PIN) {
                    // Animated Scaling PIN Dots with Glow
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (i in 0 until targetPinDigits) {
                            val isFilled = i < enteredPin.length
                            val scale by animateFloatAsState(
                                targetValue = if (isFilled) 1.25f else 1.0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessLow
                                ),
                                label = "PinDotScale_$i"
                            )

                            val dotColor by animateColorAsState(
                                targetValue = when {
                                    errorMessage != null -> MaterialTheme.colorScheme.error
                                    isFilled -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                animationSpec = tween(150),
                                label = "PinDotColor_$i"
                            )

                            Box(
                                modifier = Modifier
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                    }
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                                    .border(
                                        width = if (isFilled) 0.dp else 1.5.dp,
                                        color = if (isFilled) Color.Transparent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                }

                if (errorMessage != null && remainingLockoutSeconds == 0L) {
                    Text(
                        text = errorMessage ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        textAlign = TextAlign.Center
                    )
                }

                if (lockType == AppLockType.BIOMETRIC_OR_PIN && remainingLockoutSeconds == 0L) {
                    Surface(
                        onClick = {
                            HapticManager.light()
                            promptBiometrics()
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        border = androidx.compose.foundation.BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = languageViewModel.getString("tap_to_unlock_biometrics"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Bottom Section: Interactive Unlock Mechanism
            when (lockType) {
                AppLockType.PATTERN -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(bottom = 12.dp)
                            .graphicsLayer { alpha = if (remainingLockoutSeconds > 0L) 0.38f else 1f }
                    ) {
                        PatternLockView(
                            onPatternCompleted = { handlePattern(it) },
                            isError = isPatternError,
                            onErrorCleared = { isPatternError = false },
                            modifier = Modifier.size(310.dp)
                        )
                    }
                }

                AppLockType.DEVICE_CREDENTIAL -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 36.dp)
                    ) {
                        TactileButton(
                            onClick = { promptDeviceCredential() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            shape = RoundedCornerShape(18.dp),
                            enabled = remainingLockoutSeconds == 0L
                        ) {
                            Icon(Icons.Outlined.LockPerson, contentDescription = null)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = languageViewModel.getString("btn_unlock_device"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                else -> {
                    // PIN_4, PIN_6, BIOMETRIC_OR_PIN
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(bottom = 12.dp)
                            .graphicsLayer { alpha = if (remainingLockoutSeconds > 0L) 0.38f else 1f }
                    ) {
                        NumericKeypad(
                            onDigitClick = { handleDigit(it) },
                            onBackspaceClick = { handleBackspace() },
                            onBiometricClick = if (lockType == AppLockType.BIOMETRIC_OR_PIN) {
                                { promptBiometrics() }
                            } else null
                        )
                    }
                }
            }
        }
    }
}
