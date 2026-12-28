package com.apusapp.pdf.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.LruCache
import com.apusapp.pdf.parser.PDFCacheManager
import com.apusapp.pdf.parser.PDFPageAnalyzer
import com.apusapp.pdf.parser.PDFTextExtractor
import com.apusapp.pdf.parser.PdfLayoutBlock
import com.apusapp.pdf.render.PdfRenderEngine
import com.apusapp.pdf.render.PdfRenderedTile
import com.apusapp.ui.screens.PageWordBox
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDComboBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDListBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Interactive hyperlink located on a PDF page in canonical unrotated [0..1] PDF coordinates.
 */
data class PdfLinkBox(
    val pageIndex: Int,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val isExternal: Boolean,
    val uri: String? = null,
    val targetPageIndex: Int? = null,
)

enum class PdfFormFieldType {
    TEXT,
    CHECKBOX,
    RADIO,
    CHOICE,
}

/**
 * Interactive AcroForm widget located on a PDF page in canonical unrotated [0..1] coordinates.
 */
data class PdfFormFieldBox(
    val fieldName: String,
    val label: String,
    val pageIndex: Int,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val type: PdfFormFieldType,
    val initialValue: String,
    val onValue: String = "Yes",
    val options: List<String> = emptyList(),
    val isMultiline: Boolean = false,
    val isReadOnly: Boolean = false,
)

/**
 * Holds a single open [PDDocument] behind a [Mutex] for the lifetime of an open PDF viewer
 * session so page text, word selection boxes, search bounds, hyperlinks, AcroForms, and reflow
 * extraction avoid repeated expensive `PDDocument.load(...)` parses on every page/gesture.
 */
class PdfBoxDocSession(
    val docKey: String,
    val sourceFile: File,
) : Closeable {
    private val mutex = Mutex()
    private var document: PDDocument? = null
    private var failed = false

    private val wordBoxesCache = LruCache<Int, List<PageWordBox>>(48)
    private val linksCache = LruCache<Int, List<PdfLinkBox>>(64)
    private val reflowCache = LruCache<Int, List<PdfLayoutBlock>>(48)
    private var cachedFormFields: Map<Int, List<PdfFormFieldBox>>? = null

    private suspend fun getOrOpenDocumentLocked(): PDDocument? {
        if (document != null) return document
        if (failed || !sourceFile.exists() || !sourceFile.canRead()) return null
        return runCatching {
            val memSetting = MemoryUsageSetting.setupMixed(24L * 1024L * 1024L)
            PDDocument.load(sourceFile, memSetting)
        }.onSuccess {
            document = it
        }.onFailure {
            failed = true
        }.getOrNull()
    }

    suspend fun <T> withDocument(block: suspend (PDDocument) -> T): T? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val doc = getOrOpenDocumentLocked() ?: return@withLock null
            block(doc)
        }
    }

    suspend fun getWordBoxes(pageIndex0Based: Int): List<PageWordBox> = withContext(Dispatchers.IO) {
        wordBoxesCache.get(pageIndex0Based)?.let { return@withContext it }
        val extracted = withDocument { doc ->
            PdfReaderDocumentService.extractPageWordBoxesFromDoc(doc, pageIndex0Based)
        } ?: emptyList()
        if (extracted.isNotEmpty()) {
            wordBoxesCache.put(pageIndex0Based, extracted)
        }
        extracted
    }

    suspend fun findTextBounds(
        pageIndex0Based: Int,
        query: String,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
    ): List<RectF> = withContext(Dispatchers.IO) {
        withDocument { doc ->
            PdfReaderDocumentService.findTextBoundsFromDoc(
                doc = doc,
                pageIndex0Based = pageIndex0Based,
                query = query,
                caseSensitive = caseSensitive,
                wholeWord = wholeWord,
            )
        } ?: emptyList()
    }

    suspend fun getPageLinks(pageIndex0Based: Int): List<PdfLinkBox> = withContext(Dispatchers.IO) {
        linksCache.get(pageIndex0Based)?.let { return@withContext it }
        val extracted = withDocument { doc ->
            PdfReaderDocumentService.extractPageLinksFromDoc(doc, pageIndex0Based)
        } ?: emptyList()
        linksCache.put(pageIndex0Based, extracted)
        extracted
    }

    suspend fun getAllFormFields(): Map<Int, List<PdfFormFieldBox>> = withContext(Dispatchers.IO) {
        cachedFormFields?.let { return@withContext it }
        val extracted = withDocument { doc ->
            PdfReaderDocumentService.extractFormFieldsFromDoc(doc)
        } ?: emptyMap()
        cachedFormFields = extracted
        extracted
    }

    suspend fun getReflowBlocks(pageIndex0Based: Int): List<PdfLayoutBlock> = withContext(Dispatchers.IO) {
        reflowCache.get(pageIndex0Based)?.let { return@withContext it }
        val blocks = withDocument { doc ->
            if (pageIndex0Based !in 0 until doc.numberOfPages) return@withDocument emptyList()
            val runs = PDFTextExtractor.extractPositionedRuns(doc, pageIndex0Based)
            val cached = PDFCacheManager.getPageText(docKey, pageIndex0Based)
            if (runs.isNotEmpty()) {
                PDFPageAnalyzer.analyzeLayout(runs)
            } else {
                val plain = cached ?: PDFTextExtractor.extractPageText(doc, pageIndex0Based).also {
                    if (it.isNotBlank()) PDFCacheManager.putPageText(docKey, pageIndex0Based, it)
                }
                if (plain.isBlank()) {
                    emptyList()
                } else {
                    plain.split(Regex("\\n\\s*\\n"))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .map { para ->
                            PdfLayoutBlock(
                                type = com.apusapp.pdf.parser.LayoutBlockType.PARAGRAPH,
                                text = para,
                                columnIndex = 0,
                                bounds = RectF(0f, 0f, 1f, 1f),
                            )
                        }
                }
            }
        } ?: emptyList()
        if (blocks.isNotEmpty()) {
            reflowCache.put(pageIndex0Based, blocks)
        }
        blocks
    }

    override fun close() {
        runCatching { document?.close() }
        document = null
        wordBoxesCache.evictAll()
        linksCache.evictAll()
        reflowCache.evictAll()
        cachedFormFields = null
    }
}

