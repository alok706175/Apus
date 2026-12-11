package com.apusapp.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apusapp.data.CompressPdfService
import com.apusapp.data.model.CompressPdfItem
import com.apusapp.data.model.CompressResult
import com.apusapp.data.model.CompressUiState
import com.apusapp.data.model.CompressionPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class CompressPdfViewModel : ViewModel() {

    private val _items = MutableStateFlow<List<CompressPdfItem>>(emptyList())
    val items: StateFlow<List<CompressPdfItem>> = _items.asStateFlow()

    private val _selectedPreset = MutableStateFlow(CompressionPreset.BALANCED)
    val selectedPreset: StateFlow<CompressionPreset> = _selectedPreset.asStateFlow()

    private val _targetSizeValue = MutableStateFlow("")
    val targetSizeValue: StateFlow<String> = _targetSizeValue.asStateFlow()

    private val _targetSizeUnit = MutableStateFlow("KB") // "Bytes", "KB", "MB"
    val targetSizeUnit: StateFlow<String> = _targetSizeUnit.asStateFlow()

    private val _uiState = MutableStateFlow<CompressUiState>(CompressUiState.Idle)
    val uiState: StateFlow<CompressUiState> = _uiState.asStateFlow()

    private val _outputFileName = MutableStateFlow(com.apusapp.utils.FileNamingManager.generateFileName("Compressed"))
    val outputFileName: StateFlow<String> = _outputFileName.asStateFlow()

    fun setOutputFileName(name: String) {
        _outputFileName.value = name
    }

    fun addUris(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return

        viewModelScope.launch {
            _uiState.value = CompressUiState.LoadingMetadata(0, uris.size)
            val currentList = _items.value.toMutableList()

            for ((index, uri) in uris.withIndex()) {
                _uiState.value = CompressUiState.LoadingMetadata(index + 1, uris.size)
                val item = CompressPdfService.extractMetadata(context, uri)
                currentList.add(item)
            }

            _items.value = currentList
            _uiState.value = CompressUiState.Idle
        }
    }

    fun removeItem(id: String) {
        _items.value.find { it.id == id }?.let { item ->
            try { item.thumbnail?.recycle() } catch (_: Exception) {}
        }
        _items.value = _items.value.filter { it.id != id }
    }

    fun clearAll() {
        _items.value.forEach { try { it.thumbnail?.recycle() } catch (_: Exception) {} }
        _items.value = emptyList()
        _uiState.value = CompressUiState.Idle
    }

    fun selectPreset(preset: CompressionPreset) {
        _selectedPreset.value = preset
    }

    fun setTargetSizeValue(sizeText: String) {
        _targetSizeValue.value = sizeText.filter { it.isDigit() }
    }

    fun setTargetSizeUnit(unit: String) {
        _targetSizeUnit.value = unit
    }

    fun unlockItem(context: Context, id: String, password: String) {
        val target = _items.value.find { it.id == id } ?: return
        viewModelScope.launch {
            val updated = CompressPdfService.extractMetadata(context, target.uri, password)
            _items.value = _items.value.map { if (it.id == id) updated else it }
        }
    }

    fun startCompression(context: Context, customFileName: String? = _outputFileName.value) {
        val validItems = _items.value.filter { it.isValid }
        if (validItems.isEmpty()) {
            _uiState.value = CompressUiState.Error("Please select at least 1 valid PDF document to compress.")
            return
        }

        val preset = _selectedPreset.value
        val targetKb = if (preset == CompressionPreset.CUSTOM_TARGET) {
            val rawValue = _targetSizeValue.value.toIntOrNull()
            if (rawValue == null || rawValue <= 0) {
                _uiState.value = CompressUiState.Error("Please enter a valid target file size greater than 0.")
                return
            }
            when (_targetSizeUnit.value) {
                "Bytes" -> maxOf(1, (rawValue + 1023) / 1024)
                "MB" -> rawValue * 1024
                else -> rawValue // KB
            }
        } else {
            200
        }

        viewModelScope.launch {
            _uiState.value = CompressUiState.Processing("Initializing compression engine...", 0.05f)
            val results = mutableListOf<CompressResult>()

            for ((index, item) in validItems.withIndex()) {
                val baseProgress = (index.toFloat() / validItems.size.toFloat())
                val result = CompressPdfService.compressFile(
                    context = context,
                    item = item,
                    preset = preset,
                    targetSizeKb = targetKb,
                    customFileName = if (validItems.size == 1) customFileName else null,
                    onProgress = { step, progress ->
                        val combinedProgress = (baseProgress + (progress / validItems.size.toFloat())).coerceIn(0f, 1f)
                        _uiState.value = CompressUiState.Processing(step, combinedProgress)
                    }
                )

                result.onSuccess {
                    results.add(it)
                }.onFailure { error ->
                    _uiState.value = CompressUiState.Error(error.localizedMessage ?: "Failed to compress '${item.fileName}'")
                    return@launch
                }
            }

            _uiState.value = CompressUiState.Success(results)
            val firstFile = results.firstOrNull()?.compressedFile
            val notifMsg = if (results.size == 1) {
                val r = results[0]
                "${r.originalItem.fileName} reduced by ${r.reductionPercent}%"
            } else {
                "${results.size} files compressed successfully"
            }
            com.apusapp.utils.NotificationHelper.showOperationCompleteNotification(
                context = context,
                title = "PDF Compression Complete",
                message = notifMsg,
                file = firstFile
            )
        }
    }

    fun resetCompression() {
        _items.value.forEach { try { it.thumbnail?.recycle() } catch (_: Exception) {} }
        _uiState.value = CompressUiState.Idle
        _items.value = emptyList()
        _selectedPreset.value = CompressionPreset.BALANCED
        _outputFileName.value = com.apusapp.utils.FileNamingManager.generateFileName("Compressed")
    }

    override fun onCleared() {
        super.onCleared()
        _items.value.forEach { try { it.thumbnail?.recycle() } catch (_: Exception) {} }
    }

    fun dismissState() {
        _uiState.value = CompressUiState.Idle
    }
}
