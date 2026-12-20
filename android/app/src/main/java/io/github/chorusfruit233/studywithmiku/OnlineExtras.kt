package io.github.chorusfruit233.studywithmiku

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.json.JSONArray
import kotlin.random.Random

data class Quote(val text: String,val source: String)
class OnlineExtras(context: Context) {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val quotes = JSONArray(context.assets.open("quotes.json").bufferedReader().use { it.readText() }).objects().map { Quote(it.optString("text"),it.optString("source")) }
    private val disk = context.getSharedPreferences("online_extras",Context.MODE_PRIVATE)
    private val _quote = MutableStateFlow(quotes.random())
    val quote = _quote.asStateFlow()
    private val locator = ChatLocation(JSONObject(context.assets.open("locations.json").bufferedReader().use { it.readText() }))
    private var detecting: Job? = null
    private fun cachedLocation(): String {
        if (!shareLocation || System.currentTimeMillis()-disk.getLong("location_time",0) !in 0L until 30*60_000L) return ""
        return disk.getString("location","").orEmpty().takeIf(locator::valid).orEmpty()
    }
    private val _location = MutableStateFlow(cachedLocation())
    val location = _location.asStateFlow()
    var shareLocation: Boolean
        get() = disk.getBoolean("share_location",true)
        set(value) {
            disk.edit().putBoolean("share_location",value).apply()
            if (value) refreshLocation() else {
                detecting?.cancel()
                _location.value = ""
                disk.edit().remove("location").remove("location_time").apply()
            }
        }
    private var active: Job? = null
    fun start() {
        if (active != null) return
        refreshLocation()
        active = scope.launch { while (isActive) { refreshQuote(); delay(5*60_000) } }
    }
    fun stop() { active?.cancel(); active = null }
    fun refreshQuote(forceOnline: Boolean = false) { scope.launch {
        _quote.value = quotes.random()
        if (!forceOnline && Random.nextBoolean()) return@launch
        try {
            val o = withContext(Dispatchers.IO) { JSONObject(MusicHttp.text("https://v1.hitokoto.cn/?c=a&c=d&c=i&c=k")) }
            if (o.optString("hitokoto").isNotBlank()) _quote.value = Quote(o.optString("hitokoto"),
                listOf(o.optString("from_who"),o.optString("from").takeIf { it.isNotBlank() }?.let { "《$it》" } ?: "").filter { it.isNotBlank() }.joinToString(" "))
        } catch (e: CancellationException) { throw e } catch (_: Exception) { /* Local quote is the same fallback as the website. */ }
    } }
    fun refreshLocation(force: Boolean = false) {
        if (!shareLocation || detecting?.isActive == true) return
        _location.value = cachedLocation()
        if (!force && _location.value.isNotBlank()) return
        detecting = scope.launch {
            val value = locator.detect()
            ensureActive()
            if (value.isNotEmpty() && shareLocation) {
                disk.edit().putString("location",value).putLong("location_time",System.currentTimeMillis()).apply()
                _location.value = value
            }
        }
    }
    fun filterLocation(value: String) = if (shareLocation && locator.valid(value)) value else ""
    fun messageLocation(): String {
        refreshLocation()
        return if (shareLocation) _location.value else ""
    }
}
