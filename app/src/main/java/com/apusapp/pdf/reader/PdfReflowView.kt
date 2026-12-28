package com.apusapp.pdf.reader

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.apusapp.pdf.parser.LayoutBlockType
import com.apusapp.pdf.parser.PdfLayoutBlock
import com.apusapp.ui.theme.ApusCoral

/**
 * Clean distraction-free Text Reflow reading mode for small screens and wide-margin PDFs.
 */
@Composable
fun PdfReflowReaderView(
    docSession: PdfBoxDocSession?,
    pageCount: Int,
    currentPageIndex: Int,
    searchQuery: String,
    caseSensitive: Boolean,
    wholeWord: Boolean,
    onPageChanged: (Int) -> Unit,
    onExitReflow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val bgColor = if (isDark) Color(0xFF141518) else Color(0xFFFAF9F6)
    val cardColor = if (isDark) Color(0xFF1E2025) else Color.White
    val textColor = if (isDark) Color(0xFFE5E7EB) else Color(0xFF1F2329)
    val mutedText = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)

    var fontScaleSp by remember { mutableFloatStateOf(16f) }
    val pageBlocksMap = remember(docSession?.docKey) { mutableStateMapOf<Int, List<PdfLayoutBlock>>() }
    var activePage by remember(currentPageIndex) { mutableStateOf(currentPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))) }
    var isLoadingPage by remember { mutableStateOf(false) }

    LaunchedEffect(docSession, activePage, pageCount) {
        if (docSession == null || activePage !in 0 until pageCount) return@LaunchedEffect
        if (!pageBlocksMap.containsKey(activePage)) {
            isLoadingPage = true
            pageBlocksMap[activePage] = docSession.getReflowBlocks(activePage)
            isLoadingPage = false
        }
        onPageChanged(activePage)
    }

    val blocks = pageBlocksMap[activePage].orEmpty()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = 64.dp, bottom = 74.dp)
        ) {
            // Compact typography control bar
            Surface(
                color = cardColor,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(0.8.dp, if (isDark) Color(0xFF2D3038) else Color(0xFFE5E7EB)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.TextFields, contentDescription = null, tint = ApusCoral, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Reflow • Page ${activePage + 1} / ${pageCount.coerceAtLeast(1)}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = textColor
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(
                            onClick = { fontScaleSp = (fontScaleSp - 1.5f).coerceAtLeast(12f) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Outlined.Remove, contentDescription = "Decrease font size", tint = textColor, modifier = Modifier.size(16.dp))
                        }
                        Text("${fontScaleSp.toInt()}sp", fontSize = 12.sp, color = mutedText)
                        IconButton(
                            onClick = { fontScaleSp = (fontScaleSp + 1.5f).coerceAtMost(28f) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "Increase font size", tint = textColor, modifier = Modifier.size(16.dp))
                        }
                        TextButton(
                            onClick = onExitReflow,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Original", fontSize = 12.5.sp, color = ApusCoral, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (isLoadingPage && blocks.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ApusCoral)
                }
            } else {
                SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (blocks.isEmpty()) {
                            item {
                                Text(
                                    text = "No reflowable text found on Page ${activePage + 1}. Scanned or image-only pages can be viewed in Original layout.",
                                    color = mutedText,
                                    fontSize = fontScaleSp.sp,
                                    lineHeight = (fontScaleSp * 1.45f).sp
                                )
                            }
                        } else {
                            itemsIndexed(blocks) { _, block ->
                                val annotated = remember(block.text, searchQuery, caseSensitive, wholeWord) {
                                    buildHighlightedReflowText(block.text, searchQuery, caseSensitive, wholeWord)
                                }
                                when (block.type) {
                                    LayoutBlockType.HEADING -> {
                                        Text(
                                            text = annotated,
                                            fontSize = (fontScaleSp * 1.24f).sp,
                                            fontWeight = FontWeight.Bold,
                                            color = textColor,
                                            lineHeight = (fontScaleSp * 1.45f).sp
                                        )
                                    }
                                    LayoutBlockType.HEADER_OR_FOOTER -> {
                                        Text(
                                            text = annotated,
                                            fontSize = (fontScaleSp * 0.82f).sp,
                                            color = mutedText,
                                            lineHeight = (fontScaleSp * 1.15f).sp
                                        )
                                    }
                                    LayoutBlockType.TABLE_ROW -> {
                                        Surface(
                                            color = cardColor,
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = annotated,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = (fontScaleSp * 0.88f).sp,
                                                color = textColor,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }
                                    LayoutBlockType.LIST_ITEM -> {
                                        Text(
                                            text = annotated,
                                            fontSize = fontScaleSp.sp,
                                            color = textColor,
                                            lineHeight = (fontScaleSp * 1.48f).sp,
                                            modifier = Modifier.padding(start = 10.dp)
                                        )
                                    }
                                    LayoutBlockType.PARAGRAPH -> {
                                        Text(
                                            text = annotated,
                                            fontSize = fontScaleSp.sp,
                                            color = textColor,
                                            lineHeight = (fontScaleSp * 1.52f).sp
                                        )
                                    }
                                }
                            }
                        }

                        if (pageCount > 1) {
                            item {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    OutlinedButton(
                                        onClick = { if (activePage > 0) activePage-- },
                                        enabled = activePage > 0,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Previous Page")
                                    }
                                    Button(
                                        onClick = { if (activePage < pageCount - 1) activePage++ },
                                        enabled = activePage < pageCount - 1,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Next Page")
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

private fun buildHighlightedReflowText(
    text: String,
    query: String,
    caseSensitive: Boolean,
    wholeWord: Boolean,
): AnnotatedString {
    val q = query.trim()
    if (q.length < 2) return AnnotatedString(text)
    val ranges = PdfReaderMath.findTextRanges(text, q, caseSensitive, wholeWord)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var cursor = 0
        for (r in ranges) {
            if (r.first > cursor) append(text.substring(cursor, r.first))
            withStyle(SpanStyle(background = Color(0xFFFFD54F), color = Color.Black, fontWeight = FontWeight.SemiBold)) {
                append(text.substring(r.first, r.last + 1))
            }
            cursor = r.last + 1
        }
        if (cursor < text.length) append(text.substring(cursor))
    }
}

@Composable
fun PdfUnsavedChangesDialog(
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = ApusCoral,
                modifier = Modifier.size(28.dp)
            )
        },
        title = { Text("Unsaved Annotations", fontWeight = FontWeight.Bold) },
        text = {
            Text("You have unsaved drawings, notes, signatures, or form edits in this PDF. Save them before closing?")
        },
        confirmButton = {
            Button(onClick = onSave, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = onDiscard,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Discard")
                }
                TextButton(onClick = onCancel) {
                    Text("Cancel")
                }
            }
        },
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
fun PdfExternalLinkConfirmDialog(
    url: String,
    context: Context,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(Icons.Outlined.Link, contentDescription = null, tint = ApusCoral, modifier = Modifier.size(26.dp))
        },
        title = { Text("Open External Link?", fontWeight = FontWeight.Bold) },
        text = {
            Text(
                text = url,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    runCatching {
                        val safeUri = if (url.contains("://") || url.startsWith("mailto:", true) || url.startsWith("tel:", true)) {
                            url.toUri()
                        } else {
                            "https://$url".toUri()
                        }
                        context.startActivity(Intent(Intent.ACTION_VIEW, safeUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.onFailure {
                        Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
                    }
                },
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Open")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
fun PdfFormFieldEditDialog(
    field: PdfFormFieldBox,
    currentValue: String,
    onSaveValue: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draftText by remember(field.fieldName, currentValue) { mutableStateOf(currentValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(Icons.Outlined.CheckBox, contentDescription = null, tint = ApusCoral, modifier = Modifier.size(26.dp))
        },
        title = {
            Text(
                text = field.label.ifBlank { "Fill Form Field" },
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (field.type == PdfFormFieldType.CHOICE && field.options.isNotEmpty()) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        field.options.forEach { opt ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSaveValue(opt)
                                        onDismiss()
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = draftText == opt,
                                    onClick = {
                                        onSaveValue(opt)
                                        onDismiss()
                                    }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = opt, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        label = { Text("Field Value") },
                        singleLine = !field.isMultiline,
                        minLines = if (field.isMultiline) 3 else 1,
                        maxLines = if (field.isMultiline) 6 else 1,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            if (field.type != PdfFormFieldType.CHOICE || field.options.isEmpty()) {
                Button(
                    onClick = {
                        onSaveValue(draftText)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Apply")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(20.dp)
    )
}
