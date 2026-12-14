package com.apusapp.word

import android.graphics.Typeface
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

enum class WordFontVariant {
    REGULAR,
    BOLD,
    ITALIC,
    BOLD_ITALIC
}

enum class WordFontFormat(val extension: String) {
    TTF("ttf"),
    OTF("otf")
}

data class EmbeddedFontFamily(
    val fontName: String,
    val regular: Typeface? = null,
    val bold: Typeface? = null,
    val italic: Typeface? = null,
    val boldItalic: Typeface? = null
) {
    fun resolve(style: Int): Typeface? {
        return when (style) {
            Typeface.BOLD -> bold
                ?: regular?.let { Typeface.create(it, Typeface.BOLD) }
                ?: boldItalic
                ?: italic
            Typeface.ITALIC -> italic
                ?: regular?.let { Typeface.create(it, Typeface.ITALIC) }
                ?: boldItalic
                ?: bold
            Typeface.BOLD_ITALIC -> boldItalic
                ?: bold?.let { Typeface.create(it, Typeface.BOLD_ITALIC) }
                ?: italic?.let { Typeface.create(it, Typeface.BOLD_ITALIC) }
                ?: regular?.let { Typeface.create(it, Typeface.BOLD_ITALIC) }
            else -> regular ?: bold ?: italic ?: boldItalic
        }
    }
}

/**
 * Holds extracted, validated, and loaded embedded [Typeface] instances for a single Word document.
 * Call [release] (or [close]) when the document is closed to clean up temporary font files.
 */
class WordEmbeddedFontRegistry(
    families: Map<String, EmbeddedFontFamily>,
    internal val tempFontDir: File?
) : Closeable {

    private val released = AtomicBoolean(false)
    private val familyMap = families.toMutableMap()

    fun isReleased(): Boolean = released.get()

    fun hasEmbeddedFonts(): Boolean = !released.get() && familyMap.isNotEmpty()

    fun getEmbeddedFontNames(): Set<String> =
        if (released.get()) emptySet() else familyMap.values.map { it.fontName }.toSet()

    fun hasFontFamily(fontName: String): Boolean {
        if (released.get() || fontName.isBlank()) return false
        return familyMap.containsKey(normalizeFontKey(fontName))
    }

    fun getFontFamily(fontName: String): EmbeddedFontFamily? {
        if (released.get() || fontName.isBlank()) return null
        return familyMap[normalizeFontKey(fontName)]
    }

    /**
     * Resolves a [Typeface] for the given [fontName], [fontFamily] hint, and Android [style].
     * Uses the embedded font if available and not released; otherwise falls back to system fonts.
     */
    fun resolveTypeface(fontName: String, fontFamily: String, style: Int): Typeface {
        if (!released.get() && fontName.isNotBlank()) {
            val embedded = familyMap[normalizeFontKey(fontName)]?.resolve(style)
            if (embedded != null) return embedded
        }
        return resolveSystemTypeface(fontFamily, fontName, style)
    }

    fun release() {
        if (released.compareAndSet(false, true)) {
            familyMap.clear()
            tempFontDir?.let { dir ->
                runCatching {
                    if (dir.exists()) {
                        dir.deleteRecursively()
                    }
                }
            }
        }
    }

    override fun close() {
        release()
    }

    companion object {
        internal fun normalizeFontKey(name: String): String =
            name.trim().lowercase(Locale.ROOT)

        fun resolveSystemTypeface(family: String, fontName: String, style: Int): Typeface {
            val base = when {
                fontName.contains("Times", ignoreCase = true) ||
                    fontName.contains("Georgia", ignoreCase = true) ||
                    fontName.contains("Cambria", ignoreCase = true) ||
                    fontName.contains("Garamond", ignoreCase = true) ||
                    family.equals("Serif", ignoreCase = true) -> Typeface.SERIF
                fontName.contains("Courier", ignoreCase = true) ||
                    fontName.contains("Consolas", ignoreCase = true) ||
                    family.equals("Mono", ignoreCase = true) -> Typeface.MONOSPACE
                else -> Typeface.SANS_SERIF
            }
            return Typeface.create(base, style)
        }
    }
}

