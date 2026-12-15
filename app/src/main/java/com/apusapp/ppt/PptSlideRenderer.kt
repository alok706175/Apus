package com.apusapp.ppt

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * High-fidelity Compose slide renderer and bounded LRU offscreen thumbnail renderer
 * for PowerPoint (.pptx / .ppt) slides.
 */
object PptSlideRenderer {

    private val thumbnailCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    fun clearThumbnailCache() {
        thumbnailCache.evictAll()
    }

    fun getCachedThumbnail(cacheKey: String): Bitmap? =
        thumbnailCache.get(cacheKey)?.takeIf { !it.isRecycled }

    suspend fun renderThumbnailBitmap(
        cacheKey: String,
        slide: PptSlideModel,
        slideWidthPt: Float,
        slideHeightPt: Float,
        targetWidthPx: Int = 240
    ): Bitmap? = withContext(Dispatchers.IO) {
        getCachedThumbnail(cacheKey)?.let { return@withContext it }
        runCatching {
            val w = targetWidthPx.coerceIn(80, 480)
            val h = ((w * (slideHeightPt / slideWidthPt.coerceAtLeast(1f))).roundToInt()).coerceIn(60, 480)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            drawSlideToCanvas(canvas, slide, w.toFloat(), h.toFloat(), scaleFactor = w / slideWidthPt.coerceAtLeast(1f))
            thumbnailCache.put(cacheKey, bmp)
            bmp
        }.getOrNull()
    }

    fun drawSlideToCanvas(
        canvas: android.graphics.Canvas,
        slide: PptSlideModel,
        widthPx: Float,
        heightPx: Float,
        scaleFactor: Float
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (slide.gradientEndColorArgb != null) {
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, heightPx,
                slide.backgroundColorArgb.toInt(),
                slide.gradientEndColorArgb.toInt(),
                Shader.TileMode.CLAMP
            )
        } else {
            bgPaint.color = slide.backgroundColorArgb.toInt()
        }
        canvas.drawRect(0f, 0f, widthPx, heightPx, bgPaint)

