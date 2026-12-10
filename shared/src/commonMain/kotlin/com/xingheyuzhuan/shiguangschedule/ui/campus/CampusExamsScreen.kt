package com.xingheyuzhuan.shiguangschedule.ui.campus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xingheyuzhuan.shiguangschedule.Destination
import com.xingheyuzhuan.shiguangschedule.ui.components.AdaptiveNavigationScaffold
import kotlinx.datetime.*
import kotlin.time.Clock
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay

private val schoolClock = Regex("""第(\d+)周[,，]\s*周([1-7])[,，]\s*[(（](\d{4}-\d{2}-\d{2})[)）][,，]\s*(\d{1,2}:\d{2}\s*[-~至]\s*\d{1,2}:\d{2})""")
private val isoDay=Regex("""\d{4}-\d{2}-\d{2}""")

fun compactExamTime(raw:String):String {
    val m=schoolClock.matchEntire(raw.trim()) ?: return raw.ifBlank { "时间待公布" }
    val (week,day,date,hours)=m.destructured
    return "$date  $hours  ·  第${week}周 周${"一二三四五六日"[day.toInt()-1]}"
}

// Show upcoming dates first. Keep unannounced exams visible and retain past ones below.
fun examGroups(rows:List<CampusExam>,today:String):Pair<List<CampusExam>,List<CampusExam>> {
    fun date(r:CampusExam)=isoDay.find(r.time)?.value?:"9999-12-31"
    fun time(r:CampusExam)=Regex("""\d{1,2}:\d{2}""").find(r.time)?.value?.padStart(5,'0')?:"99:99"
    val sorted=rows.sortedWith(compareBy(::date,::time))
    val (past,next)=sorted.partition { date(it)<today }
    return next to past.asReversed()
}

private val endClock = Regex("""[-~至–—]\s*([01]?\d|2[0-3]):([0-5]\d)""")

