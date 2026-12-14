package com.apusapp.word

import android.graphics.BitmapFactory
import org.apache.poi.EncryptedDocumentException
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.model.ListTables
import org.apache.poi.hwpf.model.PicturesTable
import org.apache.poi.hwpf.usermodel.CharacterRun
import org.apache.poi.hwpf.usermodel.HeaderStories
import org.apache.poi.hwpf.usermodel.OfficeDrawing
import org.apache.poi.hwpf.usermodel.OfficeDrawings
import org.apache.poi.hwpf.usermodel.Paragraph
import org.apache.poi.hwpf.usermodel.Picture
import java.io.File
import java.io.FileInputStream

/**
 * Legacy Microsoft Word (.doc, Word 97-2003 OLE2 binary) parser using Apache POI HWPFDocument.
 */
object LegacyDocParser {

    internal data class HwpfInlinePicture(
        val bytes: ByteArray,
        val extension: String,
        val dxaGoal: Int,
        val dyaGoal: Int,
        val hScale: Int,
        val vScale: Int
    )

    internal data class HwpfFloatingPicture(
        val bytes: ByteArray,
        val leftTwips: Int,
        val topTwips: Int,
        val rightTwips: Int,
        val bottomTwips: Int,
        val relativeFromH: String,
        val relativeFromV: String
    )

    internal data class HwpfRunData(
        val textRun: WordTextRun?,
        val inlinePicture: HwpfInlinePicture? = null,
        val floatingPicture: HwpfFloatingPicture? = null,
        val hasUnsupportedPicture: Boolean = false
    )

    internal data class ParagraphStyleProps(
        val alignment: WordAlignment = WordAlignment.LEFT,
        val headingLevel: Int = 0,
        val listType: WordListType = WordListType.NONE,
        val listLevel: Int = 0,
        val listNumberFormat: WordListNumberFormat = WordListNumberFormat.BULLET,
        val spaceBeforePt: Float = 0f,
        val spaceAfterPt: Float = 4f,
        val lineSpacingMultiplier: Float = 1.15f,
        val indentLeftPt: Float = 0f,
        val indentRightPt: Float = 0f,
        val firstLineIndentPt: Float = 0f
    )

