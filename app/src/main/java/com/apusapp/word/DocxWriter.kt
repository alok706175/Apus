package com.apusapp.word

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * Generates valid OOXML (.docx) files from a [WordDocumentModel].
 * When [WordDocumentModel.sourceFile] and [WordDocumentModel.docxSnapshot] are present,
 * performs lossless round-trip saving by preserving all original package parts, relationships,
 * charts, SmartArt, OMML equations, embedded fonts, styles, and untouched XML elements.
 */
object DocxWriter {

    private const val NS_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val NS_XML = "http://www.w3.org/XML/1998/namespace"

    private data class AddedMediaItem(
        val relId: String,
        val fileName: String,
        val bytes: ByteArray,
        val ext: String
    )

    suspend fun writeDocx(model: WordDocumentModel, outputFile: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                outputFile.parentFile?.mkdirs()

                val sourceFile = model.sourceFile
                val snapshot = model.docxSnapshot
                if (!model.isLegacyDoc && sourceFile != null && sourceFile.exists() && snapshot != null) {
                    writeRoundTripDocx(model, sourceFile, snapshot, outputFile)
                    return@runCatching outputFile
                }

                writeNewDocx(model, outputFile)
                outputFile
            }
        }

    private fun writeRoundTripDocx(
        model: WordDocumentModel,
        sourceFile: File,
        snapshot: DocxSourceSnapshot,
        outputFile: File
    ) {
        val origins = snapshot.blockOrigins
        val hasNewBlocks = model.blocks.any { !origins.containsKey(it.id) }
        val hasDeletedOriginals = origins.keys.any { origId -> model.blocks.none { it.id == origId } }
        val modifiedParagraphs = model.blocks.filterIsInstance<WordBlock.Paragraph>().filter { p ->
            val orig = origins[p.id]?.originalParagraph
            orig != null && orig != p
        }

        // Fast path: no structural or text/style edits -> copy the entire DOCX package byte-for-byte
        if (!hasNewBlocks && !hasDeletedOriginals && modifiedParagraphs.isEmpty()) {
            copyZipVerbatim(sourceFile, outputFile)
            return
        }

        val addedMedia = mutableListOf<AddedMediaItem>()
        val updatedDocXmlBytes = buildUpdatedDocumentXml(model, snapshot, modifiedParagraphs, addedMedia)

        ZipFile(sourceFile).use { srcZip ->
            ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
                val entries = srcZip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    zos.putNextEntry(ZipEntry(name))
                    when {
                        name.equals("word/document.xml", ignoreCase = true) -> {
                            zos.write(updatedDocXmlBytes)
                        }
                        name.equals("word/_rels/document.xml.rels", ignoreCase = true) && addedMedia.isNotEmpty() -> {
                            val origRels = srcZip.getInputStream(entry).use { it.readBytes() }
                            zos.write(appendImageRels(origRels, addedMedia))
                        }
                        name.equals("[Content_Types].xml", ignoreCase = true) && addedMedia.isNotEmpty() -> {
                            val origTypes = srcZip.getInputStream(entry).use { it.readBytes() }
                            zos.write(ensureImageContentTypes(origTypes, addedMedia))
                        }
                        else -> {
                            srcZip.getInputStream(entry).use { inp -> inp.copyTo(zos) }
                        }
                    }
                    zos.closeEntry()
                }
                addedMedia.forEach { m ->
                    zos.putNextEntry(ZipEntry("word/media/${m.fileName}"))
                    zos.write(m.bytes)
                    zos.closeEntry()
                }
            }
        }
    }

    private fun copyZipVerbatim(sourceFile: File, outputFile: File) {
        ZipFile(sourceFile).use { srcZip ->
            ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
                val entries = srcZip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    zos.putNextEntry(ZipEntry(entry.name))
                    srcZip.getInputStream(entry).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
    }

    private fun buildUpdatedDocumentXml(
        model: WordDocumentModel,
        snapshot: DocxSourceSnapshot,
        modifiedParagraphs: List<WordBlock.Paragraph>,
        outAddedMedia: MutableList<AddedMediaItem>
    ): ByteArray {
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val dom = dbf.newDocumentBuilder().parse(ByteArrayInputStream(snapshot.documentXmlBytes))
        val body = findFirstElementByLocalName(dom.documentElement, "body")
            ?: return snapshot.documentXmlBytes

        val originalBodyChildren = mutableListOf<Element>()
        var child = body.firstChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) {
                originalBodyChildren.add(child as Element)
            }
            child = child.nextSibling
        }

        val origins = snapshot.blockOrigins
        val survivingBodyIndices = model.blocks.mapNotNull { origins[it.id]?.bodyChildIndex }.toSet()

        // 1. Update modified paragraphs in place (preserving non-text elements like drawings, OMML, sectPr)
        for (modPara in modifiedParagraphs) {
            val origin = origins[modPara.id] ?: continue
            val pElem = originalBodyChildren.getOrNull(origin.bodyChildIndex) ?: continue
            if (pElem.localNameCompat() == "p") {
                updateParagraphElementInDom(dom, pElem, modPara, origin.originalParagraph)
            }
        }

        // 2. Remove deleted plain-text paragraphs (keep any element containing drawings, math, or sectPr)
        val allOriginBodyIndices = origins.values.map { it.bodyChildIndex }.toSet()
        for (idx in allOriginBodyIndices) {
            if (idx !in survivingBodyIndices) {
                val elem = originalBodyChildren.getOrNull(idx) ?: continue
                if (elem.localNameCompat() == "p" && !containsProtectedDrawingOrMathOrSectPr(elem)) {
                    body.removeChild(elem)
                }
            }
        }

        // 3. Insert newly added blocks at their relative position (or before trailing <w:sectPr>)
        val sectPrNode = originalBodyChildren.lastOrNull { it.localNameCompat() == "sectPr" }
        var newImgIdx = 1
        val ts = System.currentTimeMillis() % 100000
        model.blocks.forEachIndexed { bIdx, block ->
            if (!origins.containsKey(block.id)) {
                val anchorNode = findNextSurvivingElement(model.blocks, bIdx + 1, origins, originalBodyChildren)
                    ?: sectPrNode
                val newElem = buildDomElementForNewBlock(dom, block, ts, newImgIdx, outAddedMedia) { newImgIdx++ }
                if (newElem != null) {
                    if (anchorNode != null && anchorNode.parentNode === body) {
                        body.insertBefore(newElem, anchorNode)
                    } else {
                        body.appendChild(newElem)
                    }
                }
            }
        }

        val tf = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no")
        }
        val out = ByteArrayOutputStream()
        tf.transform(DOMSource(dom), StreamResult(out))
        return out.toByteArray()
    }

    private fun findNextSurvivingElement(
        blocks: List<WordBlock>,
        startIdx: Int,
        origins: Map<Long, DocxBlockOrigin>,
        originalBodyChildren: List<Element>
    ): Element? {
        for (i in startIdx until blocks.size) {
            val origin = origins[blocks[i].id] ?: continue
            val elem = originalBodyChildren.getOrNull(origin.bodyChildIndex)
            if (elem != null && elem.parentNode != null) return elem
        }
        return null
    }

    private fun containsProtectedDrawingOrMathOrSectPr(elem: Element): Boolean {
        val stack = ArrayDeque<Element>()
        stack.addLast(elem)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            val name = cur.localNameCompat()
            if (name == "drawing" || name == "object" || name == "pict" ||
                name == "oMath" || name == "oMathPara" || name == "sectPr"
            ) {
                return true
            }
            var n = cur.firstChild
            while (n != null) {
                if (n.nodeType == Node.ELEMENT_NODE) stack.addLast(n as Element)
                n = n.nextSibling
            }
        }
        return false
    }

    private fun updateParagraphElementInDom(
        dom: Document,
        pElem: Element,
        updated: WordBlock.Paragraph,
        original: WordBlock.Paragraph?
    ) {
        val wPrefix = resolveWPrefix(pElem)

        // Update <w:jc> in <w:pPr> only if alignment changed
        if (original == null || updated.alignment != original.alignment) {
            val pPr = findFirstElementByLocalName(pElem, "pPr")
                ?: dom.createElementNS(NS_W, "${wPrefix}pPr").also { pElem.insertBefore(it, pElem.firstChild) }
            val jc = findFirstElementByLocalName(pPr, "jc")
                ?: dom.createElementNS(NS_W, "${wPrefix}jc").also { pPr.appendChild(it) }
            val jcVal = when (updated.alignment) {
                WordAlignment.CENTER -> "center"
                WordAlignment.RIGHT -> "right"
                WordAlignment.JUSTIFY -> "both"
                WordAlignment.LEFT -> "left"
            }
            jc.setAttributeNS(NS_W, "${wPrefix}val", jcVal)
        }

        // Collect & detach replaceable run/hyperlink/math nodes while keeping pPr, bookmarks, drawings, and sectPr
        val preservedHyperlinks = mutableListOf<Triple<String?, String?, Element>>()
        val preservedMaths = ArrayDeque<Element>()
        val toDetach = mutableListOf<Element>()
        var c = pElem.firstChild
        while (c != null) {
            if (c.nodeType == Node.ELEMENT_NODE) {
                val el = c as Element
                val ln = el.localNameCompat()
                when {
                    ln == "r" && !containsProtectedRunContent(el) -> toDetach.add(el)
                    ln == "hyperlink" -> {
                        preservedHyperlinks.add(Triple(el.attrLocal("id"), el.attrLocal("anchor"), el))
                        toDetach.add(el)
                    }
                    ln == "oMath" || ln == "oMathPara" -> {
                        preservedMaths.addLast(el)
                        toDetach.add(el)
                    }
                }
            }
            c = c.nextSibling
        }
        toDetach.forEach { pElem.removeChild(it) }

        val sectPrAnchor = findFirstElementByLocalName(pElem, "sectPr")
        fun insertInPara(node: Node) {
            if (sectPrAnchor != null) pElem.insertBefore(node, sectPrAnchor)
            else pElem.appendChild(node)
        }

        val usedHyperlinks = mutableSetOf<Element>()
        var idx = 0
        while (idx < updated.runs.size) {
            val run = updated.runs[idx]
            if (run.inlineMath != null) {
                preservedMaths.removeFirstOrNull()?.let { insertInPara(it) }
                idx++
                continue
            }
            if (run.isHyperlink && (run.hyperlinkRelId != null || run.hyperlinkUrl != null || run.hyperlinkAnchor != null)) {
                val groupRelId = run.hyperlinkRelId
                val groupUrl = run.hyperlinkUrl
                val groupAnchor = run.hyperlinkAnchor
                val groupRuns = mutableListOf<WordTextRun>()
                while (idx < updated.runs.size) {
                    val cur = updated.runs[idx]
                    if (cur.inlineMath == null && cur.isHyperlink &&
                        cur.hyperlinkRelId == groupRelId && cur.hyperlinkUrl == groupUrl && cur.hyperlinkAnchor == groupAnchor
                    ) {
                        if (cur.text.isNotEmpty()) groupRuns.add(cur)
                        idx++
                    } else break
                }
                if (groupRuns.isNotEmpty()) {
                    val existingLink = preservedHyperlinks.firstOrNull { (rId, anch, el) ->
                        el !in usedHyperlinks && (
                            (groupRelId != null && rId == groupRelId) ||
                                (groupAnchor != null && anch == groupAnchor) ||
                                (groupRelId == null && groupAnchor == null)
                            )
                    }?.third
                    val linkElem = if (existingLink != null) {
                        usedHyperlinks.add(existingLink)
                        val oldRuns = mutableListOf<Node>()
                        var lc = existingLink.firstChild
                        while (lc != null) {
                            if (lc.nodeType == Node.ELEMENT_NODE && (lc as Element).localNameCompat() == "r" &&
                                !containsProtectedRunContent(lc)
                            ) {
                                oldRuns.add(lc)
                            }
                            lc = lc.nextSibling
                        }
                        oldRuns.forEach { existingLink.removeChild(it) }
                        existingLink
                    } else {
                        dom.createElementNS(NS_W, "${wPrefix}hyperlink").apply {
                            if (!groupRelId.isNullOrBlank()) {
                                setAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "r:id", groupRelId)
                            }
                            if (!groupAnchor.isNullOrBlank()) {
                                setAttributeNS(NS_W, "${wPrefix}anchor", groupAnchor)
                            }
                        }
                    }
                    groupRuns.forEach { lr -> linkElem.appendChild(createRunElement(dom, wPrefix, lr)) }
                    insertInPara(linkElem)
                }
                continue
            }
            if (run.text.isNotEmpty()) {
                insertInPara(createRunElement(dom, wPrefix, run))
            }
            idx++
        }

        while (preservedMaths.isNotEmpty()) {
            insertInPara(preservedMaths.removeFirst())
        }
    }

    private fun Element.attrLocal(localName: String): String? {
        for (i in 0 until attributes.length) {
            val attr = attributes.item(i)
            val name = attr.localName ?: attr.nodeName.substringAfter(':')
            if (name == localName) return attr.nodeValue
        }
        return null
    }

    private fun containsProtectedRunContent(rElem: Element): Boolean {
        var c = rElem.firstChild
        while (c != null) {
            if (c.nodeType == Node.ELEMENT_NODE) {
                val ln = (c as Element).localNameCompat()
                if (ln == "drawing" || ln == "object" || ln == "pict" || ln == "br" || ln == "fldChar" || ln == "instrText") {
                    return true
                }
            }
            c = c.nextSibling
        }
        return false
    }

    private fun createRunElement(dom: Document, wPrefix: String, run: WordTextRun): Element {
        val rElem = dom.createElementNS(NS_W, "${wPrefix}r")
        val rPr = dom.createElementNS(NS_W, "${wPrefix}rPr")
        if (run.isBold) rPr.appendChild(dom.createElementNS(NS_W, "${wPrefix}b"))
        if (run.isItalic) rPr.appendChild(dom.createElementNS(NS_W, "${wPrefix}i"))
        if (run.isUnderline) {
            dom.createElementNS(NS_W, "${wPrefix}u").apply {
                setAttributeNS(NS_W, "${wPrefix}val", "single")
                rPr.appendChild(this)
            }
        }
        if (run.isStrikethrough) rPr.appendChild(dom.createElementNS(NS_W, "${wPrefix}strike"))
        val halfPts = (run.fontSizeSp * 2f).toInt().coerceIn(12, 144)
        dom.createElementNS(NS_W, "${wPrefix}sz").apply {
            setAttributeNS(NS_W, "${wPrefix}val", halfPts.toString())
            rPr.appendChild(this)
        }
        val hexColor = String.format("%06X", (run.colorArgb and 0xFFFFFFL).toInt())
        dom.createElementNS(NS_W, "${wPrefix}color").apply {
            setAttributeNS(NS_W, "${wPrefix}val", hexColor)
            rPr.appendChild(this)
        }
        rElem.appendChild(rPr)

        val tElem = dom.createElementNS(NS_W, "${wPrefix}t")
        tElem.setAttributeNS(NS_XML, "xml:space", "preserve")
        tElem.textContent = run.text
        rElem.appendChild(tElem)
        return rElem
    }

    private fun buildDomElementForNewBlock(
        dom: Document,
        block: WordBlock,
        ts: Long,
        imgIdx: Int,
        outAddedMedia: MutableList<AddedMediaItem>,
        onImgUsed: () -> Unit
    ): Element? {
        val sb = StringBuilder()
        when (block) {
            is WordBlock.Paragraph -> appendParagraphXml(sb, block)
            is WordBlock.Table -> {
                val tblImages = mutableListOf<WordBlock.Image>()
                collectImagesFromBlocks(listOf(block), tblImages)
                val tblRelMap = mutableMapOf<Long, String>()
                var localIdx = imgIdx
                tblImages.forEach { img ->
                    val ext = img.extension.lowercase().let { if (it == "jpg" || it == "jpeg" || it == "png") it else "png" }
                    val existing = outAddedMedia.firstOrNull { it.ext == ext && it.bytes.contentEquals(img.imageBytes) }
                    if (existing != null) {
                        tblRelMap[img.id] = existing.relId
                    } else {
                        val relId = "rIdApus${ts}_$localIdx"
                        val fileName = "apus_img_${ts}_$localIdx.$ext"
                        outAddedMedia.add(AddedMediaItem(relId, fileName, img.imageBytes, ext))
                        tblRelMap[img.id] = relId
                        localIdx++
                        onImgUsed()
                    }
                }
                appendTableXml(sb, block, tblRelMap, intArrayOf((ts % 10000).toInt() + imgIdx))
            }
            is WordBlock.PageBreak -> sb.append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
            is WordBlock.Image -> {
                val ext = block.extension.lowercase().let { if (it == "jpg" || it == "jpeg" || it == "png") it else "png" }
                val relId = "rIdApus${ts}_$imgIdx"
                val fileName = "apus_img_${ts}_$imgIdx.$ext"
                outAddedMedia.add(AddedMediaItem(relId, fileName, block.imageBytes, ext))
                onImgUsed()
                appendImageXml(sb, block, relId, (ts % 10000).toInt() + imgIdx)
            }
            else -> return null
        }
        val wrapped = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """ +
            """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" """ +
            """xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """ +
            """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """ +
            """xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">$sb</w:document>"""
        val fragDom = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(ByteArrayInputStream(wrapped.toByteArray(Charsets.UTF_8)))
        val child = fragDom.documentElement.firstChild ?: return null
        return dom.importNode(child, true) as? Element
    }

    private fun appendImageRels(origRelsBytes: ByteArray, addedMedia: List<AddedMediaItem>): ByteArray {
        val xml = String(origRelsBytes, Charsets.UTF_8)
        val closing = "</Relationships>"
        val idx = xml.lastIndexOf(closing)
        if (idx < 0) return origRelsBytes
        val insertions = buildString {
            addedMedia.forEach { m ->
                append("""<Relationship Id="${m.relId}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/${m.fileName}"/>""")
            }
        }
        return (xml.substring(0, idx) + insertions + xml.substring(idx)).toByteArray(Charsets.UTF_8)
    }

    private fun ensureImageContentTypes(origTypesBytes: ByteArray, addedMedia: List<AddedMediaItem>): ByteArray {
        var xml = String(origTypesBytes, Charsets.UTF_8)
        val closing = "</Types>"
        val idx = xml.lastIndexOf(closing)
        if (idx < 0) return origTypesBytes
        val insertions = buildString {
            addedMedia.map { it.ext }.distinct().forEach { ext ->
                if (!xml.contains("Extension=\"$ext\"", ignoreCase = true)) {
                    val mime = if (ext == "png") "image/png" else "image/jpeg"
                    append("""<Default Extension="$ext" ContentType="$mime"/>""")
                }
            }
        }
        if (insertions.isEmpty()) return origTypesBytes
        return (xml.substring(0, idx) + insertions + xml.substring(idx)).toByteArray(Charsets.UTF_8)
    }

    private fun findFirstElementByLocalName(root: Element, localName: String): Element? {
        var c = root.firstChild
        while (c != null) {
            if (c.nodeType == Node.ELEMENT_NODE) {
                val el = c as Element
                if (el.localNameCompat() == localName) return el
            }
            c = c.nextSibling
        }
        return null
    }

    private fun resolveWPrefix(elem: Element): String =
        elem.prefix?.takeIf { it.isNotEmpty() }?.let { "$it:" } ?: "w:"

    private fun Element.localNameCompat(): String =
        localName ?: tagName.substringAfter(':')

    private fun writeNewDocx(model: WordDocumentModel, outputFile: File) {

                data class MediaItem(val relId: String, val fileName: String, val bytes: ByteArray, val ext: String)
                val mediaItems = mutableListOf<MediaItem>()
                val imageRelMap = mutableMapOf<Long, String>()
                val allImages = mutableListOf<WordBlock.Image>()
                collectImagesFromBlocks(model.blocks, allImages)
                var imgCounter = 1

                allImages.forEach { img ->
                    val ext = img.extension.lowercase().let {
                        if (it == "jpg" || it == "jpeg" || it == "png") it else "png"
                    }
                    val existing = mediaItems.firstOrNull { it.ext == ext && it.bytes.contentEquals(img.imageBytes) }
                    if (existing != null) {
                        imageRelMap[img.id] = existing.relId
                    } else {
                        val relId = "rIdImg$imgCounter"
                        mediaItems.add(
                            MediaItem(
                                relId = relId,
                                fileName = "image$imgCounter.$ext",
                                bytes = img.imageBytes,
                                ext = ext
                            )
                        )
                        imageRelMap[img.id] = relId
                        imgCounter++
                    }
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
                    zos.write(buildStylesXml(model.tableStyles).toByteArray(Charsets.UTF_8))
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
                    zos.write(buildDocumentXml(model, imageRelMap, hasHeader, hasFooter, model.tableStyles).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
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

    private fun collectImagesFromBlocks(blocks: List<WordBlock>, out: MutableList<WordBlock.Image>) {
        blocks.forEach { blk ->
            when (blk) {
                is WordBlock.Image -> out.add(blk)
                is WordBlock.Table -> {
                    blk.rows.forEach { row ->
                        row.cells.forEach { cell ->
                            if (cell.contentBlocks.isNotEmpty()) {
                                collectImagesFromBlocks(cell.contentBlocks, out)
                            }
                            if (cell.nestedTables.isNotEmpty()) {
                                collectImagesFromBlocks(cell.nestedTables, out)
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    private fun buildDocumentXml(
        model: WordDocumentModel,
        imageRelMap: Map<Long, String>,
        hasHeader: Boolean,
        hasFooter: Boolean,
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """)
        sb.append("""xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" """)
        sb.append("""xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """)
        sb.append("""xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """)
        sb.append("""xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">""")
        sb.append("""<w:body>""")

        val docPrCounter = intArrayOf(1)

        model.blocks.forEach { block ->
            when (block) {
                is WordBlock.Paragraph -> appendParagraphXml(sb, block)
                is WordBlock.Table -> appendTableXml(sb, block, imageRelMap, docPrCounter, tableStyles)
                is WordBlock.Image -> {
                    val relId = imageRelMap[block.id]
                    if (relId != null) {
                        appendImageXml(sb, block, relId, docPrCounter[0]++)
                    }
                }
                is WordBlock.PageBreak -> {
                    sb.append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
                is WordBlock.SectionBreak -> {
                    sb.append("""<w:p><w:pPr><w:sectPr/></w:pPr></w:p>""")
                }
                is WordBlock.Chart -> {
                    val label = if (block.chartData.title.isNotBlank()) "[Chart: ${block.chartData.title}]" else "[Chart]"
                    appendParagraphXml(sb, WordBlock.Paragraph(runs = listOf(WordTextRun(text = label))))
                }
                is WordBlock.MathBlock -> {
                    appendParagraphXml(sb, WordBlock.Paragraph(runs = listOf(WordTextRun(text = block.omml.toPlainText()))))
                }
                is WordBlock.SmartArt -> {
                    val txt = block.smartArtData.nodes.joinToString(" | ") { it.text }.ifBlank { "SmartArt Diagram" }
                    appendParagraphXml(sb, WordBlock.Paragraph(runs = listOf(WordTextRun(text = "[$txt]"))))
                }
                is WordBlock.TextBox -> {
                    block.paragraphs.forEach { appendParagraphXml(sb, it) }
                }
                is WordBlock.Fallback -> {
                    appendParagraphXml(sb, WordBlock.Paragraph(runs = listOf(WordTextRun(text = "[${block.title}]"))))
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

    private fun appendTableXml(
        sb: StringBuilder,
        table: WordBlock.Table,
        imageRelMap: Map<Long, String> = emptyMap(),
        docPrCounter: IntArray = intArrayOf(1),
        tableStyles: Map<String, WordTableStyle> = emptyMap()
    ) {
        sb.append("<w:tbl>")
        val hasKnownStyle = !table.tableStyleId.isNullOrBlank() && tableStyles.containsKey(table.tableStyleId)
        if (hasKnownStyle) {
            sb.append("<w:tblPr>")
            sb.append("""<w:tblStyle w:val="${escapeXml(table.tableStyleId!!)}"/>""")
            sb.append("""<w:tblW w:w="5000" w:type="pct"/>""")
            table.tableLook?.let { look ->
                sb.append(
                    """<w:tblLook w:firstRow="${if (look.firstRow) 1 else 0}" """ +
                        """w:lastRow="${if (look.lastRow) 1 else 0}" """ +
                        """w:firstColumn="${if (look.firstColumn) 1 else 0}" """ +
                        """w:lastColumn="${if (look.lastColumn) 1 else 0}" """ +
                        """w:noHBand="${if (look.noHBand) 1 else 0}" """ +
                        """w:noVBand="${if (look.noVBand) 1 else 0}"/>"""
                )
            }
            val directOuter = table.directOuterBorders
            val hasDirectBorders = directOuter != null || table.directInsideHBorder != null || table.directInsideVBorder != null
            if (hasDirectBorders) {
                sb.append("<w:tblBorders>")
                directOuter?.top?.let { appendCellBorderEdgeXml(sb, "top", it) }
                directOuter?.left?.let { appendCellBorderEdgeXml(sb, "left", it) }
                directOuter?.bottom?.let { appendCellBorderEdgeXml(sb, "bottom", it) }
                directOuter?.right?.let { appendCellBorderEdgeXml(sb, "right", it) }
                table.directInsideHBorder?.let { appendCellBorderEdgeXml(sb, "insideH", it) }
                table.directInsideVBorder?.let { appendCellBorderEdgeXml(sb, "insideV", it) }
                sb.append("</w:tblBorders>")
            }
            sb.append("</w:tblPr>")
        } else {
            val defaultOuter = if (table.hasBorders) {
                WordCellBorder(
                    colorArgb = table.borderColorArgb ?: 0xFFCBD5E1L,
                    widthPt = table.borderWidthPt ?: 0.5f,
                    style = table.borderStyle
                )
            } else {
                WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
            }
            val topBorder = table.outerBorders?.top ?: defaultOuter
            val leftBorder = table.outerBorders?.left ?: defaultOuter
            val bottomBorder = table.outerBorders?.bottom ?: defaultOuter
            val rightBorder = table.outerBorders?.right ?: defaultOuter
            val insideH = table.insideHBorder ?: if (table.hasBorders) {
                WordCellBorder(
                    colorArgb = table.borderColorArgb ?: 0xFFE2E8F0L,
                    widthPt = table.borderWidthPt ?: 0.5f,
                    style = table.borderStyle
                )
            } else {
                WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
            }
            val insideV = table.insideVBorder ?: if (table.hasBorders) {
                WordCellBorder(
                    colorArgb = table.borderColorArgb ?: 0xFFE2E8F0L,
                    widthPt = table.borderWidthPt ?: 0.5f,
                    style = table.borderStyle
                )
            } else {
                WordCellBorder(0x00000000L, 0f, WordBorderStyle.NONE)
            }
            sb.append("""<w:tblPr><w:tblW w:w="5000" w:type="pct"/><w:tblBorders>""")
            appendCellBorderEdgeXml(sb, "top", topBorder)
            appendCellBorderEdgeXml(sb, "left", leftBorder)
            appendCellBorderEdgeXml(sb, "bottom", bottomBorder)
            appendCellBorderEdgeXml(sb, "right", rightBorder)
            appendCellBorderEdgeXml(sb, "insideH", insideH)
            appendCellBorderEdgeXml(sb, "insideV", insideV)
            sb.append("""</w:tblBorders></w:tblPr>""")
        }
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
                val resolvedBorders = if (hasKnownStyle) {
                    cell.directBorders?.takeIf { it.top != null || it.bottom != null || it.left != null || it.right != null }
                } else {
                    resolveCellBordersForExport(cell, table)
                }
                val resolvedShading = if (hasKnownStyle) {
                    cell.directBackgroundColorArgb ?: if (cell.conditionalBackgroundColorArgb == null) cell.backgroundColorArgb else null
                } else {
                    cell.backgroundColorArgb ?: cell.directBackgroundColorArgb ?: cell.conditionalBackgroundColorArgb
                }
                val hasCustomMargins = cell.paddingTopPt != null || cell.paddingBottomPt != null ||
                    cell.paddingLeftPt != null || cell.paddingRightPt != null
                val hasTcPr = resolvedShading != null || cell.widthPt != null ||
                    cell.gridSpan > 1 || cell.verticalMerge != null ||
                    cell.verticalAlignment != WordVerticalAlignment.TOP ||
                    resolvedBorders != null || hasCustomMargins
                if (hasTcPr) {
                    sb.append("<w:tcPr>")
                    if (cell.widthPt != null) {
                        val cwTwips = (cell.widthPt * 20f).toInt().coerceAtLeast(360)
                        sb.append("""<w:tcW w:w="$cwTwips" w:type="dxa"/>""")
                    }
                    if (cell.gridSpan > 1) {
                        sb.append("""<w:gridSpan w:val="${cell.gridSpan}"/>""")
                    }
                    if (cell.verticalMerge != null) {
                        if (cell.verticalMerge == "restart") {
                            sb.append("""<w:vMerge w:val="restart"/>""")
                        } else {
                            sb.append("""<w:vMerge/>""")
                        }
                    }
                    if (resolvedBorders != null) {
                        appendCellBordersXml(sb, resolvedBorders)
                    }
                    if (resolvedShading != null) {
                        val bgHex = String.format(Locale.US, "%06X", resolvedShading and 0xFFFFFFL)
                        sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="$bgHex"/>""")
                    }
                    if (hasCustomMargins) {
                        appendCellMarginsXml(sb, cell)
                    }
                    if (cell.verticalAlignment != WordVerticalAlignment.TOP) {
                        val vAlign = when (cell.verticalAlignment) {
                            WordVerticalAlignment.CENTER -> "center"
                            WordVerticalAlignment.BOTTOM -> "bottom"
                            else -> "top"
                        }
                        sb.append("""<w:vAlign w:val="$vAlign"/>""")
                    }
                    sb.append("</w:tcPr>")
                }
                val effectiveBlocks: List<WordBlock> = cell.contentBlocks.ifEmpty { cell.paragraphs }
                if (effectiveBlocks.isEmpty() && cell.nestedTables.isEmpty()) {
                    sb.append("<w:p/>")
                } else {
                    effectiveBlocks.forEach { blk ->
                        when (blk) {
                            is WordBlock.Paragraph -> appendParagraphXml(sb, blk)
                            is WordBlock.Image -> {
                                val relId = imageRelMap[blk.id]
                                if (relId != null) {
                                    appendImageXml(sb, blk, relId, docPrCounter[0]++)
                                } else {
                                    sb.append("<w:p/>")
                                }
                            }
                            is WordBlock.Fallback -> {
                                appendParagraphXml(sb, WordBlock.Paragraph(runs = listOf(WordTextRun(text = "[${blk.title}]"))))
                            }
                            else -> Unit
                        }
                    }
                    if (cell.nestedTables.isNotEmpty()) {
                        cell.nestedTables.forEach { nested ->
                            appendTableXml(sb, nested, imageRelMap, docPrCounter, tableStyles)
                        }
                        sb.append("<w:p/>")
                    }
                }
                sb.append("</w:tc>")
            }
            sb.append("</w:tr>")
        }
        sb.append("</w:tbl>")
    }

    private fun resolveCellBordersForExport(cell: TableCell, table: WordBlock.Table): WordCellBorders? {
        val explicit = cell.borders
        if (explicit != null && (explicit.top != null || explicit.bottom != null || explicit.left != null || explicit.right != null)) {
            return explicit
        }
        if (cell.borderColorArgb != null || cell.borderWidthPt != null) {
            val edge = WordCellBorder(
                colorArgb = cell.borderColorArgb ?: table.borderColorArgb ?: 0xFFD1D5DBL,
                widthPt = cell.borderWidthPt ?: table.borderWidthPt ?: 0.75f,
                style = table.borderStyle
            )
            return WordCellBorders(top = edge, bottom = edge, left = edge, right = edge)
        }
        return null
    }

    private fun appendCellBordersXml(sb: StringBuilder, borders: WordCellBorders) {
        sb.append("<w:tcBorders>")
        borders.top?.let { appendCellBorderEdgeXml(sb, "top", it) }
        borders.left?.let { appendCellBorderEdgeXml(sb, "left", it) }
        borders.bottom?.let { appendCellBorderEdgeXml(sb, "bottom", it) }
        borders.right?.let { appendCellBorderEdgeXml(sb, "right", it) }
        sb.append("</w:tcBorders>")
    }

    private fun appendCellBorderEdgeXml(sb: StringBuilder, edgeName: String, border: WordCellBorder) {
        val valAttr = when (border.style) {
            WordBorderStyle.SINGLE -> "single"
            WordBorderStyle.DOUBLE -> "double"
            WordBorderStyle.DASHED -> "dashed"
            WordBorderStyle.DOTTED -> "dotted"
            WordBorderStyle.NONE -> "none"
        }
        if (border.style == WordBorderStyle.NONE) {
            sb.append("""<w:$edgeName w:val="none" w:sz="0" w:space="0" w:color="auto"/>""")
        } else {
            val szEighths = kotlin.math.round(border.widthPt * 8f).toInt().coerceIn(2, 96)
            val colorHex = String.format(Locale.US, "%06X", border.colorArgb and 0xFFFFFFL)
            sb.append("""<w:$edgeName w:val="$valAttr" w:sz="$szEighths" w:space="0" w:color="$colorHex"/>""")
        }
    }

    private fun appendCellMarginsXml(sb: StringBuilder, cell: TableCell) {
        sb.append("<w:tcMar>")
        cell.paddingTopPt?.let { pt ->
            val twips = kotlin.math.round(pt * 20f).toInt().coerceAtLeast(0)
            sb.append("""<w:top w:w="$twips" w:type="dxa"/>""")
        }
        cell.paddingLeftPt?.let { pt ->
            val twips = kotlin.math.round(pt * 20f).toInt().coerceAtLeast(0)
            sb.append("""<w:start w:w="$twips" w:type="dxa"/>""")
        }
        cell.paddingBottomPt?.let { pt ->
            val twips = kotlin.math.round(pt * 20f).toInt().coerceAtLeast(0)
            sb.append("""<w:bottom w:w="$twips" w:type="dxa"/>""")
        }
        cell.paddingRightPt?.let { pt ->
            val twips = kotlin.math.round(pt * 20f).toInt().coerceAtLeast(0)
            sb.append("""<w:end w:w="$twips" w:type="dxa"/>""")
        }
        sb.append("</w:tcMar>")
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

    private fun buildStylesXml(tableStyles: Map<String, WordTableStyle>): String {
        if (tableStyles.isEmpty()) return STYLES_XML
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""")
        sb.append("""<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>""")
        sb.append("""<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:rPr><w:b/><w:sz w:val="40"/></w:rPr></w:style>""")
        sb.append("""<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:rPr><w:b/><w:sz w:val="34"/></w:rPr></w:style>""")
        sb.append("""<w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:rPr><w:b/><w:sz w:val="30"/></w:rPr></w:style>""")
        sb.append("""<w:style w:type="paragraph" w:styleId="Heading4"><w:name w:val="heading 4"/><w:rPr><w:b/><w:sz w:val="26"/></w:rPr></w:style>""")

        tableStyles.values.forEach { style ->
            sb.append("""<w:style w:type="table" w:styleId="${escapeXml(style.styleId)}">""")
            sb.append("""<w:name w:val="${escapeXml(style.name ?: style.styleId)}"/>""")
            val baseId = style.basedOnId
            if (!baseId.isNullOrBlank() && baseId != style.styleId && tableStyles.containsKey(baseId)) {
                sb.append("""<w:basedOn w:val="${escapeXml(baseId)}"/>""")
            }
            val hasBaseBorders = style.outerBorders != null || style.insideHBorder != null || style.insideVBorder != null
            val hasBaseTblPr = (style.rowBandSize != null && style.rowBandSize > 0) ||
                (style.colBandSize != null && style.colBandSize > 0) || hasBaseBorders
            if (hasBaseTblPr) {
                sb.append("<w:tblPr>")
                style.rowBandSize?.takeIf { it > 0 }?.let { sb.append("""<w:tblStyleRowBandSize w:val="$it"/>""") }
                style.colBandSize?.takeIf { it > 0 }?.let { sb.append("""<w:tblStyleColBandSize w:val="$it"/>""") }
                if (hasBaseBorders) {
                    sb.append("<w:tblBorders>")
                    style.outerBorders?.top?.let { appendCellBorderEdgeXml(sb, "top", it) }
                    style.outerBorders?.left?.let { appendCellBorderEdgeXml(sb, "left", it) }
                    style.outerBorders?.bottom?.let { appendCellBorderEdgeXml(sb, "bottom", it) }
                    style.outerBorders?.right?.let { appendCellBorderEdgeXml(sb, "right", it) }
                    style.insideHBorder?.let { appendCellBorderEdgeXml(sb, "insideH", it) }
                    style.insideVBorder?.let { appendCellBorderEdgeXml(sb, "insideV", it) }
                    sb.append("</w:tblBorders>")
                }
                sb.append("</w:tblPr>")
            }

            val conditionals = listOf(
                "firstRow" to style.firstRow,
                "lastRow" to style.lastRow,
                "firstCol" to style.firstCol,
                "lastCol" to style.lastCol,
                "band1Horz" to style.band1Horz,
                "band2Horz" to style.band2Horz,
                "band1Vert" to style.band1Vert,
                "band2Vert" to style.band2Vert,
                "nwCell" to style.nwCell,
                "neCell" to style.neCell,
                "swCell" to style.swCell,
                "seCell" to style.seCell
            )
            conditionals.forEach { (condType, cond) ->
                if (cond != null) {
                    sb.append("""<w:tblStylePr w:type="$condType">""")
                    cond.tableBorders?.let { tb ->
                        val hasAnyEdge = tb.top != null || tb.bottom != null || tb.left != null ||
                            tb.right != null || tb.insideH != null || tb.insideV != null
                        if (hasAnyEdge) {
                            sb.append("<w:tblPr><w:tblBorders>")
                            tb.top?.let { appendCellBorderEdgeXml(sb, "top", it) }
                            tb.left?.let { appendCellBorderEdgeXml(sb, "left", it) }
                            tb.bottom?.let { appendCellBorderEdgeXml(sb, "bottom", it) }
                            tb.right?.let { appendCellBorderEdgeXml(sb, "right", it) }
                            tb.insideH?.let { appendCellBorderEdgeXml(sb, "insideH", it) }
                            tb.insideV?.let { appendCellBorderEdgeXml(sb, "insideV", it) }
                            sb.append("</w:tblBorders></w:tblPr>")
                        }
                    }
                    val hasTcBorders = cond.borders != null && (
                        cond.borders.top != null || cond.borders.bottom != null ||
                            cond.borders.left != null || cond.borders.right != null
                        )
                    if (hasTcBorders || cond.shadingArgb != null) {
                        sb.append("<w:tcPr>")
                        if (hasTcBorders && cond.borders != null) {
                            appendCellBordersXml(sb, cond.borders)
                        }
                        if (cond.shadingArgb != null) {
                            val hex = String.format(Locale.US, "%06X", cond.shadingArgb and 0xFFFFFFL)
                            sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="$hex"/>""")
                        }
                        sb.append("</w:tcPr>")
                    }
                    sb.append("</w:tblStylePr>")
                }
            }
            sb.append("</w:style>")
        }
        sb.append("</w:styles>")
        return sb.toString()
    }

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
