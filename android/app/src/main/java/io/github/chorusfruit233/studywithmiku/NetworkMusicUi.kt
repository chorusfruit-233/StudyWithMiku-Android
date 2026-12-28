@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package io.github.chorusfruit233.studywithmiku

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

fun platformName(platform: String) = when (platform) {
    "tencent" -> "QQ 音乐"
    "spotify" -> "Spotify"
    "bilibili" -> "B 站收藏夹"
    else -> "网易云音乐"
}

object RemoteCovers {
    private val cache = object : LruCache<String,Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String,value: Bitmap) = value.byteCount
    }
    fun get(url: String): Bitmap? {
        cache.get(url)?.let { return it }
        val bytes = MusicHttp.bytes(url,5 * 1024 * 1024)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        var sample = 1
        while (bounds.outWidth / sample > 600 || bounds.outHeight / sample > 600) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply { inSampleSize = sample })
        if (bitmap != null) cache.put(url,bitmap)
        return bitmap
    }
}

@Composable fun NetworkMusicPanel(state: OnlineMusicState,online: OnlineMusic,onSelect: () -> Unit,onMessage: (String) -> Unit,
    audioCache: AudioCache = (LocalContext.current.applicationContext as MikuApplication).audioCache,
    onOfflinePlay: (List<Song>) -> Unit = {}) {
    var custom by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SavedNetworkPlaylist?>(null) }
    val savedPlaylists by online.savedPlaylists.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(28.dp),color = MaterialTheme.colorScheme.secondaryContainer) {
            Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CloudQueue,null,Modifier.size(28.dp),tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (state.loading) "正在${state.loadingName}…" else state.config.name,
                            style = MaterialTheme.typography.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        Text(if (state.loading && state.ids.isNotEmpty()) "当前歌单仍可播放，加载完成后切换" else "${platformName(state.config.platform)} · ${state.ids.size} 首${if (state.cached) " · 上次加载" else ""}",style = MaterialTheme.typography.bodySmall)
                    }
                    if (state.loading) IconButton(onClick = online::cancelLoad) { Icon(Icons.Rounded.Close,"取消加载") }
                    else if (!state.config.imported) IconButton(onClick = { onSelect(); online.load(forceRefresh = true) }) { Icon(Icons.Rounded.Refresh,"刷新当前歌单") }
                }
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (state.config.imported) {
                    if (state.importSummary.isNotEmpty()) Text(state.importSummary,style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { onSelect(); online.load(forceRefresh = true) }) { Text("同步曲目") }
                        OutlinedButton(onClick = { onSelect(); online.load(forceRefresh = true,rematch = true) }) { Text("重新匹配") }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("2000" to "高音质","320" to "标准音质").forEach { (value,label) ->
                        FilterChip(selected = state.config.bitrate == value,onClick = { onSelect(); online.load(state.config.copy(bitrate = value)) },
                            enabled = !state.loading,label = { Text(label) })
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { custom = true },enabled = !state.loading,modifier = Modifier.weight(1f)) { Text("添加网络歌单") }
                    OutlinedButton(onClick = { onSelect(); online.load(MusicConfig(api = state.config.api,bitrate = state.config.bitrate)) },
                        enabled = !state.loading,modifier = Modifier.weight(1f)) { Text("恢复默认歌单") }
                }
                TextButton(onClick = {
                    runCatching { uriHandler.openUri(MusicProtocol.webUrl(state.config.platform,state.config.id)) }
                        .onFailure { onMessage("无法打开歌单网页，请检查是否已安装浏览器") }
                }) {
                    Text("打开歌单网页",style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        val cacheState by audioCache.state.collectAsStateWithLifecycle()
        val offlinePlaylist = remember(state) { online.currentPlaylist() }
        OfflineCachePanel(cacheState,offlinePlaylist,state.loading,
            onDownload = { runCatching { audioCache.download(online.currentPlaylist()) }.onFailure { onMessage("无法开始缓存，请重试") } },
            onPause = { audioCache.pause() },onResume = { audioCache.resume() },onClear = { audioCache.clear() },
            onPlay = { playlist ->
                onSelect(); online.openOffline(playlist,readyOnly = true,cache = cacheState)
                onOfflinePlay(cacheState.readySongs(playlist))
            })
        state.error?.let { error ->
            Surface(shape = RoundedCornerShape(20.dp),color = MaterialTheme.colorScheme.errorContainer) {
                Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(error,style = MaterialTheme.typography.bodyMedium,color = MaterialTheme.colorScheme.onErrorContainer)
                    if (state.ids.isNotEmpty()) Text("仍显示上次成功加载的歌单：${state.config.name}",style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(onClick = { onSelect(); online.retry() },enabled = !state.loading) { Text("重试") }
                }
            }
        }
        Text("我的网络歌单",style = MaterialTheme.typography.titleLarge)
        if (savedPlaylists.isEmpty()) Text("获取自定义歌单后会保存在这里。缓存音频后可离线播放。",
            style = MaterialTheme.typography.bodyMedium,color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            savedPlaylists.forEach { item ->
                key(item.platform, item.id) {
                    SavedNetworkPlaylistCard(item, selected = state.ids.isNotEmpty() && state.config.platform == item.platform && state.config.id == item.id,
                        enabled = !state.loading, onLoad = { onSelect(); online.load(state.config.copy(platform = item.platform,id = item.id,name = item.name)) },
                        onDelete = { deleting = item })
                }
            }
        }
        Text("推荐歌单",style = MaterialTheme.typography.titleLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(online.recommendations,key = { it.name }) { item ->
                val selected = state.ids.isNotEmpty() && state.config.platform == item.platform && state.config.id == item.id
                Surface(onClick = { onSelect(); online.load(state.config.copy(platform = item.platform,id = item.id,name = item.name)) },
                    enabled = !state.loading,
                    shape = RoundedCornerShape(24.dp),color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.width(210.dp).height(176.dp)) {
                    Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.LibraryMusic,null,Modifier.size(20.dp))
                            Text("${platformName(item.platform)}${if (selected) " · 已载入" else ""}",style = MaterialTheme.typography.labelSmall)
                        }
                        Text(item.name,style = MaterialTheme.typography.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        Text(item.description.ifBlank { "为专注挑选一段旋律" },style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,overflow = TextOverflow.Ellipsis,modifier = Modifier.weight(1f))
                        Text(item.tags.joinToString(" · "),style = MaterialTheme.typography.labelSmall,maxLines = 1,overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
    if (custom) NetworkPlaylistDialog(state.config,onDismiss = { custom = false }) {
        custom = false; onSelect(); online.load(it,saveCustom = true)
    }
    deleting?.let { item ->
        AlertDialog(onDismissRequest = { deleting = null },title = { Text("删除网络歌单？") },text = {
            Text("将从我的网络歌单中移除“${item.name}”。")
        },confirmButton = { TextButton(onClick = { online.deleteSavedPlaylist(item); deleting = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}

@Composable internal fun SavedNetworkPlaylistCard(item: SavedNetworkPlaylist,selected: Boolean,enabled: Boolean,
    onLoad: () -> Unit,onDelete: () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(enabled = enabled, onClick = onLoad)
                .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${platformName(item.platform)} · ${item.id}${if (selected) " · 已载入" else ""}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.DeleteOutline, "删除网络歌单 ${item.name}", Modifier.size(20.dp)) }
        }
    }
}

@Composable private fun NetworkPlaylistDialog(config: MusicConfig,onDismiss: () -> Unit,onLoad: (MusicConfig) -> Unit) {
    var platform by remember { mutableStateOf(config.platform) }
    var input by remember { mutableStateOf(config.id) }
    val parsed = remember(input) { playlistPaste(input) }
    val linkedPlatform = parsed.platform
    var api by remember { mutableStateOf(config.api) }
    var advanced by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var resolving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun load(id: String, source: String) {
        val target = config.copy(api = api.trim(), platform = source, id = id, name = "自定义歌单 $id")
        runCatching { MusicProtocol.validate(target) }.onSuccess { onLoad(target) }.onFailure { error = it.message }
    }
    fun submit() {
        if (resolving) return
        val id = parsed.id
        val short = parsed.shortUrl
        when {
            id != null -> load(id, linkedPlatform ?: platform)
            short != null -> {
                resolving = true
                error = null
                scope.launch {
                    try {
                        val resolved = withContext(Dispatchers.IO) { PlaylistRedirects().resolve(short) }
                        val resolvedId = resolved?.id
                        if (resolvedId != null) load(resolvedId, resolved.platform ?: platform)
                        else error = "无法展开短链接，请在音乐应用里复制完整歌单链接或输入 ID"
                    } finally {
                        resolving = false
                    }
                }
            }
            else -> error = "无法识别歌单，请粘贴完整的公开歌单或收藏夹链接"
        }
    }
    AlertDialog(onDismissRequest = onDismiss,title = { Text("获取网络歌单") },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("netease","tencent","spotify","bilibili").forEach { value ->
                    FilterChip(selected = (linkedPlatform ?: platform) == value,onClick = { platform = value; error = null },
                        enabled = linkedPlatform == null && !resolving,label = { Text(platformName(value)) })
                }
            }
            OutlinedTextField(input,{ input = it; playlistLinkPlatform(it)?.let { detected -> platform = detected }; error = null },
                label = { Text("歌单 ID 或分享链接") },singleLine = true,enabled = !resolving,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),keyboardActions = KeyboardActions(onDone = { submit() }),
                supportingText = { Text(if (linkedPlatform != null) "已根据链接识别为${platformName(linkedPlatform)}" else "公开歌单；输入数字 ID 时，请先选择平台") })
            when (linkedPlatform ?: platform) {
                "spotify" -> Text("公开歌单最多读取前 100 首，自动匹配网易云曲目。",style = MaterialTheme.typography.bodySmall)
                "bilibili" -> Text("请粘贴完整收藏夹链接或输入 ml 编号，最多匹配前 300 项。播放来自网易云。",style = MaterialTheme.typography.bodySmall)
            }
            if (resolving) LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = { advanced = !advanced }, enabled = !resolving) { Text("音乐源设置") }
            if (advanced) {
                OutlinedTextField(api,{ api = it; error = null },label = { Text("Meting 接口地址") },singleLine = true,enabled = !resolving)
                TextButton(onClick = { api = DEFAULT_MUSIC_API }, enabled = !resolving) { Text("恢复原站音乐源") }
                LocalNetworkAccessSetting()
            }
            error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
        }
    },confirmButton = { TextButton(onClick = { submit() }, enabled = !resolving) { Text("获取并保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

private data class LyricsLoadState(val lines: List<LyricLine> = emptyList(),val error: String? = null,val loading: Boolean = true)

@Composable fun LyricsPanel(song: Song?,position: Long) {
    if (song?.lyrics.isNullOrBlank()) return
    var refresh by remember(song?.id) { mutableIntStateOf(0) }
    val state by produceState(LyricsLoadState(),song?.lyrics,refresh) {
        value = LyricsLoadState()
        try {
            val text = withContext(Dispatchers.IO) {
                song!!.lyrics.let { if (it.startsWith("[")) it else MusicHttp.cancellableText(it) }
            }
            value = LyricsLoadState(lines = MusicProtocol.lyrics(text),loading = false)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { value = LyricsLoadState(error = "歌词暂时无法加载",loading = false) }
    }
    val lines = state.lines
    val current = lines.indexOfLast { it.timeMs <= position }
    Surface(shape = RoundedCornerShape(24.dp),color = MaterialTheme.colorScheme.surfaceContainerLow,modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp),horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("歌词",style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary)
            if (state.loading) {
                CircularProgressIndicator(Modifier.size(24.dp),strokeWidth = 2.dp)
                Text("正在加载歌词…",style = MaterialTheme.typography.bodySmall)
            } else if (state.error != null) {
                Text(state.error!!,style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { refresh++ }) { Text("重新加载") }
            } else if (lines.isEmpty()) Text("暂无同步歌词",style = MaterialTheme.typography.bodyMedium)
            else for (i in (current-1).coerceAtLeast(0)..(current+2).coerceIn(0,lines.lastIndex)) {
                Text(lines[i].text,style = if (i == current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                    color = if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
