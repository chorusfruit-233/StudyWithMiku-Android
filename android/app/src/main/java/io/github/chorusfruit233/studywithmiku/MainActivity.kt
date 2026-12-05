@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package io.github.chorusfruit233.studywithmiku

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as MikuApplication
    private val backgroundAccess by lazy { BackgroundAccess(this) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by app.store.prefs.collectAsStateWithLifecycle()
            DisposableEffect(prefs.keepScreenOn) {
                if (prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
            MikuTheme(prefs) { MikuApp(app,backgroundAccess) }
        }
    }
    override fun onStart() {
        super.onStart()
        app.chat.start(); app.extras.start()
        if (app.timer.state.value.running) ContextCompat.startForegroundService(this,Intent(this,FocusService::class.java))
    }
    override fun onResume() { super.onResume(); backgroundAccess.refresh() }
    override fun onStop() { app.timer.flush(); app.chat.stop(); app.extras.stop(); super.onStop() }
}

@Composable internal fun MikuApp(app: MikuApplication,backgroundAccess: BackgroundAccess) {
    val prefs by app.store.prefs.collectAsStateWithLifecycle()
    val timer by app.timer.state.collectAsStateWithLifecycle()
    val library by app.store.library.collectAsStateWithLifecycle()
    val logs by app.store.logs.collectAsStateWithLifecycle()
    val todos by app.store.todos.collectAsStateWithLifecycle()
    val music = remember(prefs.musicEnabled) { MusicConnection(app,enabled = prefs.musicEnabled) }
    val playback by music.state.collectAsStateWithLifecycle()
    LaunchedEffect(library.songs,playback.connected) { music.syncLibrary(library.songs) }
    DisposableEffect(music) { onDispose { music.close() } }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var about by rememberSaveable { mutableStateOf(false) }
    var communityPage by rememberSaveable { mutableIntStateOf(0) }
    var player by remember { mutableStateOf(false) }
    var chatSheet by remember { mutableStateOf(false) }
    val reportAccount by app.auth.state.collectAsStateWithLifecycle()
    var yearlyReport by rememberSaveable(reportAccount.userId,reportAccount.expiresAt,reportAccount.expired) { mutableStateOf(false) }
    val seenFeatures = remember { app.getSharedPreferences("seen_features",0) }
    var recordsUnread by remember { mutableStateOf(!seenFeatures.getBoolean("yearly_report_2026",false)) }
    LaunchedEffect(prefs.musicEnabled) {
        if (!prefs.musicEnabled) { if (tab == 1) tab = 0; player = false }
    }
    val chat by app.chat.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun message(text: String) { scope.launch { snackbar.showSnackbar(text) } }
    val ignoresBatteryOptimizations by backgroundAccess.ignoresBatteryOptimizations.collectAsStateWithLifecycle()
    var batteryGuidance by rememberSaveable { mutableStateOf(false) }
    fun showBatteryGuidance() { backgroundAccess.markGuidanceShown(); batteryGuidance = true }
    val backgroundPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        backgroundAccess.refresh()
        showBatteryGuidance()
    }
    fun requestBackgroundPermission() {
        when (backgroundAccess.requestPermission { backgroundPermission.launch(it) }) {
            BackgroundRequestResult.LAUNCHED -> Unit
            BackgroundRequestResult.ALREADY_ALLOWED -> showBatteryGuidance()
            BackgroundRequestResult.UNAVAILABLE -> {
                showBatteryGuidance()
                message("无法打开权限页面，请在系统设置中允许应用后台运行")
            }
        }
    }
    fun openAppSystemSettings() {
        if (!backgroundAccess.openAppSettings()) message("请在系统设置 → 应用 → Study With Miku 中打开电池或后台耗电管理")
    }
    LaunchedEffect(timer.running) {
        if (timer.running) when (backgroundAccess.nextAutomaticPrompt()) {
            BackgroundPrompt.REQUEST_PERMISSION -> requestBackgroundPermission()
            BackgroundPrompt.SHOW_GUIDANCE -> showBatteryGuidance()
            null -> Unit
        }
    }
    LaunchedEffect(playback.error) { playback.error?.let { snackbar.showSnackbar(it) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { app.timer.toggle() }
    fun toggleTimer() {
        if (!timer.running && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app,Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !app.getSharedPreferences("permissions",0).getBoolean("asked",false)) {
            app.getSharedPreferences("permissions",0).edit().putBoolean("asked",true).apply()
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else app.timer.toggle()
    }
    val visibleTab = if (!prefs.musicEnabled && tab == 1) 0 else tab
    LaunchedEffect(visibleTab) {
        if (visibleTab == 3 && recordsUnread) {
            recordsUnread = false
            seenFeatures.edit().putBoolean("yearly_report_2026",true).apply()
        }
    }
    AdaptiveAppScaffold(visibleTab,{ tab = it },snackbar,
        title = {
            Row(Modifier.weight(1f),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Surface(shape = RoundedCornerShape(12.dp),color = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(Icons.Rounded.GraphicEq,null,Modifier.padding(9.dp).size(21.dp),tint = MaterialTheme.colorScheme.primary)
                }
                Column {
                    Text("STUDY WITH MIKU",fontSize = 12.sp,fontWeight = FontWeight.ExtraBold,letterSpacing = 1.4.sp,maxLines = 1)
                    Text(if (chat.connected) "${chat.online} 人正在一起学习${if (chat.adminOnline) " · 管理员在线" else ""}" else "和 Miku 一起，慢慢变好",fontSize = 10.sp,color = MaterialTheme.colorScheme.onSurfaceVariant,maxLines = 1)
                }
            }
        },
        actions = {
            if (tab != 4) IconButton(onClick = { chatSheet = true }) { Icon(Icons.Rounded.ChatBubbleOutline,"打开聊天室") }
            IconButton(onClick = { settings = true }) { Icon(Icons.Rounded.Tune,"设置") }
        },
        musicEnabled = prefs.musicEnabled,
        recordsUnread = recordsUnread,
        miniPlayer = if (!prefs.musicEnabled || playback.songId == null) null else { compact ->
            MiniPlayer(library.songs.find { it.id == playback.songId },playback,music,compact = compact) { player = true }
        },
    ) {
        AnimatedContent(targetState = visibleTab,transitionSpec = { fadeIn() togetherWith fadeOut() },label = "页面切换") { selected ->
            when (selected) {
                0 -> FocusScreen(prefs,timer,logs,todos,app.store,app.timer,app.extras,::toggleTimer)
                1 -> if (prefs.musicEnabled) LibraryScreen(library,playback,app.store,music,app.onlineMusic,::message) { player = true }
                2 -> TasksScreen(todos,app.store) { content -> if (!app.auth.state.value.loggedIn) app.openLogin() else if (app.chat.sendChat(content,app.extras.messageLocation())) { communityPage = 0; tab = 4; message("已加入聊天发送队列") } else message("连接成功后再分享") }
                3 -> RecordsScreen(logs,todos,onYearlyReport = { yearlyReport = true })
                else -> CommunityScreen(app,music,::message,communityPage,{ communityPage = it }) { player = true }
            }
        }
    }
    if (settings) SettingsSheet(prefs,app.store,app.timer,onDismiss = { settings = false },onAbout = { settings = false; about = true },
        ignoresBatteryOptimizations = ignoresBatteryOptimizations,onRequestBackgroundPermission = ::requestBackgroundPermission,
        onOpenSystemSettings = ::openAppSystemSettings)
    if (batteryGuidance) BatteryGuidanceDialog(onDismiss = { batteryGuidance = false },onOpenSettings = {
        batteryGuidance = false; openAppSystemSettings()
    })
    if (about) AboutSheet { about = false }
    if (yearlyReport && visibleTab == 3) StudyReportSheet(load = { loadStudyReport(app) }) { yearlyReport = false }
    if (player && prefs.musicEnabled) PlayerSheet(library,playback,app.store,music,onShare = { song ->
        if (!app.auth.state.value.loggedIn) app.openLogin()
        else if (app.chat.sendChat(StudyProtocol.songShare(song) ?: "",app.extras.messageLocation())) { player = false; chatSheet = false; communityPage = 0; tab = 4; message("已加入聊天发送队列") }
        else message("连接成功后再分享")
    }) { player = false }
    if (chatSheet) FocusChatSheet(onDismiss = { chatSheet = false }) {
        ChatPane(app,music,::message) { chatSheet = false; player = true }
    }
    SyncChoiceDialog(app,::message)
}

@Composable fun PageHeading(eyebrow: String, title: String, subtitle: String? = null) {
    val compact = LocalCompactHeight.current
    Column(Modifier.padding(top = 12.dp,bottom = 10.dp),verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        Text(eyebrow,color = MaterialTheme.colorScheme.primary,style = MaterialTheme.typography.labelMedium,letterSpacing = 2.sp)
        Text(title,style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge)
        subtitle?.let { Text(it,style = MaterialTheme.typography.bodyMedium,color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
