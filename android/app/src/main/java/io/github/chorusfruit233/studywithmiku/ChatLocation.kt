package io.github.chorusfruit233.studywithmiku

import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Names accepted by the upstream chat worker, from src/data/locations.js. */
internal class ChatLocation(
    table: JSONObject,
    private val fetch: suspend (String) -> String = {
        MusicHttp.cancellableText(it,timeoutSeconds = 4,maxBytes = 64 * 1024L)
    }
) {
    private val regions = table.getJSONObject("CN_REGIONS")
    private val codes = table.getJSONObject("CN_REGION_CODES")
    private val countries = table.getJSONObject("COUNTRIES")
    private val aliases = table.optJSONObject("COUNTRY_ALIASES") ?: JSONObject()
    private val local = regions.keys().asSequence().map { regions.getString(it) }.toSet()
    private val allowed = local + countries.keys().asSequence().map { countries.getString(it) }
    private val suffix = Regex("(壮族|回族|维吾尔)?自治区$|特别行政区$|省$|市$|地区$| *(Sheng|Province|Autonomous Region|Prefecture|Municipality|Zizhiqu|Shi|SAR)$",RegexOption.IGNORE_CASE)

    fun valid(value: String) = value in allowed

    private fun region(value: String): String? {
        val name = value.trim().replace(suffix,"").trim()
        return when {
            name in local -> name
            "中国$name" in local -> "中国$name"
            regions.has(name) -> regions.getString(name)
            else -> codes.optString(name.uppercase().removePrefix("CN-")).takeIf { it in local }
        }
    }

    private suspend fun json(url: String): JSONObject? = try {
        JSONObject(fetch(url))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun detect(): String {
        val primary = json("https://myip.ipip.net/json")
        val parts = primary?.takeIf { it.optString("ret") == "ok" }?.optJSONObject("data")?.optJSONArray("location")
        val country = parts?.optString(0).orEmpty().trim()
        if (country == "中国") region(parts?.optString(1).orEmpty())?.let { return it }
        else aliases.optString(country,country).takeIf(::valid)?.let { return it }

        val fallback = if (country == "中国") country else ""
        val secondary = json("https://ipwho.is/")?.takeIf { it.optBoolean("success") } ?: return fallback
        val code = secondary.optString("country_code").uppercase()
        if (code == "CN") {
            codes.optString(secondary.optString("region_code").uppercase().removePrefix("CN-")).takeIf(::valid)?.let { return it }
            region(secondary.optString("region"))?.let { return it }
        }
        return countries.optString(code).takeIf(::valid) ?: fallback
    }
}
