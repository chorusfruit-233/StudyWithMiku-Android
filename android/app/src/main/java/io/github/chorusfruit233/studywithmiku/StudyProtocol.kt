package io.github.chorusfruit233.studywithmiku

import org.json.JSONObject
import org.json.JSONArray
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Base64
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

const val STUDY_SITE = "https://study.mikumod.com"
const val ACCOUNT_SITE = "https://mikumod.com"
// Public web deployment uses a separate origin for study data and user profiles.
const val ACCOUNT_API_SITE = "https://mikumods.com"
// The website deploys chat, playlist lookup and report stats on the same Worker.
private const val STUDY_WORKER_HOST = "online.study.mikumods.com"
internal const val STUDY_WORKER = "https://$STUDY_WORKER_HOST"
const val STUDY_WS = "wss://$STUDY_WORKER_HOST/ws"
val LOGIN_URL = "$ACCOUNT_SITE/login?redirect=study&callback=${URLEncoder.encode(STUDY_SITE,"UTF-8")}"
data class TokenClaims(val userId: String, val username: String, val expiresAt: Long)
data class ChatMessage(val id: String, val userId: String, val username: String, val content: String,
    val createdAt: String, val location: String = "", val roomId: String = "global", val clientId: String = "") {
    val timestamp get() = runCatching { Instant.parse(createdAt).toEpochMilli() }.getOrDefault(0)
}
data class SharedSong(val platform: String, val playlistId: String, val index: Int, val name: String, val cover: String, val playlistName: String)
data class ChatReply(val replyToId: String,val text: String)
data class CloudStudy(val data: JSONObject = JSONObject(), val calendar: JSONObject = JSONObject())

internal fun JSONObject.finiteDouble(key: String,fallback: Double = 0.0) = optDouble(key,fallback).takeIf { it.isFinite() } ?: fallback

object StudyProtocol {
    private val isoDay = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
    private val legacyDay = Regex("(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun) ([A-Z][a-z]{2} [0-9]{1,2} [0-9]{4})")
    private val legacyDayFormat = DateTimeFormatter.ofPattern("MMM d uuuu",Locale.US)
        .withResolverStyle(ResolverStyle.STRICT)

