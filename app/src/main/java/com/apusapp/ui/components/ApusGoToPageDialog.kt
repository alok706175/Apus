package com.apusapp.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.theme.ApusCoralGradientStart
import com.apusapp.utils.HapticFeedbackStrength
import com.apusapp.utils.HapticManager
import kotlin.math.roundToInt

internal fun validateJumpPageInput(digitsOnly: String, totalPages: Int): String? {
    if (digitsOnly.isEmpty() || totalPages <= 0) return null
    val parsed = digitsOnly.toIntOrNull()
        ?: return "Please enter a valid page number (1 - $totalPages)"
    return if (parsed !in 1..totalPages) {
        "Please enter a page between 1 and $totalPages"
    } else null
}

internal fun computeQuickJumpPresets(totalPages: Int): List<Pair<String, Int>> {
    if (totalPages < 2) return emptyList()
    val candidates = linkedMapOf<Int, String>()
    candidates[1] = "First (1)"
    if (totalPages >= 4) {
        val mid = (1 + totalPages) / 2
        candidates[mid] = "Middle ($mid)"
    }
    candidates[totalPages] = "Last ($totalPages)"
    return candidates.entries.map { (page, label) -> label to page }
}

/**
 * Modern light/dark adaptive Go To Page dialog with stepper buttons, live page scrubber slider,
 * quick-jump chips, auto-selected numeric input, and balanced Apus Coral pill CTAs.
 */
