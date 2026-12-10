package com.xingheyuzhuan.shiguangschedule.ui.campus

import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.vectorResource
import shiguangschedule.shared.generated.resources.Res
import shiguangschedule.shared.generated.resources.filter_list_24px
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.Destination
import com.xingheyuzhuan.shiguangschedule.ui.components.AdaptiveNavigationScaffold
import kotlinx.coroutines.flow.MutableStateFlow

data class CampusNotice(val id: String, val title: String, val source: String, val date: String, val url: String)
data class CampusNoticeSource(val name:String,val status:String,val count:Int,val error:String)
val priorityNoticeSources = listOf("省身学院、创新创业学院", "医学院", "教务处")
data class CampusGrade(val id: String, val name: String, val term: String, val score: String, val credit: String, val gpa: String)
data class CampusExam(val name:String,val time:String,val location:String,val seat:String,val mode:String)
data class CampusStats(val gpa: String="—",val credits: String="—",val average: String="—",val courses: String="—")
data class CampusState(
    val schoolName: String = "嘉兴大学", val noticeAuthSupported: Boolean = true, val accessHint: String = "",
    val prioritySources: List<String> = priorityNoticeSources,
    val configuredSources: List<String> = emptyList(),
    val exams: List<CampusExam> = emptyList(),val examTerm:String = "",val examSaved:String = "尚未同步",val examError:String = "",
    val notices: List<CampusNotice> = emptyList(), val grades: List<CampusGrade> = emptyList(),
    val noticeSources: List<CampusNoticeSource> = emptyList(),
    val gpa: String = "—", val credits: String = "—", val average: String = "—", val totalCourses: String = "—", val termStats: Map<String,CampusStats> = emptyMap(),
    val syncing: Boolean = false, val noticeSaved: String = "尚未同步", val gradeSaved: String = "尚未同步",
    val noticeError: String = "", val gradeError: String = "", val scheduleStatus: String = "",
    val accountSaved: Boolean = false, val academicAccountSaved: Boolean = false, val phoneDirect: Boolean = true, val connected: Boolean = false, val schedulePending: Boolean = false
)

/** No credentials or platform contexts are stored in shared UI state. */
object CampusHub {
    val state = MutableStateFlow(CampusState())
    var filterFor: (Boolean) -> String = { "" }
    var saveFilter: (Boolean, String) -> Unit = { _, _ -> }
    var refresh: () -> Unit = {}
    var openNotice: (CampusNotice) -> Unit = {}
    var account: () -> Unit = {}
    var academicAccount: () -> Unit = {}
    var connection: () -> Unit = {}
    var applySchedule: () -> Unit = {}
}

