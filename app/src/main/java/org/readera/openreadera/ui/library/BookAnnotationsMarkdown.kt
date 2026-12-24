package org.readera.openreadera.ui.library

import org.readera.openreadera.data.model.Book
import org.readera.openreadera.data.model.Bookmark
import org.readera.openreadera.data.model.Quote

internal fun formatBookAnnotationsMarkdown(
    book: Book,
    quotes: List<Quote>,
    bookmarks: List<Bookmark>
): String = buildString {
    append("# ").append(markdownInline(book.title)).append("\n\n")
    append("**Autor:** ").append(markdownInline(book.author)).append("\n\n")

    append("## Citas y notas\n\n")
    if (quotes.isEmpty()) append("_No hay citas ni notas._\n\n")
    quotes.forEach { quote ->
        append("### Página ").append(quote.page + 1).append("\n\n")
        append(markdownQuote(quote.text)).append("\n\n")
        if (quote.note.isNotBlank()) {
            append("**Nota:**\n\n").append(markdownQuote(quote.note)).append("\n\n")
        }
    }

    append("## Marcadores\n\n")
    if (bookmarks.isEmpty()) append("_No hay marcadores._\n")
    bookmarks.forEachIndexed { index, bookmark ->
        append("### ").append(index + 1).append(". ").append(markdownInline(bookmark.title)).append("\n\n")
        append("**Página:** ").append(bookmark.page + 1).append("\n\n")
        if (bookmark.snippet.isNotBlank()) {
            append(markdownQuote(bookmark.snippet)).append("\n\n")
        }
    }
}

private fun markdownQuote(value: String): String = value
    .replace("\r\n", "\n")
    .replace('\r', '\n')
    .split('\n')
    .joinToString("\n") { line -> "> ${line.replace("\\", "\\\\")}" }

private fun markdownInline(value: String): String = value
    .replace("\\", "\\\\")
    .replace("`", "\\`")
    .replace("*", "\\*")
    .replace("_", "\\_")
    .replace("[", "\\[")
    .replace("]", "\\]")
    .replace("\r\n", " ")
    .replace('\r', ' ')
    .replace('\n', ' ')

/** Obsidian links use the original document filename, which can be copied into the same vault. */
internal fun formatBookAnnotationsObsidian(
    book: Book,
    quotes: List<Quote>,
    bookmarks: List<Bookmark>
): String = buildString {
    val sourceName = java.io.File(book.filePath).name
    fun vaultLink(page: Int): String {
        val safeName = sourceName.replace("[", "").replace("]", "").replace("|", "")
        val target = if (book.format.equals("PDF", true)) "$safeName#page=${page + 1}" else safeName
        return if (safeName.isEmpty()) "Página ${page + 1}" else "[[$target|Página ${page + 1}]]"
    }
    append("# ").append(markdownInline(book.title)).append("\n\n")
    append("**Autor:** ").append(markdownInline(book.author)).append("\n\n")
    append("Copia el documento original en este vault para abrir los enlaces a la fuente.\n\n")
    append("## Citas y notas\n\n")
    if (quotes.isEmpty()) append("_No hay citas ni notas._\n\n")
    quotes.forEachIndexed { index, quote ->
        append("### Cita ").append(index + 1).append(" · ").append(vaultLink(quote.page)).append("\n\n")
        append(markdownQuote(quote.text)).append("\n\n")
        if (quote.note.isNotBlank()) append("**Nota**\n\n").append(markdownQuote(quote.note)).append("\n\n")
        append("^cita-").append(index + 1).append("\n\n")
        val related = quotes.indices.filter { it != index && quotes[it].page == quote.page }
        if (related.isNotEmpty()) {
            append("En esta página · ").append(related.joinToString(" · ") { "[[#^cita-${it + 1}|Cita ${it + 1}]]" }).append("\n\n")
        }
    }
    append("## Marcadores\n\n")
    if (bookmarks.isEmpty()) append("_No hay marcadores._\n")
    bookmarks.forEachIndexed { index, bookmark ->
        append("### ").append(markdownInline(bookmark.title)).append("\n\n")
        append(vaultLink(bookmark.page)).append("\n\n")
        if (bookmark.snippet.isNotBlank()) append(markdownQuote(bookmark.snippet)).append("\n\n")
        append("^marcador-").append(index + 1).append("\n\n")
        val related = quotes.indices.filter { quotes[it].page == bookmark.page }
        if (related.isNotEmpty()) append("Citas de esta página · ").append(related.joinToString(" · ") { "[[#^cita-${it + 1}|Cita ${it + 1}]]" }).append("\n\n")
    }
}
