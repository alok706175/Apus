package com.apusapp.word

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.ui.screens.WordViewerScreen
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordTextSelectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createSelectionTestDocx(file: File) {
        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main">
              <w:body>
                <w:p>
                  <w:hyperlink w:anchor="sec2">
                    <w:r><w:t>Go to Section Two</w:t></w:r>
                  </w:hyperlink>
                </w:p>
                <w:p>
                  <w:r><w:t>Hello </w:t></w:r>
                  <w:r><w:rPr><w:b/><w:sz w:val="32"/><w:color w:val="1D4ED8"/></w:rPr><w:t>Selectable </w:t></w:r>
                  <w:r><w:rPr><w:i/></w:rPr><w:t>World across multiple words in a mixed paragraph.</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:t>Second paragraph content for multi-paragraph copy verification.</w:t></w:r>
                </w:p>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p>
                  <w:bookmarkStart w:id="1" w:name="sec2"/>
                  <w:r><w:t>Section Two Target</w:t></w:r>
                  <w:bookmarkEnd w:id="1"/>
                </w:p>
              </w:body>
            </w:document>""".trimIndent()

        ZipOutputStream(FileOutputStream(file)).use { zos ->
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
            put("word/document.xml", documentXml)
        }
    }

    @Test
    fun hitTestAndOverlay_matchStaticLayoutBoundsAcrossMixedFormattingAndZoom() {
        val docFile = File(context.cacheDir, "sel_layout_${System.currentTimeMillis()}.docx")
        createSelectionTestDocx(docFile)
        try {
            val model = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val layout = WordLayoutEngine.layout(model)
            val page0 = layout.pages[0]
            val blocks = WordTextSelectionHelper.extractSelectableBlocks(0, page0)
            assertTrue(blocks.size >= 3)

            // Block 1 has mixed formatting: "Hello Selectable World ..."
            val mixedBlock = blocks[1]
            val text = mixedBlock.layout.text.toString()
            val wordIdx = text.indexOf("Selectable")
            assertTrue(wordIdx >= 0)

            val line = mixedBlock.layout.getLineForOffset(wordIdx)
            val centerXPt = mixedBlock.originXPt +
                (mixedBlock.layout.getPrimaryHorizontal(wordIdx) +
                    mixedBlock.layout.getPrimaryHorizontal(wordIdx + "Selectable".length)) / 2f
            val centerYPt = mixedBlock.originYPt +
                (mixedBlock.layout.getLineTop(line) + mixedBlock.layout.getLineBottom(line)) / 2f

            val wordSel = WordTextSelectionHelper.selectWordAt(0, page0, centerXPt, centerYPt)
            assertNotNull(wordSel)
            val extracted = WordTextSelectionHelper.extractSelectedText(layout.pages, wordSel!!)
            assertEquals("Selectable", extracted)

            val overlay = WordTextSelectionHelper.computePageOverlay(0, page0, wordSel)
            assertTrue(overlay.highlightRects.isNotEmpty())
            assertNotNull(overlay.startHandle)
            assertNotNull(overlay.endHandle)

            // Verify zoom coordinate conversion round-trips to the exact same character position
            val zoom200PxScale = 2.0f * 2.5f
            val tapXPx = centerXPt * zoom200PxScale
            val tapYPx = centerYPt * zoom200PxScale
            val hitAtZoom = WordTextSelectionHelper.hitTestPosition(
                0,
                page0,
                tapXPx / zoom200PxScale,
                tapYPx / zoom200PxScale
            )
            assertEquals(mixedBlock.blockIndex, hitAtZoom?.blockIndex)
            assertTrue((hitAtZoom?.charOffset ?: -1) in wordIdx..(wordIdx + "Selectable".length))

            // Multi-paragraph extraction preserves paragraph breaks
            val multiParaSel = WordTextSelection(
                start = WordTextPosition(0, blocks[1].blockIndex, 0),
                end = WordTextPosition(0, blocks[2].blockIndex, blocks[2].layout.text.length)
            )
            val multiExtracted = WordTextSelectionHelper.extractSelectedText(layout.pages, multiParaSel)
            assertTrue(multiExtracted.contains("\n\n"))
            assertTrue(multiExtracted.contains("Selectable"))
            assertTrue(multiExtracted.contains("Second paragraph content"))
        } finally {
            docFile.delete()
        }
    }

    @Test
    fun longPressSelection_copiesToClipboard_preservesFileAndHyperlinkAndPinch() {
        val docFile = File(context.cacheDir, "sel_ui_${System.currentTimeMillis()}.docx")
        createSelectionTestDocx(docFile)
        val originalBytes = docFile.readBytes()
        try {
            val parsed = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val laidOut = WordLayoutEngine.layout(parsed)
            val page0 = laidOut.pages[0]
            val blocks = WordTextSelectionHelper.extractSelectableBlocks(0, page0)
            val targetBlock = blocks[1]
            val targetXFrac = (targetBlock.originXPt + 80f) / page0.pageWidthPt
            val targetYFrac = (targetBlock.originYPt + 7f) / page0.pageHeightPt

            val link = page0.hyperlinks.first()
            val linkXFrac = (link.xPt + link.widthPt * 0.5f) / page0.pageWidthPt
            val linkYFrac = (link.yPt + link.heightPt * 0.5f) / page0.pageHeightPt

            composeRule.setContent {
                WordViewerScreen(
                    file = docFile,
                    onBack = {},
                    onOpenPdf = {}
                )
            }
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            // Long-press on paragraph text to activate selection + contextual toolbar
            val pageSize = composeRule.onNodeWithContentDescription("Page 1").fetchSemanticsNode().size
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                longClick(Offset(pageSize.width * targetXFrac, pageSize.height * targetYFrac))
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("Copy").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Select All").assertIsDisplayed()
            composeRule.onNodeWithText("Deselect").assertIsDisplayed()

            // Pinch-to-zoom remains compatible while selection is active
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                pinch(
                    start0 = center + Offset(-30f, 0f),
                    end0 = center + Offset(-120f, 0f),
                    start1 = center + Offset(30f, 0f),
                    end1 = center + Offset(120f, 0f)
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Copy").assertIsDisplayed()

            // Reset zoom to Fit Width and scroll back to top of Page 1
            composeRule.onNodeWithText("Fit Width").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                swipeDown()
            }
            composeRule.waitForIdle()

            // Select All -> Copy -> verifies Android Clipboard content
            composeRule.onNodeWithText("Select All").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Copy").performClick()
            composeRule.waitForIdle()

            composeRule.runOnIdle {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clipText = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                assertTrue(clipText.contains("Selectable"))
                assertTrue(clipText.contains("Second paragraph content"))
                assertTrue(clipText.contains("\n\n"))
            }
            composeRule.onNodeWithText("Copy").assertDoesNotExist()

            // Normal tap on hyperlink still navigates after deselection
            val pageSizeAfter = composeRule.onNodeWithContentDescription("Page 1").fetchSemanticsNode().size
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                click(Offset(pageSizeAfter.width * linkXFrac, pageSizeAfter.height * linkYFrac))
            }
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("2 / 2").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("2 / 2").assertIsDisplayed()

            // Verify original DOCX file was never modified
            assertArrayEquals(originalBytes, docFile.readBytes())
        } finally {
            docFile.delete()
        }
    }
}