/**
 * Parses OOXML font relationships (`word/fontTable.xml`, `word/_rels/fontTable.xml.rels`),
 * detects embedded fonts inside `word/fonts/`, de-obfuscates `.odttf`/GUID-keyed fonts,
 * validates SFNT binary headers/tables before loading, and builds a [WordEmbeddedFontRegistry].
 */
object WordEmbeddedFontLoader {

    private const val MIN_FONT_BYTES = 12
    private const val MAX_FONT_BYTES = 32 * 1024 * 1024 // 32 MB safety cap
    private const val SFNT_TRUETYPE_1 = 0x00010000
    private const val SFNT_OTTO = 0x4F54544F // "OTTO"
    private const val SFNT_TRUE = 0x74727565 // "true"
    private const val HEAD_MAGIC_NUMBER = 0x5F0F3CF5

    private val BLOCKED_EXTENSIONS = setOf(
        "exe", "dll", "so", "dylib", "sh", "bat", "cmd", "ps1",
        "dex", "jar", "apk", "js", "vbs", "py", "pl", "rb", "msi"
    )

    internal data class FontReference(
        val fontName: String,
        val altName: String? = null,
        val variant: WordFontVariant,
        val zipPath: String,
        val fontKey: String? = null
    )

    fun loadFromZip(zip: ZipFile, cacheDir: File): WordEmbeddedFontRegistry? {
        val fontTableRels = parseFontRelationships(zip, "word/_rels/fontTable.xml.rels")
        val docRels = parseFontRelationships(zip, "word/_rels/document.xml.rels")
        val references = parseFontTable(zip, fontTableRels, docRels).toMutableList()

        val referencedPaths = references.map { it.zipPath.lowercase(Locale.ROOT) }.toMutableSet()

        // Also detect any unreferenced font files inside word/fonts/
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.isDirectory) continue
            val normPath = normalizeZipPath(entry.name) ?: continue
            if (!normPath.startsWith("word/fonts/", ignoreCase = true)) continue
            if (referencedPaths.contains(normPath.lowercase(Locale.ROOT))) continue
            if (isBlockedExtension(normPath)) continue

