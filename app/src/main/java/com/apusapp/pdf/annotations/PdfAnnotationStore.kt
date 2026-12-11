package com.apusapp.pdf.annotations

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Persistent text markup annotation (HIGHLIGHT, UNDERLINE, STRIKETHROUGH)
 * stored in normalized [0..1] page coordinates so it remains accurate across zoom/scroll.
 */
data class PdfTextMarkupAnnotation(
    val id: Long,
    val pageIndex: Int,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val kind: String,
    val colorArgb: Long
)

/**
 * Editable / styled text annotation overlay (used for Bold and Font Style actions)
 * rendered over the selected PDF region without mutating original PDF glyph streams.
 */
data class PdfStyledTextAnnotation(
    val id: Long,
    val pageIndex: Int,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val text: String,
    val fontFamily: String = "Sans", // "Sans", "Serif", "Mono"
    val fontSizeSp: Float = 13f,
    val isBold: Boolean = true,
    val isItalic: Boolean = false,
    val textColorArgb: Long = 0xFF111827
)

data class PdfAnnotationsBundle(
    val markups: Map<Int, List<PdfTextMarkupAnnotation>>,
    val styledTexts: Map<Int, List<PdfStyledTextAnnotation>>
)

/**
 * Persists per-PDF text markups and styled text annotations in app-private storage
 * so highlights, underlines, strikethroughs, and styled overlays survive closing and reopening.
 */
object PdfAnnotationStore {

    private fun annotationFileFor(context: Context, pdfFile: File): File {
        val dir = File(context.filesDir, "pdf_annotations").apply { if (!exists()) mkdirs() }
        val keySource = runCatching { pdfFile.canonicalPath }.getOrDefault(pdfFile.absolutePath)
        val digest = MessageDigest.getInstance("SHA-256").digest(keySource.toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }.take(32)
        return File(dir, "$hex.json")
    }

    suspend fun loadAnnotations(context: Context, pdfFile: File): PdfAnnotationsBundle =
        withContext(Dispatchers.IO) {
            val file = annotationFileFor(context, pdfFile)
            if (!file.exists()) {
                return@withContext PdfAnnotationsBundle(emptyMap(), emptyMap())
            }
            runCatching {
                val root = JSONObject(file.readText())
                val markupsMap = mutableMapOf<Int, MutableList<PdfTextMarkupAnnotation>>()
                val styledMap = mutableMapOf<Int, MutableList<PdfStyledTextAnnotation>>()

                val markupsArr = root.optJSONArray("markups") ?: JSONArray()
                val seenMarkupIds = HashSet<Long>()
                for (i in 0 until markupsArr.length()) {
                    val o = markupsArr.optJSONObject(i) ?: continue
                    val id = o.optLong("id", System.nanoTime())
                    if (!seenMarkupIds.add(id)) continue
                    val pageIndex = o.optInt("pageIndex", 0)
                    markupsMap.getOrPut(pageIndex) { mutableListOf() }.add(
                        PdfTextMarkupAnnotation(
                            id = id,
                            pageIndex = pageIndex,
                            normLeft = o.optDouble("normLeft", 0.0).toFloat(),
                            normTop = o.optDouble("normTop", 0.0).toFloat(),
                            normRight = o.optDouble("normRight", 0.0).toFloat(),
                            normBottom = o.optDouble("normBottom", 0.0).toFloat(),
                            kind = o.optString("kind", "HIGHLIGHT"),
                            colorArgb = o.optLong("colorArgb", 0xFFFFEB3B)
                        )
                    )
                }

                val styledArr = root.optJSONArray("styledTexts") ?: JSONArray()
                val seenStyledIds = HashSet<Long>()
                for (i in 0 until styledArr.length()) {
                    val o = styledArr.optJSONObject(i) ?: continue
                    val id = o.optLong("id", System.nanoTime())
                    if (!seenStyledIds.add(id)) continue
                    val pageIndex = o.optInt("pageIndex", 0)
                    styledMap.getOrPut(pageIndex) { mutableListOf() }.add(
                        PdfStyledTextAnnotation(
                            id = id,
                            pageIndex = pageIndex,
                            normLeft = o.optDouble("normLeft", 0.0).toFloat(),
                            normTop = o.optDouble("normTop", 0.0).toFloat(),
                            normRight = o.optDouble("normRight", 0.0).toFloat(),
                            normBottom = o.optDouble("normBottom", 0.0).toFloat(),
                            text = o.optString("text", ""),
                            fontFamily = o.optString("fontFamily", "Sans"),
                            fontSizeSp = o.optDouble("fontSizeSp", 13.0).toFloat(),
                            isBold = o.optBoolean("isBold", true),
                            isItalic = o.optBoolean("isItalic", false),
                            textColorArgb = o.optLong("textColorArgb", 0xFF111827)
                        )
                    )
                }

                PdfAnnotationsBundle(markupsMap, styledMap)
            }.getOrElse {
                PdfAnnotationsBundle(emptyMap(), emptyMap())
            }
        }

    suspend fun saveAnnotations(
        context: Context,
        pdfFile: File,
        markups: Map<Int, List<PdfTextMarkupAnnotation>>,
        styledTexts: Map<Int, List<PdfStyledTextAnnotation>>
    ) = withContext(Dispatchers.IO) {
        runCatching {
            val file = annotationFileFor(context, pdfFile)
            val root = JSONObject()

            val markupsArr = JSONArray()
            markups.values.flatten().distinctBy { it.id }.forEach { m ->
                markupsArr.put(
                    JSONObject().apply {
                        put("id", m.id)
                        put("pageIndex", m.pageIndex)
                        put("normLeft", m.normLeft.toDouble())
                        put("normTop", m.normTop.toDouble())
                        put("normRight", m.normRight.toDouble())
                        put("normBottom", m.normBottom.toDouble())
                        put("kind", m.kind)
                        put("colorArgb", m.colorArgb)
                    }
                )
            }

            val styledArr = JSONArray()
            styledTexts.values.flatten().distinctBy { it.id }.forEach { s ->
                styledArr.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("pageIndex", s.pageIndex)
                        put("normLeft", s.normLeft.toDouble())
                        put("normTop", s.normTop.toDouble())
                        put("normRight", s.normRight.toDouble())
                        put("normBottom", s.normBottom.toDouble())
                        put("text", s.text)
                        put("fontFamily", s.fontFamily)
                        put("fontSizeSp", s.fontSizeSp.toDouble())
                        put("isBold", s.isBold)
                        put("isItalic", s.isItalic)
                        put("textColorArgb", s.textColorArgb)
                    }
                )
            }

            root.put("markups", markupsArr)
            root.put("styledTexts", styledArr)
            file.writeText(root.toString())
        }
    }
}
