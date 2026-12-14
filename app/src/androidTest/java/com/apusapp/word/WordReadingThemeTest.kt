package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.convert.WordToPdfConverter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class WordReadingThemeTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createSolidPng(w: Int, h: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun renderPage_appliesLightSepiaDarkBackgroundsPreservesExplicitColorsImagesShadingAndCacheSeparation() = runBlocking {
        WordPageRenderer.clearAll()

        val imgBytes = createSolidPng(60, 60, Color.GREEN)
        val model = WordDocumentModel(
            title = "theme_test",
            blocks = listOf(
                WordBlock.Paragraph(
                    runs = listOf(
                        WordTextRun(text = "Default body text ", colorArgb = 0xFF111827L),
                        WordTextRun(text = "Explicit Red Text", colorArgb = 0xFFDC2626L, isBold = true)
                    )
                ),
                WordBlock.Table(
                    rows = listOf(
                        TableRow(
                            cells = listOf(
                                TableCell(
                                    paragraphs = listOf(
                                        WordBlock.Paragraph(
                                            runs = listOf(WordTextRun(text = "Shaded Cell", colorArgb = 0xFF111827L))
                                        )
                                    ),
                                    backgroundColorArgb = 0xFFFEF3C7L
                                )
                            )
                        )
                    )
                ),
                WordBlock.Image(
                    imageBytes = imgBytes,
                    extension = "png",
                    widthPt = 60f,
                    heightPt = 60f
                )
            )
        )

        val layout = WordLayoutEngine.layout(model)
        assertTrue(layout.pages.isNotEmpty())

        val docKey = "theme_test_doc"
        val lightBmp = WordPageRenderer.renderPage(docKey, layout, 0, 1.5f, readingTheme = WordReadingTheme.LIGHT)
        val sepiaBmp = WordPageRenderer.renderPage(docKey, layout, 0, 1.5f, readingTheme = WordReadingTheme.SEPIA)
        val darkBmp = WordPageRenderer.renderPage(docKey, layout, 0, 1.5f, readingTheme = WordReadingTheme.DARK)

        assertNotNull(lightBmp)
        assertNotNull(sepiaBmp)
        assertNotNull(darkBmp)
        lightBmp!!
        sepiaBmp!!
        darkBmp!!

        // 1. Background pixels in bottom-right margin match each theme's paper color
        val bgX = lightBmp.width - 10
        val bgY = lightBmp.height - 10
        assertEquals(Color.WHITE, lightBmp.getPixel(bgX, bgY))
        assertEquals(0xFFF5EEDB.toInt(), sepiaBmp.getPixel(bgX, bgY))
        assertEquals(0xFF1A1D24.toInt(), darkBmp.getPixel(bgX, bgY))

        // 2. Cache keys and cached bitmaps are strictly separated per theme
        assertNotEquals(
            WordPageRenderer.cacheKey(docKey, 0, 1.5f, "", -1, WordReadingTheme.LIGHT),
            WordPageRenderer.cacheKey(docKey, 0, 1.5f, "", -1, WordReadingTheme.SEPIA)
        )
        assertNotEquals(
            WordPageRenderer.cacheKey(docKey, 0, 1.5f, "", -1, WordReadingTheme.SEPIA),
            WordPageRenderer.cacheKey(docKey, 0, 1.5f, "", -1, WordReadingTheme.DARK)
        )
        assertSame(lightBmp, WordPageRenderer.getCached(docKey, 0, 1.5f, "", -1, WordReadingTheme.LIGHT))
        assertSame(sepiaBmp, WordPageRenderer.getCached(docKey, 0, 1.5f, "", -1, WordReadingTheme.SEPIA))
        assertSame(darkBmp, WordPageRenderer.getCached(docKey, 0, 1.5f, "", -1, WordReadingTheme.DARK))

        // 3. Explicit red text, green image, and warm yellow table shading pixels remain preserved in Dark Mode
        fun hasPixelMatching(bmp: Bitmap, predicate: (Int) -> Boolean): Boolean {
            for (y in 0 until bmp.height step 2) {
                for (x in 0 until bmp.width step 2) {
                    if (predicate(bmp.getPixel(x, y))) return true
                }
            }
            return false
        }

        assertTrue("Dark mode should preserve explicit red text", hasPixelMatching(darkBmp) { px ->
            Color.red(px) > 180 && Color.green(px) < 80 && Color.blue(px) < 80
        })
        assertTrue("Dark mode should preserve green image", hasPixelMatching(darkBmp) { px ->
            Color.green(px) > 200 && Color.red(px) < 40 && Color.blue(px) < 40
        })
        assertTrue("Dark mode should preserve table cell shading", hasPixelMatching(darkBmp) { px ->
            px == 0xFFFEF3C7.toInt()
        })

        // 4. Original WordDocumentModel remains unchanged
        val firstPara = model.blocks[0] as WordBlock.Paragraph
        assertEquals(0xFF111827L, firstPara.runs[0].colorArgb)
        assertEquals(0xFFDC2626L, firstPara.runs[1].colorArgb)

        // 5. PDF export remains independent of reading theme
        val pdfRes = WordToPdfConverter.convertModelToPdf(context, model, saveToStorage = false).getOrThrow()
        assertTrue(pdfRes.outputFile.exists() && pdfRes.pageCount >= 1)
    }
}
