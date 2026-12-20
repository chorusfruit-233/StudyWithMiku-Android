package io.github.chorusfruit233.studywithmiku

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StudyWriteRecoveryTest {
    private fun study(seconds: Double,rev: Int? = null) = CloudStudy(JSONObject("""{
        "stats":{"totalStudyTime":$seconds,"todayStudyTime":$seconds,"lastDate":"2026-12-20"},
        "todos":[{"id":1,"text":"task"}],"settings":{"focusDuration":6.1}
    }""").apply { if (rev != null) put("revision",rev) })
    private fun response(study: CloudStudy,status: Int = 200) =
        MockResponse().setResponseCode(status).setBody(JSONObject().put("data",study.data).toString())
    private fun mock(test: (MockWebServer,StudyApi) -> Unit) {
        MockWebServer().use { server ->
            server.start()
            test(server,StudyApi(server.url("/").toString().trimEnd('/')))
        }
    }

    @Test fun serverCommittedBefore500ChecksAllFieldsAndDoesNotReplayTime() = mock { server,api ->
        for (rev in listOf(null,4)) {
            val original = study(90.875,rev)
            val remote = study(90.0,rev?.plus(1))
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(response(remote))
            server.enqueue(MockResponse().setResponseCode(204))
            val saved = api.push("fixture",original,study(60.0,rev))
            assertTrue(StudyProtocol.sameJson(saved.data,remote.data))
            val upload = server.takeRequest()
            assertEquals("PUT",upload.method)
            val payload = JSONObject(upload.body.readUtf8())
            assertEquals(90.0,payload.getJSONObject("stats").getDouble("totalStudyTime"),0.0)
            assertEquals(rev != null,payload.has("expectedRevision"))
            val check = server.takeRequest()
            assertEquals("GET",check.method)
            assertEquals("/api/study/data",check.path)
            assertEquals("no-store",check.getHeader("Cache-Control"))
            assertEquals("Bearer fixture",check.getHeader("Authorization"))
            assertEquals("/api/study/calendar",server.takeRequest().path)
        }
        assertEquals(6,server.requestCount)
    }

    @Test fun conflictThenAmbiguousSaveConfirmsRebasedCountersAndRevision() = mock { server,api ->
        server.enqueue(response(study(120.0,5),409))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(response(study(150.0,6)))
        server.enqueue(MockResponse().setResponseCode(204))
        val saved = api.push("fixture",study(90.875,4),study(60.0,4))
        assertEquals(6,saved.data.getInt("revision"))
        assertEquals(4,server.requestCount)
        for ((rev,seconds) in listOf(4 to 90,5 to 150)) {
            val body = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals(rev,body.getInt("expectedRevision"))
            val stats = body.getJSONObject("stats")
            assertEquals(seconds.toDouble(),stats.getDouble("todayStudyTime"),0.0)
            assertEquals(seconds.toDouble(),stats.getDouble("totalStudyTime"),0.0)
        }
    }

    @Test fun unconfirmedWriteRetainsOriginalFailureAndSkipsCalendar() = mock { server,api ->
        val changedTodo = study(90.0,5).apply { data.getJSONArray("todos").getJSONObject(0).put("text","web edit") }
        for (reply in listOf(response(study(90.0,4)),response(study(90.0)),response(changedTodo),
                response(study(61.0,5)),MockResponse().setResponseCode(503),MockResponse().setBody("{}"))) {
            server.enqueue(MockResponse().setResponseCode(500).setHeader("CF-Ray","123456789abcdef0-SIN").setBody("private"))
            server.enqueue(reply)
            val error = assertThrows(StudyApiException::class.java) { api.push("fixture",study(90.875),study(60.0,4)) }
            assertEquals(500,error.status)
            assertTrue(error.message!!.contains("上传学习资料"))
            assertTrue(error.message!!.contains("123456789abcdef0-SIN"))
            assertFalse(error.message!!.contains("private"))
            assertEquals("PUT",server.takeRequest().method)
            assertEquals("GET",server.takeRequest().method)
        }
        assertEquals(12,server.requestCount)
    }

    @Test fun expiredSessionDuringConfirmationIsReported() = mock { server,api ->
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(401))
        val error = assertThrows(StudyApiException::class.java) { api.push("fixture",study(90.0),study(60.0)) }
        assertEquals(401,error.status)
        assertEquals(2,server.requestCount)
    }
}