    fun parse(file: File): Result<WordDocumentModel> = runCatching {
        FileInputStream(file).use { fis ->
            val doc = try {
                HWPFDocument(fis)
            } catch (e: EncryptedDocumentException) {
                throw SecurityException("This .doc file is password-protected and cannot be opened.")
            }

            val blocks = mutableListOf<WordBlock>()
            val range = doc.range
            val picturesTable = runCatching { doc.picturesTable }.getOrNull()
            val officeDrawings = runCatching { doc.officeDrawingsMain }.getOrNull()
            val headerOfficeDrawings = runCatching { doc.officeDrawingsHeaders }.getOrNull()
            val listTables = runCatching { doc.listTables }.getOrNull()

            val headerStories = runCatching { HeaderStories(doc) }.getOrNull()
            val oddHeader = extractHeaderFooterSubrange(headerStories?.oddHeaderSubrange, picturesTable, headerOfficeDrawings, listTables)
            val firstHeader = extractHeaderFooterSubrange(headerStories?.firstHeaderSubrange, picturesTable, headerOfficeDrawings, listTables)
            val evenHeader = extractHeaderFooterSubrange(headerStories?.evenHeaderSubrange, picturesTable, headerOfficeDrawings, listTables)
            val oddFooter = extractHeaderFooterSubrange(headerStories?.oddFooterSubrange, picturesTable, headerOfficeDrawings, listTables)
            val firstFooter = extractHeaderFooterSubrange(headerStories?.firstFooterSubrange, picturesTable, headerOfficeDrawings, listTables)
            val evenFooter = extractHeaderFooterSubrange(headerStories?.evenFooterSubrange, picturesTable, headerOfficeDrawings, listTables)

            val headerText = oddHeader.paragraphs.joinToString("\n") { it.plainText() }.trim()
                .ifEmpty { runCatching { headerStories?.oddHeaderSubrange?.text()?.trim().orEmpty() }.getOrDefault("") }
            val footerText = oddFooter.paragraphs.joinToString("\n") { it.plainText() }.trim()
                .ifEmpty { runCatching { headerStories?.oddFooterSubrange?.text()?.trim().orEmpty() }.getOrDefault("") }

            val hasFirstPageHF = firstHeader.paragraphs.isNotEmpty() || firstHeader.images.isNotEmpty() || firstHeader.tables.isNotEmpty() ||
                firstFooter.paragraphs.isNotEmpty() || firstFooter.images.isNotEmpty() || firstFooter.tables.isNotEmpty()
            val hasEvenHF = evenHeader.paragraphs.isNotEmpty() || evenHeader.images.isNotEmpty() || evenHeader.tables.isNotEmpty() ||
                evenFooter.paragraphs.isNotEmpty() || evenFooter.images.isNotEmpty() || evenFooter.tables.isNotEmpty()

            var pageWidthPt = 595f
            var pageHeightPt = 842f
            var marginLeftPt = 54f
            var marginRightPt = 54f
            var marginTopPt = 54f
            var marginBottomPt = 54f
            val sections = mutableListOf<WordSectionProperties>()
            val sepxList = runCatching { doc.sectionTable?.sections }.getOrNull()

            val numSec = runCatching { range.numSections() }.getOrDefault(0)
            if (numSec > 0) {
                for (sIdx in 0 until numSec) {
                    val sec = range.getSection(sIdx)
                    val sepxProps = runCatching { sepxList?.getOrNull(sIdx)?.sectionProperties }.getOrNull()
                    var pw = (sec.pageWidth / 20f).takeIf { it in 250f..1600f } ?: 595f
                    var ph = (sec.pageHeight / 20f).takeIf { it in 250f..1800f } ?: 842f
                    val isLandscape = runCatching { sepxProps?.dmOrientPage == true }.getOrDefault(false)
                    if (isLandscape && pw < ph) {
                        val tmp = pw; pw = ph; ph = tmp
                    }
                    val ml = (sec.marginLeft / 20f).takeIf { it in 18f..144f } ?: 54f
                    val mr = (sec.marginRight / 20f).takeIf { it in 18f..144f } ?: 54f
                    val mt = (sec.marginTop / 20f).takeIf { it in 18f..144f } ?: 54f
                    val mb = (sec.marginBottom / 20f).takeIf { it in 18f..144f } ?: 54f
                    val hdrDist = runCatching { (sepxProps!!.dyaHdrTop / 20f).takeIf { it in 12f..144f } }.getOrNull() ?: 36f
                    val ftrDist = runCatching { (sepxProps!!.dyaHdrBottom / 20f).takeIf { it in 12f..144f } }.getOrNull() ?: 36f
                    val colCount = runCatching { sec.numColumns.coerceIn(1, 4) }.getOrDefault(1)
                    val colSpacing = runCatching { (sec.distanceBetweenColumns / 20f).takeIf { it in 6f..72f } }.getOrNull() ?: 18f
                    val breakType = mapHwpfBreakCode(runCatching { sepxProps?.bkc?.toInt() }.getOrNull())
                    val titlePg = runCatching { sepxProps?.fTitlePage == true }.getOrDefault(false) ||
                        (sIdx == 0 && hasFirstPageHF)
                    val grpfIhdt = runCatching { sepxProps?.grpfIhdt?.toInt() ?: 0 }.getOrDefault(0)

                    // Section 0 uses HeaderStories subranges; later sections inherit via WordLayoutEngine unless grpfIhdt indicates empty
                    val secOddHeader = if (sIdx == 0) oddHeader else null
                    val secFirstHeader = if (sIdx == 0 && (hasFirstPageHF || titlePg)) firstHeader.takeIf { hasFirstPageHF } else null
                    val secEvenHeader = if (sIdx == 0 && hasEvenHF) evenHeader else null
                    val secOddFooter = if (sIdx == 0) oddFooter else null
                    val secFirstFooter = if (sIdx == 0 && (hasFirstPageHF || titlePg)) firstFooter.takeIf { hasFirstPageHF } else null
                    val secEvenFooter = if (sIdx == 0 && hasEvenHF) evenFooter else null

                    if (sIdx == 0) {
                        pageWidthPt = pw
                        pageHeightPt = ph
                        marginLeftPt = ml
                        marginRightPt = mr
                        marginTopPt = mt
                        marginBottomPt = mb
                    }

                    val secProps = WordSectionProperties(
                        pageWidthPt = pw,
                        pageHeightPt = ph,
                        marginLeftPt = ml,
                        marginRightPt = mr,
                        marginTopPt = mt,
                        marginBottomPt = mb,
                        breakType = breakType,
                        columnCount = colCount,
                        columnSpacingPt = colSpacing,
                        headerDistancePt = hdrDist,
                        footerDistancePt = ftrDist,
                        headerContent = secOddHeader,
                        footerContent = secOddFooter,
                        differentFirstPage = titlePg || (grpfIhdt and 0x30) != 0,
                        firstHeaderContent = secFirstHeader,
                        evenHeaderContent = secEvenHeader,
                        firstFooterContent = secFirstFooter,
                        evenFooterContent = secEvenFooter
                    )
                    sections.add(secProps)

                    parseRangeBlocks(sec, blocks, picturesTable, officeDrawings, listTables)
                    if (sIdx < numSec - 1) {
                        blocks.add(WordBlock.SectionBreak(sectionProperties = secProps))
                    }
                }
            } else {
                parseRangeBlocks(range, blocks, picturesTable, officeDrawings, listTables)
            }

            WordDocumentModel(
                title = file.nameWithoutExtension,
                blocks = blocks,
                headerText = headerText,
                footerText = footerText,
                pageWidthPt = pageWidthPt,
                pageHeightPt = pageHeightPt,
                marginLeftPt = marginLeftPt,
                marginRightPt = marginRightPt,
                marginTopPt = marginTopPt,
                marginBottomPt = marginBottomPt,
                columnCount = sections.firstOrNull()?.columnCount ?: 1,
                isLegacyDoc = true,
                sourceFile = file,
                headerContent = oddHeader,
                footerContent = oddFooter,
                finalSectionProperties = sections.lastOrNull(),
                evenAndOddHeaders = hasEvenHF
            )
        }
    }

