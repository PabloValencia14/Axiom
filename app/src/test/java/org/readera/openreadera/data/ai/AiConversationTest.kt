package org.readera.openreadera.data.ai

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readera.openreadera.ui.reader.components.MarkdownBlock
import org.readera.openreadera.ui.reader.components.inlineMarkdown
import org.readera.openreadera.ui.reader.components.parseMarkdown
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiConversationTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `only complete HTML fences render and active content is removed`() {
        val source = """<style>.node{display:grid}</style><div class="node" onclick="run()">Árbol</div><script>run()</script><iframe src="https://example.org"></iframe>"""
        val partial = "```html\n$source"
        assertEquals(MarkdownBlock.Code(source), parseMarkdown(partial).single())
        assertEquals(MarkdownBlock.Visual(source), parseMarkdown("$partial\n```").single())
        val html = org.readera.openreadera.ui.reader.components.visualDocument(source, androidx.compose.material3.lightColorScheme())
        val parsed = org.jsoup.Jsoup.parse(html)
        assertEquals("Árbol", parsed.select(".node").text())
        assertEquals(true, parsed.select("iframe,script,[onclick]").isEmpty())
        assertEquals(true, "display:grid" in html && "default-src 'none'" in html)
    }

    @Test fun `conversations are kept per book and a damaged file is ignored`() {
        val store = AiConversationStore(folder.root)
        val conversation = AiConversation(
            listOf(AiMessage(1, true, "Resumen", "Resume todo", 10, wholeDocument = true), AiMessage(2, false, "Texto [p. 3]", pageCount = 10)),
            setOf(AiProvider.CHATGPT)
        )
        store.save(7, conversation)
        assertEquals(conversation, AiConversationStore(folder.root).load(7))
        assertEquals(AiConversation(), store.load(8))
        File(folder.root, "7.json").writeText("{")
        assertEquals(AiConversation(), store.load(7))
    }

    @Test fun `finds the citation formats the model writes`() {
        assertEquals(listOf(12, 3, 5, 9), AiCitations.find("A [p. 12], B [p. 3-4] C [pp. 5, 7] D [pág. 9] [12] [p. x]").map { it.page })
    }

    @Test fun `moves citations when the font changes the page count`() {
        assertEquals("[p. 1] [p. 20]", AiCitations.relocate("[p. 1] [p. 10]", 10, 20).replace("[p. 2]", "[p. 1]"))
        assertEquals("[p. 10]", AiCitations.relocate("[p. 10]", 10, 10))
        assertEquals("Año 1571", AiCitations.relocate("Año 1571", 10, 20))
    }

    @Test fun `search ignores accents, plurals and stop words`() {
        val index = DocumentSearchIndex(listOf("Las células madre", "Nada de esto", "El árbol y la célula"))
        assertEquals(setOf(0, 2), index.search("CELULAS", 5).map { it.page }.toSet())
        assertEquals(0, index.search("células madre", 5).first().page)
        assertEquals(emptyList<PageMatch>(), index.search("de la", 5))
        assertEquals(1, DocumentSearchIndex(listOf("nin\u0303o", "机器学习", "x")).search("学习", 5).single().page)
        assertEquals(0, DocumentSearchIndex(listOf("nin\u0303o", "机器学习", "x")).search("NIÑO", 5).single().page)
    }

    @Test fun `parses the supported markdown and keeps the rest as text`() {
        val blocks = parseMarkdown("## Título\n\nUno\ndos\n- a\n  - b\n1. c\n> cita\n```kt\nx * y\n```\n| t | u |")
        assertEquals(
            listOf(
                MarkdownBlock.Heading(2, "Título"), MarkdownBlock.Paragraph("Uno\ndos"), MarkdownBlock.Item("•", 0, "a"),
                MarkdownBlock.Item("•", 1, "b"), MarkdownBlock.Item("1.", 0, "c"), MarkdownBlock.Quote("cita"),
                MarkdownBlock.Code("x * y"), MarkdownBlock.Paragraph("| t | u |")
            ), blocks
        )
        val text = inlineMarkdown("**Dato** 2 * 3 * 4 [p. 12] y `x`", Color.Blue) {}
        assertEquals("Dato 2 * 3 * 4 p. 12 y x", text.text)
        assertEquals(1, text.getLinkAnnotations(0, text.length).size)
    }
}
