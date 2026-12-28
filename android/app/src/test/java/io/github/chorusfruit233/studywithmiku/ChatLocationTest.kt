package io.github.chorusfruit233.studywithmiku

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException

class ChatLocationTest {
    private val table = JSONObject(File("src/main/assets/locations.json").readText())
    private fun ipip(country: String,region: String = "") = """{"ret":"ok","data":{"location":["$country","$region"]}}"""
    private fun ipwho(code: String,region: String = "") = """{"success":true,"country_code":"$code","region":"$region"}"""

    @Test fun primaryAcceptsOnlyWorkerNamesAndNormalizesProvinces() = runTest {
        for ((input,expected) in listOf(ipip("中国","广东省") to "广东",ipip("中国","新疆维吾尔自治区") to "新疆",
                ipip("中国","香港特别行政区") to "中国香港",ipip("印度") to "印度",ipip("冰岛") to "冰岛",ipip("印度尼西亚") to "印尼",ipip("中国","Nei Mongol Zizhiqu") to "内蒙古")) {
            val locator = ChatLocation(table) { assertEquals("https://myip.ipip.net/json",it); input }
            assertEquals(expected,locator.detect())
        }
    }

    @Test fun unknownNamesUseFallbackCountryCodesAndChineseRegions() = runTest {
        for ((input,expected) in listOf(ipwho("ID") to "印尼",ipwho("CN","Guangdong Province") to "广东",
                ipwho("cn","ZJ") to "浙江",ipwho("TW","台北") to "中国台湾",ipwho("XX") to "")) {
            val locator = ChatLocation(table) { if (it.startsWith("https://ipwho.is/")) input else ipip("未知国家") }
            assertEquals(expected,locator.detect())
        }
    }

    @Test fun timeoutsAndUnrecognizedRegionsNeverSendArbitraryText() = runTest {
        assertEquals("土耳其",ChatLocation(table) { if (it.contains("ipip")) throw SocketTimeoutException() else ipwho("TR") }.detect())
        assertEquals("中国",ChatLocation(table) { if (it.contains("ipip")) ipip("中国","未知地名") else "invalid" }.detect())
        assertEquals("",ChatLocation(table) { throw SocketTimeoutException() }.detect())
        assertEquals(249,table.getJSONObject("COUNTRIES").length())
    }

    @Test fun cancellingLocationSharingStopsBeforeContactingFallback() = runTest {
        var calls = 0
        val locator = ChatLocation(table) { calls++; throw CancellationException() }
        assertTrue(runCatching { locator.detect() }.exceptionOrNull() is CancellationException)
        assertEquals(1,calls)
    }
}
