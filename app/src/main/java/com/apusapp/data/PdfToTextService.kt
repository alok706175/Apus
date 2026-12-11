package com.apusapp.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.apusapp.utils.OcrHelper
import com.apusapp.utils.StorageLocationManager
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object PdfToTextService {

    /**
     * Extracts all text from a PDF document.
     * Uses vector PDF text stripping first; if scanned or image-based, automatically
     * falls back to Google ML Kit Optical Character Recognition (OCR) with Hindi & English support.
     * Saves the resulting text file (.txt) to Documents/Apus and returns the text content.
     */
    suspend fun extractAndSaveText(
        context: Context,
        pdfFile: File,
        password: String? = null,
        customBaseName: String? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Result<Pair<File, String>> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress(0.05f, "Opening document...")

            val extractedStringBuilder = StringBuilder()
            var document: PDDocument? = null
            var totalPages: Int

            try {
                document = if (!password.isNullOrBlank()) {
                    PDDocument.load(pdfFile, password)
                } else {
                    PDDocument.load(pdfFile)
                }
                totalPages = document.numberOfPages

                onProgress(0.15f, "Scanning digital text...")
                val stripper = PDFTextStripper()
                for (page in 1..totalPages) {
                    val progress = 0.15f + (0.50f * (page.toFloat() / totalPages))
                    onProgress(progress, "Reading digital page $page of $totalPages...")
                    stripper.startPage = page
                    stripper.endPage = page
                    val pageText = stripper.getText(document).trim()
                    if (pageText.isNotBlank()) {
                        extractedStringBuilder.append("--- Page $page ---\n\n")
                        extractedStringBuilder.append(pageText)
                        extractedStringBuilder.append("\n\n")
                    }
                }
            } catch (e: InvalidPasswordException) {
                throw SecurityException("This PDF is password protected. Unlock it first to extract text.")
            } catch (e: Exception) {
                if (e.message?.contains("password", ignoreCase = true) == true ||
                    e.message?.contains("encrypted", ignoreCase = true) == true
                ) {
                    throw SecurityException("This PDF is password protected. Unlock it first to extract text.")
                }
                // Ignore other PDFBox parse errors and try native renderer OCR
            } finally {
                try { document?.close() } catch (_: Exception) {}
            }

            // If document was scanned or purely image-based (no digital text found), run ML Kit OCR
            val digitalText = extractedStringBuilder.toString().trim()
            if (digitalText.length < 30) {
                extractedStringBuilder.clear()
                onProgress(0.65f, "Image document detected. Starting ML Kit OCR...")
                var pfd: ParcelFileDescriptor? = null
                var renderer: PdfRenderer? = null
                try {
                    pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    renderer = PdfRenderer(pfd)
                    val ocrPages = renderer.pageCount
                    for (i in 0 until ocrPages) {
                        val progress = 0.65f + (0.30f * ((i + 1).toFloat() / ocrPages))
                        onProgress(progress, "AI OCR reading page ${i + 1} of $ocrPages...")
                        val page = renderer.openPage(i)
                        var bitmap: Bitmap? = null
                        try {
                            // Cap resolution to avoid OOM on large pages while keeping crisp OCR accuracy
                            val targetWidth = (page.width * 2.0f).toInt().coerceIn(400, 1800)
                            val targetHeight = ((page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)) * targetWidth)
                                .toInt().coerceIn(400, 2600)
                            val safeBitmap: Bitmap = try {
                                Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                            } catch (_: OutOfMemoryError) {
                                System.gc()
                                Bitmap.createBitmap(targetWidth / 2, targetHeight / 2, Bitmap.Config.ARGB_8888)
                            }
                            bitmap = safeBitmap
                            safeBitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(safeBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val ocrText = OcrHelper.extractTextFromBitmap(safeBitmap).getOrDefault("")
                            if (ocrText.isNotBlank()) {
                                extractedStringBuilder.append("--- Page ${i + 1} (OCR) ---\n\n")
                                extractedStringBuilder.append(ocrText.trim())
                                extractedStringBuilder.append("\n\n")
                            }
                        } finally {
                            try { bitmap?.recycle() } catch (_: Exception) {}
                            page.close()
                        }
                    }
                } finally {
                    try { renderer?.close() } catch (_: Exception) {}
                    try { pfd?.close() } catch (_: Exception) {}
                }
            }

            onProgress(0.96f, "Saving text document...")
            val finalContent = extractedStringBuilder.toString().trim()
            val textToSave = if (finalContent.isNotBlank()) finalContent else "No readable text detected in document."

            val baseName = customBaseName?.takeIf { it.isNotBlank() } ?: pdfFile.nameWithoutExtension
            val outputFileName = "${baseName}_extracted_text_${System.currentTimeMillis()}.txt"

            // Save to Documents/Apus and clean up intermediate cache file
            val tempTextFile = File(context.cacheDir, outputFileName)
            val finalSavedFile = try {
                tempTextFile.writeText(textToSave, Charsets.UTF_8)
                StorageLocationManager.savePdfToStorage(
                    context = context,
                    sourceFile = tempTextFile,
                    outputFileName = outputFileName
                )
            } finally {
                try { tempTextFile.delete() } catch (_: Exception) {}
            }

            onProgress(1.0f, "Completed!")
            Pair(finalSavedFile, textToSave)
        }
    }
}
