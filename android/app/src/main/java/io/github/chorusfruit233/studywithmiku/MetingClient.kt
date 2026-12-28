package io.github.chorusfruit233.studywithmiku

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

internal const val BACKUP_MUSIC_API = "https://api.injahow.cn/meting/"

internal class MetingClient(
    private val request: suspend (String) -> String = { MusicHttp.cancellableText(it,timeoutSeconds = 6) }
) {
    @Volatile private var active = DEFAULT_MUSIC_API
    fun preferred(config: MusicConfig) = if (config.api.trim() == DEFAULT_MUSIC_API) active else config.api.trim()

    suspend fun fetch(config: MusicConfig,names: Map<String,String> = emptyMap(),songId: String? = null): Pair<String,List<Song>> {
        MusicProtocol.validate(config)
        require(songId == null || songId.matches(Regex("[0-9]{1,30}")))
        val useMirrors = config.api.trim() == DEFAULT_MUSIC_API
        val sources = if (useMirrors) linkedSetOf(active,DEFAULT_MUSIC_API,BACKUP_MUSIC_API) else setOf(config.api.trim())
        var failure: Exception? = null
        for (api in sources) {
            currentCoroutineContext().ensureActive()
            try {
                val url = if (songId == null) MusicProtocol.playlistUrl(config.copy(api = api))
                    else "$api?server=netease&type=song&id=$songId" + if (config.bitrate == "320") "" else "&br=${config.bitrate}"
                val json = request(url)
                // Resolve relative links on the responding host, keeping the user's cache identity.
                val songs = MusicProtocol.songs(json,config,names,responseBase = api)
                if (songs.isEmpty()) throw IOException("歌单为空或没有可播放的歌曲")
                currentCoroutineContext().ensureActive()
                if (useMirrors) active = api
                return api to songs
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        throw IOException(if (useMirrors) "两个音乐接口均未能载入歌单，请检查歌单或稍后重试" else "自定义音乐接口未能载入歌单",failure)
    }
}
