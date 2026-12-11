package com.apusapp.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.apusapp.pdf.parser.PDFTextExtractor
import com.apusapp.pdf.parser.PdfPositionedRun
import com.apusapp.utils.OcrHelper
import com.apusapp.utils.StorageLocationManager
import com.apusapp.word.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.coroutineContext

data class PdfToWordResult(
    val outputFile: File,
    val pageCount: Int,
    val textPagesCount: Int,
    val ocrPagesCount: Int,
    val qualitySummary: String
)

/**
 * Offline PDF -> DOCX converter.
 * Automatically detects text-based pages (preserving headings, bold/italic, alignment, lists & images)
 * and scanned/image-only pages (running Google ML Kit OCR to reconstruct editable DOCX paragraphs).
 */
object PdfToWordConverter {

    const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    suspend fun convertPdfToDocx(
        context: Context,
        pdfFile: File,
        password: String? = null,
        customFileName: String? = null,
        preserveImages: Boolean = true,
        onProgress: (step: String, progress: Float) -> Unit = { _, _ -> }
    ): Result<PdfToWordResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(pdfFile.exists() && pdfFile.length() > 0L) { "PDF file not found." }
            onProgress("Inspecting PDF structure...", 0.05f)

            var tempUnlocked: File? = null
            val blocks = mutableListOf<WordBlock>()
            val pageCount: Int
            var textPages = 0
            var ocrPages = 0
            val pageWidthPt: Float
            val pageHeightPt: Float

            val doc = if (!password.isNullOrEmpty()) {
                PDDocument.load(pdfFile, password)
            } else {
                PDDocument.load(pdfFile)
            }

