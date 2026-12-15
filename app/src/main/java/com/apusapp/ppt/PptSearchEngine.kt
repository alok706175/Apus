package com.apusapp.ppt

/**
 * Presentation-wide search engine across all slides, text boxes, tables, and charts.
 */
object PptSearchEngine {

    data class SearchMatch(
        val slideIndex: Int,
        val elementIndex: Int,
        val previewText: String
    )

    fun search(
        presentation: PptPresentationModel,
        query: String,
        caseSensitive: Boolean = false
    ): List<SearchMatch> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val matches = mutableListOf<SearchMatch>()
        presentation.slides.forEachIndexed { sIdx, slide ->
            slide.elements.forEachIndexed { eIdx, el ->
                val text = when (el) {
                    is PptSlideElement.TextBox -> el.plainText()
                    is PptSlideElement.TableElement -> el.rows.flatten().joinToString(" ")
                    is PptSlideElement.ChartElement -> el.title
                    is PptSlideElement.FallbackElement -> "${el.title} ${el.detail}"
                    else -> ""
                }
                if (text.contains(q, ignoreCase = !caseSensitive)) {
                    matches.add(SearchMatch(slideIndex = sIdx, elementIndex = eIdx, previewText = text.take(80)))
                }
            }
        }
        return matches
    }
}
