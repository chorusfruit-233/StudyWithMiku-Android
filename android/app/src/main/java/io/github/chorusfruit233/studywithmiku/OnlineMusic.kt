package io.github.chorusfruit233.studywithmiku

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Bounded requests with platform TLS checks, redirects and actionable HTTP errors. */
object MusicHttp {
    private val client by lazy { OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS)
        .readTimeout(20,TimeUnit.SECONDS).callTimeout(30,TimeUnit.SECONDS).build() }
    private val workerClient by lazy { client.newBuilder().followRedirects(false).followSslRedirects(false).build() }
    internal fun metadataRequest(url: String): Request {
        val request = Request.Builder().url(url).header("User-Agent","StudyWithMiku-Android/${BuildConfig.VERSION_NAME}")
        if (url.startsWith("$STUDY_WORKER/")) request.header("Origin",STUDY_SITE).header("Referer","$STUDY_SITE/")
        return request.build()
    }
    /** Cancelling a music screen/request closes its socket as well as suppressing its result. */
    suspend fun cancellableText(url: String,timeoutSeconds: Long = 30,maxBytes: Long = 8 * 1024 * 1024L): String = suspendCancellableCoroutine { continuation ->
        val request = metadataRequest(url)
        val call = (if (request.header("Origin") == null) client else workerClient).newCall(request)
        call.timeout().timeout(timeoutSeconds,TimeUnit.SECONDS)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call,e: IOException) { continuation.resumeWithException(e) }
            override fun onResponse(call: Call,response: Response) {
                val result = runCatching { response.use {
                    if (!it.isSuccessful) throw IOException("音乐服务返回 HTTP ${it.code}")
                    val source = it.body?.source() ?: throw IOException("音乐服务响应为空")
                    source.request(maxBytes + 1)
                    if (source.buffer.size > maxBytes) throw IOException("音乐服务响应过大")
                    source.readUtf8()
                } }
                result.fold({ continuation.resume(it) },{ continuation.resumeWithException(it) })
            }
        })
    }
    fun bytes(url: String, maxBytes: Int = 8 * 1024 * 1024): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent","StudyWithMiku-Android/1.1")
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("音乐服务返回 HTTP $code")
            return connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > maxBytes) throw IOException("音乐服务响应过大")
                    output.write(buffer,0,count)
                }
                output.toByteArray()
            }
        } finally { connection.disconnect() }
    }
    fun text(url: String) = bytes(url).toString(Charsets.UTF_8)
}
data class OnlineMusicState(val config: MusicConfig = MusicConfig(), val ids: List<String> = emptyList(),
    val loading: Boolean = false, val loadingName: String = "", val error: String? = null, val cached: Boolean = false,
    val activeApi: String = config.api, val importSummary: String = "")

