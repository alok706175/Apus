package com.apusapp.word

import androidx.compose.ui.semantics.SemanticsActions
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
class WordViewerImmersiveScrubberTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createMultiPageDocx(file: File, pageCount: Int = 5) {
        val bodyXml = buildString {
            // Page 1: internal bookmark link to "target_p4"
            append(
                """
                <w:p>
                  <w:hyperlink w:anchor="target_p4">
                    <w:r><w:t>Jump to Page 4 Bookmark</w:t></w:r>
                  </w:hyperlink>
                </w:p>
                <w:p><w:r><w:t>Page 1 body content</w:t></w:r></w:p>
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
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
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

    @Test
    fun immersiveMode_togglesToolbarsOnEmptyTapAndPreservesZoomThemeSearchAndScrubber() {
        val docx = File(context.cacheDir, "immersive_scrubber_test.docx")
        createMultiPageDocx(docx, pageCount = 5)

        composeRule.setContent {
            WordViewerScreen(
                file = docx,
                onBack = {},
                onOpenPdf = {}
            )
        }

        // Wait until first page is laid out and bottom scrubber is visible
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("1 / 5").fetchSemanticsNodes().isNotEmpty()
        }

        // Switch theme to Sepia and zoom in once (115%)
        composeRule.onNodeWithContentDescription("Reading Theme").performClick()
        composeRule.onNodeWithText("Sepia").performClick()
        composeRule.onNodeWithContentDescription("Zoom In").performClick()
        composeRule.onNodeWithText("115%").assertExists()

        // Use page scrubber slider to jump to Page 5 (index 4f)
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { action ->
                action(4f)
            }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("5 / 5").fetchSemanticsNodes().isNotEmpty()
        }

        // Tap empty area of the visible page to enter immersive mode
        composeRule.onNodeWithContentDescription("Page 5").performTouchInput {
            click(bottomRight * 0.85f)
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithContentDescription("Reading Theme").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("5 / 5").assertDoesNotExist()

        // Tap empty area again to restore toolbars and verify zoom, page, and theme are preserved
        composeRule.onNodeWithContentDescription("Page 5").performTouchInput {
            click(bottomRight * 0.85f)
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithContentDescription("Reading Theme").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("5 / 5").assertExists()
        composeRule.onNodeWithText("115%").assertExists()

        // Open Search -> toolbars must stay visible even if page is tapped
        composeRule.onNodeWithContentDescription("Search").performClick()
        composeRule.onNodeWithText("Find in document...").performTextInput("Page 1")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Page 1").performTouchInput {
            click(bottomRight * 0.85f)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Reading Theme").assertExists()
        composeRule.onNodeWithText("Page 1").assertExists()
        composeRule.onNodeWithContentDescription("Close Search").assertExists()
    }
}
