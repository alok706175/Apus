package com.apusapp.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.ppt.*

/**
 * Interactive Preview & Editor Dialog for scanned or converted PowerPoint presentations
 * before saving as .pptx. Lets the user review/edit OCR slide text, delete slides, and pick 16:9 vs 4:3.
 */
@Composable
fun PptScanPreviewDialog(
    initialPresentation: PptPresentationModel,
    onDismiss: () -> Unit,
    onConfirmExport: (PptPresentationModel) -> Unit
) {
    var model by remember(initialPresentation) { mutableStateOf(initialPresentation) }
    var activeIdx by remember { mutableIntStateOf(0) }
    val slide = model.slides.getOrNull(activeIdx) ?: model.slides.first()

    var slideTextDraft by remember(activeIdx, slide.id) {
        mutableStateOf(slide.extractAllText())
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.86f),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Preview & Edit Slides", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            "Review OCR text boxes & slide aspect ratio before saving .pptx",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                // Aspect Ratio Selector (16:9 vs 4:3)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val is169 = model.slideWidthPt > 800f
                    FilterChip(
                        selected = is169,
                        onClick = { model = model.copy(slideWidthPt = 960f, slideHeightPt = 540f) },
                        label = { Text("Widescreen 16:9", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = !is169,
                        onClick = { model = model.copy(slideWidthPt = 720f, slideHeightPt = 540f) },
                        label = { Text("Standard 4:3", fontSize = 12.sp) }
                    )
                }

                // Slide Tabs
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(model.slides) { idx, _ ->
                        FilterChip(
                            selected = idx == activeIdx,
                            onClick = { activeIdx = idx },
                            label = { Text("Slide ${idx + 1}", fontSize = 12.sp) }
                        )
                    }
                }

                // Editable Text Content for Active Slide
                OutlinedTextField(
                    value = slideTextDraft,
                    onValueChange = { newText ->
                        slideTextDraft = newText
                        val lines = newText.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                        val updatedElements = if (lines.isEmpty()) {
                            emptyList()
                        } else {
                            val titleBox = PptSlideElement.TextBox(
                                normLeft = 0.07f, normTop = 0.08f, normRight = 0.93f, normBottom = 0.24f,
                                paragraphs = listOf(PptParagraph(runs = listOf(PptTextRun(lines.first(), isBold = true, fontSizeSp = 22f))))
                            )
                            val rest = if (lines.size > 1) {
                                listOf(
                                    PptSlideElement.TextBox(
                                        normLeft = 0.07f, normTop = 0.26f, normRight = 0.93f, normBottom = 0.90f,
                                        paragraphs = lines.drop(1).map { PptParagraph(runs = listOf(PptTextRun(it, fontSizeSp = 15f)), isBullet = true) }
                                    )
                                )
                            } else emptyList()
                            listOf(titleBox) + rest
                        }
                        val updatedSlides = model.slides.toMutableList()
                        updatedSlides[activeIdx] = slide.copy(elements = updatedElements)
                        model = model.copy(slides = updatedSlides)
                    },
                    label = { Text("Slide ${activeIdx + 1} Content (Line 1 = Heading)") },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (model.slides.size > 1) {
                        OutlinedButton(
                            onClick = {
                                val updated = model.slides.toMutableList().apply { removeAt(activeIdx) }
                                model = model.copy(slides = updated)
                                activeIdx = activeIdx.coerceAtMost(updated.lastIndex)
                            }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Remove Slide")
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    Button(onClick = { onConfirmExport(model) }) {
                        Text("Export PPTX")
                    }
                }
            }
        }
    }
}