            try {
                if (doc.isEncrypted) {
                    doc.isAllSecurityToBeRemoved = true
                    tempUnlocked = File(context.cacheDir, "p2w_unlocked_${System.currentTimeMillis()}.pdf")
                    doc.save(tempUnlocked)
                }

                pageCount = doc.numberOfPages
                require(pageCount > 0) { "PDF contains no pages." }

                val firstPage = doc.getPage(0)
                pageWidthPt = firstPage.mediaBox.width.coerceIn(300f, 1200f)
                pageHeightPt = firstPage.mediaBox.height.coerceIn(300f, 1600f)

                val renderSourceFile = tempUnlocked ?: pdfFile
                var pfd: ParcelFileDescriptor? = null
                var renderer: PdfRenderer? = null

                try {
                    for (pIdx in 0 until pageCount) {
                        coroutineContext.ensureActive()
                        val progress = 0.08f + (0.78f * ((pIdx + 1).toFloat() / pageCount.toFloat()))
                        onProgress("Converting page ${pIdx + 1} of $pageCount...", progress)

                        if (pIdx > 0) {
                            blocks.add(WordBlock.PageBreak())
                        }

                        val runs = PDFTextExtractor.extractPositionedRuns(doc, pIdx)
                        val totalChars = runs.sumOf { it.text.trim().length }

                        if (totalChars >= 15) {
                            textPages++
                            blocks.addAll(reconstructBlocksFromRuns(runs))

                            if (preserveImages) {
                                val page = doc.getPage(pIdx)
                                extractPageImages(page, maxImages = 4).forEach { imgBlock ->
                                    blocks.add(imgBlock)
                                }
                            }
                        } else {
                            // Scanned / Image-based page -> render high-res & run ML Kit OCR
                            ocrPages++
                            onProgress("Running OCR on scanned page ${pIdx + 1} of $pageCount...", progress)
                            if (renderer == null) {
                                pfd = ParcelFileDescriptor.open(renderSourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
                                renderer = PdfRenderer(pfd)
                            }
                            if (pIdx < renderer.pageCount) {
                                val rPage = renderer.openPage(pIdx)
                                try {
                                    val targetW = (rPage.width * 2.0f).toInt().coerceIn(800, 2200)
                                    val targetH = (rPage.height * 2.0f).toInt().coerceIn(800, 3000)
                                    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                                    bmp.eraseColor(android.graphics.Color.WHITE)
                                    rPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                    val ocrText = OcrHelper.extractTextFromBitmap(bmp).getOrDefault("").trim()
                                    if (ocrText.isNotEmpty()) {
                                        ocrText.split(Regex("\\n\\s*\\n")).forEach { paraChunk ->
                                            val cleaned = paraChunk.replace(Regex("\\s+"), " ").trim()
                                            if (cleaned.isNotEmpty()) {
                                                blocks.add(
                                                    WordBlock.Paragraph(
                                                        runs = listOf(WordTextRun(text = cleaned, fontSizeSp = 12f)),
                                                        spaceAfterPt = 8f
                                                    )
                                                )
                                            }
                                        }
                                    }

                                    // Preserve original scanned image if OCR text is sparse or preserveImages is enabled on image-only pages
                                    if (ocrText.length < 25) {
                                        val baos = ByteArrayOutputStream()
                                        bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
                                        val maxW = 440f
                                        val scale = maxW / targetW.toFloat()
                                        blocks.add(
                                            WordBlock.Image(
                                                imageBytes = baos.toByteArray(),
                                                extension = "jpg",
                                                widthPt = maxW,
                                                heightPt = targetH * scale
                                            )
                                        )
                                    }
                                    bmp.recycle()
                                } finally {
                                    rPage.close()
                                }
                            }
                        }
                    }
                } finally {
                    try { renderer?.close() } catch (_: Exception) {}
                    try { pfd?.close() } catch (_: Exception) {}
                }
            } finally {
                try { doc.close() } catch (_: Exception) {}
                try { tempUnlocked?.delete() } catch (_: Exception) {}
            }

            if (blocks.isEmpty()) {
                blocks.add(
                    WordBlock.Paragraph(
                        runs = listOf(WordTextRun(text = "(No extractable text or images found in document)"))
                    )
                )
            }

            onProgress("Building DOCX file...", 0.90f)
            val baseName = if (!customFileName.isNullOrBlank()) {
                customFileName.removeSuffix(".docx").removeSuffix(".doc")
            } else {
                pdfFile.nameWithoutExtension
            }
            val tempDocx = File(context.cacheDir, "${baseName}_${System.currentTimeMillis()}.docx")
            val model = WordDocumentModel(
                title = baseName,
                blocks = blocks,
                pageWidthPt = pageWidthPt,
                pageHeightPt = pageHeightPt
            )
            DocxWriter.writeDocx(model, tempDocx).getOrThrow()

            onProgress("Saving to storage...", 0.96f)
            val savedFile = StorageLocationManager.saveDocumentToStorage(
                context = context,
                sourceFile = tempDocx,
                outputFileName = "$baseName.docx",
                extension = "docx",
                mimeType = DOCX_MIME
            )
            try { tempDocx.delete() } catch (_: Exception) {}

            val qualitySummary = when {
                ocrPages == 0 -> "High Fidelity (Text, styles & layout reconstructed)"
                textPages == 0 -> "OCR Reconstructed ($ocrPages scanned page${if (ocrPages == 1) "" else "s"})"
                else -> "Hybrid ($textPages text page(s) + $ocrPages OCR page(s))"
            }
            onProgress("Conversion Complete!", 1.0f)

            PdfToWordResult(
                outputFile = savedFile,
                pageCount = pageCount,
                textPagesCount = textPages,
                ocrPagesCount = ocrPages,
                qualitySummary = qualitySummary
            )
        }
    }

    private fun reconstructBlocksFromRuns(runs: List<PdfPositionedRun>): List<WordBlock> {
        if (runs.isEmpty()) return emptyList()
        val sorted = runs.sortedWith(compareBy({ (it.normTop * 100f).toInt() }, { it.normLeft }))
        val lines = mutableListOf<MutableList<PdfPositionedRun>>()
        for (r in sorted) {
            val lastLine = lines.lastOrNull()
            if (lastLine == null) {
                lines.add(mutableListOf(r))
            } else {
                val ref = lastLine.first()
                val sameLine = kotlin.math.abs(r.normTop - ref.normTop) < 0.015f
                if (sameLine) {
                    lastLine.add(r)
                } else {
                    lines.add(mutableListOf(r))
                }
            }
        }

        val result = mutableListOf<WordBlock>()
        for (line in lines) {
            line.sortBy { it.normLeft }
            val first = line.first()
            val last = line.last()
            val lineText = line.joinToString(" ") { it.text.trim() }.trim()
            if (lineText.isEmpty()) continue

            val center = (first.normLeft + last.normRight) / 2f
            val alignment = when {
                first.normLeft > 0.16f && (1f - last.normRight) > 0.16f && kotlin.math.abs(center - 0.5f) < 0.09f -> WordAlignment.CENTER
                first.normLeft > 0.55f && last.normRight > 0.80f -> WordAlignment.RIGHT
                else -> WordAlignment.LEFT
            }

            val trimmedLower = lineText
            var listType = WordListType.NONE
            var cleanedFirst = line.first().text.trim()
            if (trimmedLower.startsWith("•") || trimmedLower.startsWith("- ") || trimmedLower.startsWith("* ")) {
                listType = WordListType.BULLET
                cleanedFirst = cleanedFirst.removePrefix("•").removePrefix("-").removePrefix("*").trimStart()
            } else if (Regex("^\\d+[.)]\\s+.*").matches(trimmedLower)) {
                listType = WordListType.NUMBERED
                cleanedFirst = cleanedFirst.replaceFirst(Regex("^\\d+[.)]\\s+"), "")
            }

            val avgFont = line.map { it.fontSizePt }.average().toFloat().coerceIn(8f, 32f)
            val allBold = line.all { it.isBold }
            val headingLevel = when {
                avgFont >= 19f -> 1
                avgFont >= 15.5f && allBold -> 2
                avgFont >= 13.5f && allBold -> 3
                else -> 0
            }

            val wordRuns = line.mapIndexed { idx, r ->
                val txt = if (idx == 0) cleanedFirst else r.text.trim()
                val spaceSuffix = if (idx < line.lastIndex) " " else ""
                WordTextRun(
                    text = txt + spaceSuffix,
                    isBold = r.isBold,
                    isItalic = r.isItalic,
                    fontSizeSp = r.fontSizePt.coerceIn(9f, 32f)
                )
            }.filter { it.text.isNotEmpty() }

            if (wordRuns.isNotEmpty()) {
                result.add(
                    WordBlock.Paragraph(
                        runs = wordRuns,
                        alignment = alignment,
                        headingLevel = headingLevel,
                        listType = listType,
                        spaceAfterPt = if (headingLevel > 0) 8f else 5f
                    )
                )
            }
        }
        return result
    }

    private fun extractPageImages(page: com.tom_roush.pdfbox.pdmodel.PDPage, maxImages: Int): List<WordBlock.Image> {
        val images = mutableListOf<WordBlock.Image>()
        val resources = page.resources ?: return images
        for (name in resources.xObjectNames) {
            if (images.size >= maxImages) break
            val xobj = runCatching { resources.getXObject(name) }.getOrNull()
            if (xobj is PDImageXObject && !xobj.isStencil && xobj.width >= 60 && xobj.height >= 60) {
                val bmp = runCatching { xobj.image }.getOrNull() ?: continue
                try {
                    val baos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, baos)
                    val maxW = 420f
                    val scale = if (bmp.width > maxW) maxW / bmp.width.toFloat() else 1f
                    images.add(
                        WordBlock.Image(
                            imageBytes = baos.toByteArray(),
                            extension = "png",
                            widthPt = bmp.width * scale,
                            heightPt = bmp.height * scale
                        )
                    )
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
        }
        return images
    }
}
