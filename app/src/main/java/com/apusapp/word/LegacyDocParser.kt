package com.apusapp.word

import android.graphics.BitmapFactory
import org.apache.poi.EncryptedDocumentException
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.usermodel.HeaderStories
import org.apache.poi.hwpf.usermodel.Paragraph
import java.io.File
import java.io.FileInputStream

/**
 * Legacy Microsoft Word (.doc, Word 97-2003 OLE2 binary) parser using Apache POI HWPFDocument.
 */
object LegacyDocParser {

    fun parse(file: File): Result<WordDocumentModel> = runCatching {
        FileInputStream(file).use { fis ->
            val doc = try {
                HWPFDocument(fis)
            } catch (e: EncryptedDocumentException) {
                throw SecurityException("This .doc file is password-protected and cannot be opened.")
            }

            val blocks = mutableListOf<WordBlock>()
            val range = doc.range
            val numParagraphs = range.numParagraphs()

            var i = 0
            while (i < numParagraphs) {
                val p = range.getParagraph(i)
                if (p.isInTable) {
                    val tableRows = mutableListOf<TableRow>()
                    val tableLevel = p.tableLevel
                    val table = runCatching { range.getTable(p) }.getOrNull()
                    if (table != null) {
                        for (r in 0 until table.numRows()) {
                            val hwpfRow = table.getRow(r)
                            val cells = mutableListOf<TableCell>()
                            for (c in 0 until hwpfRow.numCells()) {
                                val hwpfCell = hwpfRow.getCell(c)
                                val cellParas = mutableListOf<WordBlock.Paragraph>()
                                for (cp in 0 until hwpfCell.numParagraphs()) {
                                    cellParas.add(convertParagraph(hwpfCell.getParagraph(cp)))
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
                                        paragraphs = cellParas,
                                        widthPt = cellWidthPt,
                                        verticalMerge = vMerge,
                                        verticalAlignment = vAlign,
                                        borderColorArgb = cellBorderColor
                                    )
                                )
                            }
                            tableRows.add(TableRow(cells = cells, isHeader = (r == 0)))
                        }
                        blocks.add(WordBlock.Table(rows = tableRows))
                        // Advance past table paragraphs
                        while (i < numParagraphs && range.getParagraph(i).isInTable && range.getParagraph(i).tableLevel >= tableLevel) {
                            i++
                        }
                        continue
                    }
                }

                if (p.pageBreakBefore()) {
                    blocks.add(WordBlock.PageBreak())
                }

                val converted = convertParagraph(p)
                if (converted.runs.any { it.text.isNotEmpty() }) {
                    blocks.add(converted)
                }
                i++
            }

            // Append embedded pictures if present
            runCatching {
                doc.picturesTable?.allPictures?.forEach { pic ->
                    val bytes = pic.content
                    if (bytes != null && bytes.isNotEmpty()) {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        val w = opts.outWidth.takeIf { it > 0 }?.toFloat() ?: 320f
                        val h = opts.outHeight.takeIf { it > 0 }?.toFloat() ?: 200f
                        val scale = if (w > 440f) 440f / w else 1f
                        blocks.add(
                            WordBlock.Image(
                                imageBytes = bytes,
                                extension = pic.suggestFileExtension() ?: "png",
                                widthPt = w * scale,
                                heightPt = h * scale
                            )
                        )
                    }
                }
            }

            val headerStories = runCatching { HeaderStories(doc) }.getOrNull()
            val headerParagraphs = mutableListOf<WordBlock.Paragraph>()
            val footerParagraphs = mutableListOf<WordBlock.Paragraph>()
            runCatching {
                headerStories?.oddHeaderSubrange?.let { sub ->
                    for (hp in 0 until sub.numParagraphs()) {
                        val conv = convertParagraph(sub.getParagraph(hp))
                        if (conv.runs.any { it.text.isNotEmpty() }) headerParagraphs.add(conv)
                    }
                }
                headerStories?.oddFooterSubrange?.let { sub ->
                    for (fp in 0 until sub.numParagraphs()) {
                        val conv = convertParagraph(sub.getParagraph(fp))
                        if (conv.runs.any { it.text.isNotEmpty() }) footerParagraphs.add(conv)
                    }
                }
            }
            val headerText = headerParagraphs.joinToString("\n") { it.plainText() }.trim()
                .ifEmpty { runCatching { headerStories?.oddHeaderSubrange?.text()?.trim().orEmpty() }.getOrDefault("") }
            val footerText = footerParagraphs.joinToString("\n") { it.plainText() }.trim()
                .ifEmpty { runCatching { headerStories?.oddFooterSubrange?.text()?.trim().orEmpty() }.getOrDefault("") }

            var pageWidthPt = 595f
            var pageHeightPt = 842f
            var marginLeftPt = 54f
            var marginRightPt = 54f
            var marginTopPt = 54f
            var marginBottomPt = 54f
            runCatching {
                if (range.numSections() > 0) {
                    val sec = range.getSection(0)
                    val pw = (sec.pageWidth / 20f).takeIf { it in 250f..1600f }
                    val ph = (sec.pageHeight / 20f).takeIf { it in 250f..1800f }
                    if (pw != null) pageWidthPt = pw
                    if (ph != null) pageHeightPt = ph
                    (sec.marginLeft / 20f).takeIf { it in 18f..144f }?.let { marginLeftPt = it }
                    (sec.marginRight / 20f).takeIf { it in 18f..144f }?.let { marginRightPt = it }
                    (sec.marginTop / 20f).takeIf { it in 18f..144f }?.let { marginTopPt = it }
                    (sec.marginBottom / 20f).takeIf { it in 18f..144f }?.let { marginBottomPt = it }
                }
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
                isLegacyDoc = true,
                sourceFile = file,
                headerContent = WordHeaderFooterContent(paragraphs = headerParagraphs),
                footerContent = WordHeaderFooterContent(paragraphs = footerParagraphs)
            )
        }
    }

    private fun convertParagraph(p: Paragraph): WordBlock.Paragraph {
        val runs = mutableListOf<WordTextRun>()
        for (rIdx in 0 until p.numCharacterRuns()) {
            val cr = p.getCharacterRun(rIdx)
            val rawText = (cr.text() ?: "")
                .replace(Regex("\u0013[^\u0014\u0015]*\u0014"), "")
                .replace("\u0013", "")
                .replace("\u0014", "")
                .replace("\u0015", "")
                .replace("\r", "")
                .replace("\u0007", "")
                .replace("\u000B", "\n")
            if (rawText.isEmpty()) continue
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
            runs.add(
                WordTextRun(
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
            )
        }
        val alignment = when (p.justification) {
            1 -> WordAlignment.CENTER
            2 -> WordAlignment.RIGHT
            3 -> WordAlignment.JUSTIFY
            else -> WordAlignment.LEFT
        }
        val heading = if (p.ilvl in 0..3 && runs.isNotEmpty() && runs.all { it.isBold && it.fontSizeSp >= 14f }) {
            if (runs.first().fontSizeSp >= 18f) 1 else 2
        } else 0
        val listType = if (p.isInList) WordListType.BULLET else WordListType.NONE
        val spaceBeforePt = (p.spacingBefore / 20f).coerceIn(0f, 36f)
        val spaceAfterPt = (p.spacingAfter / 20f).coerceIn(0f, 36f).let { if (it == 0f) 4f else it }
        val lineMult = 1.15f
        val indentLeftPt = (p.indentFromLeft / 20f).coerceIn(0f, 180f)
        val indentRightPt = (p.indentFromRight / 20f).coerceIn(0f, 180f)
        val firstLineIndentPt = (p.firstLineIndent / 20f).coerceIn(-72f, 72f)
        return WordBlock.Paragraph(
            runs = runs,
            alignment = alignment,
            headingLevel = heading,
            listType = listType,
            listLevel = p.ilvl.coerceIn(0, 4),
            spaceBeforePt = spaceBeforePt,
            spaceAfterPt = spaceAfterPt,
            lineSpacingMultiplier = lineMult,
            indentLeftPt = indentLeftPt,
            indentRightPt = indentRightPt,
            firstLineIndentPt = firstLineIndentPt
        )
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
