package org.readera.openreadera.tts

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ElevenProgressTest {
    private val export = ReadingExport(File("sample.txt"), listOf(4 to "hola mundo", 6 to "tres veces"))
    @Test fun followsBoundaries() {
        assertEquals(4 to 5, export.position(400, 1000))
        assertEquals(6 to 0, export.position(500, 1000))
        assertEquals(6 to 5, export.position(1000, 1000))
        assertNull(export.position(-1, 1000))
        assertNull(export.position(0, 0))
    }

    @Test fun clockTracksTailPauseAndSeek() {
        val clock = ElevenClock()
        assertEquals(1200L, clock.read(1000, 2000, 100, 300, 1f, true))
        assertEquals(2100L, clock.read(2000, 2000, 1000, 1100, 1f, true))
        assertEquals(3000L, clock.read(2000, 2000, 1900, 2000, 1f, true))
        assertEquals(3000L, clock.read(2000, 2000, 2100, 5000, 0f, false))
        assertEquals(3100L, clock.read(2000, 2000, 5000, 5100, 1f, true))
        assertEquals(400L, clock.read(400, 2000, 5200, 5200, 1f, true))
    }
}
