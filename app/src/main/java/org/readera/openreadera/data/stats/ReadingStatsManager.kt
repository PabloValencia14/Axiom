package org.readera.openreadera.data.stats

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.*

data class StatsSummary(
    val currentStreakDays: Int,
    val bestStreakDays: Int,
    val todayMinutes: Int,
    val totalHours: Float,
    val totalPagesRead: Int,
    val weeklyMinutes: List<Pair<String, Int>> // e.g. ("Lun", 35), ("Mar", 45)...
)

class ReadingStatsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("openreadera_stats", Context.MODE_PRIVATE)

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val dayNameFormat = SimpleDateFormat("EEE", Locale("es", "ES"))

    @Synchronized
    fun recordReadingTime(elapsedMs: Long, pagesTurned: Int = 0, format: String = "other") {
        if (elapsedMs <= 0 && pagesTurned <= 0) return
        val todayStr = dateFormat.format(Date())
        val elapsedSeconds = maxOf(0L, elapsedMs / 1000)

        val currentTodaySecs = prefs.getLong("day_sec_$todayStr", 0L) + elapsedSeconds
        val totalSecs = prefs.getLong("total_seconds", 0L) + elapsedSeconds
        val totalPages = prefs.getInt("total_pages_read", 0) + maxOf(0, pagesTurned)
        val normalizedFormat = normalizeFormat(format)
        val formatSeconds = prefs.getLong("format_sec_$normalizedFormat", 0L) + elapsedSeconds
        val formatPages = prefs.getInt("format_pages_$normalizedFormat", 0) + maxOf(0, pagesTurned)

        val lastDay = prefs.getString("last_reading_date", null)
        var streak = prefs.getInt("current_streak", 0)
        var bestStreak = prefs.getInt("best_streak", 0)

        if (lastDay == null) {
            streak = 1
        } else if (lastDay != todayStr) {
            streak = try {
                val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
                val yesterdayStr = dateFormat.format(yesterday.time)
                if (lastDay == yesterdayStr) streak + 1 else 1
            } catch (_: Exception) {
                1
            }
        }
        if (streak > bestStreak) bestStreak = streak

        prefs.edit()
            .putLong("day_sec_$todayStr", currentTodaySecs)
            .putLong("total_seconds", totalSecs)
            .putInt("total_pages_read", totalPages)
            .putLong("format_sec_$normalizedFormat", formatSeconds)
            .putInt("format_pages_$normalizedFormat", formatPages)
            .putInt("current_streak", streak)
            .putInt("best_streak", bestStreak)
            .putString("last_reading_date", todayStr)
            .apply()
    }

    fun getSecondsPerPage(format: String = "other"): Float {
        val normalizedFormat = normalizeFormat(format)
        val totalPages = prefs.getInt("format_pages_$normalizedFormat", 0)
        val totalSecs = prefs.getLong("format_sec_$normalizedFormat", 0L)
        if (totalPages < 5 || totalSecs <= 0L) return DEFAULT_SECONDS_PER_PAGE
        return (totalSecs.toFloat() / totalPages.toFloat()).coerceIn(15f, 300f)
    }

    private fun normalizeFormat(format: String): String = when (format.lowercase(Locale.ROOT)) {
        "epub", "mobi", "azw", "azw3", "fb2" -> "ebook"
        "pdf" -> "pdf"
        else -> "other"
    }

    companion object {
        internal const val DEFAULT_SECONDS_PER_PAGE = 68f
    }

    fun getStatsSummary(): StatsSummary {
        val todayStr = dateFormat.format(Date())
        val todaySecs = prefs.getLong("day_sec_$todayStr", 0L)
        val todayMinutes = (todaySecs / 60).toInt()

        val totalSecs = prefs.getLong("total_seconds", 0L)
        val totalHours = totalSecs / 3600f

        val yesterdayStr = dateFormat.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.time)
        val lastDay = prefs.getString("last_reading_date", null)
        val currentStreak = if (lastDay == todayStr || lastDay == yesterdayStr)
            prefs.getInt("current_streak", 0) else 0
        val bestStreak = prefs.getInt("best_streak", 0)
        val totalPagesRead = prefs.getInt("total_pages_read", 0)

        // Weekly breakdown (last 7 days)
        val weekly = mutableListOf<Pair<String, Int>>()
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -6)

        for (i in 0 until 7) {
            val dStr = dateFormat.format(cal.time)
            val dName = dayNameFormat.format(cal.time).replace(".", "").replaceFirstChar { it.uppercase() }
            val secs = prefs.getLong("day_sec_$dStr", 0L)
            weekly.add(dName to (secs / 60).toInt())
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }

        return StatsSummary(
            currentStreakDays = currentStreak,
            bestStreakDays = maxOf(currentStreak, bestStreak),
            todayMinutes = todayMinutes,
            totalHours = totalHours,
            totalPagesRead = totalPagesRead,
            weeklyMinutes = weekly
        )
    }
}
