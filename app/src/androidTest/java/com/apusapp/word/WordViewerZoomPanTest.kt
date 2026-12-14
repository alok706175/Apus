package com.apusapp.word

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.ui.screens.WordViewerScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordViewerZoomPanTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createMultiPageDocx(file: File, pageCount: Int = 5) {
        val bodyXml = buildString {
            append(
                """
                <w:p>
                  <w:hyperlink w:anchor="target_p4">
                    <w:r><w:t>Jump to Page 4 Bookmark</w:t></w:r>
                  </w:hyperlink>
                </w:p>
                <w:p><w:r><w:t>Page 1 zoomable content with wide text for panning verification</w:t></w:r></w:p>
                """.trimIndent()
            )
            for (p in 2..pageCount) {
                append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                if (p == 4) {
                    append(
                        """
                        <w:p>
                          <w:bookmarkStart w:id="1" w:name="target_p4"/>
                          <w:r><w:t>Target Page 4 Heading</w:t></w:r>
                          <w:bookmarkEnd w:id="1"/>
                        </w:p>
                        """.trimIndent()
                    )
                } else {
                    append("""<w:p><w:r><w:t>Page $p content</w:t></w:r></w:p>""")
                }
            }
        }
        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main">
              <w:body>$bodyXml</w:body>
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

    private fun launchViewer(docFile: File) {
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
    }

    @Test
    fun fitControlsAndZoomButtons_updateZoomAndResetCleanly() {
        val docFile = File(context.cacheDir, "zoom_pan_fit_${System.currentTimeMillis()}.docx")
        createMultiPageDocx(docFile, pageCount = 4)
        try {
            launchViewer(docFile)

            composeRule.onNodeWithText("100%").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Zoom In").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("115%").assertIsDisplayed()

            composeRule.onNodeWithContentDescription("Zoom Out").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("100%").assertIsDisplayed()

            composeRule.onNodeWithText("Actual").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Fit Width").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("100%").assertIsDisplayed()
        } finally {
            docFile.delete()
        }
    }

    @Test
    fun doubleTap_zoomsInAndReturnsToPreviousFitMode() {
        val docFile = File(context.cacheDir, "zoom_pan_double_tap_${System.currentTimeMillis()}.docx")
        createMultiPageDocx(docFile, pageCount = 4)
        try {
            launchViewer(docFile)

            composeRule.onNodeWithText("Fit Page").performClick()
            composeRule.waitForIdle()

            // First double-tap zooms to 200%
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                doubleClick(center)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("200%").assertIsDisplayed()

            // Second double-tap returns to previous fit mode (<= 100%, not stuck at 200%)
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                doubleClick(center)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("200%").assertDoesNotExist()
        } finally {
            docFile.delete()
        }
    }

    @Test
    fun pinchZoom_scalesWithinBoundsAndDoesNotTriggerImmersive() {
        val docFile = File(context.cacheDir, "zoom_pan_pinch_${System.currentTimeMillis()}.docx")
        createMultiPageDocx(docFile, pageCount = 4)
        try {
            launchViewer(docFile)

            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                pinch(
                    start0 = center + Offset(-40f, 0f),
                    end0 = center + Offset(-180f, 0f),
                    start1 = center + Offset(40f, 0f),
                    end1 = center + Offset(180f, 0f)
                )
            }
            composeRule.waitForIdle()

            // Toolbars remain visible (pinch did not toggle immersive mode)
            composeRule.onNodeWithText("Fit Width").assertIsDisplayed()
            composeRule.onNodeWithText("100%").assertDoesNotExist()
        } finally {
            docFile.delete()
        }
    }

    @Test
    fun zoomedIn_supportsHorizontalPanVerticalScrollAndPageNavigation() {
        val docFile = File(context.cacheDir, "zoom_pan_2d_${System.currentTimeMillis()}.docx")
        createMultiPageDocx(docFile, pageCount = 5)
        try {
            launchViewer(docFile)

            // Double-tap to 200% zoom
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                doubleClick(center)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("200%").assertIsDisplayed()

            // Horizontal pan left & right while zoomed
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                swipeLeft()
                swipeRight()
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("200%").assertIsDisplayed()

            // Navigate to Page 3 via page badge dialog while zoomed
            composeRule.onNodeWithText("1 / 5").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Page number").performTextInput("3")
            composeRule.onNodeWithText("Go").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("3 / 5").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("3 / 5").assertIsDisplayed()
            composeRule.onNodeWithText("200%").assertIsDisplayed()
        } finally {
            docFile.delete()
        }
    }

    @Test
    fun zoomAndPan_preservesThemeSearchAndHyperlinks() {
        val docFile = File(context.cacheDir, "zoom_pan_features_${System.currentTimeMillis()}.docx")
        createMultiPageDocx(docFile, pageCount = 5)
        try {
            launchViewer(docFile)

            // Switch reading theme to Sepia
            composeRule.onNodeWithContentDescription("Reading Theme").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Sepia").performClick()
            composeRule.waitForIdle()

            // Zoom in
            composeRule.onNodeWithContentDescription("Zoom In").performClick()
            composeRule.onNodeWithContentDescription("Zoom In").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("130%").assertIsDisplayed()

            // Navigate via bookmark hyperlink on Page 1 while zoomed
            val parsed = DocxParser.parse(docFile, context.cacheDir).getOrThrow()
            val laidOut = WordLayoutEngine.layout(parsed)
            val link = laidOut.pages.first().hyperlinks.firstOrNull()
                ?: error("No hyperlink laid out on page 1")
            val target = laidOut.resolveBookmarkTarget(link.anchor ?: "")
                ?: error("No bookmark target resolved for ${link.anchor}")
            val linkXFrac = (link.xPt + link.widthPt * 0.5f) / laidOut.pages.first().pageWidthPt
            val linkYFrac = (link.yPt + link.heightPt * 0.5f) / laidOut.pages.first().pageHeightPt
            val pageSize = composeRule.onNodeWithContentDescription("Page 1").fetchSemanticsNode().size
            composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
                click(Offset(pageSize.width * linkXFrac, pageSize.height * linkYFrac))
            }
            composeRule.waitForIdle()
            val expectedBadge = "${target.pageIndex + 1} / ${laidOut.pages.size}"
            runCatching {
                composeRule.waitUntil(timeoutMillis = 5_000) {
                    composeRule.onAllNodesWithText(expectedBadge).fetchSemanticsNodes().isNotEmpty()
                }
            }.onFailure {
                val hasPage1Badge = composeRule.onAllNodesWithText("1 / 5").fetchSemanticsNodes().isNotEmpty()
                val hasThemeBtn = composeRule.onAllNodesWithContentDescription("Reading Theme").fetchSemanticsNodes().isNotEmpty()
                error("Expected '$expectedBadge' after clicking ($linkXFrac,$linkYFrac) at (${link.xPt},${link.yPt},${link.widthPt},${link.heightPt}); hasPage1Badge=$hasPage1Badge, hasThemeBtn=$hasThemeBtn")
            }
            composeRule.onNodeWithText(expectedBadge).assertIsDisplayed()

            // Search remains functional while zoomed and scrolls back to Page 1
            composeRule.onNodeWithContentDescription("Search").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Find in document...").performTextInput("Page 1 zoomable")
            composeRule.waitForIdle()
            composeRule.onNodeWithText("1/1").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("Close Search").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("130%").assertIsDisplayed()
        } finally {
            docFile.delete()
        }
    }
}
