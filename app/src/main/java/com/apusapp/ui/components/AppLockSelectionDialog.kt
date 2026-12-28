package com.apusapp.ui.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.FragmentActivity
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.AppLockManager
import com.apusapp.utils.AppLockType
import com.apusapp.utils.AutoLockTimeout
import com.apusapp.utils.BiometricStatus
import com.apusapp.utils.HapticManager

@Suppress("UNUSED_PARAMETER")
@Composable
fun AppLockSelectionDialog(
    currentType: AppLockType,
    languageViewModel: LanguageViewModel,
    onRequestSetPin: () -> Unit = {},
    onLockTypeChanged: (AppLockType) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    var selectedType by remember {
        mutableStateOf(if (currentType == AppLockType.DEVICE_CREDENTIAL) AppLockType.NONE else currentType)
    }
    val bioStatus = remember { AppLockManager.getBiometricStatus(context) }
    val isBiometricAvailable = bioStatus == BiometricStatus.AVAILABLE
    val hasEnrolledFp = remember { AppLockManager.hasEnrolledFingerprint(context) }
    val hasFaceCapability = remember { AppLockManager.hasFaceCapability(context) }
    var selectedBioMode by remember { mutableStateOf(AppLockManager.getBiometricMode(context)) }
    var targetBioMode by remember { mutableStateOf(selectedBioMode) }

    var hasPin by remember { mutableStateOf(AppLockManager.hasPinSet(context)) }
    var pinLength by remember { mutableIntStateOf(AppLockManager.getPinLength(context)) }
    var hasBioPin by remember { mutableStateOf(AppLockManager.hasBioPinSet(context)) }
    var bioPinLength by remember { mutableIntStateOf(AppLockManager.getBioPinLength(context)) }
    var hasPattern by remember { mutableStateOf(AppLockManager.hasPatternSet(context)) }

    val autoLockTimeout by AppLockManager.autoLockTimeoutFlow.collectAsState()
    var selectedTimeout by remember { mutableStateOf(autoLockTimeout) }

    val isLockEnabled = selectedType != AppLockType.NONE

    var showPinSetupDialog by remember { mutableStateOf(false) }
    var pinSetupTargetLength by remember { mutableIntStateOf(4) }
    var isBioPinSetup by remember { mutableStateOf(false) }
    var showPatternSetupDialog by remember { mutableStateOf(false) }
    var showBiometricEnrollDialog by remember { mutableStateOf(false) }
    var showAddMethodDialog by remember { mutableStateOf(false) }
    var showDisableConfirmDialog by remember { mutableStateOf(false) }

    val pageBg = if (isDark) Color(0xFF0E1015) else Color(0xFFF5F6FA)
    val cardBg = if (isDark) Color(0xFF1A1C23) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFE7E9EF)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.07f) else Color(0xFFECEEF3)
    val primaryText = if (isDark) Color(0xFFF9FAFB) else Color(0xFF111827)
    val secondaryText = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val backBtnBg = if (isDark) Color(0xFF232630) else Color.White

    BackHandler {
        if (showAddMethodDialog) {
            showAddMethodDialog = false
        } else {
            onDismiss()
        }
    }

    Surface(
        color = pageBg,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = {
                        HapticManager.light()
                        if (showAddMethodDialog) showAddMethodDialog = false else onDismiss()
                    },
                    shape = CircleShape,
                    color = backBtnBg,
                    border = BorderStroke(0.8.dp, cardBorder),
                    shadowElevation = if (isDark) 0.dp else 2.dp,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Back",
                            tint = primaryText,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (showAddMethodDialog) {
                            languageViewModel.getString("add_unlock_method")
                        } else {
                            languageViewModel.getString("settings_app_lock")
                        },
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (showAddMethodDialog) {
                            "Select an authentication method"
                        } else {
                            "Protect your documents & private vault"
                        },
                        fontSize = 12.5.sp,
                        color = secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            AnimatedContent(
                targetState = showAddMethodDialog,
                transitionSpec = {
                    if (targetState) {
                        (slideInHorizontally(tween(180)) { it / 3 } + fadeIn(tween(160)))
                            .togetherWith(fadeOut(tween(110)))
                    } else {
                        (slideInHorizontally(tween(180)) { -it / 3 } + fadeIn(tween(160)))
                            .togetherWith(fadeOut(tween(110)))
                    }
                },
                label = "AppLockSettingsTransition"
            ) { isPickingMethod ->
                if (isPickingMethod) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "AVAILABLE UNLOCK METHODS",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                            color = secondaryText,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )

                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = cardBg,
                            border = BorderStroke(0.8.dp, cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                MethodSelectionRow(
                                    icon = Icons.Outlined.Pin,
                                    iconTint = ApusCoral,
                                    title = languageViewModel.getString("lock_type_pin_4"),
                                    subtitle = "Fast and effortless 4-digit passcode",
                                    primaryText = primaryText,
                                    secondaryText = secondaryText,
                                    isDark = isDark,
                                    onClick = {
                                        isBioPinSetup = false
                                        pinSetupTargetLength = 4
                                        showPinSetupDialog = true
                                    }
                                )
                                HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))

                                MethodSelectionRow(
                                    icon = Icons.Outlined.Password,
                                    iconTint = Color(0xFF3B82F6),
                                    title = languageViewModel.getString("lock_type_pin_6"),
                                    subtitle = "Enhanced 6-digit passcode security",
                                    primaryText = primaryText,
                                    secondaryText = secondaryText,
                                    isDark = isDark,
                                    onClick = {
                                        isBioPinSetup = false
                                        pinSetupTargetLength = 6
                                        showPinSetupDialog = true
                                    }
                                )
                                HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))

                                MethodSelectionRow(
                                    icon = Icons.Outlined.Gesture,
                                    iconTint = Color(0xFF10B981),
                                    title = languageViewModel.getString("lock_type_pattern"),
                                    subtitle = "Draw a continuous 3x3 pattern",
                                    primaryText = primaryText,
                                    secondaryText = secondaryText,
                                    isDark = isDark,
                                    onClick = {
                                        showPatternSetupDialog = true
                                    }
                                )

                                if (isBiometricAvailable) {
                                    HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))
                                    if (hasEnrolledFp && hasFaceCapability) {
                                        MethodSelectionRow(
                                            icon = Icons.Outlined.Fingerprint,
                                            iconTint = Color(0xFF8B5CF6),
                                            title = "Fingerprint & Face Unlock",
                                            subtitle = "Biometric unlock with backup PIN",
                                            primaryText = primaryText,
                                            secondaryText = secondaryText,
                                            isDark = isDark,
                                            onClick = {
                                                targetBioMode = AppLockManager.BiometricMode.BOTH
                                                isBioPinSetup = true
                                                pinSetupTargetLength = 4
                                                showPinSetupDialog = true
                                            }
                                        )
                                        HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))
                                        MethodSelectionRow(
                                            icon = Icons.Outlined.Fingerprint,
                                            iconTint = Color(0xFF8B5CF6),
                                            title = "Fingerprint Unlock Only",
                                            subtitle = "Fingerprint sensor with backup PIN",
                                            primaryText = primaryText,
                                            secondaryText = secondaryText,
                                            isDark = isDark,
                                            onClick = {
                                                targetBioMode = AppLockManager.BiometricMode.FINGERPRINT
                                                isBioPinSetup = true
                                                pinSetupTargetLength = 4
                                                showPinSetupDialog = true
                                            }
                                        )
                                        HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))
                                        MethodSelectionRow(
                                            icon = Icons.Outlined.Face,
                                            iconTint = Color(0xFF8B5CF6),
                                            title = "Face Unlock Only",
                                            subtitle = "Face recognition with backup PIN",
                                            primaryText = primaryText,
                                            secondaryText = secondaryText,
                                            isDark = isDark,
                                            onClick = {
                                                targetBioMode = AppLockManager.BiometricMode.FACE
                                                isBioPinSetup = true
                                                pinSetupTargetLength = 4
                                                showPinSetupDialog = true
                                            }
                                        )
                                    } else if (hasFaceCapability && !hasEnrolledFp) {
                                        MethodSelectionRow(
                                            icon = Icons.Outlined.Face,
                                            iconTint = Color(0xFF8B5CF6),
                                            title = "Face Unlock",
                                            subtitle = "Face recognition with backup PIN",
                                            primaryText = primaryText,
                                            secondaryText = secondaryText,
                                            isDark = isDark,
                                            onClick = {
                                                targetBioMode = AppLockManager.BiometricMode.FACE
                                                isBioPinSetup = true
                                                pinSetupTargetLength = 4
                                                showPinSetupDialog = true
                                            }
                                        )
                                    } else {
                                        MethodSelectionRow(
                                            icon = Icons.Outlined.Fingerprint,
                                            iconTint = Color(0xFF8B5CF6),
                                            title = "Fingerprint Unlock",
                                            subtitle = "Fingerprint sensor with backup PIN",
                                            primaryText = primaryText,
                                            secondaryText = secondaryText,
                                            isDark = isDark,
                                            onClick = {
                                                targetBioMode = AppLockManager.BiometricMode.FINGERPRINT
                                                isBioPinSetup = true
                                                pinSetupTargetLength = 4
                                                showPinSetupDialog = true
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                } else {
                    val toggleAppLock: (Boolean) -> Unit = { enabled ->
                        HapticManager.light()
                        if (!enabled) {
                            showDisableConfirmDialog = true
                        } else {
                            showAddMethodDialog = true
                        }
                    }

                    val activeMethodLabel = when (selectedType) {
                        AppLockType.PIN_4 -> languageViewModel.getString("lock_type_pin_4")
                        AppLockType.PIN_6 -> languageViewModel.getString("lock_type_pin_6")
                        AppLockType.PATTERN -> languageViewModel.getString("lock_type_pattern")
                        AppLockType.BIOMETRIC_OR_PIN -> when (selectedBioMode) {
                            AppLockManager.BiometricMode.FACE -> "Face + Backup PIN"
                            AppLockManager.BiometricMode.FINGERPRINT -> "Fingerprint + Backup PIN"
                            AppLockManager.BiometricMode.BOTH -> "Biometric + Backup PIN"
                        }
                        else -> "Disabled"
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        // Hero Protection Card
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = Color.Transparent,
                            border = BorderStroke(
                                width = 0.8.dp,
                                color = if (isLockEnabled) {
                                    if (isDark) Color(0xFF2D3346) else Color(0xFF242838)
                                } else {
                                    cardBorder
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .then(
                                    if (isLockEnabled) {
                                        Modifier.background(
                                            Brush.linearGradient(
                                                colors = listOf(Color(0xFF171A24), Color(0xFF252A3A))
                                            )
                                        )
                                    } else {
                                        Modifier.background(cardBg)
                                    }
                                )
                                .clickable { toggleAppLock(!isLockEnabled) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isLockEnabled) {
                                                Brush.linearGradient(listOf(Color(0xFFFF6B4A), Color(0xFFE11D48)))
                                            } else {
                                                Brush.linearGradient(
                                                    listOf(
                                                        ApusCoral.copy(alpha = if (isDark) 0.20f else 0.12f),
                                                        ApusCoral.copy(alpha = if (isDark) 0.12f else 0.08f)
                                                    )
                                                )
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isLockEnabled) Icons.Outlined.VerifiedUser else Icons.Outlined.Shield,
                                        contentDescription = null,
                                        tint = if (isLockEnabled) Color.White else ApusCoral,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = languageViewModel.getString("app_lock_protection"),
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isLockEnabled) Color.White else primaryText
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (isLockEnabled) {
                                            "Active • $activeMethodLabel"
                                        } else {
                                            languageViewModel.getString("app_lock_protection_sub")
                                        },
                                        fontSize = 12.5.sp,
                                        color = if (isLockEnabled) Color(0xFFCBD5E1) else secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Switch(
                                    checked = isLockEnabled,
                                    onCheckedChange = toggleAppLock,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = ApusCoral,
                                        uncheckedThumbColor = if (isDark) Color(0xFF9CA3AF) else Color.White,
                                        uncheckedTrackColor = if (isDark) Color(0xFF2D303A) else Color(0xFFE5E7EB)
                                    )
                                )
                            }
                        }

                        if (!isLockEnabled) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = cardBg,
                                border = BorderStroke(0.8.dp, cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Text(
                                        text = languageViewModel.getString("security_privacy"),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = primaryText
                                    )
                                    Text(
                                        text = languageViewModel.getString("app_lock_intro_desc"),
                                        fontSize = 13.sp,
                                        color = secondaryText,
                                        lineHeight = 19.sp
                                    )

                                    HorizontalDivider(thickness = 0.6.dp, color = dividerColor)

                                    LockFeatureHighlightRow(
                                        icon = Icons.Outlined.Pin,
                                        tint = ApusCoral,
                                        title = "Instant Passcode Entry",
                                        subtitle = "Zero-lag 4 or 6-digit PIN verification",
                                        primaryText = primaryText,
                                        secondaryText = secondaryText,
                                        isDark = isDark
                                    )
                                    LockFeatureHighlightRow(
                                        icon = Icons.Outlined.Gesture,
                                        tint = Color(0xFF10B981),
                                        title = "Fluid Pattern Unlock",
                                        subtitle = "Smooth 3x3 drawing with fast dot snapping",
                                        primaryText = primaryText,
                                        secondaryText = secondaryText,
                                        isDark = isDark
                                    )
                                    LockFeatureHighlightRow(
                                        icon = Icons.Outlined.Timer,
                                        tint = Color(0xFF3B82F6),
                                        title = "Flexible Auto-Lock",
                                        subtitle = "Lock immediately or on screen close",
                                        primaryText = primaryText,
                                        secondaryText = secondaryText,
                                        isDark = isDark
                                    )

                                    Spacer(modifier = Modifier.height(2.dp))

                                    Surface(
                                        onClick = {
                                            HapticManager.light()
                                            showAddMethodDialog = true
                                        },
                                        shape = RoundedCornerShape(100.dp),
                                        color = ApusCoral,
                                        shadowElevation = 2.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "Set Up App Lock",
                                                color = Color.White,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            // Unlock Methods Group
                            Text(
                                text = "UNLOCK METHOD",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.9.sp,
                                color = secondaryText,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )

                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = cardBg,
                                border = BorderStroke(0.8.dp, cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    GroupedLockOptionRow(
                                        title = languageViewModel.getString("lock_type_pin_4"),
                                        icon = Icons.Outlined.Pin,
                                        accentTint = ApusCoral,
                                        isSelected = selectedType == AppLockType.PIN_4,
                                        trailingAction = if (selectedType == AppLockType.PIN_4 && hasPin && pinLength == 4) "Change" else null,
                                        primaryText = primaryText,
                                        secondaryText = secondaryText,
                                        isDark = isDark,
                                        onTrailingActionClick = {
                                            isBioPinSetup = false
                                            pinSetupTargetLength = 4
                                            showPinSetupDialog = true
                                        },
                                        onClick = {
                                            HapticManager.light()
                                            if (selectedType != AppLockType.PIN_4 || !hasPin || pinLength != 4) {
                                                isBioPinSetup = false
                                                pinSetupTargetLength = 4
                                                showPinSetupDialog = true
                                            }
                                        }
                                    )
                                    HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))

                                    GroupedLockOptionRow(
                                        title = languageViewModel.getString("lock_type_pin_6"),
                                        icon = Icons.Outlined.Password,
                                        accentTint = Color(0xFF3B82F6),
                                        isSelected = selectedType == AppLockType.PIN_6,
                                        trailingAction = if (selectedType == AppLockType.PIN_6 && hasPin && pinLength == 6) "Change" else null,
                                        primaryText = primaryText,
                                        secondaryText = secondaryText,
                                        isDark = isDark,
                                        onTrailingActionClick = {
                                            isBioPinSetup = false
                                            pinSetupTargetLength = 6
                                            showPinSetupDialog = true
                                        },
                                        onClick = {
                                            HapticManager.light()
                                            if (selectedType != AppLockType.PIN_6 || !hasPin || pinLength != 6) {
                                                isBioPinSetup = false
                                                pinSetupTargetLength = 6
                                                showPinSetupDialog = true
                                            }
                                        }
                                    )
                                    HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))

                                    GroupedLockOptionRow(
                                        title = languageViewModel.getString("lock_type_pattern"),
                                        icon = Icons.Outlined.Gesture,
                                        accentTint = Color(0xFF10B981),
                                        isSelected = selectedType == AppLockType.PATTERN,
                                        trailingAction = if (selectedType == AppLockType.PATTERN && hasPattern) "Change" else null,
                                        primaryText = primaryText,
                                        secondaryText = secondaryText,
                                        isDark = isDark,
                                        onTrailingActionClick = { showPatternSetupDialog = true },
                                        onClick = {
                                            HapticManager.light()
                                            if (selectedType != AppLockType.PATTERN || !hasPattern) {
                                                showPatternSetupDialog = true
                                            }
                                        }
                                    )

                                    if (isBiometricAvailable) {
                                        HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))
                                        if (hasEnrolledFp && hasFaceCapability) {
                                            GroupedLockOptionRow(
                                                title = "Fingerprint & Face (+ PIN)",
                                                icon = Icons.Outlined.Fingerprint,
                                                accentTint = Color(0xFF8B5CF6),
                                                isSelected = selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.BOTH,
                                                trailingAction = if (selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.BOTH && hasBioPin) "Change PIN" else null,
                                                primaryText = primaryText,
                                                secondaryText = secondaryText,
                                                isDark = isDark,
                                                onTrailingActionClick = {
                                                    targetBioMode = AppLockManager.BiometricMode.BOTH
                                                    isBioPinSetup = true
                                                    pinSetupTargetLength = bioPinLength
                                                    showPinSetupDialog = true
                                                },
                                                onClick = {
                                                    HapticManager.light()
                                                    targetBioMode = AppLockManager.BiometricMode.BOTH
                                                    if (selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.BOTH && hasBioPin) {
                                                        // active
                                                    } else if (hasBioPin) {
                                                        selectedBioMode = AppLockManager.BiometricMode.BOTH
                                                        AppLockManager.setBiometricMode(context, AppLockManager.BiometricMode.BOTH)
                                                        AppLockManager.setLockType(context, AppLockType.BIOMETRIC_OR_PIN)
                                                        selectedType = AppLockType.BIOMETRIC_OR_PIN
                                                    } else {
                                                        isBioPinSetup = true
                                                        pinSetupTargetLength = 4
                                                        showPinSetupDialog = true
                                                    }
                                                }
                                            )
                                            HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))

                                            GroupedLockOptionRow(
                                                title = "Fingerprint Only (+ PIN)",
                                                icon = Icons.Outlined.Fingerprint,
                                                accentTint = Color(0xFF8B5CF6),
                                                isSelected = selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.FINGERPRINT,
                                                trailingAction = if (selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.FINGERPRINT && hasBioPin) "Change PIN" else null,
                                                primaryText = primaryText,
                                                secondaryText = secondaryText,
                                                isDark = isDark,
                                                onTrailingActionClick = {
                                                    targetBioMode = AppLockManager.BiometricMode.FINGERPRINT
                                                    isBioPinSetup = true
                                                    pinSetupTargetLength = bioPinLength
                                                    showPinSetupDialog = true
                                                },
                                                onClick = {
                                                    HapticManager.light()
                                                    targetBioMode = AppLockManager.BiometricMode.FINGERPRINT
                                                    if (selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.FINGERPRINT && hasBioPin) {
                                                        // active
                                                    } else if (hasBioPin) {
                                                        selectedBioMode = AppLockManager.BiometricMode.FINGERPRINT
                                                        AppLockManager.setBiometricMode(context, AppLockManager.BiometricMode.FINGERPRINT)
                                                        AppLockManager.setLockType(context, AppLockType.BIOMETRIC_OR_PIN)
                                                        selectedType = AppLockType.BIOMETRIC_OR_PIN
                                                    } else {
                                                        isBioPinSetup = true
                                                        pinSetupTargetLength = 4
                                                        showPinSetupDialog = true
                                                    }
                                                }
                                            )
                                            HorizontalDivider(thickness = 0.6.dp, color = dividerColor, modifier = Modifier.padding(start = 66.dp, end = 16.dp))

                                            GroupedLockOptionRow(
                                                title = "Face Unlock Only (+ PIN)",
                                                icon = Icons.Outlined.Face,
                                                accentTint = Color(0xFF8B5CF6),
                                                isSelected = selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.FACE,
                                                trailingAction = if (selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.FACE && hasBioPin) "Change PIN" else null,
                                                primaryText = primaryText,
                                                secondaryText = secondaryText,
                                                isDark = isDark,
                                                onTrailingActionClick = {
                                                    targetBioMode = AppLockManager.BiometricMode.FACE
                                                    isBioPinSetup = true
                                                    pinSetupTargetLength = bioPinLength
                                                    showPinSetupDialog = true
                                                },
                                                onClick = {
                                                    HapticManager.light()
                                                    targetBioMode = AppLockManager.BiometricMode.FACE
                                                    if (selectedType == AppLockType.BIOMETRIC_OR_PIN && selectedBioMode == AppLockManager.BiometricMode.FACE && hasBioPin) {
                                                        // active
                                                    } else if (hasBioPin) {
                                                        selectedBioMode = AppLockManager.BiometricMode.FACE
                                                        AppLockManager.setBiometricMode(context, AppLockManager.BiometricMode.FACE)
                                                        AppLockManager.setLockType(context, AppLockType.BIOMETRIC_OR_PIN)
                                                        selectedType = AppLockType.BIOMETRIC_OR_PIN
                                                    } else {
                                                        isBioPinSetup = true
                                                        pinSetupTargetLength = 4
                                                        showPinSetupDialog = true
                                                    }
                                                }
                                            )
                                        } else if (hasFaceCapability && !hasEnrolledFp) {
                                            GroupedLockOptionRow(
                                                title = "Face Unlock (+ Backup PIN)",
                                                icon = Icons.Outlined.Face,
                                                accentTint = Color(0xFF8B5CF6),
                                                isSelected = selectedType == AppLockType.BIOMETRIC_OR_PIN,
                                                trailingAction = if (selectedType == AppLockType.BIOMETRIC_OR_PIN && hasBioPin) "Change PIN" else null,
                                                primaryText = primaryText,
                                                secondaryText = secondaryText,
                                                isDark = isDark,
                                                onTrailingActionClick = {
                                                    targetBioMode = AppLockManager.BiometricMode.FACE
                                                    isBioPinSetup = true
                                                    pinSetupTargetLength = bioPinLength
                                                    showPinSetupDialog = true
                                                },
                                                onClick = {
                                                    HapticManager.light()
                                                    targetBioMode = AppLockManager.BiometricMode.FACE
                                                    if (selectedType == AppLockType.BIOMETRIC_OR_PIN && hasBioPin) {
                                                        // active
                                                    } else if (hasBioPin) {
                                                        selectedBioMode = AppLockManager.BiometricMode.FACE
                                                        AppLockManager.setBiometricMode(context, AppLockManager.BiometricMode.FACE)
                                                        AppLockManager.setLockType(context, AppLockType.BIOMETRIC_OR_PIN)
                                                        selectedType = AppLockType.BIOMETRIC_OR_PIN
                                                    } else {
                                                        isBioPinSetup = true
                                                        pinSetupTargetLength = 4
                                                        showPinSetupDialog = true
                                                    }
                                                }
                                            )
                                        } else {
                                            GroupedLockOptionRow(
                                                title = "Fingerprint Unlock (+ Backup PIN)",
                                                icon = Icons.Outlined.Fingerprint,
                                                accentTint = Color(0xFF8B5CF6),
                                                isSelected = selectedType == AppLockType.BIOMETRIC_OR_PIN,
                                                trailingAction = if (selectedType == AppLockType.BIOMETRIC_OR_PIN && hasBioPin) "Change PIN" else null,
                                                primaryText = primaryText,
                                                secondaryText = secondaryText,
                                                isDark = isDark,
                                                onTrailingActionClick = {
                                                    targetBioMode = AppLockManager.BiometricMode.FINGERPRINT
                                                    isBioPinSetup = true
                                                    pinSetupTargetLength = bioPinLength
                                                    showPinSetupDialog = true
                                                },
                                                onClick = {
                                                    HapticManager.light()
                                                    targetBioMode = AppLockManager.BiometricMode.FINGERPRINT
                                                    if (selectedType == AppLockType.BIOMETRIC_OR_PIN && hasBioPin) {
                                                        // active
                                                    } else if (hasBioPin) {
                                                        selectedBioMode = AppLockManager.BiometricMode.FINGERPRINT
                                                        AppLockManager.setBiometricMode(context, AppLockManager.BiometricMode.FINGERPRINT)
                                                        AppLockManager.setLockType(context, AppLockType.BIOMETRIC_OR_PIN)
                                                        selectedType = AppLockType.BIOMETRIC_OR_PIN
                                                    } else {
                                                        isBioPinSetup = true
                                                        pinSetupTargetLength = 4
                                                        showPinSetupDialog = true
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            // Auto-Lock Interval Group
                            Text(
                                text = "AUTO-LOCK INTERVAL",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.9.sp,
                                color = secondaryText,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )

                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = cardBg,
                                border = BorderStroke(0.8.dp, cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    AutoLockTimeout.entries.forEachIndexed { idx, timeout ->
                                        val timeoutTitle = when (timeout) {
                                            AutoLockTimeout.IMMEDIATE -> languageViewModel.getString("timeout_immediate")
                                            AutoLockTimeout.ONE_MINUTE -> languageViewModel.getString("timeout_1_min")
                                            AutoLockTimeout.FIVE_MINUTES -> languageViewModel.getString("timeout_5_min")
                                            AutoLockTimeout.TEN_MINUTES -> languageViewModel.getString("timeout_10_min")
                                            AutoLockTimeout.SCREEN_CLOSED -> languageViewModel.getString("timeout_screen_closed")
                                        }
                                        val isRowSelected = selectedTimeout == timeout

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    HapticManager.light()
                                                    selectedTimeout = timeout
                                                    AppLockManager.setAutoLockTimeout(context, timeout)
                                                }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (timeout == AutoLockTimeout.SCREEN_CLOSED) {
                                                    Icons.Outlined.PhoneAndroid
                                                } else {
                                                    Icons.Outlined.Timer
                                                },
                                                contentDescription = null,
                                                tint = if (isRowSelected) ApusCoral else secondaryText,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(14.dp))
                                            Text(
                                                text = timeoutTitle,
                                                fontSize = 15.sp,
                                                fontWeight = if (isRowSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = primaryText,
                                                modifier = Modifier.weight(1f)
                                            )
                                            SelectionCheckIndicator(
                                                isSelected = isRowSelected,
                                                borderColor = if (isDark) Color.White.copy(alpha = 0.28f) else Color(0xFFD1D5DB)
                                            )
                                        }
                                        if (idx < AutoLockTimeout.entries.lastIndex) {
                                            HorizontalDivider(
                                                thickness = 0.6.dp,
                                                color = dividerColor,
                                                modifier = Modifier.padding(start = 50.dp, end = 16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    // Modern Disable App Lock Confirmation Dialog
    if (showDisableConfirmDialog) {
        val dlgBg = if (isDark) Color(0xFF202227) else Color.White
        val dlgBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE8EAEE)
        val cancelBg = if (isDark) Color(0xFF32343C) else Color(0xFFF1F3F6)
        val cancelText = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151)
        val dangerColor = Color(0xFFE13D3D)

        Dialog(
            onDismissRequest = { showDisableConfirmDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = dlgBg,
                border = BorderStroke(0.8.dp, dlgBorder),
                shadowElevation = if (isDark) 10.dp else 16.dp,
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
                    Box(
                        modifier = Modifier
                            .size(70.dp)
                            .clip(CircleShape)
                            .background(dangerColor.copy(alpha = if (isDark) 0.14f else 0.08f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(dangerColor.copy(alpha = if (isDark) 0.22f else 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LockOpen,
                                contentDescription = null,
                                tint = dangerColor,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = languageViewModel.getString("disable_app_lock_title"),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryText,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = languageViewModel.getString("disable_app_lock_desc"),
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = secondaryText,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            onClick = { showDisableConfirmDialog = false },
                            shape = RoundedCornerShape(100.dp),
                            color = cancelBg,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = languageViewModel.getString("btn_cancel"),
                                    color = cancelText,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                showDisableConfirmDialog = false
                                AppLockManager.clearAllLockData(context)
                                selectedType = AppLockType.NONE
                                hasPin = false
                                pinLength = 4
                                hasBioPin = false
                                hasPattern = false
                                onLockTypeChanged(AppLockType.NONE)
                                Toast.makeText(
                                    context,
                                    languageViewModel.getString("app_lock_disabled_toast"),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = RoundedCornerShape(100.dp),
                            color = dangerColor,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = languageViewModel.getString("btn_disable"),
                                    color = Color.White,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPinSetupDialog) {
        PinSetupDialog(
            languageViewModel = languageViewModel,
            targetLength = pinSetupTargetLength,
            allowLengthToggle = isBioPinSetup,
            isBioPin = isBioPinSetup,
            titlePrefix = if (isBioPinSetup) "Biometric" else null,
            onPinSetSuccess = { lengthSet ->
                if (isBioPinSetup) {
                    hasBioPin = true
                    bioPinLength = lengthSet
                    hasPin = false
                    hasPattern = false
                    val act = context as? FragmentActivity
                    if (act != null && AppLockManager.getBiometricStatus(context) == BiometricStatus.AVAILABLE) {
                        AppLockManager.setBiometricMode(context, targetBioMode)
                        selectedBioMode = targetBioMode
                        val bioTitle = when (targetBioMode) {
                            AppLockManager.BiometricMode.FINGERPRINT -> languageViewModel.getString("register_fingerprint")
                            AppLockManager.BiometricMode.FACE -> languageViewModel.getString("register_face")
                            AppLockManager.BiometricMode.BOTH -> languageViewModel.getString("register_biometrics")
                        }
                        val bioSubtitle = when (targetBioMode) {
                            AppLockManager.BiometricMode.FINGERPRINT -> "Touch fingerprint sensor to register with Apus PDF"
                            AppLockManager.BiometricMode.FACE -> "Look at camera to register Face Unlock with Apus PDF"
                            AppLockManager.BiometricMode.BOTH -> "Touch fingerprint sensor or look at camera"
                        }
                        AppLockManager.authenticateWithBiometrics(
                            activity = act,
                            title = bioTitle,
                            subtitle = bioSubtitle,
                            negativeButtonText = "Cancel",
                            onSuccess = {
                                selectedType = AppLockType.BIOMETRIC_OR_PIN
                                AppLockManager.setLockType(context, AppLockType.BIOMETRIC_OR_PIN)
                                onLockTypeChanged(AppLockType.BIOMETRIC_OR_PIN)
                                showPinSetupDialog = false
                                showAddMethodDialog = false
                                isBioPinSetup = false
                                Toast.makeText(
                                    context,
                                    languageViewModel.getString("biometric_registered_success"),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onError = { err ->
                                Toast.makeText(context, "Biometric registration failed: $err", Toast.LENGTH_SHORT).show()
                                showPinSetupDialog = false
                                isBioPinSetup = false
                            }
                        )
                    } else {
                        AppLockManager.setBiometricMode(context, targetBioMode)
                        selectedBioMode = targetBioMode
                        selectedType = AppLockType.BIOMETRIC_OR_PIN
                        AppLockManager.setLockType(context, AppLockType.BIOMETRIC_OR_PIN)
                        onLockTypeChanged(AppLockType.BIOMETRIC_OR_PIN)
                        showPinSetupDialog = false
                        showAddMethodDialog = false
                        isBioPinSetup = false
                    }
                } else {
                    hasPin = true
                    pinLength = lengthSet
                    hasPattern = false
                    hasBioPin = false
                    val finalType = if (lengthSet == 6) AppLockType.PIN_6 else AppLockType.PIN_4
                    selectedType = finalType
                    AppLockManager.setLockType(context, finalType)
                    onLockTypeChanged(finalType)
                    showPinSetupDialog = false
                    showAddMethodDialog = false
                }
            },
            onDismiss = {
                showPinSetupDialog = false
                isBioPinSetup = false
                selectedType = AppLockManager.lockTypeFlow.value
                hasPin = AppLockManager.hasPinSet(context)
                pinLength = AppLockManager.getPinLength(context)
                hasBioPin = AppLockManager.hasBioPinSet(context)
                bioPinLength = AppLockManager.getBioPinLength(context)
                hasPattern = AppLockManager.hasPatternSet(context)
            }
        )
    }

    if (showPatternSetupDialog) {
        PatternSetupDialog(
            languageViewModel = languageViewModel,
            onPatternSetSuccess = {
                hasPattern = true
                hasPin = false
                hasBioPin = false
                selectedType = AppLockType.PATTERN
                AppLockManager.setLockType(context, AppLockType.PATTERN)
                onLockTypeChanged(AppLockType.PATTERN)
                showPatternSetupDialog = false
                showAddMethodDialog = false
            },
            onDismiss = {
                showPatternSetupDialog = false
                selectedType = AppLockManager.lockTypeFlow.value
                hasPin = AppLockManager.hasPinSet(context)
                pinLength = AppLockManager.getPinLength(context)
                hasBioPin = AppLockManager.hasBioPinSet(context)
                bioPinLength = AppLockManager.getBioPinLength(context)
                hasPattern = AppLockManager.hasPatternSet(context)
            }
        )
    }

    if (showBiometricEnrollDialog) {
        AlertDialog(
            onDismissRequest = { showBiometricEnrollDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Fingerprint,
                    contentDescription = null,
                    tint = ApusCoral,
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    text = "Register Fingerprint or Face",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Text(
                    text = "Your phone supports biometric security, but no fingerprint or face has been registered in your phone Settings yet.\n\nPlease register in Settings to enable Biometric unlock.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryText,
                    textAlign = TextAlign.Center
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBiometricEnrollDialog = false
                        AppLockManager.openBiometricEnrollment(context)
                    },
                    shape = RoundedCornerShape(100.dp)
                ) {
                    Text("Open Settings", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBiometricEnrollDialog = false }) {
                    Text("Cancel")
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
    }
}

@Composable
private fun GroupedLockOptionRow(
    title: String,
    icon: ImageVector,
    accentTint: Color,
    isSelected: Boolean,
    trailingAction: String?,
    primaryText: Color,
    secondaryText: Color,
    isDark: Boolean,
    onTrailingActionClick: () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(
                    if (isSelected) accentTint else accentTint.copy(alpha = if (isDark) 0.16f else 0.10f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) Color.White else accentTint,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (trailingAction != null) {
            Surface(
                onClick = {
                    HapticManager.light()
                    onTrailingActionClick()
                },
                shape = RoundedCornerShape(100.dp),
                color = ApusCoral.copy(alpha = if (isDark) 0.16f else 0.10f),
                modifier = Modifier.padding(end = 10.dp)
            ) {
                Text(
                    text = trailingAction,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ApusCoral,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        SelectionCheckIndicator(
            isSelected = isSelected,
            borderColor = if (isDark) Color.White.copy(alpha = 0.28f) else Color(0xFFD1D5DB)
        )
    }
}

@Composable
private fun MethodSelectionRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    primaryText: Color,
    secondaryText: Color,
    isDark: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                HapticManager.light()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(iconTint.copy(alpha = if (isDark) 0.16f else 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = primaryText
            )
            Text(
                text = subtitle,
                fontSize = 12.5.sp,
                color = secondaryText
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = secondaryText.copy(alpha = 0.65f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun LockFeatureHighlightRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    primaryText: Color,
    secondaryText: Color,
    isDark: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = if (isDark) 0.16f else 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = primaryText
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = secondaryText
            )
        }
    }
}

@Composable
private fun SelectionCheckIndicator(
    isSelected: Boolean,
    borderColor: Color
) {
    Box(
        modifier = Modifier
            .size(21.dp)
            .clip(CircleShape)
            .background(if (isSelected) ApusCoral else Color.Transparent)
            .border(
                width = if (isSelected) 0.dp else 1.6.dp,
                color = if (isSelected) Color.Transparent else borderColor,
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = Color.White,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
