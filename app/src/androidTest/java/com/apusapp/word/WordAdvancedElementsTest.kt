package com.apusapp.word

import android.graphics.Bitmap
import android.graphics.Color
import android.text.Spanned
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class WordAdvancedElementsTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun createDocxFixture(
        name: String,
        entries: Map<String, String>
    ): File {
        val file = File(context.cacheDir, "$name.docx")
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (path, content) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }

    private fun hasPixelMatching(
        bmp: Bitmap,
        x0: Int,
        y0: Int,
        w: Int,
        h: Int,
        predicate: (Int) -> Boolean
    ): Boolean {
        val startX = x0.coerceIn(0, bmp.width - 1)
        val startY = y0.coerceIn(0, bmp.height - 1)
        val endX = (x0 + w).coerceIn(startX + 1, bmp.width)
        val endY = (y0 + h).coerceIn(startY + 1, bmp.height)
        for (py in startY until endY step 2) {
            for (px in startX until endX step 2) {
                if (predicate(bmp.getPixel(px, py))) return true
            }
        }
        return false
    }

    @Test
    fun embeddedCharts_columnAndPie_parseLayoutAndRenderWithColors() = runBlocking {
        // 360 pt = 4572000 EMU, 200 pt = 2540000 EMU
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p><w:r><w:t>Sales Overview</w:t></w:r></w:p>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline>
                        <wp:extent cx="4572000" cy="2540000"/>
                        <a:graphic>
                          <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
                            <c:chart r:id="rIdChart1"/>
                          </a:graphicData>
                        </a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline>
                        <wp:extent cx="3810000" cy="2286000"/>
                        <a:graphic>
                          <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
                            <c:chart r:id="rIdChart2"/>
                          </a:graphicData>
                        </a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdChart1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="charts/chart1.xml"/>
              <Relationship Id="rIdChart2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="charts/chart2.xml"/>
            </Relationships>
        """.trimIndent()

        val chart1Xml = """
            <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                          xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <c:chart>
                <c:title><c:tx><c:rich><a:p><a:r><a:t>Quarterly Sales</a:t></a:r></a:p></c:rich></c:tx></c:title>
                <c:plotArea>
                  <c:barChart>
                    <c:barDir val="col"/>
                    <c:grouping val="clustered"/>
                    <c:ser>
                      <c:tx><c:v>North</c:v></c:tx>
                      <c:spPr><a:solidFill><a:srgbClr val="FF5722"/></a:solidFill></c:spPr>
                      <c:cat><c:strRef><c:strCache><c:pt idx="0"><c:v>Q1</c:v></c:pt><c:pt idx="1"><c:v>Q2</c:v></c:pt></c:strCache></c:strRef></c:cat>
                      <c:val><c:numRef><c:numCache><c:pt idx="0"><c:v>120</c:v></c:pt><c:pt idx="1"><c:v>180</c:v></c:pt></c:numCache></c:numRef></c:val>
                    </c:ser>
                  </c:barChart>
                </c:plotArea>
                <c:legend><c:legendPos val="b"/></c:legend>
              </c:chart>
            </c:chartSpace>
        """.trimIndent()

        val chart2Xml = """
            <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                          xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <c:chart>
                <c:title><c:tx><c:rich><a:p><a:r><a:t>Market Share</a:t></a:r></a:p></c:rich></c:tx></c:title>
                <c:plotArea>
                  <c:pieChart>
                    <c:ser>
                      <c:tx><c:v>Share</c:v></c:tx>
                      <c:cat><c:strRef><c:strCache><c:pt idx="0"><c:v>A</c:v></c:pt><c:pt idx="1"><c:v>B</c:v></c:pt></c:strCache></c:strRef></c:cat>
                      <c:val><c:numRef><c:numCache><c:pt idx="0"><c:v>60</c:v></c:pt><c:pt idx="1"><c:v>40</c:v></c:pt></c:numCache></c:numRef></c:val>
                    </c:ser>
                    <c:dLbls><c:showPercent val="1"/></c:dLbls>
                  </c:pieChart>
                </c:plotArea>
                <c:legend><c:legendPos val="r"/></c:legend>
              </c:chart>
            </c:chartSpace>
        """.trimIndent()

        val file = createDocxFixture(
            "test_charts",
            mapOf(
                "word/document.xml" to docXml,
                "word/_rels/document.xml.rels" to relsXml,
                "word/charts/chart1.xml" to chart1Xml,
                "word/charts/chart2.xml" to chart2Xml
            )
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        val charts = model.blocks.filterIsInstance<WordBlock.Chart>()
        assertEquals(2, charts.size)
        assertEquals(WordChartType.COLUMN, charts[0].chartData.type)
        assertEquals("Quarterly Sales", charts[0].chartData.title)
        assertEquals(360f, charts[0].widthPt, 1f)
        assertEquals(200f, charts[0].heightPt, 1f)
        assertEquals(WordChartType.PIE, charts[1].chartData.type)
        assertEquals(WordLegendPosition.RIGHT, charts[1].chartData.legendPosition)

        val layout = WordLayoutEngine.layout(model)
        val laidOutCharts = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Chart>()
        assertEquals(2, laidOutCharts.size)

        val bmp = WordPageRenderer.renderPage("charts_test", layout, 0, 1.0f)!!
        val c0 = laidOutCharts[0]
        // Verify series color #FF5722 is rendered inside the column chart bounds
        val hasOrangeBar = hasPixelMatching(bmp, c0.xPt.toInt(), c0.yPt.toInt(), c0.widthPt.toInt(), c0.heightPt.toInt()) { px ->
            Color.red(px) > 220 && Color.green(px) in 60..115 && Color.blue(px) < 60
        }
        assertTrue("Expected #FF5722 bar pixels inside chart 1", hasOrangeBar)
    }

    @Test
    fun ommlEquations_displayAndInline_parseMeasureAndRender() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p>
                  <w:r><w:t>Inline equation: </w:t></w:r>
                  <m:oMath>
                    <m:sSup><m:e><m:r><m:t>x</m:t></m:r></m:e><m:sup><m:r><m:t>2</m:t></m:r></m:sup></m:sSup>
                    <m:r><m:t>+</m:t></m:r>
                    <m:f><m:num><m:r><m:t>a</m:t></m:r></m:num><m:den><m:r><m:t>b</m:t></m:r></m:den></m:f>
                  </m:oMath>
                  <w:r><w:t> in text.</w:t></w:r>
                </w:p>
                <w:p>
                  <m:oMathPara>
                    <m:oMathParaPr><m:jc m:val="center"/></m:oMathParaPr>
                    <m:oMath>
                      <m:nary>
                        <m:naryPr><m:chr m:val="∑"/></m:naryPr>
                        <m:sub><m:r><m:t>i=1</m:t></m:r></m:sub>
                        <m:sup><m:r><m:t>n</m:t></m:r></m:sup>
                        <m:e><m:rad><m:e><m:r><m:t>i</m:t></m:r></m:e></m:rad></m:e>
                      </m:nary>
                    </m:oMath>
                  </m:oMathPara>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val file = createDocxFixture("test_omml", mapOf("word/document.xml" to docXml))
        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()

        val paras = model.blocks.filterIsInstance<WordBlock.Paragraph>()
        assertEquals(1, paras.size)
        assertTrue(paras[0].runs.any { it.inlineMath != null })

        val mathBlocks = model.blocks.filterIsInstance<WordBlock.MathBlock>()
        assertEquals(1, mathBlocks.size)
        assertEquals(WordAlignment.CENTER, mathBlocks[0].alignment)

        val layout = WordLayoutEngine.layout(model)
        val laidOutParas = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.Paragraph>()
        val spanned = laidOutParas[0].staticLayout.text as Spanned
        val mathSpans = spanned.getSpans(0, spanned.length, OmmlReplacementSpan::class.java)
        assertEquals(1, mathSpans.size)

        val laidOutMath = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.MathBlock>()
        assertEquals(1, laidOutMath.size)
        assertTrue(laidOutMath[0].widthPt > 10f && laidOutMath[0].heightPt > 12f)

        val bmp = WordPageRenderer.renderPage("omml_test", layout, 0, 1.5f)!!
        val mb = laidOutMath[0]
        val hasInk = hasPixelMatching(
            bmp,
            (mb.xPt * 1.5f).toInt(),
            (mb.yPt * 1.5f).toInt(),
            (mb.widthPt * 1.5f).toInt().coerceAtLeast(10),
            (mb.heightPt * 1.5f).toInt().coerceAtLeast(10)
        ) { px -> Color.red(px) < 200 || Color.green(px) < 200 || Color.blue(px) < 200 }
        assertTrue("Expected rendered pixels in MathBlock bounds", hasInk)
    }

    @Test
    fun smartArtDiagram_parsesNodesLayoutAndRenders() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline>
                        <wp:extent cx="4572000" cy="2286000"/>
                        <a:graphic>
                          <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/diagram">
                            <dgm:relIds r:dm="rIdDm1" r:lo="rIdLo1" r:cs="rIdCs1"/>
                          </a:graphicData>
                        </a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdDm1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/diagramData" Target="diagrams/data1.xml"/>
              <Relationship Id="rIdLo1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/diagramLayout" Target="diagrams/layout1.xml"/>
              <Relationship Id="rIdCs1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/diagramColors" Target="diagrams/colors1.xml"/>
            </Relationships>
        """.trimIndent()

        val dataXml = """
            <dgm:dataModel xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <dgm:ptLst>
                <dgm:pt modelId="0" type="doc"/>
                <dgm:pt modelId="1" type="node"><dgm:t><a:p><a:r><a:t>Design</a:t></a:r></a:p></dgm:t></dgm:pt>
                <dgm:pt modelId="2" type="node"><dgm:t><a:p><a:r><a:t>Build</a:t></a:r></a:p></dgm:t></dgm:pt>
                <dgm:pt modelId="3" type="node"><dgm:t><a:p><a:r><a:t>Verify</a:t></a:r></a:p></dgm:t></dgm:pt>
              </dgm:ptLst>
              <dgm:cxnLst>
                <dgm:cxn modelId="10" type="parOf" srcId="0" destId="1"/>
                <dgm:cxn modelId="11" type="parOf" srcId="0" destId="2"/>
                <dgm:cxn modelId="12" type="parOf" srcId="0" destId="3"/>
              </dgm:cxnLst>
            </dgm:dataModel>
        """.trimIndent()

        val layoutXml = """
            <dgm:layoutDef xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram"
                           uniqueId="urn:microsoft.com/office/officeart/2005/8/layout/process1">
              <dgm:catLst><dgm:cat type="process"/></dgm:catLst>
            </dgm:layoutDef>
        """.trimIndent()

        val colorsXml = """
            <dgm:colorsDef xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <dgm:styleLbl name="node0">
                <dgm:fillClrLst><a:srgbClr val="10B981"/></dgm:fillClrLst>
              </dgm:styleLbl>
            </dgm:colorsDef>
        """.trimIndent()

        val file = createDocxFixture(
            "test_smartart",
            mapOf(
                "word/document.xml" to docXml,
                "word/_rels/document.xml.rels" to relsXml,
                "word/diagrams/data1.xml" to dataXml,
                "word/diagrams/layout1.xml" to layoutXml,
                "word/diagrams/colors1.xml" to colorsXml
            )
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        val smartArts = model.blocks.filterIsInstance<WordBlock.SmartArt>()
        assertEquals(1, smartArts.size)
        assertEquals(SmartArtLayoutType.PROCESS, smartArts[0].smartArtData.layoutType)
        assertEquals(listOf("Design", "Build", "Verify"), smartArts[0].smartArtData.nodes.map { it.text })

        val layout = WordLayoutEngine.layout(model)
        val laidOut = layout.pages[0].elements.filterIsInstance<WordLayoutEngine.LaidOutElement.SmartArt>()
        assertEquals(1, laidOut.size)

        val bmp = WordPageRenderer.renderPage("smartart_test", layout, 0, 1.0f)!!
        val sa = laidOut[0]
        val hasGreenNode = hasPixelMatching(bmp, sa.xPt.toInt(), sa.yPt.toInt(), sa.widthPt.toInt(), sa.heightPt.toInt()) { px ->
            Color.green(px) > 150 && Color.red(px) < 80
        }
        assertTrue("Expected #10B981 SmartArt node pixels", hasGreenNode)
    }

    @Test
    fun unsupportedElements_renderSafeFallbackWithoutDroppingContent() = runBlocking {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline>
                        <wp:extent cx="3810000" cy="1270000"/>
                        <a:graphic>
                          <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/3dmodel"/>
                        </a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline>
                        <wp:extent cx="3810000" cy="1905000"/>
                        <a:graphic>
                          <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
                            <c:chart r:id="rIdRadar"/>
                          </a:graphicData>
                        </a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val relsXml = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdRadar" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="charts/radar.xml"/>
            </Relationships>
        """.trimIndent()

        val radarXml = """
            <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                          xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <c:chart>
                <c:title><c:tx><c:rich><a:p><a:r><a:t>Radar Metrics</a:t></a:r></a:p></c:rich></c:tx></c:title>
                <c:plotArea><c:radarChart/></c:plotArea>
              </c:chart>
            </c:chartSpace>
        """.trimIndent()

        val file = createDocxFixture(
            "test_unsupported_fallback",
            mapOf(
                "word/document.xml" to docXml,
                "word/_rels/document.xml.rels" to relsXml,
                "word/charts/radar.xml" to radarXml
            )
        )

        val model = WordDocumentRepository.loadWordDocument(file, context.cacheDir).getOrThrow()
        val fallbacks = model.blocks.filterIsInstance<WordBlock.Fallback>()
        val charts = model.blocks.filterIsInstance<WordBlock.Chart>()
        assertEquals(1, fallbacks.size)
        assertEquals(1, charts.size)
        assertEquals(WordChartType.UNSUPPORTED, charts[0].chartData.type)

        val layout = WordLayoutEngine.layout(model)
        val bmp = WordPageRenderer.renderPage("fallback_test", layout, 0, 1.0f)
        assertNotNull(bmp)
    }
}
