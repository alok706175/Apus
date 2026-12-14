package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.ui.screens.WordViewerScreen
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordPerformanceGuardrailsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun createLargeDocx(file: File, pageCount: Int, includeLargeImage: Boolean) {
        val imgBytes = if (includeLargeImage) createPngBytes(2000, 1400, Color.rgb(37, 99, 235)) else null
        val bodyXml = buildString {
            for (p in 1..pageCount) {
                if (p > 1) {
                    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
                append("""<w:p><w:r><w:t>Large Doc Page $p heading text</w:t></w:r></w:p>""")
                if (p == 1 && imgBytes != null) {
                    append(
                        """
                        <w:p><w:r><w:drawing><wp:inline xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing">
                          <wp:extent cx="3600000" cy="2520000"/>
                          <a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                            <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                              <pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
                                <pic:blipFill><a:blip xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:embed="rIdImg1"/></pic:blipFill>
                              </pic:pic>
                            </a:graphicData>
                          </a:graphic>
                        </wp:inline></w:drawing></w:r></w:p>
                        """.trimIndent()
                    )
                }
                if (p % 20 == 0) {
                    append(
                        """
                        <w:tbl>
                          <w:tr><w:tc><w:p><w:r><w:t>Table Cell A$p</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Table Cell B$p</w:t></w:r></w:p></w:tc></w:tr>
                        </w:tbl>
                        """.trimIndent()
                    )
                }
            }
        }
        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/main">
              <w:body>$bodyXml</w:body>
            </w:document>""".trimIndent()

        ZipOutputStream(FileOutputStream(file)).use { zos ->
            fun put(name: String, content: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content)
                zos.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-officedocument.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Default Extension="png" ContentType="image/png"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                </Types>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            if (imgBytes != null) {
                put(
                    "word/_rels/document.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
                    </Relationships>""".trimIndent().toByteArray(Charsets.UTF_8)
                )
                put("word/media/image1.png", imgBytes)
            }
            put("word/document.xml", documentXml.toByteArray(Charsets.UTF_8))
        }
    }

    @Test
    fun bitmapAndImageGuardrails_clampExtremeZoom_cacheImages_andDeduplicateRenders() {
        val docFile = File(context.cacheDir, "guard_img_${System.currentTimeMillis()}.docx")
        createLargeDocx(docFile, pageCount = 2, includeLargeImage = true)
        WordPageRenderer.clearAll()
        try {
            val layout = WordLayoutEngine.layout(DocxParser.parse(docFile, context.cacheDir).getOrThrow())

            // Concurrent duplicate requests for the same page/scale return the exact same Bitmap instance
            val concurrent = runBlocking {
                (1..8).map {
                    async {
                        WordPageRenderer.renderPage("dedupDoc", layout, 0, 5.0f, readingTheme = WordReadingTheme.LIGHT)
                    }
                }.awaitAll()
            }
            val first = concurrent.first()
            assertNotNull(first)
            assertTrue(concurrent.all { it === first })

            // Max dimensions and pixel limits respected even at 5.0x scale
            assertTrue(first!!.width <= WORD_MAX_PAGE_BITMAP_DIM_PX)
            assertTrue(first.height <= WORD_MAX_PAGE_BITMAP_DIM_PX)
            assertTrue(first.width.toLong() * first.height.toLong() <= WORD_MAX_PAGE_BITMAP_PIXELS)

            // Embedded image was decoded & cached within bounds
            assertTrue(WordPageRenderer.decodedImageCacheSizeKb() > 0)
            assertTrue(WordPageRenderer.decodedImageCacheSizeKb() <= WordPageRenderer.maxDecodedImageCacheKb())
            assertTrue(WordPageRenderer.fullPageCacheSizeKb() <= WordPageRenderer.maxFullPageCacheKb())
        } finally {
            WordPageRenderer.clearAll()
            docFile.delete()
        }
    }

    @Test
    fun largeDocument_120Pages_andRepeatedOpenClose_staysBoundedAndCleansUp() {
        val docFile = File(context.cacheDir, "guard_120p_${System.currentTimeMillis()}.docx")
        createLargeDocx(docFile, pageCount = 120, includeLargeImage = true)
        WordPageRenderer.clearAll()
        try {
            var showViewer by mutableStateOf(true)
            var session by mutableIntStateOf(0)

            composeRule.setContent {
                if (showViewer) {
                    WordViewerScreen(
                        file = docFile,
                        onBack = { showViewer = false },
                        onOpenPdf = {}
                    )
                }
            }

            // Open #1
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("1 / 120").assertIsDisplayed()

            // Open & close Page Overview on 120-page document
            composeRule.onNodeWithContentDescription("Page Overview").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("Page Overview").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(WordPageRenderer.thumbnailCacheSizeKb() <= WordPageRenderer.maxThumbnailCacheKb())
            composeRule.onNodeWithContentDescription("Close Page Overview").performClick()
            composeRule.waitForIdle()
            assertEquals(0, WordPageRenderer.thumbnailCacheSizeKb())

            // Close viewer (DisposableEffect clears caches) and reopen
            composeRule.runOnUiThread {
                showViewer = false
                session++
            }
            composeRule.waitForIdle()
            assertEquals(0, WordPageRenderer.fullPageCacheSizeKb())
            assertEquals(0, WordPageRenderer.decodedImageCacheSizeKb())

            composeRule.runOnUiThread {
                showViewer = true
            }
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("1 / 120").assertIsDisplayed()
            assertTrue(WordPageRenderer.fullPageCacheSizeKb() <= WordPageRenderer.maxFullPageCacheKb())
        } finally {
            WordPageRenderer.clearAll()
            docFile.delete()
        }
    }
}
