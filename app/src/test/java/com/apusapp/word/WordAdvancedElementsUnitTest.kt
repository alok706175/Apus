package com.apusapp.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordAdvancedElementsUnitTest {

    @Test
    fun ommlNode_toPlainText_formatsFractionsScriptsRadicalsAndNary() {
        val frac = OmmlNode.Fraction(
            numerator = OmmlNode.Run("a+b"),
            denominator = OmmlNode.Superscript(OmmlNode.Run("x"), OmmlNode.Run("2"))
        )
        assertEquals("(a+b)/(x^(2))", frac.toPlainText())

        val rad = OmmlNode.Radical(
            radicand = OmmlNode.Subscript(OmmlNode.Run("y"), OmmlNode.Run("i")),
            degree = OmmlNode.Run("3")
        )
        assertEquals("root(3, y_(i))", rad.toPlainText())

        val sum = OmmlNode.Nary(
            operator = "∑",
            sub = OmmlNode.Run("i=1"),
            sup = OmmlNode.Run("n"),
            body = OmmlNode.Run("i")
        )
        assertEquals("∑_(i=1)^(n)(i)", sum.toPlainText())
    }

    @Test
    fun wordDocumentModel_plainText_includesChartMathSmartArtAndFallback() {
        val doc = WordDocumentModel(
            title = "Advanced",
            blocks = listOf(
                WordBlock.Chart(
                    chartData = WordChartData(
                        type = WordChartType.COLUMN,
                        title = "Quarterly Revenue",
                        series = listOf(WordChartSeries(name = "2026", values = listOf(10.0, 20.0)))
                    )
                ),
                WordBlock.MathBlock(
                    omml = OmmlNode.Fraction(OmmlNode.Run("1"), OmmlNode.Run("2"))
                ),
                WordBlock.SmartArt(
                    smartArtData = WordSmartArtData(
                        layoutType = SmartArtLayoutType.PROCESS,
                        nodes = listOf(
                            SmartArtNode("1", "Plan"),
                            SmartArtNode("2", "Build")
                        )
                    )
                ),
                WordBlock.Fallback(title = "Unsupported Graphic", detail = "3dmodel")
            )
        )

        val text = doc.plainText()
        assertTrue(text.contains("Quarterly Revenue"))
        assertTrue(text.contains("2026: 10.0, 20.0"))
        assertTrue(text.contains("(1)/(2)"))
        assertTrue(text.contains("Plan | Build"))
        assertTrue(text.contains("[Unsupported Graphic: 3dmodel]"))
    }
}