@Composable
fun ApusGoToPageDialog(
    currentPage: Int,
    totalPages: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    val safeCurrent = currentPage.coerceIn(1, safeTotal)

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardBg = if (isDark) Color(0xFF202227) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFE8EAEE)
    val subtleControlBg = if (isDark) Color(0xFF2E3037) else Color(0xFFF3F4F6)
    val chipBg = if (isDark) Color(0xFF2A2C33) else Color(0xFFF7F8FA)
    val chipBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFE5E7EB)
    val inputFillBg = if (isDark) Color(0xFF262830) else Color(0xFFF8F9FB)
    val titleColor = if (isDark) Color(0xFFF3F4F6) else Color(0xFF111827)
    val mutedTextColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val cancelBg = if (isDark) Color(0xFF32343C) else Color(0xFFF1F3F6)
    val cancelTextColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF374151)
    val disabledCtaBg = if (isDark) Color(0xFF2F3139) else Color(0xFFE5E7EB)
    val disabledCtaContent = if (isDark) Color(0xFF6B7280) else Color(0xFF9CA3AF)

    val initialText = safeCurrent.toString()
    var pageField by remember(safeCurrent, safeTotal) {
        mutableStateOf(
            TextFieldValue(
                text = initialText,
                selection = TextRange(0, initialText.length)
            )
        )
    }

    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val digits = pageField.text
    val parsedPage = digits.toIntOrNull()
    val errorText = remember(digits, safeTotal) {
        validateJumpPageInput(digits, safeTotal)
    }
    val canJump = parsedPage != null && parsedPage in 1..safeTotal
    val presets = remember(safeTotal) { computeQuickJumpPresets(safeTotal) }

    val accentGradient = Brush.linearGradient(
        colors = listOf(ApusCoralGradientStart, ApusCoral)
    )

    fun setPageDigits(target: Int) {
        val clamped = target.coerceIn(1, safeTotal)
        val txt = clamped.toString()
        pageField = TextFieldValue(text = txt, selection = TextRange(txt.length))
    }

    fun submitPage(target: Int?) {
        if (target == null || target !in 1..safeTotal) return
        HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onJump(target)
        onDismiss()
    }

    Dialog(
        onDismissRequest = {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            onDismiss()
        },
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
                .widthIn(max = 420.dp)
                .wrapContentHeight()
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
                // Modern Header with Coral Badge & Close Button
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
                                imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Go To Page",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = titleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Currently on page $safeCurrent of $safeTotal",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = mutedTextColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            onDismiss()
                        },
                        shape = CircleShape,
                        color = subtleControlBg,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close",
                                tint = mutedTextColor,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.7.dp, color = cardBorder)
                Spacer(modifier = Modifier.height(14.dp))

                // Page Stepper & Numeric Input Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val activeNum = parsedPage?.coerceIn(1, safeTotal) ?: safeCurrent
                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            setPageDigits(activeNum - 1)
                        },
                        enabled = activeNum > 1,
                        shape = RoundedCornerShape(14.dp),
                        color = subtleControlBg,
                        border = BorderStroke(0.75.dp, chipBorder),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Remove,
                                contentDescription = "Previous page number",
                                tint = if (activeNum > 1) titleColor else disabledCtaContent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = pageField,
                        onValueChange = { updated ->
                            val clean = updated.text.filter { it.isDigit() }
                            val newSel = TextRange(clean.length.coerceAtMost(updated.selection.end.coerceAtLeast(0)))
                            pageField = updated.copy(text = clean, selection = newSel)
                        },
                        label = { Text("Page Number") },
                        placeholder = { Text("1 - $safeTotal") },
                        singleLine = true,
                        isError = errorText != null,
                        textStyle = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = titleColor
                        ),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = inputFillBg,
                            unfocusedContainerColor = inputFillBg,
                            errorContainerColor = inputFillBg,
                            focusedBorderColor = ApusCoral,
                            unfocusedBorderColor = chipBorder,
                            focusedLabelColor = ApusCoral,
                            cursorColor = ApusCoral
                        ),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = { submitPage(parsedPage) }
                        ),
                        trailingIcon = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                if (digits.isNotEmpty()) {
                                    IconButton(
                                        onClick = { pageField = TextFieldValue("") },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Clear page number",
                                            tint = mutedTextColor,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                                Surface(
                                    color = subtleControlBg,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.padding(start = 2.dp)
                                ) {
                                    Text(
                                        text = "/ $safeTotal",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = mutedTextColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                    )

                    LaunchedEffect(safeTotal) {
                        kotlinx.coroutines.delay(90)
                        runCatching { focusRequester.requestFocus() }
                    }

                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            setPageDigits(activeNum + 1)
                        },
                        enabled = activeNum < safeTotal,
                        shape = RoundedCornerShape(14.dp),
                        color = subtleControlBg,
                        border = BorderStroke(0.75.dp, chipBorder),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Next page number",
                                tint = if (activeNum < safeTotal) titleColor else disabledCtaContent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                if (errorText != null) {
                    Text(
                        text = errorText,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
                    )
                }

                // Live Page Range Slider (shown when document has multiple pages)
                if (safeTotal > 1) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val sliderPos = (parsedPage?.coerceIn(1, safeTotal) ?: safeCurrent).toFloat()
                    Slider(
                        value = sliderPos,
                        onValueChange = { v ->
                            setPageDigits(v.roundToInt())
                        },
                        valueRange = 1f..safeTotal.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = ApusCoral,
                            activeTrackColor = ApusCoral,
                            inactiveTrackColor = subtleControlBg
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Quick-Jump Presets Row
                if (presets.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        presets.forEach { (label, targetNum) ->
                            val isSelected = parsedPage == targetNum
                            Surface(
                                onClick = {
                                    HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                                    setPageDigits(targetNum)
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) ApusCoral.copy(alpha = 0.14f) else chipBg,
                                border = BorderStroke(
                                    width = if (isSelected) 1.dp else 0.75.dp,
                                    color = if (isSelected) ApusCoral else chipBorder
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) ApusCoral else titleColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Balanced Pill Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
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
                        onClick = { submitPage(parsedPage) },
                        enabled = canJump,
                        shape = RoundedCornerShape(100.dp),
                        color = if (canJump) Color.Transparent else disabledCtaBg,
                        shadowElevation = if (canJump) 4.dp else 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .then(
                                if (canJump) {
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
                            Text(
                                text = "Go to Page",
                                color = if (canJump) Color.White else disabledCtaContent,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = if (canJump) Color.White else disabledCtaContent,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
