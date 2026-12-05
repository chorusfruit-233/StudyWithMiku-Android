@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.chorusfruit233.studywithmiku

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate
import java.util.concurrent.TimeUnit

private val reportChatApi by lazy { ReportChatApi() }

internal suspend fun loadStudyReport(app: MikuApplication): YearlyStudyReport {
    app.timer.flush()
    val account = app.auth.state.value
    val owner = app.store.studyOwner
    val token = if (account.loggedIn && account.userId == owner) app.auth.token() else ""
    val end = LocalDate.now()
    val logs = app.store.logs.value
    val tasks = app.store.todos.value
    val total = app.store.studyTotals()
    val (site, chat) = withContext(Dispatchers.IO) {
        val site = app.assets.open("site-snapshot.json").bufferedReader().use {
            ReportSiteSnapshot.read(JSONObject(it.readText()))
        }
        site to reportChatApi.fetch(token)
    }
    check(app.store.studyOwner == owner && app.auth.state.value.userId == account.userId &&
        (token.isEmpty() || app.auth.token() == token)) { "账号已切换" }
    return YearlyStudyReport.build(end, logs, tasks, total, account.username.takeIf { token.isNotEmpty() }.orEmpty(), site)
        .copy(chat = chat)
}

private data class ReportPreview(val bitmap: Bitmap, val filename: String, val description: String)

@Composable internal fun StudyReportSheet(load: suspend () -> YearlyStudyReport, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestLoad by rememberUpdatedState(load)
    var preview by remember { mutableStateOf<ReportPreview?>(null) }
    var generating by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    var generationFailed by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = {
        it != SheetValue.Hidden || !exporting
    })

    LaunchedEffect(retry) {
        generating = true
        generationFailed = false
        notice = null
        try {
            val report = latestLoad()
            if (report.hasActivity) {
                val image = withContext(Dispatchers.Default) { StudyReportImage.render(context, report) }
                preview = ReportPreview(image, "StudyWithMiku-${report.end}.png",
                    "最近 365 天的年度回顾。专注 ${reportDuration(report.focusMillis)}，完成 ${report.pomodoros} 个番茄，学习 ${report.activeDays} 天。")
            } else notice = "最近一年还没有学习记录。"
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            generationFailed = true
            notice = "海报生成失败，请重试。"
        } finally {
            generating = false
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val bitmap = preview?.bitmap
        if (uri == null || bitmap == null) {
            exporting = false
        } else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                    output.use { writeReportPng(bitmap, it) }
                }
                notice = "海报已保存。"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = "无法保存图片，请选择其他位置后重试。"
            } finally {
                exporting = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!exporting) onDismiss() }, sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("年度回顾", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                IconButton(onClick = onDismiss, enabled = !exporting) { Icon(Icons.Rounded.Close, "关闭年度回顾") }
            }
            if (generating) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在生成海报…", style = MaterialTheme.typography.bodyMedium)
            }
            preview?.let { poster ->
                Box(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.TopCenter) {
                    val image = remember(poster.bitmap) { poster.bitmap.asImageBitmap() }
                    Image(image, poster.description, Modifier.widthIn(max = 460.dp).fillMaxWidth()
                        .aspectRatio(poster.bitmap.width.toFloat() / poster.bitmap.height).clip(RoundedCornerShape(24.dp)))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = {
                        notice = null
                        exporting = true
                        runCatching { save.launch(poster.filename) }.onFailure {
                            exporting = false
                            notice = "无法打开文件选择器。"
                        }
                    }, modifier = Modifier.weight(1f), enabled = !exporting) {
                        Icon(Icons.Rounded.FileDownload, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("保存图片")
                    }
                    Button(onClick = {
                        notice = null
                        exporting = true
                        scope.launch {
                            try {
                                val uri = withContext(Dispatchers.IO) { reportShareUri(context, poster.bitmap) }
                                val send = Intent(Intent.ACTION_SEND).setType("image/png")
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    .apply { clipData = ClipData.newUri(context.contentResolver, "年度学习回顾", uri) }
                                context.startActivity(Intent.createChooser(send, "分享年度回顾"))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                notice = "无法分享图片，请稍后重试。"
                            } finally {
                                exporting = false
                            }
                        }
                    }, modifier = Modifier.weight(1f), enabled = !exporting) {
                        Icon(Icons.Rounded.Share, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("分享")
                    }
                }
            }
            notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (generationFailed) TextButton(onClick = { retry++ }) { Text("重试") }
        }
    }
}

private fun writeReportPng(bitmap: Bitmap, output: OutputStream) {
    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw IOException("PNG encoding failed")
}

internal fun reportShareUri(context: Context, bitmap: Bitmap): Uri {
    val dir = File(context.cacheDir, "study_reports").apply { mkdirs() }
    val expiry = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
    dir.listFiles()?.filter { it.isFile && it.lastModified() < expiry }?.forEach { it.delete() }
    val output = File.createTempFile("StudyWithMiku-", ".png", dir)
    try {
        output.outputStream().use { writeReportPng(bitmap, it) }
        return FileProvider.getUriForFile(context, "${context.packageName}.reports", output)
    } catch (e: Exception) {
        output.delete()
        throw e
    }
}