            referencedPaths.add(normPath.lowercase(Locale.ROOT))
            references.add(
                FontReference(
                    fontName = "",
                    variant = WordFontVariant.REGULAR,
                    zipPath = normPath,
                    fontKey = null
                )
            )
        }

        if (references.isEmpty()) return null

        val sessionDir = File(cacheDir, "word_fonts_${UUID.randomUUID()}")
        if (!sessionDir.exists() && !sessionDir.mkdirs()) {
            return null
        }

        val loadedFamilies = mutableMapOf<String, MutableMap<WordFontVariant, Typeface>>()
        val displayNames = mutableMapOf<String, String>()
        val altNames = mutableMapOf<String, String>()
        var loadedCount = 0

        for ((index, ref) in references.withIndex()) {
            if (isBlockedExtension(ref.zipPath)) continue
            val entry = findZipEntryCaseInsensitive(zip, ref.zipPath) ?: continue
            if (entry.isDirectory) continue
            if (entry.size > MAX_FONT_BYTES) continue

            val rawBytes = runCatching {
                zip.getInputStream(entry).use { input -> readBoundedBytes(input, MAX_FONT_BYTES) }
            }.getOrNull() ?: continue

            val deobfuscated = deobfuscateIfNeeded(rawBytes, ref.fontKey, ref.zipPath)
            val format = validateFontData(deobfuscated) ?: continue

            val resolvedMeta = if (ref.fontName.isBlank()) {
                extractFontNameAndVariantFromSfnt(deobfuscated)
                    ?: (File(ref.zipPath).nameWithoutExtension to WordFontVariant.REGULAR)
            } else {
                ref.fontName to ref.variant
            }

            val familyName = resolvedMeta.first.trim()
            if (familyName.isBlank()) continue
            val variant = resolvedMeta.second

            val tempFile = File(sessionDir, "font_${index}_${variant.name.lowercase(Locale.ROOT)}.${format.extension}")
            val typeface = runCatching {
                tempFile.writeBytes(deobfuscated)
                Typeface.createFromFile(tempFile)
            }.getOrNull()

            if (typeface != null) {
                val key = WordEmbeddedFontRegistry.normalizeFontKey(familyName)
                displayNames.putIfAbsent(key, familyName)
                loadedFamilies.getOrPut(key) { mutableMapOf() }[variant] = typeface
                if (!ref.altName.isNullOrBlank()) {
                    altNames[WordEmbeddedFontRegistry.normalizeFontKey(ref.altName)] = key
                }
                loadedCount++
            } else {
                runCatching { tempFile.delete() }
            }
        }

        if (loadedCount == 0) {
            runCatching { sessionDir.deleteRecursively() }
            return null
        }

        val finalMap = mutableMapOf<String, EmbeddedFontFamily>()
        for ((key, variants) in loadedFamilies) {
            finalMap[key] = EmbeddedFontFamily(
                fontName = displayNames[key] ?: key,
                regular = variants[WordFontVariant.REGULAR],
                bold = variants[WordFontVariant.BOLD],
                italic = variants[WordFontVariant.ITALIC],
                boldItalic = variants[WordFontVariant.BOLD_ITALIC]
            )
        }
        for ((altKey, primaryKey) in altNames) {
            if (!finalMap.containsKey(altKey)) {
                finalMap[primaryKey]?.let { finalMap[altKey] = it }
            }
        }

        return WordEmbeddedFontRegistry(finalMap, sessionDir)
    }

    internal fun parseFontRelationships(zip: ZipFile, relsPath: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val entry = zip.getEntry(relsPath) ?: return map
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.localNameCompat() == "Relationship") {
                        val id = parser.getAttributeValue(null, "Id")
                        val target = parser.getAttributeValue(null, "Target")
                        if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                            resolveTargetPath("word/", target)?.let { resolved ->
                                map[id] = resolved
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return map
    }

    internal fun parseFontTable(
        zip: ZipFile,
        fontTableRels: Map<String, String>,
        docRels: Map<String, String>
    ): List<FontReference> {
        val entry = zip.getEntry("word/fontTable.xml") ?: return emptyList()
        val result = mutableListOf<FontReference>()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = newXmlParser(input)
                var currentFontName = ""
                var currentAltName: String? = null
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.localNameCompat()) {
                                "font" -> {
                                    currentFontName = parser.attr("name")?.trim().orEmpty()
                                    currentAltName = null
                                }
                                "altName" -> {
                                    if (currentFontName.isNotEmpty()) {
                                        currentAltName = parser.attr("val")?.trim()
                                    }
                                }
                                "embedRegular", "embedBold", "embedItalic", "embedBoldItalic" -> {
                                    if (currentFontName.isNotEmpty()) {
                                        val rId = parser.attr("id")
                                        val fontKey = parser.attr("fontKey")
                                        val targetPath = if (!rId.isNullOrBlank()) {
                                            fontTableRels[rId] ?: docRels[rId]
                                        } else null
                                        if (!targetPath.isNullOrBlank()) {
                                            val variant = when (parser.localNameCompat()) {
                                                "embedBold" -> WordFontVariant.BOLD
                                                "embedItalic" -> WordFontVariant.ITALIC
                                                "embedBoldItalic" -> WordFontVariant.BOLD_ITALIC
                                                else -> WordFontVariant.REGULAR
                                            }
                                            result.add(
                                                FontReference(
                                                    fontName = currentFontName,
                                                    altName = currentAltName,
                                                    variant = variant,
                                                    zipPath = targetPath,
                                                    fontKey = fontKey
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (parser.localNameCompat() == "font") {
                                currentFontName = ""
                                currentAltName = null
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return result
    }

    /**
     * De-obfuscates OOXML embedded fonts (ECMA-376 Part 2, Section 17.8.1).
     * Parses the 16-byte GUID, reverses the byte array, and XORs the first 32 bytes.
     * If the input already has a valid SFNT signature, it is returned unchanged.
     */
    internal fun deobfuscateIfNeeded(
        bytes: ByteArray,
        fontKey: String?,
        entryName: String
    ): ByteArray {
        if (bytes.size < MIN_FONT_BYTES) return bytes
        if (hasValidSfntSignature(bytes)) return bytes

        val guidCandidate = fontKey?.takeIf { it.isNotBlank() }
            ?: run {
                val baseName = entryName.substringAfterLast('/').substringBeforeLast('.')
                val ext = entryName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext == "odttf" || ext == "obf") baseName else null
            }
            ?: return bytes

        val keyBytes = parseReversedGuidKey(guidCandidate) ?: return bytes
        val out = bytes.copyOf()
        val limit = minOf(32, out.size)
        for (i in 0 until limit) {
            out[i] = (out[i].toInt() xor keyBytes[i % 16].toInt()).toByte()
        }
        return out
    }

    internal fun parseReversedGuidKey(guid: String): ByteArray? {
        val hex = guid.replace("{", "")
            .replace("}", "")
            .replace("-", "")
            .trim()
        if (hex.length != 32) return null
        val raw = ByteArray(16)
        for (i in 0 until 16) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: return null
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return null
            raw[i] = ((hi shl 4) or lo).toByte()
        }
        return raw.reversedArray()
    }

    internal fun hasValidSfntSignature(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val version = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.BIG_ENDIAN).int
        return version == SFNT_TRUETYPE_1 || version == SFNT_OTTO || version == SFNT_TRUE
    }

    /**
     * Validates SFNT structure (magic bytes, table count, table bounds, required tables,
     * and `head` magic number) before allowing the data to be passed to Android's font loader.
     */
    internal fun validateFontData(bytes: ByteArray): WordFontFormat? {
        if (bytes.size < MIN_FONT_BYTES || bytes.size > MAX_FONT_BYTES) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val sfntVersion = buf.int
        val format = when (sfntVersion) {
            SFNT_TRUETYPE_1, SFNT_TRUE -> WordFontFormat.TTF
            SFNT_OTTO -> WordFontFormat.OTF
            else -> return null
        }

        val numTables = buf.short.toInt() and 0xFFFF
        if (numTables !in 1..256) return null

        val headerEnd = 12L + numTables.toLong() * 16L
        if (headerEnd > bytes.size.toLong()) return null

        var hasHead = false
        var hasNameOrCmap = false
        var headOffset = -1
        var headLength = 0

        for (i in 0 until numTables) {
            val recordPos = 12 + i * 16
            val tagBytes = bytes.copyOfRange(recordPos, recordPos + 4)
            val tag = String(tagBytes, Charsets.US_ASCII)
            val tableOffset = buf.getInt(recordPos + 8).toLong() and 0xFFFFFFFFL
            val tableLength = buf.getInt(recordPos + 12).toLong() and 0xFFFFFFFFL

            if (tableOffset < headerEnd || tableOffset + tableLength > bytes.size.toLong()) {
                return null
            }

            if (tag == "head") {
                hasHead = true
                headOffset = tableOffset.toInt()
                headLength = tableLength.toInt()
            } else if (tag == "name" || tag == "cmap" || tag == "hhea") {
                hasNameOrCmap = true
            }
        }

        if (!hasHead || !hasNameOrCmap) return null
        if (headLength < 16 || headOffset + 16 > bytes.size) return null

        val headMagic = buf.getInt(headOffset + 12)
        if (headMagic != HEAD_MAGIC_NUMBER) return null

        return format
    }

    /**
     * Reads Font Family (nameID 1) and Subfamily (nameID 2) from a validated SFNT `name` table.
     */
    internal fun extractFontNameAndVariantFromSfnt(bytes: ByteArray): Pair<String, WordFontVariant>? {
        if (bytes.size < 12) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val numTables = buf.getShort(4).toInt() and 0xFFFF
        if (12 + numTables * 16 > bytes.size) return null

        var nameOffset = -1
        var nameLength = 0
        for (i in 0 until numTables) {
            val rec = 12 + i * 16
            val tag = String(bytes, rec, 4, Charsets.US_ASCII)
            if (tag == "name") {
                nameOffset = buf.getInt(rec + 8)
                nameLength = buf.getInt(rec + 12)
                break
            }
        }
        if (nameOffset < 0 || nameLength < 6 || nameOffset.toLong() + nameLength > bytes.size.toLong()) {
            return null
        }

        val count = buf.getShort(nameOffset + 2).toInt() and 0xFFFF
        val stringOffset = buf.getShort(nameOffset + 4).toInt() and 0xFFFF
        val storageStart = nameOffset + stringOffset
        if (nameOffset + 6 + count * 12 > bytes.size || storageStart > bytes.size) return null

        var family: String? = null
        var subfamily: String? = null

        for (i in 0 until count) {
            val rec = nameOffset + 6 + i * 12
            val platformId = buf.getShort(rec).toInt() and 0xFFFF
            val nameId = buf.getShort(rec + 6).toInt() and 0xFFFF
            val length = buf.getShort(rec + 8).toInt() and 0xFFFF
            val offset = buf.getShort(rec + 10).toInt() and 0xFFFF
            if (nameId != 1 && nameId != 2) continue

            val strStart = storageStart + offset
            if (strStart < storageStart || strStart + length > bytes.size) continue

            val decoded = when (platformId) {
                3, 0 -> String(bytes, strStart, length, Charsets.UTF_16BE).trim()
                1 -> String(bytes, strStart, length, Charsets.ISO_8859_1).trim()
                else -> null
            }?.takeIf { it.isNotBlank() } ?: continue

            if (nameId == 1 && (family == null || platformId == 3)) {
                family = decoded
            } else if (nameId == 2 && (subfamily == null || platformId == 3)) {
                subfamily = decoded
            }
        }

        val resolvedFamily = family ?: return null
        val sub = subfamily?.lowercase(Locale.ROOT).orEmpty()
        val variant = when {
            (sub.contains("bold") && (sub.contains("italic") || sub.contains("oblique"))) -> WordFontVariant.BOLD_ITALIC
            sub.contains("bold") -> WordFontVariant.BOLD
            sub.contains("italic") || sub.contains("oblique") -> WordFontVariant.ITALIC
            else -> WordFontVariant.REGULAR
        }
        return resolvedFamily to variant
    }

    internal fun resolveTargetPath(baseDir: String, target: String): String? {
        val clean = target.replace('\\', '/').trim()
        if (clean.isEmpty() || clean.contains('\u0000')) return null
        if (clean.startsWith("http://", ignoreCase = true) ||
            clean.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val combined = if (clean.startsWith("/")) {
            clean.removePrefix("/")
        } else if (clean.startsWith("word/", ignoreCase = true)) {
            clean
        } else {
            "$baseDir$clean"
        }
        return normalizeZipPath(combined)
    }

    private fun normalizeZipPath(raw: String): String? {
        val parts = raw.replace('\\', '/').split('/')
        val stack = ArrayDeque<String>()
        for (part in parts) {
            when {
                part.isEmpty() || part == "." -> continue
                part == ".." -> {
                    if (stack.isEmpty()) return null // Zip Slip attempt
                    stack.removeLast()
                }
                else -> stack.addLast(part)
            }
        }
        return if (stack.isEmpty()) null else stack.joinToString("/")
    }

    private fun isBlockedExtension(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in BLOCKED_EXTENSIONS
    }

    private fun findZipEntryCaseInsensitive(zip: ZipFile, path: String): java.util.zip.ZipEntry? {
        zip.getEntry(path)?.let { return it }
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (e.name.equals(path, ignoreCase = true)) return e
        }
        return null
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val buffer = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            total += n
            if (total > maxBytes) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun newXmlParser(input: InputStream): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newPullParser().apply {
            setInput(input, "UTF-8")
        }
    }

    private fun XmlPullParser.localNameCompat(): String =
        name?.substringAfter(':') ?: ""

    private fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) {
            val attrName = getAttributeName(i).substringAfter(':')
            if (attrName == localName) return getAttributeValue(i)
        }
        return null
    }
}