    internal fun mapHwpfBreakCode(bkc: Int?): WordSectionBreakType = when (bkc) {
        0 -> WordSectionBreakType.CONTINUOUS
        3 -> WordSectionBreakType.EVEN_PAGE
        4 -> WordSectionBreakType.ODD_PAGE
        else -> WordSectionBreakType.NEXT_PAGE
    }

    private fun parseRangeBlocks(
        subRange: org.apache.poi.hwpf.usermodel.Range,
        blocks: MutableList<WordBlock>,
        picturesTable: PicturesTable?,
        officeDrawings: OfficeDrawings?,
        listTables: ListTables?
    ) {
        val numParagraphs = subRange.numParagraphs()
        var i = 0
        while (i < numParagraphs) {
            val p = subRange.getParagraph(i)
            if (p.isInTable) {
                val tableLevel = p.tableLevel
                val table = runCatching { subRange.getTable(p) }.getOrNull()
                if (table != null) {
                    blocks.add(parseHwpfTable(table, tableLevel, picturesTable, officeDrawings, listTables))
                    while (i < numParagraphs && subRange.getParagraph(i).isInTable && subRange.getParagraph(i).tableLevel >= tableLevel) {
                        i++
                    }
                    continue
                }
            }
            if (p.pageBreakBefore()) {
                blocks.add(WordBlock.PageBreak())
            }
            blocks.addAll(convertParagraphWithImages(p, picturesTable, officeDrawings, listTables))
            i++
        }
    }

