package io.github.chorusfruit233.studywithmiku

import org.json.JSONObject
import java.io.IOException

/** The web timer counts whole seconds. Project only credited time, never timer settings or unrelated numbers. */
internal object StudyUploadTime {
    private fun wholeSeconds(record: JSONObject,vararg keys: String) {
        for (key in keys) {
            val seconds = (record.opt(key) as? Number)?.toDouble() ?: continue
            if (!seconds.isFinite() || seconds < 0 || seconds > Long.MAX_VALUE / 1000.0) {
                throw IOException("学习资料含无效数值，请检查后重试")
            }
            // Normalize floating-point noise at the native millisecond boundary before dropping the remainder.
            record.put(key,StudyProtocol.studyMillis(seconds) / 1000L)
        }
    }

    fun data(source: JSONObject): JSONObject = StudyProtocol.deepCopy(source).apply {
        optJSONObject("settings")?.remove("notificationVolume")
        optJSONObject("stats")?.let { wholeSeconds(it,"totalStudyTime","todayStudyTime") }
    }

    fun calendar(source: JSONObject): JSONObject = StudyProtocol.deepCopy(source).apply {
        optJSONObject("dailyLog")?.let { log ->
            log.keys().forEach { date -> log.optJSONObject(date)?.let { wholeSeconds(it,"studyTime") } }
        }
    }

    fun project(study: CloudStudy) = CloudStudy(data(study.data),calendar(study.calendar))
}
