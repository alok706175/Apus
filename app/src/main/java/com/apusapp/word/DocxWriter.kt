package com.apusapp.word

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates valid OOXML (.docx) files from a [WordDocumentModel].
 * Supports formatted paragraphs, headings, lists, tables, embedded images, page breaks, and headers/footers.
 */
object DocxWriter {

    suspend fun writeDocx(model: WordDocumentModel, outputFile: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                outputFile.parentFile?.mkdirs()

                data class MediaItem(val relId: String, val fileName: String, val bytes: ByteArray, val ext: String)
                val mediaItems = mutableListOf<MediaItem>()
                var imgCounter = 1

                model.blocks.filterIsInstance<WordBlock.Image>().forEach { img ->
                    val ext = img.extension.lowercase().let {
                        if (it == "jpg" || it == "jpeg" || it == "png") it else "png"
                    }
                    mediaItems.add(
                        MediaItem(
                            relId = "rIdImg$imgCounter",
                            fileName = "image$imgCounter.$ext",
                            bytes = img.imageBytes,
                            ext = ext
                        )
                    )
                    imgCounter++
                }

                val hasHeader = model.headerText.isNotBlank()
                val hasFooter = model.footerText.isNotBlank()

                ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
                    // 1. [Content_Types].xml
                    zos.putNextEntry(ZipEntry("[Content_Types].xml"))
                    zos.write(buildContentTypesXml(mediaItems.map { it.ext }.distinct(), hasHeader, hasFooter).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    // 2. _rels/.rels
                    zos.putNextEntry(ZipEntry("_rels/.rels"))
                    zos.write(ROOT_RELS_XML.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    // 3. word/_rels/document.xml.rels
                    zos.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
                    zos.write(buildDocumentRelsXml(mediaItems.map { it.relId to "media/${it.fileName}" }, hasHeader, hasFooter).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    // 4. word/styles.xml
                    zos.putNextEntry(ZipEntry("word/styles.xml"))
                    zos.write(STYLES_XML.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    // 5. word/numbering.xml
                    zos.putNextEntry(ZipEntry("word/numbering.xml"))
                    zos.write(NUMBERING_XML.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    // 6. Header / Footer
                    if (hasHeader) {
                        zos.putNextEntry(ZipEntry("word/header1.xml"))
                        zos.write(buildHeaderFooterXml("hdr", model.headerText).toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                    if (hasFooter) {
                        zos.putNextEntry(ZipEntry("word/footer1.xml"))
                        zos.write(buildHeaderFooterXml("ftr", model.footerText).toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }

                    // 7. Media files
                    mediaItems.forEach { m ->
                        zos.putNextEntry(ZipEntry("word/media/${m.fileName}"))
                        zos.write(m.bytes)
                        zos.closeEntry()
                    }

                    // 8. word/document.xml
                    zos.putNextEntry(ZipEntry("word/document.xml"))
                    zos.write(buildDocumentXml(model, mediaItems.map { it.relId }, hasHeader, hasFooter).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                outputFile
            }
        }

    private fun buildContentTypesXml(imageExts: List<String>, hasHeader: Boolean, hasFooter: Boolean): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        sb.append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        sb.append("""<Default Extension="xml" ContentType="application/xml"/>""")
        if (imageExts.contains("png")) {
            sb.append("""<Default Extension="png" ContentType="image/png"/>""")
        }
        if (imageExts.contains("jpg") || imageExts.contains("jpeg")) {
            sb.append("""<Default Extension="jpg" ContentType="image/jpeg"/>""")
            sb.append("""<Default Extension="jpeg" ContentType="image/jpeg"/>""")
        }
        sb.append("""<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>""")
        sb.append("""<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>""")
        sb.append("""<Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>""")
        if (hasHeader) {
            sb.append("""<Override PartName="/word/header1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"/>""")
        }
        if (hasFooter) {
            sb.append("""<Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>""")
        }
        sb.append("""</Types>""")
        return sb.toString()
    }

    private fun buildDocumentRelsXml(
        mediaTargets: List<Pair<String, String>>,
        hasHeader: Boolean,
        hasFooter: Boolean
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        sb.append("""<Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        sb.append("""<Relationship Id="rIdNumbering" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>""")
        if (hasHeader) {
            sb.append("""<Relationship Id="rIdHeader1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>""")
        }
        if (hasFooter) {
            sb.append("""<Relationship Id="rIdFooter1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>""")
        }
        mediaTargets.forEach { (rId, target) ->
            sb.append("""<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="$target"/>""")
        }
        sb.append("""</Relationships>""")
        return sb.toString()
    }

    private fun buildHeaderFooterXml(rootTag: String, text: String): String {
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<w:$rootTag xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""" +
            """<w:p><w:pPr><w:jc w:val="center"/></w:pPr><w:r><w:rPr><w:sz w:val="18"/><w:color w:val="6B7280"/></w:rPr><w:t xml:space="preserve">${escapeXml(text)}</w:t></w:r></w:p>""" +
            """</w:$rootTag>"""
    }

    private fun buildDocumentXml(
        model: WordDocumentModel,
        imageRelIds: List<String>,
        hasHeader: Boolean,
        hasFooter: Boolean
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """)
        sb.append("""xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" """)
        sb.append("""xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """)
        sb.append("""xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """)
        sb.append("""xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">""")
        sb.append("""<w:body>""")

        var imgCursor = 0
        var docPrId = 1

        model.blocks.forEach { block ->
            when (block) {
                is WordBlock.Paragraph -> appendParagraphXml(sb, block)
                is WordBlock.Table -> appendTableXml(sb, block)
                is WordBlock.Image -> {
                    val relId = imageRelIds.getOrNull(imgCursor++)
                    if (relId != null) {
                        appendImageXml(sb, block, relId, docPrId++)
                    }
                }
                is WordBlock.PageBreak -> {
                    sb.append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
                is WordBlock.SectionBreak -> {
                    sb.append("""<w:p><w:pPr><w:sectPr/></w:pPr></w:p>""")
                }
            }
        }

        if (model.blocks.isEmpty()) {
            sb.append("""<w:p/>""")
        }

        val wTwips = (model.pageWidthPt * 20f).toInt().coerceAtLeast(5000)
        val hTwips = (model.pageHeightPt * 20f).toInt().coerceAtLeast(5000)
        val mlTwips = (model.marginLeftPt * 20f).toInt().coerceAtLeast(360)
        val mrTwips = (model.marginRightPt * 20f).toInt().coerceAtLeast(360)
        val mtTwips = (model.marginTopPt * 20f).toInt().coerceAtLeast(360)
        val mbTwips = (model.marginBottomPt * 20f).toInt().coerceAtLeast(360)

        sb.append("""<w:sectPr>""")
        if (hasHeader) {
            sb.append("""<w:headerReference w:type="default" r:id="rIdHeader1"/>""")
        }
        if (hasFooter) {
            sb.append("""<w:footerReference w:type="default" r:id="rIdFooter1"/>""")
        }
        if (model.pageWidthPt > model.pageHeightPt) {
            sb.append("""<w:pgSz w:w="$wTwips" w:h="$hTwips" w:orient="landscape"/>""")
        } else {
            sb.append("""<w:pgSz w:w="$wTwips" w:h="$hTwips"/>""")
        }
        sb.append("""<w:pgMar w:top="$mtTwips" w:right="$mrTwips" w:bottom="$mbTwips" w:left="$mlTwips"/>""")
        sb.append("""</w:sectPr>""")
        sb.append("""</w:body></w:document>""")
        return sb.toString()
    }

    private fun appendParagraphXml(sb: StringBuilder, para: WordBlock.Paragraph) {
        sb.append("<w:p>")
        sb.append("<w:pPr>")
        if (para.headingLevel in 1..4) {
            sb.append("""<w:pStyle w:val="Heading${para.headingLevel}"/>""")
        }
        if (para.listType != WordListType.NONE) {
            val numId = if (para.listType == WordListType.BULLET) 1 else 2
            sb.append("""<w:numPr><w:ilvl w:val="${para.listLevel.coerceIn(0, 4)}"/><w:numId w:val="$numId"/></w:numPr>""")
        }
        val jc = when (para.alignment) {
            WordAlignment.CENTER -> "center"
            WordAlignment.RIGHT -> "right"
            WordAlignment.JUSTIFY -> "both"
            WordAlignment.LEFT -> "left"
        }
        sb.append("""<w:jc w:val="$jc"/>""")
        val beforeTwips = (para.spaceBeforePt * 20f).toInt().coerceAtLeast(0)
        val afterTwips = (para.spaceAfterPt * 20f).toInt().coerceAtLeast(0)
        val lineTwips = (para.lineSpacingMultiplier * 240f).toInt().coerceIn(200, 600)
        sb.append("""<w:spacing w:before="$beforeTwips" w:after="$afterTwips" w:line="$lineTwips" w:lineRule="auto"/>""")
        if (para.indentLeftPt > 0f || para.indentRightPt > 0f || para.firstLineIndentPt != 0f) {
            val lTwips = (para.indentLeftPt * 20f).toInt().coerceAtLeast(0)
            val rTwips = (para.indentRightPt * 20f).toInt().coerceAtLeast(0)
            val flAttr = when {
                para.firstLineIndentPt > 0f -> """ w:firstLine="${(para.firstLineIndentPt * 20f).toInt()}""""
                para.firstLineIndentPt < 0f -> """ w:hanging="${(-para.firstLineIndentPt * 20f).toInt()}""""
                else -> ""
            }
            sb.append("""<w:ind w:left="$lTwips" w:right="$rTwips"$flAttr/>""")
        }
        if (para.backgroundColorArgb != null) {
            val bgHex = String.format("%06X", para.backgroundColorArgb and 0xFFFFFFL)
            sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="$bgHex"/>""")
        }
        sb.append("</w:pPr>")

        para.runs.forEach { run ->
            sb.append("<w:r>")
            sb.append("<w:rPr>")
            val fontName = when (run.fontFamily) {
                "Serif" -> "Times New Roman"
                "Mono" -> "Courier New"
                else -> "Calibri"
            }
            sb.append("""<w:rFonts w:ascii="$fontName" w:hAnsi="$fontName"/>""")
            if (run.isBold) sb.append("<w:b/>")
            if (run.isItalic) sb.append("<w:i/>")
            if (run.isUnderline) sb.append("""<w:u w:val="single"/>""")
            if (run.isStrikethrough) sb.append("<w:strike/>")
            val szHalfPt = (run.fontSizeSp * 2f).toInt().coerceIn(14, 96)
            sb.append("""<w:sz w:val="$szHalfPt"/><w:szCs w:val="$szHalfPt"/>""")
            val rgbHex = String.format("%06X", run.colorArgb and 0xFFFFFFL)
            sb.append("""<w:color w:val="$rgbHex"/>""")
            if (run.isSuperscript) {
                sb.append("""<w:vertAlign w:val="superscript"/>""")
            } else if (run.isSubscript) {
                sb.append("""<w:vertAlign w:val="subscript"/>""")
            }
            if (run.backgroundColorArgb != null) {
                val shdHex = String.format("%06X", run.backgroundColorArgb and 0xFFFFFFL)
                sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="$shdHex"/>""")
            }
            if (run.letterSpacingSp != null) {
                val spTwips = (run.letterSpacingSp * 20f).toInt()
                sb.append("""<w:spacing w:val="$spTwips"/>""")
            }
            sb.append("</w:rPr>")
            sb.append("""<w:t xml:space="preserve">${escapeXml(run.text)}</w:t>""")
            sb.append("</w:r>")
        }
        sb.append("</w:p>")
    }

    private fun appendTableXml(sb: StringBuilder, table: WordBlock.Table) {
        sb.append("<w:tbl>")
        sb.append(
            """<w:tblPr><w:tblW w:w="5000" w:type="pct"/><w:tblBorders>""" +
                """<w:top w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>""" +
                """<w:left w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>""" +
                """<w:bottom w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>""" +
                """<w:right w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>""" +
                """<w:insideH w:val="single" w:sz="4" w:space="0" w:color="E2E8F0"/>""" +
                """<w:insideV w:val="single" w:sz="4" w:space="0" w:color="E2E8F0"/>""" +
                """</w:tblBorders></w:tblPr>"""
        )
        if (table.columnWidthsPt.isNotEmpty()) {
            sb.append("<w:tblGrid>")
            table.columnWidthsPt.forEach { wPt ->
                val colTwips = (wPt * 20f).toInt().coerceAtLeast(360)
                sb.append("""<w:gridCol w:w="$colTwips"/>""")
            }
            sb.append("</w:tblGrid>")
        }
        table.rows.forEach { row ->
            sb.append("<w:tr>")
            row.cells.forEach { cell ->
                sb.append("<w:tc>")
                if (cell.backgroundColorArgb != null || cell.widthPt != null) {
                    sb.append("<w:tcPr>")
                    if (cell.widthPt != null) {
                        val cwTwips = (cell.widthPt * 20f).toInt().coerceAtLeast(360)
                        sb.append("""<w:tcW w:w="$cwTwips" w:type="dxa"/>""")
                    }
                    if (cell.backgroundColorArgb != null) {
                        val bgHex = String.format("%06X", cell.backgroundColorArgb and 0xFFFFFFL)
                        sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="$bgHex"/>""")
                    }
                    sb.append("</w:tcPr>")
                }
                if (cell.paragraphs.isEmpty()) {
                    sb.append("<w:p/>")
                } else {
                    cell.paragraphs.forEach { p -> appendParagraphXml(sb, p) }
                }
                sb.append("</w:tc>")
            }
            sb.append("</w:tr>")
        }
        sb.append("</w:tbl>")
    }

    private fun appendImageXml(sb: StringBuilder, img: WordBlock.Image, relId: String, docPrId: Int) {
        // 1 pt = 12700 EMUs
        val cx = (img.widthPt * 12700f).toLong().coerceAtLeast(100000L)
        val cy = (img.heightPt * 12700f).toLong().coerceAtLeast(100000L)
        val jc = when (img.alignment) {
            WordAlignment.LEFT -> "left"
            WordAlignment.RIGHT -> "right"
            else -> "center"
        }
        sb.append("""<w:p><w:pPr><w:jc w:val="$jc"/></w:pPr><w:r><w:drawing>""")
        sb.append("""<wp:inline distT="0" distB="0" distL="0" distR="0">""")
        sb.append("""<wp:extent cx="$cx" cy="$cy"/>""")
        sb.append("""<wp:docPr id="$docPrId" name="Image $docPrId"/>""")
        sb.append("""<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">""")
        sb.append("""<pic:pic><pic:nvPicPr><pic:cNvPr id="$docPrId" name="Image $docPrId"/><pic:cNvPicPr/></pic:nvPicPr>""")
        sb.append("""<pic:blipFill><a:blip r:embed="$relId"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>""")
        sb.append("""<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>""")
        sb.append("""</pic:pic></a:graphicData></a:graphic>""")
        sb.append("""</wp:inline></w:drawing></w:r></w:p>""")
    }

    private fun escapeXml(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                '\t' -> sb.append("    ")
                else -> {
                    val code = ch.code
                    if (code == 0x9 || code == 0xA || code == 0xD || code >= 0x20) {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    private const val ROOT_RELS_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>""" +
            """</Relationships>"""

    private const val STYLES_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""" +
            """<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>""" +
            """<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:rPr><w:b/><w:sz w:val="40"/></w:rPr></w:style>""" +
            """<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:rPr><w:b/><w:sz w:val="34"/></w:rPr></w:style>""" +
            """<w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:rPr><w:b/><w:sz w:val="30"/></w:rPr></w:style>""" +
            """<w:style w:type="paragraph" w:styleId="Heading4"><w:name w:val="heading 4"/><w:rPr><w:b/><w:sz w:val="26"/></w:rPr></w:style>""" +
            """</w:styles>"""

    private const val NUMBERING_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""" +
            """<w:abstractNum w:abstractNumId="1"><w:lvl w:ilvl="0"><w:numFmt w:val="bullet"/><w:lvlText w:val="•"/></w:lvl></w:abstractNum>""" +
            """<w:abstractNum w:abstractNumId="2"><w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="decimal"/><w:lvlText w:val="%1."/></w:lvl></w:abstractNum>""" +
            """<w:num w:numId="1"><w:abstractNumId w:val="1"/></w:num>""" +
            """<w:num w:numId="2"><w:abstractNumId w:val="2"/></w:num>""" +
            """</w:numbering>"""
}
