package com.apusapp.word

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WordLegacyDocImageUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val dummyPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    @Test
    fun splitParagraphRunsAndImages_imageBetweenTwoTextRuns_preservesOrderAndDimensions() {
        val runs = listOf(
            LegacyDocParser.HwpfRunData(textRun = WordTextRun("Before ")),
            LegacyDocParser.HwpfRunData(
                textRun = null,
                inlinePicture = LegacyDocParser.HwpfInlinePicture(
                    bytes = dummyPng,
                    extension = "png",
                    dxaGoal = 2880, // 144pt
                    dyaGoal = 1440, // 72pt
                    hScale = 1000,
                    vScale = 1000
                )
            ),
            LegacyDocParser.HwpfRunData(textRun = WordTextRun(" after."))
        )
        val props = LegacyDocParser.ParagraphStyleProps(alignment = WordAlignment.CENTER)
        val blocks = LegacyDocParser.splitParagraphRunsAndImages(runs, props) { 200 to 100 }

        assertEquals(3, blocks.size)
        assertEquals("Before ", (blocks[0] as WordBlock.Paragraph).plainText())
        val img = blocks[1] as WordBlock.Image
        assertEquals(144f, img.widthPt, 0.5f)
        assertEquals(72f, img.heightPt, 0.5f)
        assertEquals(WordAlignment.CENTER, img.alignment)
        assertEquals(WordImagePositionType.INLINE, img.positionType)
        assertEquals(" after.", (blocks[2] as WordBlock.Paragraph).plainText())
    }

    @Test
    fun splitParagraphRunsAndImages_multipleImagesInOneParagraph_preservesExactSequence() {
        val runs = listOf(
            LegacyDocParser.HwpfRunData(textRun = WordTextRun("Start ")),
            LegacyDocParser.HwpfRunData(
                textRun = null,
                inlinePicture = LegacyDocParser.HwpfInlinePicture(dummyPng, "png", 1000, 1000, 1000, 1000)
            ),
            LegacyDocParser.HwpfRunData(textRun = WordTextRun(" middle ")),
            LegacyDocParser.HwpfRunData(
                textRun = null,
                inlinePicture = LegacyDocParser.HwpfInlinePicture(dummyPng, "jpg", 2000, 1000, 500, 500)
            ),
            LegacyDocParser.HwpfRunData(textRun = WordTextRun(" end"))
        )

        val blocks = LegacyDocParser.splitParagraphRunsAndImages(
            runs,
            LegacyDocParser.ParagraphStyleProps()
        ) { 100 to 100 }

        assertEquals(5, blocks.size)
        assertEquals("Start ", (blocks[0] as WordBlock.Paragraph).plainText())
        assertTrue(blocks[1] is WordBlock.Image)
        assertEquals(" middle ", (blocks[2] as WordBlock.Paragraph).plainText())
        val img2 = blocks[3] as WordBlock.Image
        assertEquals(50f, img2.widthPt, 0.5f)
        assertEquals(25f, img2.heightPt, 0.5f)
        assertEquals(" end", (blocks[4] as WordBlock.Paragraph).plainText())
    }

    @Test
    fun splitParagraphRunsAndImages_floatingDrawingAndCorruptedPicture_handledSafely() {
        val runs = listOf(
            LegacyDocParser.HwpfRunData(
                textRun = null,
                floatingPicture = LegacyDocParser.HwpfFloatingPicture(
                    bytes = dummyPng,
                    leftTwips = 720,
                    topTwips = 1440,
                    rightTwips = 2720,
                    bottomTwips = 2440,
                    relativeFromH = "margin",
                    relativeFromV = "paragraph"
                )
            ),
            LegacyDocParser.HwpfRunData(textRun = WordTextRun("Text around corrupted: ")),
            LegacyDocParser.HwpfRunData(
                textRun = null,
                inlinePicture = LegacyDocParser.HwpfInlinePicture(byteArrayOf(1, 2, 3), "wmf", 0, 0, 1000, 1000)
            )
        )

        val blocks = LegacyDocParser.splitParagraphRunsAndImages(
            runs,
            LegacyDocParser.ParagraphStyleProps()
        ) { bytes -> if (bytes.contentEquals(dummyPng)) (100 to 50) else null }

        assertEquals(3, blocks.size)
        val floating = blocks[0] as WordBlock.Image
        assertEquals(WordImagePositionType.FLOATING, floating.positionType)
        assertEquals(36f, floating.anchorOffsetXPt, 0.5f)
        assertEquals(72f, floating.anchorOffsetYPt, 0.5f)
        assertEquals(100f, floating.widthPt, 0.5f)
        assertEquals(50f, floating.heightPt, 0.5f)

        assertEquals("Text around corrupted: ", (blocks[1] as WordBlock.Paragraph).plainText())
        assertTrue(blocks[2] is WordBlock.Fallback)
    }

    @Test
    fun legacyDocParser_parseInvalidFile_returnsFailureSafely() {
        val badFile = tempFolder.newFile("corrupt.doc")
        badFile.writeBytes("not an ole2 doc file".toByteArray())
        val res = LegacyDocParser.parse(badFile)
        assertTrue(res.isFailure)
    }

    @Test
    fun tableCellContentBlocks_preserveImageBetweenRunsMultipleImagesAndCorruptFallback() {
        val p1 = LegacyDocParser.splitParagraphRunsAndImages(
            runItems = listOf(
                LegacyDocParser.HwpfRunData(WordTextRun("Cell before ")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(dummyPng, "png", 1200, 600, 1000, 1000)
                ),
                LegacyDocParser.HwpfRunData(WordTextRun(" cell middle ")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(dummyPng, "png", 800, 800, 1000, 1000)
                ),
                LegacyDocParser.HwpfRunData(WordTextRun(" cell after"))
            ),
            props = LegacyDocParser.ParagraphStyleProps()
        ) { 120 to 60 }

        val p2 = LegacyDocParser.splitParagraphRunsAndImages(
            runItems = listOf(
                LegacyDocParser.HwpfRunData(WordTextRun("Second para ")),
                LegacyDocParser.HwpfRunData(
                    textRun = null,
                    inlinePicture = LegacyDocParser.HwpfInlinePicture(byteArrayOf(9, 9), "wmf", 0, 0, 1000, 1000)
                )
            ),
            props = LegacyDocParser.ParagraphStyleProps()
        ) { bytes -> if (bytes.contentEquals(dummyPng)) (120 to 60) else null }

        val combined = p1 + p2
        val cell = TableCell(
            paragraphs = combined.filterIsInstance<WordBlock.Paragraph>(),
            contentBlocks = combined
        )

        assertEquals(4, cell.paragraphs.size)
        assertEquals(7, cell.contentBlocks.size)
        assertTrue(cell.contentBlocks[0] is WordBlock.Paragraph)
        assertTrue(cell.contentBlocks[1] is WordBlock.Image)
        assertTrue(cell.contentBlocks[2] is WordBlock.Paragraph)
        assertTrue(cell.contentBlocks[3] is WordBlock.Image)
        assertTrue(cell.contentBlocks[4] is WordBlock.Paragraph)
        assertTrue(cell.contentBlocks[5] is WordBlock.Paragraph)
        assertTrue(cell.contentBlocks[6] is WordBlock.Fallback)
    }
}
