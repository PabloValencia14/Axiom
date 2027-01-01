package org.readera.openreadera.tts

import org.junit.Assert.*
import org.junit.Test
import org.readera.openreadera.engine.*

class ReaderContinuityTest {
    @Test fun chapterIndex() {
        val nav = """<nav epub:type="toc"><ol><li><a href="x#one">Uno</a><ol><li><a href="x#two">Dos</a></li></ol></li></ol></nav>"""
        assertEquals(listOf(0,1), epubLinks(nav).map { it.depth })
        val ncx = """<ncx><navMap><navPoint><navLabel><text>Uno</text></navLabel><content src="x.xhtml"/></navPoint></navMap></ncx>"""
        assertEquals("Uno",epubLinks(ncx).single().title)
        assertEquals(listOf("Capítulo I", "Capítulo II"),textChapters("Capítulo I\nHola\n\nCapítulo II\nFin").map { it.second })
    }
    @Test fun chapterAndImportMatching() {
        val outline = listOf(OutlineItem("Capítulo 1",3), OutlineItem("Capítulo 2",13))
        assertEquals(3,existingReading("Árbol", "Arbol: Capítulo I", outline,33)?.first)
        assertEquals(12,existingReading("Árbol", "Arbol: Capítulo 1", outline,33)?.last)
        assertEquals(4,existingReading("Árbol", "Árbol - pp. 5-30 - 7ed3b3ec", outline,33)?.first)
        assertNull(existingReading("Árbol", "Arbolito", outline,33))
        assertNull(existingReading("Árbol", "Árbol - pp. 5-330 - 7ed3b3ec", outline,33))
    }
    @Test fun noMissingTextAcrossChunks() {
        val body = "Un párrafo. Otra oración aquí. ".repeat(200)
        var next = 0
        val out = StringBuilder()
        while (next < body.length) {
            val end = speechBreak(body,next,900)
            assertTrue(end in next+1..next+900)
            out.append(body,next,end)
            next = end
        }
        assertEquals(body,out.toString())
    }
}
