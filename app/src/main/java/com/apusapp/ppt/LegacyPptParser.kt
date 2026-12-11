package com.apusapp.ppt

import org.apache.poi.poifs.filesystem.DocumentEntry
import org.apache.poi.poifs.filesystem.DocumentInputStream
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Pure Android-safe legacy PowerPoint (.ppt, OLE2 binary) parser using POIFSFileSystem
 * and raw binary PowerPoint record headers — zero `org.apache.poi.hslf.*` or `java.awt.*` usage.
 */
object LegacyPptParser {

    private const val RT_DOCUMENT = 1000
    private const val RT_SLIDE = 1006
    private const val RT_SLIDE_PERSIST_ATOM = 1011
    private const val RT_SLIDE_LIST_WITH_TEXT = 4080
    private const val RT_TEXT_CHARS_ATOM = 4000
    private const val RT_TEXT_BYTES_ATOM = 4008

    fun parse(file: File): Result<PptPresentationModel> = runCatching {
        FileInputStream(file).use { fis ->
            POIFSFileSystem(fis).use { fs ->
                val root = fs.root
                if (root.hasEntry("EncryptedSummary")) {
                    throw SecurityException("This .ppt presentation is password-protected and cannot be opened.")
                }

                if (!root.hasEntry("PowerPoint Document")) {
                    throw IllegalArgumentException("Invalid .ppt file: missing PowerPoint Document stream.")
                }

                val docEntry = root.getEntry("PowerPoint Document") as DocumentEntry
                val docBytes = DocumentInputStream(docEntry).use { it.readBytes() }

                val slideTextGroups = mutableListOf<List<String>>()
                val listWithTextGroups = mutableListOf<MutableList<String>>()
                var currentListGroup: MutableList<String>? = null

                fun walkRecords(start: Int, end: Int, insideSlide: Boolean, currentSlideTexts: MutableList<String>?, insideSlideList: Boolean) {
                    var offset = start
                    while (offset + 8 <= end) {
                        val verInst = readUInt16LE(docBytes, offset)
                        val recType = readUInt16LE(docBytes, offset + 2)
                        val recLen = readUInt32LE(docBytes, offset + 4).toInt()
                        val bodyStart = offset + 8
                        val bodyEnd = (bodyStart + recLen).coerceAtMost(end)
                        if (recLen < 0 || bodyStart > end) break

                        val isContainer = (verInst and 0x0F) == 0x0F
                        if (isContainer) {
                            when (recType) {
                                RT_SLIDE -> {
                                    val texts = mutableListOf<String>()
                                    walkRecords(bodyStart, bodyEnd, insideSlide = true, currentSlideTexts = texts, insideSlideList = false)
                                    slideTextGroups.add(texts)
                                }
                                RT_SLIDE_LIST_WITH_TEXT -> {
                                    walkRecords(bodyStart, bodyEnd, insideSlide = false, currentSlideTexts = null, insideSlideList = true)
                                }
                                else -> {
                                    walkRecords(bodyStart, bodyEnd, insideSlide = insideSlide, currentSlideTexts = currentSlideTexts, insideSlideList = insideSlideList)
                                }
                            }
                        } else {
                            if (insideSlideList && recType == RT_SLIDE_PERSIST_ATOM) {
                                currentListGroup = mutableListOf()
                                listWithTextGroups.add(currentListGroup!!)
                            } else if (recType == RT_TEXT_CHARS_ATOM || recType == RT_TEXT_BYTES_ATOM) {
                                val raw = if (recType == RT_TEXT_CHARS_ATOM) {
                                    String(docBytes, bodyStart, (bodyEnd - bodyStart).coerceAtLeast(0), Charsets.UTF_16LE)
                                } else {
                                    String(docBytes, bodyStart, (bodyEnd - bodyStart).coerceAtLeast(0), Charset.forName("windows-1252"))
                                }
                                val lines = raw.replace("\r", "\n")
                                    .split('\n')
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }

                                if (lines.isNotEmpty()) {
                                    if (insideSlide && currentSlideTexts != null) {
                                        currentSlideTexts.addAll(lines)
                                    } else if (insideSlideList) {
                                        val grp = currentListGroup ?: mutableListOf<String>().also {
                                            currentListGroup = it
                                            listWithTextGroups.add(it)
                                        }
                                        grp.addAll(lines)
                                    }
                                }
                            }
                        }

                        if (bodyEnd <= offset) break
                        offset = bodyEnd
                    }
                }

                walkRecords(0, docBytes.size, insideSlide = false, currentSlideTexts = null, insideSlideList = false)

                val effectiveSlideTexts: List<List<String>> = when {
                    slideTextGroups.any { it.isNotEmpty() } -> slideTextGroups
                    listWithTextGroups.any { it.isNotEmpty() } -> listWithTextGroups
                    slideTextGroups.isNotEmpty() -> slideTextGroups
                    else -> emptyList()
                }

                val slides = effectiveSlideTexts.mapIndexed { idx, texts ->
                    buildSlideModel(idx, texts)
                }.toMutableList()

                // Extract embedded PNG/JPEG pictures from Pictures stream if available
                val pics = if (root.hasEntry("Pictures")) {
                    runCatching {
                        val picEntry = root.getEntry("Pictures") as DocumentEntry
                        val picBytes = DocumentInputStream(picEntry).use { it.readBytes() }
                        extractImagesFromPicturesStream(picBytes)
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }

                if (slides.isEmpty() && pics.isNotEmpty()) {
                    pics.forEachIndexed { idx, (bytes, ext) ->
                        slides.add(
                            PptSlideModel(
                                index = idx,
                                elements = listOf(
                                    PptSlideElement.ImageElement(
                                        normLeft = 0.05f,
                                        normTop = 0.05f,
                                        normRight = 0.95f,
                                        normBottom = 0.95f,
                                        imageBytes = bytes,
                                        extension = ext
                                    )
                                )
                            )
                        )
                    }
                } else if (pics.isNotEmpty() && slides.isNotEmpty()) {
                    var picCursor = 0
                    slides.forEachIndexed { sIdx, sl ->
                        if (sl.elements.isEmpty() && picCursor < pics.size) {
                            val (bytes, ext) = pics[picCursor++]
                            slides[sIdx] = sl.copy(
                                elements = listOf(
                                    PptSlideElement.ImageElement(
                                        normLeft = 0.08f,
                                        normTop = 0.08f,
                                        normRight = 0.92f,
                                        normBottom = 0.92f,
                                        imageBytes = bytes,
                                        extension = ext
                                    )
                                )
                            )
                        }
                    }
                }

                PptPresentationModel(
                    title = file.nameWithoutExtension,
                    slides = slides.ifEmpty { listOf(PptSlideModel(index = 0)) },
                    slideWidthPt = 720f,
                    slideHeightPt = 540f,
                    format = "PPT",
                    isReadOnlyLegacy = true,
                    sourceFile = file
                )
            }
        }
    }

