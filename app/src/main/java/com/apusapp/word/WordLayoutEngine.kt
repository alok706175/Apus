package com.apusapp.word

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SuperscriptSpan
import android.text.style.SubscriptSpan
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * True metric pagination engine for Word documents (.docx / .doc).
 * Uses Android StaticLayout and real font metrics in document point space (1 pt = 1/72 inch)
 * to compute accurate line wrapping, paragraph spacing, table row/cell heights (with gridSpan & vMerge),
 * inline/floating image placement, and rich header/footer reservation.
 */
object WordLayoutEngine {

    sealed class LaidOutElement {
        abstract val xPt: Float
        abstract val yPt: Float
        abstract val widthPt: Float
        abstract val heightPt: Float

        data class Paragraph(
            val block: WordBlock.Paragraph,
            val prefix: String,
            override val xPt: Float,
            override val yPt: Float,
            override val widthPt: Float,
            override val heightPt: Float,
            val staticLayout: StaticLayout,
            val backgroundColorArgb: Long? = null,
            val sourceCharStart: Int = 0,
            val sourceCharEnd: Int = staticLayout.text.length
        ) : LaidOutElement()

        data class Image(
            val block: WordBlock.Image,
            override val xPt: Float,
            override val yPt: Float,
            override val widthPt: Float,
            override val heightPt: Float
        ) : LaidOutElement()

        data class Table(
            val block: WordBlock.Table,
            override val xPt: Float,
            override val yPt: Float,
            override val widthPt: Float,
            override val heightPt: Float,
            val cells: List<LaidOutTableCell>
        ) : LaidOutElement()

        data class Chart(
            val block: WordBlock.Chart,
            override val xPt: Float,
            override val yPt: Float,
            override val widthPt: Float,
            override val heightPt: Float
        ) : LaidOutElement()

        data class MathBlock(
            val block: WordBlock.MathBlock,
            override val xPt: Float,
            override val yPt: Float,
            override val widthPt: Float,
            override val heightPt: Float,
            val measured: WordMathRenderer.MeasuredBox
        ) : LaidOutElement()

        data class SmartArt(
            val block: WordBlock.SmartArt,
            override val xPt: Float,
            override val yPt: Float,
            override val widthPt: Float,
            override val heightPt: Float
        ) : LaidOutElement()

        data class TextBox(
            val block: WordBlock.TextBox,
            override val xPt: Float,
            override val yPt: Float,
            override val widthPt: Float,
            override val heightPt: Float,
            val paragraphs: List<LaidOutCellParagraph>
        ) : LaidOutElement()

        data class Fallback(
            val block: WordBlock.Fallback,
            override val xPt: Float,
            override val yPt: Float,
            override val widthPt: Float,
            override val heightPt: Float
        ) : LaidOutElement()
    }

    data class LaidOutCellParagraph(
        val block: WordBlock.Paragraph,
        val staticLayout: StaticLayout,
        val yOffsetPt: Float,
        val heightPt: Float
    )

    data class LaidOutCellImage(
        val block: WordBlock.Image,
        val xOffsetPt: Float,
        val yOffsetPt: Float,
        val widthPt: Float,
        val heightPt: Float
    )

    data class LaidOutCellFallback(
        val block: WordBlock.Fallback,
        val xOffsetPt: Float,
        val yOffsetPt: Float,
        val widthPt: Float,
        val heightPt: Float
    )

    data class LaidOutTableCell(
        val cell: TableCell,
        val rowIndex: Int,
        val colIndex: Int,
        val colSpan: Int,
        val rowSpan: Int,
        val xPt: Float,
        val yPt: Float,
        val widthPt: Float,
        val heightPt: Float,
        val paragraphs: List<LaidOutCellParagraph>,
        val backgroundColorArgb: Long?,
        val borderColorArgb: Long,
        val borderWidthPt: Float,
        val hasBorders: Boolean,
        val paddingLeftPt: Float = 5f,
        val paddingRightPt: Float = 5f,
        val nestedTables: List<LaidOutElement.Table> = emptyList(),
        val borders: WordCellBorders? = null,
        val borderStyle: WordBorderStyle = WordBorderStyle.SINGLE,
        val images: List<LaidOutCellImage> = emptyList(),
        val fallbacks: List<LaidOutCellFallback> = emptyList()
    )

    data class LaidOutHyperlink(
        val xPt: Float,
        val yPt: Float,
        val widthPt: Float,
        val heightPt: Float,
        val url: String = "",
        val anchor: String? = null
    )

    data class LaidOutBookmarkTarget(
        val name: String,
        val id: String,
        val pageIndex: Int,
        val yPt: Float
    )

    data class OutlineEntry(
        val title: String,
        val headingLevel: Int,
        val pageIndex: Int
    )

    data class WordLaidOutPage(
        val pageIndex: Int,
        val elements: List<LaidOutElement>,
        val searchableText: String,
        val hyperlinks: List<LaidOutHyperlink> = emptyList(),
        val pageWidthPt: Float = 595f,
        val pageHeightPt: Float = 842f,
        val marginLeftPt: Float = 54f,
        val marginRightPt: Float = 54f,
        val marginTopPt: Float = 54f,
        val marginBottomPt: Float = 54f,
        val headerElements: List<LaidOutElement> = emptyList(),
        val footerElements: List<LaidOutElement> = emptyList(),
        val pageBorderColorArgb: Long? = null,
        val columnCount: Int = 1
    )

    data class WordLayoutResult(
        val pages: List<WordLaidOutPage>,
        val pageWidthPt: Float,
        val pageHeightPt: Float,
        val marginLeftPt: Float,
        val marginRightPt: Float,
        val marginTopPt: Float,
        val marginBottomPt: Float,
        val headerElements: List<LaidOutElement>,
        val footerElements: List<LaidOutElement>,
        val headerTopPt: Float,
        val footerTopPt: Float,
        val watermarkText: String,
        val pageBorderColorArgb: Long?,
        val outline: List<OutlineEntry> = emptyList(),
        val fontRegistry: WordEmbeddedFontRegistry? = null,
        val bookmarkTargets: Map<String, LaidOutBookmarkTarget> = emptyMap()
    ) {
        fun resolveBookmarkTarget(anchor: String): LaidOutBookmarkTarget? {
            val clean = anchor.trim().removePrefix("#")
            if (clean.isEmpty()) return null
            return bookmarkTargets[clean]
                ?: bookmarkTargets.entries.firstOrNull { it.key.equals(clean, ignoreCase = true) }?.value
        }
    }

    private data class SectionMetrics(
        val props: WordSectionProperties,
        val pageW: Float,
        val pageH: Float,
        val marginL: Float,
        val marginR: Float,
        val marginT: Float,
        val marginB: Float,
        val contentW: Float,
        val headerElements: List<LaidOutElement>,
        val footerElements: List<LaidOutElement>,
        val firstHeaderElements: List<LaidOutElement>,
        val firstFooterElements: List<LaidOutElement>,
        val evenHeaderElements: List<LaidOutElement>,
        val evenFooterElements: List<LaidOutElement>,
        val headerTopPt: Float,
        val footerTopPt: Float,
        val bodyTopY: Float,
        val bodyBottomY: Float,
        val bodyHeight: Float,
        val columnCount: Int
    ) {
        fun headerForPage(isFirstOfSection: Boolean, isEvenPage: Boolean, evenAndOdd: Boolean): List<LaidOutElement> =
            when {
                isFirstOfSection && props.differentFirstPage && props.firstHeaderContent != null -> firstHeaderElements
                isEvenPage && evenAndOdd && props.evenHeaderContent != null -> evenHeaderElements
                else -> headerElements
            }

        fun footerForPage(isFirstOfSection: Boolean, isEvenPage: Boolean, evenAndOdd: Boolean): List<LaidOutElement> =
            when {
                isFirstOfSection && props.differentFirstPage && props.firstFooterContent != null -> firstFooterElements
                isEvenPage && evenAndOdd && props.evenFooterContent != null -> evenFooterElements
                else -> footerElements
            }
    }

    private fun layoutHeaderContent(
        content: WordHeaderFooterContent,
        fallbackText: String,
        marginL: Float,
        contentW: Float,
        headerTopPt: Float,
        pageH: Float,
        doc: WordDocumentModel
    ): Pair<List<LaidOutElement>, Float> {
        val elements = mutableListOf<LaidOutElement>()
        val paras = content.paragraphs.ifEmpty {
            if (fallbackText.isNotBlank()) {
                listOf(
                    WordBlock.Paragraph(
                        runs = listOf(WordTextRun(text = fallbackText, fontSizeSp = 9.5f, colorArgb = 0xFF6B7280L)),
                        alignment = WordAlignment.CENTER,
                        spaceAfterPt = 2f
                    )
                )
            } else emptyList()
        }
        var hy = headerTopPt
        for (hp in paras) {
            val lp = measureParagraph(hp, prefix = "", xPt = marginL, yPt = hy, maxWidthPt = contentW, fontRegistry = doc.embeddedFontRegistry)
            elements.add(lp)
            hy += lp.heightPt + hp.spaceAfterPt.coerceAtMost(4f)
        }
        for (tbl in content.tables) {
            val laidOut = layoutTableWithPageBreaks(
                table = tbl,
                xPt = marginL,
                contentWidthPt = contentW,
                startY = hy,
                bodyTopY = hy,
                bodyBottomY = pageH * 0.25f,
                isPageEmpty = true,
                fontRegistry = doc.embeddedFontRegistry
            )
            laidOut.firstOrNull()?.let { t ->
                elements.add(t)
                hy += t.heightPt + 2f
            }
        }
        for (hImg in content.images) {
            val maxImgW = contentW.coerceAtMost(140f)
            val maxImgH = 36f
            val scale = minOf(1f, maxImgW / hImg.widthPt.coerceAtLeast(1f), maxImgH / hImg.heightPt.coerceAtLeast(1f))
            val iw = hImg.widthPt * scale
            val ih = hImg.heightPt * scale
            elements.add(LaidOutElement.Image(hImg, marginL, hy, iw, ih))
            hy += ih + 2f
        }
        val heightPt = if (elements.isNotEmpty()) (hy - headerTopPt).coerceAtMost(pageH * 0.18f) else 0f
        return elements to heightPt
    }

    private fun layoutFooterContent(
        content: WordHeaderFooterContent,
        fallbackText: String,
        marginL: Float,
        marginB: Float,
        contentW: Float,
        pageH: Float,
        doc: WordDocumentModel
    ): Pair<List<LaidOutElement>, Float> {
        val paras = content.paragraphs.ifEmpty {
            if (fallbackText.isNotBlank()) {
                listOf(
                    WordBlock.Paragraph(
                        runs = listOf(WordTextRun(text = fallbackText, fontSizeSp = 9.5f, colorArgb = 0xFF6B7280L)),
                        alignment = WordAlignment.CENTER,
                        spaceAfterPt = 0f
                    )
                )
            } else emptyList()
        }
        var fy = 0f
        val temp = mutableListOf<LaidOutElement>()
        for (fp in paras) {
            val lp = measureParagraph(fp, prefix = "", xPt = marginL, yPt = fy, maxWidthPt = contentW, fontRegistry = doc.embeddedFontRegistry)
            temp.add(lp)
            fy += lp.heightPt + fp.spaceAfterPt.coerceAtMost(4f)
        }
        for (tbl in content.tables) {
            val laidOut = layoutTableWithPageBreaks(
                table = tbl,
                xPt = marginL,
                contentWidthPt = contentW,
                startY = fy,
                bodyTopY = fy,
                bodyBottomY = pageH * 0.25f,
                isPageEmpty = true,
                fontRegistry = doc.embeddedFontRegistry
            )
            laidOut.firstOrNull()?.let { t ->
                temp.add(t)
                fy += t.heightPt + 2f
            }
        }
        for (fImg in content.images) {
            val maxImgW = contentW.coerceAtMost(140f)
            val maxImgH = 36f
            val scale = minOf(1f, maxImgW / fImg.widthPt.coerceAtLeast(1f), maxImgH / fImg.heightPt.coerceAtLeast(1f))
            val iw = fImg.widthPt * scale
            val ih = fImg.heightPt * scale
            temp.add(LaidOutElement.Image(fImg, marginL, fy, iw, ih))
            fy += ih + 2f
        }
        val footerHeightPt = fy.coerceAtMost(pageH * 0.15f)
        val footerTopPt = (pageH - (marginB * 0.35f).coerceAtLeast(10f) - footerHeightPt).coerceAtLeast(pageH * 0.8f)
        val shifted = temp.map { el ->
            when (el) {
                is LaidOutElement.Paragraph -> el.copy(yPt = footerTopPt + el.yPt)
                is LaidOutElement.Image -> el.copy(yPt = footerTopPt + el.yPt)
                is LaidOutElement.Table -> el.copy(yPt = footerTopPt + el.yPt)
                is LaidOutElement.Chart -> el.copy(yPt = footerTopPt + el.yPt)
                is LaidOutElement.MathBlock -> el.copy(yPt = footerTopPt + el.yPt)
                is LaidOutElement.SmartArt -> el.copy(yPt = footerTopPt + el.yPt)
                is LaidOutElement.TextBox -> el.copy(yPt = footerTopPt + el.yPt)
                is LaidOutElement.Fallback -> el.copy(yPt = footerTopPt + el.yPt)
            }
        }
        return shifted to footerTopPt
    }