class OnlineMusic(context: Context, private val store: MikuStore,private val playlistNames: PlaylistNameService = PlaylistNameService()) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val recommendations = JSONArray(context.assets.open("recommendations.json").bufferedReader().use { it.readText() }).objects().map {
        Recommendation(it.getString("name"),it.optString("desc"),it.getString("platform"),it.getString("playlistId"),it.getJSONArray("tags").strings())
    }
    private val names = JSONObject(context.assets.open("song-names.json").bufferedReader().use { it.readText() }).let { o ->
        o.keys().asSequence().associateWith { o.getString(it) }
    }
    private val _state = MutableStateFlow(OnlineMusicState(store.readMusicConfig(),store.readOnlineIds(),cached = store.readOnlineIds().isNotEmpty()))
    val state = _state.asStateFlow()
    val savedPlaylists = store.networkPlaylists
    private val meting = MetingClient()
    private val importer = PlaylistImport(meting)
    private val imports = context.getSharedPreferences("playlist_imports", Context.MODE_PRIVATE)
    private fun MusicConfig.importKey() = "$platform:$id"
    private fun cacheImport(result: ImportedPlaylist) {
        val key = result.config.importKey()
        val previous = imports.all.keys.filter { it != key && (it.startsWith("bilibili:") || it.startsWith("spotify:")) }
        imports.edit().apply {
            if (previous.size >= 15) previous.sortedBy { importTime(it) }.take(previous.size - 14).forEach { remove(it) }
            putString(key,result.matches.toString())
        }.apply()
    }
    private fun importTime(key: String) =
        runCatching { JSONObject(imports.getString(key,"{}")!!).optLong("time") }.getOrDefault(0L)
    private var job: Job? = null
    private var attempted = _state.value.config
    private var attemptedSaveCustom = false
    private var attemptedRematch = false
    private var initialized = false
    private var generation = 0L
    private val specialOrder = JSONArray(context.assets.open("special-song-order.json").bufferedReader().use { it.readText() }).strings()
    init {
        scope.launch { store.prefs.map { it.musicEnabled }.distinctUntilChanged().collect { enabled ->
            if (!enabled) {
                generation++; job?.cancel(); initialized = false
                _state.value = _state.value.copy(loading = false,loadingName = "",error = null)
            }
        } }
    }
    fun ensureLoaded() { if (store.prefs.value.musicEnabled && !initialized) { initialized = true; load(_state.value.config) } }
    fun retry() = load(attempted,saveCustom = attemptedSaveCustom,forceRefresh = true,rematch = attemptedRematch)
    fun cancelLoad() {
        generation++
        job?.cancel()
        _state.value = _state.value.copy(loading = false,loadingName = "")
    }
    internal fun close() { scope.cancel() }
    fun currentPlaylist(): OfflinePlaylist = store.readNetworkSnapshot(_state.value.config)
        ?: OfflinePlaylist(_state.value.config,_state.value.ids.mapNotNull { id -> store.library.value.songs.find { it.id == id } })
    fun openOffline(playlist: OfflinePlaylist,readyOnly: Boolean = false,cache: AudioCacheState = AudioCacheState()) {
        if (!store.prefs.value.musicEnabled) return
        generation++
        job?.cancel()
        val songs = if (readyOnly) cache.readySongs(playlist) else playlist.songs
        store.cacheOnline(playlist.config,playlist.songs)
        _state.value = OnlineMusicState(playlist.config,songs.map { it.id },cached = true,activeApi = meting.preferred(playlist.config))
        initialized = true
    }
    fun deleteSavedPlaylist(item: SavedNetworkPlaylist) {
        imports.edit().remove("${item.platform}:${item.id}").apply()
        store.deleteNetworkPlaylist(item.platform,item.id)
    }
    fun load(config: MusicConfig = _state.value.config,saveCustom: Boolean = false,forceRefresh: Boolean = false,rematch: Boolean = false, onLoaded: (List<Song>) -> Unit = {}) {
        if (!store.prefs.value.musicEnabled) return
        val serial = ++generation
        job?.cancel()
        val previous = if (config.imported) imports.getString(config.importKey(),null)?.let {
            runCatching { JSONObject(it) }.getOrNull()
        } else null
        val snapshot = if (!forceRefresh && !rematch) store.readNetworkSnapshot(config) else null
        if (snapshot != null && (!config.imported || (previous != null && PlaylistImport.isFresh(previous) &&
                !previous.optBoolean("signed") && previous.optString("snapshot") == snapshot.key))) {
            openOffline(snapshot)
            if (previous != null) _state.value = _state.value.copy(importSummary = ImportedPlaylist(snapshot.config,snapshot.songs,previous).summary)
            if (saveCustom) store.saveNetworkPlaylist(snapshot.config.platform,snapshot.config.id,snapshot.config.name)
            onLoaded(snapshot.songs)
            return
        }
        attemptedRematch = rematch
        attempted = config
        attemptedSaveCustom = saveCustom
        _state.value = _state.value.copy(loading = true,loadingName = "获取${config.name}",error = null)
        job = scope.launch {
            try {
                if (config.imported) {
                    val result = withContext(Dispatchers.IO) {
                        importer.load(config,previous,forceRefresh,rematch) { label ->
                            scope.launch {
                                if (serial == generation && _state.value.loading) _state.value = _state.value.copy(loadingName = label)
                            }
                        }
                    }
                    ensureActive()
                    if (serial != generation || !store.prefs.value.musicEnabled) return@launch
                    result.matches.put("snapshot",OfflinePlaylist.key(result.config))
                    cacheImport(result)
                    store.cacheOnline(result.config,result.songs)
                    if (saveCustom || store.networkPlaylists.value.any { it.id == config.id && it.platform == config.platform })
                        store.saveNetworkPlaylist(config.platform,config.id,result.config.name)
                    _state.value = OnlineMusicState(result.config,result.songs.map { it.id },
                        activeApi = meting.preferred(config),importSummary = result.summary)
                    onLoaded(result.songs)
                    return@launch
                }
                val (loadedConfig,songs,api) = withContext(Dispatchers.IO) {
                    val (api,fetched) = meting.fetch(config,names)
                    ensureActive()
                    val title = if (saveCustom) store.networkPlaylists.value.find { it.platform == config.platform && it.id == config.id }?.name
                        ?: playlistNames.fetch(config.platform,config.id).ifBlank { "ID:${config.id}" } else config.name
                    val namedConfig = config.copy(name = title)
                    val namedSongs = fetched.map { it.copy(playlistName = title) }
                    val list = if (config.platform == "netease" && config.id == "8894040639") namedSongs + specialOrder.mapIndexedNotNull { i,id ->
                        store.library.value.songs.find { it.id == id }?.let { it.copy(title = it.webTitle.ifBlank { it.title },
                            playlistId = config.id,playlistIndex = fetched.size+i,playlistName = title) }
                    }
                    else namedSongs
                    Triple(namedConfig,list,api)
                }
                ensureActive()
                if (serial != generation || !store.prefs.value.musicEnabled) return@launch
                // Commit on the owning dispatcher so a superseded load cannot write after a newer selection.
                store.cacheOnline(loadedConfig,songs)
                if (saveCustom) store.saveNetworkPlaylist(loadedConfig.platform,loadedConfig.id,loadedConfig.name)
                _state.value = OnlineMusicState(loadedConfig,songs.map { it.id },activeApi = api)
                onLoaded(songs)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (serial != generation || !store.prefs.value.musicEnabled) return@launch
                _state.value = _state.value.copy(loading = false,error = "${config.name}加载失败：${e.message ?: "请检查网络连接"}")
            }
        }
    }
}
