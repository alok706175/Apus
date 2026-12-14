package com.apusapp.word

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WordEmbeddedFontsUnitTest {

    /**
     * Builds a minimal, structurally valid SFNT (TTF or OTF) byte array with `head` and `name` tables.
     */
    private fun buildMinimalSfnt(
        sfntVersion: Int = 0x00010000,
        familyName: String = "TestFont",
        subfamilyName: String = "Regular"
    ): ByteArray {
        val familyBytes = familyName.toByteArray(Charsets.UTF_16BE)
        val subfamilyBytes = subfamilyName.toByteArray(Charsets.UTF_16BE)

        // Build `name` table: header (6) + 2 records (24) + strings
        val nameStorageOffset = 6 + 2 * 12
        val nameTableSize = nameStorageOffset + familyBytes.size + subfamilyBytes.size
        val nameTable = ByteBuffer.allocate(nameTableSize).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(0) // format
            putShort(2) // count
            putShort(nameStorageOffset.toShort()) // stringOffset
            // Record 1: family (platform 3, encoding 1, lang 0x0409, nameId 1)
            putShort(3); putShort(1); putShort(0x0409); putShort(1)
            putShort(familyBytes.size.toShort()); putShort(0)
            // Record 2: subfamily (nameId 2)
            putShort(3); putShort(1); putShort(0x0409); putShort(2)
            putShort(subfamilyBytes.size.toShort()); putShort(familyBytes.size.toShort())
            put(familyBytes)
            put(subfamilyBytes)
        }.array()

        // Build `head` table (54 bytes, magicNumber 0x5F0F3CF5 at offset 12)
        val headTable = ByteBuffer.allocate(54).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0x00010000) // version
            putInt(0x00010000) // fontRevision
            putInt(0) // checkSumAdjustment
            putInt(0x5F0F3CF5) // magicNumber
        }.array()

        val numTables = 2
        val headerSize = 12 + numTables * 16
        val headOffset = headerSize
        val nameOffset = headOffset + headTable.size
        val totalSize = nameOffset + nameTable.size

        return ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(sfntVersion)
            putShort(numTables.toShort())
            putShort(32)
            putShort(1)
            putShort(0)
            // Table 1: head
            put("head".toByteArray(Charsets.US_ASCII))
            putInt(0)
            putInt(headOffset)
            putInt(headTable.size)
            // Table 2: name
            put("name".toByteArray(Charsets.US_ASCII))
            putInt(0)
            putInt(nameOffset)
            putInt(nameTable.size)
            // Table payloads
            put(headTable)
            put(nameTable)
        }.array()
    }

    @Test
    fun validateFontData_acceptsValidTtfAndOtf() {
        val ttf = buildMinimalSfnt(sfntVersion = 0x00010000)
        val otf = buildMinimalSfnt(sfntVersion = 0x4F54544F) // OTTO

        assertEquals(WordFontFormat.TTF, WordEmbeddedFontLoader.validateFontData(ttf))
        assertEquals(WordFontFormat.OTF, WordEmbeddedFontLoader.validateFontData(otf))
    }

    @Test
    fun validateFontData_rejectsExecutablesAndCorruptPayloads() {
        val mzExe = "MZ\u0090\u0000This is not a font".toByteArray()
        val elfBin = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val shellScript = "#!/bin/sh\necho pwn\n".toByteArray()
        val truncated = byteArrayOf(0x00, 0x01, 0x00, 0x00)

        assertNull(WordEmbeddedFontLoader.validateFontData(mzExe))
        assertNull(WordEmbeddedFontLoader.validateFontData(elfBin))
        assertNull(WordEmbeddedFontLoader.validateFontData(shellScript))
        assertNull(WordEmbeddedFontLoader.validateFontData(truncated))

        // Corrupt head magic number
        val badHead = buildMinimalSfnt()
        val headerEnd = 12 + 2 * 16
        badHead[headerEnd + 12] = 0x00
        assertNull(WordEmbeddedFontLoader.validateFontData(badHead))
    }

    @Test
    fun deobfuscateIfNeeded_reversesGuidBytesAndXorsFirst32Bytes() {
        val original = buildMinimalSfnt(familyName = "ObfuscatedFont")
        val guid = "{11223344-5566-7788-99AA-BBCCDDEEFF00}"
        val reversedKey = WordEmbeddedFontLoader.parseReversedGuidKey(guid)!!

        // Verify reversed byte order: last byte 00 is first, first byte 11 is last
        assertEquals(0x00.toByte(), reversedKey[0])
        assertEquals(0xFF.toByte(), reversedKey[1])
        assertEquals(0x11.toByte(), reversedKey[15])

        val obfuscated = original.copyOf()
        for (i in 0 until minOf(32, obfuscated.size)) {
            obfuscated[i] = (obfuscated[i].toInt() xor reversedKey[i % 16].toInt()).toByte()
        }
        assertFalse(WordEmbeddedFontLoader.hasValidSfntSignature(obfuscated))

        val restored = WordEmbeddedFontLoader.deobfuscateIfNeeded(obfuscated, guid, "word/fonts/font1.odttf")
        assertArrayEquals(original, restored)
        assertEquals(WordFontFormat.TTF, WordEmbeddedFontLoader.validateFontData(restored))
    }

    @Test
    fun extractFontNameAndVariantFromSfnt_readsFamilyAndSubfamily() {
        val boldItalic = buildMinimalSfnt(familyName = "Apus Sans", subfamilyName = "Bold Italic")
        val meta = WordEmbeddedFontLoader.extractFontNameAndVariantFromSfnt(boldItalic)
        assertNotNull(meta)
        assertEquals("Apus Sans", meta!!.first)
        assertEquals(WordFontVariant.BOLD_ITALIC, meta.second)
    }

    @Test
    fun resolveTargetPath_preventsZipSlip() {
        assertEquals("word/fonts/font1.ttf", WordEmbeddedFontLoader.resolveTargetPath("word/", "fonts/font1.ttf"))
        assertEquals("word/fonts/font1.ttf", WordEmbeddedFontLoader.resolveTargetPath("word/", "/word/fonts/font1.ttf"))
        assertNull(WordEmbeddedFontLoader.resolveTargetPath("word/", "../../etc/passwd"))
        assertNull(WordEmbeddedFontLoader.resolveTargetPath("word/", "https://evil.com/font.ttf"))
    }
}
