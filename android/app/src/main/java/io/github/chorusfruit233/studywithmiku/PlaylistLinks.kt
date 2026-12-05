package io.github.chorusfruit233.studywithmiku

import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class PlaylistPaste(val id: String?, val platform: String? = null, val shortUrl: HttpUrl? = null)

private val sharedUrl = Regex("""https?://[^\s<>"“”「」，。；、]+""", RegexOption.IGNORE_CASE)
private val shortHosts = setOf("163cn.tv", "c.y.qq.com", "c6.y.qq.com")

private fun HttpUrl.musicPlatform(): String? {
    if (username.isNotEmpty() || password.isNotEmpty()) return null
    return when {
        host == "music.163.com" || host.endsWith(".music.163.com") || host == "163.com" || host == "163cn.tv" -> "netease"
        host == "y.qq.com" || host.endsWith(".y.qq.com") || host == "music.qq.com" || host == "qqmusic.qq.com" -> "tencent"
        else -> null
    }
}

private fun HttpUrl.isShortPlaylistLink() = isHttps && port == 443 && host in shortHosts

internal fun playlistPaste(input: String): PlaylistPaste {
    val raw = input.trim()
    val links = sharedUrl.findAll(raw).map { it.value }
        .ifEmpty { sequenceOf("https://$raw") }
    var recognized: PlaylistPaste? = null
    for (candidate in links) {
        val url = candidate.trimEnd('。', '，', '；', '、', ')', '）', ']').toHttpUrlOrNull() ?: continue
        val platform = url.musicPlatform() ?: continue
        MusicProtocol.playlistId(url.toString())?.let { return PlaylistPaste(it, platform) }
        if (recognized == null || url.isShortPlaylistLink()) {
            recognized = PlaylistPaste(null, platform, url.takeIf { it.isShortPlaylistLink() })
        }
    }
    return recognized ?: PlaylistPaste(MusicProtocol.playlistId(raw))
}

internal fun playlistLinkPlatform(input: String) = playlistPaste(input).platform

/** Resolve only the music providers' HTTPS share redirects. Never send account credentials. */
internal class PlaylistRedirects(client: OkHttpClient = StudyNetwork.client) {
    private val client = client.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES).cache(null)
        .followRedirects(false).followSslRedirects(false)
        .callTimeout(3, TimeUnit.SECONDS).build()

    fun resolve(shortUrl: HttpUrl): PlaylistPaste? {
        val platform = shortUrl.musicPlatform() ?: return null
        var url = shortUrl
        repeat(3) {
            if (!url.isShortPlaylistLink()) return null
            val next = try {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isRedirect) return null
                    response.header("Location")?.let(url::resolve)
                }
            } catch (_: IOException) {
                null
            } ?: return null
            if (!next.isHttps || next.port != 443 || next.musicPlatform() != platform) return null
            MusicProtocol.playlistId(next.toString())?.let { return PlaylistPaste(it, platform) }
            url = next
        }
        return null
    }
}
