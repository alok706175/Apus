package com.apusapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apusapp.excel.*

/**
 * Interactive OCR Table Preview & Correction Dialog.
 * Lets the user review reconstructed rows/columns, edit any cell, add/remove rows,
 * switch sheets, and confirm before exporting to .xlsx.
 */
@Composable
fun ExcelOcrPreviewDialog(
    initialWorkbook: ExcelWorkbookModel,
    onDismiss: () -> Unit,
    onConfirmExport: (ExcelWorkbookModel) -> Unit
) {
    var workbook by remember(initialWorkbook) { mutableStateOf(initialWorkbook) }
    var activeSheetIdx by remember { mutableIntStateOf(0) }
    var editingCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var cellDraft by remember { mutableStateOf("") }

    val sheet = workbook.sheets.getOrNull(activeSheetIdx) ?: workbook.sheets.first()

    fun updateSheet(transform: (ExcelSheetModel) -> ExcelSheetModel) {
        val updated = workbook.sheets.toMutableList().apply { set(activeSheetIdx, transform(sheet)) }
        workbook = workbook.copy(sheets = updated)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Review & Edit OCR Table", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            "Tap any cell to correct OCR text before exporting .xlsx",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel")
                    }
                }

                if (workbook.sheets.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        workbook.sheets.forEachIndexed { idx, s ->
                            FilterChip(
                                selected = idx == activeSheetIdx,
                                onClick = { activeSheetIdx = idx; editingCell = null },
                                label = { Text(s.name, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                // Inline cell editor when a cell is tapped
                if (editingCell != null) {
                    val (er, ec) = editingCell!!
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(formatCellAddress(er, ec), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            OutlinedTextField(
                                value = cellDraft,
                                onValueChange = { cellDraft = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    updateSheet { sh ->
                                        val map = sh.cells.toMutableMap()
                                        val key = cellKey(er, ec)
                                        val prev = map[key]
                                        map[key] = ExcelCell(
                                            row = er,
                                            col = ec,
                                            displayValue = cellDraft,
                                            rawValue = cellDraft,
                                            style = prev?.style ?: ExcelCellStyle(isBold = er == 0)
                                        )
                                        sh.copy(cells = map)
                                    }
                                    editingCell = null
                                }
                            ) {
                                Icon(Icons.Default.Check, contentDescription = "Apply", tint = Color(0xFF15803D))
                            }
                        }
                    }
                }

                // Editable Grid Preview
                val hScroll = rememberScrollState()
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(8.dp))
                ) {
                    items(sheet.rowCount) { rIdx ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .width(34.dp)
                                    .height(38.dp)
                                    .background(Color(0xFFF1F5F9))
                                    .border(0.5.dp, Color(0xFFCBD5E1)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${rIdx + 1}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Row(modifier = Modifier.horizontalScroll(hScroll)) {
                                for (cIdx in 0 until sheet.colCount.coerceAtLeast(1)) {
                                    val cell = sheet.getCell(rIdx, cIdx)
                                    val isSel = editingCell == (rIdx to cIdx)
                                    Box(
                                        modifier = Modifier
                                            .width(120.dp)
                                            .height(38.dp)
                                            .background(if (rIdx == 0) Color(0xFFEFF6FF) else Color.White)
                                            .border(
                                                if (isSel) 2.dp else 0.5.dp,
                                                if (isSel) Color(0xFF15803D) else Color(0xFFCBD5E1)
                                            )
                                            .clickable {
                                                editingCell = rIdx to cIdx
                                                cellDraft = cell?.displayValue.orEmpty()
                                            }
                                            .padding(horizontal = 6.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = cell?.displayValue.orEmpty(),
                                            fontSize = 12.sp,
                                            fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                            color = Color(0xFF111827),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Row/Col controls & Export
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { updateSheet { it.copy(rowCount = it.rowCount + 1) } },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Row", fontSize = 12.sp)
                        }
                        if (sheet.rowCount > 1) {
                            OutlinedButton(
                                onClick = {
                                    val lastR = sheet.rowCount - 1
                                    updateSheet { sh ->
                                        val cleaned = sh.cells.filterKeys { (it ushr 20).toInt() != lastR }
                                        sh.copy(rowCount = lastR, cells = cleaned)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Row", fontSize = 12.sp)
                            }
                        }
                    }
                    Button(onClick = { onConfirmExport(workbook) }) {
                        Text("Export XLSX")
                    }
                }
            }
        }
    }
}