    private fun computeSectionMetrics(props: WordSectionProperties, doc: WordDocumentModel): SectionMetrics {
        val pageW = props.pageWidthPt.coerceAtLeast(180f)
        val pageH = props.pageHeightPt.coerceAtLeast(240f)
        val marginL = props.marginLeftPt.coerceIn(12f, pageW * 0.35f)
        val marginR = props.marginRightPt.coerceIn(12f, pageW * 0.35f)
        val marginT = props.marginTopPt.coerceIn(12f, pageH * 0.3f)
        val marginB = props.marginBottomPt.coerceIn(12f, pageH * 0.3f)
        val contentW = (pageW - marginL - marginR).coerceAtLeast(72f)

        val hasSectionHeader = props.headerContent != null || props.firstHeaderContent != null || props.evenHeaderContent != null
        val hasSectionFooter = props.footerContent != null || props.firstFooterContent != null || props.evenFooterContent != null

        val defaultHeaderSrc = if (hasSectionHeader) (props.headerContent ?: WordHeaderFooterContent()) else doc.headerContent
        val defaultFooterSrc = if (hasSectionFooter) (props.footerContent ?: WordHeaderFooterContent()) else doc.footerContent
        val fallbackHeaderText = if (hasSectionHeader) "" else doc.headerText
        val fallbackFooterText = if (hasSectionFooter) "" else doc.footerText

        val headerTopPt = (marginT * 0.38f).coerceAtLeast(10f)
        val (headerElements, defHeaderH) = layoutHeaderContent(defaultHeaderSrc, fallbackHeaderText, marginL, contentW, headerTopPt, pageH, doc)
        val (firstHeaderElements, firstHeaderH) = if (props.differentFirstPage && props.firstHeaderContent != null) {
            layoutHeaderContent(props.firstHeaderContent, "", marginL, contentW, headerTopPt, pageH, doc)
        } else emptyList<LaidOutElement>() to 0f
        val (evenHeaderElements, evenHeaderH) = if (doc.evenAndOddHeaders && props.evenHeaderContent != null) {
            layoutHeaderContent(props.evenHeaderContent, "", marginL, contentW, headerTopPt, pageH, doc)
        } else emptyList<LaidOutElement>() to 0f

        val maxHeaderH = maxOf(defHeaderH, firstHeaderH, evenHeaderH)
        val hasAnyHeader = headerElements.isNotEmpty() || firstHeaderElements.isNotEmpty() || evenHeaderElements.isNotEmpty()

        val (footerElements, defFooterTop) = layoutFooterContent(defaultFooterSrc, fallbackFooterText, marginL, marginB, contentW, pageH, doc)
        val (firstFooterElements, firstFooterTop) = if (props.differentFirstPage && props.firstFooterContent != null) {
            layoutFooterContent(props.firstFooterContent, "", marginL, marginB, contentW, pageH, doc)
        } else emptyList<LaidOutElement>() to pageH
        val (evenFooterElements, evenFooterTop) = if (doc.evenAndOddHeaders && props.evenFooterContent != null) {
            layoutFooterContent(props.evenFooterContent, "", marginL, marginB, contentW, pageH, doc)
        } else emptyList<LaidOutElement>() to pageH

        val hasAnyFooter = footerElements.isNotEmpty() || firstFooterElements.isNotEmpty() || evenFooterElements.isNotEmpty()
        val minFooterTop = minOf(
            if (footerElements.isNotEmpty()) defFooterTop else pageH,
            if (firstFooterElements.isNotEmpty()) firstFooterTop else pageH,
            if (evenFooterElements.isNotEmpty()) evenFooterTop else pageH
        )

        val bodyTopY = max(marginT, if (hasAnyHeader) headerTopPt + maxHeaderH + 8f else marginT)
        val bodyBottomY = minOf(pageH - marginB, if (hasAnyFooter) minFooterTop - 8f else pageH - marginB)
        val bodyHeight = (bodyBottomY - bodyTopY).coerceAtLeast(120f)
        return SectionMetrics(
            props = props,
            pageW = pageW,
            pageH = pageH,
            marginL = marginL,
            marginR = marginR,
            marginT = marginT,
            marginB = marginB,
            contentW = contentW,
            headerElements = headerElements,
            footerElements = footerElements,
            firstHeaderElements = firstHeaderElements,
            firstFooterElements = firstFooterElements,
            evenHeaderElements = evenHeaderElements,
            evenFooterElements = evenFooterElements,
            headerTopPt = headerTopPt,
            footerTopPt = defFooterTop,
            bodyTopY = bodyTopY,
            bodyBottomY = bodyBottomY,
            bodyHeight = bodyHeight,
            columnCount = props.columnCount.coerceIn(1, 4)
        )
    }