    private fun extractHeaderFooterSubrange(
        sub: org.apache.poi.hwpf.usermodel.Range?,
        picturesTable: PicturesTable?,
        headerOfficeDrawings: OfficeDrawings?,
        listTables: ListTables?
    ): WordHeaderFooterContent {
        if (sub == null) return WordHeaderFooterContent()
        val paragraphs = mutableListOf<WordBlock.Paragraph>()
        val images = mutableListOf<WordBlock.Image>()
        val tables = mutableListOf<WordBlock.Table>()
        runCatching {
            val numP = sub.numParagraphs()
            var idx = 0
            while (idx < numP) {
                val p = sub.getParagraph(idx)
                if (p.isInTable) {
                    val tbl = runCatching { sub.getTable(p) }.getOrNull()
                    if (tbl != null) {
                        val lvl = p.tableLevel
                        tables.add(parseHwpfTable(tbl, lvl, picturesTable, headerOfficeDrawings, listTables))
                        while (idx < numP && sub.getParagraph(idx).isInTable && sub.getParagraph(idx).tableLevel >= lvl) {
                            idx++
                        }
                        continue
                    }
                }
                convertParagraphWithImages(p, picturesTable, headerOfficeDrawings, listTables).forEach { blk ->
                    when (blk) {
                        is WordBlock.Paragraph -> if (blk.runs.any { it.text.isNotEmpty() }) paragraphs.add(blk)
                        is WordBlock.Image -> images.add(blk)
                        else -> Unit
                    }
                }
                idx++
            }
        }
        return WordHeaderFooterContent(paragraphs = paragraphs, images = images, tables = tables)
    }

    private fun parseHwpfTable(
        table: org.apache.poi.hwpf.usermodel.Table,
        tableLevel: Int,
        picturesTable: PicturesTable?,
        officeDrawings: OfficeDrawings?,
        listTables: ListTables? = null
    ): WordBlock.Table {
        val tableRows = mutableListOf<TableRow>()
        for (r in 0 until table.numRows()) {
            val hwpfRow = table.getRow(r)
            val cells = mutableListOf<TableCell>()
            for (c in 0 until hwpfRow.numCells()) {
                val hwpfCell = hwpfRow.getCell(c)
                val cellContentBlocks = mutableListOf<WordBlock>()
                val nestedTables = mutableListOf<WordBlock.Table>()
                var cpIdx = 0
                val totalCellParas = hwpfCell.numParagraphs()
                while (cpIdx < totalCellParas) {
                    val cp = hwpfCell.getParagraph(cpIdx)
                    if (cp.isInTable && cp.tableLevel > tableLevel) {
                        val nestedLevel = cp.tableLevel
                        val nestedTbl = runCatching { hwpfCell.getTable(cp) }.getOrNull()
                        if (nestedTbl != null) {
                            nestedTables.add(parseHwpfTable(nestedTbl, nestedLevel, picturesTable, officeDrawings, listTables))
                            while (cpIdx < totalCellParas &&
                                hwpfCell.getParagraph(cpIdx).isInTable &&
                                hwpfCell.getParagraph(cpIdx).tableLevel >= nestedLevel
                            ) {
                                cpIdx++
                            }
                            continue
                        }
                    }
                    cellContentBlocks.addAll(convertParagraphWithImages(cp, picturesTable, officeDrawings, listTables))
                    cpIdx++
                }
                val cellWidthPt = runCatching {
                    (hwpfCell.width / 20f).takeIf { it >= 24f }
                }.getOrNull()
                val vMerge = when {
                    hwpfCell.isFirstVerticallyMerged -> "restart"
                    hwpfCell.isVerticallyMerged -> "continue"
                    else -> null
                }
                val vAlign = when (hwpfCell.vertAlign.toInt()) {
                    1 -> WordVerticalAlignment.CENTER
                    2 -> WordVerticalAlignment.BOTTOM
                    else -> WordVerticalAlignment.TOP
                }
                val cellBorderColor = runCatching {
                    val ico = hwpfCell.brcTop?.color?.toInt() ?: 0
                    if (ico > 0) mapHwpfColor(ico) else null
                }.getOrNull()
                cells.add(
                    TableCell(
                        paragraphs = cellContentBlocks.filterIsInstance<WordBlock.Paragraph>(),
                        contentBlocks = cellContentBlocks,
                        nestedTables = nestedTables,
                        widthPt = cellWidthPt,
                        verticalMerge = vMerge,
                        verticalAlignment = vAlign,
                        borderColorArgb = cellBorderColor
                    )
                )
            }
            tableRows.add(TableRow(cells = cells, isHeader = (r == 0)))
        }
        return WordBlock.Table(rows = tableRows)
    }