    fun callbackToken(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host != "study.mikumod.com" || uri.port !in listOf(-1,443) || uri.userInfo != null || uri.path !in listOf("","/")) return null
        return uri.rawFragment?.split('&')?.map { it.split('=',limit = 2) }?.firstOrNull { it.first() == "study_token" && it.size == 2 }
            ?.get(1)?.let { runCatching { URLDecoder.decode(it,"UTF-8") }.getOrNull() }?.takeIf { it.length in 1..16384 }
    }
    /** Claims are display hints; the account API must validate the signature before login is accepted. */
    fun tokenClaims(token: String, nowSeconds: Long = Instant.now().epochSecond): TokenClaims {
        val parts = token.split('.')
        require(parts.size == 3 && parts.all { it.isNotBlank() }) { "登录凭据格式无效" }
        val header = JSONObject(String(Base64.getUrlDecoder().decode(parts[0]),Charsets.UTF_8))
        require(header.optString("alg").isNotBlank() && header.optString("alg").lowercase() != "none") { "登录凭据格式无效" }
        val p = JSONObject(String(Base64.getUrlDecoder().decode(parts[1]),Charsets.UTF_8))
        val uid = p.optString("sub")
        require(uid.isNotBlank() && uid.length <= 200) { "登录凭据缺少用户信息" }
        val expiry = p.optLong("exp")
        require(expiry > nowSeconds) { "登录已过期，请重新登录" }
        return TokenClaims(uid,p.optString("username").ifBlank { uid.take(8) },expiry)
    }
    fun chat(o: JSONObject): ChatMessage? {
        val id = o.optString("id")
        if (id.isBlank()) return null
        return ChatMessage(id,o.optString("userId"),o.optString("username"),o.optString("content"),
            o.optString("createdAt"),o.optString("location"),o.optString("roomId","global"),o.optString("clientId"))
    }
    fun mergeMessages(vararg lists: List<ChatMessage>) = lists.flatMap { it }.associateBy { it.id }.values
        .sortedWith(compareBy<ChatMessage> { it.timestamp }.thenBy { it.id })
    /** Original text protocol: the worker stores the reply prefix as ordinary message content. */
    fun reply(content: String): ChatReply? {
        val match = Regex("^\\[reply:([^\\]]+)]").find(content) ?: return null
        return ChatReply(match.groupValues[1],content.substring(match.value.length))
    }
    fun replyMessage(replyToId: String,text: String): String? {
        val id = replyToId.trim()
        val body = text.trim()
        if (id.isBlank() || ']' in id || body.isBlank()) return null
        return "[reply:$id]$body"
    }
    fun replySummary(content: String): String {
        val body = (reply(content)?.text ?: content).trim()
        if (body.isEmpty()) return "[空消息]"
        if (stickerId(body) != null) return "[表情包]"
        sharedSong(body)?.let { return "[音乐] ${it.name.ifBlank { "未知歌曲" }}" }
        countdown(body)?.let { return "[倒计时] ${it.title.ifBlank { it.date }}" }
        return if (body.length > 40) body.take(40)+"…" else body
    }
    val stickerOrder = (1..21).filter { it != 5 }
    fun stickerExtension(id: Int) = when (id) { 4,11,13,14,17,18,19 -> "jpg"; 12,15,20,21 -> "gif"; 16 -> "png"; else -> "webp" }
    fun stickerId(content: String): Int? = Regex("^\\[sticker:([0-9]+)]$").matchEntire(content)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..21 }
    fun stickerMessage(id: Int) = if (id in stickerOrder) "[sticker:$id]" else ""
    fun stickerUrl(id: Int): String {
        val ext = stickerExtension(id)
        return "$STUDY_SITE/sticker/$id.$ext"
    }
    private fun payload(content: String,prefix: String): JSONObject? = if (content.startsWith(prefix) && content.endsWith(']'))
        runCatching { JSONObject(content.substring(prefix.length,content.length-1)) }.getOrNull() else null
    fun sharedSong(content: String): SharedSong? {
        val p = payload(content,"[music:") ?: return null
        val platform = p.optString("p")
        val id = p.optString("pid")
        val index = p.optDouble("i",Double.NaN)
        if (platform !in listOf("netease","tencent") || !id.matches(Regex("[0-9]{1,30}")) || !index.isFinite() || index < 0 || index % 1 != 0.0 || index > 100000) return null
        return SharedSong(platform,id,index.toInt(),p.optString("n"),p.optString("c"),p.optString("pn"))
    }
    fun songShare(song: Song): String? {
        if (song.playlistId.isBlank() || song.playlistIndex < 0) return null
        val platform = song.platform.ifBlank { if (song.builtin) "netease" else "" }
        if (platform !in listOf("netease","tencent")) return null
        val cover = song.publicCover.ifBlank { song.cover }.let { Regex("[?&]id=([^&]+)").find(it)?.groupValues?.get(1) ?: it }
        return "[music:${JSONObject().put("p",platform).put("pid",song.playlistId).put("i",song.playlistIndex)
            .put("n",song.webTitle.ifBlank { song.title }.take(180)).put("c",cover).put("pn",song.playlistName.take(80))}]"
    }
    fun sharedCover(share: SharedSong,api: String): String {
        val cover = share.cover
        if (cover.startsWith('/')) return "$STUDY_SITE$cover"
        if (cover.startsWith("http")) {
            val uri = runCatching { URI(cover) }.getOrNull() ?: return ""
            return cover.takeIf { uri.scheme in listOf("http","https") && uri.userInfo == null && uri.host in setOf(
                "p1.music.126.net","p2.music.126.net","p3.music.126.net","p4.music.126.net","y.gtimg.cn","imgcache.qq.com") } ?: ""
        }
        return if (cover.isNotBlank()) "$api?server=${share.platform}&type=pic&id=${URLEncoder.encode(cover,"UTF-8")}" else ""
    }
    fun countdown(content: String): CountdownDay? {
        val p = payload(content,"[countdown:") ?: return null
        val title = p.optString("t").take(40)
        val date = p.optString("d")
        if (title.isBlank() || !validDate(date)) return null
        return CountdownDay("shared",title,date)
    }
    fun countdownShare(day: CountdownDay) = "[countdown:${JSONObject().put("t",day.title.take(40)).put("d",day.date)}]"
    private fun isoDate(value: String): LocalDate? =
        if (isoDay.matches(value)) runCatching { LocalDate.parse(value) }.getOrNull() else null
    fun validDate(value: String) = isoDate(value) != null
    internal fun studyDate(value: Any?): LocalDate? {
        val text = (value as? String)?.trim() ?: return null
        isoDate(text)?.let { return it }
        // The weekday in old toDateString values is redundant. Both formats represent a local day.
        val date = legacyDay.matchEntire(text)?.groupValues?.get(1) ?: return null
        return runCatching { LocalDate.parse(date,legacyDayFormat) }.getOrNull()
    }
    fun wireId(id: String): Any = id.toLongOrNull() ?: id
    fun deepCopy(o: JSONObject) = JSONObject(o.toString())
    fun studyMillis(seconds: Double) = if (seconds.isFinite()) (seconds*1000).roundToLong() else 0L
    fun durationSeconds(minutes: Double) = (minutes*60).roundToInt()
    /** Compare JSON values, not key order or 60 versus 60.0 returned by different clients. */
    private fun canonical(value: Any?): String = when (value) {
        null,JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",","{","}") {
            JSONObject.quote(it)+":"+canonical(value.get(it))
        }
        is JSONArray -> (0 until value.length()).joinToString(",","[","]") { canonical(value.get(it)) }
        is Number -> runCatching { java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString() }.getOrDefault(value.toString())
        is Boolean -> value.toString()
        else -> JSONObject.quote(value.toString())
    }
    fun sameStudy(a: CloudStudy,b: CloudStudy) = canonical(a.data) == canonical(b.data) && canonical(a.calendar) == canonical(b.calendar)
    internal fun sameJson(a: Any?,b: Any?) = canonical(a) == canonical(b)
    /** Daily history is authoritative locally; midnight rolls the derived today counters over. */
    fun sameLocalStudy(a: CloudStudy,b: CloudStudy): Boolean {
        fun stable(study: CloudStudy): CloudStudy {
            val data = deepCopy(study.data).apply { remove("revision") }
            data.optJSONObject("stats")?.let { stats -> listOf("lastDate","todayStudyTime","todayPomodoros").forEach { stats.remove(it) } }
            val calendar = deepCopy(study.calendar)
            calendar.optJSONObject("dailyLog")?.let { log -> log.keys().asSequence().toList().forEach { date ->
                val day = log.optJSONObject(date)
                if (day != null && day.optDouble("studyTime",0.0) == 0.0 && day.optInt("pomodoros",0) == 0) log.remove(date)
            } }
            return CloudStudy(data,calendar)
        }
        return sameStudy(stable(a),stable(b))
    }
    fun merged(local: CloudStudy,remote: CloudStudy): CloudStudy {
        val data = deepCopy(remote.data)
        val stats = deepCopy(remote.data.optJSONObject("stats") ?: JSONObject())
        val localStats = local.data.optJSONObject("stats") ?: JSONObject()
        fun value(objectValue: JSONObject,key: String) = objectValue.finiteDouble(key).coerceAtLeast(0.0)
        listOf("totalStudyTime","totalPomodoros").forEach { stats.put(it,maxOf(value(stats,it),value(localStats,it))) }
        val today = LocalDate.now()
        val remoteIsToday = studyDate(stats.opt("lastDate")) == today
        val localIsToday = studyDate(localStats.opt("lastDate")) == today
        listOf("todayStudyTime","todayPomodoros").forEach { stats.put(it,maxOf(
            if (remoteIsToday) value(stats,it) else 0.0,
            if (localIsToday) value(localStats,it) else 0.0)) }
        stats.put("lastDate",today.toString())
        data.put("stats",stats)
        fun combined(a: JSONArray?,b: JSONArray?): JSONArray {
            val byId = linkedMapOf<String,JSONObject>()
            listOf(b,a).forEach { arr -> if (arr != null) for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { item ->
                    val id = item.optString("id")
                    if (id.isNotBlank()) {
                        val combined = byId[id]?.let(::deepCopy) ?: JSONObject()
                        item.keys().forEach { key -> combined.put(key,item.get(key)) }
                        byId[id] = combined
                    }
                }
            } }
            return JSONArray().apply { byId.values.forEach { put(it) } }
        }
        data.put("todos",combined(local.data.optJSONArray("todos"),remote.data.optJSONArray("todos")))
        val settings = deepCopy(remote.data.optJSONObject("settings") ?: JSONObject())
        local.data.optJSONObject("settings")?.let { s -> s.keys().forEach { key -> if (key != "countdowns") settings.put(key,s.get(key)) } }
        settings.put("countdowns",combined(local.data.optJSONObject("settings")?.optJSONArray("countdowns"),settings.optJSONArray("countdowns")))
        data.put("settings",settings)
        val log = JSONObject()
        val plans = JSONObject()
        val dates = linkedSetOf<String>()
        listOf(local.calendar,remote.calendar).forEach { c -> c.optJSONObject("dailyLog")?.keys()?.forEach { dates.add(it) }; c.optJSONObject("plans")?.keys()?.forEach { dates.add(it) } }
        dates.forEach { date ->
            val l = local.calendar.optJSONObject("dailyLog")?.optJSONObject(date) ?: JSONObject()
            val r = remote.calendar.optJSONObject("dailyLog")?.optJSONObject(date) ?: JSONObject()
            if (l.length() > 0 || r.length() > 0) {
                val day = deepCopy(l)
                r.keys().forEach { key -> day.put(key,r.get(key)) }
                log.put(date,day.put("studyTime",maxOf(value(l,"studyTime"),value(r,"studyTime")))
                    .put("pomodoros",maxOf(value(l,"pomodoros"),value(r,"pomodoros"))))
            }
            val array = combined(local.calendar.optJSONObject("plans")?.optJSONArray(date),remote.calendar.optJSONObject("plans")?.optJSONArray(date))
            if (array.length() > 0) plans.put(date,array)
        }
        return CloudStudy(data,deepCopy(remote.calendar).put("dailyLog",log).put("plans",plans))
    }
}
