package io.github.chorusfruit233.studywithmiku

import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Optional report enrichment from the original account-scoped Worker endpoint. */
internal class ReportChatApi(
    baseUrl: String = STUDY_WS.replaceFirst("wss://", "https://").removeSuffix("/ws"),
    client: OkHttpClient = StudyNetwork.client,
) {
    private val endpoint = "${baseUrl.trimEnd('/')}/me/stats"
    private val client = client.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES).cache(null)
        .followRedirects(false).followSslRedirects(false)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    fun fetch(token: String): ReportChatStats? {
        if (token.isBlank()) return null
        val request = Request.Builder().url(endpoint)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
            .header("Origin", STUDY_SITE)
            .header("Authorization", "Bearer $token")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.peekBody(16_385).bytes()
                if (body.size > 16_384) return null
                val json = JSONObject(body.toString(Charsets.UTF_8))
                val messages = (json.opt("messages") as? Number)?.toLong()?.takeIf { it >= 0 } ?: return null
                ReportChatStats(
                    messages, json.optLong("stickers").coerceAtLeast(0), json.optLong("daysTogether").coerceAtLeast(0),
                    StudyProtocol.stickerId(json.optString("topSticker")),
                )
            }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }
}
