package com.apusapp.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Patterns
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ui.theme.ApusCoral
import com.apusapp.ui.theme.ApusCoralGradientStart
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.HapticFeedbackStrength
import com.apusapp.utils.HapticManager

enum class FeedbackTopic(val label: String, val icon: ImageVector, val subjectPrefix: String) {
    FEATURE("Feature Request", Icons.Outlined.Lightbulb, "Feature Request"),
    FEEDBACK("General Feedback", Icons.Outlined.ChatBubbleOutline, "Feedback"),
    QUESTION("Question / Help", Icons.AutoMirrored.Outlined.HelpOutline, "Question"),
    OTHER("Other", Icons.Outlined.MoreHoriz, "Inquiry")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactDeveloperDialog(
    versionName: String,
    languageViewModel: LanguageViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val recipientEmail = "deepaksinghrajput8747@gmail.com"

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val cardBgColor = if (isDark) Color(0xFF161820) else Color.White
    val cardBorderColor = if (isDark) Color(0xFF282B36) else Color(0xFFE6EAF0)
    val fieldBgColor = if (isDark) Color(0xFF1E212B) else Color(0xFFF6F7FA)
    val subtleControlBg = if (isDark) Color(0xFF232632) else Color(0xFFF1F4F8)
    val accentGradient = remember {
        Brush.linearGradient(listOf(ApusCoralGradientStart, Color(0xFFE11D48)))
    }
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.88f).dp

    var selectedTopic by remember { mutableStateOf(FeedbackTopic.FEATURE) }
    var topicDropdownExpanded by remember { mutableStateOf(false) }
    var customTopic by remember { mutableStateOf("") }
    var userName by remember { mutableStateOf("") }
    var userEmail by remember { mutableStateOf("") }
    var userMessage by remember { mutableStateOf("") }

    var isCustomTopicFocused by remember { mutableStateOf(false) }
    var isNameFocused by remember { mutableStateOf(false) }
    var isEmailFocused by remember { mutableStateOf(false) }
    var isMessageFocused by remember { mutableStateOf(false) }
    val isAnyFocused = isCustomTopicFocused || isNameFocused || isEmailFocused || isMessageFocused

    var customTopicError by remember { mutableStateOf(false) }
    var nameError by remember { mutableStateOf(false) }
    var emailError by remember { mutableStateOf<String?>(null) }
    var messageError by remember { mutableStateOf(false) }

    val dropdownChevronRotation by animateFloatAsState(
        targetValue = if (topicDropdownExpanded) 180f else 0f,
        label = "TopicDropdownArrow"
    )

