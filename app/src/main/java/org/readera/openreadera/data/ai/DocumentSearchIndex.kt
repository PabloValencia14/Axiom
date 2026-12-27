package org.readera.openreadera.data.ai

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ln

data class PageMatch(val page: Int, val snippet: String)

/** In-memory BM25 ranking of document pages. Pages are zero-based. */
class DocumentSearchIndex(private val pages: List<String>) {
    private val termCounts: List<Map<String, Int>> = pages.map { text -> tokens(text).groupingBy { it }.eachCount() }
    private val lengths = termCounts.map { it.values.sum() }
    private val averageLength = lengths.average().takeIf { it > 0 } ?: 1.0
    private val documentFrequency: Map<String, Int> =
        termCounts.flatMap { it.keys }.groupingBy { it }.eachCount()

    val emptyPages: Int = pages.count(String::isBlank)

    fun search(query: String, limit: Int): List<PageMatch> {
        val terms = tokens(query).toSet()
        if (terms.isEmpty()) return emptyList()
        val phrase = fold(query).trim()
        return pages.indices.mapNotNull { page ->
            var score = 0.0
            for (term in terms) {
                val count = termCounts[page][term] ?: continue
                val frequency = documentFrequency.getValue(term)
                val rarity = ln(1 + (pages.size - frequency + 0.5) / (frequency + 0.5))
                score += rarity * count * (K1 + 1) / (count + K1 * (1 - B + B * lengths[page] / averageLength))
            }
            if (score > 0 && ' ' in phrase && phrase in fold(pages[page])) score *= PHRASE_BOOST
            if (score > 0) page to score else null
        }.sortedByDescending { it.second }.take(limit).map { (page, _) -> PageMatch(page, snippet(pages[page], terms)) }
    }

    /** The window that contains the most distinct query terms. */
    private fun snippet(text: String, terms: Set<String>): String {
        val hits = WORD.findAll(text).mapNotNull { match ->
            normalize(match.value).takeIf(terms::contains)?.let { match.range.first to it }
        }.toList()
        val best = hits.maxByOrNull { (start, _) ->
            hits.asSequence().filter { it.first in start until start + SNIPPET_CHARS }.map { it.second }.toSet().size
        }?.first ?: 0
        val start = (best - SNIPPET_LEAD).coerceAtLeast(0)
        val end = (start + SNIPPET_CHARS).coerceAtMost(text.length)
        return (if (start > 0) "…" else "") + text.substring(start, end).replace(SPACES, " ").trim() +
            (if (end < text.length) "…" else "")
    }

    private companion object {
        const val K1 = 1.2
        const val B = 0.75
        const val PHRASE_BOOST = 1.5
        const val SNIPPET_CHARS = 700
        const val SNIPPET_LEAD = 120
        val WORD = Regex("[\\p{L}\\p{N}]+")
        val SPACES = Regex("\\s+")
        val MARKS = Regex("\\p{Mn}+")
        val STOP_WORDS = setOf(
            "de", "la", "el", "los", "las", "un", "una", "unos", "unas", "y", "o", "en", "que", "es", "se", "del", "al", "por",
            "con", "para", "su", "sus", "lo", "como", "cual", "cuale", "sobre", "the", "of", "and", "to", "in", "is", "a", "an",
            "for", "on", "what", "which", "how", "are"
        )

        fun fold(text: String): String =
            MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

        fun normalize(word: String): String {
            val folded = fold(word)
            return if (folded.length > 4) folded.removeSuffix("s").removeSuffix("e") else folded
        }

        fun tokens(text: String): Sequence<String> =
            WORD.findAll(text).map { normalize(it.value) }.filter { it.isNotEmpty() && it !in STOP_WORDS }
    }
}
