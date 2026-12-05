package io.github.chorusfruit233.studywithmiku

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

internal fun reportDuration(millis: Long): String {
    val minutes = millis / 60_000
    return when {
        minutes == 0L && millis > 0L -> "不到 1 分钟"
        minutes < 60L -> "$minutes 分钟"
        minutes % 60L == 0L -> "${minutes / 60} 小时"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分"
    }
}

/** The preview and both export actions use the same full-size poster. */
internal object StudyReportImage {
    private const val WIDTH = 1080
    private const val MARGIN = 52f
    private const val HEADER = 350f
    private const val GAP = 20f
    private const val METRIC = 125f
    private const val HEATMAP = 256f
    private val ink = 0xff132f2b.toInt()
    private val secondary = 0xff45625c.toInt()
    private val accent = 0xff08786f.toInt()
    private val surface = 0xffffffff.toInt()
    private val heat = intArrayOf(0xffedf1ee.toInt(), 0xffcbeade.toInt(), 0xff91d7c6.toInt(),
        0xff49b5a6.toInt(), 0xff08786f.toInt())
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)

    fun render(context: Context, report: YearlyStudyReport): Bitmap {
        val chat = report.chat?.takeIf { it.messages > 0 }
        val details = buildList {
            report.busiestDay?.let { add("专注最多的一天" to "${it.date} · ${reportDuration(it.millis)}") }
            if (report.plans.total > 0) add("日历计划" to "${report.plans.done} / ${report.plans.total} 项完成")
            if (report.todos.total > 0) add("待办" to "${report.todos.done} / ${report.todos.total} 项完成")
            if (report.lifetimeMillis > report.focusMillis) add("累计专注" to reportDuration(report.lifetimeMillis))
        }
        val detailsHeight = if (details.isEmpty()) 0f else 30f + 53f * details.size
        val chatHeight = if (chat == null) 0f else 168f
        val footerHeight = if (report.percentile == null) 138f else 180f
        val height = HEADER + GAP + 2 * METRIC + GAP + GAP + HEATMAP + GAP +
            (if (details.isEmpty()) 0f else detailsHeight + GAP) +
            (if (chat == null) 0f else chatHeight + GAP) + footerHeight
        val bitmap = Bitmap.createBitmap(WIDTH, height.roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val draw = Poster(canvas)
        canvas.drawColor(0xffeff5ef.toInt())
        val scene = BitmapFactory.decodeResource(context.resources, R.drawable.scene_1)
        val banner = RectF(0f, 0f, WIDTH.toFloat(), HEADER)
        draw.cover(scene, banner)
        draw.shade(banner)
        draw.text("Study With Miku", MARGIN, 79f, 29f, 0xffbfeee3.toInt(), strong = true)
        draw.text("年度学习回顾", MARGIN, 217f, 80f, surface, strong = true)
        draw.text("${report.start}  –  ${report.end}", MARGIN, 284f, 34f, surface)
        if (report.nickname.isNotBlank()) {
            draw.text(report.nickname.replace(Regex("\\s+"), " "), MARGIN, 324f, 27f, surface)
        }

        var y = HEADER + GAP
        val metrics = listOf(
            "专注时长" to reportDuration(report.focusMillis),
            "完成番茄" to "${number(report.pomodoros)} 个",
            "学习天数" to "${report.activeDays} 天",
            "最长连续" to "${report.longestStreak} 天",
        )
        val metricWidth = (WIDTH - 2 * MARGIN - GAP) / 2
        metrics.forEachIndexed { i, (label, value) ->
            val left = MARGIN + (i % 2) * (metricWidth + GAP)
            val top = y + (i / 2) * (METRIC + GAP)
            draw.rounded(RectF(left, top, left + metricWidth, top + METRIC), 30f,
                if (i == 0) 0xffd3eee2.toInt() else surface)
            draw.text(label, left + 25f, top + 43f, 26f, secondary)
            draw.text(value, left + 25f, top + 94f, 42f, ink, strong = true, maxWidth = metricWidth - 50f)
        }
        y += 2 * (METRIC + GAP)
        draw.card(y, HEATMAP)
        draw.text("学习热力图", MARGIN + 26f, y + 45f, 32f, ink, strong = true)
        draw.heatmap(report.days, y + 93f)
        y += HEATMAP + GAP

        if (details.isNotEmpty()) {
            draw.card(y, detailsHeight)
            details.forEachIndexed { index, (label, value) ->
                val baseline = y + 49f + index * 53f
                draw.text(label, MARGIN + 26f, baseline, 27f, secondary, maxWidth = 325f)
                draw.text(value, MARGIN + 360f, baseline, 29f, ink, strong = true, maxWidth = WIDTH - 2 * MARGIN - 386f)
            }
            y += detailsHeight + GAP
        }

        if (chat != null) {
            draw.card(y, chatHeight)
            draw.text("聊天室", MARGIN + 26f, y + 49f, 29f, ink, strong = true)
            draw.text("${number(chat.messages)} 条消息 · ${number(chat.stickers)} 个表情",
                MARGIN + 26f, y + 99f, 32f, accent, strong = true, maxWidth = 760f)
            draw.text("${number(chat.activeDays)} 天参与聊天", MARGIN + 26f, y + 139f, 26f, secondary)
            chat.topSticker?.let { id ->
                val sticker = context.assets.open("sticker/$id.${StudyProtocol.stickerExtension(id)}")
                    .use { BitmapFactory.decodeStream(it) }
                if (sticker != null) {
                    val right = WIDTH - MARGIN - 32f
                    draw.icon(sticker, RectF(right - 84f, y + 20f, right, y + 104f))
                    draw.text("最常用", right - 76f, y + 137f, 22f, secondary)
                }
            }
            y += chatHeight + GAP
        }

        report.percentile?.let {
            draw.text("专注时长超过站点历史快照中的 $it% 学习者", MARGIN, y + 36f, 28f, accent, strong = true)
            y += 44f
        }
        val site = report.site
        draw.text("全站 ${number(site.learners.toLong())} 位学习者 · ${number(site.totalHours.toLong())} 小时",
            MARGIN, y + 36f, 28f, ink)
        draw.text("数据截至 ${site.date}", MARGIN, y + 73f, 24f, secondary)
        val siteDays = ChronoUnit.DAYS.between(studySiteOpeningDay, report.end).coerceAtLeast(0)
        draw.text("study.mikumod.com · 第 $siteDays 天", MARGIN, y + 111f, 24f, secondary)
        return bitmap
    }

    private fun number(value: Long): String = String.format(Locale.CHINA, "%,d", value)

    private class Poster(private val canvas: Canvas) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

        fun text(value: String, x: Float, y: Float, size: Float, color: Int, strong: Boolean = false,
            maxWidth: Float = (WIDTH - MARGIN - x)) {
            textPaint.color = color
            textPaint.textSize = size
            textPaint.typeface = if (strong) bold else regular
            val fitted = TextUtils.ellipsize(value, textPaint, maxWidth, TextUtils.TruncateAt.END)
            canvas.drawText(fitted, 0, fitted.length, x, y, textPaint)
        }

        fun rounded(area: RectF, radius: Float, color: Int) {
            paint.color = color
            canvas.drawRoundRect(area, radius, radius, paint)
        }

        fun card(top: Float, height: Float) {
            rounded(RectF(MARGIN, top, WIDTH - MARGIN, top + height), 32f, surface)
        }

        fun cover(image: Bitmap, area: RectF) {
            val cropHeight = (image.width * area.height() / area.width()).roundToInt().coerceAtMost(image.height)
            val top = (image.height - cropHeight) / 2
            canvas.drawBitmap(image, Rect(0, top, image.width, top + cropHeight), area, paint)
        }

        fun icon(image: Bitmap, area: RectF) {
            val scale = minOf(area.width() / image.width, area.height() / image.height)
            val width = image.width * scale / 2f
            val height = image.height * scale / 2f
            paint.alpha = 255
            canvas.drawBitmap(image, null, RectF(area.centerX() - width, area.centerY() - height,
                area.centerX() + width, area.centerY() + height), paint)
        }

        fun shade(area: RectF) {
            paint.shader = LinearGradient(0f, area.top, 0f, area.bottom,
                intArrayOf(0x80223331.toInt(), 0x50132f2b, 0xf0002826.toInt()), floatArrayOf(0f, .33f, 1f),
                Shader.TileMode.CLAMP)
            canvas.drawRect(area, paint)
            paint.shader = null
        }

        fun heatmap(days: List<ReportDay>, top: Float) {
            val left = MARGIN + 56f
            val right = WIDTH - MARGIN - 24f
            val lead = days.first().date.dayOfWeek.value - 1
            val columns = (days.size + lead + 6) / 7
            val step = (right - left) / columns
            val cell = step - 3f
            mapOf(0 to "一", 2 to "三", 4 to "五").forEach { (row, label) ->
                text(label, MARGIN + 24f, top + row * step + 13f, 17f, secondary)
            }
            var previousLabel = -4
            days.forEachIndexed { i, day ->
                val slot = lead + i
                val column = slot / 7
                val x = left + column * step
                val y = top + (slot % 7) * step
                if ((i == 0 || day.date.dayOfMonth == 1) && column - previousLabel >= 3) {
                    text("${day.date.monthValue}月", x, top - 12f, 17f, secondary)
                    previousLabel = column
                }
                rounded(RectF(x, y, x + cell, y + cell), 3f, heat[reportHeatLevel(day.millis)])
            }
            val legend = top + 7 * step + 12f
            val legendLeft = right - 150f
            text("少", legendLeft - 24f, legend + 17f, 18f, secondary)
            heat.forEachIndexed { i, color ->
                val x = legendLeft + 23f * i
                rounded(RectF(x, legend, x + 17f, legend + 17f), 4f, color)
            }
            text("多", legendLeft + 116f, legend + 17f, 18f, secondary)
        }
    }
}