    fun hideKeyboardAndClearFocus() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Exception) {}
    }

    DisposableEffect(Unit) {
        onDispose {
            hideKeyboardAndClearFocus()
        }
    }

    fun handleDismiss() {
        hideKeyboardAndClearFocus()
        onDismiss()
    }

    fun validate(): Boolean {
        var isValid = true

        if (selectedTopic == FeedbackTopic.OTHER && customTopic.trim().isBlank()) {
            customTopicError = true
            isValid = false
        } else {
            customTopicError = false
        }

        if (userName.trim().isBlank()) {
            nameError = true
            isValid = false
        } else {
            nameError = false
        }

        val trimmedEmail = userEmail.trim()
        if (trimmedEmail.isBlank()) {
            emailError = "This is compulsory"
            isValid = false
        } else if (!Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            emailError = "Please enter a valid email address"
            isValid = false
        } else {
            emailError = null
        }

        if (userMessage.trim().isBlank()) {
            messageError = true
            isValid = false
        } else {
            messageError = false
        }

        return isValid
    }

    fun submitFeedback() {
        if (!validate()) {
            HapticManager.error()
            if (customTopicError) {
                Toast.makeText(context, "Topic: This is compulsory", Toast.LENGTH_SHORT).show()
            } else if (nameError) {
                Toast.makeText(context, "Name: This is compulsory", Toast.LENGTH_SHORT).show()
            } else if (emailError != null) {
                Toast.makeText(
                    context,
                    if (emailError == "This is compulsory") "Email ID: This is compulsory" else emailError!!,
                    Toast.LENGTH_SHORT
                ).show()
            } else if (messageError) {
                Toast.makeText(context, "Message: This is compulsory", Toast.LENGTH_SHORT).show()
            }
            return
        }

        HapticManager.light()
        hideKeyboardAndClearFocus()

        val trimmedCustomTopic = customTopic.trim()
        val topicForSubject = if (selectedTopic == FeedbackTopic.OTHER && trimmedCustomTopic.isNotBlank()) {
            trimmedCustomTopic
        } else {
            selectedTopic.label
        }
        val subject = "[Apus] ${selectedTopic.subjectPrefix}: $topicForSubject (v$versionName)"
        val emailBody = buildString {
            append("Name: ${userName.trim()}\n")
            append("Email: ${userEmail.trim()}\n")
            if (selectedTopic == FeedbackTopic.OTHER && trimmedCustomTopic.isNotBlank()) {
                append("Topic: Other - $trimmedCustomTopic\n\n")
            } else {
                append("Topic: ${selectedTopic.label}\n\n")
            }
            append("Message:\n")
            append(userMessage.trim())
            append("\n\n------------------------------\n")
            append("App Version: Apus v$versionName\n")
            append("Device: ${Build.MANUFACTURER} ${Build.MODEL}\n")
            append("OS: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("------------------------------")
        }

        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(recipientEmail))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, emailBody)
        }

        try {
            context.startActivity(Intent.createChooser(intent, "Send Feedback"))
            handleDismiss()
        } catch (_: Exception) {
            Toast.makeText(context, "No email app found", Toast.LENGTH_SHORT).show()
        }
    }

    Dialog(
        onDismissRequest = { handleDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        BackHandler {
            if (topicDropdownExpanded) {
                topicDropdownExpanded = false
            } else if (isAnyFocused) {
                hideKeyboardAndClearFocus()
            } else {
                handleDismiss()
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .widthIn(max = 520.dp)
                .wrapContentHeight()
                .heightIn(max = maxDialogHeight)
                .imePadding()
                .padding(vertical = 12.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    hideKeyboardAndClearFocus()
                },
            shape = RoundedCornerShape(28.dp),
            color = cardBgColor,
            border = BorderStroke(0.85.dp, cardBorderColor),
            shadowElevation = 16.dp,
            tonalElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                // Header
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
                                imageVector = Icons.Outlined.Mail,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = languageViewModel.getString("settings_contact_dev"),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "We'd love to hear your thoughts",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        onClick = {
                            HapticManager.performHaptic(strength = HapticFeedbackStrength.LIGHT)
                            handleDismiss()
                        },
                        shape = CircleShape,
                        color = subtleControlBg,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(
                    thickness = 0.7.dp,
                    color = cardBorderColor
                )
                Spacer(modifier = Modifier.height(14.dp))

                // Scrollable Form Fields
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Topic Dropdown Selector & Conditional Custom Topic Field
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Select Topic",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        ExposedDropdownMenuBox(
                            expanded = topicDropdownExpanded,
                            onExpandedChange = {
                                HapticManager.light()
                                hideKeyboardAndClearFocus()
                                topicDropdownExpanded = !topicDropdownExpanded
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = selectedTopic.label,
                                onValueChange = {},
                                readOnly = true,
                                singleLine = true,
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(ApusCoral.copy(alpha = if (isDark) 0.16f else 0.10f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = selectedTopic.icon,
                                            contentDescription = null,
                                            tint = ApusCoral,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.KeyboardArrowDown,
                                        contentDescription = "Choose topic",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .rotate(dropdownChevronRotation)
                                    )
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = if (isDark) Color(0xFF1D202A) else Color.White,
                                    unfocusedContainerColor = fieldBgColor,
                                    focusedBorderColor = ApusCoral,
                                    unfocusedBorderColor = if (topicDropdownExpanded) ApusCoral else cardBorderColor,
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )

                            MaterialTheme(
                                shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(16.dp))
                            ) {
                                ExposedDropdownMenu(
                                    expanded = topicDropdownExpanded,
                                    onDismissRequest = { topicDropdownExpanded = false },
                                    modifier = Modifier
                                        .background(cardBgColor)
                                ) {
                                    FeedbackTopic.entries.forEach { topic ->
                                        val isSelected = selectedTopic == topic
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = topic.label,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) ApusCoral else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = topic.icon,
                                                    contentDescription = null,
                                                    tint = if (isSelected) ApusCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            },
                                            trailingIcon = if (isSelected) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Filled.Check,
                                                        contentDescription = null,
                                                        tint = ApusCoral,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            } else null,
                                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                                            onClick = {
                                                HapticManager.light()
                                                selectedTopic = topic
                                                topicDropdownExpanded = false
                                                if (topic != FeedbackTopic.OTHER) {
                                                    customTopicError = false
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = selectedTopic == FeedbackTopic.OTHER,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Your Topic",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                OutlinedTextField(
                                    value = customTopic,
                                    onValueChange = {
                                        customTopic = it
                                        if (customTopicError && it.trim().isNotBlank()) {
                                            customTopicError = false
                                        }
                                    },
                                    placeholder = {
                                        Text(
                                            text = "Write about your topic...",
                                            fontSize = 13.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = null,
                                            tint = if (customTopicError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    },
                                    isError = customTopicError,
                                    supportingText = if (customTopicError) {
                                        { Text("This is compulsory", color = MaterialTheme.colorScheme.error) }
                                    } else null,
                                    maxLines = 3,
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Sentences,
                                        keyboardType = KeyboardType.Text,
                                        imeAction = ImeAction.Next
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = if (isDark) Color(0xFF1D202A) else Color.White,
                                        unfocusedContainerColor = fieldBgColor,
                                        errorContainerColor = fieldBgColor,
                                        focusedBorderColor = ApusCoral,
                                        unfocusedBorderColor = cardBorderColor,
                                        cursorColor = ApusCoral
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { isCustomTopicFocused = it.isFocused }
                                )
                            }
                        }
                    }

                    // 2. Your Name
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Your Name",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OutlinedTextField(
                            value = userName,
                            onValueChange = {
                                userName = it
                                if (nameError && it.trim().isNotBlank()) {
                                    nameError = false
                                }
                            },
                            placeholder = {
                                Text(
                                    text = "Enter your full name",
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Person,
                                    contentDescription = null,
                                    tint = if (nameError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            },
                            isError = nameError,
                            supportingText = if (nameError) {
                                { Text("This is compulsory", color = MaterialTheme.colorScheme.error) }
                            } else null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Next
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = if (isDark) Color(0xFF1D202A) else Color.White,
                                unfocusedContainerColor = fieldBgColor,
                                errorContainerColor = fieldBgColor,
                                focusedBorderColor = ApusCoral,
                                unfocusedBorderColor = cardBorderColor,
                                cursorColor = ApusCoral
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isNameFocused = it.isFocused }
                        )
                    }

                    // 3. Your Email ID
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Your Email ID",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OutlinedTextField(
                            value = userEmail,
                            onValueChange = {
                                userEmail = it
                                if (emailError != null && it.trim().isNotBlank()) {
                                    emailError = null
                                }
                            },
                            placeholder = {
                                Text(
                                    text = "example@gmail.com",
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Email,
                                    contentDescription = null,
                                    tint = if (emailError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            },
                            isError = emailError != null,
                            supportingText = if (emailError != null) {
                                { Text(emailError!!, color = MaterialTheme.colorScheme.error) }
                            } else null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = if (isDark) Color(0xFF1D202A) else Color.White,
                                unfocusedContainerColor = fieldBgColor,
                                errorContainerColor = fieldBgColor,
                                focusedBorderColor = ApusCoral,
                                unfocusedBorderColor = cardBorderColor,
                                cursorColor = ApusCoral
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isEmailFocused = it.isFocused }
                        )
                    }

                    // 4. Message
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Message",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OutlinedTextField(
                            value = userMessage,
                            onValueChange = {
                                userMessage = it
                                if (messageError && it.trim().isNotBlank()) {
                                    messageError = false
                                }
                            },
                            placeholder = {
                                Text(
                                    text = "Write your suggestions, feature request, or feedback here...",
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            },
                            isError = messageError,
                            supportingText = if (messageError) {
                                { Text("This is compulsory", color = MaterialTheme.colorScheme.error) }
                            } else null,
                            minLines = 3,
                            maxLines = 5,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = if (isDark) Color(0xFF1D202A) else Color.White,
                                unfocusedContainerColor = fieldBgColor,
                                errorContainerColor = fieldBgColor,
                                focusedBorderColor = ApusCoral,
                                unfocusedBorderColor = cardBorderColor,
                                cursorColor = ApusCoral
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isMessageFocused = it.isFocused }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Gradient Send CTA Button
                Surface(
                    onClick = { submitFeedback() },
                    shape = RoundedCornerShape(15.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .shadow(
                            elevation = 8.dp,
                            shape = RoundedCornerShape(15.dp),
                            spotColor = ApusCoral.copy(alpha = 0.45f)
                        )
                        .clip(RoundedCornerShape(15.dp))
                        .background(accentGradient)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Send Message",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }
        }
    }
}
