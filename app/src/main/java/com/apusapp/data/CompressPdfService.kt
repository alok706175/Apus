package com.apusapp.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.apusapp.data.model.CompressPdfItem
import com.apusapp.data.model.CompressResult
import com.apusapp.data.model.CompressionPreset
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

object CompressPdfService {

    /**
     * Resolves PDF metadata, detects encryption, and extracts a first-page thumbnail.
     */
    suspend fun extractMetadata(
        context: Context,
        uri: Uri,
        password: String? = null,
    ): CompressPdfItem = withContext(Dispatchers.IO) {
        val (fileName, fileSizeBytes) = queryFileDetails(context, uri)
        var pageCount = 0
        var isEncrypted = false
        var isUnlocked = true
        var isCorrupted = false
        var errorMessage: String? = null
        var thumbnail: Bitmap? = null

        try {
            val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
            if (inputStream == null) {
                return@withContext CompressPdfItem(
                    uri = uri,
                    fileName = fileName,
                    fileSizeBytes = fileSizeBytes,
                    pageCount = 0,
                    isCorrupted = true,
                    errorMessage = "Could not open file stream",
                )
            }

            inputStream.use { stream ->
                val document = if (password != null) {
                    PDDocument.load(stream, password)
                } else {
                    PDDocument.load(stream)
                }

                try {
                    if (document.isEncrypted) {
                        isEncrypted = true
                        isUnlocked = password != null
                    }
                    pageCount = document.numberOfPages
                } finally {
                    document.close()
                }
            }
        } catch (e: InvalidPasswordException) {
            isEncrypted = true
            isUnlocked = false
            errorMessage = "Password protected"
        } catch (e: Exception) {
            isCorrupted = true
            errorMessage = e.localizedMessage ?: "Invalid or corrupted PDF file"
        }

        if (!isCorrupted && (!isEncrypted || isUnlocked)) {
            thumbnail = renderFirstPageThumbnail(context, uri, if (isEncrypted) password else null)
        }

        CompressPdfItem(
            uri = uri,
            fileName = fileName,
            fileSizeBytes = fileSizeBytes,
            pageCount = pageCount,
            thumbnail = thumbnail,
            isEncrypted = isEncrypted,
            isUnlocked = !isEncrypted || isUnlocked,
            password = password,
            isCorrupted = isCorrupted,
            errorMessage = errorMessage,
        )
    }

    /**
     * Compresses a single PDF file using scaled rasterization & JPEG stream optimization.
     */
    suspend fun compressFile(
        context: Context,
        item: CompressPdfItem,
        preset: CompressionPreset,
        targetSizeKb: Int? = null,
        customFileName: String? = null,
        onProgress: (step: String, progress: Float) -> Unit,
    ): Result<CompressResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(item.isValid) { "Cannot compress an invalid or locked document." }

            onProgress("Analyzing PDF objects and streams...", 0.10f)

            // Determine dynamic or preset scale and quality
            val (scaleFactor, quality) = if (preset == CompressionPreset.CUSTOM_TARGET && targetSizeKb != null && targetSizeKb > 0) {
                calculateTargetParameters(targetSizeKb, item.pageCount)
            } else {
                Pair(preset.scaleFactor, preset.quality)
            }

            val compressedFileName = if (!customFileName.isNullOrBlank()) {
                if (customFileName.endsWith(".pdf", ignoreCase = true)) customFileName else "$customFileName.pdf"
            } else {
                com.apusapp.utils.FileNamingManager.generateFileName("Compress", item.fileName)
            }
            val tempOutputFile = File(context.cacheDir, "temp_comp_${System.currentTimeMillis()}.pdf")
            val destinationFile = tempOutputFile