fun endedToday(time: String, minute: Int): Boolean {
    val end = endClock.find(time)?.groupValues ?: return false
    return end[1].toInt() * 60 + end[2].toInt() <= minute
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusExamsScreen(onNavigate:(Destination)->Unit) {
    val state by CampusHub.state.collectAsState()
    val zone = remember { TimeZone.of("Asia/Shanghai") }
    val now by produceState(Clock.System.now().toLocalDateTime(zone)) {
        while (true) {
            value = Clock.System.now().toLocalDateTime(zone)
            delay((60L - value.second) * 1000)
        }
    }
    val today = now.date.toString()
    val minute = now.hour * 60 + now.minute
    val (next, past) = remember(state.exams, today, minute) {
        val (upcoming, previous) = examGroups(state.exams, today)
        val (finished, remaining) = upcoming.partition { isoDay.find(it.time)?.value == today && endedToday(it.time, minute) }
        remaining to (finished.asReversed() + previous)
    }
    val upcomingRows = remember(next) { examKeys(next) }
    val previousRows = remember(past) { examKeys(past) }
    var showPast by rememberSaveable { mutableStateOf(false) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    ReturnToTop(list)
    AdaptiveNavigationScaffold(Destination.CampusExams,onNavigate) { nav ->
        Scaffold(topBar={Column { CenterAlignedTopAppBar(expandedHeight=48.dp,title={Text("考试",style=MaterialTheme.typography.titleMedium)},actions={
            TextButton(onClick=CampusHub.refresh,enabled=!state.syncing){Text(if(state.syncing)"同步中" else "同步",fontSize=13.sp)}
        }); DelayedProgress(state.syncing) } }) { pad ->
            CampusRefresh(state.syncing, Modifier.fillMaxSize().padding(top=pad.calculateTopPadding(),bottom=nav.calculateBottomPadding())) {
            LazyColumn(Modifier.fillMaxSize(), state = list,
                contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=2.dp),verticalAlignment=Alignment.CenterVertically){
                        Text(state.examTerm.ifEmpty{"本学期"}+" · 待考 ${next.size} 场",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                        Text(state.examSaved,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if(state.examError.isNotEmpty())item {
                    Surface(color=MaterialTheme.colorScheme.errorContainer,shape=MaterialTheme.shapes.small){
                        Text((if(state.exams.isNotEmpty()) "已保留上次安排。" else "")+state.examError,Modifier.padding(10.dp),style=MaterialTheme.typography.bodySmall)
                    }
                }
                if(state.exams.isEmpty() && state.examError.isEmpty())item {
                    Text(if(state.examSaved=="尚未同步")"考试信息尚未同步" else "学校暂未发布本学期考试安排",
                        Modifier.padding(10.dp),style=MaterialTheme.typography.bodyMedium)
                }
                items(upcomingRows, key = { it.first }, contentType = { "exam" }) { (_, exam) ->
                    val day = isoDay.find(exam.time)?.value
                    val label = when (day) {
                        today -> "今天"
                        now.date.plus(1, DateTimeUnit.DAY).toString() -> "明天"
                        else -> ""
                    }
                    ExamRow(exam, false, label)
                }
                if (past.isNotEmpty()) item {
                    TextButton(onClick = { showPast = !showPast }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (showPast) "收起往期考试" else "查看往期考试 · ${past.size} 场")
                    }
                }
                if (showPast) items(previousRows, key = { it.first }, contentType = { "exam" }) { ExamRow(it.second, true) }
            }
            }
        }
    }
}

// A school may publish the same subject more than once or update a seat later.
private fun examKeys(rows: List<CampusExam>): List<Pair<String, CampusExam>> {
    val seen = mutableMapOf<String, Int>()
    return rows.map { row ->
        val base = row.name.length.toString() + "/" + row.name + "/" + row.time
        val occurrence = seen[base] ?: 0
        seen[base] = occurrence + 1
        (base + "/" + occurrence) to row
    }
}

@Composable private fun ExamRow(exam: CampusExam, past: Boolean, label: String = "") {
    val colors = MaterialTheme.colorScheme
    val accent = if (past) colors.onSurfaceVariant else colors.primary
    val day = remember(exam.time) {
        isoDay.find(exam.time)?.value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }
    val time = remember(exam.time) { compactExamTime(exam.time) }
    val seat = exam.seat.takeIf { it.isNotBlank() }?.let { "座位 " + it } ?: "座位待公布"
    var detail by rememberSaveable { mutableStateOf(false) }
    Surface(onClick = { detail = true }, modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow) {
        BoxWithConstraints(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            val narrow = maxWidth.value / LocalDensity.current.fontScale < 270
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (day != null && !narrow) {
                    Surface(shape = MaterialTheme.shapes.small,
                        color = when { past -> colors.surfaceContainerHigh; label.isNotEmpty() -> colors.primaryContainer
                            else -> colors.secondaryContainer },
                        modifier = Modifier.clearAndSetSemantics { contentDescription = day.toString() }) {
                        Column(Modifier.widthIn(min = 48.dp).padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(day.month.number.toString() + " 月", style = MaterialTheme.typography.labelMedium)
                            Text(day.day.toString(), style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(exam.name.ifBlank { "科目待公布" }, Modifier.weight(1f), fontSize = 15.sp,
                            lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                        if (!narrow && seat.length <= 10) Text(seat, style = MaterialTheme.typography.labelLarge, color = accent)
                    }
                    val clock = if (!narrow && day != null && time.startsWith(day.toString() + " "))
                        time.removePrefix(day.toString()).trim() else time
                    Text(listOf(label, clock).filter(String::isNotBlank).joinToString("  ·  "),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = if (label.isNotEmpty()) accent else colors.onSurface, fontSize = 13.sp, lineHeight = 18.sp)
                    Text(listOf(exam.location.ifBlank { "考场待公布" }, exam.mode).filter(String::isNotBlank).joinToString("  ·  "),
                        fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurfaceVariant)
                    if (narrow || seat.length > 10) Text(seat, style = MaterialTheme.typography.labelLarge, color = accent)
                }
            }
        }
    }
    if (detail) AlertDialog(onDismissRequest = { detail = false }, title = { Text(exam.name.ifBlank { "考试安排" }) },
        text = { SelectionContainer { Text(listOf(time, exam.location.ifBlank { "考场待公布" }, seat, exam.mode)
            .filter(String::isNotBlank).joinToString("\n\n")) } },
        confirmButton = { TextButton(onClick = { detail = false }) { Text("关闭") } })
}
