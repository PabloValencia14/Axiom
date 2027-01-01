package org.readera.openreadera.tts

import org.readera.openreadera.engine.OutlineItem
import java.text.Normalizer

internal data class ExistingReading(val title: String, val first: Int, val last: Int, val mediaId: String? = null)

private fun key(value: String) = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
    .replace(Regex("""\p{M}+"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

internal fun existingReading(book: String, media: String, outline: List<OutlineItem>, total: Int): ExistingReading? {
    if (total <= 0 || key(book).isBlank()) return null
    val export = Regex("""^(.+) - (?:pp?\. )?(\d+)(?:-(\d+))? - [a-fA-F0-9]+$""").matchEntire(media)
    if (export != null) {
        val (name, start, end) = export.destructured
        if (key(name) != key(book.filter { it.isLetterOrDigit() || it == ' ' }.take(50))) return null
        val first = start.toIntOrNull() ?: return null
        val last = end.ifBlank { start }.toIntOrNull() ?: return null
        return if (first in 1..total && last in first..total) ExistingReading(media,first-1,last-1) else null
    }
    if (key(media) == key(book)) return ExistingReading(media,0,total-1)
    if (!key(media).startsWith(key(book)+" ")) return null
    val suffix = key(media).removePrefix(key(book)).trim()
    val flat = mutableListOf<OutlineItem>()
    fun visit(list: List<OutlineItem>) {
        for (item in list) { flat.add(item); visit(item.children) }
    }
    visit(outline)
    fun ordinal(label: String): Int? {
        val token = Regex("""^(?:capitulo|chapter) (\d+|[ivxlcdm]+)\b""").find(label)?.groupValues?.get(1) ?: return null
        token.toIntOrNull()?.let { return it }
        val digits = mapOf('i' to 1,'v' to 5,'x' to 10,'l' to 50,'c' to 100,'d' to 500,'m' to 1000)
        var highest = 0
        return token.reversed().sumOf { c ->
            val n = digits.getValue(c)
            if (n < highest) -n else { highest = n; n }
        }
    }
    val number = ordinal(suffix)
    val entry = flat.singleOrNull { key(it.title) == suffix } ?: flat.singleOrNull {
        number != null && ordinal(key(it.title)) == number
    } ?: return null
    val end = flat.filter { it.page > entry.page && it.level <= entry.level }.minOfOrNull { it.page } ?: total
    return if (entry.page in 0 until end && end <= total) ExistingReading(media,entry.page,end-1) else null
}
