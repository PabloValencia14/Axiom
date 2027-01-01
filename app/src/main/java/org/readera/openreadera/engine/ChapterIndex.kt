package org.readera.openreadera.engine

import org.jsoup.Jsoup
import org.jsoup.parser.Parser

internal data class ChapterLink(val title: String, val href: String, val depth: Int)

internal fun epubLinks(xml: String): List<ChapterLink> {
    val doc = Jsoup.parse(xml, "", Parser.xmlParser())
    val nav = doc.select("nav").firstOrNull {
        "toc" in it.attr("epub:type").split(' ') || it.attr("role") == "doc-toc"
    }
    val entries = nav?.select("a[href]") ?: doc.select("navMap navPoint")
    return entries.take(4000).mapNotNull { item ->
        val label = if (nav != null) item.text() else item.selectFirst("navLabel text")?.text()
        val href = if (nav != null) item.attr("href") else item.selectFirst("content[src]")?.attr("src")
        if (label.isNullOrBlank() || href.isNullOrBlank() || "://" in href) null else {
            val depth = item.parents().count { it.tagName().equals(if (nav == null) "navPoint" else "li", true) }
            ChapterLink(label.trim(), href, (depth - if (nav == null) 0 else 1).coerceAtLeast(0))
        }
    }
}

internal fun textChapters(body: String): List<Pair<Int,String>> {
    val pattern = Regex("""(?im)^[ \t]*(?:#{1,4}[ \t]+[^\r\n]{1,100}|(?:cap[ií]tulo|chapter|parte|libro|acto|part|book)[ \t]+(?:\d+|[ivxlcdm]+|uno|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|primero|segundo|tercero)\b[^\r\n]{0,80}|pr[oó]logo|ep[ií]logo|introducci[oó]n)[ \t]*\r?$""")
    return pattern.findAll(body).take(4000).map { it.range.first to it.value.trim().trimStart('#').trim() }.toList()
}
