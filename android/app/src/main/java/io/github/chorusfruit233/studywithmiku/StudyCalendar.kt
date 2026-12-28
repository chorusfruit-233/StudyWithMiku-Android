package io.github.chorusfruit233.studywithmiku

import org.json.JSONArray
import org.json.JSONObject

/** One calendar row holds both counters and plans, including explicit empty plans on deletion. */
internal object StudyCalendar {
    private fun dates(vararg calendars: JSONObject): Set<String> = buildSet {
        for (calendar in calendars) for (key in listOf("dailyLog","plans")) {
            calendar.optJSONObject(key)?.keys()?.forEach { if (StudyProtocol.validDate(it)) add(it) }
        }
    }
    private fun JSONObject.log(date: String) = optJSONObject("dailyLog")?.optJSONObject(date) ?: JSONObject()
    private fun JSONObject.plans(date: String) = optJSONObject("plans")?.optJSONArray(date) ?: JSONArray()
    private fun JSONObject.counter(key: String) = finiteDouble(key).coerceAtLeast(0.0)
    private val counters = listOf("studyTime","pomodoros")

    fun merge(base: JSONObject?,local: JSONObject,remote: JSONObject): JSONObject {
        val log = JSONObject()
        val plans = JSONObject()
        for (date in dates(local,remote)) {
            val l = local.log(date)
            val r = remote.log(date)
            val b = base?.log(date)
            val day = StudyProtocol.deepCopy(l)
            r.keys().forEach { day.put(it,r.get(it)) }
            for (key in counters) {
                val value = if (b == null) maxOf(l.counter(key),r.counter(key))
                    else r.counter(key) + (l.counter(key) - b.counter(key)).coerceAtLeast(0.0)
                day.put(key,value)
            }
            if (counters.any { day.counter(it) > 0 }) log.put(date,day)
            val items = StudyDataMerge.mergeItems(base?.plans(date),local.plans(date),remote.plans(date))
            if (items.length() > 0) plans.put(date,items)
        }
        return StudyProtocol.deepCopy(remote).put("dailyLog",log).put("plans",plans)
    }

    fun diff(base: JSONObject,next: JSONObject): JSONObject {
        val log = JSONObject()
        val plans = JSONObject()
        val deleted = JSONArray()
        for (date in dates(base,next)) {
            val before = base.log(date)
            val after = next.log(date)
            val items = next.plans(date)
            if (counters.all { before.counter(it) == after.counter(it) } && StudyProtocol.sameJson(base.plans(date),items)) continue
            if (counters.all { after.counter(it) == 0.0 } && items.length() == 0) {
                deleted.put(date)
            } else {
                log.put(date,JSONObject().put("studyTime",after.counter("studyTime").toLong())
                    .put("pomodoros",after.counter("pomodoros").toLong()))
                plans.put(date,JSONArray(items.toString()))
            }
        }
        return JSONObject().apply {
            if (log.length() > 0) put("dailyLog",log)
            if (plans.length() > 0) put("plans",plans)
            if (deleted.length() > 0) put("deleteDates",deleted)
        }
    }
}
