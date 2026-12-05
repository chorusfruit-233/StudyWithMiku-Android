package io.github.chorusfruit233.studywithmiku

import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.roundToInt

internal val studySiteOpeningDay: LocalDate = LocalDate.of(2025, 12, 2)

internal data class ReportChatStats(
    val messages: Long,
    val stickers: Long,
    val activeDays: Long,
    val topSticker: Int?,
)

internal data class ReportSiteSnapshot(
    val date: String,
    val learners: Int,
    val totalHours: Int,
    val hoursPercentile: List<Int>,
) {
    fun percentile(hours: Int): Int? {
        if (hoursPercentile.isEmpty()) return null
        if (hours >= hoursPercentile.last()) return 100
        if (hours <= hoursPercentile.first()) return 0
        return hoursPercentile.indexOfLast { it <= hours }.coerceIn(0, 99)
    }

    companion object {
        fun read(json: JSONObject): ReportSiteSnapshot {
            val table = json.getJSONArray("hoursPercentile")
            return ReportSiteSnapshot(json.getString("date"), json.getInt("learners"),
                json.getInt("totalHours"), List(table.length(), table::getInt))
        }
    }
}

internal data class ReportDay(val date: LocalDate, val millis: Long, val pomodoros: Int)
internal data class ReportCompletion(val done: Int, val total: Int)

internal data class YearlyStudyReport(
    val days: List<ReportDay>,
    val focusMillis: Long,
    val pomodoros: Long,
    val activeDays: Int,
    val longestStreak: Int,
    val busiestDay: ReportDay?,
    val plans: ReportCompletion,
    val todos: ReportCompletion,
    val lifetimeMillis: Long,
    val nickname: String,
    val site: ReportSiteSnapshot,
    val chat: ReportChatStats? = null,
) {
    val start get() = days.first().date
    val end get() = days.last().date
    val hasActivity get() = focusMillis > 0 || pomodoros > 0 || (chat?.messages ?: 0) > 0
    val percentile get() = site.percentile((focusMillis / 3_600_000.0).roundToInt())

    companion object {
        fun build(
            end: LocalDate,
            logs: Map<String, DayLog>,
            tasks: List<Todo>,
            lifetime: DayLog,
            nickname: String,
            site: ReportSiteSnapshot,
        ): YearlyStudyReport {
            val start = end.minusDays(364)
            val startKey = start.toString()
            val endKey = end.toString()
            val days = List(365) { i ->
                val date = start.plusDays(i.toLong())
                val log = logs[date.toString()] ?: DayLog()
                ReportDay(date, log.millis.coerceIn(0L, 86_400_000L), log.sessions.coerceAtLeast(0))
            }
            var streak = 0
            var longest = 0
            for (day in days) {
                streak = if (day.millis > 0) streak + 1 else 0
                longest = maxOf(longest, streak)
            }
            val plans = tasks.filter { it.date in startKey..endKey }
            val todos = tasks.filter { it.date.isEmpty() }
            return YearlyStudyReport(
                days = days,
                focusMillis = days.sumOf { it.millis },
                pomodoros = days.sumOf { it.pomodoros.toLong() },
                activeDays = days.count { it.millis > 0 },
                longestStreak = longest,
                busiestDay = days.maxBy { it.millis }.takeIf { it.millis > 0 },
                plans = ReportCompletion(plans.count { it.done }, plans.size),
                todos = ReportCompletion(todos.count { it.done }, todos.size),
                lifetimeMillis = lifetime.millis.coerceAtLeast(0),
                nickname = nickname,
                site = site,
            )
        }
    }
}

internal fun reportHeatLevel(millis: Long): Int = when {
    millis <= 0 -> 0
    millis < 3_600_000L -> 1
    millis < 7_200_000L -> 2
    millis < 14_400_000L -> 3
    else -> 4
}
