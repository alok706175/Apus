package com.apusapp.word

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.ui.screens.WordViewerScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class WordThumbnailOverviewTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createMultiPageDocx(file: File, pageCount: Int, landscape: Boolean = false) {
        val bodyXml = buildString {
            for (p in 1..pageCount) {
                if (p > 1) {
                    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
                append("""<w:p><w:r><w:t>Document Page $p Content</w:t></w:r></w:p>""")
            }
            if (landscape) {
                append("""<w:sectPr><w:pgSz w:w="16838" w:h="11906" w:orient="landscape"/></w:sectPr>""")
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

    @Test
    fun thumbnailRendering_usesReducedScale_preservesAspectRatio_themes_andSeparateCache() {
        val portraitFile = File(context.cacheDir, "thumb_portrait_${System.currentTimeMillis()}.docx")
        val landscapeFile = File(context.cacheDir, "thumb_landscape_${System.currentTimeMillis()}.docx")
        createMultiPageDocx(portraitFile, pageCount = 2, landscape = false)
        createMultiPageDocx(landscapeFile, pageCount = 2, landscape = true)
        WordPageRenderer.clearAll()
        try {
            val portraitLayout = WordLayoutEngine.layout(DocxParser.parse(portraitFile, context.cacheDir).getOrThrow())
            val landscapeLayout = WordLayoutEngine.layout(DocxParser.parse(landscapeFile, context.cacheDir).getOrThrow())

            val fullPortrait = runBlocking {
                WordPageRenderer.renderPage("pDoc", portraitLayout, 0, 2.0f, readingTheme = WordReadingTheme.LIGHT)
            }
            val thumbPortrait = runBlocking {
                WordPageRenderer.renderThumbnail("pDoc", portraitLayout, 0, 0.35f, readingTheme = WordReadingTheme.LIGHT)
            }
            val thumbSepia = runBlocking {
                WordPageRenderer.renderThumbnail("pDoc", portraitLayout, 0, 0.35f, readingTheme = WordReadingTheme.SEPIA)
            }
            val thumbDark = runBlocking {
                WordPageRenderer.renderThumbnail("pDoc", portraitLayout, 0, 0.35f, readingTheme = WordReadingTheme.DARK)
            }
            val thumbLandscape = runBlocking {
                WordPageRenderer.renderThumbnail("lDoc", landscapeLayout, 0, 0.35f, readingTheme = WordReadingTheme.LIGHT)
            }

            assertNotNull(fullPortrait)
            assertNotNull(thumbPortrait)
            assertNotNull(thumbSepia)
            assertNotNull(thumbDark)
            assertNotNull(thumbLandscape)

            // Reduced resolution compared to full page
            assertTrue(thumbPortrait!!.width < fullPortrait!!.width)
            assertTrue(thumbPortrait.height < fullPortrait.height)

            // Proportional aspect ratios preserved for portrait and landscape
            val expectedPortraitRatio = portraitLayout.pages[0].pageWidthPt / portraitLayout.pages[0].pageHeightPt
            val actualPortraitRatio = thumbPortrait.width.toFloat() / thumbPortrait.height.toFloat()
            assertTrue(abs(expectedPortraitRatio - actualPortraitRatio) < 0.03f)

            val expectedLandscapeRatio = landscapeLayout.pages[0].pageWidthPt / landscapeLayout.pages[0].pageHeightPt
            val actualLandscapeRatio = thumbLandscape!!.width.toFloat() / thumbLandscape.height.toFloat()
            assertTrue(abs(expectedLandscapeRatio - actualLandscapeRatio) < 0.03f)
            assertTrue(thumbLandscape.width > thumbLandscape.height)

            // Theme backgrounds applied to thumbnails
            assertEquals(WordPageRenderer.pageBackgroundColor(WordReadingTheme.LIGHT), thumbPortrait.getPixel(1, 1))
            assertEquals(WordPageRenderer.pageBackgroundColor(WordReadingTheme.SEPIA), thumbSepia!!.getPixel(1, 1))
            assertEquals(WordPageRenderer.pageBackgroundColor(WordReadingTheme.DARK), thumbDark!!.getPixel(1, 1))

            // Clearing thumbnails releases thumbnail cache without evicting full-page cache
            assertTrue(WordPageRenderer.fullPageCacheSizeKb() > 0)
            assertTrue(WordPageRenderer.thumbnailCacheSizeKb() > 0)
            WordPageRenderer.clearThumbnails()
            assertEquals(0, WordPageRenderer.thumbnailCacheSizeKb())
            assertTrue(WordPageRenderer.fullPageCacheSizeKb() > 0)
            assertNotNull(WordPageRenderer.getCached("pDoc", 0, 2.0f, "", -1, WordReadingTheme.LIGHT))
        } finally {
            WordPageRenderer.clearAll()
            portraitFile.delete()
            landscapeFile.delete()
        }
    }

    @Test
    fun thumbnailOverview_lazyLoadsLargeDoc_highlightsCurrentPage_andNavigates() {
        val docFile = File(context.cacheDir, "thumb_ui_${System.currentTimeMillis()}.docx")
        createMultiPageDocx(docFile, pageCount = 30)
        try {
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

            // Set Sepia theme and 130% zoom
            composeRule.onNodeWithContentDescription("Reading Theme").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Sepia").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Zoom In").performClick()
            composeRule.onNodeWithContentDescription("Zoom In").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("130%").assertIsDisplayed()

            // Open Page Thumbnail Overview
            composeRule.onNodeWithContentDescription("Page Overview").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("Page Overview").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Page 1 · Current").assertIsDisplayed()

            // Lazy loading: page 30 thumbnail is not pre-rendered while viewing top of 30-page grid
            assertNull(
                WordPageRenderer.getCachedThumbnail(
                    docKey = "${docFile.path}#${DocxParser.parse(docFile, context.cacheDir).getOrThrow().blocks.hashCode()}",
                    pageIndex = 29,
                    thumbnailScale = 0.35f,
                    readingTheme = WordReadingTheme.SEPIA
                )
            )

            // Scroll grid to Page 25 and tap it to navigate
            composeRule.onNodeWithText("Page 1 · Current").performTouchInput {
                swipeUp()
                swipeUp()
                swipeUp()
            }
            composeRule.waitForIdle()

            // Pick a visible later page (e.g. Page 20 or Page 25 depending on tablet height)
            val targetPage = if (composeRule.onAllNodesWithText("Page 25").fetchSemanticsNodes().isNotEmpty()) 25 else 15
            composeRule.onNodeWithText("Page $targetPage").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("$targetPage / 30").fetchSemanticsNodes().isNotEmpty()
            }
            // Overview closed, target page shown, zoom preserved, toolbars not hidden by immersive mode
            composeRule.onNodeWithText("Page Overview").assertDoesNotExist()
            composeRule.onNodeWithText("$targetPage / 30").assertIsDisplayed()
            composeRule.onNodeWithText("130%").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Reading Theme").assertIsDisplayed()
            assertEquals(0, WordPageRenderer.thumbnailCacheSizeKb())
        } finally {
            WordPageRenderer.clearAll()
            docFile.delete()
        }
    }
}