    fun layout(doc: WordDocumentModel): WordLayoutResult {
        val defaultProps = WordSectionProperties(
            pageWidthPt = doc.pageWidthPt,
            pageHeightPt = doc.pageHeightPt,
            marginLeftPt = doc.marginLeftPt,
            marginRightPt = doc.marginRightPt,
            marginTopPt = doc.marginTopPt,
            marginBottomPt = doc.marginBottomPt,
            columnCount = doc.columnCount,
            pageBorderColorArgb = doc.pageBorderColorArgb,
            headerContent = doc.headerContent,
            footerContent = doc.footerContent
        )

        // Split blocks into (sectionBlocks, sectionProperties) chunks
        val sections = mutableListOf<Pair<List<WordBlock>, WordSectionProperties>>()
        var accBlocks = mutableListOf<WordBlock>()
        for (b in doc.blocks) {
            if (b is WordBlock.SectionBreak) {
                sections.add(accBlocks to b.sectionProperties)
                accBlocks = mutableListOf()
            } else {
                accBlocks.add(b)
            }
        }
        val tailProps = doc.finalSectionProperties ?: defaultProps
        if (accBlocks.isNotEmpty() || sections.isEmpty()) {
            sections.add(accBlocks to tailProps)
        }

        val firstMetrics = computeSectionMetrics(sections.first().second, doc)
        var activeMetrics = firstMetrics

        val pages = mutableListOf<WordLaidOutPage>()
        val outlineEntries = mutableListOf<OutlineEntry>()
        val seenOutlineBlockIds = mutableSetOf<Long>()
        val bookmarkTargets = linkedMapOf<String, LaidOutBookmarkTarget>()
        var currentElements = mutableListOf<LaidOutElement>()
        val activeFloatingBoxes = mutableListOf<FloatingBox>()
        val currentSearchText = StringBuilder()
        var cursorY = activeMetrics.bodyTopY
        var curColumn = 0
        val levelCounters = IntArray(5) { 1 }
        var isFirstPageOfSection = true

        fun flushPage() {
            val pageIdx = pages.size
            val isEvenPage = ((pageIdx + 1) % 2 == 0)
            val pageLinks = mutableListOf<LaidOutHyperlink>()
            currentElements.forEach { el ->
                when (el) {
                    is LaidOutElement.Paragraph -> {
                        if (el.block.headingLevel in 1..4 && seenOutlineBlockIds.add(el.block.id)) {
                            val title = el.block.plainText().trim()
                            if (title.isNotEmpty()) {
                                outlineEntries.add(OutlineEntry(title, el.block.headingLevel, pageIdx))
                            }
                        }
                        extractHyperlinks(el, pageLinks)
                        el.block.bookmarks.forEach { bm ->
                            if (!bookmarkTargets.containsKey(bm.name)) {
                                val off = bm.startOffset.coerceIn(0, el.staticLayout.text.length)
                                val line = el.staticLayout.getLineForOffset(off)
                                val bmY = el.yPt + el.staticLayout.getLineTop(line).toFloat()
                                bookmarkTargets[bm.name] = LaidOutBookmarkTarget(bm.name, bm.id, pageIdx, bmY)
                            }
                        }
                    }
                    is LaidOutElement.Table -> {
                        el.cells.forEach { c ->
                            c.paragraphs.forEach { cp ->
                                val cellPara = LaidOutElement.Paragraph(
                                    block = cp.block,
                                    prefix = "",
                                    xPt = c.xPt + c.paddingLeftPt,
                                    yPt = c.yPt + cp.yOffsetPt,
                                    widthPt = c.widthPt,
                                    heightPt = cp.heightPt,
                                    staticLayout = cp.staticLayout
                                )
                                extractHyperlinks(cellPara, pageLinks)
                                cp.block.bookmarks.forEach { bm ->
                                    if (!bookmarkTargets.containsKey(bm.name)) {
                                        val off = bm.startOffset.coerceIn(0, cp.staticLayout.text.length)
                                        val line = cp.staticLayout.getLineForOffset(off)
                                        val bmY = c.yPt + cp.yOffsetPt + cp.staticLayout.getLineTop(line).toFloat()
                                        bookmarkTargets[bm.name] = LaidOutBookmarkTarget(bm.name, bm.id, pageIdx, bmY)
                                    }
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }
            pages.add(
                WordLaidOutPage(
                    pageIndex = pageIdx,
                    elements = currentElements.toList(),
                    searchableText = currentSearchText.toString(),
                    hyperlinks = pageLinks,
                    pageWidthPt = activeMetrics.pageW,
                    pageHeightPt = activeMetrics.pageH,
                    marginLeftPt = activeMetrics.marginL,
                    marginRightPt = activeMetrics.marginR,
                    marginTopPt = activeMetrics.marginT,
                    marginBottomPt = activeMetrics.marginB,
                    headerElements = activeMetrics.headerForPage(isFirstPageOfSection, isEvenPage, doc.evenAndOddHeaders),
                    footerElements = activeMetrics.footerForPage(isFirstPageOfSection, isEvenPage, doc.evenAndOddHeaders),
                    pageBorderColorArgb = activeMetrics.props.pageBorderColorArgb,
                    columnCount = activeMetrics.columnCount
                )
            )
            currentElements = mutableListOf()
            activeFloatingBoxes.clear()
            currentSearchText.clear()
            cursorY = activeMetrics.bodyTopY
            curColumn = 0
            isFirstPageOfSection = false
        }

        fun advanceColumnOrPage() {
            if (curColumn + 1 < activeMetrics.columnCount) {
                curColumn++
                cursorY = activeMetrics.bodyTopY
            } else {
                flushPage()
            }
        }

        for ((secIdx, pair) in sections.withIndex()) {
            val (secBlocks, secProps) = pair

            if (secIdx > 0) {
                val prevProps = activeMetrics.props
                val hasOwnHeader = secProps.headerContent != null ||
                    secProps.firstHeaderContent != null ||
                    secProps.evenHeaderContent != null
                val hasOwnFooter = secProps.footerContent != null ||
                    secProps.firstFooterContent != null ||
                    secProps.evenFooterContent != null
                val inheritedProps = secProps.copy(
                    headerContent = if (hasOwnHeader) secProps.headerContent else prevProps.headerContent,
                    firstHeaderContent = if (hasOwnHeader) secProps.firstHeaderContent else prevProps.firstHeaderContent,
                    evenHeaderContent = if (hasOwnHeader) secProps.evenHeaderContent else prevProps.evenHeaderContent,
                    footerContent = if (hasOwnFooter) secProps.footerContent else prevProps.footerContent,
                    firstFooterContent = if (hasOwnFooter) secProps.firstFooterContent else prevProps.firstFooterContent,
                    evenFooterContent = if (hasOwnFooter) secProps.evenFooterContent else prevProps.evenFooterContent
                )
                val nextMetrics = computeSectionMetrics(inheritedProps, doc)
                val sameDimensions = nextMetrics.pageW == activeMetrics.pageW && nextMetrics.pageH == activeMetrics.pageH
                when (secProps.breakType) {
                    WordSectionBreakType.CONTINUOUS -> {
                        if (!sameDimensions) {
                            if (currentElements.isNotEmpty()) flushPage()
                            activeMetrics = nextMetrics
                            cursorY = activeMetrics.bodyTopY
                            curColumn = 0
                            isFirstPageOfSection = true
                        } else {
                            activeMetrics = nextMetrics
                            cursorY = max(cursorY, activeMetrics.bodyTopY)
                            curColumn = 0
                        }
                    }
                    WordSectionBreakType.EVEN_PAGE -> {
                        if (currentElements.isNotEmpty()) flushPage()
                        activeMetrics = nextMetrics
                        cursorY = activeMetrics.bodyTopY
                        curColumn = 0
                        isFirstPageOfSection = true
                        if ((pages.size + 1) % 2 != 0) {
                            flushPage() // insert blank odd page so section begins on an even page
                        }
                    }
                    WordSectionBreakType.ODD_PAGE -> {
                        if (currentElements.isNotEmpty()) flushPage()
                        activeMetrics = nextMetrics
                        cursorY = activeMetrics.bodyTopY
                        curColumn = 0
                        isFirstPageOfSection = true
                        if ((pages.size + 1) % 2 == 0) {
                            flushPage() // insert blank even page so section begins on an odd page
                        }
                    }
                    WordSectionBreakType.NEXT_PAGE -> {
                        if (currentElements.isNotEmpty()) flushPage()
                        activeMetrics = nextMetrics
                        cursorY = activeMetrics.bodyTopY
                        curColumn = 0
                        isFirstPageOfSection = true
                    }
                }
            }

            val colGap = if (activeMetrics.columnCount > 1) activeMetrics.props.columnSpacingPt.coerceIn(6f, 72f) else 0f
            val colWidth = (activeMetrics.contentW - colGap * (activeMetrics.columnCount - 1)) / activeMetrics.columnCount

            for (block in secBlocks) {
                val pageW = activeMetrics.pageW
                val pageH = activeMetrics.pageH
                val marginL = activeMetrics.marginL
                val contentW = activeMetrics.contentW
                val bodyTopY = activeMetrics.bodyTopY
                val bodyBottomY = activeMetrics.bodyBottomY
                val bodyHeight = activeMetrics.bodyHeight
                val colOriginX = marginL + curColumn * (colWidth + colGap)

                fun placePositionedElement(
                    rawW: Float,
                    rawH: Float,
                    alignment: WordAlignment,
                    positionType: WordImagePositionType,
                    anchorOffsetXPt: Float,
                    anchorOffsetYPt: Float,
                    wrapMode: String,
                    relativeFromH: String,
                    relativeFromV: String,
                    hasExplicitFloatingAlign: Boolean = false,
                    wrapDistLeftPt: Float? = null,
                    wrapDistRightPt: Float? = null,
                    wrapDistTopPt: Float? = null,
                    wrapDistBottomPt: Float? = null,
                    wrapPolygon: List<WordWrapPolygonPoint> = emptyList(),
                    factory: (Float, Float, Float, Float) -> LaidOutElement
                ) {
                    levelCounters.fill(1)
                    val maxW = if (positionType == WordImagePositionType.FLOATING) contentW else colWidth
                    val maxH = (bodyHeight * 0.92f).coerceAtLeast(80f)
                    val safeW = rawW.coerceAtLeast(12f)
                    val safeH = rawH.coerceAtLeast(12f)
                    val scale = minOf(1f, maxW / safeW, maxH / safeH)
                    val targetW = safeW * scale
                    val targetH = safeH * scale

                    if (positionType == WordImagePositionType.FLOATING) {
                        val anchorBaseX = if (relativeFromH.equals("page", ignoreCase = true)) 0f else marginL
                        val availW = if (relativeFromH.equals("page", ignoreCase = true)) pageW else contentW
                        val rawElX = if (anchorOffsetXPt == 0f && (alignment == WordAlignment.RIGHT || (hasExplicitFloatingAlign && alignment == WordAlignment.CENTER))) {
                            when (alignment) {
                                WordAlignment.CENTER -> anchorBaseX + (availW - targetW) / 2f
                                WordAlignment.RIGHT -> anchorBaseX + availW - targetW
                                else -> anchorBaseX
                            }
                        } else {
                            anchorBaseX + anchorOffsetXPt
                        }
                        val elX = rawElX.coerceIn(8f, (pageW - targetW - 8f).coerceAtLeast(8f))
                        val anchorBaseY = when {
                            relativeFromV.equals("page", ignoreCase = true) -> 0f
                            relativeFromV.equals("paragraph", ignoreCase = true) ||
                                relativeFromV.equals("line", ignoreCase = true) -> cursorY
                            else -> bodyTopY
                        }
                        val elY = (anchorBaseY + anchorOffsetYPt).coerceIn(8f, (pageH - targetH - 8f).coerceAtLeast(8f))
                        currentElements.add(factory(elX, elY, targetW, targetH))
                        val isTightOrThrough = wrapMode.equals("wrapTight", ignoreCase = true) ||
                            wrapMode.equals("wrapThrough", ignoreCase = true)
                        val defaultGap = if (isTightOrThrough) 4f else 8f
                        val distL = (wrapDistLeftPt ?: defaultGap).coerceAtLeast(0f)
                        val distR = (wrapDistRightPt ?: defaultGap).coerceAtLeast(0f)
                        val distT = (wrapDistTopPt ?: if (wrapMode.equals("wrapTopAndBottom", ignoreCase = true)) 4f else defaultGap).coerceAtLeast(0f)
                        val distB = (wrapDistBottomPt ?: if (wrapMode.equals("wrapTopAndBottom", ignoreCase = true)) 6f else defaultGap).coerceAtLeast(0f)
                        val docPolygon = if (isTightOrThrough && wrapPolygon.size >= 3) {
                            wrapPolygon.map { (elX + it.xFrac * targetW) to (elY + it.yFrac * targetH) }
                        } else {
                            emptyList()
                        }
                        when {
                            wrapMode.equals("wrapNone", ignoreCase = true) -> Unit
                            wrapMode.equals("wrapTopAndBottom", ignoreCase = true) -> {
                                cursorY = max(cursorY, elY + targetH + distB)
                                activeFloatingBoxes.add(
                                    FloatingBox(
                                        left = elX - distL,
                                        top = elY - distT,
                                        right = elX + targetW + distR,
                                        bottom = elY + targetH + distB,
                                        wrapMode = wrapMode,
                                        distLeft = distL,
                                        distRight = distR,
                                        distTop = distT,
                                        distBottom = distB
                                    )
                                )
                            }
                            else -> {
                                activeFloatingBoxes.add(
                                    FloatingBox(
                                        left = elX - distL,
                                        top = elY - distT,
                                        right = elX + targetW + distR,
                                        bottom = elY + targetH + distB,
                                        wrapMode = wrapMode,
                                        distLeft = distL,
                                        distRight = distR,
                                        distTop = distT,
                                        distBottom = distB,
                                        polygonPoints = docPolygon
                                    )
                                )
                            }
                        }
                    } else {
                        if (cursorY + targetH > bodyBottomY && (currentElements.isNotEmpty() || curColumn > 0)) {
                            advanceColumnOrPage()
                        }
                        val elOriginX = marginL + curColumn * (colWidth + colGap)
                        val elX = when (alignment) {
                            WordAlignment.CENTER -> elOriginX + (colWidth - targetW) / 2f
                            WordAlignment.RIGHT -> elOriginX + colWidth - targetW
                            else -> elOriginX
                        }
                        currentElements.add(factory(elX, cursorY, targetW, targetH))
                        cursorY += targetH + 8f
                    }
                }

                when (block) {
                    is WordBlock.PageBreak -> {
                        levelCounters.fill(1)
                        flushPage()
                    }
                    is WordBlock.SectionBreak -> Unit

                    is WordBlock.Paragraph -> {
                        if (block.listType != WordListType.NUMBERED) {
                            levelCounters.fill(1)
                        }
                        val lvl = block.listLevel.coerceIn(0, 4)
                        val prefix = when (block.listType) {
                            WordListType.BULLET -> "•  "
                            WordListType.NUMBERED -> {
                                val num = levelCounters[lvl]++
                                for (deeper in (lvl + 1) until levelCounters.size) {
                                    levelCounters[deeper] = 1
                                }
                                formatListPrefix(num, block.listNumberFormat)
                            }
                            WordListType.NONE -> ""
                        }
                        val listIndentPt = if (block.listType != WordListType.NONE) (block.listLevel * 14f + 8f) else 0f
                        val effIndentL = (block.indentLeftPt + listIndentPt).coerceIn(0f, colWidth * 0.6f)
                        val effIndentR = block.indentRightPt.coerceIn(0f, colWidth * 0.4f)
                        val paraX = colOriginX + effIndentL
                        val paraW = (colWidth - effIndentL - effIndentR).coerceAtLeast(48f)

                        val spaceBefore = if (currentElements.isEmpty() && curColumn == 0) 0f else block.spaceBeforePt
                        val spaceAfter = block.spaceAfterPt

                        var paraStartY = cursorY + spaceBefore
                        val fullSpannable = buildSpannable(block, prefix, doc.embeddedFontRegistry, paraW)
                        val basePaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                            textSize = (block.runs.firstOrNull()?.fontSizeSp ?: 12f)
                            color = android.graphics.Color.rgb(17, 24, 39)
                        }

                        var charOffset = 0
                        var isFirstChunk = true
                        while (charOffset < fullSpannable.length || (fullSpannable.isEmpty() && isFirstChunk)) {
                            val activeColOriginX = marginL + curColumn * (colWidth + colGap)
                            val activeParaX = activeColOriginX + effIndentL
                            val remaining = if (fullSpannable.isEmpty()) "" else fullSpannable.subSequence(charOffset, fullSpannable.length)
                            val overlappingBoxes = activeFloatingBoxes.filter { box ->
                                paraStartY < box.bottom && (paraStartY + 14f) > box.top
                            }
                            if (overlappingBoxes.isNotEmpty()) {
                                val topBottomMax = overlappingBoxes
                                    .filter { it.wrapMode.equals("wrapTopAndBottom", ignoreCase = true) }
                                    .maxOfOrNull { it.bottom }
                                if (topBottomMax != null) {
                                    paraStartY = max(paraStartY, topBottomMax)
                                    if (paraStartY >= bodyBottomY) {
                                        advanceColumnOrPage()
                                        paraStartY = bodyTopY
                                    }
                                    continue
                                }
                                val hasContourPolygon = overlappingBoxes.any { it.polygonPoints.size >= 3 }
                                val estLineH = (block.runs.firstOrNull()?.fontSizeSp ?: 12f).coerceIn(8f, 36f) * 1.25f
                                if (hasContourPolygon) {
                                    val freeBands = computeFreeHorizontalBandsAtY(
                                        rangeStart = activeParaX,
                                        rangeEnd = activeParaX + paraW,
                                        boxes = overlappingBoxes,
                                        yTop = paraStartY,
                                        yBottom = paraStartY + estLineH,
                                        minBandWidth = 24f
                                    )
                                    if (freeBands.isEmpty()) {
                                        paraStartY += estLineH
                                        if (paraStartY >= bodyBottomY) {
                                            advanceColumnOrPage()
                                            paraStartY = bodyTopY
                                        }
                                        continue
                                    }
                                    if (paraStartY + 14f > bodyBottomY && (currentElements.isNotEmpty() || curColumn > 0)) {
                                        advanceColumnOrPage()
                                        paraStartY = bodyTopY
                                        continue
                                    }
                                    var lineMaxH = 0f
                                    for ((bandX, bandW) in freeBands) {
                                        if (charOffset >= fullSpannable.length && !(fullSpannable.isEmpty() && isFirstChunk)) break
                                        val bandRemaining = if (fullSpannable.isEmpty()) "" else fullSpannable.subSequence(charOffset, fullSpannable.length)
                                        val bandText: CharSequence = if (bandRemaining.contains('\t')) {
                                            SpannableStringBuilder(bandRemaining).also { bandSb ->
                                                applyTabStops(
                                                    sb = bandSb,
                                                    block = block,
                                                    maxWidthPt = bandW,
                                                    fontRegistry = doc.embeddedFontRegistry,
                                                    lineOriginOffsetPt = (bandX - activeColOriginX).coerceAtLeast(0f)
                                                )
                                            }
                                        } else {
                                            bandRemaining
                                        }
                                        val bandLayout = buildStaticLayout(
                                            bandText,
                                            basePaint,
                                            bandW.roundToInt().coerceAtLeast(24),
                                            block.alignment,
                                            block.lineSpacingMultiplier,
                                            block.lineSpacingRule,
                                            block.lineSpacingPt
                                        )
                                        if (fullSpannable.isEmpty() && isFirstChunk) {
                                            val chunkH = bandLayout.height.toFloat().coerceAtLeast(12f)
                                            currentElements.add(
                                                LaidOutElement.Paragraph(
                                                    block = block,
                                                    prefix = prefix,
                                                    xPt = bandX,
                                                    yPt = paraStartY,
                                                    widthPt = bandW,
                                                    heightPt = chunkH,
                                                    staticLayout = bandLayout,
                                                    backgroundColorArgb = block.backgroundColorArgb,
                                                    sourceCharStart = 0,
                                                    sourceCharEnd = 0
                                                )
                                            )
                                            isFirstChunk = false
                                            lineMaxH = max(lineMaxH, chunkH)
                                            break
                                        }
                                        val consumedEnd = if (bandLayout.lineCount > 0) bandLayout.getLineEnd(0) else 0
                                        if (consumedEnd <= 0) continue
                                        if (bandW < 48f && consumedEnd < bandText.length &&
                                            !bandText[consumedEnd - 1].isWhitespace() &&
                                            !bandText[consumedEnd].isWhitespace()
                                        ) {
                                            // Narrow band could not fit even a single whole word without mid-word break.
                                            continue
                                        }
                                        val chunkSlice = bandText.subSequence(0, consumedEnd)
                                        val chunkLayout = if (consumedEnd == bandText.length) {
                                            bandLayout
                                        } else {
                                            buildStaticLayout(
                                                chunkSlice,
                                                basePaint,
                                                bandW.roundToInt().coerceAtLeast(24),
                                                block.alignment,
                                                block.lineSpacingMultiplier,
                                                block.lineSpacingRule,
                                                block.lineSpacingPt
                                            )
                                        }
                                        val chunkH = chunkLayout.height.toFloat().coerceAtLeast(12f)
                                        currentElements.add(
                                            LaidOutElement.Paragraph(
                                                block = block,
                                                prefix = if (isFirstChunk) prefix else "",
                                                xPt = bandX,
                                                yPt = paraStartY,
                                                widthPt = bandW,
                                                heightPt = chunkH,
                                                staticLayout = chunkLayout,
                                                backgroundColorArgb = block.backgroundColorArgb,
                                                sourceCharStart = charOffset,
                                                sourceCharEnd = charOffset + consumedEnd
                                            )
                                        )
                                        charOffset += consumedEnd
                                        isFirstChunk = false
                                        lineMaxH = max(lineMaxH, chunkH)
                                    }
                                    val stepH = if (lineMaxH > 0f) lineMaxH else estLineH
                                    if (charOffset < fullSpannable.length) {
                                        paraStartY += stepH
                                        if (paraStartY >= bodyBottomY) {
                                            advanceColumnOrPage()
                                            paraStartY = bodyTopY
                                        }
                                    } else {
                                        cursorY = paraStartY + stepH + spaceAfter
                                        break
                                    }
                                    continue
                                }
                                val freeBand = computeLargestFreeHorizontalBand(
                                    rangeStart = activeParaX,
                                    rangeEnd = activeParaX + paraW,
                                    boxes = overlappingBoxes,
                                    minBandWidth = 48f
                                )
                                if (freeBand == null) {
                                    paraStartY = max(paraStartY, overlappingBoxes.minOf { it.bottom })
                                    if (paraStartY >= bodyBottomY) {
                                        advanceColumnOrPage()
                                        paraStartY = bodyTopY
                                    }
                                    continue
                                }
                                val (bandX, bandW) = freeBand
                                if (paraStartY + 14f > bodyBottomY && (currentElements.isNotEmpty() || curColumn > 0)) {
                                    advanceColumnOrPage()
                                    paraStartY = bodyTopY
                                    continue
                                }
                                val bandText: CharSequence = if (remaining.contains('\t')) {
                                    SpannableStringBuilder(remaining).also { bandSb ->
                                        applyTabStops(
                                            sb = bandSb,
                                            block = block,
                                            maxWidthPt = bandW,
                                            fontRegistry = doc.embeddedFontRegistry,
                                            lineOriginOffsetPt = (bandX - activeColOriginX).coerceAtLeast(0f)
                                        )
                                    }
                                } else {
                                    remaining
                                }
                                val bandLayout = buildStaticLayout(
                                    bandText,
                                    basePaint,
                                    bandW.roundToInt().coerceAtLeast(24),
                                    block.alignment,
                                    block.lineSpacingMultiplier,
                                    block.lineSpacingRule,
                                    block.lineSpacingPt
                                )
                                val maxBandBottom = minOf(overlappingBoxes.minOf { it.bottom }, bodyBottomY)
                                val availBandH = (maxBandBottom - paraStartY).coerceAtLeast(12f)
                                var fitLines = 0
                                while (fitLines < bandLayout.lineCount) {
                                    if (bandLayout.getLineBottom(fitLines) > availBandH && fitLines > 0) break
                                    fitLines++
                                }
                                if (fitLines == 0 && bandLayout.lineCount > 0) fitLines = 1
                                val consumedEnd = if (fitLines >= bandLayout.lineCount) {
                                    bandText.length
                                } else {
                                    bandLayout.getLineEnd(fitLines - 1)
                                }
                                val chunkSlice = bandText.subSequence(0, consumedEnd)
                                val chunkLayout = if (consumedEnd == bandText.length) {
                                    bandLayout
                                } else {
                                    buildStaticLayout(
                                        chunkSlice,
                                        basePaint,
                                        bandW.roundToInt().coerceAtLeast(24),
                                        block.alignment,
                                        block.lineSpacingMultiplier,
                                        block.lineSpacingRule,
                                        block.lineSpacingPt
                                    )
                                }
                                val chunkH = chunkLayout.height.toFloat().coerceAtLeast(12f)
                                currentElements.add(
                                    LaidOutElement.Paragraph(
                                        block = block,
                                        prefix = if (isFirstChunk) prefix else "",
                                        xPt = bandX,
                                        yPt = paraStartY,
                                        widthPt = bandW,
                                        heightPt = chunkH,
                                        staticLayout = chunkLayout,
                                        backgroundColorArgb = block.backgroundColorArgb,
                                        sourceCharStart = charOffset,
                                        sourceCharEnd = charOffset + consumedEnd
                                    )
                                )
                                charOffset += consumedEnd
                                isFirstChunk = false
                                if (charOffset < fullSpannable.length) {
                                    paraStartY = max(paraStartY + chunkH, overlappingBoxes.minOf { it.bottom })
                                    if (paraStartY >= bodyBottomY) {
                                        advanceColumnOrPage()
                                        paraStartY = bodyTopY
                                    }
                                } else {
                                    cursorY = paraStartY + chunkH + spaceAfter
                                    break
                                }
                            } else {
                                val measuredLayout = buildStaticLayout(
                                    remaining,
                                    basePaint,
                                    paraW.roundToInt().coerceAtLeast(24),
                                    block.alignment,
                                    block.lineSpacingMultiplier,
                                    block.lineSpacingRule,
                                    block.lineSpacingPt
                                )
                                val measuredH = measuredLayout.height.toFloat().coerceAtLeast(12f)
                                val upcomingBox = activeFloatingBoxes
                                    .filter { it.top >= paraStartY + 14f && it.top < paraStartY + measuredH }
                                    .minByOrNull { it.top }
                                if (upcomingBox != null && measuredLayout.lineCount > 1) {
                                    val availBeforeBox = (upcomingBox.top - paraStartY).coerceAtLeast(12f)
                                    var fitLines = 0
                                    while (fitLines < measuredLayout.lineCount) {
                                        if (measuredLayout.getLineBottom(fitLines) > availBeforeBox && fitLines > 0) break
                                        fitLines++
                                    }
                                    if (fitLines in 1 until measuredLayout.lineCount) {
                                        val consumedEnd = measuredLayout.getLineEnd(fitLines - 1)
                                        val slice = remaining.subSequence(0, consumedEnd)
                                        val subLayout = buildStaticLayout(
                                            slice,
                                            basePaint,
                                            paraW.roundToInt().coerceAtLeast(24),
                                            block.alignment,
                                            block.lineSpacingMultiplier,
                                            block.lineSpacingRule,
                                            block.lineSpacingPt
                                        )
                                        val subH = subLayout.height.toFloat().coerceAtLeast(12f)
                                        currentElements.add(
                                            LaidOutElement.Paragraph(
                                                block = block,
                                                prefix = if (isFirstChunk) prefix else "",
                                                xPt = activeParaX,
                                                yPt = paraStartY,
                                                widthPt = paraW,
                                                heightPt = subH,
                                                staticLayout = subLayout,
                                                backgroundColorArgb = block.backgroundColorArgb,
                                                sourceCharStart = charOffset,
                                                sourceCharEnd = charOffset + consumedEnd
                                            )
                                        )
                                        charOffset += consumedEnd
                                        isFirstChunk = false
                                        paraStartY = max(paraStartY + subH, upcomingBox.top)
                                        continue
                                    }
                                }
                                val shouldKeepWithNext = block.keepNext &&
                                    (currentElements.isNotEmpty() || curColumn > 0) &&
                                    paraStartY + measuredH + 28f > bodyBottomY &&
                                    measuredH + 28f <= bodyHeight
                                if ((paraStartY + measuredH > bodyBottomY || shouldKeepWithNext) &&
                                    (currentElements.isNotEmpty() || curColumn > 0) &&
                                    measuredH <= bodyHeight
                                ) {
                                    advanceColumnOrPage()
                                    paraStartY = bodyTopY
                                }
                                val placedParaX = marginL + curColumn * (colWidth + colGap) + effIndentL
                                if (paraStartY + measuredH > bodyBottomY && measuredLayout.lineCount > 1) {
                                    var lineStart = 0
                                    var curSplitY = paraStartY
                                    while (lineStart < measuredLayout.lineCount) {
                                        val availH = (bodyBottomY - curSplitY).coerceAtLeast(24f)
                                        var lineEnd = lineStart
                                        val topOff = measuredLayout.getLineTop(lineStart)
                                        while (lineEnd < measuredLayout.lineCount) {
                                            if (measuredLayout.getLineBottom(lineEnd) - topOff > availH && lineEnd > lineStart) break
                                            lineEnd++
                                        }
                                        if (lineEnd == lineStart) lineEnd = lineStart + 1
                                        val cs = measuredLayout.getLineStart(lineStart)
                                        val ce = measuredLayout.getLineEnd(lineEnd - 1)
                                        val subSlice = remaining.subSequence(cs, ce)
                                        val subLayout = buildStaticLayout(
                                            subSlice,
                                            basePaint,
                                            paraW.roundToInt().coerceAtLeast(24),
                                            block.alignment,
                                            block.lineSpacingMultiplier,
                                            block.lineSpacingRule,
                                            block.lineSpacingPt
                                        )
                                        val subH = subLayout.height.toFloat().coerceAtLeast(12f)
                                        if (lineStart > 0) advanceColumnOrPage()
                                        val splitX = marginL + curColumn * (colWidth + colGap) + effIndentL
                                        currentElements.add(
                                            LaidOutElement.Paragraph(
                                                block = block,
                                                prefix = if (isFirstChunk && lineStart == 0) prefix else "",
                                                xPt = splitX,
                                                yPt = curSplitY,
                                                widthPt = paraW,
                                                heightPt = subH,
                                                staticLayout = subLayout,
                                                backgroundColorArgb = block.backgroundColorArgb,
                                                sourceCharStart = charOffset + cs,
                                                sourceCharEnd = charOffset + ce
                                            )
                                        )
                                        cursorY = curSplitY + subH + (if (lineEnd >= measuredLayout.lineCount) spaceAfter else 0f)
                                        lineStart = lineEnd
                                        curSplitY = bodyTopY
                                    }
                                } else {
                                    currentElements.add(
                                        LaidOutElement.Paragraph(
                                            block = block,
                                            prefix = if (isFirstChunk) prefix else "",
                                            xPt = placedParaX,
                                            yPt = paraStartY,
                                            widthPt = paraW,
                                            heightPt = measuredH,
                                            staticLayout = measuredLayout,
                                            backgroundColorArgb = block.backgroundColorArgb,
                                            sourceCharStart = charOffset,
                                            sourceCharEnd = fullSpannable.length
                                        )
                                    )
                                    cursorY = paraStartY + measuredH + spaceAfter
                                }
                                break
                            }
                        }

                        val txt = block.plainText()
                        if (txt.isNotEmpty()) {
                            if (currentSearchText.isNotEmpty()) currentSearchText.append('\n')
                            currentSearchText.append(txt)
                        }
                    }

                    is WordBlock.Image -> {
                        placePositionedElement(
                            rawW = block.widthPt,
                            rawH = block.heightPt,
                            alignment = block.alignment,
                            positionType = block.positionType,
                            anchorOffsetXPt = block.anchorOffsetXPt,
                            anchorOffsetYPt = block.anchorOffsetYPt,
                            wrapMode = block.wrapMode,
                            relativeFromH = block.relativeFromH,
                            relativeFromV = block.relativeFromV,
                            hasExplicitFloatingAlign = block.hasExplicitFloatingAlign,
                            wrapDistLeftPt = block.wrapDistLeftPt,
                            wrapDistRightPt = block.wrapDistRightPt,
                            wrapDistTopPt = block.wrapDistTopPt,
                            wrapDistBottomPt = block.wrapDistBottomPt,
                            wrapPolygon = block.wrapPolygon
                        ) { x, y, w, h -> LaidOutElement.Image(block, x, y, w, h) }
                    }

                    is WordBlock.Chart -> {
                        placePositionedElement(
                            rawW = block.widthPt,
                            rawH = block.heightPt,
                            alignment = block.alignment,
                            positionType = block.positionType,
                            anchorOffsetXPt = block.anchorOffsetXPt,
                            anchorOffsetYPt = block.anchorOffsetYPt,
                            wrapMode = block.wrapMode,
                            relativeFromH = block.relativeFromH,
                            relativeFromV = block.relativeFromV
                        ) { x, y, w, h -> LaidOutElement.Chart(block, x, y, w, h) }
                        val chartTxt = buildString {
                            if (block.chartData.title.isNotBlank()) append(block.chartData.title)
                            block.chartData.series.forEach { s ->
                                if (isNotEmpty()) append(' ')
                                append(s.name)
                            }
                        }
                        if (chartTxt.isNotBlank()) {
                            if (currentSearchText.isNotEmpty()) currentSearchText.append('\n')
                            currentSearchText.append(chartTxt)
                        }
                    }

                    is WordBlock.SmartArt -> {
                        placePositionedElement(
                            rawW = block.widthPt,
                            rawH = block.heightPt,
                            alignment = block.alignment,
                            positionType = block.positionType,
                            anchorOffsetXPt = block.anchorOffsetXPt,
                            anchorOffsetYPt = block.anchorOffsetYPt,
                            wrapMode = block.wrapMode,
                            relativeFromH = block.relativeFromH,
                            relativeFromV = block.relativeFromV
                        ) { x, y, w, h -> LaidOutElement.SmartArt(block, x, y, w, h) }
                        val dgmTxt = block.smartArtData.nodes.joinToString(" ") { it.text }.trim()
                        if (dgmTxt.isNotBlank()) {
                            if (currentSearchText.isNotEmpty()) currentSearchText.append('\n')
                            currentSearchText.append(dgmTxt)
                        }
                    }

                    is WordBlock.TextBox -> {
                        val boxW = block.widthPt.coerceIn(48f, colWidth)
                        val innerW = (boxW - block.paddingLeftPt - block.paddingRightPt).coerceAtLeast(24f)
                        val laidOutParas = mutableListOf<LaidOutCellParagraph>()
                        var innerY = block.paddingTopPt
                        block.paragraphs.forEachIndexed { pIdx, p ->
                            if (pIdx > 0) innerY += p.spaceBeforePt
                            val measured = measureParagraph(
                                block = p,
                                prefix = when (p.listType) {
                                    WordListType.BULLET -> "•  "
                                    WordListType.NUMBERED -> formatListPrefix(pIdx + 1, p.listNumberFormat)
                                    WordListType.NONE -> ""
                                },
                                xPt = 0f,
                                yPt = 0f,
                                maxWidthPt = innerW,
                                fontRegistry = doc.embeddedFontRegistry
                            )
                            laidOutParas.add(
                                LaidOutCellParagraph(
                                    block = p,
                                    staticLayout = measured.staticLayout,
                                    yOffsetPt = innerY,
                                    heightPt = measured.heightPt
                                )
                            )
                            innerY += measured.heightPt + p.spaceAfterPt
                            val pt = p.plainText().trim()
                            if (pt.isNotEmpty()) {
                                if (currentSearchText.isNotEmpty()) currentSearchText.append('\n')
                                currentSearchText.append(pt)
                            }
                        }
                        val contentH = (innerY + block.paddingBottomPt).coerceAtLeast(24f)
                        val boxH = max(block.heightPt ?: 0f, contentH)
                        placePositionedElement(
                            rawW = boxW,
                            rawH = boxH,
                            alignment = block.alignment,
                            positionType = block.positionType,
                            anchorOffsetXPt = block.anchorOffsetXPt,
                            anchorOffsetYPt = block.anchorOffsetYPt,
                            wrapMode = block.wrapMode,
                            relativeFromH = block.relativeFromH,
                            relativeFromV = block.relativeFromV
                        ) { x, y, w, h ->
                            LaidOutElement.TextBox(
                                block = block,
                                xPt = x,
                                yPt = y,
                                widthPt = w,
                                heightPt = h,
                                paragraphs = laidOutParas
                            )
                        }
                    }

                    is WordBlock.Fallback -> {
                        placePositionedElement(
                            rawW = block.widthPt,
                            rawH = block.heightPt,
                            alignment = block.alignment,
                            positionType = block.positionType,
                            anchorOffsetXPt = block.anchorOffsetXPt,
                            anchorOffsetYPt = block.anchorOffsetYPt,
                            wrapMode = block.wrapMode,
                            relativeFromH = block.relativeFromH,
                            relativeFromV = block.relativeFromV
                        ) { x, y, w, h -> LaidOutElement.Fallback(block, x, y, w, h) }
                    }

                    is WordBlock.MathBlock -> {
                        levelCounters.fill(1)
                        val tf = resolveTypeface("Sans", "", Typeface.NORMAL, doc.embeddedFontRegistry)
                        val colorInt = (block.colorArgb and 0xFFFFFFFFL).toInt()
                        val measured = WordMathRenderer.measure(block.omml, block.fontSizeSp, tf, colorInt)
                        val boxW = measured.widthPt.coerceIn(12f, colWidth)
                        val boxH = measured.heightPt.coerceAtLeast(14f)
                        val mathStartY = cursorY + block.spaceBeforePt
                        if (mathStartY + boxH > bodyBottomY && (currentElements.isNotEmpty() || curColumn > 0)) {
                            advanceColumnOrPage()
                        }
                        val effectiveY = if (currentElements.isEmpty() && curColumn == 0) cursorY else cursorY + block.spaceBeforePt
                        val colOriginX = marginL + curColumn * (colWidth + colGap)
                        val mathX = when (block.alignment) {
                            WordAlignment.CENTER -> colOriginX + ((colWidth - boxW) / 2f).coerceAtLeast(0f)
                            WordAlignment.RIGHT -> colOriginX + (colWidth - boxW).coerceAtLeast(0f)
                            else -> colOriginX
                        }
                        currentElements.add(LaidOutElement.MathBlock(block, mathX, effectiveY, boxW, boxH, measured))
                        cursorY = effectiveY + boxH + block.spaceAfterPt
                        val plainMath = block.omml.toPlainText()
                        if (plainMath.isNotBlank()) {
                            if (currentSearchText.isNotEmpty()) currentSearchText.append('\n')
                            currentSearchText.append(plainMath)
                        }
                    }

                    is WordBlock.Table -> {
                        levelCounters.fill(1)
                        if (curColumn > 0) flushPage()
                        val laidOutTables = layoutTableWithPageBreaks(
                            table = block,
                            xPt = marginL,
                            contentWidthPt = contentW,
                            startY = cursorY,
                            bodyTopY = bodyTopY,
                            bodyBottomY = bodyBottomY,
                            isPageEmpty = currentElements.isEmpty(),
                            fontRegistry = doc.embeddedFontRegistry
                        )
                        laidOutTables.forEachIndexed { idx, tbl ->
                            if (idx > 0 || (tbl.yPt == bodyTopY && currentElements.isNotEmpty() && cursorY > bodyTopY)) {
                                if (currentElements.isNotEmpty()) flushPage()
                            }
                            currentElements.add(tbl)
                            cursorY = tbl.yPt + tbl.heightPt + 8f
                        }
                        block.rows.forEach { row ->
                            row.cells.forEach { cell ->
                                cell.paragraphs.forEach { cp ->
                                    val t = cp.plainText()
                                    if (t.isNotEmpty()) {
                                        if (currentSearchText.isNotEmpty()) currentSearchText.append('\n')
                                        currentSearchText.append(t)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (currentElements.isNotEmpty() || pages.isEmpty()) {
            flushPage()
        }

        return WordLayoutResult(
            pages = pages,
            pageWidthPt = firstMetrics.pageW,
            pageHeightPt = firstMetrics.pageH,
            marginLeftPt = firstMetrics.marginL,
            marginRightPt = firstMetrics.marginR,
            marginTopPt = firstMetrics.marginT,
            marginBottomPt = firstMetrics.marginB,
            headerElements = firstMetrics.headerElements,
            footerElements = firstMetrics.footerElements,
            headerTopPt = firstMetrics.headerTopPt,
            footerTopPt = firstMetrics.footerTopPt,
            watermarkText = doc.watermarkText,
            pageBorderColorArgb = firstMetrics.props.pageBorderColorArgb,
            outline = outlineEntries,
            fontRegistry = doc.embeddedFontRegistry,
            bookmarkTargets = bookmarkTargets
        )
    }

    private class InternalAnchorSpan(val anchor: String) : CharacterStyle() {
        override fun updateDrawState(tp: TextPaint) = Unit
    }

    private fun extractHyperlinks(
        para: LaidOutElement.Paragraph,
        out: MutableList<LaidOutHyperlink>
    ) {
        val spanned = para.staticLayout.text as? Spanned ?: return
        val urlSpans = spanned.getSpans(0, spanned.length, URLSpan::class.java)
        for (span in urlSpans) {
            val url = span.url ?: continue
            val s = spanned.getSpanStart(span).coerceIn(0, spanned.length)
            val e = spanned.getSpanEnd(span).coerceIn(s, spanned.length)
            if (e > s) addHyperlinkBounds(para, s, e, url = url, anchor = null, out = out)
        }
        val anchorSpans = spanned.getSpans(0, spanned.length, InternalAnchorSpan::class.java)
        for (span in anchorSpans) {
            val s = spanned.getSpanStart(span).coerceIn(0, spanned.length)
            val e = spanned.getSpanEnd(span).coerceIn(s, spanned.length)
            if (e > s) addHyperlinkBounds(para, s, e, url = "", anchor = span.anchor, out = out)
        }
    }

    private fun addHyperlinkBounds(
        para: LaidOutElement.Paragraph,
        s: Int,
        e: Int,
        url: String,
        anchor: String?,
        out: MutableList<LaidOutHyperlink>
    ) {
        val startLine = para.staticLayout.getLineForOffset(s)
        val endLine = para.staticLayout.getLineForOffset((e - 1).coerceAtLeast(s))
        for (line in startLine..endLine) {
            val ls = kotlin.math.max(s, para.staticLayout.getLineStart(line))
            val le = kotlin.math.min(e, para.staticLayout.getLineEnd(line))
            val left = para.staticLayout.getPrimaryHorizontal(ls)
            val right = if (le >= para.staticLayout.getLineEnd(line)) {
                para.staticLayout.getLineRight(line)
            } else {
                para.staticLayout.getPrimaryHorizontal(le)
            }
            val top = para.staticLayout.getLineTop(line).toFloat()
            val bottom = para.staticLayout.getLineBottom(line).toFloat()
            val minX = kotlin.math.min(left, right)
            val w = (kotlin.math.max(left, right) - minX).coerceAtLeast(16f)
            out.add(
                LaidOutHyperlink(
                    xPt = para.xPt + minX,
                    yPt = para.yPt + top,
                    widthPt = w,
                    heightPt = (bottom - top).coerceAtLeast(12f),
                    url = url,
                    anchor = anchor
                )
            )
        }
    }

    internal fun measureParagraph(
        block: WordBlock.Paragraph,
        prefix: String,
        xPt: Float,
        yPt: Float,
        maxWidthPt: Float,
        fontRegistry: WordEmbeddedFontRegistry? = null
    ): LaidOutElement.Paragraph {
        val widthPx = maxWidthPt.roundToInt().coerceAtLeast(24)
        val spannable = buildSpannable(block, prefix, fontRegistry, maxWidthPt)
        val basePaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = (block.runs.firstOrNull()?.fontSizeSp ?: 12f)
            color = Color.rgb(17, 24, 39)
        }
        val layout = buildStaticLayout(
            spannable,
            basePaint,
            widthPx,
            block.alignment,
            block.lineSpacingMultiplier,
            block.lineSpacingRule,
            block.lineSpacingPt
        )
        val heightPt = layout.height.toFloat().coerceAtLeast(12f)
        return LaidOutElement.Paragraph(
            block = block,
            prefix = prefix,
            xPt = xPt,
            yPt = yPt,
            widthPt = maxWidthPt,
            heightPt = heightPt,
            staticLayout = layout,
            backgroundColorArgb = block.backgroundColorArgb
        )
    }

    private fun splitTallParagraph(
        block: WordBlock.Paragraph,
        prefix: String,
        xPt: Float,
        startY: Float,
        widthPt: Float,
        bodyTopY: Float,
        bodyBottomY: Float,
        fontRegistry: WordEmbeddedFontRegistry? = null
    ): List<LaidOutElement.Paragraph> {
        val widthPx = widthPt.roundToInt().coerceAtLeast(24)
        val fullSpannable = buildSpannable(block, prefix, fontRegistry, widthPt)
        val basePaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = (block.runs.firstOrNull()?.fontSizeSp ?: 12f)
            color = Color.rgb(17, 24, 39)
        }
        val fullLayout = buildStaticLayout(
            fullSpannable,
            basePaint,
            widthPx,
            block.alignment,
            block.lineSpacingMultiplier,
            block.lineSpacingRule,
            block.lineSpacingPt
        )
        val result = mutableListOf<LaidOutElement.Paragraph>()
        var lineStart = 0
        var curY = startY
        while (lineStart < fullLayout.lineCount) {
            val availH = (bodyBottomY - curY).coerceAtLeast(24f)
            var lineEnd = lineStart
            val topOffset = fullLayout.getLineTop(lineStart)
            while (lineEnd < fullLayout.lineCount) {
                val lineBottom = fullLayout.getLineBottom(lineEnd) - topOffset
                if (lineBottom > availH && lineEnd > lineStart) break
                lineEnd++
            }
            if (lineEnd == lineStart) lineEnd = lineStart + 1
            val charStart = fullLayout.getLineStart(lineStart)
            val charEnd = fullLayout.getLineEnd(lineEnd - 1)
            val slice = fullSpannable.subSequence(charStart, charEnd)
            val subLayout = buildStaticLayout(
                slice,
                basePaint,
                widthPx,
                block.alignment,
                block.lineSpacingMultiplier,
                block.lineSpacingRule,
                block.lineSpacingPt
            )
            result.add(
                LaidOutElement.Paragraph(
                    block = block,
                    prefix = if (lineStart == 0) prefix else "",
                    xPt = xPt,
                    yPt = curY,
                    widthPt = widthPt,
                    heightPt = subLayout.height.toFloat().coerceAtLeast(12f),
                    staticLayout = subLayout,
                    backgroundColorArgb = block.backgroundColorArgb
                )
            )
            lineStart = lineEnd
            curY = bodyTopY
        }
        return result
    }

    private fun buildStaticLayout(
        text: CharSequence,
        paint: TextPaint,
        widthPx: Int,
        alignment: WordAlignment,
        lineSpacingMult: Float,
        lineSpacingRule: WordLineSpacingRule = WordLineSpacingRule.AUTO,
        lineSpacingPt: Float? = null
    ): StaticLayout {
        val layoutAlign = when (alignment) {
            WordAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
            WordAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_NORMAL
        }
        val useAutoMult = lineSpacingRule == WordLineSpacingRule.AUTO || lineSpacingPt == null
        val mult = if (useAutoMult) lineSpacingMult.coerceIn(0.85f, 2.5f) else 1f
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
            .setAlignment(layoutAlign)
            .setLineSpacing(0f, mult)
            .setIncludePad(false)
            .apply {
                if (alignment == WordAlignment.JUSTIFY) {
                    setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
                }
            }
            .build()
    }

    private fun buildSpannable(
        block: WordBlock.Paragraph,
        prefix: String,
        fontRegistry: WordEmbeddedFontRegistry? = null,
        maxWidthPt: Float = 487f
    ): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        if (prefix.isNotEmpty()) {
            val start = sb.length
            sb.append(prefix)
            val firstSize = block.runs.firstOrNull()?.fontSizeSp ?: 12f
            sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(AbsoluteSizeSpan(firstSize.roundToInt().coerceAtLeast(8), false), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(Color.rgb(17, 24, 39)), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for (run in block.runs) {
            if (run.text.isEmpty()) continue
            val start = sb.length
            sb.append(run.text)
            val end = sb.length

            val sizePt = when {
                run.isSuperscript || run.isSubscript -> run.fontSizeSp * 0.72f
                else -> run.fontSizeSp
            }
            sb.setSpan(AbsoluteSizeSpan(sizePt.roundToInt().coerceAtLeast(6), false), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

            val bold = run.isBold || block.headingLevel in 1..3
            val style = when {
                bold && run.isItalic -> Typeface.BOLD_ITALIC
                bold -> Typeface.BOLD
                run.isItalic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
            val tf = resolveTypeface(run.fontFamily, run.fontName, style, fontRegistry)
            sb.setSpan(CustomTypefaceSpan(tf), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

            val fg = (run.colorArgb and 0xFFFFFFFFL).toInt()
            sb.setSpan(ForegroundColorSpan(fg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (run.inlineMath != null) {
                val measured = WordMathRenderer.measure(run.inlineMath, sizePt, tf, fg)
                sb.setSpan(OmmlReplacementSpan(measured), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            val bg = run.highlightColorArgb ?: run.backgroundColorArgb
            if (bg != null) {
                sb.setSpan(BackgroundColorSpan((bg and 0xFFFFFFFFL).toInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (run.isUnderline || run.isHyperlink) {
                sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (run.isHyperlink && !run.hyperlinkUrl.isNullOrBlank()) {
                sb.setSpan(URLSpan(run.hyperlinkUrl), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else if (run.isHyperlink && !run.hyperlinkAnchor.isNullOrBlank()) {
                sb.setSpan(InternalAnchorSpan(run.hyperlinkAnchor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (run.isStrikethrough) {
                sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (run.isSuperscript) {
                sb.setSpan(SuperscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else if (run.isSubscript) {
                sb.setSpan(SubscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (run.letterSpacingSp != null && run.letterSpacingSp != 0f) {
                val factor = (1f + run.letterSpacingSp / run.fontSizeSp.coerceAtLeast(8f)).coerceIn(0.85f, 1.5f)
                sb.setSpan(RelativeSizeSpan(1f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(LetterSpacingSpan(run.letterSpacingSp / run.fontSizeSp.coerceAtLeast(8f)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (factor < 0f) Unit // no-op
            }
        }
        if (block.firstLineIndentPt != 0f && sb.isNotEmpty()) {
            sb.setSpan(
                LeadingMarginSpan.Standard(block.firstLineIndentPt.roundToInt(), 0),
                0,
                sb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        if (block.lineSpacingRule != WordLineSpacingRule.AUTO && block.lineSpacingPt != null && sb.isNotEmpty()) {
            val targetPx = block.lineSpacingPt.roundToInt().coerceAtLeast(4)
            sb.setSpan(
                WordLineHeightSpan(
                    targetHeightPx = targetPx,
                    exact = block.lineSpacingRule == WordLineSpacingRule.EXACT
                ),
                0,
                sb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        if (sb.contains('\t')) {
            applyTabStops(sb, block, maxWidthPt, fontRegistry)
        }
        return sb
    }

    private fun applyTabStops(
        sb: SpannableStringBuilder,
        block: WordBlock.Paragraph,
        maxWidthPt: Float,
        fontRegistry: WordEmbeddedFontRegistry?,
        lineOriginOffsetPt: Float = 0f
    ) {
        val fullText = sb.toString()
        val tabIndices = buildList {
            for (i in fullText.indices) {
                if (fullText[i] == '\t') add(i)
            }
        }
        if (tabIndices.isEmpty()) return

        val widthPx = maxWidthPt.roundToInt().coerceAtLeast(24)
        val basePaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = (block.runs.firstOrNull()?.fontSizeSp ?: 12f)
            color = Color.rgb(17, 24, 39)
        }
        val measurePaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG)

        // Remove any previous tab spans (e.g. when re-solving for a narrower floating-image band)
        sb.getSpans(0, sb.length, WordTabReplacementSpan::class.java).forEach { sb.removeSpan(it) }

        val placeholderSpans = mutableMapOf<Int, WordTabReplacementSpan>()
        for (tabIdx in tabIndices) {
            val leaderColor = sb.getSpans(tabIdx, tabIdx + 1, ForegroundColorSpan::class.java)
                .lastOrNull()?.foregroundColor ?: Color.rgb(17, 24, 39)
            val ph = WordTabReplacementSpan(4, WordTabLeader.NONE, leaderColor)
            placeholderSpans[tabIdx] = ph
            sb.setSpan(ph, tabIdx, tabIdx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        for (tabIdx in tabIndices) {
            val layout = buildStaticLayout(
                sb,
                basePaint,
                widthPx,
                block.alignment,
                block.lineSpacingMultiplier,
                block.lineSpacingRule,
                block.lineSpacingPt
            )
            val lineLocalXPt = layout.getPrimaryHorizontal(tabIdx).coerceAtLeast(0f)
            val curXPt = block.indentLeftPt + lineOriginOffsetPt + lineLocalXPt

            var segEnd = tabIdx + 1
            while (segEnd < fullText.length && fullText[segEnd] != '\t' && fullText[segEnd] != '\n') {
                segEnd++
            }

            val tabStop = block.tabStops.firstOrNull { it.positionPt > curXPt + 1f }
            val targetPosPt = tabStop?.positionPt ?: (((curXPt / 36f).toInt() + 1) * 36f)
            val segWidthPt = measureSpannableWidth(sb, tabIdx + 1, segEnd, measurePaint, fontRegistry)
            val alignWidthPt = when (tabStop?.alignment) {
                WordTabAlignment.CENTER -> segWidthPt / 2f
                WordTabAlignment.RIGHT -> segWidthPt
                WordTabAlignment.DECIMAL -> {
                    val dotIdx = fullText.indexOf('.', startIndex = tabIdx + 1).let {
                        if (it in (tabIdx + 1) until segEnd) it else segEnd
                    }
                    measureSpannableWidth(sb, tabIdx + 1, dotIdx, measurePaint, fontRegistry)
                }
                else -> 0f
            }

            val remainingLinePt = (widthPx.toFloat() - lineLocalXPt).coerceAtLeast(4f)
            val destStartPt = (targetPosPt - alignWidthPt).coerceAtLeast(curXPt + 4f)
            val advancePt = (destStartPt - curXPt).coerceIn(4f, remainingLinePt)

            placeholderSpans.remove(tabIdx)?.let { sb.removeSpan(it) }
            val leaderColor = sb.getSpans(tabIdx, tabIdx + 1, ForegroundColorSpan::class.java)
                .lastOrNull()?.foregroundColor ?: Color.rgb(17, 24, 39)
            val resolvedSpan = WordTabReplacementSpan(
                widthPx = advancePt.roundToInt().coerceAtLeast(4),
                leader = tabStop?.leader ?: WordTabLeader.NONE,
                leaderColor = leaderColor
            )
            placeholderSpans[tabIdx] = resolvedSpan
            sb.setSpan(resolvedSpan, tabIdx, tabIdx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    internal data class FloatingBox(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val wrapMode: String,
        val distLeft: Float = 0f,
        val distRight: Float = 0f,
        val distTop: Float = 0f,
        val distBottom: Float = 0f,
        val polygonPoints: List<Pair<Float, Float>> = emptyList()
    )

    internal fun computePolygonHorizontalIntervalsAtY(
        polygon: List<Pair<Float, Float>>,
        yTop: Float,
        yBottom: Float
    ): List<Pair<Float, Float>> {
        if (polygon.size < 3 || yBottom <= yTop) return emptyList()
        val h = (yBottom - yTop).coerceAtLeast(0.1f)
        val lo = yTop + 0.02f * h
        val hi = yBottom - 0.02f * h
        val sampleList = mutableListOf(lo, yTop + 0.25f * h, yTop + 0.50f * h, yTop + 0.75f * h, hi)
        // Adaptive sampling around polygon vertices that fall within (yTop, yBottom)
        // so narrow spikes or contour bends between fixed scanlines are detected.
        val eps = (h * 0.01f).coerceIn(0.02f, 0.2f)
        for ((_, vy) in polygon) {
            if (vy > yTop && vy < yBottom) {
                sampleList.add((vy - eps).coerceIn(lo, hi))
                sampleList.add(vy.coerceIn(lo, hi))
                sampleList.add((vy + eps).coerceIn(lo, hi))
            }
        }
        val rawIntervals = mutableListOf<Pair<Float, Float>>()

        for (sy in sampleList) {
            val xs = mutableListOf<Float>()
            for (i in polygon.indices) {
                val (x1, y1) = polygon[i]
                val (x2, y2) = polygon[(i + 1) % polygon.size]
                if (kotlin.math.abs(y2 - y1) < 1e-4f) continue
                if ((y1 <= sy && y2 > sy) || (y2 <= sy && y1 > sy)) {
                    val t = (sy - y1) / (y2 - y1)
                    xs.add(x1 + t * (x2 - x1))
                }
            }
            if (xs.size < 2) continue
            xs.sort()
            var k = 0
            while (k + 1 < xs.size) {
                val a = xs[k]
                val b = xs[k + 1]
                if (b - a > 1e-3f) {
                    rawIntervals.add(a to b)
                }
                k += 2
            }
        }
        if (rawIntervals.isEmpty()) return emptyList()
        rawIntervals.sortWith(compareBy<Pair<Float, Float>> { it.first }.thenBy { it.second })
        val merged = mutableListOf<Pair<Float, Float>>()
        for ((s, e) in rawIntervals) {
            val last = merged.lastOrNull()
            if (last == null || s > last.second + 0.25f) {
                merged.add(s to e)
            } else {
                merged[merged.lastIndex] = last.first to max(last.second, e)
            }
        }
        return merged
    }

    internal fun computePolygonHorizontalSpanAtY(
        polygon: List<Pair<Float, Float>>,
        yTop: Float,
        yBottom: Float
    ): Pair<Float, Float>? {
        val intervals = computePolygonHorizontalIntervalsAtY(polygon, yTop, yBottom)
        return if (intervals.isEmpty()) null else intervals.first().first to intervals.last().second
    }

    internal fun computeFreeHorizontalBandsAtY(
        rangeStart: Float,
        rangeEnd: Float,
        boxes: List<FloatingBox>,
        yTop: Float,
        yBottom: Float,
        minBandWidth: Float = 48f
    ): List<Pair<Float, Float>> {
        if (rangeEnd - rangeStart < minBandWidth) return emptyList()
        var intervals = listOf(rangeStart to rangeEnd)
        for (box in boxes) {
            val exclusions: List<Pair<Float, Float>> = if (box.polygonPoints.size >= 3) {
                val polyIntervals = computePolygonHorizontalIntervalsAtY(box.polygonPoints, yTop, yBottom)
                if (polyIntervals.isEmpty()) continue
                if (box.wrapMode.equals("wrapThrough", ignoreCase = true)) {
                    polyIntervals.map { (s, e) -> (s - box.distLeft) to (e + box.distRight) }
                } else {
                    listOf((polyIntervals.first().first - box.distLeft) to (polyIntervals.last().second + box.distRight))
                }
            } else {
                listOf(box.left to box.right)
            }
            for ((exLeft, exRight) in exclusions) {
                val next = mutableListOf<Pair<Float, Float>>()
                for ((s, e) in intervals) {
                    if (exRight <= s || exLeft >= e) {
                        next.add(s to e)
                    } else {
                        if (exLeft > s) next.add(s to exLeft)
                        if (exRight < e) next.add(exRight to e)
                    }
                }
                intervals = next
                if (intervals.isEmpty()) return emptyList()
            }
        }
        return intervals
            .map { (s, e) -> s to (e - s) }
            .filter { it.second >= minBandWidth }
    }

    internal fun computeLargestFreeHorizontalBandAtY(
        rangeStart: Float,
        rangeEnd: Float,
        boxes: List<FloatingBox>,
        yTop: Float,
        yBottom: Float,
        minBandWidth: Float = 48f
    ): Pair<Float, Float>? {
        return computeFreeHorizontalBandsAtY(rangeStart, rangeEnd, boxes, yTop, yBottom, minBandWidth)
            .maxByOrNull { it.second }
    }

    internal fun computeLargestFreeHorizontalBand(
        rangeStart: Float,
        rangeEnd: Float,
        boxes: List<FloatingBox>,
        minBandWidth: Float = 48f
    ): Pair<Float, Float>? {
        if (rangeEnd - rangeStart < minBandWidth) return null
        var intervals = listOf(rangeStart to rangeEnd)
        for (box in boxes) {
            val next = mutableListOf<Pair<Float, Float>>()
            for ((s, e) in intervals) {
                if (box.right <= s || box.left >= e) {
                    next.add(s to e)
                } else {
                    if (box.left > s) next.add(s to box.left)
                    if (box.right < e) next.add(box.right to e)
                }
            }
            intervals = next
            if (intervals.isEmpty()) return null
        }
        val best = intervals
            .map { (s, e) -> s to (e - s) }
            .filter { it.second >= minBandWidth }
            .maxByOrNull { it.second }
        return best
    }

    private fun measureSpannableWidth(
        sb: SpannableStringBuilder,
        start: Int,
        end: Int,
        paint: TextPaint,
        @Suppress("UNUSED_PARAMETER") fontRegistry: WordEmbeddedFontRegistry?
    ): Float {
        if (start >= end) return 0f
        var total = 0f
        var pos = start
        while (pos < end) {
            val next = sb.nextSpanTransition(pos, end, MetricAffectingSpan::class.java)
            paint.textSize = 12f
            paint.typeface = Typeface.DEFAULT
            sb.getSpans(pos, next, MetricAffectingSpan::class.java).forEach { span ->
                span.updateMeasureState(paint)
            }
            total += paint.measureText(sb, pos, next)
            pos = next
        }
        return total
    }

    internal fun formatListPrefix(index: Int, format: WordListNumberFormat): String {
        val n = index.coerceAtLeast(1)
        return when (format) {
            WordListNumberFormat.BULLET -> "•  "
            WordListNumberFormat.DECIMAL -> "$n.  "
            WordListNumberFormat.LOWER_ALPHA -> "${toAlpha(n, uppercase = false)}.  "
            WordListNumberFormat.UPPER_ALPHA -> "${toAlpha(n, uppercase = true)}.  "
            WordListNumberFormat.LOWER_ROMAN -> "${toRoman(n).lowercase()}.  "
            WordListNumberFormat.UPPER_ROMAN -> "${toRoman(n)}.  "
        }
    }

    private fun toAlpha(n: Int, uppercase: Boolean): String {
        var v = n
        val sb = StringBuilder()
        while (v > 0) {
            v--
            val ch = ((if (uppercase) 'A' else 'a').code + (v % 26)).toChar()
            sb.insert(0, ch)
            v /= 26
        }
        return sb.toString()
    }

    private fun toRoman(n: Int): String {
        val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val symbols = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        var rem = n.coerceIn(1, 3999)
        val sb = StringBuilder()
        for (i in values.indices) {
            while (rem >= values[i]) {
                rem -= values[i]
                sb.append(symbols[i])
            }
        }
        return sb.toString()
    }

    internal class WordLineHeightSpan(
        private val targetHeightPx: Int,
        private val exact: Boolean
    ) : LineHeightSpan {
        override fun chooseHeight(
            text: CharSequence,
            start: Int,
            end: Int,
            spanstartv: Int,
            lineHeight: Int,
            fm: Paint.FontMetricsInt
        ) {
            val current = fm.descent - fm.ascent
            if (current <= 0) return
            if (exact) {
                val ratio = targetHeightPx.toFloat() / current.toFloat()
                fm.ascent = (fm.ascent * ratio).roundToInt()
                fm.descent = fm.ascent + targetHeightPx
                fm.top = fm.ascent
                fm.bottom = fm.descent
            } else if (current < targetHeightPx) {
                val extra = targetHeightPx - current
                val topPad = extra / 2
                val bottomPad = extra - topPad
                fm.ascent -= topPad
                fm.descent += bottomPad
                fm.top = minOf(fm.top, fm.ascent)
                fm.bottom = maxOf(fm.bottom, fm.descent)
            }
        }
    }

    internal class WordTabReplacementSpan(
        private val widthPx: Int,
        private val leader: WordTabLeader,
        private val leaderColor: Int
    ) : ReplacementSpan() {
        override fun getSize(
            paint: Paint,
            text: CharSequence,
            start: Int,
            end: Int,
            fm: Paint.FontMetricsInt?
        ): Int = widthPx

        override fun draw(
            canvas: Canvas,
            text: CharSequence,
            start: Int,
            end: Int,
            x: Float,
            top: Int,
            y: Int,
            bottom: Int,
            paint: Paint
        ) {
            val leaderStr = when (leader) {
                WordTabLeader.DOT -> "."
                WordTabLeader.HYPHEN -> "-"
                WordTabLeader.UNDERSCORE -> "_"
                WordTabLeader.NONE -> return
            }
            val savedColor = paint.color
            paint.color = leaderColor
            val step = paint.measureText(leaderStr).coerceAtLeast(3f)
            var cx = x + 1f
            val maxX = x + widthPx - step
            while (cx <= maxX) {
                canvas.drawText(leaderStr, cx, y.toFloat(), paint)
                cx += step
            }
            paint.color = savedColor
        }
    }

    private fun resolveTypeface(
        family: String,
        fontName: String,
        style: Int,
        fontRegistry: WordEmbeddedFontRegistry? = null
    ): Typeface {
        return fontRegistry?.resolveTypeface(fontName, family, style)
            ?: WordEmbeddedFontRegistry.resolveSystemTypeface(family, fontName, style)
    }

    internal class CustomTypefaceSpan(internal val tf: Typeface) : MetricAffectingSpan() {
        override fun updateDrawState(tp: TextPaint) {
            tp.typeface = tf
        }

        override fun updateMeasureState(tp: TextPaint) {
            tp.typeface = tf
        }
    }

    private class LetterSpacingSpan(private val letterSpacingEm: Float) : MetricAffectingSpan() {
        override fun updateDrawState(tp: TextPaint) {
            tp.letterSpacing = letterSpacingEm
        }

        override fun updateMeasureState(tp: TextPaint) {
            tp.letterSpacing = letterSpacingEm
        }
    }

    private sealed interface MeasuredCellItem {
        val heightPt: Float
        val gapAfterPt: Float
        data class Para(
            val block: WordBlock.Paragraph,
            val layout: StaticLayout,
            override val heightPt: Float,
            override val gapAfterPt: Float
        ) : MeasuredCellItem
        data class Img(
            val block: WordBlock.Image,
            val xOffsetPt: Float,
            val widthPt: Float,
            override val heightPt: Float,
            override val gapAfterPt: Float
        ) : MeasuredCellItem
        data class Fb(
            val block: WordBlock.Fallback,
            val xOffsetPt: Float,
            val widthPt: Float,
            override val heightPt: Float,
            override val gapAfterPt: Float
        ) : MeasuredCellItem
    }

    private fun layoutTableWithPageBreaks(
        table: WordBlock.Table,
        xPt: Float,
        contentWidthPt: Float,
        startY: Float,
        bodyTopY: Float,
        bodyBottomY: Float,
        isPageEmpty: Boolean,
        fontRegistry: WordEmbeddedFontRegistry? = null
    ): List<LaidOutElement.Table> {
        if (table.rows.isEmpty()) return emptyList()
        val numCols = table.rows.maxOf { row -> row.cells.sumOf { it.gridSpan.coerceAtLeast(1) } }.coerceAtLeast(1)
        val cellSpacing = table.cellSpacingPt.coerceIn(0f, 16f)
        val totalSpacingW = cellSpacing * (numCols + 1)
        val availableWidth = (contentWidthPt - table.indentLeftPt.coerceAtLeast(0f) - totalSpacingW).coerceAtLeast(48f)

        // Preserve original column widths (tblGrid -> cell tcW -> equal fallback); only scale down if wider than availableWidth
        val rawWidths = if (table.columnWidthsPt.size >= numCols) {
            table.columnWidthsPt.take(numCols).map { it.coerceAtLeast(16f) }
        } else {
            val inferred = MutableList(numCols) { 0f }
            table.rows.forEach { row ->
                var ci = 0
                row.cells.forEach { c ->
                    if (c.gridSpan == 1 && ci < numCols && c.widthPt != null && inferred[ci] == 0f) {
                        inferred[ci] = c.widthPt.coerceAtLeast(16f)
                    }
                    ci += c.gridSpan.coerceAtLeast(1)
                }
            }
            if (inferred.all { it > 0f }) inferred else List(numCols) { availableWidth / numCols }
        }
        val rawSum = rawWidths.sum().coerceAtLeast(1f)
        val scale = if (rawSum > availableWidth) availableWidth / rawSum else 1f
        val colWidths = rawWidths.map { it * scale }
        val tableWidth = (colWidths.sum() + totalSpacingW).coerceAtMost(contentWidthPt)

        val tableOriginX = when (table.alignment) {
            WordAlignment.CENTER -> xPt + ((contentWidthPt - tableWidth) / 2f).coerceAtLeast(0f)
            WordAlignment.RIGHT -> xPt + (contentWidthPt - tableWidth).coerceAtLeast(0f)
            else -> xPt + table.indentLeftPt.coerceIn(0f, (contentWidthPt - tableWidth).coerceAtLeast(0f))
        }

        // Pre-measure every row and cell (including custom padding and nested tables)
        data class MeasuredCell(
            val cell: TableCell,
            val colIndex: Int,
            val colSpan: Int,
            val widthPt: Float,
            val padL: Float,
            val padR: Float,
            val padT: Float,
            val padB: Float,
            val contentHeightPt: Float,
            val items: List<MeasuredCellItem>,
            val nestedTables: List<LaidOutElement.Table>
        )

        val rowMeasuredCells = mutableListOf<List<MeasuredCell>>()
        val rowHeights = mutableListOf<Float>()

        for (row in table.rows) {
            val mCells = mutableListOf<MeasuredCell>()
            var colIdx = 0
            var maxRowH = (row.minHeightPt ?: 20f).coerceAtLeast(18f)
            for (cell in row.cells) {
                val span = cell.gridSpan.coerceAtLeast(1)
                val endCol = (colIdx + span).coerceAtMost(numCols)
                val spanCount = (endCol - colIdx).coerceAtLeast(1)
                val cellW = ((colIdx until endCol).sumOf { colWidths[it].toDouble() }.toFloat() +
                    cellSpacing * (spanCount - 1)).coerceAtLeast(16f)
                val padL = cell.paddingLeftPt ?: table.defaultCellPaddingH
                val padR = cell.paddingRightPt ?: table.defaultCellPaddingH
                val padT = cell.paddingTopPt ?: table.defaultCellPaddingV
                val padB = cell.paddingBottomPt ?: table.defaultCellPaddingV
                val textW = (cellW - padL - padR).roundToInt().coerceAtLeast(12)

                val cellItems = mutableListOf<MeasuredCellItem>()
                val effectiveBlocks: List<WordBlock> = cell.contentBlocks.ifEmpty { cell.paragraphs }
                val innerAvailW = (cellW - padL - padR).coerceAtLeast(12f)
                var h = padT
                effectiveBlocks.forEachIndexed { bIdx, blk ->
                    val isLast = (bIdx == effectiveBlocks.lastIndex)
                    when (blk) {
                        is WordBlock.Paragraph -> {
                            val sp = buildSpannable(blk, "", fontRegistry, textW.toFloat())
                            val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                                textSize = blk.runs.firstOrNull()?.fontSizeSp ?: 11f
                                color = Color.rgb(17, 24, 39)
                            }
                            val sl = buildStaticLayout(sp, paint, textW, blk.alignment, blk.lineSpacingMultiplier)
                            val ph = sl.height.toFloat()
                            val gap = if (!isLast) blk.spaceAfterPt.coerceAtMost(4f) else 0f
                            cellItems.add(MeasuredCellItem.Para(blk, sl, ph, gap))
                            h += ph + gap
                        }
                        is WordBlock.Image -> {
                            val rawW = blk.widthPt.coerceAtLeast(8f)
                            val rawH = blk.heightPt.coerceAtLeast(8f)
                            val scale = minOf(1f, innerAvailW / rawW, 240f / rawH)
                            val iw = rawW * scale
                            val ih = rawH * scale
                            val ix = when (blk.alignment) {
                                WordAlignment.CENTER -> padL + (innerAvailW - iw) / 2f
                                WordAlignment.RIGHT -> padL + (innerAvailW - iw)
                                else -> padL
                            }
                            val gap = if (!isLast) 4f else 0f
                            cellItems.add(MeasuredCellItem.Img(blk, ix, iw, ih, gap))
                            h += ih + gap
                        }
                        is WordBlock.Fallback -> {
                            val fw = blk.widthPt.coerceIn(24f, innerAvailW)
                            val fh = blk.heightPt.coerceIn(18f, 48f)
                            val fx = padL + (innerAvailW - fw) / 2f
                            val gap = if (!isLast) 4f else 0f
                            cellItems.add(MeasuredCellItem.Fb(blk, fx, fw, fh, gap))
                            h += fh + gap
                        }
                        else -> Unit
                    }
                }

                val laidOutNested = mutableListOf<LaidOutElement.Table>()
                val nestedAvailW = (cellW - padL - padR).coerceAtLeast(16f)
                cell.nestedTables.forEach { nestedTbl ->
                    if (cellItems.isNotEmpty() || laidOutNested.isNotEmpty()) h += 3f
                    val nestedList = layoutTableWithPageBreaks(
                        table = nestedTbl,
                        xPt = 0f,
                        contentWidthPt = nestedAvailW,
                        startY = h,
                        bodyTopY = 0f,
                        bodyBottomY = 10_000f,
                        isPageEmpty = true,
                        fontRegistry = fontRegistry
                    )
                    nestedList.forEach { nt ->
                        laidOutNested.add(nt)
                        h = nt.yPt + nt.heightPt
                    }
                }
                h += padB

                if (cell.verticalMerge != "continue") {
                    maxRowH = max(maxRowH, h)
                }
                mCells.add(
                    MeasuredCell(
                        cell = cell,
                        colIndex = colIdx,
                        colSpan = spanCount,
                        widthPt = cellW,
                        padL = padL,
                        padR = padR,
                        padT = padT,
                        padB = padB,
                        contentHeightPt = h,
                        items = cellItems,
                        nestedTables = laidOutNested
                    )
                )
                colIdx = endCol
            }
            rowMeasuredCells.add(mCells)
            rowHeights.add(maxRowH)
        }

        // Consecutive leading rows marked w:tblHeader repeat on every continuation page
        val repeatHeaderIndices = mutableListOf<Int>()
        for (idx in table.rows.indices) {
            if (table.rows[idx].repeatOnNewPage) {
                repeatHeaderIndices.add(idx)
            } else break
        }
        val repeatHeadersHeight = repeatHeaderIndices.sumOf { rowHeights[it].toDouble() }.toFloat()

        fun buildRowCells(
            rowList: List<Int>,
            startRowY: Float
        ): List<LaidOutTableCell> {
            val builtCells = mutableListOf<LaidOutTableCell>()
            var yOff = startRowY + cellSpacing
            for (pos in rowList.indices) {
                val r = rowList[pos]
                val rh = rowHeights[r]
                val mCells = rowMeasuredCells[r]
                for (mc in mCells) {
                    if (mc.cell.verticalMerge == "continue") continue
                    var rSpan = 1
                    var spannedH = rh
                    if (mc.cell.verticalMerge == "restart") {
                        var nextPos = pos + 1
                        while (nextPos < rowList.size) {
                            val nextR = rowList[nextPos]
                            val match = rowMeasuredCells[nextR].firstOrNull { it.colIndex == mc.colIndex }
                            if (match != null && match.cell.verticalMerge == "continue") {
                                rSpan++
                                spannedH += rowHeights[nextR] + cellSpacing
                                nextPos++
                            } else break
                        }
                    }

                    val cellX = tableOriginX + cellSpacing * (mc.colIndex + 1) +
                        (0 until mc.colIndex).sumOf { colWidths[it].toDouble() }.toFloat()
                    val innerContentH = (mc.contentHeightPt - mc.padT - mc.padB).coerceAtLeast(0f)
                    val extraV = (spannedH - mc.padT - mc.padB - innerContentH).coerceAtLeast(0f)
                    var py = when (mc.cell.verticalAlignment) {
                        WordVerticalAlignment.CENTER -> mc.padT + extraV / 2f
                        WordVerticalAlignment.BOTTOM -> mc.padT + extraV
                        WordVerticalAlignment.TOP -> mc.padT
                    }
                    val cellParas = mutableListOf<LaidOutCellParagraph>()
                    val cellImages = mutableListOf<LaidOutCellImage>()
                    val cellFallbacks = mutableListOf<LaidOutCellFallback>()
                    mc.items.forEach { item ->
                        when (item) {
                            is MeasuredCellItem.Para -> {
                                cellParas.add(LaidOutCellParagraph(item.block, item.layout, py, item.heightPt))
                            }
                            is MeasuredCellItem.Img -> {
                                cellImages.add(LaidOutCellImage(item.block, item.xOffsetPt, py, item.widthPt, item.heightPt))
                            }
                            is MeasuredCellItem.Fb -> {
                                cellFallbacks.add(LaidOutCellFallback(item.block, item.xOffsetPt, py, item.widthPt, item.heightPt))
                            }
                        }
                        py += item.heightPt + item.gapAfterPt
                    }

                    val positionedNested = mc.nestedTables.map { nt ->
                        val dy = yOff + (py - mc.contentHeightPt + mc.padB + mc.padT)
                        shiftTableCoords(nt, dx = cellX + mc.padL, dy = yOff)
                    }

                    val defaultBg = if (r == 0 && table.rows[r].isHeader && mc.cell.backgroundColorArgb == null) {
                        0xFFF3F4F6L
                    } else mc.cell.backgroundColorArgb

                    builtCells.add(
                        LaidOutTableCell(
                            cell = mc.cell,
                            rowIndex = r,
                            colIndex = mc.colIndex,
                            colSpan = mc.colSpan,
                            rowSpan = rSpan,
                            xPt = cellX,
                            yPt = yOff,
                            widthPt = mc.widthPt,
                            heightPt = spannedH,
                            paragraphs = cellParas,
                            backgroundColorArgb = defaultBg,
                            borderColorArgb = mc.cell.borderColorArgb ?: table.borderColorArgb ?: 0xFFD1D5DBL,
                            borderWidthPt = mc.cell.borderWidthPt ?: table.borderWidthPt ?: 0.75f,
                            hasBorders = table.hasBorders,
                            paddingLeftPt = mc.padL,
                            paddingRightPt = mc.padR,
                            nestedTables = positionedNested,
                            borders = mc.cell.borders,
                            borderStyle = table.borderStyle,
                            images = cellImages,
                            fallbacks = cellFallbacks
                        )
                    )
                }
                yOff += rh + cellSpacing
            }
            return builtCells
        }

        // Split rows across pages
        val resultTables = mutableListOf<LaidOutElement.Table>()
        var curY = startY
        var rowStart = 0
        val pageBodyHeight = (bodyBottomY - bodyTopY).coerceAtLeast(48f)

        while (rowStart < table.rows.size) {
            val isContinuation = rowStart > 0 && repeatHeaderIndices.isNotEmpty() && rowStart > repeatHeaderIndices.last()
            val headerReserve = if (isContinuation && repeatHeadersHeight < pageBodyHeight * 0.6f) repeatHeadersHeight else 0f
            val firstRowH = rowHeights[rowStart] + cellSpacing * 2

            if (curY + headerReserve + firstRowH > bodyBottomY && (!isPageEmpty || resultTables.isNotEmpty())) {
                curY = bodyTopY
            }

            // Handle a single row taller than the entire available page height by splitting cell text across pages
            if (rowHeights[rowStart] > pageBodyHeight) {
                val tallSlices = splitTallTableRow(
                    table = table,
                    rowIndex = rowStart,
                    mCells = rowMeasuredCells[rowStart],
                    colWidths = colWidths,
                    cellSpacing = cellSpacing,
                    tableOriginX = tableOriginX,
                    tableWidth = tableWidth,
                    startY = curY,
                    bodyTopY = bodyTopY,
                    bodyBottomY = bodyBottomY,
                    fontRegistry = fontRegistry
                )
                resultTables.addAll(tallSlices)
                rowStart++
                curY = bodyTopY
                continue
            }

            var rowEnd = rowStart
            var accH = headerReserve + cellSpacing
            while (rowEnd < table.rows.size) {
                val rh = rowHeights[rowEnd] + cellSpacing
                if (curY + accH + rh > bodyBottomY && rowEnd > rowStart) break
                accH += rh
                rowEnd++
            }
            if (rowEnd == rowStart) {
                accH += rowHeights[rowStart] + cellSpacing
                rowEnd = rowStart + 1
            }

            val pageRowIndices = buildList {
                if (headerReserve > 0f) addAll(repeatHeaderIndices)
                for (r in rowStart until rowEnd) add(r)
            }
            val builtCells = buildRowCells(pageRowIndices, curY)
            resultTables.add(
                LaidOutElement.Table(
                    block = table,
                    xPt = tableOriginX,
                    yPt = curY,
                    widthPt = tableWidth,
                    heightPt = accH,
                    cells = builtCells
                )
            )
            rowStart = rowEnd
            curY = bodyTopY
        }

        return resultTables
    }

    private fun shiftTableCoords(tbl: LaidOutElement.Table, dx: Float, dy: Float): LaidOutElement.Table {
        return tbl.copy(
            xPt = tbl.xPt + dx,
            yPt = tbl.yPt + dy,
            cells = tbl.cells.map { c ->
                c.copy(
                    xPt = c.xPt + dx,
                    yPt = c.yPt + dy,
                    nestedTables = c.nestedTables.map { shiftTableCoords(it, dx, dy) }
                )
            }
        )
    }

    private fun splitTallTableRow(
        table: WordBlock.Table,
        rowIndex: Int,
        mCells: List<Any>,
        colWidths: List<Float>,
        cellSpacing: Float,
        tableOriginX: Float,
        tableWidth: Float,
        startY: Float,
        bodyTopY: Float,
        bodyBottomY: Float,
        fontRegistry: WordEmbeddedFontRegistry? = null
    ): List<LaidOutElement.Table> {
        val row = table.rows[rowIndex]
        val slices = mutableListOf<LaidOutElement.Table>()
        val paraCursors = IntArray(row.cells.size) { 0 }
        var curY = startY

        while (true) {
            val availH = (bodyBottomY - curY - cellSpacing * 2).coerceAtLeast(36f)
            var anyRemaining = false
            val builtCells = mutableListOf<LaidOutTableCell>()
            var sliceMaxH = 24f
            var colIdx = 0

            row.cells.forEachIndexed { cellIdx, cell ->
                val span = cell.gridSpan.coerceAtLeast(1)
                val endCol = (colIdx + span).coerceAtMost(colWidths.size)
                val spanCount = (endCol - colIdx).coerceAtLeast(1)
                val cellW = ((colIdx until endCol).sumOf { colWidths[it].toDouble() }.toFloat() +
                    cellSpacing * (spanCount - 1)).coerceAtLeast(16f)
                val padL = cell.paddingLeftPt ?: table.defaultCellPaddingH
                val padR = cell.paddingRightPt ?: table.defaultCellPaddingH
                val padT = cell.paddingTopPt ?: table.defaultCellPaddingV
                val padB = cell.paddingBottomPt ?: table.defaultCellPaddingV
                val textW = (cellW - padL - padR).roundToInt().coerceAtLeast(12)

                val cellParas = mutableListOf<LaidOutCellParagraph>()
                val cellImages = mutableListOf<LaidOutCellImage>()
                val cellFallbacks = mutableListOf<LaidOutCellFallback>()
                val effectiveBlocks: List<WordBlock> = cell.contentBlocks.ifEmpty { cell.paragraphs }
                val innerAvailW = (cellW - padL - padR).coerceAtLeast(12f)
                var py = padT
                var pIdx = paraCursors[cellIdx]
                while (pIdx < effectiveBlocks.size) {
                    val blk = effectiveBlocks[pIdx]
                    when (blk) {
                        is WordBlock.Paragraph -> {
                            val sp = buildSpannable(blk, "", fontRegistry, textW.toFloat())
                            val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                                textSize = blk.runs.firstOrNull()?.fontSizeSp ?: 11f
                                color = Color.rgb(17, 24, 39)
                            }
                            val sl = buildStaticLayout(sp, paint, textW, blk.alignment, blk.lineSpacingMultiplier)
                            val ph = sl.height.toFloat()
                            if (py + ph + padB > availH && (cellParas.isNotEmpty() || cellImages.isNotEmpty())) {
                                anyRemaining = true
                                break
                            }
                            cellParas.add(LaidOutCellParagraph(blk, sl, py, ph))
                            py += ph + blk.spaceAfterPt.coerceAtMost(4f)
                        }
                        is WordBlock.Image -> {
                            val rawW = blk.widthPt.coerceAtLeast(8f)
                            val rawH = blk.heightPt.coerceAtLeast(8f)
                            val scale = minOf(1f, innerAvailW / rawW, 240f / rawH)
                            val iw = rawW * scale
                            val ih = rawH * scale
                            if (py + ih + padB > availH && (cellParas.isNotEmpty() || cellImages.isNotEmpty())) {
                                anyRemaining = true
                                break
                            }
                            val ix = when (blk.alignment) {
                                WordAlignment.CENTER -> padL + (innerAvailW - iw) / 2f
                                WordAlignment.RIGHT -> padL + (innerAvailW - iw)
                                else -> padL
                            }
                            cellImages.add(LaidOutCellImage(blk, ix, py, iw, ih))
                            py += ih + 4f
                        }
                        is WordBlock.Fallback -> {
                            val fw = blk.widthPt.coerceIn(24f, innerAvailW)
                            val fh = blk.heightPt.coerceIn(18f, 48f)
                            if (py + fh + padB > availH && (cellParas.isNotEmpty() || cellImages.isNotEmpty())) {
                                anyRemaining = true
                                break
                            }
                            val fx = padL + (innerAvailW - fw) / 2f
                            cellFallbacks.add(LaidOutCellFallback(blk, fx, py, fw, fh))
                            py += fh + 4f
                        }
                        else -> Unit
                    }
                    pIdx++
                }
                paraCursors[cellIdx] = pIdx
                if (pIdx < effectiveBlocks.size) anyRemaining = true

                sliceMaxH = max(sliceMaxH, (py + padB).coerceAtMost(availH))
                val cellX = tableOriginX + cellSpacing * (colIdx + 1) +
                    (0 until colIdx).sumOf { colWidths[it].toDouble() }.toFloat()
                builtCells.add(
                    LaidOutTableCell(
                        cell = cell,
                        rowIndex = rowIndex,
                        colIndex = colIdx,
                        colSpan = spanCount,
                        rowSpan = 1,
                        xPt = cellX,
                        yPt = curY + cellSpacing,
                        widthPt = cellW,
                        heightPt = sliceMaxH,
                        paragraphs = cellParas,
                        backgroundColorArgb = cell.backgroundColorArgb,
                        borderColorArgb = cell.borderColorArgb ?: table.borderColorArgb ?: 0xFFD1D5DBL,
                        borderWidthPt = cell.borderWidthPt ?: table.borderWidthPt ?: 0.75f,
                        hasBorders = table.hasBorders,
                        paddingLeftPt = padL,
                        paddingRightPt = padR,
                        borders = cell.borders,
                        borderStyle = table.borderStyle,
                        images = cellImages,
                        fallbacks = cellFallbacks
                    )
                )
                colIdx = endCol
            }

            // Equalize slice height across all cells in this row slice
            val equalized = builtCells.map { it.copy(heightPt = sliceMaxH) }
            slices.add(
                LaidOutElement.Table(
                    block = table,
                    xPt = tableOriginX,
                    yPt = curY,
                    widthPt = tableWidth,
                    heightPt = sliceMaxH + cellSpacing * 2,
                    cells = equalized
                )
            )
            if (!anyRemaining) break
            curY = bodyTopY
        }
        return slices
    }
}
