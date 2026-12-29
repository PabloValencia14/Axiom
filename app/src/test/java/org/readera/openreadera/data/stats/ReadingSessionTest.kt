package org.readera.openreadera.data.stats

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingSessionTest {
    @Test fun longPagesAndLastIntervalCountButBackgroundTimeDoesNot() {
        var clock = 0L
        var total = 0L
        var pages = 0
        val session = ReadingSession({ clock }, { ms, count -> total += ms; pages += count })
        session.resume()
        clock += 60_000
        session.flush(1)
        clock += 90_000
        session.pause()
        clock += 900_000
        session.pause()
        session.resume()
        session.resume()
        clock += 10_000
        session.pause()
        assertEquals(160_000L, total)
        assertEquals(1, pages)
    }

    @Test fun inactivityStopsAccruingAndLaterInteractionStartsANewInterval() {
        var clock = 0L
        val intervals = mutableListOf<Long>()
        val session = ReadingSession({ clock }, { elapsed, _ -> intervals += elapsed })
        session.resume()
        clock += 30_000
        session.flush()
        clock += 60_000
        session.flush()
        clock += 120_000
        session.flush()
        assertEquals(listOf(30_000L, 60_000L, 90_000L), intervals)
        clock += 60_000
        session.activity()
        clock += 20_000
        session.pause()
        assertEquals(listOf(30_000L, 60_000L, 90_000L, 20_000L), intervals)
    }

    @Test fun flushIsCappedToAvoidRecordingLongUnobservedGaps() {
        var clock = 0L
        var total = 0L
        val session = ReadingSession({ clock }, { elapsed, _ -> total += elapsed })
        session.resume()
        clock += 10 * 60_000L
        session.flush()
        assertEquals(ReadingSession.DEFAULT_MAX_FLUSH_MS, total)
    }
}
