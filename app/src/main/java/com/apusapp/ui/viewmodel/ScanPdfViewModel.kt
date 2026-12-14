package com.apusapp.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apusapp.data.ScanPdfService
import com.apusapp.data.model.FlashMode
import com.apusapp.data.model.IdCardStep
import com.apusapp.data.model.MarginOption
import com.apusapp.data.model.PageSizeOption
import com.apusapp.data.model.PolygonCorners
import com.apusapp.data.model.ScanCaptureMode
import com.apusapp.data.model.ScanExportConfig
import com.apusapp.data.model.ScanExportFormat
import com.apusapp.data.model.ScanFilter
import com.apusapp.data.model.ScanPageItem
import com.apusapp.data.model.ScanUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class ScanPdfViewModel : ViewModel() {

    private val _captureMode = MutableStateFlow(ScanCaptureMode.DOCUMENT)
    val captureMode: StateFlow<ScanCaptureMode> = _captureMode.asStateFlow()

    private val _isAutoCapture = MutableStateFlow(false)
    val isAutoCapture: StateFlow<Boolean> = _isAutoCapture.asStateFlow()

    private val _flashMode = MutableStateFlow(FlashMode.OFF)
    val flashMode: StateFlow<FlashMode> = _flashMode.asStateFlow()

    private val _idCardStep = MutableStateFlow(IdCardStep.FRONT)
    val idCardStep: StateFlow<IdCardStep> = _idCardStep.asStateFlow()

    private var idCardFrontFile: File? = null

    private val _pages = MutableStateFlow<List<ScanPageItem>>(emptyList())
    val pages: StateFlow<List<ScanPageItem>> = _pages.asStateFlow()

    private val _activePageIndex = MutableStateFlow(0)
    val activePageIndex: StateFlow<Int> = _activePageIndex.asStateFlow()

    private val _exportConfig = MutableStateFlow(
        ScanExportConfig(
            fileName = defaultFileName(),
            pageSize = PageSizeOption.A4,
            margin = MarginOption.NO_MARGIN,
            compressionQuality = 85
        )
    )
    val exportConfig: StateFlow<ScanExportConfig> = _exportConfig.asStateFlow()

    private val _uiState = MutableStateFlow<ScanUiState>(ScanUiState.Idle)
    val uiState: StateFlow<ScanUiState> = _uiState.asStateFlow()

    private val _isCropDialogVisible = MutableStateFlow(false)
    val isCropDialogVisible: StateFlow<Boolean> = _isCropDialogVisible.asStateFlow()

    private val _isExportDialogVisible = MutableStateFlow(false)
    val isExportDialogVisible: StateFlow<Boolean> = _isExportDialogVisible.asStateFlow()

    private val _excelPreviewWorkbook = MutableStateFlow<com.apusapp.excel.ExcelWorkbookModel?>(null)
    val excelPreviewWorkbook: StateFlow<com.apusapp.excel.ExcelWorkbookModel?> = _excelPreviewWorkbook.asStateFlow()

    private val _pptPreviewPresentation = MutableStateFlow<com.apusapp.ppt.PptPresentationModel?>(null)
    val pptPreviewPresentation: StateFlow<com.apusapp.ppt.PptPresentationModel?> = _pptPreviewPresentation.asStateFlow()

    fun setCaptureMode(mode: ScanCaptureMode) {
        _captureMode.value = mode
        if (mode == ScanCaptureMode.ID_CARD) {
            _idCardStep.value = IdCardStep.FRONT
            idCardFrontFile = null
        }
    }

    fun toggleAutoCapture() {
        _isAutoCapture.update { !it }
    }

    fun cycleFlashMode() {
        _flashMode.value = when (_flashMode.value) {
            FlashMode.OFF -> FlashMode.TORCH
            FlashMode.TORCH -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.OFF
        }
    }

    fun resetIdCardCapture() {
        _idCardStep.value = IdCardStep.FRONT
        idCardFrontFile = null
    }

    private fun defaultFileName(): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        return "Scan_${sdf.format(Date())}"
    }

    fun openCropDialog() {
        _isCropDialogVisible.value = true
    }

    fun closeCropDialog() {
        _isCropDialogVisible.value = false
    }

    fun openExportDialog() {
        _isExportDialogVisible.value = true
    }

    fun closeExportDialog() {
        _isExportDialogVisible.value = false
    }

    fun selectPage(index: Int) {
        if (index in _pages.value.indices) {
            _activePageIndex.value = index
        }
    }

    /**
     * Add an image captured directly from device camera with mode-specific processing.
     */
    fun addCapturedImage(context: Context, rawFile: File) {
        viewModelScope.launch(Dispatchers.IO) {
            com.apusapp.utils.ScannerSettingsManager.playShutterSound()
            val currentMode = _captureMode.value

            when (currentMode) {
                ScanCaptureMode.ID_CARD -> {
                    if (_idCardStep.value == IdCardStep.FRONT) {
                        idCardFrontFile = rawFile
                        _idCardStep.value = IdCardStep.BACK
                    } else {
                        val front = idCardFrontFile
                        if (front != null) {
                            _uiState.value = ScanUiState.Processing("Merging Front & Back ID Card...", 0.3f)
                            val mergedFile = ScanPdfService.mergeIdCardSides(context, front, rawFile)
                            _uiState.value = ScanUiState.Idle
                            _idCardStep.value = IdCardStep.FRONT
                            idCardFrontFile = null

                            val fileToUse = mergedFile ?: rawFile
                            val dimensions = ScanPdfService.getImageDimensions(fileToUse)
                            val newItem = ScanPageItem(
                                id = UUID.randomUUID().toString(),
                                originalImageFile = fileToUse,
                                width = dimensions.first,
                                height = dimensions.second,
                                corners = PolygonCorners.FULL,
                                filter = ScanFilter.ORIGINAL,
                                isProcessing = true
                            )
                            _pages.update { it + newItem }
                            val newIndex = _pages.value.size - 1
                            _activePageIndex.value = newIndex
                            val previewFile = ScanPdfService.generatePreviewImage(context, newItem)
                            _pages.update { list ->
                                list.mapIndexed { idx, item ->
                                    if (idx == newIndex) item.copy(previewImageFile = previewFile, isProcessing = false) else item
                                }
                            }
                        }
                    }
                }
                ScanCaptureMode.BOOK -> {
                    _uiState.value = ScanUiState.Processing("Splitting two-page book spread...", 0.2f)
                    val splitFiles = ScanPdfService.splitBookPages(context, rawFile)
                    _uiState.value = ScanUiState.Idle

                    val filesToAdd = if (splitFiles != null) listOf(splitFiles.first, splitFiles.second) else listOf(rawFile)
                    val newItems = mutableListOf<ScanPageItem>()

                    for (file in filesToAdd) {
                        val dimensions = ScanPdfService.getImageDimensions(file)
                        val newItem = ScanPageItem(
                            id = UUID.randomUUID().toString(),
                            originalImageFile = file,
                            width = dimensions.first,
                            height = dimensions.second,
                            corners = PolygonCorners.FULL,
                            filter = ScanFilter.ORIGINAL,
                            isProcessing = true
                        )
                        newItems.add(newItem)
                    }

                    val startingIndex = _pages.value.size
                    _pages.update { it + newItems }
                    _activePageIndex.value = startingIndex

                    for ((i, item) in newItems.withIndex()) {
                        val previewFile = ScanPdfService.generatePreviewImage(context, item)
                        val targetIndex = startingIndex + i
                        _pages.update { list ->
                            list.mapIndexed { idx, itm ->
                                if (idx == targetIndex) itm.copy(previewImageFile = previewFile, isProcessing = false) else itm
                            }
                        }
                    }
                }
                ScanCaptureMode.WHITEBOARD -> {
                    val dimensions = ScanPdfService.getImageDimensions(rawFile)
                    val initialCorners = com.apusapp.utils.ScannerSettingsManager.getInitialCorners()
                    val newItem = ScanPageItem(
                        id = UUID.randomUUID().toString(),
                        originalImageFile = rawFile,
                        width = dimensions.first,
                        height = dimensions.second,
                        corners = initialCorners,
                        filter = ScanFilter.WHITEBOARD,
                        isProcessing = true
                    )
                    _pages.update { it + newItem }
                    val newIndex = _pages.value.size - 1
                    _activePageIndex.value = newIndex
                    val previewFile = ScanPdfService.generatePreviewImage(context, newItem)
                    _pages.update { list ->
                        list.mapIndexed { idx, item ->
                            if (idx == newIndex) item.copy(previewImageFile = previewFile, isProcessing = false) else item
                        }
                    }
                }
                ScanCaptureMode.DOCUMENT, ScanCaptureMode.BUSINESS_CARD -> {
                    val dimensions = ScanPdfService.getImageDimensions(rawFile)
                    val defaultFilter = com.apusapp.utils.ScannerSettingsManager.defaultFilterFlow.value
                    val initialCorners = com.apusapp.utils.ScannerSettingsManager.getInitialCorners()

                    val newItem = ScanPageItem(
                        id = UUID.randomUUID().toString(),
                        originalImageFile = rawFile,
                        width = dimensions.first,
                        height = dimensions.second,
                        corners = initialCorners,
                        filter = defaultFilter,
                        isProcessing = true
                    )

                    _pages.update { it + newItem }
                    val newIndex = _pages.value.size - 1
                    _activePageIndex.value = newIndex

                    val previewFile = ScanPdfService.generatePreviewImage(context, newItem)
                    _pages.update { list ->
                        list.mapIndexed { idx, item ->
                            if (idx == newIndex) item.copy(previewImageFile = previewFile, isProcessing = false) else item
                        }
                    }
                }
            }
        }
    }

    /**
     * Import multiple images from device gallery or file manager.
     */
    fun importGalleryImages(context: Context, uris: List<Uri>) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = ScanUiState.Processing("Importing images...", 0.1f)
            val newItems = mutableListOf<ScanPageItem>()
            val defaultFilter = com.apusapp.utils.ScannerSettingsManager.defaultFilterFlow.value
            val initialCorners = com.apusapp.utils.ScannerSettingsManager.getInitialCorners()

            for (uri in uris) {
                val tempFile = ScanPdfService.copyUriToCacheFile(context, uri) ?: continue
                val dimensions = ScanPdfService.getImageDimensions(tempFile)
                val item = ScanPageItem(
                    id = UUID.randomUUID().toString(),
                    originalImageFile = tempFile,
                    width = dimensions.first,
                    height = dimensions.second,
                    corners = initialCorners,
                    filter = defaultFilter,
                    isProcessing = true
                )
                newItems.add(item)
            }

            if (newItems.isNotEmpty()) {
                val startingIndex = _pages.value.size
                _pages.update { it + newItems }
                _activePageIndex.value = startingIndex

                // Generate preview for each
                for ((i, item) in newItems.withIndex()) {
                    val previewFile = ScanPdfService.generatePreviewImage(context, item)
                    val targetIndex = startingIndex + i
                    _pages.update { list ->
                        list.mapIndexed { idx, itm ->
                            if (idx == targetIndex) itm.copy(previewImageFile = previewFile, isProcessing = false) else itm
                        }
                    }
                }
            }

            _uiState.value = ScanUiState.Idle
        }
    }

    /**
     * Update crop polygon corners for a page.
     */
    fun updateCorners(context: Context, pageIndex: Int, corners: PolygonCorners) {
        if (pageIndex !in _pages.value.indices) return
        _pages.update { list ->
            list.mapIndexed { idx, item ->
                if (idx == pageIndex) item.copy(corners = corners, isProcessing = true) else item
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val updatedItem = _pages.value[pageIndex]
            val previewFile = ScanPdfService.generatePreviewImage(context, updatedItem)
            _pages.update { list ->
                list.mapIndexed { idx, item ->
                    if (idx == pageIndex) item.copy(previewImageFile = previewFile, isProcessing = false) else item
                }
            }
        }
    }

    /**
     * Update document filter for a page (Original, Magic Color, B&W Clean, Grayscale).
     */
    fun updateFilter(context: Context, pageIndex: Int, filter: ScanFilter) {
        if (pageIndex !in _pages.value.indices) return
        _pages.update { list ->
            list.mapIndexed { idx, item ->
                if (idx == pageIndex) item.copy(filter = filter, isProcessing = true) else item
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val updatedItem = _pages.value[pageIndex]
            val previewFile = ScanPdfService.generatePreviewImage(context, updatedItem)
            _pages.update { list ->
                list.mapIndexed { idx, item ->
                    if (idx == pageIndex) item.copy(previewImageFile = previewFile, isProcessing = false) else item
                }
            }
        }
    }

    fun updateBrightnessContrast(context: Context, pageIndex: Int, brightness: Float, contrast: Float) {
        if (pageIndex !in _pages.value.indices) return
        _pages.update { list ->
            list.mapIndexed { idx, item ->
                if (idx == pageIndex) item.copy(brightness = brightness, contrast = contrast, isProcessing = true) else item
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val updatedItem = _pages.value[pageIndex]
            val previewFile = ScanPdfService.generatePreviewImage(context, updatedItem)
            _pages.update { list ->
                list.mapIndexed { idx, item ->
                    if (idx == pageIndex) item.copy(previewImageFile = previewFile, isProcessing = false) else item
                }
            }
        }
    }

    fun applyFilterToAll(context: Context, sourcePageIndex: Int) {
        val src = _pages.value.getOrNull(sourcePageIndex) ?: return
        _pages.update { list ->
            list.map { it.copy(filter = src.filter, brightness = src.brightness, contrast = src.contrast, isProcessing = true) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val snapshot = _pages.value
            for (idx in snapshot.indices) {
                val previewFile = ScanPdfService.generatePreviewImage(context, snapshot[idx])
                _pages.update { list ->
                    list.mapIndexed { i, item ->
                        if (i == idx) item.copy(previewImageFile = previewFile, isProcessing = false) else item
                    }
                }
            }
        }
    }

    /**
     * Rotate page by 90 degrees.
     */
    fun rotatePage(context: Context, pageIndex: Int, clockwise: Boolean = true) {
        if (pageIndex !in _pages.value.indices) return
        val currentRotation = _pages.value[pageIndex].rotationDegrees
        val newRotation = if (clockwise) (currentRotation + 90) % 360 else (currentRotation + 270) % 360

        _pages.update { list ->
            list.mapIndexed { idx, item ->
                if (idx == pageIndex) item.copy(rotationDegrees = newRotation, isProcessing = true) else item
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val updatedItem = _pages.value[pageIndex]
            val previewFile = ScanPdfService.generatePreviewImage(context, updatedItem)
            _pages.update { list ->
                list.mapIndexed { idx, item ->
                    if (idx == pageIndex) item.copy(previewImageFile = previewFile, isProcessing = false) else item
                }
            }
        }
    }

    /**
     * Delete page at index.
     */
    fun deletePage(pageIndex: Int) {
        if (pageIndex !in _pages.value.indices) return
        _pages.update { list ->
            val mutable = list.toMutableList()
            mutable.removeAt(pageIndex)
            mutable
        }
        if (_activePageIndex.value >= _pages.value.size) {
            _activePageIndex.value = maxOf(0, _pages.value.size - 1)
        }
    }

    /**
     * Reorder pages (Move left/right).
     */
    fun movePage(fromIndex: Int, toIndex: Int) {
        val currentList = _pages.value
        if (fromIndex !in currentList.indices || toIndex !in currentList.indices || fromIndex == toIndex) return

        val mutable = currentList.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        _pages.value = mutable
        _activePageIndex.value = toIndex
    }

    /**
     * Update export configuration.
     */
    fun updateExportConfig(config: ScanExportConfig) {
        _exportConfig.value = config
    }

    /**
     * Compile and generate the final PDF file.
     */
    fun generatePdf(context: Context) {
        val pagesToExport = _pages.value
        if (pagesToExport.isEmpty()) {
            _uiState.value = ScanUiState.Error("Please scan or import at least one page.")
            return
        }

        val config = _exportConfig.value
        _isExportDialogVisible.value = false

        if (config.exportFormat == ScanExportFormat.PPTX_OCR || config.exportFormat == ScanExportFormat.PPTX_IMAGE) {
            generatePowerPointPresentation(context, useOcr = config.exportFormat == ScanExportFormat.PPTX_OCR)
            return
        }
        if (config.exportFormat == ScanExportFormat.XLSX_OCR || config.exportFormat == ScanExportFormat.XLSX_IMAGE) {
            generateExcelWorkbook(context, useOcr = config.exportFormat == ScanExportFormat.XLSX_OCR)
            return
        }
        if (config.exportFormat != ScanExportFormat.PDF) {
            generateWordDocx(context, useOcr = config.exportFormat == ScanExportFormat.DOCX_OCR)
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = ScanUiState.Processing("Compiling PDF pages...", 0.05f)

            val result = ScanPdfService.compileToPdf(
                context = context,
                pages = pagesToExport,
                config = config,
                onProgress = { progress ->
                    _uiState.value = ScanUiState.Processing(
                        "Processing page ${(progress * pagesToExport.size).toInt() + 1} of ${pagesToExport.size}...",
                        progress
                    )
                }
            )

            result.fold(
                onSuccess = { outputFile ->
                    _uiState.value = ScanUiState.Success(
                        outputFile = outputFile,
                        pageCount = pagesToExport.size,
                        fileSize = outputFile.length()
                    )
                    com.apusapp.utils.NotificationHelper.showOperationCompleteNotification(
                        context = context,
                        title = "Scan to PDF Complete",
                        message = "${outputFile.name} saved (${pagesToExport.size} pages)",
                        file = outputFile
                    )
                },
                onFailure = { error ->
                    _uiState.value = ScanUiState.Error(error.localizedMessage ?: "Failed to compile scanned PDF")
                }
            )
        }
    }

    /**
     * Compile scanned pages into a Word (.docx) document using either ML Kit OCR
     * (editable paragraphs) or embedded high-res scanned images.
     */
    fun generateWordDocx(context: Context, useOcr: Boolean) {
        val pagesToExport = _pages.value
        if (pagesToExport.isEmpty()) {
            _uiState.value = ScanUiState.Error("Please scan or import at least one page.")
            return
        }
        val config = _exportConfig.value
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val blocks = mutableListOf<com.apusapp.word.WordBlock>()
                val total = pagesToExport.size
                pagesToExport.forEachIndexed { idx, page ->
                    val progress = 0.08f + 0.80f * ((idx + 1).toFloat() / total.toFloat())
                    _uiState.value = ScanUiState.Processing(
                        if (useOcr) "Running OCR on page ${idx + 1} of $total..." else "Embedding scanned page ${idx + 1} of $total...",
                        progress
                    )
                    if (idx > 0) {
                        blocks.add(com.apusapp.word.WordBlock.PageBreak())
                    }
                    val imgFile = page.previewImageFile?.takeIf { it.exists() } ?: page.originalImageFile
                    if (useOcr) {
                        val text = com.apusapp.utils.OcrHelper.extractTextFromImage(context, imgFile).getOrDefault("").trim()
                        if (text.isNotEmpty() && text != "No readable text detected in this page.") {
                            text.split(Regex("\\n\\s*\\n")).forEach { chunk ->
                                val cleaned = chunk.replace(Regex("\\s+"), " ").trim()
                                if (cleaned.isNotEmpty()) {
                                    blocks.add(
                                        com.apusapp.word.WordBlock.Paragraph(
                                            runs = listOf(com.apusapp.word.WordTextRun(text = cleaned, fontSizeSp = 12f)),
                                            spaceAfterPt = 8f
                                        )
                                    )
                                }
                            }
                        } else {
                            // Fallback illustration if page has no readable text
                            val bytes = imgFile.readBytes()
                            blocks.add(
                                com.apusapp.word.WordBlock.Image(
                                    imageBytes = bytes,
                                    extension = imgFile.extension.ifBlank { "jpg" },
                                    widthPt = 440f,
                                    heightPt = 580f
                                )
                            )
                        }
                    } else {
                        val bytes = imgFile.readBytes()
                        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        val w = opts.outWidth.takeIf { it > 0 }?.toFloat() ?: 440f
                        val h = opts.outHeight.takeIf { it > 0 }?.toFloat() ?: 580f
                        val scale = 440f / w
                        blocks.add(
                            com.apusapp.word.WordBlock.Image(
                                imageBytes = bytes,
                                extension = imgFile.extension.ifBlank { "jpg" },
                                widthPt = 440f,
                                heightPt = h * scale
                            )
                        )
                    }
                }

                _uiState.value = ScanUiState.Processing("Saving Word document (.docx)...", 0.94f)
                val base = config.fileName.removeSuffix(".pdf").removeSuffix(".docx").ifBlank { defaultFileName() }
                val tempDocx = File(context.cacheDir, "${base}_${System.currentTimeMillis()}.docx")
                com.apusapp.word.DocxWriter.writeDocx(
                    com.apusapp.word.WordDocumentModel(title = base, blocks = blocks),
                    tempDocx
                ).getOrThrow()

                val savedFile = com.apusapp.utils.StorageLocationManager.saveDocumentToStorage(
                    context = context,
                    sourceFile = tempDocx,
                    outputFileName = "$base.docx",
                    extension = "docx",
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                )
                try { tempDocx.delete() } catch (_: Exception) {}

                _uiState.value = ScanUiState.Success(
                    outputFile = savedFile,
                    pageCount = pagesToExport.size,
                    fileSize = savedFile.length()
                )
            }.onFailure { err ->
                _uiState.value = ScanUiState.Error(err.localizedMessage ?: "Failed to create Word document")
            }
        }
    }

    /**
     * Reconstructs an Excel workbook from scanned pages (OCR table recognition or embedded image)
     * and opens an interactive preview dialog for user review/correction when useOcr is true.
     */
    fun generateExcelWorkbook(context: Context, useOcr: Boolean) {
        val pagesToExport = _pages.value
        if (pagesToExport.isEmpty()) {
            _uiState.value = ScanUiState.Error("Please scan or import at least one page.")
            return
        }
        val config = _exportConfig.value
        val base = config.fileName.removeSuffix(".pdf").removeSuffix(".docx").removeSuffix(".xlsx").ifBlank { defaultFileName() }

        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val sheets = mutableListOf<com.apusapp.excel.ExcelSheetModel>()
                val total = pagesToExport.size
                pagesToExport.forEachIndexed { idx, page ->
                    val progress = 0.08f + 0.80f * ((idx + 1).toFloat() / total.toFloat())
                    _uiState.value = ScanUiState.Processing(
                        if (useOcr) "Detecting table on page ${idx + 1} of $total..." else "Embedding scan ${idx + 1} of $total...",
                        progress
                    )
                    val imgFile = page.previewImageFile?.takeIf { it.exists() } ?: page.originalImageFile
                    if (useOcr) {
                        val bmp = android.graphics.BitmapFactory.decodeFile(imgFile.absolutePath)
                        val visionText = if (bmp != null) {
                            com.apusapp.excel.TableReconstructor.runOcrWithLayout(bmp).getOrNull().also {
                                bmp.recycle()
                            }
                        } else null
                        val reconstructed = if (visionText != null) {
                            com.apusapp.excel.TableReconstructor.fromVisionText(visionText, sheetName = "Page_${idx + 1}").sheet
                        } else {
                            com.apusapp.excel.ExcelSheetModel(name = "Page_${idx + 1}", rowCount = 1, colCount = 1, cells = emptyMap())
                        }
                        sheets.add(reconstructed)
                    } else {
                        val bytes = imgFile.readBytes()
                        sheets.add(
                            com.apusapp.excel.ExcelSheetModel(
                                name = "Scan_${idx + 1}",
                                rowCount = 24,
                                colCount = 7,
                                cells = emptyMap(),
                                embeddedImages = listOf(
                                    com.apusapp.excel.ExcelEmbeddedImage(
                                        imageBytes = bytes,
                                        extension = imgFile.extension.ifBlank { "jpg" },
                                        name = "Scan_${idx + 1}"
                                    )
                                )
                            )
                        )
                    }
                }

                val wb = com.apusapp.excel.ExcelWorkbookModel(
                    title = base,
                    sheets = sheets,
                    format = "XLSX"
                )

                if (useOcr) {
                    _uiState.value = ScanUiState.Idle
                    _excelPreviewWorkbook.value = wb
                } else {
                    saveConfirmedExcelWorkbook(context, wb)
                }
            }.onFailure { err ->
                _uiState.value = ScanUiState.Error(err.localizedMessage ?: "Failed to create Excel workbook")
            }
        }
    }

    fun dismissExcelPreview() {
        _excelPreviewWorkbook.value = null
    }

    fun saveConfirmedExcelWorkbook(context: Context, workbook: com.apusapp.excel.ExcelWorkbookModel) {
        _excelPreviewWorkbook.value = null
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                _uiState.value = ScanUiState.Processing("Saving Excel workbook (.xlsx)...", 0.92f)
                val base = workbook.title.ifBlank { defaultFileName() }
                val tempXlsx = File(context.cacheDir, "${base}_${System.currentTimeMillis()}.xlsx")
                com.apusapp.excel.XlsxWriter.writeXlsx(workbook, tempXlsx).getOrThrow()

                val savedFile = com.apusapp.utils.StorageLocationManager.saveDocumentToStorage(
                    context = context,
                    sourceFile = tempXlsx,
                    outputFileName = "$base.xlsx",
                    extension = "xlsx",
                    mimeType = com.apusapp.excel.ExcelWorkbookRepository.XLSX_MIME
                )
                try { tempXlsx.delete() } catch (_: Exception) {}

                _uiState.value = ScanUiState.Success(
                    outputFile = savedFile,
                    pageCount = workbook.sheets.size,
                    fileSize = savedFile.length()
                )
            }.onFailure { err ->
                _uiState.value = ScanUiState.Error(err.localizedMessage ?: "Failed to save Excel workbook")
            }
        }
    }

    /**
     * Reconstructs a PowerPoint (.pptx) presentation from scanned slides (OCR text boxes or full-slide images).
     */
    fun generatePowerPointPresentation(context: Context, useOcr: Boolean) {
        val pagesToExport = _pages.value
        if (pagesToExport.isEmpty()) {
            _uiState.value = ScanUiState.Error("Please scan or import at least one slide.")
            return
        }
        val config = _exportConfig.value
        val base = config.fileName.removeSuffix(".pdf").removeSuffix(".docx").removeSuffix(".xlsx").removeSuffix(".pptx").ifBlank { defaultFileName() }

        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val slides = mutableListOf<com.apusapp.ppt.PptSlideModel>()
                val total = pagesToExport.size
                pagesToExport.forEachIndexed { idx, page ->
                    val progress = 0.08f + 0.80f * ((idx + 1).toFloat() / total.toFloat())
                    _uiState.value = ScanUiState.Processing(
                        if (useOcr) "Running OCR on slide ${idx + 1} of $total..." else "Embedding slide ${idx + 1} of $total...",
                        progress
                    )
                    val imgFile = page.previewImageFile?.takeIf { it.exists() } ?: page.originalImageFile
                    if (useOcr) {
                        val bmp = android.graphics.BitmapFactory.decodeFile(imgFile.absolutePath)
                        val vt = if (bmp != null) {
                            com.apusapp.excel.TableReconstructor.runOcrWithLayout(bmp).getOrNull().also { bmp.recycle() }
                        } else null
                        val elements = mutableListOf<com.apusapp.ppt.PptSlideElement>()
                        if (vt != null && vt.textBlocks.isNotEmpty()) {
                            val w = page.width.coerceAtLeast(1).toFloat()
                            val h = page.height.coerceAtLeast(1).toFloat()
                            vt.textBlocks.forEachIndexed { bIdx, block ->
                                val box = block.boundingBox
                                val nl = if (box != null) (box.left / w).coerceIn(0.04f, 0.88f) else 0.07f
                                val nt = if (box != null) (box.top / h).coerceIn(0.04f, 0.88f) else (0.08f + bIdx * 0.16f).coerceAtMost(0.85f)
                                val nr = if (box != null) (box.right / w).coerceIn(nl + 0.08f, 0.96f) else 0.93f
                                val nb = if (box != null) (box.bottom / h).coerceIn(nt + 0.05f, 0.96f) else (nt + 0.14f).coerceAtMost(0.95f)
                                val paras = block.lines.mapIndexed { lIdx, line ->
                                    com.apusapp.ppt.PptParagraph(
                                        runs = listOf(
                                            com.apusapp.ppt.PptTextRun(
                                                text = line.text,
                                                isBold = (bIdx == 0 && lIdx == 0),
                                                fontSizeSp = if (bIdx == 0 && lIdx == 0) 22f else 15f
                                            )
                                        ),
                                        isBullet = bIdx > 0
                                    )
                                }
                                elements.add(com.apusapp.ppt.PptSlideElement.TextBox(normLeft = nl, normTop = nt, normRight = nr, normBottom = nb, paragraphs = paras))
                            }
                        } else {
                            elements.add(
                                com.apusapp.ppt.PptSlideElement.ImageElement(
                                    normLeft = 0.02f, normTop = 0.02f, normRight = 0.98f, normBottom = 0.98f,
                                    imageBytes = imgFile.readBytes(),
                                    extension = imgFile.extension.ifBlank { "jpg" }
                                )
                            )
                        }
                        slides.add(com.apusapp.ppt.PptSlideModel(index = idx, elements = elements))
                    } else {
                        slides.add(
                            com.apusapp.ppt.PptSlideModel(
                                index = idx,
                                elements = listOf(
                                    com.apusapp.ppt.PptSlideElement.ImageElement(
                                        normLeft = 0f, normTop = 0f, normRight = 1f, normBottom = 1f,
                                        imageBytes = imgFile.readBytes(),
                                        extension = imgFile.extension.ifBlank { "jpg" }
                                    )
                                )
                            )
                        )
                    }
                }

                val pres = com.apusapp.ppt.PptPresentationModel(
                    title = base,
                    slides = slides,
                    format = "PPTX"
                )
                if (useOcr) {
                    _uiState.value = ScanUiState.Idle
                    _pptPreviewPresentation.value = pres
                } else {
                    saveConfirmedPowerPoint(context, pres)
                }
            }.onFailure { err ->
                _uiState.value = ScanUiState.Error(err.localizedMessage ?: "Failed to create PowerPoint presentation")
            }
        }
    }

    fun dismissPptPreview() {
        _pptPreviewPresentation.value = null
    }

    fun saveConfirmedPowerPoint(context: Context, presentation: com.apusapp.ppt.PptPresentationModel) {
        _pptPreviewPresentation.value = null
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                _uiState.value = ScanUiState.Processing("Saving PowerPoint (.pptx)...", 0.92f)
                val base = presentation.title.ifBlank { defaultFileName() }
                val tempPptx = File(context.cacheDir, "${base}_${System.currentTimeMillis()}.pptx")
                com.apusapp.ppt.PptxWriter.writePptx(presentation, tempPptx).getOrThrow()

                val savedFile = com.apusapp.utils.StorageLocationManager.saveDocumentToStorage(
                    context = context,
                    sourceFile = tempPptx,
                    outputFileName = "$base.pptx",
                    extension = "pptx",
                    mimeType = com.apusapp.ppt.PptPresentationRepository.PPTX_MIME
                )
                try { tempPptx.delete() } catch (_: Exception) {}

                _uiState.value = ScanUiState.Success(
                    outputFile = savedFile,
                    pageCount = presentation.slides.size,
                    fileSize = savedFile.length()
                )
            }.onFailure { err ->
                _uiState.value = ScanUiState.Error(err.localizedMessage ?: "Failed to save PowerPoint presentation")
            }
        }
    }

    /**
     * Save the currently active scanned page as a JPEG to the gallery.
     */
    fun saveCurrentPageAsJpeg(context: Context, onResult: (Boolean, String) -> Unit) {
        val pagesList = _pages.value
        val index = _activePageIndex.value
        val page = pagesList.getOrNull(index) ?: return

        viewModelScope.launch(Dispatchers.IO) {
            val result = ScanPdfService.savePageAsJpeg(
                context = context,
                pageItem = page,
                pageNumber = index + 1,
                totalCount = pagesList.size
            )
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { _ ->
                        com.apusapp.utils.HapticManager.success()
                        onResult(true, "Page ${index + 1} saved to Pictures/ApusScans")
                    },
                    onFailure = { err ->
                        com.apusapp.utils.HapticManager.error()
                        onResult(false, err.message ?: "Failed to save image")
                    }
                )
            }
        }
    }

    /**
     * Save all scanned pages as JPEGs to the gallery.
     */
    fun saveAllPagesAsJpeg(context: Context, onResult: (Boolean, String) -> Unit) {
        val pagesList = _pages.value
        if (pagesList.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            val result = ScanPdfService.saveAllPagesAsJpegs(context, pagesList)
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { files ->
                        com.apusapp.utils.HapticManager.success()
                        onResult(true, "${files.size} pages saved to Pictures/ApusScans")
                    },
                    onFailure = { err ->
                        com.apusapp.utils.HapticManager.error()
                        onResult(false, err.message ?: "Failed to save images")
                    }
                )
            }
        }
    }

    /**
     * Share currently active page as JPEG.
     */
    fun shareCurrentPageAsJpeg(context: Context) {
        val pagesList = _pages.value
        val index = _activePageIndex.value
        val page = pagesList.getOrNull(index) ?: return

        viewModelScope.launch(Dispatchers.IO) {
            val result = ScanPdfService.savePageAsJpeg(context, page, index + 1, pagesList.size)
            result.getOrNull()?.let { file ->
                withContext(Dispatchers.Main) {
                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                        clipData = android.content.ClipData.newRawUri(file.name, uri)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = android.content.Intent.createChooser(intent, "Share Scanned Page")
                    chooser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(chooser)
                }
            }
        }
    }

    fun clearAll() {
        resetState()
    }

    fun resetState() {
        cleanupTempPageFiles()
        _uiState.value = ScanUiState.Idle
        _pages.value = emptyList()
        _activePageIndex.value = 0
        _exportConfig.value = ScanExportConfig(
            fileName = defaultFileName(),
            pageSize = PageSizeOption.A4,
            margin = MarginOption.NO_MARGIN,
            compressionQuality = 85
        )
    }

    private fun cleanupTempPageFiles() {
        _pages.value.forEach { page ->
            try { page.previewImageFile?.delete() } catch (_: Exception) {}
        }
        try { idCardFrontFile?.delete() } catch (_: Exception) {}
        idCardFrontFile = null
    }

    override fun onCleared() {
        super.onCleared()
        cleanupTempPageFiles()
    }

    fun dismissSuccess() {
        _uiState.value = ScanUiState.Idle
    }
}