object PdfReaderDocumentService {

    /**
     * Resolves [file] or [sourceUri] into a directly readable local [File], creating a temporary
     * cache file (`reader_cache_*.pdf`) only when direct file access is unavailable and
     * registering it in [createdTempFiles] for cleanup on dispose.
     */
    fun resolveReadableFile(
        context: Context,
        file: File,
        sourceUri: Uri?,
        createdTempFiles: MutableList<File>,
    ): File? {
        if (file.exists() && file.canRead() && file.length() > 0L) {
            return file
        }
        if (sourceUri != null) {
            runCatching {
                val temp = File(context.cacheDir, "reader_cache_${System.currentTimeMillis()}.pdf")
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(temp).use { output ->
                        input.copyTo(output)
                    }
                } ?: return@runCatching null
                if (temp.exists() && temp.length() > 0L) {
                    createdTempFiles.add(temp)
                    return temp
                }
                temp.delete()
            }
        }
        if (file.exists()) {
            runCatching {
                val temp = File(context.cacheDir, "reader_cache_${System.currentTimeMillis()}.pdf")
                FileInputStream(file).use { input ->
                    FileOutputStream(temp).use { output ->
                        input.copyTo(output)
                    }
                }
                if (temp.exists() && temp.length() > 0L) {
                    createdTempFiles.add(temp)
                    return temp
                }
                temp.delete()
            }
        }
        return null
    }

    private fun pageBoxAndSize(page: PDPage): Triple<PDRectangle, Float, Float> {
        val box = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
        val rot = PdfReaderMath.normalizeRotation(page.rotation)
        val pw = if (rot == 90 || rot == 270) box.height else box.width
        val ph = if (rot == 90 || rot == 270) box.width else box.height
        return Triple(box, pw.coerceAtLeast(1f), ph.coerceAtLeast(1f))
    }

    private fun pdfUserRectToNormalized(rect: PDRectangle, page: PDPage): NormRect {
        val box = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
        val bw = box.width.coerceAtLeast(1f)
        val bh = box.height.coerceAtLeast(1f)
        val u1 = ((rect.lowerLeftX - box.lowerLeftX) / bw).coerceIn(0f, 1f)
        val u2 = ((rect.upperRightX - box.lowerLeftX) / bw).coerceIn(0f, 1f)
        val v1 = (1f - (rect.upperRightY - box.lowerLeftY) / bh).coerceIn(0f, 1f)
        val v2 = (1f - (rect.lowerLeftY - box.lowerLeftY) / bh).coerceIn(0f, 1f)
        val unrotated = NormRect(minOf(u1, u2), minOf(v1, v2), maxOf(u1, u2), maxOf(v1, v2))
        val intrinsicRot = PdfReaderMath.normalizeRotation(page.rotation)
        return PdfReaderMath.pdfRectToViewRect(unrotated, intrinsicRot)
    }

    fun extractPageWordBoxesFromDoc(
        doc: PDDocument,
        pageIndex0Based: Int,
    ): List<PageWordBox> {
        val words = mutableListOf<PageWordBox>()
        if (pageIndex0Based !in 0 until doc.numberOfPages) return words
        runCatching {
            val page = doc.getPage(pageIndex0Based)
            val (_, pw, ph) = pageBoxAndSize(page)
            var currentLineIndex = 0
            var lastBaselineY = -1f
            val stripper = object : PDFTextStripper() {
                init {
                    sortByPosition = true
                    startPage = pageIndex0Based + 1
                    endPage = pageIndex0Based + 1
                }

                override fun writeString(
                    text: String?,
                    textPositions: MutableList<TextPosition>?,
                ) {
                    if (text.isNullOrEmpty() || textPositions.isNullOrEmpty()) return
                    var idx = 0
                    while (idx < text.length && idx < textPositions.size) {
                        while (idx < text.length && text[idx].isWhitespace()) idx++
                        if (idx >= text.length || idx >= textPositions.size) break
                        val start = idx
                        while (idx < text.length && idx < textPositions.size && !text[idx].isWhitespace()) idx++
                        val slice = textPositions.subList(start, idx)
                        val wordText = text.substring(start, idx)
                        if (slice.isNotEmpty() && wordText.isNotBlank()) {
                            val minX = slice.minOf { it.xDirAdj }
                            val maxX = slice.maxOf { it.xDirAdj + it.widthDirAdj }
                            val minY = slice.minOf { it.yDirAdj - it.heightDir }
                            val maxY = slice.maxOf { it.yDirAdj }
                            val avgH = (maxY - minY).coerceAtLeast(4f)
                            if (lastBaselineY >= 0f && kotlin.math.abs(maxY - lastBaselineY) > avgH * 0.55f) {
                                currentLineIndex++
                            }
                            lastBaselineY = maxY
                            words.add(
                                PageWordBox(
                                    text = wordText,
                                    normLeft = (minX / pw).coerceIn(0f, 1f),
                                    normTop = (minY / ph).coerceIn(0f, 1f),
                                    normRight = (maxX / pw).coerceIn(0f, 1f),
                                    normBottom = (maxY / ph).coerceIn(0f, 1f),
                                    lineIndex = currentLineIndex,
                                )
                            )
                        }
                    }
                }
            }
            stripper.getText(doc)
        }
        return words
    }

    fun findTextBoundsFromDoc(
        doc: PDDocument,
        pageIndex0Based: Int,
        query: String,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
    ): List<RectF> {
        val results = mutableListOf<RectF>()
        if (query.isBlank() || pageIndex0Based !in 0 until doc.numberOfPages) return results
        runCatching {
            val page = doc.getPage(pageIndex0Based)
            val (_, pw, ph) = pageBoxAndSize(page)
            val stripper = object : PDFTextStripper() {
                init {
                    sortByPosition = true
                    startPage = pageIndex0Based + 1
                    endPage = pageIndex0Based + 1
                }

                override fun writeString(
                    text: String?,
                    textPositions: MutableList<TextPosition>?,
                ) {
                    if (text.isNullOrEmpty() || textPositions.isNullOrEmpty()) return
                    val ranges = PdfReaderMath.findTextRanges(
                        text = text,
                        query = query,
                        caseSensitive = caseSensitive,
                        wholeWord = wholeWord,
                    )
                    for (range in ranges) {
                        val start = range.first.coerceAtMost(textPositions.size - 1)
                        val end = range.last.coerceAtMost(textPositions.size - 1)
                        val slice = if (end >= start) textPositions.subList(start, end + 1) else emptyList()
                        if (slice.isNotEmpty()) {
                            val minX = slice.minOf { it.xDirAdj }
                            val maxX = slice.maxOf { it.xDirAdj + it.widthDirAdj }
                            val minY = slice.minOf { it.yDirAdj - it.heightDir }
                            val maxY = slice.maxOf { it.yDirAdj }
                            results.add(
                                RectF(
                                    (minX / pw).coerceIn(0f, 1f),
                                    (minY / ph).coerceIn(0f, 1f),
                                    (maxX / pw).coerceIn(0f, 1f),
                                    (maxY / ph).coerceIn(0f, 1f),
                                )
                            )
                        }
                    }
                }
            }
            stripper.getText(doc)
        }
        return results
    }

    fun extractPageLinksFromDoc(doc: PDDocument, pageIndex0Based: Int): List<PdfLinkBox> {
        if (pageIndex0Based !in 0 until doc.numberOfPages) return emptyList()
        val page = doc.getPage(pageIndex0Based)
        val links = mutableListOf<PdfLinkBox>()
        val annots = runCatching { page.annotations }.getOrNull().orEmpty()
        for (annot in annots) {
            if (annot !is PDAnnotationLink) continue
            val rect = annot.rectangle ?: continue
            val norm = pdfUserRectToNormalized(rect, page)
            if (norm.width < 0.004f || norm.height < 0.004f) continue

            val action = annot.action
            when (action) {
                is PDActionURI -> {
                    val url = action.uri?.trim().orEmpty()
                    if (url.isNotEmpty()) {
                        links.add(
                            PdfLinkBox(
                                pageIndex = pageIndex0Based,
                                normLeft = norm.left,
                                normTop = norm.top,
                                normRight = norm.right,
                                normBottom = norm.bottom,
                                isExternal = true,
                                uri = url,
                            )
                        )
                    }
                }
                is PDActionGoTo -> {
                    val targetPage = resolveDestinationPage(doc, action.destination)
                    if (targetPage != null) {
                        links.add(
                            PdfLinkBox(
                                pageIndex = pageIndex0Based,
                                normLeft = norm.left,
                                normTop = norm.top,
                                normRight = norm.right,
                                normBottom = norm.bottom,
                                isExternal = false,
                                targetPageIndex = targetPage,
                            )
                        )
                    }
                }
                null -> {
                    val targetPage = resolveDestinationPage(doc, runCatching { annot.destination }.getOrNull())
                    if (targetPage != null) {
                        links.add(
                            PdfLinkBox(
                                pageIndex = pageIndex0Based,
                                normLeft = norm.left,
                                normTop = norm.top,
                                normRight = norm.right,
                                normBottom = norm.bottom,
                                isExternal = false,
                                targetPageIndex = targetPage,
                            )
                        )
                    }
                }
            }
        }
        return links
    }

    private fun resolveDestinationPage(doc: PDDocument, rawDest: Any?): Int? {
        if (rawDest == null) return null
        val pageDest: PDPageDestination = when (rawDest) {
            is PDPageDestination -> rawDest
            is PDNamedDestination -> runCatching { doc.documentCatalog?.findNamedDestinationPage(rawDest) }.getOrNull()
            else -> null
        } ?: return null

        val explicitPage = runCatching { pageDest.page }.getOrNull()
        if (explicitPage != null) {
            val idx = runCatching { doc.pages.indexOf(explicitPage) }.getOrDefault(-1)
            if (idx in 0 until doc.numberOfPages) return idx
        }
        val retrieved = runCatching { pageDest.retrievePageNumber() }.getOrDefault(-1)
        if (retrieved in 0 until doc.numberOfPages) return retrieved
        return null
    }

    fun extractFormFieldsFromDoc(doc: PDDocument): Map<Int, List<PdfFormFieldBox>> {
        val acroForm = runCatching { doc.documentCatalog?.acroForm }.getOrNull() ?: return emptyMap()
        val annotPageLookup = HashMap<COSBase, Int>()
        for (p in 0 until doc.numberOfPages) {
            val annots = runCatching { doc.getPage(p).annotations }.getOrNull().orEmpty()
            for (a in annots) {
                annotPageLookup[a.cosObject] = p
            }
        }

        val byPage = mutableMapOf<Int, MutableList<PdfFormFieldBox>>()
        val fields = runCatching { acroForm.fieldTree }.getOrNull() ?: return emptyMap()
        for (field in fields) {
            if (field !is PDTerminalField) continue
            val fqName = field.fullyQualifiedName?.takeIf { it.isNotBlank() } ?: continue
            val label = field.alternateFieldName?.takeIf { it.isNotBlank() } ?: fqName.substringAfterLast('.')
            val isReadOnly = field.isReadOnly
            val widgets = runCatching { field.widgets }.getOrNull().orEmpty()

            widgets.forEachIndexed { widgetIdx, widget: PDAnnotationWidget ->
                val pageIdx = widget.page?.let { doc.pages.indexOf(it).takeIf { idx -> idx >= 0 } }
                    ?: annotPageLookup[widget.cosObject]
                    ?: if (doc.numberOfPages == 1) 0 else -1
                if (pageIdx !in 0 until doc.numberOfPages) return@forEachIndexed

                val rect = widget.rectangle ?: return@forEachIndexed
                val page = doc.getPage(pageIdx)
                val norm = pdfUserRectToNormalized(rect, page)
                if (norm.width < 0.005f || norm.height < 0.005f) return@forEachIndexed

                val formBox = when (field) {
                    is PDCheckBox -> {
                        val onVal = runCatching { field.onValue }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Yes"
                        val initial = if (runCatching { field.isChecked }.getOrDefault(false)) onVal else "Off"
                        PdfFormFieldBox(
                            fieldName = fqName,
                            label = label,
                            pageIndex = pageIdx,
                            normLeft = norm.left,
                            normTop = norm.top,
                            normRight = norm.right,
                            normBottom = norm.bottom,
                            type = PdfFormFieldType.CHECKBOX,
                            initialValue = initial,
                            onValue = onVal,
                            isReadOnly = isReadOnly,
                        )
                    }
                    is PDRadioButton -> {
                        val exportVals = runCatching { field.exportValues }.getOrNull().orEmpty()
                        val apKeys = runCatching {
                            val apDict = widget.cosObject.getDictionaryObject(COSName.AP) as? COSDictionary
                            val normDict = apDict?.getDictionaryObject(COSName.N) as? COSDictionary
                            normDict?.keySet()
                                ?.map { it.name }
                                ?.filter { it != "Off" }
                        }.getOrNull().orEmpty()
                        val onVal = apKeys.firstOrNull()
                            ?: exportVals.getOrNull(widgetIdx)
                            ?: "Option${widgetIdx + 1}"
                        PdfFormFieldBox(
                            fieldName = fqName,
                            label = label,
                            pageIndex = pageIdx,
                            normLeft = norm.left,
                            normTop = norm.top,
                            normRight = norm.right,
                            normBottom = norm.bottom,
                            type = PdfFormFieldType.RADIO,
                            initialValue = runCatching { field.value }.getOrNull().orEmpty(),
                            onValue = onVal,
                            options = exportVals,
                            isReadOnly = isReadOnly,
                        )
                    }
                    is PDChoice -> {
                        val opts = runCatching { field.optionsDisplayValues }.getOrNull()
                            ?.takeIf { it.isNotEmpty() }
                            ?: runCatching { field.options }.getOrNull()
                            ?: emptyList()
                        val curVal = runCatching { field.value?.firstOrNull() }.getOrNull().orEmpty()
                        PdfFormFieldBox(
                            fieldName = fqName,
                            label = label,
                            pageIndex = pageIdx,
                            normLeft = norm.left,
                            normTop = norm.top,
                            normRight = norm.right,
                            normBottom = norm.bottom,
                            type = PdfFormFieldType.CHOICE,
                            initialValue = curVal,
                            options = opts,
                            isReadOnly = isReadOnly,
                        )
                    }
                    is PDTextField -> {
                        PdfFormFieldBox(
                            fieldName = fqName,
                            label = label,
                            pageIndex = pageIdx,
                            normLeft = norm.left,
                            normTop = norm.top,
                            normRight = norm.right,
                            normBottom = norm.bottom,
                            type = PdfFormFieldType.TEXT,
                            initialValue = runCatching { field.value }.getOrNull().orEmpty(),
                            isMultiline = runCatching { field.isMultiline }.getOrDefault(false),
                            isReadOnly = isReadOnly,
                        )
                    }
                    else -> null
                } ?: return@forEachIndexed

                byPage.getOrPut(pageIdx) { mutableListOf() }.add(formBox)
            }
        }
        return byPage
    }

    /**
     * Persists interactive AcroForm values into [doc] and sets `/NeedAppearances` + a
     * standard Helvetica fallback resource so filled form values stay editable AND visible
     * across both external PDF viewers and Android's `PdfRenderer`.
     */
    fun applyAcroFormEdits(doc: PDDocument, editedValues: Map<String, String>) {
        if (editedValues.isEmpty()) return
        val acroForm = runCatching { doc.documentCatalog?.acroForm }.getOrNull() ?: return
        runCatching {
            val resources = acroForm.defaultResources ?: PDResources().also { acroForm.defaultResources = it }
            val helvName = COSName.getPDFName("Helv")
            if (resources.getFont(helvName) == null) {
                resources.put(helvName, PDType1Font.HELVETICA)
            }
            acroForm.needAppearances = true
        }
        for ((fqName, newVal) in editedValues) {
            val field = runCatching { acroForm.getField(fqName) }.getOrNull() ?: continue
            runCatching {
                when (field) {
                    is PDCheckBox -> {
                        val checked = !newVal.equals("Off", ignoreCase = true) && newVal.isNotBlank()
                        if (checked) field.check() else field.unCheck()
                    }
                    is PDRadioButton -> {
                        field.setValue(newVal)
                    }
                    is PDComboBox -> {
                        field.setValue(newVal)
                    }
                    is PDListBox -> {
                        field.setValue(newVal)
                    }
                    is PDTextField -> {
                        if (field.defaultAppearance.isNullOrBlank()) {
                            field.defaultAppearance = "/Helv 11 Tf 0 g"
                        }
                        field.setValue(newVal)
                    }
                    else -> {
                        field.setValue(newVal)
                    }
                }
            }
        }
    }

    fun computeAutoCropBounds(bitmap: Bitmap): NormRect? {
        if (bitmap.isRecycled || bitmap.width < 20 || bitmap.height < 20) return null
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return PdfReaderMath.computeAutoCropBoundsFromLuma(w, h) { x, y ->
            val p = pixels[y * w + x]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            (r * 299 + g * 587 + b * 114) / 1000
        }
    }

    private fun rotateAndCropBitmap(
        source: Bitmap,
        rotationDegrees: Int,
        cropRect: NormRect?,
    ): Bitmap {
        val rot = PdfReaderMath.normalizeRotation(rotationDegrees)
        val working = if (cropRect != null) {
            val c = cropRect.normalized()
            val x = (c.left * source.width).roundToInt().coerceIn(0, (source.width - 1).coerceAtLeast(0))
            val y = (c.top * source.height).roundToInt().coerceIn(0, (source.height - 1).coerceAtLeast(0))
            val cw = (c.width * source.width).roundToInt().coerceIn(1, source.width - x)
            val ch = (c.height * source.height).roundToInt().coerceIn(1, source.height - y)
            if (cw < source.width || ch < source.height) {
                Bitmap.createBitmap(source, x, y, cw, ch)
            } else source
        } else source

        if (rot == 0) {
            return working
        }
        val m = Matrix().apply { postRotate(rot.toFloat()) }
        val rotated = Bitmap.createBitmap(working, 0, 0, working.width, working.height, m, true)
        if (working !== source && working !== rotated) {
            working.recycle()
        }
        return rotated
    }

    suspend fun renderFastPreviewWithOptions(
        renderer: PdfRenderer,
        pageIndex: Int,
        rotationDegrees: Int,
        cropRect: NormRect?,
        renderLock: Any,
    ): Pair<Bitmap, Float>? {
        val rot = PdfReaderMath.normalizeRotation(rotationDegrees)
        if (rot == 0 && cropRect == null) {
            return PdfRenderEngine.renderFastPreview(renderer, pageIndex, renderLock)
        }
        val base = PdfRenderEngine.renderFastPreview(renderer, pageIndex, renderLock) ?: return null
        val transformed = rotateAndCropBitmap(base.first, rot, cropRect)
        if (transformed !== base.first) base.first.recycle()
        val aspect = transformed.width.toFloat() / transformed.height.toFloat().coerceAtLeast(1f)
        return transformed to aspect
    }

    suspend fun renderBasePageWithOptions(
        context: Context,
        renderer: PdfRenderer,
        pageIndex: Int,
        rotationDegrees: Int,
        cropRect: NormRect?,
        pageCache: LruCache<Int, Bitmap>?,
        renderLock: Any,
    ): Pair<Bitmap, Float>? = withContext(Dispatchers.IO) {
        val rot = PdfReaderMath.normalizeRotation(rotationDegrees)
        if (rot == 0 && cropRect == null) {
            return@withContext PdfRenderEngine.renderBasePage(context, renderer, pageIndex, pageCache, renderLock)
        }
        pageCache?.get(pageIndex)?.let { cached ->
            val ratio = cached.width.toFloat() / cached.height.toFloat().coerceAtLeast(1f)
            return@withContext cached to ratio
        }
        coroutineContext.ensureActive()
        // Render raw without inserting unrotated version under pageIndex in pageCache
        val raw = PdfRenderEngine.renderBasePage(context, renderer, pageIndex, null, renderLock) ?: return@withContext null
        val transformed = rotateAndCropBitmap(raw.first, rot, cropRect)
        if (transformed !== raw.first) raw.first.recycle()
        pageCache?.put(pageIndex, transformed)
        val aspect = transformed.width.toFloat() / transformed.height.toFloat().coerceAtLeast(1f)
        transformed to aspect
    }

    /**
     * Renders visible high-resolution tiles for [pageIndex] honoring any view [rotationDegrees],
     * optional [cropRect], AND viewport-computed visible rect ([visViewRect]) so tiles work crisply
     * in BOTH Fit Width and Fit Screen, zoomed in (`scale >= 1.12f`), at any scroll or pan offset.
     */
    suspend fun renderVisibleTilesWithOptions(
        context: Context,
        renderer: PdfRenderer,
        pageIndex: Int,
        zoomScale: Float,
        panOffsetX: Float,
        panOffsetY: Float,
        rotationDegrees: Int,
        cropRect: NormRect?,
        visViewRect: NormRect?,
        tileCache: LruCache<String, Bitmap>,
        renderLock: Any,
    ): List<PdfRenderedTile> = withContext(Dispatchers.IO) {
        if (zoomScale < 1.12f) return@withContext emptyList()
        coroutineContext.ensureActive()

        val rot = PdfReaderMath.normalizeRotation(rotationDegrees)
        val gridCount = PdfReaderMath.computeTileGridCount(zoomScale)
        val dm = context.resources.displayMetrics
        val viewW = dm.widthPixels.toFloat().coerceAtLeast(1f)
        val viewH = dm.heightPixels.toFloat().coerceAtLeast(1f)

        val effectiveVis = if (visViewRect != null) {
            NormRect(
                left = (visViewRect.left - 0.14f).coerceIn(0f, 1f),
                top = (visViewRect.top - 0.16f).coerceIn(0f, 1f),
                right = (visViewRect.right + 0.14f).coerceIn(0f, 1f),
                bottom = (visViewRect.bottom + 0.16f).coerceIn(0f, 1f),
            )
        } else {
            val halfSpanX = (0.5f / zoomScale + 0.24f).coerceIn(0.26f, 0.5f)
            val halfSpanY = (0.5f / zoomScale + 0.30f).coerceIn(0.32f, 0.5f)
            val cx = (0.5f - (panOffsetX / (viewW * zoomScale))).coerceIn(0f, 1f)
            val cy = (0.5f - (panOffsetY / (viewH * zoomScale))).coerceIn(0f, 1f)
            NormRect(
                left = (cx - halfSpanX).coerceIn(0f, 1f),
                top = (cy - halfSpanY).coerceIn(0f, 1f),
                right = (cx + halfSpanX).coerceIn(0f, 1f),
                bottom = (cy + halfSpanY).coerceIn(0f, 1f),
            )
        }

        val colRange = if (gridCount <= 2) 0 until gridCount else PdfReaderMath.clampedTileRange(effectiveVis.left, effectiveVis.right, gridCount)
        val rowRange = if (gridCount <= 2) 0 until gridCount else PdfReaderMath.clampedTileRange(effectiveVis.top, effectiveVis.bottom, gridCount)

        val qualityBucket = (zoomScale * 3f).toInt().coerceIn(3, 15)
        val cropKey = cropRect?.let {
            "${(it.left * 100).roundToInt()}_${(it.top * 100).roundToInt()}_${(it.right * 100).roundToInt()}_${(it.bottom * 100).roundToInt()}"
        } ?: "full"

        val results = mutableListOf<PdfRenderedTile>()
        for (r in rowRange) {
            for (c in colRange) {
                coroutineContext.ensureActive()
                val nLeft = c.toFloat() / gridCount
                val nTop = r.toFloat() / gridCount
                val nRight = (c + 1).toFloat() / gridCount
                val nBottom = (r + 1).toFloat() / gridCount
                val tileKey = "${pageIndex}_rot${rot}_c${cropKey}_g${gridCount}_r${r}_c${c}_q${qualityBucket}"

                val cached = tileCache.get(tileKey)
                if (cached != null && !cached.isRecycled) {
                    results.add(
                        PdfRenderedTile(
                            key = tileKey,
                            pageIndex = pageIndex,
                            col = c,
                            row = r,
                            gridCols = gridCount,
                            gridRows = gridCount,
                            normLeft = nLeft,
                            normTop = nTop,
                            normRight = nRight,
                            normBottom = nBottom,
                            bitmap = cached,
                        )
                    )
                    continue
                }

                val pdfSubRect = PdfReaderMath.viewRectToPdfRect(
                    rect = NormRect(nLeft, nTop, nRight, nBottom),
                    rotationDeg = rot,
                    crop = cropRect,
                )

                val renderedTile = runCatching {
                    synchronized(renderLock) {
                        if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@synchronized null
                        val page = renderer.openPage(pageIndex)
                        try {
                            val pageW = page.width.toFloat().coerceAtLeast(1f)
                            val pageH = page.height.toFloat().coerceAtLeast(1f)
                            val baseRatio = pageW / pageH
                            val effectiveAspect = PdfReaderMath.effectiveAspectRatio(baseRatio, rot, cropRect)

                            val targetFullViewW = (viewW * zoomScale.coerceAtMost(3.5f)).coerceIn(1080f, 3840f)
                            val targetFullViewH = (targetFullViewW / effectiveAspect).coerceAtLeast(1f)
                            val maxTileEdge = 1536f
                            var outTileW = ((nRight - nLeft) * targetFullViewW).coerceAtLeast(120f)
                            var outTileH = ((nBottom - nTop) * targetFullViewH).coerceAtLeast(120f)
                            if (outTileW > maxTileEdge || outTileH > maxTileEdge) {
                                val clampScale = maxTileEdge / maxOf(outTileW, outTileH)
                                outTileW *= clampScale
                                outTileH *= clampScale
                            }

                            val renderPdfW = if (rot == 90 || rot == 270) outTileH.roundToInt() else outTileW.roundToInt()
                            val renderPdfH = if (rot == 90 || rot == 270) outTileW.roundToInt() else outTileH.roundToInt()
                            val srcW = renderPdfW.coerceAtLeast(64)
                            val srcH = renderPdfH.coerceAtLeast(64)

                            val subLeftPx = pdfSubRect.left * pageW
                            val subTopPx = pdfSubRect.top * pageH
                            val subWidthPx = (pdfSubRect.width * pageW).coerceAtLeast(1f)
                            val subHeightPx = (pdfSubRect.height * pageH).coerceAtLeast(1f)

                            val rawBmp = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888)
                            rawBmp.eraseColor(android.graphics.Color.WHITE)
                            val matrix = Matrix().apply {
                                postTranslate(-subLeftPx, -subTopPx)
                                postScale(srcW.toFloat() / subWidthPx, srcH.toFloat() / subHeightPx)
                            }
                            page.render(rawBmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            if (rot == 0) {
                                rawBmp
                            } else {
                                val rotMatrix = Matrix().apply { postRotate(rot.toFloat()) }
                                val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, rotMatrix, true)
                                if (rotated !== rawBmp) rawBmp.recycle()
                                rotated
                            }
                        } finally {
                            page.close()
                        }
                    }
                }.getOrNull()

                if (renderedTile != null) {
                    tileCache.put(tileKey, renderedTile)
                    results.add(
                        PdfRenderedTile(
                            key = tileKey,
                            pageIndex = pageIndex,
                            col = c,
                            row = r,
                            gridCols = gridCount,
                            gridRows = gridCount,
                            normLeft = nLeft,
                            normTop = nTop,
                            normRight = nRight,
                            normBottom = nBottom,
                            bitmap = renderedTile,
                        )
                    )
                }
            }
        }
        results
    }
}
