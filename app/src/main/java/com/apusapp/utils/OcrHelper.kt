package com.apusapp.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object OcrHelper {

    /**
     * Extracts text using ML Kit with multi-language Devanagari (Hindi) and Latin (English) support.
     */
    suspend fun extractTextFromImage(context: Context, imageFile: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val recognizer = try {
                TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            } catch (_: Exception) {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }
            val image = InputImage.fromFilePath(context, Uri.fromFile(imageFile))

            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { runCatching { recognizer.close() } }
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        recognizer.close()
                        val text = visionText.text.trim()
                        if (continuation.isActive) {
                            continuation.resume(if (text.isEmpty()) "No readable text detected in this page." else text)
                        }
                    }
                    .addOnFailureListener { exception ->
                        recognizer.close()
                        if (continuation.isActive) {
                            continuation.resumeWithException(exception)
                        }
                    }
            }
        }
    }

    /**
     * Extracts text directly from an in-memory Bitmap using ML Kit OCR.
     */
    suspend fun extractTextFromBitmap(bitmap: Bitmap): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val recognizer = try {
                TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            } catch (_: Exception) {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { runCatching { recognizer.close() } }
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        recognizer.close()
                        if (continuation.isActive) {
                            continuation.resume(visionText.text.trim())
                        }
                    }
                    .addOnFailureListener { exception ->
                        recognizer.close()
                        if (continuation.isActive) {
                            continuation.resumeWithException(exception)
                        }
                    }
            }
        }
    }

    /**
     * Renders PDF pages and extracts text from all pages using ML Kit OCR.
     */
    suspend fun extractTextFromPdf(@Suppress("UNUSED_PARAMETER") context: Context, pdfFile: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val recognizer = try {
                TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            } catch (_: Exception) {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }
            val sb = StringBuilder()
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                for (i in 0 until renderer.pageCount) {
                    ensureActive()
                    val page = renderer.openPage(i)
                    val bitmap = try {
                        val width = 1200.coerceAtLeast(page.width)
                        val height = ((page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)) * width).toInt().coerceIn(200, 2400)
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    } finally {
                        page.close()
                    }
                    try {
                        val inputImage = InputImage.fromBitmap(bitmap, 0)
                        val pageText = suspendCancellableCoroutine<String> { cont ->
                            recognizer.process(inputImage)
                                .addOnSuccessListener { visionText -> cont.resume(visionText.text.trim()) }
                                .addOnFailureListener { e -> cont.resumeWithException(e) }
                        }
                        if (pageText.isNotBlank()) {
                            if (sb.isNotEmpty()) sb.append("\n\n")
                            sb.append(pageText)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            } finally {
                try { recognizer.close() } catch (_: Exception) {}
                try { renderer?.close() } catch (_: Exception) {}
                try { pfd?.close() } catch (_: Exception) {}
            }
            sb.toString().trim()
        }
    }
}
