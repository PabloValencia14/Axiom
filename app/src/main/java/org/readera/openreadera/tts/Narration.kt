package org.readera.openreadera.tts

import org.readera.openreadera.engine.OutlineItem

internal fun chapterLimits(items: List<OutlineItem>, total: Int): List<Pair<String, Int>> {
    val flat = mutableListOf<Pair<OutlineItem, Int>>()
    fun visit(list: List<OutlineItem>, depth: Int) {
        for (item in list) {
            val level = maxOf(item.level, depth)
            if (item.page in 0 until total) flat.add(item to level)
            visit(item.children, level + 1)
        }
    }
    visit(items, 0)
    return flat.mapIndexed { i, (item, level) ->
        val next = (i+1 until flat.size).firstOrNull { flat[it].second <= level && flat[it].first.page > item.page }
        item.title to ((next?.let { flat[it].first.page } ?: total) - 1)
    }
}

internal fun wordCues(text: String, frames: Long): List<Pair<Long, Int>> {
    val words = Regex("""\S+""").findAll(text).toList()
    fun weight(word: String) = word.length + if (word.last() in ",.;:!?") 4 else 1
    val total = words.sumOf { weight(it.value) }.coerceAtLeast(1)
    var units = 0L
    return words.map {
        val cue = frames * units / total to it.range.first
        units += weight(it.value)
        cue
    }
}

internal fun wordStarts(text: String): List<Int> =
    Regex("""\S+""").findAll(text).map { it.range.first }.toList()

internal fun stepWordOffset(
    sentences: List<String>,
    currentIndex: Int,
    currentOffset: Int,
    delta: Int
): Pair<Int, Int> {
    if (sentences.isEmpty()) return 0 to 0
    val safeSentence = currentIndex.coerceIn(0, sentences.lastIndex)
    val all = mutableListOf<Pair<Int, Int>>()
    var currentPos = 0
    var bestDelta = Int.MAX_VALUE
    for ((sIdx, sentence) in sentences.withIndex()) {
        val starts = wordStarts(sentence)
        for (start in starts) {
            if (sIdx == safeSentence) {
                val dist = kotlin.math.abs(start - currentOffset)
                if (start <= currentOffset || dist < bestDelta) {
                    if (start <= currentOffset || bestDelta == Int.MAX_VALUE) {
                        currentPos = all.size
                        bestDelta = dist
                    }
                }
            }
            all.add(sIdx to start)
        }
    }
    if (all.isEmpty()) return safeSentence to 0
    val targetPos = (currentPos + delta).coerceIn(0, all.lastIndex)
    return all[targetPos]
}

internal fun seekWordTarget(
    offsets: List<Int>,
    sentences: List<String>,
    textOffset: Int
): Pair<Int, Int> {
    if (sentences.isEmpty()) return 0 to 0
    val target = textOffset.coerceAtLeast(0)
    var chosen = 0
    for (i in sentences.indices) {
        val start = offsets.getOrNull(i) ?: 0
        if (start <= target) chosen = i else break
    }
    val rel = (target - (offsets.getOrNull(chosen) ?: 0)).coerceAtLeast(0)
    val starts = wordStarts(sentences[chosen])
    val wordStart = starts.lastOrNull { it <= rel } ?: starts.firstOrNull() ?: 0
    return chosen to wordStart
}


internal fun speechBreak(text: String, start: Int, limit: Int): Int {
    val end = minOf(text.length, start + limit)
    if (end == text.length) return end
    val space = (end downTo start + 1).firstOrNull { text[it].isWhitespace() }
    return (end downTo start + limit / 2).firstOrNull {
        text[it].isWhitespace() && text[it-1] in ".!?…"
    } ?: space ?: if (text[end-1].isHighSurrogate()) end - 1 else end
}

// Android file synthesis on some devices reports (frame, start, end) instead of
// (start, end, frame). Fit relative chunk markers to the actual PCM frame count.
internal fun elevenCues(text: String, frames: Long, raw: List<Triple<Int,Int,Int>>): List<Pair<Long,Int>> {
    val rotated = raw.any { it.first >= text.length && it.second in 0 until text.length && it.third in it.second+1..text.length }
    val marks = raw.map { (a,b,c) -> if (rotated) b to a else a to c }
        .filter { it.first in text.indices && it.second >= 0 }.sortedBy { it.first }
    if (marks.size < 2) return wordCues(text, frames)
    var base = 0L
    var prev = -1
    val cues = mutableListOf<Pair<Long,Int>>()
    for ((start,frame) in marks) {
        if (frame < prev) base += prev + 1L
        prev = frame
        var word = start
        while (word > 0 && !text[word-1].isWhitespace()) word--
        if (cues.lastOrNull()?.second != word) cues.add(base+frame to word)
    }
    val last = cues.last().first
    if (last == 0L) return wordCues(text,frames)
    val tail = (frames / cues.size).coerceAtMost(frames / 3)
    return cues.map { (at,word) -> at * (frames-tail) / last to word }
}
