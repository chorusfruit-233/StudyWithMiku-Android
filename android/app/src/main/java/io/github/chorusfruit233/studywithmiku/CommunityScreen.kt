@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package io.github.chorusfruit233.studywithmiku

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter

fun MikuApplication.openLogin() = startActivity(Intent(this,LoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
@Composable fun CommunityScreen(app: MikuApplication,music: MusicConnection,message: (String)->Unit,
    page: Int,onPageChange: (Int)->Unit,openPlayer: ()->Unit) {
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = page) {
            listOf("聊天室","账号与同步").forEachIndexed { index,label ->
                Tab(selected = page == index,onClick = { onPageChange(index) },text = { Text(label) })
            }
        }
        Box(Modifier.weight(1f)) {
            if (page == 0) ChatPane(app,music,message,openPlayer) else AccountPane(app)
        }
    }
}

@Composable fun ChatPane(app: MikuApplication,music: MusicConnection,message: (String)->Unit,openPlayer: ()->Unit) {
    val chat by app.chat.state.collectAsStateWithLifecycle()
    val account by app.auth.state.collectAsStateWithLifecycle()
    val profiles by app.chat.profiles.collectAsStateWithLifecycle()
    val onlineMusic by app.onlineMusic.state.collectAsStateWithLifecycle()
    val prefs by app.store.prefs.collectAsStateWithLifecycle()
    var input by rememberSaveable(account.userId) { mutableStateOf("") }
    var stickers by remember { mutableStateOf(false) }
    var replyingToId by rememberSaveable(account.userId) { mutableStateOf<String?>(null) }
    val messageById = remember(chat.messages) { chat.messages.associateBy { it.id } }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val readingDisk = remember { app.getSharedPreferences("chat_reading",android.content.Context.MODE_PRIVATE) }
    val reader = account.userId
    var seen by remember(reader) { mutableStateOf(ChatReading(readingDisk.getLong("time:$reader",0),
        readingDisk.getString("id:$reader","").orEmpty())) }
    var restored by remember(reader) { mutableStateOf(false) }
    val unread = remember(seen,chat.messages) { chat.messages.lastIndex - seen.indexIn(chat.messages) }
    var previousLast by remember(reader) { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val atBottom by remember { derivedStateOf { !list.canScrollForward } }
    val lastItem = chat.messages.size+chat.pending.size+chat.drafts.size
    fun latest() { scope.launch { if (lastItem > 0) list.animateScrollToItem(lastItem) } }
    LaunchedEffect(chat.pending.lastOrNull()?.clientId) { if (chat.pending.isNotEmpty()) list.scrollToItem(lastItem) }
    LaunchedEffect(reader,chat.messages,chat.loadingHistory,chat.connected,chat.error,chat.hasMore) {
        val last = chat.messages.lastOrNull() ?: return@LaunchedEffect
        if (!restored) {
            val index = seen.indexIn(chat.messages)
            if (seen.timestamp > 0 && index < 0 && chat.hasMore && chat.connected && chat.error == null) {
                if (!chat.loadingHistory) app.chat.history(100)
                return@LaunchedEffect
            }
            if (seen.timestamp > 0 && index < chat.messages.lastIndex) list.scrollToItem(index + 2)
            else list.scrollToItem(lastItem)
            restored = true
        } else if (last.id != previousLast && reader.isNotBlank() && last.userId == reader) list.scrollToItem(lastItem)
        previousLast = last.id
    }
    LaunchedEffect(reader,restored,chat.messages) {
        if (!restored) return@LaunchedEffect
        snapshotFlow {
            val layout = list.layoutInfo
            layout.visibleItemsInfo.lastOrNull { it.key.toString() in messageById &&
                it.offset + minOf(it.size,24) <= layout.viewportEndOffset }?.key as? String
        }.collect { key ->
            val message = messageById[key] ?: return@collect
            val next = seen.advance(message)
            if (next != seen && reader == app.auth.state.value.userId) {
                seen = next
                readingDisk.edit().putLong("time:$reader",seen.timestamp).putString("id:$reader",seen.id).apply()
            }
        }
    }
    fun sendContent(content: String): Boolean {
        val target = replyingToId
        val payload = if (target == null) content else StudyProtocol.replyMessage(target,content) ?: return false
        if (!app.chat.sendChat(payload,app.extras.messageLocation())) return false
        replyingToId = null
        return true
    }
    fun send() { if (sendContent(input)) input = "" }
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f)) {
            LazyColumn(state = list,modifier = Modifier.fillMaxSize(),contentPadding = PaddingValues(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "history") {
                    Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
                        if (chat.hasMore) TextButton(onClick = { app.chat.history() },enabled = !chat.loadingHistory) { Text(if (chat.loadingHistory) "正在加载历史消息…" else "加载更早的消息") }
                        else if (chat.messages.isNotEmpty()) Text(if (chat.messages.size >= CHAT_LIMIT) "已显示最近 500 条消息" else "已经到顶啦",style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else Text(if (chat.connected) "暂无消息，和大家打个招呼吧" else "正在连接聊天室…",style = MaterialTheme.typography.bodyMedium)
                    }
                }
                itemsIndexed(chat.messages,key = { _,m -> m.id }) { index,m ->
                    val prev = chat.messages.getOrNull(index-1)
                    val grouped = prev != null && (m.userId.ifBlank { m.username }).isNotBlank() && m.userId.ifBlank { m.username } == prev.userId.ifBlank { prev.username }
                    ChatBubble(m,profiles[m.userId],m.userId.isNotBlank() && m.userId == account.userId,grouped,
                        referenced = StudyProtocol.reply(m.content)?.replyToId?.let { messageById[it] },
                        referencedProfile = StudyProtocol.reply(m.content)?.replyToId?.let { messageById[it]?.userId }?.let { profiles[it] },
                        onReply = {
                            if (!account.loggedIn) app.openLogin()
                            else { replyingToId = m.id; stickers = false; focusRequester.requestFocus(); keyboard?.show() }
                        },
                        api = onlineMusic.activeApi,musicEnabled = prefs.musicEnabled,onSong = { share ->
                            app.onlineMusic.load(app.onlineMusic.state.value.config.copy(platform = share.platform,id = share.playlistId,name = share.playlistName.ifBlank { "分享的歌单" })) { songs ->
                                val selected = songs.getOrNull(share.index)?.takeIf { share.name.isBlank() || it.title == share.name || it.webTitle == share.name }
                                    ?: songs.find { it.title == share.name || it.webTitle == share.name } ?: songs.getOrNull(share.index) ?: songs.firstOrNull()
                                selected?.takeIf { app.store.prefs.value.musicEnabled }?.let { music.play(songs,it.id); openPlayer() }
                            }
                        })
                }
                items(chat.pending,key = { "pending:${it.clientId}" }) { draft ->
                    ChatBubble(draft.message(),profiles[draft.userId],true,false,onlineMusic.activeApi,
                        pendingStatus = if (chat.authenticated) "发送中…" else "等待连接后发送…",
                        musicEnabled = prefs.musicEnabled,onSong = {})
                }
                items(chat.drafts,key = { "draft:${it.clientId}" }) { draft ->
                    ChatFailedDraft(draft,canRestore = input.isBlank(),onRestore = {
                        if (input.isBlank() && app.chat.discardDraft(draft.clientId)) {
                            val reply = StudyProtocol.reply(draft.content)
                            input = reply?.text ?: draft.content; replyingToId = reply?.replyToId
                            focusRequester.requestFocus()
                        }
                    },onDiscard = { app.chat.discardDraft(draft.clientId) },onRetry = { app.chat.retryDraft(draft.clientId) })
                }
            }
            if (!atBottom && lastItem > 0) FilledTonalButton(onClick = { latest() },modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                Icon(Icons.Rounded.KeyboardArrowDown,null); Text(when { unread > 99 -> "99+ 条新消息"; unread > 0 -> "$unread 条新消息"; else -> "最新消息" })
            }
        }
        chat.error?.let { error ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(error,Modifier.weight(1f),color = MaterialTheme.colorScheme.error,style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { if (chat.connected && account.loggedIn && !chat.authenticated) app.openLogin() else app.chat.reconnect() }) { Text(if (chat.connected && account.loggedIn && !chat.authenticated) "重新登录" else "重连") }
            }
        }
        replyingToId?.let { id ->
            ChatReplyPreview(messageById[id],messageById[id]?.userId?.let { profiles[it] },onCancel = { replyingToId = null })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp,vertical = 6.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = { stickers = true },enabled = account.loggedIn) { Icon(Icons.Rounded.SentimentSatisfiedAlt,"表情包") }
            val prefixLength = replyingToId?.let { "[reply:$it]".length } ?: 0
            val maxLength = (500-prefixLength).coerceAtLeast(0)
            OutlinedTextField(input,{ if (it.length <= maxLength || it.length < input.length) input = it },modifier = Modifier.weight(1f).focusRequester(focusRequester),shape = RoundedCornerShape(24.dp),
                enabled = account.loggedIn,placeholder = { Text(if (account.loggedIn) "输入消息…" else "登录后可以发言",fontSize = 13.sp) },
                isError = input.length > maxLength,supportingText = if (input.length > maxLength) { { Text("回复最多可输入 $maxLength 个字符") } } else null,
                maxLines = 3,keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),keyboardActions = KeyboardActions(onSend = { send() }))
            IconButton(onClick = { if (!account.loggedIn) app.openLogin() else send() },enabled = !account.loggedIn || input.isNotBlank() && input.length <= maxLength) {
                Icon(if (!account.loggedIn) Icons.Rounded.Login else Icons.Rounded.Send,if (!account.loggedIn) "登录" else "发送")
            }
        }
        if (account.loggedIn && chat.connected && !chat.authenticated) Text("正在验证聊天身份…",Modifier.padding(horizontal = 20.dp),style = MaterialTheme.typography.bodySmall)
    }
    if (stickers) AlertDialog(onDismissRequest = { stickers = false },title = { Text("给大家发一个 Miku") },text = {
        LazyVerticalGrid(columns = GridCells.Fixed(4),modifier = Modifier.heightIn(max = 340.dp),horizontalArrangement = Arrangement.spacedBy(6.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(StudyProtocol.stickerOrder) { id ->
                AsyncImage("file:///android_asset/sticker/$id.${stickerExtension(id)}","发送表情包 $id",
                    Modifier.size(62.dp).clip(RoundedCornerShape(12.dp)).clickable {
                        if (sendContent(StudyProtocol.stickerMessage(id))) { stickers = false; latest() }
                    },contentScale = ContentScale.Fit)
            }
        }
    },confirmButton = { TextButton(onClick = { stickers = false }) { Text("关闭") } })
}
fun stickerExtension(id: Int) = StudyProtocol.stickerExtension(id)

