package com.apusapp.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.apusapp.convert.*
import com.apusapp.data.MergePdfService
import com.apusapp.excel.ExcelWorkbookModel
import com.apusapp.excel.ExcelWorkbookRepository
import com.apusapp.ppt.PptPresentationModel
import com.apusapp.ppt.PptPresentationRepository
import com.apusapp.ui.components.CommonFileNameDialog
import com.apusapp.ui.components.PptScanPreviewDialog
import com.apusapp.word.WordDocumentRepository
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat

enum class ConvertDirection(val title: String, val chipLabel: String) {
    PDF_TO_WORD("PDF to Word", "PDF → Word"),
    WORD_TO_PDF("Word to PDF", "Word → PDF"),
    EXCEL_TO_PDF("Excel to PDF", "Excel → PDF"),
    PPT_TO_PDF("PowerPoint to PDF", "PPT → PDF")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentConvertScreen(
    initialDirection: ConvertDirection = ConvertDirection.PDF_TO_WORD,
    initialFile: File? = null,
    onNavigateBack: () -> Unit,
    onOpenPdf: (File) -> Unit,
    onOpenWord: (File) -> Unit,
    onOpenExcel: (File) -> Unit = {},
    onOpenPpt: (File) -> Unit = {},
    onLibraryUpdated: () -> Unit = {}
) {
    BackHandler { onNavigateBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var direction by remember { mutableStateOf(initialDirection) }
    var selectedFile by remember { mutableStateOf<File?>(initialFile) }
    var selectedCountInfo by remember { mutableStateOf("") }
    var preserveImages by remember { mutableStateOf(true) }
    var loadedWorkbook by remember { mutableStateOf<ExcelWorkbookModel?>(null) }
    var loadedPresentation by remember { mutableStateOf<PptPresentationModel?>(null) }

    var showExcelPdfSettings by remember { mutableStateOf(false) }
    var showPptPdfSettings by remember { mutableStateOf(false) }

    var isConverting by remember { mutableStateOf(false) }
    var progressValue by remember { mutableFloatStateOf(0f) }
    var progressMessage by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var resultFile by remember { mutableStateOf<File?>(null) }
    var resultSummary by remember { mutableStateOf<String?>(null) }
    var showQualityWarning by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    LaunchedEffect(selectedFile?.path, direction) {
        val f = selectedFile ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            when (direction) {
                ConvertDirection.PDF_TO_WORD -> {
                    val pages = runCatching { PDDocument.load(f).use { it.numberOfPages } }.getOrDefault(0)
                    selectedCountInfo = "$pages page(s)"
                    loadedWorkbook = null
                    loadedPresentation = null
                }
                ConvertDirection.WORD_TO_PDF -> {
                    val res = WordDocumentRepository.loadWordDocument(f)
                    val blocks = res.getOrNull()?.blocks?.size ?: 0
                    selectedCountInfo = "$blocks content block(s)"
                    loadedWorkbook = null
                    loadedPresentation = null
                }
                ConvertDirection.EXCEL_TO_PDF -> {
                    val wb = ExcelWorkbookRepository.loadWorkbook(f).getOrNull()
                    loadedWorkbook = wb
                    loadedPresentation = null
                    selectedCountInfo = "${wb?.sheets?.size ?: 0} worksheet(s)"
                }
                ConvertDirection.PPT_TO_PDF -> {
                    val pres = PptPresentationRepository.loadPresentation(f).getOrNull()
                    loadedPresentation = pres
                    loadedWorkbook = null
                    selectedCountInfo = "${pres?.slides?.size ?: 0} slide(s)"
                }
            }
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val name = queryUriDisplayName(context, uri) ?: "document_${System.currentTimeMillis()}.pdf"
                val dir = File(context.cacheDir, "conv_picker_${System.currentTimeMillis()}").apply { mkdirs() }
                val dest = File(dir, name)
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(dest).use { out -> inp.copyTo(out) }
                }
                withContext(Dispatchers.Main) {
                    selectedFile = dest
                    resultFile = null
                    errorMsg = null
                    showQualityWarning = false
                }
            }
        }
    }

    val wordPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val copied = WordDocumentRepository.copyUriToCacheWordFile(context, uri)
                if (copied != null) {
                    selectedFile = copied
                    resultFile = null
                    errorMsg = null
                } else Toast.makeText(context, "Unable to read Word file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val excelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val copied = ExcelWorkbookRepository.copyUriToCacheExcelFile(context, uri)
                if (copied != null) {
                    selectedFile = copied
                    resultFile = null
                    errorMsg = null
                } else Toast.makeText(context, "Unable to read Excel file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val pptPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val copied = PptPresentationRepository.copyUriToCachePptFile(context, uri)
                if (copied != null) {
                    selectedFile = copied
                    resultFile = null
                    errorMsg = null
                } else Toast.makeText(context, "Unable to read PowerPoint file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun launchFilePicker() {
        when (direction) {
            ConvertDirection.PDF_TO_WORD ->
                pdfPickerLauncher.launch(arrayOf("application/pdf"))
            ConvertDirection.WORD_TO_PDF ->
                wordPickerLauncher.launch(arrayOf("application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
            ConvertDirection.EXCEL_TO_PDF ->
                excelPickerLauncher.launch(arrayOf(ExcelWorkbookRepository.XLS_MIME, ExcelWorkbookRepository.XLSX_MIME, ExcelWorkbookRepository.CSV_MIME, "text/comma-separated-values"))
            ConvertDirection.PPT_TO_PDF ->
                pptPickerLauncher.launch(arrayOf(PptPresentationRepository.PPT_MIME, PptPresentationRepository.PPTX_MIME))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(direction.title, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ConvertDirection.entries.forEach { dir ->
                    FilterChip(
                        selected = direction == dir,
                        onClick = {
                            if (!isConverting && direction != dir) {
                                direction = dir
                                selectedFile = null
                                resultFile = null
                                errorMsg = null
                                showQualityWarning = false
                            }
                        },
                        label = { Text(dir.chipLabel, fontSize = 12.sp) }
                    )
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val f = selectedFile
                    if (f == null) {
                        val promptText = when (direction) {
                            ConvertDirection.PDF_TO_WORD -> "Select a PDF document to convert into an editable Word (.docx) file."
                            ConvertDirection.WORD_TO_PDF -> "Select a Word (.doc or .docx) document to convert into a vector PDF."
                            ConvertDirection.EXCEL_TO_PDF -> "Select an Excel (.xls, .xlsx, .csv) workbook to export as PDF."
                            ConvertDirection.PPT_TO_PDF -> "Select a PowerPoint (.ppt or .pptx) presentation to export as PDF."
                        }
                        Text(promptText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { launchFilePicker() }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Outlined.UploadFile, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                when (direction) {
                                    ConvertDirection.PDF_TO_WORD -> "Select PDF File"
                                    ConvertDirection.WORD_TO_PDF -> "Select DOC / DOCX File"
                                    ConvertDirection.EXCEL_TO_PDF -> "Select XLS / XLSX / CSV File"
                                    ConvertDirection.PPT_TO_PDF -> "Select PPT / PPTX File"
                                }
                            )
                        }
                    } else {
                        val df = DecimalFormat("#,##0.#")
                        val kb = f.length() / 1024.0
                        val sizeStr = if (kb >= 1024.0) "${df.format(kb / 1024.0)} MB" else "${df.format(kb)} KB"
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(f.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$sizeStr • $selectedCountInfo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(enabled = !isConverting, onClick = { launchFilePicker() }) { Text("Change") }
                        }

                        if (direction == ConvertDirection.PDF_TO_WORD) {
                            HorizontalDivider()
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Preserve Embedded Images", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                    Text("Scanned pages automatically use offline ML Kit OCR", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = preserveImages, onCheckedChange = { preserveImages = it }, enabled = !isConverting)
                            }
                        }
                    }
                }
            }

            if (selectedFile != null && resultFile == null) {
                Button(
                    enabled = !isConverting,
                    onClick = {
                        val f = selectedFile ?: return@Button
                        if (direction == ConvertDirection.EXCEL_TO_PDF && loadedWorkbook != null) {
                            showExcelPdfSettings = true
                            return@Button
                        }
                        if (direction == ConvertDirection.PPT_TO_PDF && loadedPresentation != null) {
                            showPptPdfSettings = true
                            return@Button
                        }
                        isConverting = true
                        errorMsg = null
                        showQualityWarning = false
                        progressValue = 0.05f
                        progressMessage = "Starting conversion..."
                        scope.launch {
                            when (direction) {
                                ConvertDirection.PDF_TO_WORD -> {
                                    PdfToWordConverter.convertPdfToDocx(context, f, preserveImages = preserveImages, onProgress = { msg, p -> progressMessage = msg; progressValue = p }).fold(
                                        onSuccess = { r -> resultFile = r.outputFile; resultSummary = r.qualitySummary; onLibraryUpdated() },
                                        onFailure = { e -> errorMsg = e.localizedMessage ?: "Conversion failed" }
                                    )
                                }
                                ConvertDirection.WORD_TO_PDF -> {
                                    WordToPdfConverter.convertWordToPdf(context, f, onProgress = { msg, p -> progressMessage = msg; progressValue = p }).fold(
                                        onSuccess = { r -> resultFile = r.outputFile; resultSummary = "Generated ${r.pageCount} PDF page(s)"; onLibraryUpdated() },
                                        onFailure = { e -> errorMsg = e.localizedMessage ?: "Conversion failed" }
                                    )
                                }
                                ConvertDirection.EXCEL_TO_PDF -> {
                                    ExcelToPdfConverter.convertExcelToPdf(context, f, onProgress = { msg, p -> progressMessage = msg; progressValue = p }).fold(
                                        onSuccess = { r -> resultFile = r.outputFile; resultSummary = "Generated ${r.pageCount} PDF page(s)"; onLibraryUpdated() },
                                        onFailure = { e -> errorMsg = e.localizedMessage ?: "Conversion failed" }
                                    )
                                }
                                ConvertDirection.PPT_TO_PDF -> {
                                    PptToPdfConverter.convertPptToPdf(context, f, onProgress = { msg, p -> progressMessage = msg; progressValue = p }).fold(
                                        onSuccess = { r -> resultFile = r.outputFile; resultSummary = "Generated ${r.pageCount} PDF page(s)"; onLibraryUpdated() },
                                        onFailure = { e -> errorMsg = e.localizedMessage ?: "Conversion failed" }
                                    )
                                }
                            }
                            isConverting = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = when (direction) {
                            ConvertDirection.PDF_TO_WORD -> "Convert to Word (.docx)"
                            ConvertDirection.WORD_TO_PDF -> "Convert to PDF"
                            ConvertDirection.EXCEL_TO_PDF, ConvertDirection.PPT_TO_PDF -> "Configure & Convert to PDF"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (isConverting) {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LinearProgressIndicator(progress = { progressValue.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Text(progressMessage, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (errorMsg != null) {
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Text(errorMsg ?: "", color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
                }
            }

            if (showQualityWarning) {
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = Color(0xFFFEF3C7)) {
                    Text(
                        text = "Note: Clear multi-column tables were not detected in this PDF; content was extracted row-by-row.",
                        color = Color(0xFF92400E),
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            val out = resultFile
            if (out != null) {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFECFDF5))) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF059669))
                            Text("Conversion Complete", fontWeight = FontWeight.Bold, color = Color(0xFF065F46))
                        }
                        Text(out.name, fontWeight = FontWeight.SemiBold, color = Color(0xFF064E3B))
                        if (!resultSummary.isNullOrBlank()) {
                            Text(resultSummary!!, style = MaterialTheme.typography.bodySmall, color = Color(0xFF047857))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    when (out.extension.lowercase()) {
                                        "pdf" -> onOpenPdf(out)
                                        "xls", "xlsx", "csv" -> onOpenExcel(out)
                                        "ppt", "pptx" -> onOpenPpt(out)
                                        else -> onOpenWord(out)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Open") }
                            OutlinedButton(onClick = { showRenameDialog = true }, modifier = Modifier.weight(1f)) { Text("Rename") }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", out)
                                        val mime = when (out.extension.lowercase()) {
                                            "pdf" -> "application/pdf"
                                            "xlsx" -> ExcelWorkbookRepository.XLSX_MIME
                                            "xls" -> ExcelWorkbookRepository.XLS_MIME
                                            "csv" -> ExcelWorkbookRepository.CSV_MIME
                                            "pptx" -> PptPresentationRepository.PPTX_MIME
                                            "ppt" -> PptPresentationRepository.PPT_MIME
                                            else -> PdfToWordConverter.DOCX_MIME
                                        }
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = mime
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share Converted Document"))
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Share") }
                        }
                    }
                }
            }
        }
    }

    if (showExcelPdfSettings && loadedWorkbook != null) {
        ExcelPdfSettingsDialog(
            workbook = loadedWorkbook!!,
            activeSheetIndex = 0,
            onDismiss = { showExcelPdfSettings = false },
            onExport = { cfg ->
                showExcelPdfSettings = false
                isConverting = true
                errorMsg = null
                progressValue = 0.1f
                progressMessage = "Exporting Excel to PDF..."
                scope.launch {
                    ExcelToPdfConverter.convertWorkbookToPdf(context, loadedWorkbook!!, cfg, onProgress = { msg, p -> progressMessage = msg; progressValue = p }).fold(
                        onSuccess = { r -> resultFile = r.outputFile; resultSummary = "Generated ${r.pageCount} PDF page(s)"; onLibraryUpdated() },
                        onFailure = { e -> errorMsg = e.localizedMessage ?: "Export failed" }
                    )
                    isConverting = false
                }
            }
        )
    }

    if (showPptPdfSettings && loadedPresentation != null) {
        PptPdfSettingsDialog(
            slideCount = loadedPresentation!!.slides.size,
            activeSlideIndex = 0,
            onDismiss = { showPptPdfSettings = false },
            onExport = { cfg ->
                showPptPdfSettings = false
                isConverting = true
                errorMsg = null
                progressValue = 0.1f
                progressMessage = "Exporting PowerPoint to PDF..."
                scope.launch {
                    PptToPdfConverter.convertPresentationToPdf(context, loadedPresentation!!, cfg, onProgress = { msg, p -> progressMessage = msg; progressValue = p }).fold(
                        onSuccess = { r -> resultFile = r.outputFile; resultSummary = "Generated ${r.pageCount} PDF page(s)"; onLibraryUpdated() },
                        onFailure = { e -> errorMsg = e.localizedMessage ?: "Export failed" }
                    )
                    isConverting = false
                }
            }
        )
    }

    if (showRenameDialog && resultFile != null) {
        val current = resultFile!!
        CommonFileNameDialog(
            initialFileName = current.name,
            title = "Rename Converted File",
            confirmButtonText = "Rename",
            confirmButtonIcon = Icons.Default.Edit,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                showRenameDialog = false
                val ext = ".${current.extension}"
                val clean = if (newName.endsWith(ext, ignoreCase = true)) newName else "$newName$ext"
                val target = File(current.parentFile ?: context.filesDir, clean)
                if (current.renameTo(target)) {
                    resultFile = target
                    onLibraryUpdated()
                    Toast.makeText(context, "Renamed to $clean", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

private fun queryUriDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) c.getString(idx) else null
            } else null
        }
    }.getOrNull()
}