            // Step 1: Vector-Preserving Optimization via PDFBox (preserves 100% sharp text, fonts & vector graphics)
            onProgress("Optimizing embedded images while preserving vector text...", 0.25f)
            val vectorOptimizedOk = runCatching {
                val imgQuality = when (preset) {
                    CompressionPreset.HIGH_QUALITY -> 0.88f
                    CompressionPreset.BALANCED -> 0.78f
                    CompressionPreset.EXTREME -> 0.62f
                    CompressionPreset.CUSTOM_TARGET -> quality.coerceIn(0.45f, 0.88f)
                }
                val maxImgDim = when (preset) {
                    CompressionPreset.HIGH_QUALITY -> 2200
                    CompressionPreset.BALANCED -> 1700
                    CompressionPreset.EXTREME -> 1280
                    CompressionPreset.CUSTOM_TARGET -> (1600 * scaleFactor).toInt().coerceIn(800, 2200)
                }

                val stream = context.contentResolver.openInputStream(item.uri)
                    ?: throw IllegalArgumentException("Cannot open stream")
                stream.use { s ->
                    val doc = if (item.isEncrypted && !item.password.isNullOrEmpty()) {
                        PDDocument.load(s, item.password)
                    } else {
                        PDDocument.load(s)
                    }
                    try {
                        if (doc.isEncrypted) {
                            doc.isAllSecurityToBeRemoved = true
                        }
                        val totalPages = doc.numberOfPages.coerceAtLeast(1)
                        val processedImages = HashSet<com.tom_roush.pdfbox.cos.COSBase>()

                        for (pIdx in 0 until doc.numberOfPages) {
                            val progressVal = 0.25f + (0.60f * ((pIdx + 1).toFloat() / totalPages.toFloat()))
                            onProgress("Optimizing page ${pIdx + 1} of $totalPages...", progressVal)
                            val page = doc.getPage(pIdx)
                            val resources = page.resources ?: continue
                            for (name in resources.xObjectNames) {
                                val xobj = runCatching { resources.getXObject(name) }.getOrNull()
                                if (xobj is com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject) {
                                    val cosObj = xobj.cosObject
                                    if (!processedImages.add(cosObj)) continue
                                    if (xobj.isStencil || xobj.width * xobj.height < 120_000) continue
                                    val rawBmp = runCatching { xobj.image }.getOrNull() ?: continue
                                    try {
                                        val w = rawBmp.width
                                        val h = rawBmp.height
                                        val maxSide = maxOf(w, h)
                                        val targetBmp = if (maxSide > maxImgDim) {
                                            val ratio = maxImgDim.toFloat() / maxSide.toFloat()
                                            Bitmap.createScaledBitmap(
                                                rawBmp,
                                                (w * ratio).toInt().coerceAtLeast(1),
                                                (h * ratio).toInt().coerceAtLeast(1),
                                                true
                                            )
                                        } else {
                                            rawBmp
                                        }
                                        val recompressed = JPEGFactory.createFromImage(doc, targetBmp, imgQuality)
                                        if (targetBmp !== rawBmp) targetBmp.recycle()
                                        resources.put(name, recompressed)
                                    } catch (_: Throwable) {
                                    } finally {
                                        if (!rawBmp.isRecycled) rawBmp.recycle()
                                    }
                                }
                            }
                        }

                        onProgress("Writing optimized vector PDF...", 0.90f)
                        FileOutputStream(destinationFile).use { fos ->
                            doc.save(fos)
                        }
                    } finally {
                        doc.close()
                    }
                }
            }.isSuccess

            val needsStrictCustomFallback = vectorOptimizedOk &&
                preset == CompressionPreset.CUSTOM_TARGET &&
                targetSizeKb != null &&
                targetSizeKb > 0 &&
                destinationFile.length() > targetSizeKb * 1024L * 1.15

