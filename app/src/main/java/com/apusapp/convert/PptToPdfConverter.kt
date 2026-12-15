package com.apusapp.convert

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import com.apusapp.data.MergePdfService
import com.apusapp.ppt.*
import com.apusapp.utils.StorageLocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

enum class PptPdfScope {
    ALL_SLIDES,
    SELECTED_SLIDE,
    SLIDE_RANGE
}

data class PptPdfExportConfig(
    val scope: PptPdfScope = PptPdfScope.ALL_SLIDES,
    val selectedSlideIndex: Int = 0,
    val slideRange: String = "",
    val landscape: Boolean = true,
    val fitSlideToPage: Boolean = true,
    val marginPt: Float = 24f,
    val includeSlideNumbers: Boolean = true,
    val includeBackground: Boolean = true
)

data class PptToPdfResult(
    val outputFile: File,
    val pageCount: Int
)

/**
 * Offline PowerPoint (.ppt / .pptx) -> Vector PDF converter using Android PdfDocument.
 * Preserves slide backgrounds, gradients, positioned text boxes, shapes, tables, images,
 * and slide numbers, generating one PDF page per exported slide.
 */
object PptToPdfConverter {

    suspend fun convertPptToPdf(
        context: Context,
        pptFile: File,
        config: PptPdfExportConfig = PptPdfExportConfig(),
        customFileName: String? = null,
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): Result<PptToPdfResult> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress("Parsing presentation...", 0.10f)
            val model = PptPresentationRepository.loadPresentation(pptFile).getOrThrow()
            convertPresentationToPdf(context, model, config, customFileName, onProgress).getOrThrow()
        }
    }

    suspend fun convertPresentationToPdf(
        context: Context,
        model: PptPresentationModel,
        config: PptPdfExportConfig = PptPdfExportConfig(),
        customFileName: String? = null,
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): Result<PptToPdfResult> = withContext(Dispatchers.IO) {
        runCatching {
            val pageW = if (config.landscape) 842 else 595
            val pageH = if (config.landscape) 595 else 842
            val margin = config.marginPt.coerceIn(12f, 64f)

            val targetIndices = when (config.scope) {
                PptPdfScope.ALL_SLIDES -> model.slides.indices.toList()
                PptPdfScope.SELECTED_SLIDE -> listOf(config.selectedSlideIndex.coerceIn(0, (model.slides.size - 1).coerceAtLeast(0)))
                PptPdfScope.SLIDE_RANGE -> MergePdfService.parsePageRange(config.slideRange, model.slides.size)
            }.ifEmpty { model.slides.indices.toList() }

            val pdfDoc = PdfDocument()
            val slideRatio = model.slideWidthPt / model.slideHeightPt.coerceAtLeast(1f)
            val availW = (pageW - margin * 2).coerceAtLeast(100f)
            val availH = (pageH - margin * 2 - if (config.includeSlideNumbers) 18f else 0f).coerceAtLeast(100f)

            val drawW: Float
            val drawH: Float
            if (availW / availH > slideRatio) {
                drawH = availH
                drawW = availH * slideRatio
            } else {
                drawW = availW
                drawH = availW / slideRatio
            }
            val originX = (pageW - drawW) / 2f
            val originY = (pageH - drawH) / 2f

            try {
                targetIndices.forEachIndexed { outIdx, sIdx ->
                    coroutineContext.ensureActive()
                    val slide = model.slides.getOrNull(sIdx) ?: return@forEachIndexed
                    onProgress("Rendering slide ${sIdx + 1}...", 0.15f + 0.72f * ((outIdx + 1).toFloat() / targetIndices.size))

                    val page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, outIdx + 1).create())
                    val canvas = page.canvas
                    drawSlideOnCanvas(canvas, slide, originX, originY, drawW, drawH, config.includeBackground)

                    if (config.includeSlideNumbers) {
                        val numPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.parseColor("#6B7280")
                            textSize = 9.5f
                        }
                        val label = "Slide ${sIdx + 1} / ${model.slides.size}"
                        val lw = numPaint.measureText(label)
                        canvas.drawText(label, pageW - margin - lw, pageH - margin * 0.45f, numPaint)
                    }
                    pdfDoc.finishPage(page)
                }

                onProgress("Saving PDF...", 0.92f)
                val baseName = if (!customFileName.isNullOrBlank()) {
                    customFileName.removeSuffix(".pdf")
                } else {
                    model.title.ifBlank { "Presentation_PDF" }
                }
                val tempPdf = File(context.cacheDir, "${baseName}_${System.currentTimeMillis()}.pdf")
                FileOutputStream(tempPdf).use { fos -> pdfDoc.writeTo(fos) }

                val savedFile = StorageLocationManager.saveDocumentToStorage(
                    context = context,
                    sourceFile = tempPdf,
                    outputFileName = "$baseName.pdf",
                    extension = "pdf",
                    mimeType = "application/pdf"
                )
                try { tempPdf.delete() } catch (_: Exception) {}

                onProgress("Conversion Complete!", 1.0f)
                PptToPdfResult(outputFile = savedFile, pageCount = targetIndices.size)
            } finally {
                pdfDoc.close()
            }
        }
    }

    fun drawSlideOnCanvas(
        canvas: Canvas,
        slide: PptSlideModel,
        originX: Float,
        originY: Float,
        drawW: Float,
        drawH: Float,
        includeBackground: Boolean = true
    ) {
        val slideRect = RectF(originX, originY, originX + drawW, originY + drawH)
        if (includeBackground) {
            if (slide.backgroundImageBytes != null) {
                val bgBmp = BitmapFactory.decodeByteArray(slide.backgroundImageBytes, 0, slide.backgroundImageBytes.size)
                if (bgBmp != null) {
                    canvas.drawBitmap(bgBmp, null, slideRect, Paint(Paint.FILTER_BITMAP_FLAG))
                    bgBmp.recycle()
                }
            } else if (slide.gradientEndColorArgb != null) {
                val gradPaint = Paint().apply {
                    shader = LinearGradient(
                        originX, originY, originX + drawW, originY + drawH,
                        slide.backgroundColorArgb.toInt(),
                        slide.gradientEndColorArgb.toInt(),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(slideRect, gradPaint)
            } else {
                val bgPaint = Paint().apply {
                    color = slide.backgroundColorArgb.toInt()
                    style = Paint.Style.FILL
                }
                canvas.drawRect(slideRect, bgPaint)
            }
        } else {
            val whitePaint = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
            canvas.drawRect(slideRect, whitePaint)
        }

        val borderPaint = Paint().apply {
            color = Color.parseColor("#E2E8F0")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        canvas.drawRect(slideRect, borderPaint)

        slide.elements.forEach { el ->
            val l = originX + el.normLeft * drawW
            val t = originY + el.normTop * drawH
            val r = originX + el.normRight * drawW
            val b = originY + el.normBottom * drawH
            val rect = RectF(l, t, r, b)

            when (el) {
                is PptSlideElement.ShapeElement -> {
                    el.fillColorArgb?.let { fill ->
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill.toInt(); style = Paint.Style.FILL }
                        when (el.shapeType) {
                            PptShapeType.OVAL -> canvas.drawOval(rect, p)
                            PptShapeType.ROUNDED_RECT -> canvas.drawRoundRect(rect, 12f, 12f, p)
                            else -> canvas.drawRect(rect, p)
                        }
                    }
                    el.borderColorArgb?.let { stroke ->
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.5f }
                        when (el.shapeType) {
                            PptShapeType.OVAL -> canvas.drawOval(rect, p)
                            PptShapeType.ROUNDED_RECT -> canvas.drawRoundRect(rect, 12f, 12f, p)
                            PptShapeType.LINE -> canvas.drawLine(l, t, r, b, p)
                            else -> canvas.drawRect(rect, p)
                        }
                    }
                }

                is PptSlideElement.ImageElement -> {
                    val bmp = BitmapFactory.decodeByteArray(el.imageBytes, 0, el.imageBytes.size)
                    if (bmp != null) {
                        canvas.drawBitmap(bmp, null, rect, Paint(Paint.FILTER_BITMAP_FLAG))
                        bmp.recycle()
                    }
                }

                is PptSlideElement.TextBox -> {
                    el.fillColorArgb?.let { fill ->
                        val p = Paint().apply { color = fill.toInt(); style = Paint.Style.FILL }
                        canvas.drawRect(rect, p)
                    }
                    val boxW = (r - l).toInt().coerceAtLeast(30)
                    var yCur = t + 2f
                    val scaleFactor = drawW / 960f
                    el.paragraphs.forEachIndexed { pIdx, para ->
                        val ssb = SpannableStringBuilder()
                        if (para.isBullet) ssb.append("• ")
                        else if (para.isNumbered) ssb.append("${pIdx + 1}. ")
                        para.runs.forEach { run ->
                            val start = ssb.length
                            ssb.append(run.text)
                            val end = ssb.length
                            if (end > start) {
                                val st = when {
                                    run.isBold && run.isItalic -> Typeface.BOLD_ITALIC
                                    run.isBold -> Typeface.BOLD
                                    run.isItalic -> Typeface.ITALIC
                                    else -> Typeface.NORMAL
                                }
                                ssb.setSpan(StyleSpan(st), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                val px = (run.fontSizeSp * scaleFactor).toInt().coerceIn(7, 42)
                                ssb.setSpan(AbsoluteSizeSpan(px, false), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                ssb.setSpan(ForegroundColorSpan(run.colorArgb.toInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111827") }
                        val align = when (para.alignment) {
                            PptAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                            PptAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                            PptAlignment.LEFT -> Layout.Alignment.ALIGN_NORMAL
                        }
                        val layout = StaticLayout.Builder.obtain(ssb, 0, ssb.length, tp, boxW)
                            .setAlignment(align)
                            .setIncludePad(false)
                            .build()
                        if (yCur < b) {
                            canvas.save()
                            canvas.translate(l, yCur)
                            layout.draw(canvas)
                            canvas.restore()
                            yCur += layout.height + 3f
                        }
                    }
                }

                is PptSlideElement.TableElement -> {
                    val rows = el.rows.size.coerceAtLeast(1)
                    val cols = el.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                    val cw = (r - l) / cols
                    val rh = (b - t) / rows
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111827"); textSize = 9f }
                    el.rows.forEachIndexed { rIdx, row ->
                        for (cIdx in 0 until cols) {
                            val cl = l + cIdx * cw
                            val ct = t + rIdx * rh
                            canvas.drawRect(cl, ct, cl + cw, ct + rh, borderPaint)
                            val txt = row.getOrNull(cIdx).orEmpty()
                            if (txt.isNotEmpty()) {
                                canvas.drawText(txt.take(24), cl + 4f, ct + rh * 0.65f, tp)
                            }
                        }
                    }
                }

                is PptSlideElement.ChartElement -> {
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B"); textSize = 10f }
                    canvas.drawRect(rect, borderPaint)
                    canvas.drawText(el.title.ifBlank { "Chart" }, l + 6f, t + 14f, tp)
                }

                is PptSlideElement.FallbackElement -> {
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#475569"); textSize = 9f }
                    canvas.drawRect(rect, borderPaint)
                    canvas.drawText("${el.title}: ${el.detail}".take(40), l + 6f, t + 14f, tp)
                }
            }
        }
    }
}
