package com.apusapp.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Patterns
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ui.viewmodel.LanguageViewModel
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

    fun hideKeyboardAndClearFocus() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Exception) {}
    }

    // Ensure keyboard is closed when dialog is dismissed/disposed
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

    Dialog(
        onDismissRequest = { handleDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        // Intercept Back button: if keyboard/field is active, hide keyboard first; otherwise dismiss dialog
        BackHandler {
            if (isAnyFocused) {
                hideKeyboardAndClearFocus()
            } else {
                handleDismiss()
            }
        }
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight()
                .padding(vertical = 16.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                },
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Mail,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = languageViewModel.getString("settings_contact_dev"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "We'd love to hear your thoughts",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = { handleDismiss() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(14.dp))

                // Scrollable Form Fields
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Topic Dropdown Selector & Optional Custom Topic Field
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ExposedDropdownMenuBox(
                            expanded = topicDropdownExpanded,
                            onExpandedChange = {
                                HapticManager.light()
                                keyboardController?.hide()
                                topicDropdownExpanded = !topicDropdownExpanded
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = selectedTopic.label,
                                onValueChange = {},
                                readOnly = true,
                                singleLine = true,
                                label = { Text("Select Topic") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = selectedTopic.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = topicDropdownExpanded)
                                },
                                colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )

                            ExposedDropdownMenu(
                                expanded = topicDropdownExpanded,
                                onDismissRequest = { topicDropdownExpanded = false },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                            ) {
                                FeedbackTopic.values().forEach { topic ->
                                    val isSelected = selectedTopic == topic
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = topic.label,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = topic.icon,
                                                contentDescription = null,
                                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        },
                                        trailingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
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

                        AnimatedVisibility(
                            visible = selectedTopic == FeedbackTopic.OTHER,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Spacer(modifier = Modifier.height(14.dp))
                                OutlinedTextField(
                                    value = customTopic,
                                    onValueChange = {
                                        customTopic = it
                                        if (customTopicError && it.trim().isNotBlank()) {
                                            customTopicError = false
                                        }
                                    },
                                    label = { Text("Your Topic") },
                                    placeholder = { Text("Write about your topic...") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = null,
                                            tint = if (customTopicError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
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
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { isCustomTopicFocused = it.isFocused }
                                )
                            }
                        }
                    }

                    // 2. Your Name Field (Compulsory without *)
                    OutlinedTextField(
                        value = userName,
                        onValueChange = {
                            userName = it
                            if (nameError && it.trim().isNotBlank()) {
                                nameError = false
                            }
                        },
                        label = { Text("Your Name") },
                        placeholder = { Text("Enter your full name") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = null,
                                tint = if (nameError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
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
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isNameFocused = it.isFocused }
                    )

                    // 3. Your Email ID Field (Compulsory without *)
                    OutlinedTextField(
                        value = userEmail,
                        onValueChange = {
                            userEmail = it
                            if (emailError != null && it.trim().isNotBlank()) {
                                emailError = null
                            }
                        },
                        label = { Text("Your Email ID") },
                        placeholder = { Text("example@gmail.com") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Email,
                                contentDescription = null,
                                tint = if (emailError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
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
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isEmailFocused = it.isFocused }
                    )

                    // 4. Message Body (Compulsory without *)
                    OutlinedTextField(
                        value = userMessage,
                        onValueChange = {
                            userMessage = it
                            if (messageError && it.trim().isNotBlank()) {
                                messageError = false
                            }
                        },
                        label = { Text("Message") },
                        placeholder = { Text("Write your suggestions, feature request, or feedback here...") },
                        isError = messageError,
                        supportingText = if (messageError) {
                            { Text("This is compulsory", color = MaterialTheme.colorScheme.error) }
                        } else null,
                        minLines = 4,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isMessageFocused = it.isFocused }
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Action Button
                Button(
                    onClick = {
                        if (!validate()) {
                            HapticManager.error()
                            if (customTopicError) {
                                Toast.makeText(context, "Topic: This is compulsory", Toast.LENGTH_SHORT).show()
                            } else if (nameError) {
                                Toast.makeText(context, "Name: This is compulsory", Toast.LENGTH_SHORT).show()
                            } else if (emailError != null) {
                                Toast.makeText(context, if (emailError == "This is compulsory") "Email ID: This is compulsory" else emailError!!, Toast.LENGTH_SHORT).show()
                            } else if (messageError) {
                                Toast.makeText(context, "Message: This is compulsory", Toast.LENGTH_SHORT).show()
                            }
                            return@Button
                        }

                        HapticManager.performHaptic()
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
                            append("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n")
                            append("OS: Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n")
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
                        } catch (e: Exception) {
                            Toast.makeText(context, "No email app found", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Send Message", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
