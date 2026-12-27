package org.readera.openreadera.data.ai

/** Page citations written by the assistant as `[p. 12]`, `[p. 12-14]` or `[p. 12, 15]`. */
object AiCitations {
    private val CITATION = Regex("\\[(?:pp?|págs?|pag)\\.?\\s*(\\d{1,5}(?:\\s*[-–,]\\s*(?:pp?\\.\\s*)?\\d{1,5})*)\\]", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("\\d{1,5}")

    /** [page] is one-based. */
    data class Citation(val range: IntRange, val page: Int, val label: String)

    fun find(text: String): List<Citation> = CITATION.findAll(text).mapNotNull { match ->
        val page = NUMBER.find(match.groupValues[1])?.value?.toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        Citation(match.range, page, "p. ${match.groupValues[1]}")
    }.toList()

    /** Reflowable books change their page count with the font, so citations move in proportion. */
    fun relocate(text: String, oldCount: Int, newCount: Int): String {
        if (oldCount <= 0 || newCount <= 0 || oldCount == newCount) return text
        return CITATION.replace(text) { match ->
            NUMBER.replace(match.value) { number ->
                val page = number.value.toInt().coerceIn(1, oldCount)
                (((page - 0.5) * newCount / oldCount).toInt() + 1).coerceIn(1, newCount).toString()
            }
        }
    }
}
