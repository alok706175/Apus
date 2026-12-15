package com.apusapp.ppt

import kotlinx.coroutines.runBlocking
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PowerPointViewerUnitTest {

    @Test
    fun repository_rejectsEmptyCorruptAndEncryptedPptxFiles() = runBlocking {
        val empty = File.createTempFile("empty_", ".pptx")
        val corrupt = File.createTempFile("corrupt_", ".pptx").apply { writeText("not a zip") }
        val encryptedPptx = File.createTempFile("enc_", ".pptx").apply {
            writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0, 0, 0, 0))
        }
        try {
            assertTrue(PptPresentationRepository.loadPresentation(empty).isFailure)
            assertTrue(PptPresentationRepository.loadPresentation(corrupt).isFailure)
            val encRes = PptPresentationRepository.loadPresentation(encryptedPptx)
            assertTrue(encRes.isFailure)
            assertTrue(encRes.exceptionOrNull()?.message?.contains("encrypted", ignoreCase = true) == true)
        } finally {
            empty.delete()
            corrupt.delete()
            encryptedPptx.delete()
        }
    }

    @Test
    fun layoutEngine_preservesAspectRatio_for4x3_16x9_andPortraitSlides() {
        val fit16x9 = PptLayoutEngine.computeFitMetrics(960f, 540f, 480f, 400f, PptLayoutEngine.FitMode.FIT_SCREEN)
        assertEquals(480f, fit16x9.displayWidthPt, 0.5f)
        assertEquals(270f, fit16x9.displayHeightPt, 0.5f)

        val fit4x3 = PptLayoutEngine.computeFitMetrics(720f, 540f, 480f, 400f, PptLayoutEngine.FitMode.FIT_HEIGHT)
        assertEquals(400f, fit4x3.displayHeightPt, 0.5f)
        assertEquals(533.33f, fit4x3.displayWidthPt, 1f)

        val portrait = PptLayoutEngine.computeFitMetrics(540f, 960f, 400f, 480f, PptLayoutEngine.FitMode.FIT_SCREEN)
        assertEquals(480f, portrait.displayHeightPt, 0.5f)
        assertEquals(270f, portrait.displayWidthPt, 0.5f)
    }

    @Test
    fun searchEngine_searchesAllSlidesShapesAndTables_caseSensitiveAndInsensitive() {
        val pres = PptPresentationModel(
            title = "SearchDeck",
            slides = listOf(
                PptSlideModel(
                    index = 0,
                    elements = listOf(
                        PptSlideElement.TextBox(
                            normLeft = 0.1f, normTop = 0.1f, normRight = 0.9f, normBottom = 0.3f,
                            paragraphs = listOf(PptParagraph(runs = listOf(PptTextRun("Quarterly Revenue"))))
                        )
                    )
                ),
                PptSlideModel(
                    index = 1,
                    elements = listOf(
                        PptSlideElement.TableElement(
                            normLeft = 0.1f, normTop = 0.2f, normRight = 0.9f, normBottom = 0.6f,
                            rows = listOf(listOf("Region", "Revenue"), listOf("APAC", "420"))
                        ),
                        PptSlideElement.ChartElement(
                            normLeft = 0.1f, normTop = 0.65f, normRight = 0.9f, normBottom = 0.9f,
                            title = "Revenue Chart"
                        )
                    )
                )
            )
        )
        assertEquals(3, PptSearchEngine.search(pres, "revenue", caseSensitive = false).size)
        assertEquals(0, PptSearchEngine.search(pres, "revenue", caseSensitive = true).size)
        assertEquals(3, PptSearchEngine.search(pres, "Revenue", caseSensitive = true).size)
    }

    @Test
    fun legacyPptParser_parsesBinaryOle2PowerPointStream() {
        fun recHeader(verInst: Int, recType: Int, len: Int): ByteArray =
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(verInst.toShort())
                .putShort(recType.toShort())
                .putInt(len)
                .array()

        val textBytes = "Legacy PPT Slide".toByteArray(Charsets.ISO_8859_1)
        val atom = recHeader(0x00, 4008, textBytes.size) + textBytes
        val slideContainer = recHeader(0x0F, 1006, atom.size) + atom
        val pptFile = File.createTempFile("legacy_", ".ppt")
        POIFSFileSystem().use { fs ->
            fs.createDocument(ByteArrayInputStream(slideContainer), "PowerPoint Document")
            FileOutputStream(pptFile).use { fs.writeFilesystem(it) }
        }
        try {
            val pres = LegacyPptParser.parse(pptFile).getOrThrow()
            assertEquals("PPT", pres.format)
            assertEquals(1, pres.slides.size)
            assertTrue(pres.slides[0].extractAllText().contains("Legacy PPT Slide"))
        } finally {
            pptFile.delete()
        }
    }
}
