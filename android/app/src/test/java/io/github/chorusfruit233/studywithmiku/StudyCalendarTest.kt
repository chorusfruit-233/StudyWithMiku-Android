package io.github.chorusfruit233.studywithmiku

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StudyCalendarTest {
    private val day = "2026-12-22"
    private fun calendar(seconds: Double,plans: String = "[]") = JSONObject("""{
        "dailyLog":{"$day":{"studyTime":$seconds,"pomodoros":1},"2026-12-21":{"studyTime":99}},
        "plans":{"$day":$plans}
    }""")

    @Test fun newDayAddsDeltasWhileFirstMergeTakesMaximum() {
        val a = calendar(15.0)
        val b = calendar(25.0)
        fun merged(base: JSONObject?) = StudyCalendar.merge(base,a,b).getJSONObject("dailyLog").getJSONObject(day)
        assertEquals(25,merged(null).getInt("studyTime"))
        assertEquals(40,merged(JSONObject()).getInt("studyTime"))
        assertEquals(30,merged(calendar(10.0)).getInt("studyTime"))
        assertEquals(2,merged(JSONObject()).getInt("pomodoros"))
    }

    @Test fun changesSendBothFieldsAndPlanOnlyDeletionUsesDeleteDates() {
        val before = calendar(10.0,"""[{"id":1}]""")
        before.getJSONObject("plans").put("2026-12-23",org.json.JSONArray("""[{"id":9}]"""))
        val diff = StudyCalendar.diff(before,calendar(10.0))
        assertEquals(1,diff.getJSONObject("dailyLog").length())
        assertEquals(10,diff.getJSONObject("dailyLog").getJSONObject(day).getInt("studyTime"))
        assertEquals(0,diff.getJSONObject("plans").getJSONArray(day).length())
        assertEquals("2026-12-23",diff.getJSONArray("deleteDates").getString(0))
        assertEquals(0,StudyCalendar.diff(before,before).length())
    }

    @Test fun freshRemoteIsReadBeforeWritingOnlyChangedDates() {
        MockWebServer().use { server ->
            server.start()
            val api = StudyApi(server.url("/").toString().trimEnd('/'))
            val base = calendar(10.0,"""[{"id":1,"text":"old"}]""")
            val remote = calendar(15.0,"""[{"id":1,"text":"other device"},{"id":2}]""")
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setBody(JSONObject().put("data",remote).toString()))
            server.enqueue(MockResponse().setResponseCode(204))
            val saved = api.push("test",CloudStudy(calendar=calendar(20.25)),CloudStudy(calendar=base))
            assertEquals(25,saved.calendar.getJSONObject("dailyLog").getJSONObject(day).getInt("studyTime"))
            assertEquals("/api/study/data",server.takeRequest().path)
            assertEquals("GET",server.takeRequest().method)
            val put = server.takeRequest()
            assertEquals("PUT",put.method)
            val payload = JSONObject(put.body.readUtf8())
            assertEquals(1,payload.getJSONObject("dailyLog").length())
            assertEquals(25,payload.getJSONObject("dailyLog").getJSONObject(day).getInt("studyTime"))
            assertEquals(2,payload.getJSONObject("plans").getJSONArray(day).length())
        }
    }

    @Test fun firstLoginProtectsCloudSettingsAndMergesCountdownsById() {
        val a = JSONObject("""{"settings":{"focusDuration":35,"breakDuration":10,"countdowns":[{"id":1,"title":"a"},{"id":2}]}}""")
        val b = JSONObject("""{"settings":{"focusDuration":40,"breakDuration":5,"countdowns":[{"id":1,"title":"b"},{"id":3}]}}""")
        val result = StudyDataMerge.merge(null,a,b).getJSONObject("settings")
        assertEquals(40,result.getInt("focusDuration"))
        assertEquals(10,result.getInt("breakDuration"))
        assertEquals(3,result.getJSONArray("countdowns").length())
        assertEquals("b",result.getJSONArray("countdowns").getJSONObject(0).getString("title"))
    }

    @Test fun rolloverAddsConcurrentProgressAndRetainsLocalFractions() {
        fun data(date: String,time: Double) = JSONObject("""{"stats":{"lastDate":"$date","todayStudyTime":$time}}""")
        val merged = StudyDataMerge.merge(data("2026-12-21",300.0),data(day,20.25),data(day,10.0))
        assertEquals(30.25,merged.getJSONObject("stats").getDouble("todayStudyTime"),0.0)
        val cal = StudyCalendar.merge(calendar(20.0),calendar(20.25),calendar(30.0))
        assertEquals(30.25,cal.getJSONObject("dailyLog").getJSONObject(day).getDouble("studyTime"),0.0)
    }
}
