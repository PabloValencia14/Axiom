package org.readera.openreadera.tts

import org.junit.Assert.*
import org.junit.Test
import org.readera.openreadera.engine.OutlineItem

class NarrationTest {
    @Test fun chapterEndIncludesSubsections() {
        val chapters = listOf(OutlineItem("A", 0, children = listOf(OutlineItem("a", 1), OutlineItem("b", 5))), OutlineItem("B", 8))
        assertEquals(listOf(7,4,7,10), chapterLimits(chapters,11).map { it.second })
    }
    @Test fun timingUsesUtf16Offsets() {
        val cues = wordCues("¡Hola!  Qué tal", 24000)
        assertEquals(listOf(0,8,12), cues.map { it.second })
        assertEquals(0L,cues.first().first)
        assertTrue(cues.zipWithNext().all { (a,b) -> a.first < b.first && b.first < 24000 })
    }
    @Test fun stepWordCrossesSentencesAndClamps() {
        val sentences = listOf("Uno dos", "Tres cuatro")
        assertEquals(0 to 4, stepWordOffset(sentences, 0, 0, 1))
        assertEquals(1 to 0, stepWordOffset(sentences, 0, 4, 1))
        assertEquals(0 to 4, stepWordOffset(sentences, 1, 0, -1))
        assertEquals(0 to 0, stepWordOffset(sentences, 0, 0, -5))
        assertEquals(1 to 5, stepWordOffset(sentences, 1, 5, 5))
    }
    @Test fun seekWordTargetMapsOffsetToWordStart() {
        val sentences = listOf("Inés abrió", "el cuaderno")
        val offsets = listOf(0, 11)
        assertEquals(0 to 5, seekWordTarget(offsets, sentences, 7))
        assertEquals(1 to 3, seekWordTarget(offsets, sentences, 16))
        assertEquals(0 to 0, seekWordTarget(offsets, sentences, -3))
    }
    @Test fun markersFollowPcmNotCallbackArrival() {
        val cues = elevenCues("uno dos tres", 12000, listOf(Triple(0,0,3),Triple(4000,4,7),Triple(0,8,12)))
        assertEquals(listOf(0,4,8),cues.map { it.second })
        assertEquals(8000L,cues.last().first)
    }
}
