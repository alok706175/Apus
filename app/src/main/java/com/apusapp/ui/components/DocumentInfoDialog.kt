package com.apusapp.ui.components

import android.os.Environment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DocumentInfoDialog(
    file: File,
    onDismiss: () -> Unit,
    typeOverride: String? = null,
    modifiedTimestampMillis: Long = file.lastModified(),
    sizeBytes: Long = file.length()
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val containerColor = if (isDark) Color(0xFF28282A) else Color.White
    val titleColor = if (isDark) Color(0xFFF3F3F6) else Color(0xFF141416)
    val labelColor = if (isDark) Color(0xFF9C9DA4) else Color(0xFF8C8F96)
    val valueColor = if (isDark) Color(0xFFF1F1F4) else Color(0xFF141416)
    val buttonBgColor = if (isDark) Color(0xFF424246) else Color(0xFFF2F3F5)
    val buttonTextColor = if (isDark) Color(0xFFF3F3F6) else Color(0xFF141416)

    val displayName = remember(file.name) {
        file.name.substringBeforeLast('.', file.name).ifBlank { file.name }
    }
    val displayType = remember(file.extension, typeOverride) {
        typeOverride?.trim()?.lowercase(Locale.ROOT)?.ifBlank { null }
            ?: file.extension.lowercase(Locale.ROOT).ifBlank { "pdf" }
    }
    val displaySize = remember(sizeBytes) {
        formatDocumentInfoSize(sizeBytes)
    }
    val displayLocation = remember(file.absolutePath) {
        formatDocumentStorageLocation(file.absolutePath)
    }
    val displayModified = remember(modifiedTimestampMillis) {
        val millis = if (modifiedTimestampMillis in 1..9_999_999_999L) {
            modifiedTimestampMillis * 1000L
        } else {
            modifiedTimestampMillis
        }
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(millis))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = containerColor,
            tonalElevation = 0.dp,
            shadowElevation = if (isDark) 8.dp else 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 400.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Document information",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 19.sp,
                        letterSpacing = (-0.2).sp
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DocumentInfoInlineLine(
                        label = "Name",
                        value = displayName,
                        labelColor = labelColor,
                        valueColor = valueColor
                    )
                    DocumentInfoInlineLine(
                        label = "Type",
                        value = displayType,
                        labelColor = labelColor,
                        valueColor = valueColor
                    )
                    DocumentInfoInlineLine(
                        label = "Size",
                        value = displaySize,
                        labelColor = labelColor,
                        valueColor = valueColor
                    )
                    DocumentInfoInlineLine(
                        label = "Location",
                        value = displayLocation,
                        labelColor = labelColor,
                        valueColor = valueColor
                    )
                    DocumentInfoInlineLine(
                        label = "Modified",
                        value = displayModified,
                        labelColor = labelColor,
                        valueColor = valueColor
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                TactileCard(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(100.dp),
                    colors = CardDefaults.cardColors(containerColor = buttonBgColor),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Got it",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = buttonTextColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentInfoInlineLine(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color
) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = labelColor)) {
                append("$label: ")
            }
            withStyle(SpanStyle(color = valueColor)) {
                append(value)
            }
        },
        style = MaterialTheme.typography.bodyMedium.copy(
            fontSize = 14.5.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Normal
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

private fun formatDocumentInfoSize(bytes: Long): String {
    if (bytes <= 0L) return "0B"
    val df = DecimalFormat("#.##")
    return when {
        bytes >= 1024L * 1024L * 1024L -> "${df.format(bytes / (1024.0 * 1024.0 * 1024.0))}GB"
        bytes >= 1024L * 1024L -> "${df.format(bytes / (1024.0 * 1024.0))}MB"
        bytes >= 1024L -> "${df.format(bytes / 1024.0)}KB"
        else -> "${bytes}B"
    }
}

private fun formatDocumentStorageLocation(absolutePath: String): String {
    val extRoot = try {
        Environment.getExternalStorageDirectory().absolutePath
    } catch (_: Exception) {
        "/storage/emulated/0"
    }
    return when {
        absolutePath.startsWith(extRoot) ->
            "Phone storage" + absolutePath.removePrefix(extRoot)
        absolutePath.startsWith("/storage/emulated/0") ->
            "Phone storage" + absolutePath.removePrefix("/storage/emulated/0")
        else -> absolutePath
    }
}
