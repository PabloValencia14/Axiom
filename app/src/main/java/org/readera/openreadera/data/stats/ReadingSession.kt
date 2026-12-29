package org.readera.openreadera.data.stats

internal class ReadingSession(
    private val clock: () -> Long,
    private val record: (Long, Int) -> Unit,
    private val inactivityTimeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS,
    private val maxFlushMs: Long = DEFAULT_MAX_FLUSH_MS
) {
    private var started: Long? = null
    private var lastActivity: Long? = null

    fun resume() {
        if (started == null) {
            started = clock()
            lastActivity = started
        }
    }

    fun activity() {
        if (started == null) {
            resume()
            return
        }
        val now = clock()
        // Keep sub-second touches in the current interval. Only split at an idle gap.
        if (now - (lastActivity ?: now) >= inactivityTimeoutMs) {
            flushAt(now, 0)
            started = now
        }
        lastActivity = now
    }

    fun flush(pages: Int = 0) {
        flushAt(clock(), pages)
    }

    private fun flushAt(now: Long, pages: Int) {
        val start = started
        if (start == null) {
            if (pages > 0) record(0L, pages)
            return
        }
        val activeUntil = minOf(now, (lastActivity ?: start) + inactivityTimeoutMs)
        val elapsed = (activeUntil - start).coerceIn(0L, maxFlushMs)
        if (elapsed > 0 || pages > 0) record(elapsed, pages)
        if (now - (lastActivity ?: start) >= inactivityTimeoutMs) {
            started = null
            lastActivity = null
        } else {
            started = now
        }
    }

    fun pause() {
        flush()
        started = null
        lastActivity = null
    }

    companion object {
        internal const val DEFAULT_INACTIVITY_TIMEOUT_MS = 3 * 60 * 1000L
        internal const val DEFAULT_MAX_FLUSH_MS = 2 * 60 * 1000L
    }
}
