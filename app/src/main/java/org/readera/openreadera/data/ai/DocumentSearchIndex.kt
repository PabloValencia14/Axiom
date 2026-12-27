package org.readera.openreadera.data.ai

import java.text.Normalizer
import kotlin.math.ln

data class PageMatch(val page: Int, val snippet: String)

/** In-memory BM25 ranking of document pages. Pages are zero-based. */
class DocumentSearchIndex(private val pages: List<String>) {
    private val termCounts: List<Map<String, Int>> = pages.map { text ->
        HashMap<String, Int>().also { counts -> forEachTerm(text) { _, term -> counts[term] = (counts[term] ?: 0) + 1 } }
    }
    private val lengths = termCounts.map { it.values.sum() }
    private val averageLength = lengths.average().takeIf { it > 0 } ?: 1.0
    private val documentFrequency: Map<String, Int> =
        HashMap<String, Int>().also { totals ->
            termCounts.forEach { page -> page.keys.forEach { totals[it] = (totals[it] ?: 0) + 1 } }
        }

    val emptyPages: Int = pages.count(String::isBlank)

    fun search(query: String, limit: Int): List<PageMatch> {
        val terms = buildSet { forEachTerm(query) { _, term -> add(term) } }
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
        val hits = buildList { forEachTerm(text) { start, term -> if (term in terms) add(start to term) } }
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
        val SPACES = Regex("\\s+")
        val STOP_WORDS = setOf(
            "de", "la", "el", "los", "las", "un", "una", "unos", "unas", "y", "o", "en", "que", "es", "se", "del", "al", "por",
            "con", "para", "su", "sus", "lo", "como", "cual", "cuale", "sobre", "the", "of", "and", "to", "in", "is", "a", "an",
            "for", "on", "what", "which", "how", "are"
        )

        fun fold(text: String): String = buildString(text.length) {
            for (char in text) foldChar(char).let { if (it != DROPPED) append(it) }
        }

        const val DROPPED = '\u0000'

        /** Lowercase without diacritics; combining marks are [DROPPED]. */
        fun foldChar(char: Char): Char = when {
            char < '\u0080' -> if (char in 'A'..'Z') char + 32 else char
            char.category == CharCategory.NON_SPACING_MARK -> DROPPED
            char < '\u0250' || char in '\u1E00'..'\u1FFF' -> latinFold.getOrPut(char) {
                Normalizer.normalize(char.toString(), Normalizer.Form.NFD).first().lowercaseChar()
            }
            else -> char.lowercaseChar()
        }

        private val latinFold = java.util.concurrent.ConcurrentHashMap<Char, Char>()

        /**
         * Scans by hand: on Android every regex match copies the whole input to native memory,
         * which takes minutes for a book. Ideographs have no spaces, so each one is a term.
         */
        inline fun forEachTerm(text: String, action: (start: Int, term: String) -> Unit) {
            val word = StringBuilder()
            var start = 0
            for (index in 0..text.length) {
                val char = if (index < text.length) text[index] else ' '
                val ideograph = char >= '\u2E80' && Character.isIdeographic(char.code)
                val folded = if (ideograph) ' ' else foldChar(char)
                if (folded == DROPPED) continue
                if (folded.isLetterOrDigit()) {
                    if (word.isEmpty()) start = index
                    word.append(folded)
                    continue
                }
                if (word.isNotEmpty()) {
                    val term = stem(word.toString())
                    if (term !in STOP_WORDS) action(start, term)
                    word.setLength(0)
                }
                if (ideograph) action(index, char.toString())
            }
        }

        fun stem(word: String): String = if (word.length > 4) word.removeSuffix("s").removeSuffix("e") else word
    }
}