@Composable
fun CampusAccountCard() {
    val state by CampusHub.state.collectAsState()
    var details by rememberSaveable { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("教务同步", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = CampusHub.refresh, enabled = !state.syncing) {
                    Text(if (state.syncing) "同步中" else "立即同步")
                }
                TextButton(onClick = { details = !details }) { Text(if (details) "收起" else "设置") }
            }
            if (state.scheduleStatus.isNotBlank()) Text(state.scheduleStatus, style = MaterialTheme.typography.bodySmall)
            if (state.schedulePending) TextButton(onClick = CampusHub.applySchedule) { Text("查看并应用课表更新") }
            if (state.phoneDirect && !state.academicAccountSaved)
                TextButton(onClick = CampusHub.academicAccount) { Text("添加教务账号") }
            if (details) {
                Text(state.schoolName + if (state.phoneDirect) " · 手机直连" else " · 个人教务服务",
                    style = MaterialTheme.typography.bodyMedium)
                if (!state.phoneDirect || state.academicAccountSaved)
                    TextButton(onClick = CampusHub.academicAccount) { Text(if (state.academicAccountSaved) "教务账号 · 已保存" else "教务账号") }
                TextButton(onClick = CampusHub.account, enabled = !state.syncing) {
                    Text(if (!state.noticeAuthSupported) "校园网与 VPN 说明" else if (state.accountSaved) "通知认证 · 已保存" else "设置通知认证账号")
                }
                TextButton(onClick = CampusHub.connection, enabled = !state.syncing) { Text("同步方式") }
                if (state.accessHint.isNotBlank()) Text(state.accessHint, style = MaterialTheme.typography.bodySmall)
                Text("前台每分钟检查。后台最短间隔 15 分钟，锁屏或省电时可能延后。离线可看上次内容。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GradeSummary(stats: CampusStats) {
    val fields = listOf("平均绩点" to stats.gpa, "学分" to stats.credits,
        "平均成绩" to stats.average, "门数" to stats.courses)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(14.dp)) {
            val columns = if (maxWidth.value / androidx.compose.ui.platform.LocalDensity.current.fontScale < 300) 2 else 4
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                fields.chunked(columns).forEach { line ->
                    Row(Modifier.fillMaxWidth()) {
                        line.forEach { (label, value) ->
                            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                                Text(label, style = MaterialTheme.typography.labelMedium)
                                Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun foldCampusText(value: String): String {
    if (value.none { it.code in 0xFF01..0xFF5E }) return value
    return buildString(value.length) {
        value.forEach { append(if (it.code in 0xFF01..0xFF5E) (it.code - 0xFEE0).toChar() else it) }
    }
}

class CampusQuery(query: String) {
    private val words = foldCampusText(query).trim().split(Regex("[\\s　]+")).filter(String::isNotEmpty)
    // Folding full-width ASCII preserves UTF-16 offsets, including surrounding emoji.
    fun ranges(text: String): List<IntRange> = buildList {
        val normalized = foldCampusText(text)
        for (word in words) {
            var i = normalized.indexOf(word, ignoreCase = true)
            while (i >= 0) {
                add(i until i + word.length)
                i = normalized.indexOf(word, i + word.length, ignoreCase = true)
            }
        }
    }
    fun matches(vararg fields: String) = words.all { word -> fields.any { foldCampusText(it).contains(word, ignoreCase = true) } }
}

@Composable
fun markedTitle(text: String, query: String): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    val mark = SpanStyle(color = colors.onSecondaryContainer, background = colors.secondaryContainer,
        fontWeight = FontWeight.Bold)
    return remember(text, query, mark) {
        buildAnnotatedString {
            append(text)
            if (query.isNotBlank()) CampusQuery(query).ranges(text).forEach { addStyle(mark, it.first, it.last + 1) }
        }
    }
}

@Composable
private fun SourceChip(name: String, selected: Boolean, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = if (name == priorityNoticeSources.first()) "省身学院" else name.ifBlank { "全部" }
    Box(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
        .selectable(selected, role = Role.RadioButton, onClick = click)
        .semantics { if (label != name && name.isNotBlank()) contentDescription = name },
        contentAlignment = Alignment.Center) {
        Surface(shape = MaterialTheme.shapes.small,
            border = if (selected) null else BorderStroke(1.dp, colors.outlineVariant),
            color = if (selected) colors.secondaryContainer else colors.surface,
            contentColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant) {
            Text(label, Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge, fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusScreen(grades: Boolean, onNavigate: (Destination) -> Unit) {
    val state by CampusHub.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(grades) { mutableStateOf(CampusHub.filterFor(grades)) }
    var selectedGrade by remember { mutableStateOf<CampusGrade?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var issues by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    ReturnToTop(list)
    val scope = rememberCoroutineScope()
    val all = if (grades) "全部学期" else "全部来源"
    val stats = if (filter.isEmpty()) CampusStats(state.gpa, state.credits, state.average, state.totalCourses)
        else state.termStats[filter] ?: CampusStats()
    val options = remember(grades, state.grades, state.prioritySources, state.configuredSources, state.noticeSources, state.notices) {
        if (grades) state.grades.map { it.term }.distinct()
        else noticeSourceOptions(state)
    }
    val strip = rememberLazyListState()
    val choices = options
    var reveal by remember { mutableStateOf(false) }
    LaunchedEffect(filter, choices, reveal) {
        if (!grades) {
            val index = choices.indexOf(filter).coerceAtLeast(0)
            if (reveal || strip.layoutInfo.visibleItemsInfo.none { it.index == index }) strip.scrollToItem(index)
            reveal = false
        }
    }
    val ordered = remember(state.notices) { if (grades) emptyList() else chronologicalNotices(state.notices) }
    val search = remember(query) { CampusQuery(query) }
    val notices = remember(ordered, filter, query) {
        ordered.filter { (filter.isBlank() || it.source == filter) && search.matches(it.title, it.source, it.date) }
    }
    val marks = remember(state.grades, filter, query) {
        if (!grades) emptyList() else state.grades.filter {
            (filter.isBlank() || it.term == filter) && search.matches(it.name, it.term)
        }
    }
    val sections = remember(notices) { noticeSections(notices) }
    val pickerFocus = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    fun restorePickerFocus() {
        if (input.inputMode == InputMode.Keyboard) runCatching { pickerFocus.requestFocus() }
    }
    val problem = if (grades) state.gradeError else state.noticeError
    val unavailable = remember(state.noticeSources, filter) {
        state.noticeSources.filter { it.status != "ok" && (filter.isBlank() || it.name == filter) }
    }
    fun select(value: String) {
        filter = value
        CampusHub.saveFilter(grades, value)
        expanded = false
        issues = false
        focus.clearFocus()
        list.requestScrollToItem(0)
    }
    AdaptiveNavigationScaffold(if (grades) Destination.CampusGrades else Destination.CampusNotices, onNavigate) { nav ->
        Scaffold(topBar = {
            Column {
                CenterAlignedTopAppBar(expandedHeight = 48.dp, title = {
                    Text(if (grades) "成绩" else "通知", style = MaterialTheme.typography.titleMedium)
                }, actions = {
                    TextButton(onClick = CampusHub.refresh, enabled = !state.syncing) {
                        Text(if (state.syncing) "同步中" else "同步")
                    }
                })
                DelayedProgress(state.syncing)
            }
        }, floatingActionButton = {
            val far by remember { derivedStateOf { list.firstVisibleItemIndex > 5 } }
            if (far) SmallFloatingActionButton(onClick = { scope.launch { if (list.firstVisibleItemIndex > 10) list.scrollToItem(3); list.animateScrollToItem(0) } },
                modifier = Modifier.padding(bottom = nav.calculateBottomPadding()).size(48.dp)
                    .semantics { contentDescription = "回到顶部" }) { Text("↑", style = MaterialTheme.typography.titleLarge) }
        }) { pad ->
            CampusRefresh(state.syncing, Modifier.fillMaxSize().padding(top = pad.calculateTopPadding(), bottom = nav.calculateBottomPadding())) {
            LazyColumn(Modifier.fillMaxSize().imePadding(),
                state = list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                item("controls") {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            TextButton(onClick = { focus.clearFocus(); expanded = true },
                                modifier = Modifier.focusRequester(pickerFocus).semantics {
                                    contentDescription = if (grades) "选择学期" else "选择通知来源"
                                }) {
                                Text(if (grades) filter.ifBlank { all } + "  ▾" else filter.ifBlank { "全部来源 · " + options.size }, maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                        Text(if (grades) state.gradeSaved else state.noticeSaved, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!grades) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SourceChip("", filter.isEmpty()) { reveal = true; select("") }
                            Spacer(Modifier.width(4.dp))
                            LazyRow(state = strip, flingBehavior = rememberSnapFlingBehavior(strip, SnapPosition.Start), horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f).semantics { contentDescription = "左右滑动切换通知来源" }) {
                                items(choices, key = { "source/" + it }) { option ->
                                    SourceChip(option, filter == option) { select(option) }
                                }
                            }
                            TextButton(onClick = { focus.clearFocus(); expanded = true },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                modifier = Modifier.semantics { contentDescription = "展开全部通知来源，共" + options.size + "个" }) {
                                Icon(vectorResource(Res.drawable.filter_list_24px), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("展开")
                            }
                        }
                    }
                }
                if (grades) item("summary") { GradeSummary(stats) }
                item("search") {
                    CampusSearch(query, { query = it }, if (grades) "搜索课程或学期" else "搜索标题、学院或日期")

                }
                if (problem.isNotBlank()) item("problem") {
                    Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (query.isNotBlank() || (!grades && unavailable.isNotEmpty())) item("count") {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(if (grades) "显示 ${marks.size} 门" else "${notices.size} 条",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        if (!grades && unavailable.isNotEmpty()) TextButton(onClick = { issues = !issues }) {
                            Text(if (issues) "收起" else "${unavailable.size} 个来源待更新")
                        }
                    }
                    if (!grades && issues) unavailable.forEach {
                        Text(it.name + "  " + it.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if ((if (grades) marks.isEmpty() else notices.isEmpty())) item("empty") {
                    Column(Modifier.padding(12.dp)) {
                        val filtered = query.isNotBlank() || filter.isNotBlank()
                        Text(when {
                            !grades && query.isBlank() && filter.isNotBlank() && unavailable.isEmpty() && problem.isBlank() -> "该来源暂无已同步通知"
                            filtered -> "当前筛选没有匹配结果"
                            state.syncing -> "正在读取学校数据…"
                            grades -> "暂无成绩"
                            else -> "暂无通知"
                        })
                        if (filtered) TextButton(onClick = { query = ""; select("") }) { Text(if (query.isBlank()) "查看全部" else "清除搜索并查看全部") }
                        else if (!state.syncing) TextButton(onClick = CampusHub.refresh) { Text("重新同步") }
                    }
                }
                if (grades) items(marks, key = { "grade/" + it.id }, contentType = { "grade" }) { row ->
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, onClick = { focus.clearFocus(); selectedGrade = row }, modifier = Modifier.fillMaxWidth().animateItem()) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(markedTitle(row.name, query), style = MaterialTheme.typography.titleSmall)
                                Text((if (filter.isBlank()) row.term + " · " else "") + "${row.credit} 学分", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(row.score, Modifier.widthIn(max = 108.dp), style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                } else sections.forEach { section ->
                    stickyHeader("date/" + section.rows.first().id, contentType = "date") {
                        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
                        Text(section.day, Modifier.padding(start = 4.dp, top = 9.dp, bottom = 2.dp).semantics { heading() },
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    items(section.rows, key = { "notice/" + it.id }, contentType = { "notice" }) { row ->
                        Surface(onClick = { focus.clearFocus(); CampusHub.openNotice(row) },
                            color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().animateItem().semantics { stateDescription = section.day }) {
                            Row(Modifier.padding(start = 14.dp, end = 9.dp, top = 11.dp, bottom = 11.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(markedTitle(if (row.source == "教务处" && row.title == "[通知公告]") "教务处通知 · 查看原文" else row.title, query),
                                        style = MaterialTheme.typography.titleSmall)
                                    Text(listOf(row.source, noticeTime(row.date)).filter { it.isNotBlank() }.joinToString("  ·  "),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                CampusChevron()
                            }
                        }
                    }
                }
            }
            }
        }
    }
    if (expanded) CampusPicker(if (grades) "学期" else "通知来源", all, options, filter,
        close = { expanded = false; restorePickerFocus() },
        choose = { reveal = true; select(it); restorePickerFocus() })
    selectedGrade?.let { row ->
        AlertDialog(onDismissRequest = { selectedGrade = null }, title = { Text(row.name) },
            text = { SelectionContainer { Text("${row.term}\n成绩  ${row.score}\n学分  ${row.credit}\n绩点  ${row.gpa}") } },
            confirmButton = { TextButton(onClick = { selectedGrade = null }) { Text("知道了") } })
    }
}
