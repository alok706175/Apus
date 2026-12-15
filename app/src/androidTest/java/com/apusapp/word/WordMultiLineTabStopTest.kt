package com.apusapp.word

import android.text.Spanned
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordMultiLineTabStopTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun longTextBeforeTab_resolvesTabRelativeToWrappedLineOrigin() {
        val longPrefix = "This is a deliberately long introductory sentence that wraps across the full width of the first line before reaching the tab"
        val para = WordBlock.Paragraph(
            runs = listOf(WordTextRun("$longPrefix\t42.50")),
            tabStops = listOf(
                WordTabStop(positionPt = 420f, alignment = WordTabAlignment.RIGHT, leader = WordTabLeader.DOT)
            )
        )
        val model = WordDocumentModel(title = "LongBeforeTab", blocks = listOf(para))
        val layout = WordLayoutEngine.layout(model)
        val laidOutP = layout.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        val sl = laidOutP.staticLayout
        assertTrue("Expected wrapped paragraph, got ${sl.lineCount} line(s)", sl.lineCount >= 2)

        val text = sl.text.toString()
        val tabIdx = text.indexOf('\t')
        assertTrue(tabIdx > 0)
        val tabLine = sl.getLineForOffset(tabIdx)
        assertTrue("Expected tab on wrapped continuation line, was line $tabLine", tabLine >= 1)

        val spanned = sl.text as Spanned
        val span = spanned.getSpans(tabIdx, tabIdx + 1, WordLayoutEngine.WordTabReplacementSpan::class.java).first()
        val spanWidth = span.getSize(sl.paint, text, tabIdx, tabIdx + 1, null)
        assertTrue("Tab on continuation line should advance toward 420pt, got $spanWidth", spanWidth > 80)

        runBlocking {
            assertNotNull(WordPageRenderer.renderPage("tabLongBefore", layout, 0, 1.5f))
        }
    }

    @Test
    fun longTextAfterTab_wrapsCleanlyAndCalculatesFullHeight() {
        val longAfter = "Very long multi-line description following the custom left tab stop so that StaticLayout wraps onto multiple lines cleanly."
        val para = WordBlock.Paragraph(
            runs = listOf(WordTextRun("Label\t$longAfter")),
            tabStops = listOf(
                WordTabStop(positionPt = 140f, alignment = WordTabAlignment.LEFT, leader = WordTabLeader.HYPHEN)
            )
        )
        val model = WordDocumentModel(title = "LongAfterTab", blocks = listOf(para))
        val layout = WordLayoutEngine.layout(model)
        val laidOutP = layout.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        val sl = laidOutP.staticLayout
        assertTrue(sl.lineCount >= 2)
        assertTrue(laidOutP.heightPt >= sl.height.toFloat())

        val spanned = sl.text as Spanned
        val spans = spanned.getSpans(0, spanned.length, WordLayoutEngine.WordTabReplacementSpan::class.java)
        assertEquals(1, spans.size)
        assertTrue(spans[0].getSize(sl.paint, sl.text, 0, 1, null) > 50)

        runBlocking {
            assertNotNull(WordPageRenderer.renderPage("tabLongAfter", layout, 0, 1.5f))
        }
    }

    @Test
    fun multipleTabsMixedFormattingCenterRightDecimalAndLeaders_renderAccurately() {
        val para = WordBlock.Paragraph(
            runs = listOf(
                WordTextRun("Section Alpha with enough words to wrap onto a second line before the centered title\t", isBold = true, fontSizeSp = 13f),
                WordTextRun("CenterTitle", isItalic = true, fontSizeSp = 15f),
                WordTextRun("\t123.45\tDone", fontSizeSp = 11f)
            ),
            tabStops = listOf(
                WordTabStop(positionPt = 220f, alignment = WordTabAlignment.CENTER, leader = WordTabLeader.DOT),
                WordTabStop(positionPt = 340f, alignment = WordTabAlignment.DECIMAL, leader = WordTabLeader.HYPHEN),
                WordTabStop(positionPt = 460f, alignment = WordTabAlignment.RIGHT, leader = WordTabLeader.UNDERSCORE)
            )
        )
        val model = WordDocumentModel(title = "MultiTabMixed", blocks = listOf(para))
        val layout = WordLayoutEngine.layout(model)
        val laidOutP = layout.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().first()
        val sl = laidOutP.staticLayout
        assertTrue(sl.lineCount >= 2)

        val spanned = sl.text as Spanned
        val spans = spanned.getSpans(0, spanned.length, WordLayoutEngine.WordTabReplacementSpan::class.java)
        assertEquals(3, spans.size)
        assertTrue(spans.all { it.getSize(sl.paint, sl.text, 0, 1, null) >= 4 })

        runBlocking {
            assertNotNull(WordPageRenderer.renderPage("tabMultiMixed", layout, 0, 1.5f))
        }
    }

    @Test
    fun pageBoundarySplit_andLegacyDocDefaultTabs_preserveSpansWithoutClipping() {
        // Fill Page 1 near bottom, then add a tall paragraph with tabs that splits across Page 1 -> Page 2
        val filler = List(34) { idx ->
            WordBlock.Paragraph(runs = listOf(WordTextRun("Filler line $idx to push the tabbed paragraph to the page boundary.")))
        }
        val tallTabbed = WordBlock.Paragraph(
            runs = listOf(
                WordTextRun(
                    "First part of tall tabbed paragraph\tRightHeader\n" +
                        "Line 2 of tall paragraph\t99.95\n" +
                        "Line 3 of tall paragraph\t100.00\n" +
                        "Line 4 of tall paragraph\t101.25\n" +
                        "Line 5 of tall paragraph\t102.50\n" +
                        "Line 6 of tall paragraph\t103.75"
                )
            ),
            tabStops = listOf(
                WordTabStop(positionPt = 420f, alignment = WordTabAlignment.RIGHT, leader = WordTabLeader.DOT)
            )
        )
        val legacyDefaultTab = WordBlock.Paragraph(
            runs = listOf(WordTextRun("ColA\tColB\tColC"))
        )

        val model = WordDocumentModel(
            title = "SplitTabs",
            isLegacyDoc = true,
            blocks = filler + listOf(tallTabbed, legacyDefaultTab)
        )
        val layout = WordLayoutEngine.layout(model)
        assertTrue("Expected at least 2 pages for boundary split, got ${layout.pages.size}", layout.pages.size >= 2)

        val allTabSpans = layout.pages.flatMap { page ->
            page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>().flatMap { p ->
                val sp = p.staticLayout.text as? Spanned
                if (sp == null) emptyList()
                else sp.getSpans(0, sp.length, WordLayoutEngine.WordTabReplacementSpan::class.java).toList()
            }
        }
        assertTrue("Expected tab spans preserved across split & default tabs, found ${allTabSpans.size}", allTabSpans.size >= 8)

        runBlocking {
            layout.pages.indices.forEach { idx ->
                assertNotNull(WordPageRenderer.renderPage("tabSplit", layout, idx, 1.2f))
            }
        }
    }

    @Test
    fun docxSingleLineAndWrappedTabs_roundTripThroughDocxParserAndLayout() {
        val docFile = File(context.cacheDir, "step10_tabs_${System.currentTimeMillis()}.docx")
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main">
              <w:body>
                <w:p>
                  <w:pPr><w:tabs><w:tab w:val="right" w:pos="7200" w:leader="dot"/></w:tabs></w:pPr>
                  <w:r><w:t>SingleLine</w:t><w:tab/><w:t>10.00</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:tabs><w:tab w:val="right" w:pos="7200" w:leader="dot"/></w:tabs></w:pPr>
                  <w:r><w:t>A very long chapter title with plenty of descriptive words so that it definitely wraps onto a second line before its page number</w:t><w:tab/><w:t>25</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>""".trimIndent()
        ZipOutputStream(FileOutputStream(docFile)).use { zos ->
            fun put(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                </Types>""".trimIndent()
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""".trimIndent()
            )
            put("word/document.xml", xml)
        }
        try {
            val model = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val layout = WordLayoutEngine.layout(model)
            val paras = layout.pages.first().elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
            assertEquals(2, paras.size)
            assertEquals(1, paras[0].staticLayout.lineCount)
            assertTrue(paras[1].staticLayout.lineCount >= 2)
        } finally {
            docFile.delete()
        }
    }
}