    private fun convertParagraphWithImages(
        p: Paragraph,
        picturesTable: PicturesTable?,
        officeDrawings: OfficeDrawings?,
        listTables: ListTables? = null
    ): List<WordBlock> {
        val runItems = mutableListOf<HwpfRunData>()
        val allTextRuns = mutableListOf<WordTextRun>()

        for (rIdx in 0 until p.numCharacterRuns()) {
            val cr = p.getCharacterRun(rIdx)
            val isInlinePic = picturesTable != null &&
                runCatching { picturesTable.hasPicture(cr) || picturesTable.hasEscherPicture(cr) }.getOrDefault(false)

            if (isInlinePic) {
                val pic = runCatching { picturesTable!!.extractPicture(cr, true) }.getOrNull()
                val bytes = runCatching { pic?.content }.getOrNull()
                if (pic != null && bytes != null && bytes.isNotEmpty()) {
                    runItems.add(
                        HwpfRunData(
                            textRun = null,
                            inlinePicture = HwpfInlinePicture(
                                bytes = bytes,
                                extension = pic.suggestFileExtension().orEmpty().ifBlank { "png" },
                                dxaGoal = pic.dxaGoal,
                                dyaGoal = pic.dyaGoal,
                                hScale = pic.horizontalScalingFactor,
                                vScale = pic.verticalScalingFactor
                            )
                        )
                    )
                } else {
                    runItems.add(HwpfRunData(textRun = null, hasUnsupportedPicture = true))
                }
                continue
            }

            val od = officeDrawings?.let { runCatching { it.getOfficeDrawingAt(cr.startOffset) }.getOrNull() }
            if (od != null) {
                val bytes = runCatching { od.pictureData }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    val relH = when (runCatching { od.horizontalRelative }.getOrNull()) {
                        OfficeDrawing.HorizontalRelativeElement.PAGE -> "page"
                        OfficeDrawing.HorizontalRelativeElement.MARGIN -> "margin"
                        else -> "paragraph"
                    }
                    val relV = when (runCatching { od.verticalRelativeElement }.getOrNull()) {
                        OfficeDrawing.VerticalRelativeElement.PAGE -> "page"
                        OfficeDrawing.VerticalRelativeElement.MARGIN -> "margin"
                        else -> "paragraph"
                    }
                    runItems.add(
                        HwpfRunData(
                            textRun = null,
                            floatingPicture = HwpfFloatingPicture(
                                bytes = bytes,
                                leftTwips = od.rectangleLeft,
                                topTwips = od.rectangleTop,
                                rightTwips = od.rectangleRight,
                                bottomTwips = od.rectangleBottom,
                                relativeFromH = relH,
                                relativeFromV = relV
                            )
                        )
                    )
                } else {
                    runItems.add(HwpfRunData(textRun = null, hasUnsupportedPicture = true))
                }
                continue
            }

            val tr = convertCharacterRunToTextRun(cr)
            if (tr != null) {
                allTextRuns.add(tr)
                runItems.add(HwpfRunData(textRun = tr))
            }
        }

