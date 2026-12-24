package org.readera.openreadera.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TxtEngineTest {
    @get:Rule val folder = TemporaryFolder()

    private fun engineFor(bytes: ByteArray) = TxtEngine().apply {
        val file = folder.newFile().apply { writeBytes(bytes) }
        assertTrue(open(file.path))
    }

    private fun TxtEngine.words() =
        (0 until getPageCount()).flatMap { getPageText(it).split(Regex("\\s+")) }.filter(String::isNotEmpty)

    @Test fun everyWordIsKeptInsideAVisiblePageAtAnyTypography() {
        val text = (1..1500).joinToString("\n") { "Línea $it: en un lugar de la Mancha, de cuyo nombre no quiero acordarme 😀." } +
            "\n" + (1..12_000).joinToString(" ") { "palabra$it" }
        val expected = text.split(Regex("\\s+"))
        val engine = engineFor(text.toByteArray())
        for (ratio in listOf(2.1f, 1.45f, 0.69f)) for (size in listOf(12, 22, 30)) for (bionic in listOf(false, true)) {
            engine.applyOptions(RenderOptions(fontSizeSp = size, lineSpacing = 1.6f, targetAspectRatio = ratio, bionicReading = bionic))
            assertEquals(expected, engine.words())
            for (page in 0 until engine.getPageCount()) {
                val bottom = engine.getPageTextLineBounds(page).maxOf { it.bottom }
                assertTrue("ratio=$ratio size=$size page=$page bottom=$bottom", bottom < 0.99f)
            }
        }
        engine.close()
    }

    @Test fun textRangesAreOrderedAndMatchPageText() {
        val text = (1..3000).joinToString("\n") { "Párrafo $it" }
        val engine = engineFor(text.toByteArray())
        var previousEnd = 0
        for (page in 0 until engine.getPageCount()) {
            val range = engine.getPageTextRange(page)!!
            assertTrue(range.startOffset >= previousEnd)
            assertEquals(text.substring(range.startOffset, range.endOffset), engine.getPageText(page))
            previousEnd = range.endOffset
        }
        engine.close()
    }

    @Test fun commonEncodingsAndLineEndingsAreDecoded() {
        val text = "El niño comió jamón\nFin"
        val bom = "\uFEFF"
        for (bytes in listOf(
            text.toByteArray(), (bom + text).toByteArray(), text.toByteArray(Charsets.ISO_8859_1),
            (bom + text).toByteArray(Charsets.UTF_16LE), (bom + text).toByteArray(Charsets.UTF_16BE),
            text.replace("\n", "\r\n").toByteArray(), text.replace("\n", "\r").toByteArray()
        )) assertEquals(text, engineFor(bytes).getPageText(0))
    }
}