    private fun buildSlideModel(idx: Int, texts: List<String>): PptSlideModel {
        val elements = mutableListOf<PptSlideElement>()
        if (texts.isNotEmpty()) {
            val titleText = texts.first()
            elements.add(
                PptSlideElement.TextBox(
                    normLeft = 0.07f,
                    normTop = 0.08f,
                    normRight = 0.93f,
                    normBottom = 0.24f,
                    paragraphs = listOf(
                        PptParagraph(
                            runs = listOf(PptTextRun(text = titleText, isBold = true, fontSizeSp = 22f))
                        )
                    )
                )
            )
            if (texts.size > 1) {
                val bodyParas = texts.drop(1).map { line ->
                    PptParagraph(
                        runs = listOf(PptTextRun(text = line, fontSizeSp = 15f)),
                        isBullet = true
                    )
                }
                elements.add(
                    PptSlideElement.TextBox(
                        normLeft = 0.07f,
                        normTop = 0.26f,
                        normRight = 0.93f,
                        normBottom = 0.90f,
                        paragraphs = bodyParas
                    )
                )
            }
        }
        return PptSlideModel(index = idx, elements = elements)
    }

    /**
     * Walks OfficeArt Blip records in the `.ppt` `Pictures` stream to extract PNG/JPEG images.
     */
    private fun extractImagesFromPicturesStream(data: ByteArray): List<Pair<ByteArray, String>> {
        val out = mutableListOf<Pair<ByteArray, String>>()
        var offset = 0
        while (offset + 8 <= data.size) {
            val verInst = readUInt16LE(data, offset)
            val recType = readUInt16LE(data, offset + 2)
            val recLen = readUInt32LE(data, offset + 4).toInt()
            val bodyStart = offset + 8
            val bodyEnd = (bodyStart + recLen).coerceAtMost(data.size)
            if (recLen <= 0 || bodyStart > data.size) break

            // OfficeArt BLIP record types: 0xF01A..0xF029 (JPEG=0xF01D, PNG=0xF01E)
            if (recType == 0xF01D || recType == 0xF01E) {
                val inst = verInst ushr 4
                // 17-byte UID + 1-byte tag (or 33 bytes if 2 UIDs)
                val headerSkip = if (inst == 0x46B || inst == 0x6E1) 33 else 17
                val imgStart = bodyStart + headerSkip
                if (imgStart < bodyEnd) {
                    val imgBytes = data.copyOfRange(imgStart, bodyEnd)
                    val ext = if (recType == 0xF01E) "png" else "jpg"
                    out.add(imgBytes to ext)
                }
            }
            offset = bodyEnd
        }
        return out
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
        return ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
    }

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Long {
        return ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
    }
}
