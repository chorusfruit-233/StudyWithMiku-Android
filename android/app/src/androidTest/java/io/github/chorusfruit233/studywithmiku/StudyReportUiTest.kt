package io.github.chorusfruit233.studywithmiku

import android.graphics.BitmapFactory
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class StudyReportUiTest {
    @get:Rule val compose = createAndroidComposeRule<LayoutTestActivity>()

    @Test fun recordsOpenOfflineReportAndShareAFullSizePng() {
        val today = LocalDate.now()
        val logs = (0L..160).filter { it % 5 != 0L }.associate { days ->
            today.minusDays(days).toString() to DayLog((days % 8 + 1) * 2_700_000L, 3)
        }
        val tasks = listOf(Todo("plan", "阅读", today.toString(), true), Todo("todo", "复习", done = true))
        val site = ReportSiteSnapshot("2026-12-02", 1940, 73176, List(101) { it * 4 })
        val report = YearlyStudyReport.build(today, logs, tasks, DayLog(2_800_000_000L, 500), "", site)
        compose.setContent {
            var open by remember { mutableStateOf(false) }
            MikuTheme(Preferences()) {
                RecordsScreen(logs, tasks, onYearlyReport = { open = true })
                if (open) StudyReportSheet(load = { report }) { open = false }
            }
        }
        compose.onNodeWithText("年度回顾").performScrollTo().performClick()
        compose.waitUntil(12_000) { compose.onAllNodesWithText("保存图片").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("保存图片").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("分享").assertIsDisplayed().assertIsEnabled()
        saveDesignScreenshot("yearly-report")

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = StudyReportImage.render(context, report.copy(chat = ReportChatStats(37, 5, 8, 21)))
        val uri = reportShareUri(context, bitmap)
        try {
            assertEquals("${context.packageName}.reports", uri.authority)
            assertEquals("image/png", context.contentResolver.getType(uri))
            context.contentResolver.openInputStream(uri)!!.use {
                val decoded = BitmapFactory.decodeStream(it)
                assertEquals(1080, decoded.width)
                assertEquals(bitmap.height, decoded.height)
                assertEquals(bitmap.getPixel(100, 100), decoded.getPixel(100, 100))
            }
        } finally {
            context.contentResolver.delete(uri, null, null)
        }
        compose.onNodeWithContentDescription("关闭年度回顾").performClick()
        compose.onNodeWithText("保存图片").assertDoesNotExist()
    }
}
