package com.apusapp.word

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.style.ReplacementSpan
import org.xmlpull.v1.XmlPullParser
import kotlin.math.max
import kotlin.math.roundToInt

object WordOmmlParser {

    /**
     * Parses an `<m:oMathPara>` element (consuming through `</m:oMathPara>`).
     * Returns the list of `<m:oMath>` nodes and optional alignment.
     */
    fun parseOMathPara(parser: XmlPullParser): Pair<List<OmmlNode>, WordAlignment?> {
        val equations = mutableListOf<OmmlNode>()
        var alignment: WordAlignment? = null
        var depth = 1

        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "jc" -> {
                            alignment = when (parser.attr("val")?.lowercase()) {
                                "left" -> WordAlignment.LEFT
                                "right" -> WordAlignment.RIGHT
                                "center", "centergroup" -> WordAlignment.CENTER
                                else -> WordAlignment.CENTER
                            }
                        }
                        "oMath" -> {
                            equations.add(parseOMath(parser))
                            depth-- // parseOMath consumes </m:oMath>
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return equations to alignment
    }

    /**
     * Parses an `<m:oMath>` element (consuming through `</m:oMath>`).
     */
    fun parseOMath(parser: XmlPullParser): OmmlNode {
        val children = parseSequenceUntilEnd(parser, "oMath")
        return if (children.size == 1) children[0] else OmmlNode.Sequence(children)
    }

    private fun parseSequenceUntilEnd(parser: XmlPullParser, endTag: String): List<OmmlNode> {
        val children = mutableListOf<OmmlNode>()
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    val tag = parser.localNameCompat()
                    if (tag.endsWith("Pr")) {
                        skipElement(parser)
                        depth--
                    } else {
                        val node = parseMathElement(parser, tag)
                        depth-- // parseMathElement consumes closing tag
                        if (node != null) children.add(node)
                    }
                }
                XmlPullParser.END_TAG -> {
                    depth--
                    if (depth == 0 && parser.localNameCompat() == endTag) break
                }
            }
        }
        return children
    }

    private fun parseContainerNode(parser: XmlPullParser, tag: String): OmmlNode {
        val children = parseSequenceUntilEnd(parser, tag)
        return when {
            children.isEmpty() -> OmmlNode.Run("", OmmlMathStyle.PLAIN)
            children.size == 1 -> children[0]
            else -> OmmlNode.Sequence(children)
        }
    }

    private fun parseMathElement(parser: XmlPullParser, tag: String): OmmlNode? {
        return when (tag) {
            "r" -> parseMathRun(parser)
            "f" -> parseFraction(parser)
            "sSup" -> parseSuperscript(parser)
            "sSub" -> parseSubscript(parser)
            "sSubSup" -> parseSubSuperscript(parser)
            "rad" -> parseRadical(parser)
            "nary" -> parseNary(parser)
            "d" -> parseDelimiter(parser)
            "func" -> parseFunction(parser)
            "acc" -> parseAccent(parser)
            "limLow" -> parseLimit(parser, isUpper = false)
            "limUpp" -> parseLimit(parser, isUpper = true)
            "m" -> parseMatrix(parser)
            "eqArr" -> parseEquationArray(parser)
            "box", "borderBox", "groupChr", "phant" -> parseWrapper(parser, tag)
            else -> {
                val txt = collectNestedText(parser)
                if (txt.isNotBlank()) OmmlNode.Fallback(txt) else null
            }
        }
    }

    private fun parseMathRun(parser: XmlPullParser): OmmlNode {
        var style = OmmlMathStyle.ITALIC
        val textSb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "sty" -> {
                            style = when (parser.attr("val")?.lowercase()) {
                                "p" -> OmmlMathStyle.PLAIN
                                "b" -> OmmlMathStyle.BOLD
                                "bi" -> OmmlMathStyle.BOLD_ITALIC
                                else -> OmmlMathStyle.ITALIC
                            }
                        }
                        "t" -> {
                            textSb.append(parser.nextText())
                            depth-- // nextText consumes </m:t> or </w:t>
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Run(textSb.toString(), style)
    }

    private fun parseFraction(parser: XmlPullParser): OmmlNode {
        var num: OmmlNode = OmmlNode.Run("")
        var den: OmmlNode = OmmlNode.Run("")
        var hasBar = true
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "type" -> if (parser.attr("val").equals("noBar", ignoreCase = true)) hasBar = false
                        "num" -> {
                            num = parseContainerNode(parser, "num")
                            depth--
                        }
                        "den" -> {
                            den = parseContainerNode(parser, "den")
                            depth--
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Fraction(num, den, hasBar)
    }

    private fun parseSuperscript(parser: XmlPullParser): OmmlNode {
        var base: OmmlNode = OmmlNode.Run("")
        var sup: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "e" -> { base = parseContainerNode(parser, "e"); depth-- }
                        "sup" -> { sup = parseContainerNode(parser, "sup"); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Superscript(base, sup)
    }

    private fun parseSubscript(parser: XmlPullParser): OmmlNode {
        var base: OmmlNode = OmmlNode.Run("")
        var sub: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "e" -> { base = parseContainerNode(parser, "e"); depth-- }
                        "sub" -> { sub = parseContainerNode(parser, "sub"); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Subscript(base, sub)
    }

    private fun parseSubSuperscript(parser: XmlPullParser): OmmlNode {
        var base: OmmlNode = OmmlNode.Run("")
        var sub: OmmlNode = OmmlNode.Run("")
        var sup: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "e" -> { base = parseContainerNode(parser, "e"); depth-- }
                        "sub" -> { sub = parseContainerNode(parser, "sub"); depth-- }
                        "sup" -> { sup = parseContainerNode(parser, "sup"); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.SubSuperscript(base, sub, sup)
    }

    private fun parseRadical(parser: XmlPullParser): OmmlNode {
        var deg: OmmlNode? = null
        var rad: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "deg" -> {
                            val parsed = parseContainerNode(parser, "deg")
                            if (parsed.toPlainText().isNotBlank()) deg = parsed
                            depth--
                        }
                        "e" -> { rad = parseContainerNode(parser, "e"); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Radical(rad, deg)
    }

    private fun parseNary(parser: XmlPullParser): OmmlNode {
        var chr = "∑"
        var sub: OmmlNode? = null
        var sup: OmmlNode? = null
        var body: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "chr" -> parser.attr("val")?.takeIf { it.isNotEmpty() }?.let { chr = it }
                        "sub" -> {
                            val p = parseContainerNode(parser, "sub")
                            if (p.toPlainText().isNotBlank()) sub = p
                            depth--
                        }
                        "sup" -> {
                            val p = parseContainerNode(parser, "sup")
                            if (p.toPlainText().isNotBlank()) sup = p
                            depth--
                        }
                        "e" -> { body = parseContainerNode(parser, "e"); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Nary(chr, sub, sup, body)
    }

    private fun parseDelimiter(parser: XmlPullParser): OmmlNode {
        var begChr = "("
        var endChr = ")"
        val elements = mutableListOf<OmmlNode>()
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "begChr" -> begChr = parser.attr("val") ?: "("
                        "endChr" -> endChr = parser.attr("val") ?: ")"
                        "e" -> { elements.add(parseContainerNode(parser, "e")); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Delimiter(begChr, endChr, elements)
    }

    private fun parseFunction(parser: XmlPullParser): OmmlNode {
        var fName: OmmlNode = OmmlNode.Run("", OmmlMathStyle.PLAIN)
        var arg: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "fName" -> { fName = parseContainerNode(parser, "fName"); depth-- }
                        "e" -> { arg = parseContainerNode(parser, "e"); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Function(fName, arg)
    }

    private fun parseAccent(parser: XmlPullParser): OmmlNode {
        var chr = "^"
        var base: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "chr" -> parser.attr("val")?.takeIf { it.isNotEmpty() }?.let { chr = it }
                        "e" -> { base = parseContainerNode(parser, "e"); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Accent(base, chr)
    }

    private fun parseLimit(parser: XmlPullParser, isUpper: Boolean): OmmlNode {
        var base: OmmlNode = OmmlNode.Run("")
        var lim: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "e" -> { base = parseContainerNode(parser, "e"); depth-- }
                        "lim" -> { lim = parseContainerNode(parser, "lim"); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Limit(base, lim, isUpper)
    }

    private fun parseMatrix(parser: XmlPullParser): OmmlNode {
        val rows = mutableListOf<List<OmmlNode>>()
        var curRow: MutableList<OmmlNode>? = null
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.localNameCompat()) {
                        "mr" -> curRow = mutableListOf()
                        "e" -> {
                            curRow?.add(parseContainerNode(parser, "e"))
                            depth--
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.localNameCompat() == "mr") {
                        curRow?.let { rows.add(it) }
                        curRow = null
                    }
                    depth--
                }
            }
        }
        return OmmlNode.Matrix(rows)
    }

    private fun parseEquationArray(parser: XmlPullParser): OmmlNode {
        val rows = mutableListOf<List<OmmlNode>>()
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (parser.localNameCompat() == "e") {
                        rows.add(listOf(parseContainerNode(parser, "e")))
                        depth--
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return OmmlNode.Matrix(rows)
    }

    private fun parseWrapper(parser: XmlPullParser, tag: String): OmmlNode {
        var inner: OmmlNode = OmmlNode.Run("")
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (parser.localNameCompat() == "e") {
                        inner = parseContainerNode(parser, "e")
                        depth--
                    }
                }
                XmlPullParser.END_TAG -> {
                    depth--
                    if (depth == 0 && parser.localNameCompat() == tag) break
                }
            }
        }
        return inner
    }

    private fun collectNestedText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (parser.localNameCompat() == "t") {
                        sb.append(parser.nextText())
                        depth--
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return sb.toString()
    }

    private fun skipElement(parser: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            val ev = parser.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            when (ev) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
            }
        }
    }

    private fun XmlPullParser.localNameCompat(): String = name?.substringAfter(':') ?: ""

    private fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) {
            if (getAttributeName(i).substringAfter(':') == localName) return getAttributeValue(i)
        }
        return null
    }
}

/**
 * 2D layout & rendering engine for OMML equations.
 */
object WordMathRenderer {

    sealed class MeasuredBox {
        abstract val widthPt: Float
        abstract val ascentPt: Float  // positive distance above baseline
        abstract val descentPt: Float // positive distance below baseline
        val heightPt: Float get() = ascentPt + descentPt

        data class TextBox(
            val text: String,
            val paint: Paint,
            override val widthPt: Float,
            override val ascentPt: Float,
            override val descentPt: Float
        ) : MeasuredBox()

        data class RowBox(
            val children: List<PositionedChild>,
            override val widthPt: Float,
            override val ascentPt: Float,
            override val descentPt: Float
        ) : MeasuredBox()

        data class FractionBox(
            val num: MeasuredBox,
            val den: MeasuredBox,
            val hasBar: Boolean,
            val barPaint: Paint,
            override val widthPt: Float,
            override val ascentPt: Float,
            override val descentPt: Float
        ) : MeasuredBox()

        data class RadicalBox(
            val radicand: MeasuredBox,
            val degree: MeasuredBox?,
            val strokePaint: Paint,
            val radicalWidthPt: Float,
            override val widthPt: Float,
            override val ascentPt: Float,
            override val descentPt: Float
        ) : MeasuredBox()

        data class MatrixBox(
            val rows: List<List<MeasuredBox>>,
            val colWidths: List<Float>,
            val rowAscents: List<Float>,
            val rowDescents: List<Float>,
            override val widthPt: Float,
            override val ascentPt: Float,
            override val descentPt: Float
        ) : MeasuredBox()
    }

    data class PositionedChild(
        val box: MeasuredBox,
        val dx: Float,
        val dyBaseline: Float // offset from parent baseline (negative = up, positive = down)
    )

    fun measure(
        node: OmmlNode,
        fontSizeSp: Float,
        baseTypeface: Typeface,
        colorInt: Int
    ): MeasuredBox {
        val sz = fontSizeSp.coerceIn(6f, 48f)
        return when (node) {
            is OmmlNode.Run -> measureText(node.text, node.style, sz, baseTypeface, colorInt)
            is OmmlNode.Fallback -> measureText(node.text, OmmlMathStyle.PLAIN, sz, baseTypeface, colorInt)
            is OmmlNode.Sequence -> {
                var x = 0f
                var maxAsc = sz * 0.8f
                var maxDesc = sz * 0.2f
                val children = node.children.map { child ->
                    val m = measure(child, sz, baseTypeface, colorInt)
                    maxAsc = max(maxAsc, m.ascentPt)
                    maxDesc = max(maxDesc, m.descentPt)
                    PositionedChild(m, x, 0f).also { x += m.widthPt + 0.6f }
                }
                MeasuredBox.RowBox(children, max(x, 2f), maxAsc, maxDesc)
            }
            is OmmlNode.Fraction -> {
                val subSz = (sz * 0.82f).coerceAtLeast(6f)
                val numM = measure(node.numerator, subSz, baseTypeface, colorInt)
                val denM = measure(node.denominator, subSz, baseTypeface, colorInt)
                val w = max(numM.widthPt, denM.widthPt) + 6f
                val axisOffset = sz * 0.3f
                val gap = 2.5f
                val asc = axisOffset + gap + numM.heightPt
                val desc = max(0f, gap + denM.heightPt - axisOffset)
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colorInt
                    strokeWidth = (sz * 0.065f).coerceIn(0.6f, 1.8f)
                }
                MeasuredBox.FractionBox(numM, denM, node.hasBar, barPaint, w, asc, desc)
            }
            is OmmlNode.Superscript -> {
                val baseM = measure(node.base, sz, baseTypeface, colorInt)
                val supM = measure(node.sup, (sz * 0.68f).coerceAtLeast(5.5f), baseTypeface, colorInt)
                val supDy = -(baseM.ascentPt * 0.55f)
                val totalAsc = max(baseM.ascentPt, -supDy + supM.ascentPt)
                val totalDesc = max(baseM.descentPt, supDy + supM.descentPt)
                MeasuredBox.RowBox(
                    listOf(
                        PositionedChild(baseM, 0f, 0f),
                        PositionedChild(supM, baseM.widthPt + 1f, supDy)
                    ),
                    baseM.widthPt + 1f + supM.widthPt,
                    totalAsc,
                    totalDesc
                )
            }
            is OmmlNode.Subscript -> {
                val baseM = measure(node.base, sz, baseTypeface, colorInt)
                val subM = measure(node.sub, (sz * 0.68f).coerceAtLeast(5.5f), baseTypeface, colorInt)
                val subDy = baseM.descentPt + subM.ascentPt * 0.35f
                val totalAsc = max(baseM.ascentPt, -subDy + subM.ascentPt)
                val totalDesc = max(baseM.descentPt, subDy + subM.descentPt)
                MeasuredBox.RowBox(
                    listOf(
                        PositionedChild(baseM, 0f, 0f),
                        PositionedChild(subM, baseM.widthPt + 1f, subDy)
                    ),
                    baseM.widthPt + 1f + subM.widthPt,
                    totalAsc,
                    totalDesc
                )
            }
            is OmmlNode.SubSuperscript -> {
                val baseM = measure(node.base, sz, baseTypeface, colorInt)
                val scriptSz = (sz * 0.66f).coerceAtLeast(5.5f)
                val subM = measure(node.sub, scriptSz, baseTypeface, colorInt)
                val supM = measure(node.sup, scriptSz, baseTypeface, colorInt)
                val supDy = -(baseM.ascentPt * 0.55f)
                val subDy = baseM.descentPt + subM.ascentPt * 0.35f
                val scriptW = max(subM.widthPt, supM.widthPt)
                val totalAsc = max(baseM.ascentPt, -supDy + supM.ascentPt)
                val totalDesc = max(baseM.descentPt, subDy + subM.descentPt)
                MeasuredBox.RowBox(
                    listOf(
                        PositionedChild(baseM, 0f, 0f),
                        PositionedChild(supM, baseM.widthPt + 1f, supDy),
                        PositionedChild(subM, baseM.widthPt + 1f, subDy)
                    ),
                    baseM.widthPt + 1f + scriptW,
                    totalAsc,
                    totalDesc
                )
            }
            is OmmlNode.Radical -> {
                val radM = measure(node.radicand, sz, baseTypeface, colorInt)
                val degM = node.degree?.let { measure(it, (sz * 0.58f).coerceAtLeast(5f), baseTypeface, colorInt) }
                val radSymbolW = max(sz * 0.65f, (degM?.widthPt ?: 0f) + sz * 0.35f)
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colorInt
                    style = Paint.Style.STROKE
                    strokeWidth = (sz * 0.065f).coerceIn(0.6f, 1.8f)
                    strokeJoin = Paint.Join.MITER
                }
                val asc = max(radM.ascentPt + 3.5f, (degM?.heightPt ?: 0f) + sz * 0.3f)
                val desc = radM.descentPt + 1f
                MeasuredBox.RadicalBox(radM, degM, strokePaint, radSymbolW, radSymbolW + radM.widthPt + 3f, asc, desc)
            }
            is OmmlNode.Nary -> {
                val opM = measureText(node.operator, OmmlMathStyle.PLAIN, sz * 1.35f, baseTypeface, colorInt)
                val scriptSz = (sz * 0.65f).coerceAtLeast(5.5f)
                val subM = node.sub?.let { measure(it, scriptSz, baseTypeface, colorInt) }
                val supM = node.sup?.let { measure(it, scriptSz, baseTypeface, colorInt) }
                val bodyM = measure(node.body, sz, baseTypeface, colorInt)

                val opColW = maxOf(opM.widthPt, subM?.widthPt ?: 0f, supM?.widthPt ?: 0f)
                val children = mutableListOf<PositionedChild>()
                children.add(PositionedChild(opM, (opColW - opM.widthPt) / 2f, 0f))

                var maxAsc = max(opM.ascentPt, bodyM.ascentPt)
                var maxDesc = max(opM.descentPt, bodyM.descentPt)
                if (supM != null) {
                    val supDy = -(opM.ascentPt + supM.descentPt + 1.5f)
                    children.add(PositionedChild(supM, (opColW - supM.widthPt) / 2f, supDy))
                    maxAsc = max(maxAsc, -supDy + supM.ascentPt)
                }
                if (subM != null) {
                    val subDy = opM.descentPt + subM.ascentPt + 1.5f
                    children.add(PositionedChild(subM, (opColW - subM.widthPt) / 2f, subDy))
                    maxDesc = max(maxDesc, subDy + subM.descentPt)
                }
                children.add(PositionedChild(bodyM, opColW + 3f, 0f))
                MeasuredBox.RowBox(children, opColW + 3f + bodyM.widthPt, maxAsc, maxDesc)
            }
            is OmmlNode.Delimiter -> {
                val innerChildren = mutableListOf<MeasuredBox>()
                node.elements.forEachIndexed { idx, el ->
                    if (idx > 0) innerChildren.add(measureText(", ", OmmlMathStyle.PLAIN, sz, baseTypeface, colorInt))
                    innerChildren.add(measure(el, sz, baseTypeface, colorInt))
                }
                val contentAsc = innerChildren.maxOfOrNull { it.ascentPt } ?: (sz * 0.8f)
                val contentDesc = innerChildren.maxOfOrNull { it.descentPt } ?: (sz * 0.2f)
                val delimSz = max(sz, (contentAsc + contentDesc) * 0.92f)
                val openM = measureText(node.openChar, OmmlMathStyle.PLAIN, delimSz, baseTypeface, colorInt)
                val closeM = measureText(node.closeChar, OmmlMathStyle.PLAIN, delimSz, baseTypeface, colorInt)

                val placed = mutableListOf<PositionedChild>()
                var x = 0f
                val delimShift = ((contentAsc - contentDesc) - (openM.ascentPt - openM.descentPt)) * 0.5f
                placed.add(PositionedChild(openM, x, -delimShift))
                x += openM.widthPt + 1f
                for (c in innerChildren) {
                    placed.add(PositionedChild(c, x, 0f))
                    x += c.widthPt
                }
                placed.add(PositionedChild(closeM, x + 1f, -delimShift))
                x += 1f + closeM.widthPt
                MeasuredBox.RowBox(
                    placed,
                    x,
                    max(contentAsc, openM.ascentPt + delimShift),
                    max(contentDesc, openM.descentPt - delimShift)
                )
            }
            is OmmlNode.Function -> {
                val nameM = measure(node.name, sz, baseTypeface, colorInt)
                val spaceM = measureText(" ", OmmlMathStyle.PLAIN, sz, baseTypeface, colorInt)
                val argM = measure(node.argument, sz, baseTypeface, colorInt)
                MeasuredBox.RowBox(
                    listOf(
                        PositionedChild(nameM, 0f, 0f),
                        PositionedChild(spaceM, nameM.widthPt, 0f),
                        PositionedChild(argM, nameM.widthPt + spaceM.widthPt, 0f)
                    ),
                    nameM.widthPt + spaceM.widthPt + argM.widthPt,
                    max(nameM.ascentPt, argM.ascentPt),
                    max(nameM.descentPt, argM.descentPt)
                )
            }
            is OmmlNode.Accent -> {
                val baseM = measure(node.base, sz, baseTypeface, colorInt)
                val accM = measureText(node.accentChar, OmmlMathStyle.PLAIN, sz * 0.85f, baseTypeface, colorInt)
                val accDy = -(baseM.ascentPt + accM.descentPt * 0.2f)
                MeasuredBox.RowBox(
                    listOf(
                        PositionedChild(baseM, 0f, 0f),
                        PositionedChild(accM, ((baseM.widthPt - accM.widthPt) / 2f).coerceAtLeast(0f), accDy)
                    ),
                    max(baseM.widthPt, accM.widthPt),
                    max(baseM.ascentPt, -accDy + accM.ascentPt),
                    baseM.descentPt
                )
            }
            is OmmlNode.Limit -> {
                val baseM = measure(node.base, sz, baseTypeface, colorInt)
                val limM = measure(node.limit, (sz * 0.68f).coerceAtLeast(5.5f), baseTypeface, colorInt)
                val w = max(baseM.widthPt, limM.widthPt)
                val limDy = if (node.isUpper) -(baseM.ascentPt + limM.descentPt + 1f) else (baseM.descentPt + limM.ascentPt + 1f)
                MeasuredBox.RowBox(
                    listOf(
                        PositionedChild(baseM, (w - baseM.widthPt) / 2f, 0f),
                        PositionedChild(limM, (w - limM.widthPt) / 2f, limDy)
                    ),
                    w,
                    max(baseM.ascentPt, -limDy + limM.ascentPt),
                    max(baseM.descentPt, limDy + limM.descentPt)
                )
            }
            is OmmlNode.Matrix -> {
                if (node.rows.isEmpty()) return measureText("", OmmlMathStyle.PLAIN, sz, baseTypeface, colorInt)
                val numCols = node.rows.maxOf { it.size }.coerceAtLeast(1)
                val measuredRows = node.rows.map { r -> r.map { cell -> measure(cell, sz, baseTypeface, colorInt) } }
                val colWidths = (0 until numCols).map { c ->
                    measuredRows.maxOf { row -> row.getOrNull(c)?.widthPt ?: 0f }
                }
                val rowAscents = measuredRows.map { row -> row.maxOfOrNull { it.ascentPt } ?: (sz * 0.8f) }
                val rowDescents = measuredRows.map { row -> row.maxOfOrNull { it.descentPt } ?: (sz * 0.2f) }
                val colGap = 8f
                val rowGap = 4f
                val totalW = colWidths.sum() + colGap * (numCols - 1).coerceAtLeast(0)
                val totalH = rowAscents.sum() + rowDescents.sum() + rowGap * (measuredRows.size - 1).coerceAtLeast(0)
                MeasuredBox.MatrixBox(measuredRows, colWidths, rowAscents, rowDescents, totalW, totalH * 0.65f, totalH * 0.35f)
            }
        }
    }

    private fun measureText(
        text: String,
        style: OmmlMathStyle,
        fontSizeSp: Float,
        baseTypeface: Typeface,
        colorInt: Int
    ): MeasuredBox.TextBox {
        val isOperatorOrNum = text.isNotEmpty() && text.all { ch ->
            ch.isDigit() || ch in "+-=×÷±≠≤≥≈<>()[]{}|.,:;!?/∑∏∫√∞"
        }
        val tfStyle = when {
            style == OmmlMathStyle.BOLD -> Typeface.BOLD
            style == OmmlMathStyle.BOLD_ITALIC -> Typeface.BOLD_ITALIC
            style == OmmlMathStyle.PLAIN || isOperatorOrNum -> Typeface.NORMAL
            else -> Typeface.ITALIC
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSizeSp
            color = colorInt
            typeface = Typeface.create(baseTypeface, tfStyle)
        }
        val fm = paint.fontMetrics
        val w = paint.measureText(text)
        return MeasuredBox.TextBox(
            text = text,
            paint = paint,
            widthPt = w,
            ascentPt = (-fm.ascent).coerceAtLeast(fontSizeSp * 0.7f),
            descentPt = fm.descent.coerceAtLeast(fontSizeSp * 0.15f)
        )
    }

    fun draw(canvas: Canvas, box: MeasuredBox, xPt: Float, baselineY: Float) {
        when (box) {
            is MeasuredBox.TextBox -> {
                if (box.text.isNotEmpty()) {
                    canvas.drawText(box.text, xPt, baselineY, box.paint)
                }
            }
            is MeasuredBox.RowBox -> {
                for (child in box.children) {
                    draw(canvas, child.box, xPt + child.dx, baselineY + child.dyBaseline)
                }
            }
            is MeasuredBox.FractionBox -> {
                val barY = baselineY - box.barPaint.strokeWidth * 0.5f - (box.ascentPt - box.num.heightPt - 2.5f) * 0.5f
                val numX = xPt + (box.widthPt - box.num.widthPt) / 2f
                val numBaseline = barY - 2.5f - box.num.descentPt
                draw(canvas, box.num, numX, numBaseline)

                if (box.hasBar) {
                    canvas.drawLine(xPt + 1f, barY, xPt + box.widthPt - 1f, barY, box.barPaint)
                }

                val denX = xPt + (box.widthPt - box.den.widthPt) / 2f
                val denBaseline = barY + 2.5f + box.den.ascentPt
                draw(canvas, box.den, denX, denBaseline)
            }
            is MeasuredBox.RadicalBox -> {
                val topY = baselineY - box.ascentPt + 1.5f
                val botY = baselineY + box.descentPt - 1f
                val midY = (topY + botY) * 0.55f
                val radEndX = xPt + box.radicalWidthPt

                val path = Path().apply {
                    moveTo(xPt + 1f, midY)
                    lineTo(xPt + box.radicalWidthPt * 0.35f, midY)
                    lineTo(xPt + box.radicalWidthPt * 0.62f, botY)
                    lineTo(radEndX, topY)
                    lineTo(xPt + box.widthPt - 1f, topY)
                }
                canvas.drawPath(path, box.strokePaint)
                if (box.degree != null) {
                    draw(canvas, box.degree, xPt + 1f, midY - 2f)
                }
                draw(canvas, box.radicand, radEndX + 2f, baselineY)
            }
            is MeasuredBox.MatrixBox -> {
                var curTop = baselineY - box.ascentPt
                val colGap = 8f
                val rowGap = 4f
                for (rIdx in box.rows.indices) {
                    val rowBaseline = curTop + box.rowAscents[rIdx]
                    var cx = xPt
                    for (cIdx in box.colWidths.indices) {
                        val cell = box.rows[rIdx].getOrNull(cIdx)
                        if (cell != null) {
                            val cellX = cx + (box.colWidths[cIdx] - cell.widthPt) / 2f
                            draw(canvas, cell, cellX, rowBaseline)
                        }
                        cx += box.colWidths[cIdx] + colGap
                    }
                    curTop += box.rowAscents[rIdx] + box.rowDescents[rIdx] + rowGap
                }
            }
        }
    }
}

/**
 * Inline ReplacementSpan so inline `<m:oMath>` equations flow naturally with text in StaticLayout.
 */
class OmmlReplacementSpan(
    internal val measured: WordMathRenderer.MeasuredBox
) : ReplacementSpan() {

    override fun getSize(
        paint: Paint,
        text: CharSequence,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?
    ): Int {
        if (fm != null) {
            val asc = (-measured.ascentPt).roundToInt()
            val desc = measured.descentPt.roundToInt()
            if (asc < fm.ascent) fm.ascent = asc
            if (asc < fm.top) fm.top = asc
            if (desc > fm.descent) fm.descent = desc
            if (desc > fm.bottom) fm.bottom = desc
        }
        return measured.widthPt.roundToInt().coerceAtLeast(4)
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {
        WordMathRenderer.draw(canvas, measured, x, y.toFloat())
    }
}
