package io.github.chorusfruit233.studywithmiku

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Real Android SharedPreferences and native data projection, with isolated synthetic profiles. */
class StudyPersistenceTest {
    private fun isolated(test: (Context) -> Unit) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "sync_fixture_${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(ignored: String,mode: Int) = target.getSharedPreferences(name,mode)
        }
        try { test(context) } finally { target.deleteSharedPreferences(name) }
    }
    private fun legacyDate(day: LocalDate) = day.format(DateTimeFormatter.ofPattern("EEE MMM dd yyyy",Locale.US))
    private fun remote(): CloudStudy {
        val today = LocalDate.now()
        return CloudStudy(JSONObject("""{
            "stats":{"totalStudyTime":2400.5,"totalPomodoros":4,"todayStudyTime":600.5,"todayPomodoros":1,"lastDate":"${legacyDate(today)}"},
            "todos":[{"id":123,"text":"Cloud task","completed":true,"pinned":true}],
            "settings":{"focusDuration":40,"breakDuration":8,"countdowns":[{"id":7,"title":"Exam","date":"2027-01-01"}]},
            "futureField":"preserved"
        }"""),JSONObject("""{
            "dailyLog":{"$today":{"studyTime":600.5,"pomodoros":1}},
            "plans":{"$today":[{"id":456,"text":"Cloud plan","done":true,"color":"#39c5bb"}]}
        }"""))
    }
    @Test fun deviceVolumeStaysLocalAndOnlyValidCountdownsAreImported() = isolated { context ->
        val store = MikuStore(context)
        val revision = store.revision.value
        store.updatePreferences(store.prefs.value.copy(notificationVolume = .25f))
        assertEquals(revision,store.revision.value)
        store.switchStudyOwner("other")
        val data = remote()
        val settings = data.data.getJSONObject("settings")
        settings.put("notificationVolume",.9)
        settings.getJSONArray("countdowns").put(JSONObject("""{"title":"bad","date":"2027-01-01"}"""))
            .put(JSONObject("""{"id":"broken","title":"  ","date":"2027-01-02"}"""))
        store.applyStudy(data)
        val reopened = MikuStore(context)
        assertEquals(.25f,reopened.prefs.value.notificationVolume,0f)
        assertEquals("Exam",reopened.countdowns.value.single().title)
        assertFalse(reopened.studySnapshot().data.getJSONObject("settings").has("notificationVolume"))
        assertTrue(reopened.addCountdown("First","2027-02-01"))
        assertTrue(reopened.addCountdown("Second","2027-02-01"))
        assertEquals(3,reopened.countdowns.value.map { it.id }.distinct().size)
    }

    @Test fun cloudStatsTasksCalendarAndSettingsSurviveStoreRecreation() = isolated { context ->
        val remote = remote()
        val store = MikuStore(context)
        store.switchStudyOwner("fixture-account")
        store.applyStudy(remote)
        store.rememberAppliedStudy(store.studySnapshot())
        val reopened = MikuStore(context)
        assertEquals("fixture-account",reopened.studyOwner)
        assertEquals(2_400_500L,reopened.studyTotals().millis)
        assertEquals(4,reopened.studyTotals().sessions)
        assertEquals(600_500L,reopened.logs.value[LocalDate.now().toString()]!!.millis)
        assertEquals(2,reopened.todos.value.size)
        assertTrue(reopened.todos.value.all { it.done })
        assertEquals(2400,reopened.prefs.value.focusSeconds)
        assertEquals(480,reopened.prefs.value.breakSeconds)
        assertEquals("Exam",reopened.countdowns.value.single().title)
        assertTrue(StudyProtocol.sameStudy(remote,reopened.lastCloudStudy()!!))
        assertTrue(StudyProtocol.sameLocalStudy(reopened.studySnapshot(),reopened.lastAppliedStudy()!!))
        assertEquals("preserved",reopened.studySnapshot().data.getString("futureField"))
    }
    @Test fun acceptedSnapshotIsBackedUpAndRestoredForEachAccount() = isolated { context ->
        val store = MikuStore(context)
        store.switchStudyOwner("fixture-a"); store.applyStudy(remote())
        val accepted = store.studySnapshot(); store.rememberAppliedStudy(accepted,pendingUpload = true)
        store.switchStudyOwner("fixture-b")
        assertNull(store.lastCloudStudy()); assertNull(store.lastAppliedStudy())
        assertFalse(store.pendingStudyUpload)
        assertEquals(0L,store.studyTotals().millis)
        store.switchStudyOwner("")
        assertNull(store.lastAppliedStudy())
        store.switchStudyOwner("fixture-a")
        val reopened = MikuStore(context)
        assertEquals("fixture-a",reopened.studyOwner)
        assertTrue(StudyProtocol.sameLocalStudy(accepted,reopened.lastAppliedStudy()!!))
        assertTrue(reopened.pendingStudyUpload)
        assertEquals(2_400_500L,reopened.studyTotals().millis)
    }
    @Test fun decimalCreditAndUnknownItemFieldsSurviveNativeRoundTrip() = isolated { context ->
        val remote = remote()
        remote.data.getJSONObject("stats").put("totalStudyTime",2400.501)
        remote.data.getJSONObject("settings").put("focusDuration",6.1)
        remote.data.getJSONArray("todos").getJSONObject(0).put("futureTodo","keep")
        remote.data.getJSONObject("settings").getJSONArray("countdowns").getJSONObject(0).put("futureCountdown","keep")
        remote.calendar.getJSONObject("dailyLog").getJSONObject(LocalDate.now().toString()).put("futureDay","keep")
        remote.calendar.getJSONObject("plans").getJSONArray(LocalDate.now().toString()).getJSONObject(0).put("futurePlan","keep")
        val store = MikuStore(context)
        store.switchStudyOwner("fixture-account"); store.applyStudy(remote)
        val reopened = MikuStore(context)
        val snapshot = reopened.studySnapshot()
        assertEquals(2_400_501L,reopened.studyTotals().millis)
        assertEquals(366,reopened.prefs.value.focusSeconds)
        assertEquals("keep",snapshot.data.getJSONArray("todos").getJSONObject(0).getString("futureTodo"))
        assertEquals("keep",snapshot.data.getJSONObject("settings").getJSONArray("countdowns").getJSONObject(0).getString("futureCountdown"))
        assertEquals("keep",snapshot.calendar.getJSONObject("dailyLog").getJSONObject(LocalDate.now().toString()).getString("futureDay"))
        assertEquals("keep",snapshot.calendar.getJSONObject("plans").getJSONArray(LocalDate.now().toString()).getJSONObject(0).getString("futurePlan"))
    }

    @Test fun nonFiniteLegacySettingsCannotPoisonNativePreferenceStorage() = isolated { context ->
        val remote = remote()
        remote.data.getJSONObject("settings").put("focusDuration","NaN").put("breakDuration","Infinity")
            .put("countdownDuration","NaN").put("notificationVolume","NaN")
        val store = MikuStore(context); val before = store.prefs.value
        store.switchStudyOwner("fixture-account"); store.applyStudy(remote)
        val reopened = MikuStore(context)
        assertEquals(before.focusSeconds,reopened.prefs.value.focusSeconds)
        assertEquals(before.breakSeconds,reopened.prefs.value.breakSeconds)
        assertEquals(before.countdownSeconds,reopened.prefs.value.countdownSeconds)
        assertEquals(0.6f,reopened.prefs.value.notificationVolume,0.0f)
        assertEquals(2_400_500L,reopened.studyTotals().millis)
        assertTrue(reopened.prefs.value.notificationVolume.isFinite())
    }
    @Test fun applyingUploadedMergePreservesRunningClockAndRevisionAcrossRecreation() = isolated { context ->
        val store = MikuStore(context)
        store.switchStudyOwner("fixture-account"); store.applyStudy(remote())
        val clock = FocusClock(running = true,remainingMs = 123000,lastTickMs = 1000,elapsedMs = 45000)
        store.saveClock(clock,42)
        val before = context.getSharedPreferences("fixture",0).getString("clock",null)
        assertNotNull(before)
        val saved = remote().also { it.data.put("revision",7); it.data.getJSONObject("stats").put("totalStudyTime",2500.5) }
        store.applyUploadedStudy(saved)
        val reopened = MikuStore(context)
        assertEquals(before,context.getSharedPreferences("fixture",0).getString("clock",null))
        assertEquals(7,reopened.lastCloudStudy()!!.data.getInt("revision"))
        assertEquals(2_500_500L,reopened.studyTotals().millis)
    }

    @Test fun isoTodayCreditSurvivesSparseCalendarAndOvernightRecording() = isolated { context ->
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        val stats = JSONObject().put("totalStudyTime",300).put("totalPomodoros",2)
            .put("todayStudyTime",90.5).put("todayPomodoros",1).put("lastDate",today.toString())
        val store = MikuStore(context)
        store.applyStudy(CloudStudy(JSONObject().put("stats",stats)))
        assertEquals(DayLog(90_500L,1),store.logs.value[today.toString()])

        val midnight = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        store.record(2_000L,completed = true,endingWallMs = midnight+1_000L)
        store.saveClock(FocusClock(),0)
        val reopened = MikuStore(context)
        assertEquals(DayLog(1_000L,0),reopened.logs.value[yesterday.toString()])
        assertEquals(DayLog(91_500L,2),reopened.logs.value[today.toString()])
        assertEquals(DayLog(302_000L,3),reopened.studyTotals())
        val saved = reopened.studySnapshot().data.getJSONObject("stats")
        assertEquals(today.toString(),saved.getString("lastDate"))
        assertEquals(91.5,saved.getDouble("todayStudyTime"),0.0)
        assertEquals(2,saved.getInt("todayPomodoros"))
    }

    @Test fun mergedTodayCreditSchedulesCalendarFollowupWithoutPausingRunningTimer() = isolated { context ->
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val today = LocalDate.now()
            fun document(time: Int,revision: Int,date: String = today.toString()) = CloudStudy(JSONObject().put("revision",revision)
                .put("stats",JSONObject().put("totalStudyTime",time).put("todayStudyTime",time).put("lastDate",date)),
                JSONObject().put("dailyLog",JSONObject().put(today.toString(),JSONObject().put("studyTime",time))))
            val base = document(100,1,legacyDate(today))
            val store = MikuStore(context).apply { autoSync = false; switchStudyOwner("fixture"); applyStudy(base) }
            var pauses = 0
            val timer = object : StudySyncTimer {
                override val state = kotlinx.coroutines.flow.MutableStateFlow(FocusClock(running = true))
                override fun pause() { pauses++ }
                override fun flush() {}
                override fun restoreFromStore() {}
            }
            val account = object : StudySyncAccount {
                override val state = kotlinx.coroutines.flow.MutableStateFlow(AccountState("fixture","Miku",Long.MAX_VALUE))
                override fun token() = "fixture-token"
                override fun expire() {}
                override fun logout() {}
            }
            var writes = 0
            val api = object : StudySyncApi {
                override fun fetch(token: String) = base
                override fun push(token: String,study: CloudStudy) { error("Revision upload expected") }
                override fun push(token: String,study: CloudStudy,baseline: CloudStudy?): CloudStudy {
                    writes++
                    return if (writes == 1) CloudStudy(document(190,2).data,study.calendar)
                    else {
                        assertEquals(190.0,study.calendar.getJSONObject("dailyLog").getJSONObject(today.toString()).getDouble("studyTime"),0.0)
                        study.copy(data = StudyProtocol.deepCopy(study.data).put("revision",3))
                    }
                }
            }
            val sync = CloudSync(store,timer,account,api,kotlinx.coroutines.Dispatchers.Main.immediate)
            try {
                sync.start(); assertTrue(sync.state.value.ready)
                val before = pauses
                store.record(60_000,false)
                sync.syncNow()
                assertTrue(store.pendingStudyUpload); assertEquals(190_000L,store.studyTotals().millis)
                sync.syncNow()
                assertFalse(store.pendingStudyUpload); assertEquals(2,writes)
                assertEquals(before,pauses); assertTrue(timer.state.value.running)
            } finally { sync.close() }
        }
    }


    @Test fun partialUploadTracksRemoteTimeSeparatelyFromLocalHistoryAcrossProfiles() = isolated { context ->
        val store = MikuStore(context)
        store.switchStudyOwner("fixture-account")
        val local = remote()
        local.calendar.put("extra","preserved")
        store.applyStudy(local)
        val accepted = remote()
        accepted.data.getJSONObject("stats").put("totalStudyTime",900)
        store.rememberPartialCloud(accepted)
        store.rememberAppliedStudy(store.studySnapshot(),pendingUpload = true)
        val reopened = MikuStore(context)
        reopened.switchStudyOwner("other")
        assertNull(reopened.lastCloudStudy())
        reopened.switchStudyOwner("fixture-account")
        assertTrue(reopened.pendingStudyUpload)
        assertEquals(900,reopened.lastCloudStudy()!!.data.getJSONObject("stats").getInt("totalStudyTime"))
        assertEquals(2_400_500L,reopened.studyTotals().millis)
        assertEquals("preserved",reopened.studySnapshot().calendar.getString("extra"))
        reopened.rememberCloud(local)
        assertEquals(2400.5,MikuStore(context).lastCloudStudy()!!.data.getJSONObject("stats").getDouble("totalStudyTime"),0.0)
    }

    @Test fun locationPreferenceClearsCacheAndFiltersOutboxWithoutGps() = isolated { context ->
        val disk = context.getSharedPreferences("online_extras",Context.MODE_PRIVATE)
        disk.edit().putString("location","广东").putLong("location_time",System.currentTimeMillis()).apply()
        val extras = OnlineExtras(context)
        assertEquals("广东",extras.messageLocation())
        assertEquals("",extras.filterLocation("表外地名"))
        extras.shareLocation = false
        assertFalse(disk.contains("location"))
        assertEquals("",extras.filterLocation("广东"))
        val reopened = OnlineExtras(context)
        assertEquals("",reopened.messageLocation())
        assertFalse(reopened.shareLocation)
    }
}