            if (!vectorOptimizedOk || needsStrictCustomFallback) {
                var tempUnlockedFile: File? = null
                val pfd: ParcelFileDescriptor = if (item.isEncrypted && !item.password.isNullOrEmpty()) {
                    tempUnlockedFile = File(context.cacheDir, "temp_unlocked_${System.currentTimeMillis()}.pdf")
                    val stream = context.contentResolver.openInputStream(item.uri) ?: throw IllegalArgumentException("Cannot open stream")
                    stream.use { s ->
                        val doc = PDDocument.load(s, item.password)
                        try {
                            doc.isAllSecurityToBeRemoved = true
                            FileOutputStream(tempUnlockedFile).use { fos -> doc.save(fos) }
                        } finally {
                            doc.close()
                        }
                    }
                    ParcelFileDescriptor.open(tempUnlockedFile, ParcelFileDescriptor.MODE_READ_ONLY)
                } else {
                    context.contentResolver.openFileDescriptor(item.uri, "r")
                        ?: throw IllegalArgumentException("Cannot open descriptor for ${item.fileName}")
                }

                val targetDoc = PDDocument()
                try {
                    pfd.use { descriptor ->
                        val renderer = PdfRenderer(descriptor)
                        try {
                            val totalPages = renderer.pageCount
                            require(totalPages > 0) { "PDF has no renderable pages." }

                            for (i in 0 until totalPages) {
                                val progressVal = 0.25f + (0.65f * ((i + 1).toFloat() / totalPages.toFloat()))
                                onProgress("Optimizing page ${i + 1} of $totalPages...", progressVal)

                                val page = renderer.openPage(i)
                                try {
                                    val targetWidth = (page.width * scaleFactor).toInt().coerceIn(200, 2800)
                                    val targetHeight = (page.height * scaleFactor).toInt().coerceIn(200, 3200)

                                    val safeBitmap: Bitmap = try {
                                        Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                                    } catch (oom: OutOfMemoryError) {
                                        System.gc()
                                        Bitmap.createBitmap(targetWidth / 2, targetHeight / 2, Bitmap.Config.ARGB_8888)
                                    }
                                    val canvas = android.graphics.Canvas(safeBitmap)
                                    canvas.drawColor(android.graphics.Color.WHITE)
                                    page.render(safeBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                    val pdImage = JPEGFactory.createFromImage(targetDoc, safeBitmap, quality)
                                    val newPage = PDPage(PDRectangle(page.width.toFloat(), page.height.toFloat()))
                                    targetDoc.addPage(newPage)

                                    PDPageContentStream(targetDoc, newPage).use { contentStream ->
                                        contentStream.drawImage(pdImage, 0f, 0f, page.width.toFloat(), page.height.toFloat())
                                    }

                                    safeBitmap.recycle()
                                } finally {
                                    page.close()
                                }
                            }
                        } finally {
                            renderer.close()
                        }
                    }

                    onProgress("Writing optimized PDF...", 0.95f)
                    FileOutputStream(destinationFile).use { fos ->
                        targetDoc.save(fos)
                    }
                } finally {
                    try { targetDoc.close() } catch (_: Exception) {}
                    try { tempUnlockedFile?.delete() } catch (_: Exception) {}
                }
            }

            try {
                var finalSize = destinationFile.length()
                val isAlreadyOptimized = finalSize >= item.fileSizeBytes && item.fileSizeBytes > 0

                if (isAlreadyOptimized) {
                    // Original is already smaller or vector-based. Preserve original content so file doesn't bloat or lose quality.
                    try {
                        context.contentResolver.openInputStream(item.uri)?.use { inStream ->
                            FileOutputStream(destinationFile).use { outStream ->
                                inStream.copyTo(outStream)
                            }
                        }
                    } catch (_: Exception) {}
                }

                val savedFile = com.apusapp.utils.StorageLocationManager.savePdfToStorage(context, destinationFile, compressedFileName)
                destinationFile.delete()
                finalSize = savedFile.length()

                onProgress("Compression complete!", 1.0f)

                CompressResult(
                    originalItem = item,
                    compressedFile = savedFile,
                    originalSizeBytes = item.fileSizeBytes,
                    compressedSizeBytes = finalSize,
                    totalPages = item.pageCount,
                    isAlreadyOptimized = isAlreadyOptimized,
                )
            } finally {
                try { if (destinationFile.exists()) destinationFile.delete() } catch (_: Exception) {}
            }
        }
    }

    private fun calculateTargetParameters(targetKb: Int, totalPages: Int): Pair<Float, Float> {
        val targetBytes = targetKb * 1024L
        val bytesPerPage = targetBytes / maxOf(1, totalPages)

        return when {
            bytesPerPage < 35_000L -> Pair(0.70f, 0.28f) // Extremely compact (~30KB/page)
            bytesPerPage < 75_000L -> Pair(0.90f, 0.45f) // Balanced compact (~60KB/page)
            bytesPerPage < 150_000L -> Pair(1.20f, 0.65f) // Medium (~100KB/page)
            else -> Pair(1.50f, 0.80f) // High quality
        }
    }

    private fun renderFirstPageThumbnail(context: Context, uri: Uri, password: String? = null): Bitmap? {
        var tempUnlockedFile: File? = null
        return try {
            val pfd: ParcelFileDescriptor? = if (!password.isNullOrEmpty()) {
                tempUnlockedFile = File(context.cacheDir, "temp_comp_thumb_${System.currentTimeMillis()}.pdf")
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val doc = PDDocument.load(stream, password)
                    try {
                        doc.isAllSecurityToBeRemoved = true
                        FileOutputStream(tempUnlockedFile).use { fos -> doc.save(fos) }
                    } finally {
                        doc.close()
                    }
                }
                ParcelFileDescriptor.open(tempUnlockedFile, ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")
            }
            if (pfd != null) {
                pfd.use { descriptor ->
                    val renderer = PdfRenderer(descriptor)
                    try {
                        if (renderer.pageCount > 0) {
                            val page = renderer.openPage(0)
                            val targetWidth = 140
                            val targetHeight = (targetWidth * (page.height.toFloat() / page.width.toFloat())).toInt().coerceIn(100, 200)
                            val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            page.close()
                            bitmap
                        } else null
                    } finally {
                        renderer.close()
                    }
                }
            } else null
        } catch (_: Exception) {
            null
        } finally {
            try { tempUnlockedFile?.delete() } catch (_: Exception) {}
        }
    }

    private fun queryFileDetails(context: Context, uri: Uri): Pair<String, Long> {
        var name = "document_${System.currentTimeMillis()}.pdf"
        var size = 0L

        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex != -1) {
                        name = cursor.getString(nameIndex) ?: name
                    }
                    if (sizeIndex != -1) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
        } catch (_: Exception) {}

        return Pair(name, size)
    }
}