        slide.backgroundImageBytes?.let { bytes ->
            decodeBoundedBitmap(bytes, widthPx.roundToInt(), heightPx.roundToInt())?.let { bgBmp ->
                canvas.drawBitmap(bgBmp, null, RectF(0f, 0f, widthPx, heightPx), Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }

        slide.elements.forEach { el ->
            val box = PptLayoutEngine.mapElementBox(el, widthPx, heightPx)
            when (el) {
                is PptSlideElement.ShapeElement -> {
                    canvas.save()
                    if (kotlin.math.abs(el.rotationDeg) > 0.1f) {
                        canvas.rotate(el.rotationDeg, box.centerX, box.centerY)
                    }
                    val fillP = el.fillColorArgb?.let { fc ->
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.FILL
                            alpha = (el.alpha * 255).roundToInt().coerceIn(0, 255)
                            if (el.gradientEndColorArgb != null) {
                                shader = LinearGradient(
                                    box.left, box.top, box.right, box.bottom,
                                    fc.toInt(), el.gradientEndColorArgb.toInt(), Shader.TileMode.CLAMP
                                )
                            } else {
                                color = fc.toInt()
                            }
                        }
                    }
                    val strokeP = el.borderColorArgb?.let { bc ->
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            color = bc.toInt()
                            strokeWidth = (el.borderWidthPt * scaleFactor).coerceAtLeast(1f)
                        }
                    }
                    drawAndroidShape(canvas, el.shapeType, box, fillP, strokeP)
                    canvas.restore()
                }
                is PptSlideElement.ImageElement -> {
                    decodeBoundedBitmap(el.imageBytes, box.width.roundToInt(), box.height.roundToInt())?.let { bmp ->
                        canvas.save()
                        if (kotlin.math.abs(el.rotationDeg) > 0.1f) {
                            canvas.rotate(el.rotationDeg, box.centerX, box.centerY)
                        }
                        val srcRect = if (el.cropLeftFrac > 0f || el.cropTopFrac > 0f || el.cropRightFrac > 0f || el.cropBottomFrac > 0f) {
                            val sl = (el.cropLeftFrac * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
                            val st = (el.cropTopFrac * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
                            val sr = ((1f - el.cropRightFrac) * bmp.width).roundToInt().coerceIn(sl + 1, bmp.width)
                            val sb = ((1f - el.cropBottomFrac) * bmp.height).roundToInt().coerceIn(st + 1, bmp.height)
                            Rect(sl, st, sr, sb)
                        } else null
                        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                            alpha = (el.alpha * 255).roundToInt().coerceIn(0, 255)
                        }
                        canvas.drawBitmap(bmp, srcRect, RectF(box.left, box.top, box.right, box.bottom), p)
                        canvas.restore()
                    }
                }
                is PptSlideElement.TextBox -> {
                    canvas.save()
                    if (kotlin.math.abs(el.rotationDeg) > 0.1f) {
                        canvas.rotate(el.rotationDeg, box.centerX, box.centerY)
                    }
                    if (el.fillColorArgb != null || el.borderColorArgb != null) {
                        val fillP = el.fillColorArgb?.let { fc ->
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.FILL
                                color = fc.toInt()
                                alpha = (el.alpha * 255).roundToInt().coerceIn(0, 255)
                            }
                        }
                        val strokeP = el.borderColorArgb?.let { bc ->
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.STROKE
                                color = bc.toInt()
                                strokeWidth = (el.borderWidthPt * scaleFactor).coerceAtLeast(1f)
                            }
                        }
                        drawAndroidShape(canvas, el.shapeType, box, fillP, strokeP)
                    }
                    val pad = (4f * scaleFactor).coerceAtLeast(2f)
                    val availW = (box.width - pad * 2).roundToInt().coerceAtLeast(12)
                    val sb = SpannableStringBuilder()
                    el.paragraphs.forEachIndexed { pIdx, para ->
                        if (pIdx > 0) sb.append('\n')
                        if (para.isBullet) sb.append("• ")
                        else if (para.isNumbered) sb.append("${pIdx + 1}. ")
                        para.runs.forEach { r ->
                            val start = sb.length
                            sb.append(r.text)
                            val end = sb.length
                            if (end > start) {
                                sb.setSpan(ForegroundColorSpan(r.colorArgb.toInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (r.isBold || r.isItalic) {
                                    val st = when {
                                        r.isBold && r.isItalic -> Typeface.BOLD_ITALIC
                                        r.isBold -> Typeface.BOLD
                                        else -> Typeface.ITALIC
                                    }
                                    sb.setSpan(StyleSpan(st), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                if (r.isUnderline) sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (r.isStrikethrough) sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (r.isSuperscript) sb.setSpan(SuperscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (r.isSubscript) sb.setSpan(SubscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                r.highlightColorArgb?.let { hc ->
                                    sb.setSpan(BackgroundColorSpan(hc.toInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                sb.setSpan(RelativeSizeSpan((r.fontSizeSp / 16f).coerceIn(0.4f, 4f)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                    }
                    if (sb.isNotEmpty()) {
                        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = (16f * scaleFactor).coerceIn(6f, 64f)
                            color = 0xFF111827.toInt()
                        }
                        val firstAlign = el.paragraphs.firstOrNull()?.alignment ?: PptAlignment.LEFT
                        val layoutAlign = when (firstAlign) {
                            PptAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                            PptAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                            PptAlignment.LEFT -> Layout.Alignment.ALIGN_NORMAL
                        }
                        val sl = StaticLayout.Builder.obtain(sb, 0, sb.length, tp, availW)
                            .setAlignment(layoutAlign)
                            .setIncludePad(false)
                            .build()
                        canvas.save()
                        canvas.clipRect(box.left, box.top, box.right, box.bottom)
                        canvas.translate(box.left + pad, box.top + pad)
                        sl.draw(canvas)
                        canvas.restore()
                    }
                    canvas.restore()
                }
                is PptSlideElement.TableElement -> {
                    val rowCount = el.rows.size.coerceAtLeast(1)
                    val colCount = el.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                    val rowH = box.height / rowCount
                    val colW = box.width / colCount
                    val borderP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        color = el.borderColorArgb.toInt()
                        strokeWidth = max(1f, scaleFactor)
                    }
                    val txtP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFF111827.toInt()
                        textSize = (11f * scaleFactor).coerceIn(5f, 22f)
                    }
                    el.rows.forEachIndexed { rIdx, row ->
                        row.forEachIndexed { cIdx, cellText ->
                            val cl = box.left + cIdx * colW
                            val ct = box.top + rIdx * rowH
                            val cr = cl + colW
                            val cb = ct + rowH
                            val fill = el.cellFills.getOrNull(rIdx)?.getOrNull(cIdx)
                            if (fill != null) {
                                canvas.drawRect(cl, ct, cr, cb, Paint().apply { color = fill.toInt() })
                            }
                            canvas.drawRect(cl, ct, cr, cb, borderP)
                            if (cellText.isNotEmpty()) {
                                canvas.drawText(cellText.take(24), cl + 3f, ct + rowH * 0.65f, txtP)
                            }
                        }
                    }
                }
                is PptSlideElement.ChartElement -> {
                    val bgP = Paint().apply { color = 0xFFF8FAFC.toInt() }
                    val brP = Paint().apply { style = Paint.Style.STROKE; color = 0xFFCBD5E1.toInt(); strokeWidth = 1.5f }
                    canvas.drawRect(box.left, box.top, box.right, box.bottom, bgP)
                    canvas.drawRect(box.left, box.top, box.right, box.bottom, brP)
                }
                is PptSlideElement.FallbackElement -> {
                    val bgP = Paint().apply { color = 0xFFF1F5F9.toInt() }
                    val brP = Paint().apply { style = Paint.Style.STROKE; color = 0xFF94A3B8.toInt(); strokeWidth = 1f }
                    canvas.drawRect(box.left, box.top, box.right, box.bottom, bgP)
                    canvas.drawRect(box.left, box.top, box.right, box.bottom, brP)
                }
            }
        }
    }

    private fun drawAndroidShape(
        canvas: android.graphics.Canvas,
        type: PptShapeType,
        box: PptLayoutEngine.ElementBoxPx,
        fillP: Paint?,
        strokeP: Paint?
    ) {
        val rect = RectF(box.left, box.top, box.right, box.bottom)
        when (type) {
            PptShapeType.LINE -> {
                strokeP?.let { canvas.drawLine(box.left, box.top, box.right, box.bottom, it) }
            }
            PptShapeType.OVAL -> {
                fillP?.let { canvas.drawOval(rect, it) }
                strokeP?.let { canvas.drawOval(rect, it) }
            }
            PptShapeType.ROUNDED_RECT, PptShapeType.CALLOUT -> {
                val r = min(box.width, box.height) * 0.14f
                fillP?.let { canvas.drawRoundRect(rect, r, r, it) }
                strokeP?.let { canvas.drawRoundRect(rect, r, r, it) }
            }
            PptShapeType.TRIANGLE, PptShapeType.DIAMOND, PptShapeType.RIGHT_ARROW,
            PptShapeType.LEFT_ARROW, PptShapeType.UP_ARROW, PptShapeType.DOWN_ARROW, PptShapeType.STAR -> {
                val path = buildPolygonAndroidPath(type, box)
                fillP?.let { canvas.drawPath(path, it) }
                strokeP?.let { canvas.drawPath(path, it) }
            }
            else -> {
                fillP?.let { canvas.drawRect(rect, it) }
                strokeP?.let { canvas.drawRect(rect, it) }
            }
        }
    }

    private fun buildPolygonAndroidPath(type: PptShapeType, box: PptLayoutEngine.ElementBoxPx): Path {
        val l = box.left
        val t = box.top
        val r = box.right
        val b = box.bottom
        val cx = box.centerX
        val cy = box.centerY
        val w = box.width
        val h = box.height
        return Path().apply {
            when (type) {
                PptShapeType.TRIANGLE -> {
                    moveTo(cx, t); lineTo(r, b); lineTo(l, b); close()
                }
                PptShapeType.DIAMOND -> {
                    moveTo(cx, t); lineTo(r, cy); lineTo(cx, b); lineTo(l, cy); close()
                }
                PptShapeType.RIGHT_ARROW -> {
                    val headX = l + w * 0.65f
                    moveTo(l, t + h * 0.25f); lineTo(headX, t + h * 0.25f); lineTo(headX, t)
                    lineTo(r, cy); lineTo(headX, b); lineTo(headX, t + h * 0.75f); lineTo(l, t + h * 0.75f); close()
                }
                PptShapeType.LEFT_ARROW -> {
                    val headX = l + w * 0.35f
                    moveTo(l, cy); lineTo(headX, t); lineTo(headX, t + h * 0.25f); lineTo(r, t + h * 0.25f)
                    lineTo(r, t + h * 0.75f); lineTo(headX, t + h * 0.75f); lineTo(headX, b); close()
                }
                PptShapeType.UP_ARROW -> {
                    val headY = t + h * 0.35f
                    moveTo(cx, t); lineTo(r, headY); lineTo(l + w * 0.72f, headY); lineTo(l + w * 0.72f, b)
                    lineTo(l + w * 0.28f, b); lineTo(l + w * 0.28f, headY); lineTo(l, headY); close()
                }
                PptShapeType.DOWN_ARROW -> {
                    val headY = t + h * 0.65f
                    moveTo(l + w * 0.28f, t); lineTo(l + w * 0.72f, t); lineTo(l + w * 0.72f, headY)
                    lineTo(r, headY); lineTo(cx, b); lineTo(l, headY); lineTo(l + w * 0.28f, headY); close()
                }
                PptShapeType.STAR -> {
                    val outerR = min(w, h) * 0.48f
                    val innerR = outerR * 0.42f
                    for (i in 0 until 10) {
                        val rad = if (i % 2 == 0) outerR else innerR
                        val angle = Math.toRadians(-90.0 + i * 36.0)
                        val px = cx + (rad * cos(angle)).toFloat()
                        val py = cy + (rad * sin(angle)).toFloat()
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    close()
                }
                else -> addRect(l, t, r, b, Path.Direction.CW)
            }
        }
    }

    internal fun decodeBoundedBitmap(bytes: ByteArray, reqW: Int, reqH: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var inSample = 1
            val safeW = reqW.coerceIn(64, 1600)
            val safeH = reqH.coerceIn(64, 1600)
            while (opts.outWidth / inSample > safeW * 2 || opts.outHeight / inSample > safeH * 2) {
                inSample *= 2
            }
            val decOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decOpts)
        }.getOrNull()
    }
}

@Composable
fun PptSlideCanvas(
    slide: PptSlideModel,
    slideWidthPt: Float,
    slideHeightPt: Float,
    searchQuery: String = "",
    searchCaseSensitive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bgBrush = remember(slide.backgroundColorArgb, slide.gradientEndColorArgb) {
        if (slide.gradientEndColorArgb != null) {
            Brush.verticalGradient(listOf(Color(slide.backgroundColorArgb), Color(slide.gradientEndColorArgb)))
        } else null
    }
    val bgBitmap = remember(slide.backgroundImageBytes) {
        slide.backgroundImageBytes?.let { PptSlideRenderer.decodeBoundedBitmap(it, 1080, 720)?.asImageBitmap() }
    }

    BoxWithConstraints(
        modifier = modifier
            .then(
                if (bgBrush != null) Modifier.background(bgBrush)
                else Modifier.background(Color(slide.backgroundColorArgb))
            )
    ) {
        val density = LocalDensity.current.density
        val slideW = constraints.maxWidth.toFloat() / density
        val slideH = constraints.maxHeight.toFloat() / density
        val scale = (slideW / slideWidthPt.coerceAtLeast(1f)).coerceIn(0.15f, 3f)

        if (bgBitmap != null) {
            Image(
                bitmap = bgBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        slide.elements.forEach { el ->
            val leftDp = (el.normLeft * slideW).dp
            val topDp = (el.normTop * slideH).dp
            val widthDp = ((el.normRight - el.normLeft).coerceAtLeast(0.02f) * slideW).dp
            val heightDp = ((el.normBottom - el.normTop).coerceAtLeast(0.01f) * slideH).dp

            when (el) {
                is PptSlideElement.ShapeElement -> {
                    Canvas(
                        modifier = Modifier
                            .offset(x = leftDp, y = topDp)
                            .size(width = widthDp, height = heightDp)
                            .alpha(el.alpha)
                            .rotate(el.rotationDeg)
                    ) {
                        val stroke = el.borderColorArgb?.let {
                            Stroke(
                                width = (el.borderWidthPt * scale).coerceAtLeast(1f),
                                pathEffect = if (el.dashBorder) PathEffect.dashPathEffect(floatArrayOf(10f, 6f)) else null
                            )
                        }
                        when (el.shapeType) {
                            PptShapeType.LINE -> {
                                el.borderColorArgb?.let { bc ->
                                    drawLine(Color(bc), Offset(0f, 0f), Offset(size.width, size.height), strokeWidth = (el.borderWidthPt * scale).coerceAtLeast(1.5f))
                                }
                            }
                            PptShapeType.OVAL -> {
                                el.fillColorArgb?.let { fc -> drawOval(Color(fc)) }
                                el.borderColorArgb?.let { bc -> drawOval(Color(bc), style = stroke!!) }
                            }
                            PptShapeType.ROUNDED_RECT, PptShapeType.CALLOUT -> {
                                val cr = androidx.compose.ui.geometry.CornerRadius(min(size.width, size.height) * 0.14f)
                                el.fillColorArgb?.let { fc -> drawRoundRect(Color(fc), cornerRadius = cr) }
                                el.borderColorArgb?.let { bc -> drawRoundRect(Color(bc), cornerRadius = cr, style = stroke!!) }
                            }
                            else -> {
                                el.fillColorArgb?.let { fc -> drawRect(Color(fc)) }
                                el.borderColorArgb?.let { bc -> drawRect(Color(bc), style = stroke!!) }
                            }
                        }
                    }
                }

                is PptSlideElement.ImageElement -> {
                    val imgBmp = remember(el.id, el.imageBytes) {
                        PptSlideRenderer.decodeBoundedBitmap(el.imageBytes, (widthDp.value * density).toInt(), (heightDp.value * density).toInt())
                    }
                    if (imgBmp != null) {
                        val croppedBmp = remember(imgBmp, el.cropLeftFrac, el.cropTopFrac, el.cropRightFrac, el.cropBottomFrac) {
                            if (el.cropLeftFrac > 0f || el.cropTopFrac > 0f || el.cropRightFrac > 0f || el.cropBottomFrac > 0f) {
                                val sl = (el.cropLeftFrac * imgBmp.width).roundToInt().coerceIn(0, imgBmp.width - 1)
                                val st = (el.cropTopFrac * imgBmp.height).roundToInt().coerceIn(0, imgBmp.height - 1)
                                val cw = ((1f - el.cropLeftFrac - el.cropRightFrac) * imgBmp.width).roundToInt().coerceIn(1, imgBmp.width - sl)
                                val ch = ((1f - el.cropTopFrac - el.cropBottomFrac) * imgBmp.height).roundToInt().coerceIn(1, imgBmp.height - st)
                                Bitmap.createBitmap(imgBmp, sl, st, cw, ch)
                            } else imgBmp
                        }
                        Image(
                            bitmap = croppedBmp.asImageBitmap(),
                            contentDescription = "Slide image",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier
                                .offset(x = leftDp, y = topDp)
                                .size(width = widthDp, height = heightDp)
                                .alpha(el.alpha)
                                .rotate(el.rotationDeg)
                                .then(
                                    if (el.borderColorArgb != null) Modifier.border(1.dp, Color(el.borderColorArgb))
                                    else Modifier
                                )
                        )
                    }
                }

                is PptSlideElement.TableElement -> {
                    Column(
                        modifier = Modifier
                            .offset(x = leftDp, y = topDp)
                            .size(width = widthDp, height = heightDp)
                            .border(1.dp, Color(el.borderColorArgb))
                    ) {
                        val rowCount = el.rows.size.coerceAtLeast(1)
                        el.rows.forEachIndexed { rIdx, row ->
                            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                row.forEachIndexed { cIdx, cellText ->
                                    val colWeight = el.colWidthsFrac.getOrNull(cIdx)?.takeIf { it > 0.01f } ?: 1f
                                    val cellFill = el.cellFills.getOrNull(rIdx)?.getOrNull(cIdx)
                                    val bg = when {
                                        cellFill != null -> Color(cellFill)
                                        rIdx == 0 -> Color(0xFF1E293B).copy(alpha = 0.09f)
                                        else -> Color.Transparent
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(colWeight)
                                            .fillMaxHeight()
                                            .background(bg)
                                            .border(0.5.dp, Color(el.borderColorArgb))
                                            .padding(horizontal = (4f * scale).dp, vertical = (2f * scale).dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = cellText,
                                            fontSize = (11f * scale).coerceIn(7f, 16f).sp,
                                            fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                            color = Color(0xFF111827),
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                is PptSlideElement.ChartElement -> {
                    PptSlideChartBox(
                        chart = el,
                        modifier = Modifier
                            .offset(x = leftDp, y = topDp)
                            .size(width = widthDp, height = heightDp)
                    )
                }

                is PptSlideElement.FallbackElement -> {
                    Column(
                        modifier = Modifier
                            .offset(x = leftDp, y = topDp)
                            .size(width = widthDp, height = heightDp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFF1F5F9))
                            .border(1.dp, Color(0xFF94A3B8), RoundedCornerShape(6.dp))
                            .padding(6.dp)
                    ) {
                        Text(
                            text = el.title,
                            fontSize = (11f * scale).coerceIn(8f, 15f).sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF334155)
                        )
                        if (el.detail.isNotBlank()) {
                            Text(
                                text = el.detail,
                                fontSize = (10f * scale).coerceIn(7f, 13f).sp,
                                color = Color(0xFF475569),
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                is PptSlideElement.TextBox -> {
                    val vAlign = when (el.verticalAlignment) {
                        PptVerticalAlignment.CENTER -> Alignment.CenterStart
                        PptVerticalAlignment.BOTTOM -> Alignment.BottomStart
                        PptVerticalAlignment.TOP -> Alignment.TopStart
                    }
                    val shapeModifier = if (el.shapeType == PptShapeType.ROUNDED_RECT) RoundedCornerShape(8.dp) else RoundedCornerShape(0.dp)
                    Box(
                        modifier = Modifier
                            .offset(x = leftDp, y = topDp)
                            .size(width = widthDp, height = heightDp)
                            .alpha(el.alpha)
                            .rotate(el.rotationDeg)
                            .then(
                                if (el.fillColorArgb != null) Modifier.background(Color(el.fillColorArgb), shapeModifier)
                                else Modifier
                            )
                            .then(
                                if (el.borderColorArgb != null) Modifier.border(1.dp, Color(el.borderColorArgb), shapeModifier)
                                else Modifier
                            )
                            .padding(horizontal = (6f * scale).dp, vertical = (4f * scale).dp),
                        contentAlignment = vAlign
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            el.paragraphs.forEachIndexed { pIdx, para ->
                                val prefix = when {
                                    para.isBullet -> "•  "
                                    para.isNumbered -> "${pIdx + 1}.  "
                                    else -> ""
                                }
                                val annotated = buildAnnotatedString {
                                    if (prefix.isNotEmpty()) append(prefix)
                                    para.runs.forEach { run ->
                                        val decor = when {
                                            run.isUnderline && run.isStrikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                                            run.isUnderline -> TextDecoration.Underline
                                            run.isStrikethrough -> TextDecoration.LineThrough
                                            else -> TextDecoration.None
                                        }
                                        val isSearchHit = searchQuery.isNotBlank() &&
                                            run.text.contains(searchQuery, ignoreCase = !searchCaseSensitive)
                                        val bgHighlight = when {
                                            isSearchHit -> Color(0xFFFEF08A)
                                            run.highlightColorArgb != null -> Color(run.highlightColorArgb)
                                            else -> Color.Unspecified
                                        }
                                        withStyle(
                                            SpanStyle(
                                                color = if (isSearchHit) Color(0xFF111827) else Color(run.colorArgb),
                                                fontSize = (run.fontSizeSp * scale).coerceIn(7f, 44f).sp,
                                                fontWeight = if (run.isBold) FontWeight.Bold else FontWeight.Normal,
                                                fontStyle = if (run.isItalic) FontStyle.Italic else FontStyle.Normal,
                                                textDecoration = decor,
                                                background = bgHighlight,
                                                baselineShift = when {
                                                    run.isSuperscript -> BaselineShift.Superscript
                                                    run.isSubscript -> BaselineShift.Subscript
                                                    else -> BaselineShift.None
                                                },
                                                fontFamily = when {
                                                    run.fontFamily?.contains("mono", true) == true ||
                                                        run.fontFamily?.contains("courier", true) == true -> FontFamily.Monospace
                                                    run.fontFamily?.contains("times", true) == true ||
                                                        run.fontFamily?.contains("serif", true) == true -> FontFamily.Serif
                                                    else -> FontFamily.SansSerif
                                                }
                                            )
                                        ) {
                                            append(run.text)
                                        }
                                    }
                                }
                                Text(
                                    text = annotated,
                                    textAlign = when (para.alignment) {
                                        PptAlignment.CENTER -> TextAlign.Center
                                        PptAlignment.RIGHT -> TextAlign.End
                                        PptAlignment.LEFT -> TextAlign.Start
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = (para.indentLeftPt * scale).dp,
                                            top = (para.spaceBeforePt * scale).dp,
                                            bottom = (para.spaceAfterPt * scale).dp
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PptSlideChartBox(
    chart: PptSlideElement.ChartElement,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.94f))
            .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(6.dp))
            .padding(6.dp)
    ) {
        if (chart.title.isNotBlank()) {
            Text(
                text = chart.title,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1E293B),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Canvas(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (chart.series.isEmpty() || size.width < 20f || size.height < 20f) return@Canvas
            val padL = 12f
            val padR = 8f
            val padT = 8f
            val padB = 12f
            val plotW = (size.width - padL - padR).coerceAtLeast(10f)
            val plotH = (size.height - padT - padB).coerceAtLeast(10f)
            val allVals = chart.series.flatMap { it.values }
            val maxV = max(allVals.maxOrNull() ?: 1.0, 1.0)
            val minV = min(allVals.minOrNull() ?: 0.0, 0.0)
            val span = (maxV - minV).coerceAtLeast(1e-6)

            if (chart.chartType == PptChartType.PIE || chart.chartType == PptChartType.DOUGHNUT) {
                val vals = chart.series.first().values
                val total = vals.sumOf { max(it, 0.0) }.coerceAtLeast(1e-6)
                val d = min(plotW, plotH) * 0.9f
                val palette = listOf(0xFF2563EBL, 0xFF16A34AL, 0xFFEA580CL, 0xFF9333EAL, 0xFF0891B2L)
                var angle = -90f
                vals.forEachIndexed { idx, v ->
                    val sweep = ((max(v, 0.0) / total) * 360.0).toFloat()
                    drawArc(
                        color = Color(palette[idx % palette.size]),
                        startAngle = angle,
                        sweepAngle = sweep,
                        useCenter = true,
                        topLeft = Offset((size.width - d) / 2f, (size.height - d) / 2f),
                        size = Size(d, d)
                    )
                    angle += sweep
                }
                if (chart.chartType == PptChartType.DOUGHNUT) {
                    drawCircle(Color.White, radius = d * 0.22f, center = Offset(size.width / 2f, size.height / 2f))
                }
                return@Canvas
            }

            val catCount = max(chart.categories.size, chart.series.maxOf { it.values.size }).coerceAtLeast(1)
            val groupW = plotW / catCount
            val barW = ((groupW * 0.7f) / chart.series.size).coerceIn(3f, 28f)
            for (c in 0 until catCount) {
                val gLeft = padL + c * groupW + (groupW - barW * chart.series.size) / 2f
                chart.series.forEachIndexed { sIdx, ser ->
                    val v = ser.values.getOrNull(c) ?: 0.0
                    val bh = (((v - minV) / span) * plotH).toFloat().coerceAtLeast(2f)
                    drawRect(
                        color = Color(ser.colorArgb),
                        topLeft = Offset(gLeft + sIdx * barW, padT + plotH - bh),
                        size = Size((barW - 1.5f).coerceAtLeast(2f), bh)
                    )
                }
            }
        }
    }
}
