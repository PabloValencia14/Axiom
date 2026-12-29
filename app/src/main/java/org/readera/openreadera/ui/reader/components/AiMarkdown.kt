package org.readera.openreadera.ui.reader.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.readera.openreadera.data.ai.AiCitations

internal sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Item(val marker: String, val depth: Int, val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Visual(val text: String) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
}

private val HEADING = Regex("^(#{1,6})\\s+(.+?)\\s*#*$")
private val ITEM = Regex("^(\\s*)([-*+•]|\\d{1,3}[.)])\\s+(.+)$")
private val INLINE = Regex("\\*\\*(.+?)\\*\\*|(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])|`([^`]+)`")

/** The Markdown subset the assistant is asked to write. Unknown syntax is shown as plain text. */
internal fun parseMarkdown(source: String): List<MarkdownBlock> {
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraph = mutableListOf<String>()
    var html = false
    var code: MutableList<String>? = null
    fun flush() {
        if (paragraph.isNotEmpty()) blocks += MarkdownBlock.Paragraph(paragraph.joinToString("\n"))
        paragraph.clear()
    }
    for (line in source.lines()) {
        val openCode = code
        if (line.trimStart().startsWith("```")) {
            if (openCode == null) {
                flush()
                html = line.trim().removePrefix("```").trim().equals("html", ignoreCase = true)
                code = mutableListOf()
            } else {
                val content = openCode.joinToString("\n")
                blocks += if (html && content.length <= 64000) MarkdownBlock.Visual(content) else MarkdownBlock.Code(content)
                code = null
            }
            continue
        }
        if (openCode != null) { openCode += line; continue }
        val heading = HEADING.find(line)
        val item = ITEM.find(line)
        when {
            line.isBlank() -> flush()
            heading != null -> { flush(); blocks += MarkdownBlock.Heading(heading.groupValues[1].length, heading.groupValues[2]) }
            item != null -> {
                flush()
                val marker = item.groupValues[2].takeIf { it.first().isDigit() } ?: "•"
                blocks += MarkdownBlock.Item(marker, (item.groupValues[1].length / 2).coerceAtMost(3), item.groupValues[3])
            }
            line.startsWith(">") -> { flush(); blocks += MarkdownBlock.Quote(line.removePrefix(">").trim()) }
            else -> paragraph += line.trim()
        }
    }
    code?.let { blocks += MarkdownBlock.Code(it.joinToString("\n")) }
    flush()
    return blocks
}

internal fun inlineMarkdown(source: String, linkColor: Color, onPage: (Int) -> Unit): AnnotatedString = buildAnnotatedString {
    fun appendStyled(text: String) {
        var position = 0
        for (match in INLINE.findAll(text)) {
            append(text.substring(position, match.range.first))
            val (bold, italic, code) = match.destructured
            when {
                bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
                italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
                else -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
            }
            position = match.range.last + 1
        }
        append(text.substring(position))
    }
    var position = 0
    for (citation in AiCitations.find(source)) {
        appendStyled(source.substring(position, citation.range.first))
        val link = LinkAnnotation.Clickable(
            tag = "page-${citation.page}",
            styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        ) { onPage(citation.page - 1) }
        withLink(link) { append(citation.label) }
        position = citation.range.last + 1
    }
    appendStyled(source.substring(position))
}

@Composable
internal fun AiMarkdown(source: String, onPage: (Int) -> Unit, modifier: Modifier = Modifier) {
    val blocks = remember(source) { parseMarkdown(source) }
    val linkColor = MaterialTheme.colorScheme.primary
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> Text(
                    text = inlineMarkdown(block.text, linkColor, onPage),
                    style = if (block.level <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                is MarkdownBlock.Item -> Row(modifier = Modifier.padding(start = (block.depth * 16).dp)) {
                    Text(block.marker, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(min = 20.dp).padding(end = 6.dp))
                    Text(inlineMarkdown(block.text, linkColor, onPage), style = MaterialTheme.typography.bodyMedium)
                }
                is MarkdownBlock.Quote -> Text(
                    text = inlineMarkdown(block.text, linkColor, onPage),
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp)
                )
                is MarkdownBlock.Visual -> ChatVisual(block.text)
                is MarkdownBlock.Code -> Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    softWrap = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small)
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp)
                )
                is MarkdownBlock.Paragraph -> Text(
                    inlineMarkdown(block.text, linkColor, onPage), style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
