package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WordViewerAccuracyTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createDocxFile(
        name: String,
        documentXml: String,
        stylesXml: String? = null,
        themeXml: String? = null,
        headerXml: String? = null,
        footerXml: String? = null,
        relsXml: String? = null,
        media: Map<String, ByteArray> = emptyMap()
    ): File {
        val file = File(context.cacheDir, "$name.docx")
        ZipOutputStream(file.outputStream()).use { zos ->
            fun put(path: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
            put("word/document.xml", documentXml.toByteArray(Charsets.UTF_8))
            if (stylesXml != null) put("word/styles.xml", stylesXml.toByteArray(Charsets.UTF_8))
            if (themeXml != null) put("word/theme/theme1.xml", themeXml.toByteArray(Charsets.UTF_8))
            if (headerXml != null) put("word/header1.xml", headerXml.toByteArray(Charsets.UTF_8))
            if (footerXml != null) put("word/footer1.xml", footerXml.toByteArray(Charsets.UTF_8))
            if (relsXml != null) put("word/_rels/document.xml.rels", relsXml.toByteArray(Charsets.UTF_8))
            media.forEach { (k, v) -> put(k, v) }
        }
        return file
    }

    private fun createSolidPng(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun hasPixelColor(bmp: Bitmap, x: Int, y: Int, w: Int, h: Int, predicate: (Int) -> Boolean): Boolean {
        val x0 = x.coerceIn(0, bmp.width - 1)
        val y0 = y.coerceIn(0, bmp.height - 1)
        val x1 = (x + w).coerceIn(x0 + 1, bmp.width)
        val y1 = (y + h).coerceIn(y0 + 1, bmp.height)
        for (py in y0 until y1 step 2) {
            for (px in x0 until x1 step 2) {
                if (predicate(bmp.getPixel(px, py))) return true
            }
        }
        return false
    }

    @Test
    fun test1_textPositionAlignmentFontSizeAndLineSpacing() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:pPr><w:jc w:val="left"/><w:spacing w:before="240" w:after="240" w:line="360" w:lineRule="auto"/><w:ind w:left="720" w:firstLine="360"/></w:pPr>
                  <w:r><w:rPr><w:sz w:val="28"/></w:rPr><w:t>Left indented 14pt text with 1.5x spacing.</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:jc w:val="center"/></w:pPr>
                  <w:r><w:rPr><w:sz w:val="36"/><w:b/></w:rPr><w:t>Centered 18pt Bold</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:jc w:val="right"/></w:pPr>
                  <w:r><w:rPr><w:sz w:val="20"/></w:rPr><w:t>Right aligned 10pt</w:t></w:r>
                </w:p>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val file = createDocxFile("test1_text", docXml)
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        assertEquals(1, layout.pages.size)
        val paras = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
        assertEquals(3, paras.size)
        // Left margin = 72pt + 36pt indent = 108pt
        assertEquals(108f, paras[0].xPt, 1f)
        assertEquals(WordAlignment.CENTER, paras[1].block.alignment)
        assertEquals(WordAlignment.RIGHT, paras[2].block.alignment)

        val bmp = WordPageRenderer.renderPage("t1", layout, 0, 1.5f)!!
        assertEquals((layout.pageWidthPt * 1.5f).roundToInt(), bmp.width)
        assertEquals((layout.pageHeightPt * 1.5f).roundToInt(), bmp.height)
    }

    @Test
    fun test2_inlineAndFloatingImagesDimensionsAndPosition() = runBlocking {
        val redPng = createSolidPng(200, 100, Color.RED)
        val bluePng = createSolidPng(120, 120, Color.BLUE)
        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/img1.png"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/img2.png"/>
            </Relationships>
        """.trimIndent()
        // 1 pt = 12700 EMU -> 144pt = 1828800, 72pt = 914400
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:r><w:drawing><wp:inline>
                    <wp:extent cx="1828800" cy="914400"/>
                    <a:graphic><a:graphicData><a:blip r:embed="rId1"/></a:graphicData></a:graphic>
                  </wp:inline></w:drawing></w:r>
                </w:p>
                <w:p>
                  <w:r><w:drawing><wp:anchor>
                    <wp:positionH relativeFrom="page"><wp:posOffset>3810000</wp:posOffset></wp:positionH>
                    <wp:positionV relativeFrom="page"><wp:posOffset>2540000</wp:posOffset></wp:positionV>
                    <wp:extent cx="1270000" cy="1270000"/>
                    <wp:wrapNone/>
                    <a:graphic><a:graphicData><a:blip r:embed="rId2"/></a:graphicData></a:graphic>
                  </wp:anchor></w:drawing></w:r>
                </w:p>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val file = createDocxFile(
            "test2_images", docXml, relsXml = relsXml,
            media = mapOf("word/media/img1.png" to redPng, "word/media/img2.png" to bluePng)
        )
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)
        val imgs = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>()
        assertEquals(2, imgs.size)
        assertEquals(144f, imgs[0].widthPt, 1f)
        assertEquals(72f, imgs[0].heightPt, 1f)
        assertEquals(WordImagePositionType.FLOATING, imgs[1].block.positionType)
        assertEquals(300f, imgs[1].xPt, 1f)
        assertEquals(200f, imgs[1].yPt, 1f)

        val bmp = WordPageRenderer.renderPage("t2", layout, 0, 1.0f)!!
        assertTrue(hasPixelColor(bmp, imgs[0].xPt.toInt(), imgs[0].yPt.toInt(), 140, 70) { Color.red(it) > 200 && Color.blue(it) < 50 })
        assertTrue(hasPixelColor(bmp, 305, 205, 90, 90) { Color.blue(it) > 200 && Color.red(it) < 50 })
    }

    @Test
    fun test3_tablesMergedCellsBordersAndAlignment() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr>
                    <w:tblBorders>
                      <w:top w:val="single" w:sz="8" w:color="FF0000"/>
                      <w:left w:val="single" w:sz="8" w:color="FF0000"/>
                    </w:tblBorders>
                  </w:tblPr>
                  <w:tblGrid><w:gridCol w:w="2880"/><w:gridCol w:w="2880"/><w:gridCol w:w="2880"/></w:tblGrid>
                  <w:tr>
                    <w:tc><w:tcPr><w:gridSpan w:val="2"/><w:vAlign w:val="center"/><w:shd w:fill="E0F2FE"/></w:tcPr><w:p><w:r><w:t>Merged 2 Cols</w:t></w:r></w:p></w:tc>
                    <w:tc><w:tcPr><w:vMerge w:val="restart"/></w:tcPr><w:p><w:r><w:t>VMerge Top</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>R2C1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R2C2</w:t></w:r></w:p></w:tc>
                    <w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p><w:r><w:t/></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val file = createDocxFile("test3_table", docXml)
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)
        val tbl = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Table>().first()
        val mergedHoriz = tbl.cells.first { it.colIndex == 0 && it.rowIndex == 0 }
        val mergedVert = tbl.cells.first { it.colIndex == 2 && it.rowIndex == 0 }
        assertEquals(2, mergedHoriz.colSpan)
        assertEquals(2, mergedVert.rowSpan)
        assertEquals(WordVerticalAlignment.CENTER, mergedHoriz.cell.verticalAlignment)

        val bmp = WordPageRenderer.renderPage("t3", layout, 0, 1.0f)!!
        assertTrue(hasPixelColor(bmp, mergedHoriz.xPt.toInt(), mergedHoriz.yPt.toInt(), 50, 20) {
            Color.red(it) > 200 && Color.green(it) > 220 && Color.blue(it) > 240
        })
    }

    @Test
    fun test4_5_6_7_8_headersFootersPageNumbersMarginsOrientationBreaksFormatting() = runBlocking {
        val themeXml = """
            <a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <a:themeElements>
                <a:clrScheme name="Custom">
                  <a:dk1><a:srgbClr val="111827"/></a:dk1>
                  <a:lt1><a:srgbClr val="FFFFFF"/></a:lt1>
                  <a:accent1><a:srgbClr val="DC2626"/></a:accent1>
                </a:clrScheme>
                <a:fontScheme name="Custom">
                  <a:majorFont><a:latin typeface="Georgia"/></a:majorFont>
                  <a:minorFont><a:latin typeface="Calibri"/></a:minorFont>
                </a:fontScheme>
              </a:themeElements>
            </a:theme>
        """.trimIndent()
        val headerXml = """
            <w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:p><w:pPr><w:jc w:val="center"/></w:pPr><w:r><w:t>Confidential Header</w:t></w:r></w:p>
            </w:hdr>
        """.trimIndent()
        val footerXml = """
            <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:p><w:pPr><w:jc w:val="right"/></w:pPr>
                <w:r><w:t>Page </w:t></w:r>
                <w:fldSimple w:instr=" PAGE "><w:r><w:t>1</w:t></w:r></w:fldSimple>
                <w:r><w:t> of </w:t></w:r>
                <w:fldSimple w:instr=" NUMPAGES "><w:r><w:t>1</w:t></w:r></w:fldSimple>
              </w:p>
            </w:ftr>
        """.trimIndent()
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:rPr><w:color w:themeColor="accent1"/><w:b/><w:u w:val="single"/><w:strike/></w:rPr><w:t>Page 1 Red Formatted</w:t></w:r></w:p>
                <w:p><w:r><w:br w:type="page"/></w:r><w:r><w:t>Page 2 Landscape Content</w:t></w:r></w:p>
                <w:sectPr><w:pgSz w:w="16838" w:h="11906" w:orient="landscape"/><w:pgMar w:top="720" w:right="720" w:bottom="720" w:left="720"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val file = createDocxFile("test4_8_landscape", docXml, themeXml = themeXml, headerXml = headerXml, footerXml = footerXml)
        val model = DocxParser.parse(file).getOrThrow()
        assertTrue(model.pageWidthPt > model.pageHeightPt) // Landscape preserved
        assertEquals(36f, model.marginLeftPt, 0.5f)
        assertTrue(model.footerText.contains("{PAGE}"))
        assertTrue(model.footerText.contains("{NUMPAGES}"))

        val layout = WordLayoutEngine.layout(model)
        assertEquals(2, layout.pages.size)
        val bmp1 = WordPageRenderer.renderPage("t4", layout, 0, 1.0f)!!
        val bmp2 = WordPageRenderer.renderPage("t4", layout, 1, 1.0f)!!
        assertTrue(bmp1.width > bmp1.height)
        assertTrue(bmp2.width > bmp2.height)
    }

    @Test
    fun test9_10_largeDocument50PlusPagesAndComplexContent() = runBlocking {
        val greenPng = createSolidPng(160, 80, Color.GREEN)
        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/img1.png"/>
            </Relationships>
        """.trimIndent()
        val sb = StringBuilder()
        sb.append(
            """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """ +
                """xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """ +
                """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><w:body>"""
        )
        // 450 paragraphs + periodic tables & images -> 50+ A4 pages
        val paraText = "This is a realistic multi-line paragraph for stress-testing pagination accuracy, font metrics, and memory efficiency across fifty or more pages in APUS Word Viewer. "
        repeat(450) { idx ->
            sb.append("<w:p><w:pPr><w:spacing w:after=\"160\"/></w:pPr><w:r><w:t>Paragraph ${idx + 1}: $paraText$paraText</w:t></w:r></w:p>")
            if (idx % 90 == 0) {
                sb.append(
                    """<w:p><w:r><w:drawing><wp:inline><wp:extent cx="1828800" cy="914400"/>""" +
                        """<a:graphic><a:graphicData><a:blip r:embed="rId1"/></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"""
                )
                sb.append(
                    """<w:tbl><w:tblGrid><w:gridCol w:w="4320"/><w:gridCol w:w="4320"/></w:tblGrid>""" +
                        """<w:tr><w:tc><w:p><w:r><w:t>Section ${idx + 1}</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Verified</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"""
                )
            }
        }
        sb.append("""<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body></w:document>""")

        val file = createDocxFile("test9_large", sb.toString(), relsXml = relsXml, media = mapOf("word/media/img1.png" to greenPng))
        val t0 = System.currentTimeMillis()
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)
        val layoutMs = System.currentTimeMillis() - t0

        assertTrue("Expected >= 50 pages, got ${layout.pages.size}", layout.pages.size >= 50)
        assertTrue("Layout took too long: ${layoutMs}ms", layoutMs < 10_000L)

        // Render first, middle, and last pages lazily
        val bmpFirst = WordPageRenderer.renderPage("t9", layout, 0, 1.5f)
        val bmpMid = WordPageRenderer.renderPage("t9", layout, layout.pages.size / 2, 1.5f)
        val bmpLast = WordPageRenderer.renderPage("t9", layout, layout.pages.lastIndex, 1.5f)
        assertNotNull(bmpFirst)
        assertNotNull(bmpMid)
        assertNotNull(bmpLast)
        WordPageRenderer.clearAll()
    }

    @Test
    fun test11_floatingImageLeftAlignedWrapSquareFlowAndContinueBelow() = runBlocking {
        val redPng = createSolidPng(160, 90, Color.RED)
        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/img1.png"/>
            </Relationships>
        """.trimIndent()
        val longText = "This paragraph should wrap cleanly to the right of the left-aligned floating image for its first several lines, and once the vertical position passes the bottom boundary of the floating image, the remaining text must expand back to full page width below the image without overlapping."
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:r><w:drawing><wp:anchor>
                    <wp:positionH relativeFrom="margin"><wp:posOffset>0</wp:posOffset></wp:positionH>
                    <wp:positionV relativeFrom="margin"><wp:posOffset>0</wp:posOffset></wp:positionV>
                    <wp:extent cx="2032000" cy="1143000"/>
                    <wp:wrapSquare wrapText="bothSides"/>
                    <a:graphic><a:graphicData><a:blip r:embed="rId1"/></a:graphicData></a:graphic>
                  </wp:anchor></w:drawing></w:r>
                  <w:r><w:t>$longText $longText</w:t></w:r>
                </w:p>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val file = createDocxFile("test11_wrap_left", docXml, relsXml = relsXml, media = mapOf("word/media/img1.png" to redPng))
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        val img = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
        val paras = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
        assertTrue("Expected wrapped + continuation chunks, got ${paras.size}", paras.size >= 2)

        val besideChunk = paras[0]
        val belowChunk = paras[1]
        // Beside chunk starts to the right of the image and within image vertical range
        assertTrue("Expected besideChunk.xPt (${besideChunk.xPt}) >= img.right (${img.xPt + img.widthPt})",
            besideChunk.xPt >= img.xPt + img.widthPt)
        assertTrue("Expected besideChunk.yPt (${besideChunk.yPt}) < img.bottom (${img.yPt + img.heightPt})",
            besideChunk.yPt < img.yPt + img.heightPt)
        // Below chunk starts at left margin below the image
        assertEquals(layout.marginLeftPt, belowChunk.xPt, 1f)
        assertTrue("Expected belowChunk.yPt (${belowChunk.yPt}) >= img.bottom (${img.yPt + img.heightPt})",
            belowChunk.yPt >= img.yPt + img.heightPt)

        val bmp = WordPageRenderer.renderPage("t11", layout, 0, 1.0f)!!
        assertTrue(hasPixelColor(bmp, img.xPt.toInt() + 10, img.yPt.toInt() + 10, 100, 60) { Color.red(it) > 200 && Color.blue(it) < 50 })
        assertTrue(hasPixelColor(bmp, besideChunk.xPt.toInt(), besideChunk.yPt.toInt(), besideChunk.widthPt.toInt(), besideChunk.heightPt.toInt()) {
            Color.red(it) < 100 && Color.green(it) < 100 && Color.blue(it) < 100
        })
    }

    @Test
    fun test12_floatingImageRightAlignedWrapTightAndTopAndBottom() = runBlocking {
        val bluePng = createSolidPng(150, 80, Color.BLUE)
        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/img1.png"/>
            </Relationships>
        """.trimIndent()
        val longText = "This paragraph must flow cleanly on the left side of a right-aligned wrapTight image, and then continue across the full width once it clears the bottom edge of the image."
        // 300pt offset from left margin -> 3810000 EMU
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:r><w:drawing><wp:anchor>
                    <wp:positionH relativeFrom="margin"><wp:posOffset>3810000</wp:posOffset></wp:positionH>
                    <wp:positionV relativeFrom="margin"><wp:posOffset>0</wp:posOffset></wp:positionV>
                    <wp:extent cx="1905000" cy="1016000"/>
                    <wp:wrapTight wrapText="bothSides"/>
                    <a:graphic><a:graphicData><a:blip r:embed="rId1"/></a:graphicData></a:graphic>
                  </wp:anchor></w:drawing></w:r>
                  <w:r><w:t>$longText $longText</w:t></w:r>
                </w:p>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val file = createDocxFile("test12_wrap_right", docXml, relsXml = relsXml, media = mapOf("word/media/img1.png" to bluePng))
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        val img = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Image>().first()
        val paras = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
        assertTrue("Expected wrapped + continuation chunks, got ${paras.size}", paras.size >= 2)

        val besideChunk = paras[0]
        val belowChunk = paras[1]
        // Beside chunk flows on the left of the right-aligned image without overlapping it
        assertEquals(layout.marginLeftPt, besideChunk.xPt, 1f)
        assertTrue("Expected besideChunk.right (${besideChunk.xPt + besideChunk.widthPt}) <= img.xPt (${img.xPt})",
            besideChunk.xPt + besideChunk.widthPt <= img.xPt)
        // Below chunk spans full width below image
        assertTrue(belowChunk.widthPt > besideChunk.widthPt)
        assertTrue(belowChunk.yPt >= img.yPt + img.heightPt)
    }

    @Test
    fun test13_mixedOrientationPortraitLandscapePortrait() = runBlocking {
        val header1Xml = """
            <w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:p><w:r><w:t>Section 1 Portrait Header</w:t></w:r></w:p>
            </w:hdr>
        """.trimIndent()
        val header2Xml = """
            <w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:p><w:r><w:t>Section 2 Landscape Header</w:t></w:r></w:p>
            </w:hdr>
        """.trimIndent()
        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdH1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>
              <Relationship Id="rIdH2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header2.xml"/>
            </Relationships>
        """.trimIndent()
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p><w:r><w:t>Section 1: Portrait A4 content</w:t></w:r></w:p>
                <w:p>
                  <w:pPr>
                    <w:sectPr>
                      <w:headerReference w:type="default" r:id="rIdH1"/>
                      <w:pgSz w:w="11906" w:h="16838"/>
                      <w:pgMar w:top="720" w:right="720" w:bottom="720" w:left="720"/>
                    </w:sectPr>
                  </w:pPr>
                </w:p>
                <w:p><w:r><w:t>Section 2: Landscape A4 content</w:t></w:r></w:p>
                <w:p>
                  <w:pPr>
                    <w:sectPr>
                      <w:type w:val="nextPage"/>
                      <w:headerReference w:type="default" r:id="rIdH2"/>
                      <w:pgSz w:w="16838" w:h="11906" w:orient="landscape"/>
                      <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/>
                    </w:sectPr>
                  </w:pPr>
                </w:p>
                <w:p><w:r><w:t>Section 3: Portrait Letter content</w:t></w:r></w:p>
                <w:sectPr>
                  <w:type w:val="nextPage"/>
                  <w:pgSz w:w="12240" w:h="15840"/>
                  <w:pgMar w:top="1080" w:right="1080" w:bottom="1080" w:left="1080"/>
                </w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()

        val file = File(context.cacheDir, "test13_mixed_orient.docx")
        ZipOutputStream(file.outputStream()).use { zos ->
            fun put(path: String, text: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put("word/document.xml", docXml)
            put("word/_rels/document.xml.rels", relsXml)
            put("word/header1.xml", header1Xml)
            put("word/header2.xml", header2Xml)
        }

        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        assertEquals(3, layout.pages.size)
        val p1 = layout.pages[0]
        val p2 = layout.pages[1]
        val p3 = layout.pages[2]

        // Page 1: Portrait A4, 36pt margins
        assertTrue(p1.pageHeightPt > p1.pageWidthPt)
        assertEquals(36f, p1.marginLeftPt, 0.5f)
        // Page 2: Landscape A4, 72pt margins
        assertTrue(p2.pageWidthPt > p2.pageHeightPt)
        assertEquals(72f, p2.marginLeftPt, 0.5f)
        // Page 3: Portrait Letter (612 x 792 pt), 54pt margins
        assertEquals(612f, p3.pageWidthPt, 1f)
        assertEquals(792f, p3.pageHeightPt, 1f)
        assertEquals(54f, p3.marginLeftPt, 0.5f)

        val bmp1 = WordPageRenderer.renderPage("t13", layout, 0, 1.0f)!!
        val bmp2 = WordPageRenderer.renderPage("t13", layout, 1, 1.0f)!!
        val bmp3 = WordPageRenderer.renderPage("t13", layout, 2, 1.0f)!!
        assertTrue(bmp1.height > bmp1.width)
        assertTrue(bmp2.width > bmp2.height)
        assertTrue(bmp3.height > bmp3.width)
    }

    @Test
    fun test14_sectionBreaksContinuousEvenOddAndColumns() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Section 1 top paragraph</w:t></w:r></w:p>
                <w:p>
                  <w:pPr>
                    <w:sectPr>
                      <w:pgSz w:w="11906" w:h="16838"/>
                      <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/>
                    </w:sectPr>
                  </w:pPr>
                </w:p>
                <w:p><w:r><w:t>Continuous 2-column section on same page</w:t></w:r></w:p>
                <w:p>
                  <w:pPr>
                    <w:sectPr>
                      <w:type w:val="continuous"/>
                      <w:cols w:num="2"/>
                      <w:pgSz w:w="11906" w:h="16838"/>
                      <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/>
                    </w:sectPr>
                  </w:pPr>
                </w:p>
                <w:p><w:r><w:t>Odd page section</w:t></w:r></w:p>
                <w:sectPr>
                  <w:type w:val="oddPage"/>
                  <w:pgSz w:w="11906" w:h="16838"/>
                  <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/>
                </w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val file = createDocxFile("test14_section_breaks", docXml)
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        // Page 0 holds Section 1 + Continuous Section 2
        assertTrue(layout.pages[0].searchableText.contains("Section 1 top paragraph"))
        assertTrue(layout.pages[0].searchableText.contains("Continuous 2-column section"))
        // Odd page section starts on an odd 1-based page number (page index 2 => Page 3, with blank Page 2)
        assertEquals(3, layout.pages.size)
        assertTrue(layout.pages[2].searchableText.contains("Odd page section"))
    }

    @Test
    fun test15_multiPageTableWithRepeatingHeaders() = runBlocking {
        val sb = StringBuilder()
        sb.append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
        sb.append("""<w:tbl><w:tblGrid><w:gridCol w:w="4320"/><w:gridCol w:w="4320"/></w:tblGrid>""")
        sb.append("""<w:tr><w:trPr><w:tblHeader/></w:trPr>""")
        sb.append("""<w:tc><w:p><w:r><w:b/><w:t>Header Col A</w:t></w:r></w:p></w:tc>""")
        sb.append("""<w:tc><w:p><w:r><w:b/><w:t>Header Col B</w:t></w:r></w:p></w:tc></w:tr>""")
        repeat(45) { idx ->
            sb.append("""<w:tr><w:tc><w:p><w:r><w:t>Row ${idx + 1} A</w:t></w:r></w:p></w:tc>""")
            sb.append("""<w:tc><w:p><w:r><w:t>Row ${idx + 1} B</w:t></w:r></w:p></w:tc></w:tr>""")
        }
        sb.append("""</w:tbl><w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body></w:document>""")

        val file = createDocxFile("test15_repeat_headers", sb.toString())
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        assertTrue("Expected multi-page table, got ${layout.pages.size} pages", layout.pages.size >= 2)
        layout.pages.forEachIndexed { pageIdx, page ->
            val tbl = page.elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Table>().firstOrNull()
            assertNotNull("Expected table on page $pageIdx", tbl)
            tbl!!
            // Repeating header row (rowIndex == 0) must be present at the top of every page
            assertTrue("Expected repeated header row on page $pageIdx", tbl.cells.any { it.rowIndex == 0 })
            // Must not overflow bottom margin
            assertTrue("Table overflowed page $pageIdx bottom", tbl.yPt + tbl.heightPt <= page.pageHeightPt - page.marginBottomPt + 2f)
            assertNotNull(WordPageRenderer.renderPage("t15", layout, pageIdx, 1.0f))
        }
    }

    @Test
    fun test16_nestedTableCustomWidthsAlignmentAndBorders() = runBlocking {
        // 100pt = 2000 twips, 220pt = 4400 twips
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr>
                    <w:jc w:val="center"/>
                    <w:tblCellSpacing w:w="40"/>
                    <w:tblBorders>
                      <w:top w:val="double" w:sz="12" w:color="1D4ED8"/>
                      <w:bottom w:val="dashed" w:sz="8" w:color="1D4ED8"/>
                    </w:tblBorders>
                  </w:tblPr>
                  <w:tblGrid><w:gridCol w:w="2000"/><w:gridCol w:w="4400"/></w:tblGrid>
                  <w:tr>
                    <w:tc>
                      <w:tcPr><w:vAlign w:val="center"/><w:tcMar><w:left w:w="200"/><w:right w:w="200"/></w:tcMar></w:tcPr>
                      <w:p><w:r><w:t>Narrow</w:t></w:r></w:p>
                    </w:tc>
                    <w:tc>
                      <w:tcPr><w:vAlign w:val="bottom"/></w:tcPr>
                      <w:p><w:r><w:t>Parent Cell</w:t></w:r></w:p>
                      <w:tbl>
                        <w:tblGrid><w:gridCol w:w="1800"/><w:gridCol w:w="1800"/></w:tblGrid>
                        <w:tr>
                          <w:tc><w:p><w:r><w:t>Nested 1</w:t></w:r></w:p></w:tc>
                          <w:tc><w:p><w:r><w:t>Nested 2</w:t></w:r></w:p></w:tc>
                        </w:tr>
                      </w:tbl>
                    </w:tc>
                  </w:tr>
                </w:tbl>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
        val file = createDocxFile("test16_nested_table", docXml)
        val model = DocxParser.parse(file).getOrThrow()
        val layout = WordLayoutEngine.layout(model)

        val tbl = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Table>().first()
        // Centered table starts to the right of left margin
        assertTrue(tbl.xPt > layout.marginLeftPt)
        val col0 = tbl.cells.first { it.colIndex == 0 }
        val col1 = tbl.cells.first { it.colIndex == 1 }
        // Preserves custom 100pt vs 220pt column widths
        assertEquals(100f, col0.widthPt, 1f)
        assertEquals(220f, col1.widthPt, 1f)
        // Nested table laid out inside col1 bounds
        assertEquals(1, col1.nestedTables.size)
        val nested = col1.nestedTables[0]
        assertTrue(nested.xPt >= col1.xPt)
        assertTrue(nested.xPt + nested.widthPt <= col1.xPt + col1.widthPt + 1f)

        val bmp = WordPageRenderer.renderPage("t16", layout, 0, 1.5f)
        assertNotNull(bmp)
    }
}
