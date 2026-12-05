package io.github.chorusfruit233.studywithmiku

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth

@Composable fun RecordsScreen(logs: Map<String,DayLog>,todos: List<Todo>,onYearlyReport: (() -> Unit)? = null) {
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var dayKey by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val month = YearMonth.parse(monthKey)
    val selected = LocalDate.parse(dayKey)
    val monthLogs = logs.filterKeys { it.startsWith(monthKey) }.values
    val totalMs = monthLogs.sumOf { it.millis }
    val totalSessions = monthLogs.sumOf { it.sessions }
    val active = monthLogs.count { it.millis > 0 }
    val dayLog = logs[dayKey] ?: DayLog()
    fun selectMonth(target: YearMonth) {
        monthKey = target.toString()
        dayKey = target.atDay(selected.dayOfMonth.coerceAtMost(target.lengthOfMonth())).toString()
    }
    AdaptivePaneLayout(primary = {
        PageHeading("YOUR EFFORT COUNTS","努力过的日子，\n都有迹可循。","每一分钟，都是朝未来走的一小步。")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("${month.monthValue} 月专注","${totalMs / 60_000}","分钟",Icons.Rounded.AutoAwesome,Modifier.weight(1f))
            StatCard("${month.monthValue} 月番茄","$totalSessions","个",Icons.Rounded.LocalFlorist,Modifier.weight(1f),false)
        }
        if (onYearlyReport != null) {
            FilledTonalButton(onClick = onYearlyReport, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.BarChart, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("年度回顾")
            }
        }
        Surface(shape = RoundedCornerShape(32.dp),color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(18.dp),verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selectMonth(month.minusMonths(1)) }) { Icon(Icons.Rounded.ChevronLeft,"上个月") }
                    Text("${month.year} 年 ${month.monthValue} 月",Modifier.weight(1f),style = MaterialTheme.typography.titleMedium,textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconButton(onClick = { selectMonth(month.plusMonths(1)) }) { Icon(Icons.Rounded.ChevronRight,"下个月") }
                }
                TextButton(onClick = {
                    val today = LocalDate.now()
                    monthKey = YearMonth.from(today).toString()
                    dayKey = today.toString()
                },modifier = Modifier.align(Alignment.End)) { Text("回到今天") }
                Row(Modifier.fillMaxWidth()) { listOf("一","二","三","四","五","六","日").forEach {
                    Text(it,Modifier.weight(1f),textAlign = androidx.compose.ui.text.style.TextAlign.Center,style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
                val offset = month.atDay(1).dayOfWeek.value-1
                val cells = ((offset+month.lengthOfMonth()+6)/7)*7
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (0 until cells/7).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            (0..6).forEach { col ->
                                val number = row*7+col-offset+1
                                if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f).aspectRatio(1f))
                                else {
                                    val date = month.atDay(number)
                                    val millis = logs[date.toString()]?.millis ?: 0L
                                    val intensity = (millis / 7_200_000f).coerceIn(0f,1f)
                                    val chosen = date.toString() == dayKey
                                    val color = when {
                                        chosen -> MaterialTheme.colorScheme.primary
                                        millis > 0 -> androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.primaryContainer,MaterialTheme.colorScheme.primary,intensity)
                                        else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
                                    }
                                    Surface(onClick = { dayKey = date.toString() },modifier = Modifier.weight(1f).aspectRatio(1f),
                                        shape = RoundedCornerShape(12.dp),color = color,
                                        border = if (date == LocalDate.now() && !chosen) BorderStroke(1.5.dp,MaterialTheme.colorScheme.primary) else null) {
                                        Box(contentAlignment = Alignment.Center) { Text("$number",fontSize = 13.sp,fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                                            color = if (chosen || intensity > 0.6f) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) }
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${month.monthValue} 月学习 $active 天",Modifier.weight(1f),style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("少",style = MaterialTheme.typography.labelSmall)
                    (0..3).forEach { level -> Box(Modifier.size(10.dp).background(androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.primaryContainer,MaterialTheme.colorScheme.primary,level/3f),RoundedCornerShape(3.dp))) }
                    Text("多",style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    },secondary = {
        Text("${selected.year} 年 ${selected.monthValue} 月 ${selected.dayOfMonth} 日",Modifier.padding(top = 12.dp),style = MaterialTheme.typography.titleLarge)
        Surface(shape = RoundedCornerShape(24.dp),color = MaterialTheme.colorScheme.surfaceContainerLow) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(20.dp)) {
                val metrics = listOf("专注时间" to "${dayLog.millis/60_000} 分钟","完成番茄" to "${dayLog.sessions} 个",
                    "完成计划" to "${todos.count { it.date == dayKey && it.done }} 件")
                if (maxWidth >= 320.dp * LocalDensity.current.fontScale) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        metrics.forEach { (label,value) -> RecordMetric(label,value,Modifier.weight(1f)) }
                    }
                } else Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    metrics.forEachIndexed { index,(label,value) ->
                        if (index > 0) HorizontalDivider()
                        RecordMetric(label,value,Modifier.fillMaxWidth())
                    }
                }
            }
        }
        val plans = todos.filter { it.date == dayKey }
        if (plans.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            plans.forEach { Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(if (it.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,null,Modifier.size(20.dp),tint = MaterialTheme.colorScheme.primary)
                Text(it.text,style = MaterialTheme.typography.bodyMedium)
            } }
        }
        if (totalMs == 0L) Text("${month.year} 年 ${month.monthValue} 月还没有专注记录。",style = MaterialTheme.typography.bodyMedium,color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
    })
}

@Composable private fun RecordMetric(label: String,value: String,modifier: Modifier = Modifier) {
    Column(modifier,verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value,style = MaterialTheme.typography.titleLarge)
    }
}
