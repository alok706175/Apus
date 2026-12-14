package com.apusapp.word

import android.graphics.Typeface
import android.text.Spanned
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordEmbeddedFontTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun findSystemFontBytes(vararg preferredNames: String): ByteArray {
        val fontDirs = listOf(File("/system/fonts"), File("/system/product/fonts"))
        for (name in preferredNames) {
            for (dir in fontDirs) {
                val f = File(dir, name)
                if (f.exists() && f.canRead() && f.length() > 100) {
                    return f.readBytes()
                }
            }
        }
        for (dir in fontDirs) {
            val firstTtf = dir.listFiles()?.firstOrNull {
                it.isFile && it.canRead() && (it.extension.equals("ttf", true) || it.extension.equals("otf", true)) && it.length() > 100
            }
            if (firstTtf != null) return firstTtf.readBytes()
        }
        error("No readable system font found in /system/fonts")
    }

    private fun createDocxWithFonts(
        name: String,
        documentXml: String,
        fontTableXml: String?,
        fontRelsXml: String?,
        entries: Map<String, ByteArray>
    ): File {
        val file = File(context.cacheDir, "$name.docx")
        ZipOutputStream(file.outputStream()).use { zos ->
            fun put(path: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
            put("word/document.xml", documentXml.toByteArray(Charsets.UTF_8))
            if (fontTableXml != null) put("word/fontTable.xml", fontTableXml.toByteArray(Charsets.UTF_8))
            if (fontRelsXml != null) put("word/_rels/fontTable.xml.rels", fontRelsXml.toByteArray(Charsets.UTF_8))
            entries.forEach { (k, v) -> put(k, v) }
        }
        return file
    }

    @Test
    fun embeddedTtfFont_loadsOffUiThreadAndAppliesSameTypefaceToLayoutAndRenderer() = runBlocking {
        val fontBytes = findSystemFontBytes("NotoSerif-Regular.ttf", "DroidSerif-Regular.ttf", "Roboto-Regular.ttf")
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r>
                    <w:rPr><w:rFonts w:ascii="ApusEmbeddedDisplay" w:hAnsi="ApusEmbeddedDisplay"/><w:sz w:val="32"/></w:rPr>
                    <w:t>Embedded Font Sample Text</w:t>
                  </w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val fontTableXml = """
            <w:fonts xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                     xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:font w:name="ApusEmbeddedDisplay">
                <w:embedRegular r:id="rIdFont1"/>
              </w:font>
            </w:fonts>
        """.trimIndent()
        val fontRelsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdFont1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/font" Target="fonts/ApusEmbeddedDisplay.ttf"/>
            </Relationships>
        """.trimIndent()

        val file = createDocxWithFonts(
            name = "test_embedded_ttf",
            documentXml = docXml,
            fontTableXml = fontTableXml,
            fontRelsXml = fontRelsXml,
            entries = mapOf("word/fonts/ApusEmbeddedDisplay.ttf" to fontBytes)
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        val registry = model.embeddedFontRegistry
        assertNotNull(registry)
        assertTrue(registry!!.hasFontFamily("ApusEmbeddedDisplay"))

        val expectedTf = registry.resolveTypeface("ApusEmbeddedDisplay", "Sans", Typeface.NORMAL)
        val layout = WordLayoutEngine.layout(model)
        assertSame(registry, layout.fontRegistry)

        val para = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        val spanned = para.staticLayout.text as Spanned
        val spans = spanned.getSpans(0, spanned.length, WordLayoutEngine.CustomTypefaceSpan::class.java)
        assertTrue(spans.isNotEmpty())
        assertSame(expectedTf, spans[0].tf)

        val bmp = WordPageRenderer.renderPage("embedded_ttf", layout, 0, 1.0f)
        assertNotNull(bmp)
        assertTrue(bmp!!.width > 0 && bmp.height > 0)

        val tempDir = registry.tempFontDir
        assertNotNull(tempDir)
        assertTrue(tempDir!!.exists())
        registry.release()
        assertFalse(tempDir.exists())
        assertTrue(registry.isReleased())
    }

    @Test
    fun obfuscatedOdttfFont_deobfuscatesAndLoadsCorrectly() = runBlocking {
        val rawFont = findSystemFontBytes("Roboto-Regular.ttf", "DroidSans.ttf")
        val guid = "{A1B2C3D4-E5F6-0718-293A-4B5C6D7E8F90}"
        val reversedKey = WordEmbeddedFontLoader.parseReversedGuidKey(guid)!!
        val obfuscated = rawFont.copyOf()
        for (i in 0 until minOf(32, obfuscated.size)) {
            obfuscated[i] = (obfuscated[i].toInt() xor reversedKey[i % 16].toInt()).toByte()
        }

        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r><w:rPr><w:rFonts w:ascii="ObfuscatedCustom"/></w:rPr><w:t>Obfuscated text</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val fontTableXml = """
            <w:fonts xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                     xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:font w:name="ObfuscatedCustom">
                <w:embedRegular r:id="rId1" w:fontKey="$guid"/>
              </w:font>
            </w:fonts>
        """.trimIndent()
        val fontRelsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/font" Target="fonts/font1.odttf"/>
            </Relationships>
        """.trimIndent()

        val file = createDocxWithFonts(
            name = "test_obfuscated_odttf",
            documentXml = docXml,
            fontTableXml = fontTableXml,
            fontRelsXml = fontRelsXml,
            entries = mapOf("word/fonts/font1.odttf" to obfuscated)
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        try {
            val registry = model.embeddedFontRegistry
            assertNotNull(registry)
            assertTrue(registry!!.hasFontFamily("ObfuscatedCustom"))
            assertNotNull(registry.getFontFamily("ObfuscatedCustom")?.regular)
        } finally {
            model.embeddedFontRegistry?.release()
        }
    }

    @Test
    fun fontVariants_regularBoldItalicBoldItalic_resolveDistinctTypefaces() = runBlocking {
        val regBytes = findSystemFontBytes("Roboto-Regular.ttf", "DroidSans.ttf")
        val boldBytes = findSystemFontBytes("Roboto-Bold.ttf", "DroidSans-Bold.ttf")
        val italicBytes = findSystemFontBytes("Roboto-Italic.ttf", "NotoSerif-Italic.ttf")
        val biBytes = findSystemFontBytes("Roboto-BoldItalic.ttf", "NotoSerif-BoldItalic.ttf")

        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r><w:rPr><w:rFonts w:ascii="ApusVariants"/></w:rPr><w:t>Reg </w:t></w:r>
                  <w:r><w:rPr><w:rFonts w:ascii="ApusVariants"/><w:b/></w:rPr><w:t>Bold </w:t></w:r>
                  <w:r><w:rPr><w:rFonts w:ascii="ApusVariants"/><w:i/></w:rPr><w:t>Italic </w:t></w:r>
                  <w:r><w:rPr><w:rFonts w:ascii="ApusVariants"/><w:b/><w:i/></w:rPr><w:t>BoldItalic</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val fontTableXml = """
            <w:fonts xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                     xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:font w:name="ApusVariants">
                <w:embedRegular r:id="r1"/>
                <w:embedBold r:id="r2"/>
                <w:embedItalic r:id="r3"/>
                <w:embedBoldItalic r:id="r4"/>
              </w:font>
            </w:fonts>
        """.trimIndent()
        val fontRelsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/font" Target="fonts/v_reg.ttf"/>
              <Relationship Id="r2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/font" Target="fonts/v_bold.ttf"/>
              <Relationship Id="r3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/font" Target="fonts/v_italic.ttf"/>
              <Relationship Id="r4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/font" Target="fonts/v_bi.ttf"/>
            </Relationships>
        """.trimIndent()

        val file = createDocxWithFonts(
            name = "test_variants",
            documentXml = docXml,
            fontTableXml = fontTableXml,
            fontRelsXml = fontRelsXml,
            entries = mapOf(
                "word/fonts/v_reg.ttf" to regBytes,
                "word/fonts/v_bold.ttf" to boldBytes,
                "word/fonts/v_italic.ttf" to italicBytes,
                "word/fonts/v_bi.ttf" to biBytes
            )
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        try {
            val registry = model.embeddedFontRegistry!!
            val family = registry.getFontFamily("ApusVariants")!!
            assertNotNull(family.regular)
            assertNotNull(family.bold)
            assertNotNull(family.italic)
            assertNotNull(family.boldItalic)

            val tfReg = registry.resolveTypeface("ApusVariants", "Sans", Typeface.NORMAL)
            val tfBold = registry.resolveTypeface("ApusVariants", "Sans", Typeface.BOLD)
            val tfItalic = registry.resolveTypeface("ApusVariants", "Sans", Typeface.ITALIC)
            val tfBi = registry.resolveTypeface("ApusVariants", "Sans", Typeface.BOLD_ITALIC)

            assertSame(family.regular, tfReg)
            assertSame(family.bold, tfBold)
            assertSame(family.italic, tfItalic)
            assertSame(family.boldItalic, tfBi)

            val layout = WordLayoutEngine.layout(model)
            val para = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
            val spanned = para.staticLayout.text as Spanned
            val spans = spanned.getSpans(0, spanned.length, WordLayoutEngine.CustomTypefaceSpan::class.java)
            assertEquals(4, spans.size)
            assertSame(tfReg, spans[0].tf)
            assertSame(tfBold, spans[1].tf)
            assertSame(tfItalic, spans[2].tf)
            assertSame(tfBi, spans[3].tf)
        } finally {
            model.embeddedFontRegistry?.release()
        }
    }

    @Test
    fun missingOrUnsupportedFont_fallsBackToSystemFontSafely() = runBlocking {
        val fakeExeBytes = "MZ\u0090\u0000not a real font payload".toByteArray()
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r><w:rPr><w:rFonts w:ascii="CorruptEmbeddedFont"/></w:rPr><w:t>Fallback 1 </w:t></w:r>
                  <w:r><w:rPr><w:rFonts w:ascii="Times New Roman"/></w:rPr><w:t>Fallback Serif</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val fontTableXml = """
            <w:fonts xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                     xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:font w:name="CorruptEmbeddedFont">
                <w:embedRegular r:id="rBad"/>
              </w:font>
            </w:fonts>
        """.trimIndent()
        val fontRelsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rBad" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/font" Target="fonts/bad.ttf"/>
            </Relationships>
        """.trimIndent()

        val file = createDocxWithFonts(
            name = "test_fallback",
            documentXml = docXml,
            fontTableXml = fontTableXml,
            fontRelsXml = fontRelsXml,
            entries = mapOf("word/fonts/bad.ttf" to fakeExeBytes)
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        assertNull(model.embeddedFontRegistry)

        val layout = WordLayoutEngine.layout(model)
        val para = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        val spanned = para.staticLayout.text as Spanned
        val spans = spanned.getSpans(0, spanned.length, WordLayoutEngine.CustomTypefaceSpan::class.java)
        assertEquals(2, spans.size)
        assertEquals(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL), spans[0].tf)
        assertEquals(Typeface.create(Typeface.SERIF, Typeface.NORMAL), spans[1].tf)
    }
}