internal fun chatDisplayName(message: ChatMessage,profile: UserProfile?) = profile?.username?.takeIf { it.isNotBlank() } ?: message.username.ifBlank { "游客" }

@Composable internal fun ChatReplyPreview(message: ChatMessage?,profile: UserProfile?,onCancel: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp),color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 4.dp)) {
        Row(Modifier.padding(start = 12.dp,end = 4.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Reply,null,Modifier.size(20.dp))
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (message == null) "回复已选消息" else "回复 ${chatDisplayName(message,profile)}",style = MaterialTheme.typography.labelLarge)
                Text(message?.let { StudyProtocol.replySummary(it.content) } ?: "原消息未加载",style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close,"取消回复") }
        }
    }
}

@Composable internal fun ChatBubble(m: ChatMessage,profile: UserProfile?,own: Boolean,grouped: Boolean,api: String,
    referenced: ChatMessage? = null,referencedProfile: UserProfile? = null,pendingStatus: String? = null,onReply: () -> Unit = {},musicEnabled: Boolean = true,onSong: (SharedSong)->Unit) {
    val name = chatDisplayName(m,profile)
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.Top) {
        if (!grouped) UserAvatar(profile?.avatar,name,Modifier.size(34.dp)) else Spacer(Modifier.width(34.dp))
        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (!grouped) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(name,style = MaterialTheme.typography.labelLarge,color = if (own) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,overflow = TextOverflow.Ellipsis,modifier = Modifier.weight(1f))
                if (m.location.isNotBlank()) Text(m.location,style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(runCatching { Instant.parse(m.createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M.d HH:mm")) }.getOrDefault(""),
                    style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val reply = StudyProtocol.reply(m.content)
            val content = reply?.text ?: m.content
            Row(verticalAlignment = Alignment.Top,horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (reply != null) Surface(shape = RoundedCornerShape(12.dp),color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(referenced?.let { chatDisplayName(it,referencedProfile) } ?: "原消息未加载",style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    Text(referenced?.let { StudyProtocol.replySummary(it.content) } ?: "可加载更早的消息查看引用",style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,overflow = TextOverflow.Ellipsis)
                }
            }
            val sticker = StudyProtocol.stickerId(content)
            val song = StudyProtocol.sharedSong(content)
            val day = StudyProtocol.countdown(content)
            when {
                sticker != null -> AsyncImage("file:///android_asset/sticker/$sticker.${stickerExtension(sticker)}","表情包 $sticker",Modifier.size(130.dp),contentScale = ContentScale.Fit)
                song != null -> Surface(onClick = { onSong(song) },enabled = musicEnabled && pendingStatus == null,shape = RoundedCornerShape(20.dp),color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(Modifier.padding(12.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val cover = StudyProtocol.sharedCover(song,api)
                        if (musicEnabled && cover.isNotBlank()) AsyncImage(cover,null,Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)),contentScale = ContentScale.Crop)
                        else Icon(Icons.Rounded.LibraryMusic,null,Modifier.size(40.dp))
                        Column(Modifier.weight(1f)) { Text(song.name.ifBlank { "分享的歌曲" },style = MaterialTheme.typography.titleSmall,maxLines = 2); Text(song.playlistName,style = MaterialTheme.typography.bodySmall,maxLines = 1) }
                        if (musicEnabled && pendingStatus == null) Icon(Icons.Rounded.PlayCircle,"播放分享的歌曲")
                        else if (!musicEnabled) Text("音乐模块已关闭",style = MaterialTheme.typography.labelSmall)
                    }
                }
                day != null -> Surface(shape = RoundedCornerShape(20.dp),color = MaterialTheme.colorScheme.tertiaryContainer) {
                    Row(Modifier.padding(14.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.Event,null)
                        Column { Text(day.title,style = MaterialTheme.typography.titleSmall); Text("${countdownLabel(day.date)} · ${day.date}",style = MaterialTheme.typography.bodySmall) }
                    }
                }
                else -> Surface(shape = RoundedCornerShape(18.dp),color = if (own) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                    SelectionContainer { Text(content,Modifier.padding(12.dp),style = MaterialTheme.typography.bodyMedium) }
                }
            }
            }
            if (pendingStatus == null) IconButton(onClick = onReply) { Icon(Icons.Rounded.Reply,"回复 $name",Modifier.size(20.dp)) }
            }
            pendingStatus?.let { Text(it,style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
@Composable internal fun ChatFailedDraft(draft: ChatDraft,canRestore: Boolean,onRestore: () -> Unit,onDiscard: () -> Unit,onRetry: (() -> Unit)? = null) {
    Surface(shape = RoundedCornerShape(18.dp),color = MaterialTheme.colorScheme.errorContainer) {
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(draft.failure,style = MaterialTheme.typography.labelLarge)
            Text(StudyProtocol.replySummary(draft.content),maxLines = 2,overflow = TextOverflow.Ellipsis)
            if (!canRestore) Text("发送或清空输入框后可恢复草稿",style = MaterialTheme.typography.bodySmall)
            FlowRow {
                if (onRetry != null) TextButton(onClick = onRetry) { Text("重试") }
                TextButton(onClick = onRestore,enabled = canRestore) { Text("恢复草稿") }
                TextButton(onClick = onDiscard) { Text("丢弃") }
            }
        }
    }
}
@Composable fun UserAvatar(url: String?,name: String,modifier: Modifier = Modifier) {
    var failed by remember(url) { mutableStateOf(false) }
    Surface(modifier = modifier,shape = CircleShape,color = MaterialTheme.colorScheme.primaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            if (!url.isNullOrBlank() && url.startsWith("http") && !failed) AsyncImage(url,"$name 的头像",Modifier.fillMaxSize(),contentScale = ContentScale.Crop,onError = { failed = true })
            else Text(name.ifBlank { "访" }.take(1),style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable private fun AccountPane(app: MikuApplication) {
    val account by app.auth.state.collectAsStateWithLifecycle()
    val sync by app.sync.state.collectAsStateWithLifecycle()
    val profiles by app.chat.profiles.collectAsStateWithLifecycle()
    val logs by app.store.logs.collectAsStateWithLifecycle()
    val revision by app.store.revision.collectAsStateWithLifecycle()
    val location by app.extras.location.collectAsStateWithLifecycle()
    var auto by remember { mutableStateOf(app.store.autoSync) }
    var shareLocation by remember { mutableStateOf(app.extras.shareLocation) }
    var logout by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val profile = profiles[account.userId]
        val name = profile?.username?.ifBlank { account.username } ?: account.username
        Surface(shape = RoundedCornerShape(28.dp),color = MaterialTheme.colorScheme.primaryContainer) {
            Row(Modifier.fillMaxWidth().padding(20.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                UserAvatar(profile?.avatar,name,Modifier.size(54.dp))
                Column(Modifier.weight(1f)) {
                    Text(name.ifBlank { "欢迎来到学习空间" },style = MaterialTheme.typography.titleLarge)
                    Text(if (account.loggedIn) "MikuMod 账号已登录" else if (account.expired) "登录已过期" else "登录后同步网页端学习数据",style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!account.loggedIn) Button(onClick = { app.openLogin() },modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Login,null); Spacer(Modifier.width(8.dp)); Text("登录 MikuMod") }
        else {
            Text("学习资料",style = MaterialTheme.typography.titleMedium)
            if (sync.ready) {
                Button(onClick = { app.sync.syncNow() },enabled = !sync.busy,modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.CloudUpload,null); Spacer(Modifier.width(8.dp)); Text("上传本地资料")
                }
                OutlinedButton(onClick = { app.sync.pull() },enabled = !sync.busy,modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.CloudSync,null); Spacer(Modifier.width(8.dp)); Text("检查云端更新")
                }
            } else {
                Button(onClick = { app.sync.pull() },enabled = !sync.busy,modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.CloudSync,null); Spacer(Modifier.width(8.dp)); Text("设置学习资料同步")
                }
            }
            if (sync.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val pending = remember(logs,revision,sync) {
                sync.ready && (app.store.pendingStudyUpload || app.store.lastAppliedStudy()?.let {
                    !StudyProtocol.sameLocalStudy(app.store.studySnapshot(),it)
                } != false)
            }
            Text(when {
                sync.busy -> "正在处理学习资料…"
                !sync.ready -> "尚未设置同步"
                pending -> "有本地资料待上传"
                else -> "已与云端核对 · ${Instant.ofEpochMilli(sync.lastSync).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))}"
            },style = MaterialTheme.typography.bodyMedium)
            sync.message?.let { Text(it,color = MaterialTheme.colorScheme.primary) }
            sync.error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("自动同步"); Text(if (sync.ready) "自动上传学习统计、待办、计划与计时设置" else "设置完成后，自动上传学习资料",style = MaterialTheme.typography.bodySmall) }
                Switch(auto,{ auto = it; app.store.autoSync = it })
            }
            val total = remember(logs, sync.lastSync) { app.store.studyTotals() }
            val today = logs[LocalDate.now().toString()] ?: DayLog()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("累计学习","${total.millis/60_000}","分钟",Icons.Rounded.Timer,Modifier.weight(1f),true)
                StatCard("累计番茄","${total.sessions}","个",Icons.Rounded.LocalFlorist,Modifier.weight(1f),false)
            }
            Text("今日学习 ${today.millis/60_000} 分钟 · ${today.sessions} 个番茄",style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { logout = true },enabled = !sync.busy) { Text("退出登录") }
        }
        HorizontalDivider()
        Text("聊天隐私",style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("聊天时显示地区"); Text(if (shareLocation) location.ifBlank { "未获取到地区" } else "聊天消息不附带地区",style = MaterialTheme.typography.bodySmall) }
            Switch(shareLocation,{ shareLocation = it; app.extras.shareLocation = it })
        }
        Text("地区根据 IP 获取，不请求手机定位权限。",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { app.extras.refreshLocation(true) },enabled = shareLocation) { Text("刷新地区") }
    }
    if (logout) AlertDialog(onDismissRequest = { logout = false },title = { Text("退出当前账号？") },text = { Text("将通知账号服务使当前登录凭据失效。该账号的本地学习资料会保留，退出后切回游客资料。") },
        confirmButton = { TextButton(onClick = { app.sync.logout(); logout = false }) { Text("退出") } },dismissButton = { TextButton(onClick = { logout = false }) { Text("取消") } })
}

@Composable fun SyncChoiceDialog(app: MikuApplication,onMessage: (String)->Unit = {}) {
    SyncChoiceDialog(app.sync,onMessage)
}

@Composable internal fun SyncChoiceDialog(controller: CloudSync,onMessage: (String)->Unit = {}) {
    val sync by controller.state.collectAsStateWithLifecycle()
    var awaitingResult by remember { mutableStateOf(false) }
    val deliverMessage by rememberUpdatedState(onMessage)
    LaunchedEffect(sync.busy,sync.conflict,sync.message,sync.error,awaitingResult) {
        if (awaitingResult && !sync.busy && sync.conflict == null) {
            (sync.error ?: sync.message)?.let(deliverMessage)
            awaitingResult = false
        }
    }
    val conflict = sync.conflict ?: return
    var choice by remember(conflict) { mutableIntStateOf(0) }
    val differences = remember(conflict) { StudyComparison.differences(conflict.local,conflict.remote) }
    fun postpone() {
        awaitingResult = false
        controller.cancelChoice()
        controller.state.value.message?.let(deliverMessage)
    }
    AlertDialog(onDismissRequest = { if (!sync.busy) postpone() },title = { Text("选择学习资料的同步方式") },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("本地：${StudyComparison.describe(conflict.local)}\n云端：${StudyComparison.describe(conflict.remote)}")
            if (differences.isNotEmpty()) Text("存在差异：${differences.joinToString("、")}",style = MaterialTheme.typography.bodySmall)
            Column(Modifier.selectableGroup(),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "合并本地与云端" to "保留每日较大的学习值，合并待办与计划，使用当前设备的计时设置。",
                    "使用云端资料" to "将云端资料保存到本机，替换当前本地学习资料。",
                    "保留本地资料" to "保留本机的学习资料，并上传以替换云端资料。"
                ).forEachIndexed { index,(title,description) ->
                    Surface(shape = RoundedCornerShape(20.dp),color = if (choice == index) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth().selectable(selected = choice == index,enabled = !sync.busy,
                            role = Role.RadioButton,onClick = { choice = index }).padding(12.dp),verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RadioButton(selected = choice == index,onClick = null,enabled = !sync.busy)
                            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(title,style = MaterialTheme.typography.titleSmall)
                                Text(description,style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            Text("切换账号时会保留原账号的本地资料备份。",style = MaterialTheme.typography.bodySmall)
            if (sync.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            sync.error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
        }
    },confirmButton = {
        Button(onClick = { awaitingResult = true; controller.resolve(choice) },enabled = !sync.busy) {
            Text(if (sync.busy) "正在处理…" else "确认选择")
        }
    },dismissButton = { TextButton(onClick = { postpone() },enabled = !sync.busy) { Text("暂不同步") } })
}

fun countdownLabel(date: String): String {
    val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(),LocalDate.parse(date))
    return if (days > 0) "还有 $days 天" else if (days == 0L) "就是今天" else "已过 ${-days} 天"
}
