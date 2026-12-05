package io.github.chorusfruit233.studywithmiku

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ReportChatApiTest {
    @Test fun sendsOnlyBearerToStatsEndpointAndReadsTheOriginalCounts() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"messages":37,"stickers":5,"daysTogether":8,"topSticker":"[sticker:21]"}"""))
            val api = ReportChatApi(server.url("/").toString())
            assertNull(api.fetch(""))
            assertEquals(0, server.requestCount)
            assertEquals(ReportChatStats(37, 5, 8, 21), api.fetch("fixture"))
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/me/stats", request.path)
            assertEquals(STUDY_SITE, request.getHeader("Origin"))
            assertEquals("Bearer fixture", request.getHeader("Authorization"))
            assertNull(request.getHeader("Cookie"))
        }
    }

    @Test fun unavailableWorkerDoesNotBlockLocalReportOrFollowARedirect() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/other").toString()))
            server.enqueue(MockResponse().setBody("""{"messages":"bad response"}"""))
            val api = ReportChatApi(server.url("/").toString())
            repeat(3) { assertNull(api.fetch("fixture")) }
            assertEquals(3, server.requestCount)
            repeat(3) { assertEquals("/me/stats", server.takeRequest().path) }
        }
    }
}
