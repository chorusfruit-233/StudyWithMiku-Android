package io.github.chorusfruit233.studywithmiku

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

internal data class ImportedPlaylist(val config: MusicConfig, val songs: List<Song>, val matches: JSONObject) {
    val summary get() = buildString {
        append("网易云匹配 ${songs.size} / ${matches.optInt("total")} 首")
        if (matches.optBoolean("truncated")) append(" · 仅处理前 ${matches.optInt("total")} 首")
        if (matches.optBoolean("partial")) append(" · 部分请求失败，可再次同步")
    }
}

private data class SourceTrack(val query: String, val artist: String, val duration: Long, val video: String) {
    val key get() = video.ifEmpty { JSONArray(listOf(query,artist,duration)).toString() }
}

private suspend fun <A,B> List<A>.mapLimited(block: suspend (A) -> B): List<B> = coroutineScope {
    val permits = Semaphore(4)
    map { async { permits.withPermit { block(it) } } }.awaitAll()
}

/** Only public playlist metadata goes to the upstream worker. Meting resolves the matched NetEase IDs. */
internal class PlaylistImport(
    private val meting: MetingClient,
    private val request: suspend (String) -> String = { MusicHttp.cancellableText(it,10,2 * 1024 * 1024L) }
) {
    private suspend fun worker(path: String, params: Map<String,String>): JSONObject {
        currentCoroutineContext().ensureActive()
        val url = STUDY_WORKER.toHttpUrl().newBuilder().addPathSegments(path)
        params.forEach { (key,value) -> if (value.isNotBlank()) url.addQueryParameter(key,value) }
        val result = JSONObject(request(url.build().toString()))
        if (result.has("error")) throw IOException("导入服务暂不可用，请确认歌单已公开")
        return result
    }

    private suspend fun match(config: MusicConfig, previous: JSONObject?, refresh: Boolean, progress: (String) -> Unit): JSONObject {
        val tracks = mutableListOf<SourceTrack>()
        var name = ""
        var truncated = false
        var partial = false
        val bili = config.platform == "bilibili"
        val limit = if (bili) 300 else 100
        for (page in 1..(if (bili) 15 else 1)) {
            progress(if (bili) "读取收藏夹第 ${page} 页" else "读取 Spotify 歌单")
            val params = mutableMapOf("id" to config.id)
            if (bili) params["pn"] = page.toString()
            if (refresh) params["refresh"] = "1"
            val data = try {
                worker("import/${config.platform}",params).also { it.getJSONArray("tracks") }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (tracks.isEmpty()) throw IOException("未能读取公开歌单，请检查链接、公开状态或稍后再试",e)
                partial = true
                break
            }
            if (name.isBlank()) name = data.optString("name").trim().take(50)
            val rows = data.getJSONArray("tracks").objects()
            rows.take(limit - tracks.size).forEach { row ->
                tracks += SourceTrack(row.optString("query").ifBlank { row.optString("title") }.trim(),
                    row.optString("artistHint",row.optString("artist")).trim(),row.optLong("durationMs"),row.optString("bvid"))
            }
            truncated = data.optBoolean("truncated") || data.optInt("total") > tracks.size
            if (!bili || rows.isEmpty() || !data.optBoolean("hasMore") || tracks.size >= limit) break
        }
        if (tracks.isEmpty()) throw IOException("歌单为空，或没有公开曲目")
        val known = previous?.optJSONArray("items")?.objects()?.associateBy { it.optString("key") }.orEmpty()
        val done = AtomicInteger()
        val failures = AtomicInteger()
        val items = tracks.mapLimited { track ->
            try {
                known[track.key] ?: run {
                    val params = mapOf("q" to track.query,"artist" to track.artist,"bvid" to track.video,
                        "duration" to (track.duration.takeIf { it > 0 }?.toString() ?: ""))
                    val hit = worker("match/netease",params).optJSONObject("match")
                    hit?.takeIf { it.optString("id").matches(Regex("[0-9]{1,30}")) }?.apply {
                        put("id",optString("id"))
                        put("key",track.key)
                        if (optString("name").isBlank()) put("name",track.query)
                        if (optString("artist").isBlank()) put("artist",track.artist)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failures.incrementAndGet(); null }
            finally { progress("匹配网易云曲目 ${done.incrementAndGet()} / ${tracks.size}") }
        }.filterNotNull().distinctBy { it.optString("id") }
        if (items.isEmpty()) throw IOException(if (failures.get() > 0) "匹配服务暂不可用" else "没有匹配到网易云曲目")
        return JSONObject().put("name",name.ifBlank { "ID:${config.id}" }).put("items",JSONArray(items))
            .put("total",tracks.size).put("partial",partial || failures.get() > 0).put("truncated",truncated)
            .put("time",System.currentTimeMillis())
    }

    // Only substitute IDs on unsigned Meting endpoints. Signed or direct URLs belong to one track.
    private fun template(value: String, type: String, sample: String, target: String): String? {
        val url = value.toHttpUrlOrNull() ?: return null
        if (url.queryParameter("type") != type || url.queryParameterValues("id") != listOf(sample) ||
            url.queryParameterNames.any { it !in setOf("type","server","id","br") }) return null
        return url.newBuilder().setQueryParameter("id",target).build().toString()
    }

    suspend fun load(config: MusicConfig, previous: JSONObject?, sync: Boolean, rematch: Boolean,
        progress: (String) -> Unit = {}): ImportedPlaylist {
        MusicProtocol.validate(config)
        require(config.imported)
        val cached = previous?.takeIf { isFresh(it) && !rematch }
        val matches = if (!sync && cached != null) cached else match(config,cached,sync || rematch,progress)
        val named = config.copy(name = matches.getString("name"))
        val items = matches.getJSONArray("items").objects()
        progress("获取播放信息")
        suspend fun resolve(item: JSONObject): Song? = try {
            meting.fetch(named,songId = item.getString("id")).second.firstOrNull()
        } catch (e: IOException) { null }
        val probes = mutableMapOf<String,Song?>()
        val sample = items.take(3).firstNotNullOfOrNull { item ->
            val id = item.getString("id")
            resolve(item).also { probes[id] = it }?.let { id to it }
        } ?: throw IOException("无法获取匹配曲目的播放信息")
        val (id,song) = sample
        val unsigned = template(song.uri,"url",id,id) != null
        val rows = items.mapLimited { item ->
            val target = item.getString("id")
            val direct = if (unsigned) null else if (probes.containsKey(target)) probes[target] else resolve(item)
            val url = if (unsigned) template(song.uri,"url",id,target) else direct?.uri
            if (url == null) null else JSONObject().put("id",target).put("url",url)
                .put("name",item.optString("name")).put("artist",item.optString("artist"))
                .put("cover",item.optString("cover").replaceFirst("http://","https://").ifBlank { direct?.cover.orEmpty() })
                .put("lrc",direct?.lyrics ?: template(song.lyrics,"lrc",id,target).orEmpty())
        }.filterNotNull()
        val songs = MusicProtocol.songs(JSONArray(rows).toString(),named)
        if (songs.isEmpty()) throw IOException("未找到可播放的匹配曲目")
        // Do not replace a good snapshot with an incomplete refresh during a transient outage.
        if (previous != null && (matches.optBoolean("partial") || songs.size < items.size) && (sync || rematch))
            throw IOException("同步不完整，已保留上次歌单，请稍后重试")
        val saved = JSONObject(matches.toString()).put("signed",!unsigned).put("resolved",System.currentTimeMillis())
        if (songs.size < items.size) saved.put("partial",true)
        return ImportedPlaylist(named,songs,saved)
    }

    companion object {
        fun isFresh(cache: JSONObject, now: Long = System.currentTimeMillis()): Boolean {
            val ttl = if (cache.optBoolean("partial")) 300_000L else 604_800_000L
            return now - cache.optLong("time") in 0 until ttl && (cache.optJSONArray("items")?.length() ?: 0) > 0
        }
    }
}
