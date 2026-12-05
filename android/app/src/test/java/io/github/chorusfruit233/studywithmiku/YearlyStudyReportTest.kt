package io.github.chorusfruit233.studywithmiku

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class YearlyStudyReportTest {
    private val end = LocalDate.of(2026, 12, 1)
    private val site = ReportSiteSnapshot("2026-12-02", 1940, 73176, List(101) { it })

    @Test fun reportUsesLocalCalendarDaysAndCapsEachDayBeforeAddingTime() {
        val report = YearlyStudyReport.build(end, mapOf(
            "2025-12-01" to DayLog(99_999_999L, 81),
            "2025-12-02" to DayLog(108_000_000L, 8),
            "2026-01-31" to DayLog(3_600_000L, 2),
            "2026-02-01" to DayLog(7_200_000L, 3),
            "2026-02-02" to DayLog(14_400_000L, 4),
            "2026-12-01" to DayLog(60_000L, 1),
            "2026-12-02" to DayLog(99_999_999L, 82),
        ), listOf(
            Todo("1", "旧计划", "2025-12-01", true),
            Todo("2", "范围内", "2026-12-01", true),
            Todo("3", "范围内", "2026-02-01"),
            Todo("4", "待办", done = true),
        ), DayLog(200_000_000L, 44), "Miku fixture", site)

        assertEquals(LocalDate.of(2025, 12, 2), report.start)
        assertEquals(end, report.end)
        assertEquals(365, report.days.size)
        assertEquals(111_660_000L, report.focusMillis)
        assertEquals(18L, report.pomodoros)
        assertEquals(5, report.activeDays)
        assertEquals(3, report.longestStreak)
        assertEquals(ReportDay(report.start, 86_400_000L, 8), report.busiestDay)
        assertEquals(ReportCompletion(1, 2), report.plans)
        assertEquals(ReportCompletion(1, 1), report.todos)
        assertEquals(31, report.percentile)
        assertEquals(listOf(4, 2, 3, 4, 1), report.days.filter { it.millis > 0 }.map { reportHeatLevel(it.millis) })
    }

    @Test fun missingOptionalStatsStillProducesAReportWhenThereIsStudyActivity() {
        val empty = YearlyStudyReport.build(end, emptyMap(), emptyList(), DayLog(), "", site.copy(hoursPercentile = emptyList()))
        assertFalse(empty.hasActivity)
        assertNull(empty.percentile)
        assertTrue(empty.copy(chat = ReportChatStats(4, 1, 2, 7)).hasActivity)
        val offline = YearlyStudyReport.build(end, mapOf(end.toString() to DayLog(1000)), emptyList(), DayLog(1000), "", site)
        assertTrue(offline.hasActivity)
        assertNull(offline.chat)
    }
}