        val props = extractParagraphStyleProps(p, allTextRuns, listTables)
        return splitParagraphRunsAndImages(runItems, props, ::decodeImageBounds)
    }

    internal fun splitParagraphRunsAndImages(
        runItems: List<HwpfRunData>,
        props: ParagraphStyleProps,
        decodeBounds: (ByteArray) -> Pair<Int, Int>?
    ): List<WordBlock> {
        val out = mutableListOf<WordBlock>()
        val currentRuns = mutableListOf<WordTextRun>()
        var isFirstParagraphChunk = true

        fun flushRuns() {
            if (currentRuns.any { it.text.isNotEmpty() }) {
                out.add(
                    WordBlock.Paragraph(
                        runs = currentRuns.toList(),
                        alignment = props.alignment,
                        headingLevel = if (isFirstParagraphChunk) props.headingLevel else 0,
                        listType = if (isFirstParagraphChunk) props.listType else WordListType.NONE,
                        listLevel = props.listLevel,
                        listNumberFormat = props.listNumberFormat,
                        spaceBeforePt = if (isFirstParagraphChunk) props.spaceBeforePt else 0f,
                        spaceAfterPt = props.spaceAfterPt,
                        lineSpacingMultiplier = props.lineSpacingMultiplier,
                        indentLeftPt = props.indentLeftPt,
                        indentRightPt = props.indentRightPt,
                        firstLineIndentPt = if (isFirstParagraphChunk) props.firstLineIndentPt else 0f
                    )
                )
                isFirstParagraphChunk = false
            }
            currentRuns.clear()
        }

        for (item in runItems) {
            item.textRun?.let {
                currentRuns.add(it)
                return@let
            }

            val inlinePic = item.inlinePicture
            if (inlinePic != null) {
                flushRuns()
                val decoded = decodeBounds(inlinePic.bytes)
                if (decoded == null) {
                    out.add(WordBlock.Fallback(title = "Image", detail = "Unsupported or corrupted .doc image"))
                } else {
                    val (bmpW, bmpH) = decoded
                    val (wPt, hPt) = computeImageDimensionsPt(
                        dxaGoal = inlinePic.dxaGoal,
                        dyaGoal = inlinePic.dyaGoal,
                        hScale = inlinePic.hScale,
                        vScale = inlinePic.vScale,
                        bmpW = bmpW,
                        bmpH = bmpH
                    )
                    out.add(
                        WordBlock.Image(
                            imageBytes = inlinePic.bytes,
                            extension = inlinePic.extension,
                            widthPt = wPt,
                            heightPt = hPt,
                            alignment = props.alignment,
                            positionType = WordImagePositionType.INLINE
                        )
                    )
                }
                continue
            }

            val floatingPic = item.floatingPicture
            if (floatingPic != null) {
                flushRuns()
                val decoded = decodeBounds(floatingPic.bytes)
                if (decoded == null) {
                    out.add(WordBlock.Fallback(title = "Image", detail = "Unsupported or corrupted .doc drawing"))
                } else {
                    val (bmpW, bmpH) = decoded
                    val rectW = ((floatingPic.rightTwips - floatingPic.leftTwips) / 20f).takeIf { it >= 8f }
                    val rectH = ((floatingPic.bottomTwips - floatingPic.topTwips) / 20f).takeIf { it >= 8f }
                    val (fallbackW, fallbackH) = scaleBitmapToMaxWidth(bmpW, bmpH, 440f)
                    out.add(
                        WordBlock.Image(
                            imageBytes = floatingPic.bytes,
                            extension = "png",
                            widthPt = rectW ?: fallbackW,
                            heightPt = rectH ?: fallbackH,
                            alignment = props.alignment,
                            positionType = WordImagePositionType.FLOATING,
                            anchorOffsetXPt = (floatingPic.leftTwips / 20f).coerceAtLeast(0f),
                            anchorOffsetYPt = (floatingPic.topTwips / 20f).coerceAtLeast(0f),
                            wrapMode = "wrapSquare",
                            relativeFromH = floatingPic.relativeFromH,
                            relativeFromV = floatingPic.relativeFromV
                        )
                    )
                }
                continue
            }

            if (item.hasUnsupportedPicture) {
                flushRuns()
                out.add(WordBlock.Fallback(title = "Image", detail = "Unsupported or corrupted .doc image"))
            }
        }

        flushRuns()
        return out
    }

    private fun computeImageDimensionsPt(
        dxaGoal: Int,
        dyaGoal: Int,
        hScale: Int,
        vScale: Int,
        bmpW: Int,
        bmpH: Int
    ): Pair<Float, Float> {
        if (dxaGoal > 0 && dyaGoal > 0) {
            val sx = if (hScale > 0) hScale / 1000f else 1f
            val sy = if (vScale > 0) vScale / 1000f else 1f
            val rawW = (dxaGoal / 20f) * sx
            val rawH = (dyaGoal / 20f) * sy
            if (rawW > 4f && rawH > 4f) {
                val cap = if (rawW > 480f) 480f / rawW else 1f
                return (rawW * cap) to (rawH * cap)
            }
        }
        return scaleBitmapToMaxWidth(bmpW, bmpH, 440f)
    }

    private fun scaleBitmapToMaxWidth(bmpW: Int, bmpH: Int, maxW: Float): Pair<Float, Float> {
        val w = bmpW.takeIf { it > 0 }?.toFloat() ?: 320f
        val h = bmpH.takeIf { it > 0 }?.toFloat() ?: 200f
        val scale = if (w > maxW) maxW / w else 1f
        return (w * scale) to (h * scale)
    }

    private fun decodeImageBounds(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
        }.getOrNull()
    }

    private fun convertCharacterRunToTextRun(cr: CharacterRun): WordTextRun? {
        val rawStr = cr.text() ?: ""
        val withFields = Regex("\u0013([^\u0014\u0015]*)\u0014([^\u0015]*)\u0015").replace(rawStr) { match ->
            val instr = match.groupValues[1].trim().uppercase()
            when {
                instr.startsWith("PAGE") && !instr.startsWith("PAGES") -> "{PAGE}"
                instr.startsWith("NUMPAGES") -> "{NUMPAGES}"
                else -> match.groupValues[2]
            }
        }
        val rawText = withFields
            .replace(Regex("\u0013[^\u0014\u0015]*\u0014"), "")
            .replace("\u0013", "")
            .replace("\u0014", "")
            .replace("\u0015", "")
            .replace("\u0001", "")
            .replace("\u0008", "")
            .replace("\r", "")
            .replace("\u0007", "")
            .replace("\u000B", "\n")
        if (rawText.isEmpty()) return null
        val fontSize = (cr.fontSize / 2f).coerceIn(6f, 72f)
        val runColor = mapHwpfColor(cr.color)
        val rawFontName = runCatching { cr.fontName }.getOrNull()?.takeIf { it.isNotBlank() }
        val fontFamily = when {
            rawFontName == null -> "Sans"
            rawFontName.contains("Times", ignoreCase = true) ||
                rawFontName.contains("Georgia", ignoreCase = true) ||
                rawFontName.contains("Cambria", ignoreCase = true) ||
                rawFontName.contains("Serif", ignoreCase = true) -> "Serif"
            rawFontName.contains("Courier", ignoreCase = true) ||
                rawFontName.contains("Consolas", ignoreCase = true) ||
                rawFontName.contains("Mono", ignoreCase = true) -> "Mono"
            else -> "Sans"
        }
        val highlightArgb = if (cr.isHighlighted) mapHwpfHighlight(cr.highlightedColor.toInt()) else null
        val subSuper = cr.subSuperScriptIndex.toInt()
        val letterSpacing = runCatching {
            (cr.characterSpacing / 20f).takeIf { it != 0f }?.coerceIn(-2f, 12f)
        }.getOrNull()
        return WordTextRun(
            text = rawText,
            isBold = cr.isBold,
            isItalic = cr.isItalic,
            isUnderline = cr.underlineCode != 0,
            isStrikethrough = cr.isStrikeThrough,
            fontSizeSp = fontSize,
            fontFamily = fontFamily,
            fontName = rawFontName ?: "",
            colorArgb = runColor,
            highlightColorArgb = highlightArgb,
            isSuperscript = subSuper == 1,
            isSubscript = subSuper == 2,
            letterSpacingSp = letterSpacing
        )
    }

    private fun extractParagraphStyleProps(
        p: Paragraph,
        runs: List<WordTextRun>,
        listTables: ListTables? = null
    ): ParagraphStyleProps {
        val alignment = when (p.justification) {
            1 -> WordAlignment.CENTER
            2 -> WordAlignment.RIGHT
            3 -> WordAlignment.JUSTIFY
            else -> WordAlignment.LEFT
        }
        val heading = if (p.ilvl in 0..3 && runs.isNotEmpty() && runs.all { it.isBold && it.fontSizeSp >= 14f }) {
            if (runs.first().fontSizeSp >= 18f) 1 else 2
        } else 0
        val (listType, listFormat) = resolveHwpfListTypeAndFormat(p, listTables)
        val spaceBeforePt = (p.spacingBefore / 20f).coerceIn(0f, 36f)
        val spaceAfterPt = (p.spacingAfter / 20f).coerceIn(0f, 36f).let { if (it == 0f) 4f else it }
        val indentLeftPt = (p.indentFromLeft / 20f).coerceIn(0f, 180f)
        val indentRightPt = (p.indentFromRight / 20f).coerceIn(0f, 180f)
        val firstLineIndentPt = (p.firstLineIndent / 20f).coerceIn(-72f, 72f)
        return ParagraphStyleProps(
            alignment = alignment,
            headingLevel = heading,
            listType = listType,
            listLevel = p.ilvl.coerceIn(0, 4),
            listNumberFormat = listFormat,
            spaceBeforePt = spaceBeforePt,
            spaceAfterPt = spaceAfterPt,
            lineSpacingMultiplier = 1.15f,
            indentLeftPt = indentLeftPt,
            indentRightPt = indentRightPt,
            firstLineIndentPt = firstLineIndentPt
        )
    }

    private fun resolveHwpfListTypeAndFormat(
        p: Paragraph,
        listTables: ListTables?
    ): Pair<WordListType, WordListNumberFormat> {
        if (!p.isInList) return WordListType.NONE to WordListNumberFormat.BULLET
        val nfc = runCatching {
            val lfo = listTables?.getLfo(p.ilfo) ?: return@runCatching null
            val lvl = listTables.getLevel(lfo.lsid, p.ilvl.coerceIn(0, 8)) ?: return@runCatching null
            lvl.numberFormat
        }.getOrNull()
        return if (nfc != null) {
            mapHwpfNumberFormat(nfc)
        } else {
            WordListType.BULLET to WordListNumberFormat.BULLET
        }
    }

    internal fun mapHwpfNumberFormat(nfc: Int): Pair<WordListType, WordListNumberFormat> = when (nfc) {
        0 -> WordListType.NUMBERED to WordListNumberFormat.DECIMAL
        1 -> WordListType.NUMBERED to WordListNumberFormat.UPPER_ROMAN
        2 -> WordListType.NUMBERED to WordListNumberFormat.LOWER_ROMAN
        3 -> WordListType.NUMBERED to WordListNumberFormat.UPPER_ALPHA
        4 -> WordListType.NUMBERED to WordListNumberFormat.LOWER_ALPHA
        23, 255 -> WordListType.BULLET to WordListNumberFormat.BULLET
        else -> if (nfc in 5..22) {
            WordListType.NUMBERED to WordListNumberFormat.DECIMAL
        } else {
            WordListType.BULLET to WordListNumberFormat.BULLET
        }
    }

    private fun mapHwpfColor(ico: Int): Long = when (ico) {
        2 -> 0xFF1D4ED8L // Blue
        3 -> 0xFF0891B2L // Cyan
        4 -> 0xFF15803DL // Green
        5 -> 0xFFBE185DL // Magenta
        6 -> 0xFFDC2626L // Red
        7 -> 0xFFCA8A04L // Yellow/Gold
        9 -> 0xFF1E3A8AL // Dark Blue
        10 -> 0xFF0F766EL // Dark Cyan
        11 -> 0xFF166534L // Dark Green
        12 -> 0xFF7E22CEL // Dark Magenta
        13 -> 0xFF991B1BL // Dark Red
        14 -> 0xFFA16207L // Dark Yellow
        15, 16 -> 0xFF4B5563L // Gray
        else -> 0xFF111827L // Auto / Black
    }

    private fun mapHwpfHighlight(ico: Int): Long? = when (ico) {
        2 -> 0x8890CAF9L // Blue
        3 -> 0x8880DEEAL // Cyan
        4 -> 0x88A5D6A7L // Green
        5 -> 0x88F48FB1L // Magenta
        6 -> 0x88EF9A9AL // Red
        7 -> 0x99FFEB3BL // Yellow
        else -> null
    }
}
