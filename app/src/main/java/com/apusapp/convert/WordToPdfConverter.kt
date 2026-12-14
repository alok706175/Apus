package com.apusapp.convert

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.*
import android.text.style.*
import com.apusapp.utils.StorageLocationManager
import com.apusapp.word.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

data class WordToPdfResult(
    val outputFile: File,
    val pageCount: Int
)

/**
 * Offline Word (.doc / .docx) -> Vector PDF converter using Android PdfDocument + StaticLayout.
 * Preserves Unicode/Hindi text, fonts, sizes, bold/italic/underline/strike, alignment,
 * lists, bordered tables, embedded images, headers, footers, page numbers, and page breaks.
 */
object WordToPdfConverter {

    suspend fun convertWordToPdf(
        context: Context,
        wordFile: File,
        customFileName: String? = null,
        onProgress: (step: String, progress: Float) -> Unit = { _, _ -> }
    ): Result<WordToPdfResult> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress("Parsing Word document...", 0.12f)
            val model = WordDocumentRepository.loadWordDocument(wordFile).getOrThrow()
            convertModelToPdf(context, model, customFileName, onProgress).getOrThrow()
        }
    }

    suspend fun convertModelToPdf(
        context: Context,
        model: WordDocumentModel,
        customFileName: String? = null,
        onProgress: (step: String, progress: Float) -> Unit = { _, _ -> },
        saveToStorage: Boolean = true
    ): Result<WordToPdfResult> = withContext(Dispatchers.IO) {
        runCatching {
            val pageW = model.pageWidthPt.toInt().coerceIn(360, 1200)
            val pageH = model.pageHeightPt.toInt().coerceIn(480, 1600)
            val ml = model.marginLeftPt.coerceIn(24f, 100f)
            val mr = model.marginRightPt.coerceIn(24f, 100f)
            val mt = model.marginTopPt.coerceIn(32f, 110f)
            val mb = model.marginBottomPt.coerceIn(32f, 110f)
            val contentW = (pageW - ml - mr).coerceAtLeast(160f)

            val pdfDoc = PdfDocument()
            var pageNum = 1
            var currentPage = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            var canvas = currentPage.canvas
            var cursorY = mt

            fun drawHeaderFooter(c: Canvas, pNum: Int) {
                val hfPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#6B7280")
                    textSize = 9f
                }
                if (model.headerText.isNotBlank()) {
                    c.drawText(model.headerText, ml, mt * 0.55f, hfPaint)
                }
                val footerLeft = model.footerText
                if (footerLeft.isNotBlank()) {
                    c.drawText(footerLeft, ml, pageH - mb * 0.4f, hfPaint)
                }
                val pageStr = "Page $pNum"
                val w = hfPaint.measureText(pageStr)
                c.drawText(pageStr, pageW - mr - w, pageH - mb * 0.4f, hfPaint)
            }

            fun startNewPage() {
                drawHeaderFooter(canvas, pageNum)
                pdfDoc.finishPage(currentPage)
                pageNum++
                currentPage = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                canvas = currentPage.canvas
                cursorY = mt
            }

            val totalBlocks = model.blocks.size.coerceAtLeast(1)
            var numberedCounter = 1

            try {
                model.blocks.forEachIndexed { idx, block ->
                    coroutineContext.ensureActive()
                    onProgress("Rendering document layout...", 0.2f + 0.65f * ((idx + 1).toFloat() / totalBlocks))

                    when (block) {
                        is WordBlock.PageBreak, is WordBlock.SectionBreak -> {
                            numberedCounter = 1
                            startNewPage()
                        }

                        is WordBlock.TextBox -> {
                            block.paragraphs.forEach { tbPara ->
                                val txt = tbPara.plainText().trim()
                                if (txt.isNotEmpty()) {
                                    val pPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = android.graphics.Color.rgb(17, 24, 39)
                                        textSize = tbPara.runs.firstOrNull()?.fontSizeSp ?: 11f
                                    }
                                    if (cursorY + pPaint.textSize + 6f > pageH - mb) startNewPage()
                                    canvas.drawText(txt, ml + 6f, cursorY + pPaint.textSize, pPaint)
                                    cursorY += pPaint.textSize + 6f
                                }
                            }
                        }

                        is WordBlock.Paragraph -> {
                            if (block.listType == WordListType.NUMBERED) {
                                // keep counter
                            } else {
                                numberedCounter = 1
                            }

                            val prefix = when (block.listType) {
                                WordListType.BULLET -> "•  "
                                WordListType.NUMBERED -> "${numberedCounter++}.  "
                                WordListType.NONE -> ""
                            }

                            val listIndent = if (block.listType != WordListType.NONE) {
                                (block.listLevel * 14f + 8f)
                            } else 0f
                            val leftIndent = listIndent + block.indentLeftPt.coerceAtLeast(0f)
                            val rightIndent = block.indentRightPt.coerceAtLeast(0f)
                            val availW = (contentW - leftIndent - rightIndent).toInt().coerceAtLeast(80)
                            val spanned = buildSpannable(prefix, block)
                            if (block.firstLineIndentPt > 0f && spanned.isNotEmpty()) {
                                spanned.setSpan(
                                    LeadingMarginSpan.Standard(block.firstLineIndentPt.toInt(), 0),
                                    0,
                                    spanned.length,
                                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                                )
                            }
                            val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = Color.parseColor("#111827")
                                textSize = 12f
                            }
                            val layoutAlign = when (block.alignment) {
                                WordAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                                WordAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                                else -> Layout.Alignment.ALIGN_NORMAL
                            }
                            val layout = StaticLayout.Builder.obtain(spanned, 0, spanned.length, basePaint, availW)
                                .setAlignment(layoutAlign)
                                .setLineSpacing(0f, block.lineSpacingMultiplier)
                                .setIncludePad(false)
                                .build()

                            cursorY += block.spaceBeforePt
                            if (cursorY + layout.height > pageH - mb) {
                                startNewPage()
                            }

                            if (block.backgroundColorArgb != null) {
                                val bgPaint = Paint().apply {
                                    color = block.backgroundColorArgb.toInt()
                                    style = Paint.Style.FILL
                                }
                                canvas.drawRect(ml + leftIndent, cursorY, pageW - mr - rightIndent, cursorY + layout.height.toFloat(), bgPaint)
                            }

                            canvas.save()
                            canvas.translate(ml + leftIndent, cursorY)
                            layout.draw(canvas)
                            canvas.restore()

                            cursorY += layout.height + block.spaceAfterPt.coerceAtLeast(4f)
                        }

                        is WordBlock.Table -> {
                            numberedCounter = 1
                            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = Color.parseColor("#CBD5E1")
                                style = Paint.Style.STROKE
                                strokeWidth = 0.8f
                            }
                            val headerBgPaint = Paint().apply {
                                color = Color.parseColor("#F1F5F9")
                                style = Paint.Style.FILL
                            }

                            for (row in block.rows) {
                                val cols = row.cells.size.coerceAtLeast(1)
                                val rawWidths = (0 until cols).map { cIdx ->
                                    row.cells[cIdx].widthPt ?: block.columnWidthsPt.getOrNull(cIdx) ?: (contentW / cols)
                                }
                                val totalRawW = rawWidths.sum().coerceAtLeast(1f)
                                val colWidths = rawWidths.map { (it / totalRawW) * contentW }
                                val cellLayouts = row.cells.mapIndexed { cIdx, cell ->
                                    val cellSpanned = SpannableStringBuilder()
                                    cell.paragraphs.forEachIndexed { pIdx, cp ->
                                        if (pIdx > 0) cellSpanned.append("\n")
                                        cellSpanned.append(buildSpannable("", cp))
                                    }
                                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = Color.parseColor("#111827")
                                        textSize = 10.5f
                                        isFakeBoldText = row.isHeader
                                    }
                                    StaticLayout.Builder.obtain(
                                        cellSpanned, 0, cellSpanned.length, tp,
                                        (colWidths[cIdx] - 10f).toInt().coerceAtLeast(24)
                                    ).build()
                                }
                                val rowH = (cellLayouts.maxOfOrNull { it.height } ?: 14) + 12f
                                if (cursorY + rowH > pageH - mb) {
                                    startNewPage()
                                }

                                var cellLeft = ml
                                row.cells.forEachIndexed { cIdx, cell ->
                                    val colW = colWidths[cIdx]
                                    if (cell.backgroundColorArgb != null) {
                                        val bgPaint = Paint().apply {
                                            color = cell.backgroundColorArgb.toInt()
                                            style = Paint.Style.FILL
                                        }
                                        canvas.drawRect(cellLeft, cursorY, cellLeft + colW, cursorY + rowH, bgPaint)
                                    } else if (row.isHeader) {
                                        canvas.drawRect(cellLeft, cursorY, cellLeft + colW, cursorY + rowH, headerBgPaint)
                                    }
                                    canvas.drawRect(cellLeft, cursorY, cellLeft + colW, cursorY + rowH, borderPaint)
                                    canvas.save()
                                    canvas.translate(cellLeft + 5f, cursorY + 6f)
                                    cellLayouts[cIdx].draw(canvas)
                                    canvas.restore()
                                    cellLeft += colW
                                }
                                cursorY += rowH
                            }
                            cursorY += 8f
                        }

                        is WordBlock.Image -> {
                            numberedCounter = 1
                            val bmp = BitmapFactory.decodeByteArray(block.imageBytes, 0, block.imageBytes.size)
                            if (bmp != null) {
                                try {
                                    val aspect = bmp.height.toFloat() / bmp.width.toFloat().coerceAtLeast(1f)
                                    val drawW = block.widthPt.coerceAtMost(contentW)
                                    val drawH = (drawW * aspect).coerceAtMost((pageH - mt - mb) * 0.85f)
                                    if (cursorY + drawH > pageH - mb) {
                                        startNewPage()
                                    }
                                    val leftX = when (block.alignment) {
                                        WordAlignment.LEFT -> ml
                                        WordAlignment.RIGHT -> pageW - mr - drawW
                                        else -> ml + (contentW - drawW) / 2f
                                    }
                                    val dest = RectF(leftX, cursorY, leftX + drawW, cursorY + drawH)
                                    canvas.drawBitmap(bmp, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
                                    cursorY += drawH + 10f
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }

                        is WordBlock.Chart -> {
                            val drawW = block.widthPt.coerceAtMost(contentW)
                            val drawH = block.heightPt.coerceAtMost((pageH - mt - mb) * 0.85f)
                            if (cursorY + drawH > pageH - mb) startNewPage()
                            val leftX = when (block.alignment) {
                                WordAlignment.LEFT -> ml
                                WordAlignment.RIGHT -> pageW - mr - drawW
                                else -> ml + (contentW - drawW) / 2f
                            }
                            WordChartRenderer.draw(canvas, block.chartData, leftX, cursorY, drawW, drawH)
                            cursorY += drawH + 10f
                        }

                        is WordBlock.MathBlock -> {
                            val tf = android.graphics.Typeface.SANS_SERIF
                            val measured = WordMathRenderer.measure(block.omml, block.fontSizeSp, tf, (block.colorArgb and 0xFFFFFFFFL).toInt())
                            if (cursorY + measured.heightPt > pageH - mb) startNewPage()
                            val leftX = when (block.alignment) {
                                WordAlignment.RIGHT -> (pageW - mr - measured.widthPt).coerceAtLeast(ml)
                                WordAlignment.CENTER -> ml + ((contentW - measured.widthPt) / 2f).coerceAtLeast(0f)
                                else -> ml
                            }
                            WordMathRenderer.draw(canvas, measured, leftX, cursorY + measured.ascentPt)
                            cursorY += measured.heightPt + 8f
                        }

                        is WordBlock.SmartArt -> {
                            val drawW = block.widthPt.coerceAtMost(contentW)
                            val drawH = block.heightPt.coerceAtMost((pageH - mt - mb) * 0.85f)
                            if (cursorY + drawH > pageH - mb) startNewPage()
                            val leftX = when (block.alignment) {
                                WordAlignment.LEFT -> ml
                                WordAlignment.RIGHT -> pageW - mr - drawW
                                else -> ml + (contentW - drawW) / 2f
                            }
                            WordSmartArtRenderer.draw(canvas, block.smartArtData, leftX, cursorY, drawW, drawH)
                            cursorY += drawH + 10f
                        }

                        is WordBlock.Fallback -> {
                            val drawH = block.heightPt.coerceAtMost(72f)
                            if (cursorY + drawH > pageH - mb) startNewPage()
                            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.DKGRAY; textSize = 10f }
                            canvas.drawText("[${block.title}]", ml, cursorY + 14f, p)
                            cursorY += drawH + 8f
                        }
                    }
                }

                drawHeaderFooter(canvas, pageNum)
                pdfDoc.finishPage(currentPage)

                onProgress("Saving PDF document...", 0.92f)
                val baseName = if (!customFileName.isNullOrBlank()) {
                    customFileName.removeSuffix(".pdf")
                } else {
                    model.title.ifBlank { "Converted_Word" }
                }
                val tempPdf = File(context.cacheDir, "${baseName}_${System.currentTimeMillis()}.pdf")
                FileOutputStream(tempPdf).use { fos ->
                    pdfDoc.writeTo(fos)
                }

                onProgress("Conversion Complete!", 1.0f)
                if (!saveToStorage) {
                    WordToPdfResult(outputFile = tempPdf, pageCount = pageNum)
                } else {
                    val savedFile = StorageLocationManager.saveDocumentToStorage(
                        context = context,
                        sourceFile = tempPdf,
                        outputFileName = "$baseName.pdf",
                        extension = "pdf",
                        mimeType = "application/pdf"
                    )
                    try { tempPdf.delete() } catch (_: Exception) {}
                    WordToPdfResult(outputFile = savedFile, pageCount = pageNum)
                }
            } finally {
                pdfDoc.close()
            }
        }
    }

    private fun buildSpannable(prefix: String, block: WordBlock.Paragraph): SpannableStringBuilder {
        val ssb = SpannableStringBuilder()
        if (prefix.isNotEmpty()) {
            val start = ssb.length
            ssb.append(prefix)
            ssb.setSpan(StyleSpan(Typeface.BOLD), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        block.runs.forEach { run ->
            val start = ssb.length
            ssb.append(run.text)
            val end = ssb.length
            if (end > start) {
                val style = when {
                    run.isBold && run.isItalic -> Typeface.BOLD_ITALIC
                    run.isBold -> Typeface.BOLD
                    run.isItalic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                ssb.setSpan(StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (run.isUnderline) {
                    ssb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (run.isStrikethrough) {
                    ssb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (run.isSuperscript) {
                    ssb.setSpan(SuperscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else if (run.isSubscript) {
                    ssb.setSpan(SubscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                val bgCol = run.highlightColorArgb ?: run.backgroundColorArgb
                if (bgCol != null) {
                    ssb.setSpan(BackgroundColorSpan(bgCol.toInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                ssb.setSpan(AbsoluteSizeSpan(run.fontSizeSp.toInt(), false), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(ForegroundColorSpan(run.colorArgb.toInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val familyName = when (run.fontFamily) {
                    "Serif" -> "serif"
                    "Mono" -> "monospace"
                    else -> "sans-serif"
                }
                ssb.setSpan(TypefaceSpan(familyName), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return ssb
    }
}
