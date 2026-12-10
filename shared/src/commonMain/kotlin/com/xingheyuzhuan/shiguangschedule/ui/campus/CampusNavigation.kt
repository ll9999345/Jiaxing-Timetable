package com.xingheyuzhuan.shiguangschedule.ui.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.Destination
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.vectorResource
import shiguangschedule.shared.generated.resources.Res
import shiguangschedule.shared.generated.resources.search_24px

// Each visible navigation entry owns its callback. No activity or view survives disposal.
internal class PageActions {
    var again: (() -> Unit)? = null
    var search by mutableStateOf(false)
}
internal val LocalPageActions = staticCompositionLocalOf<PageActions?> { null }

@Composable
fun OnTabAgain(action: () -> Unit) {
    val owner = LocalPageActions.current ?: return
    val latest by rememberUpdatedState(action)
    DisposableEffect(owner) {
        val handler = { latest() }
        owner.again = handler
        onDispose { if (owner.again === handler) owner.again = null }
    }
}

@Composable
fun ReturnToTop(list: LazyListState) {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    OnTabAgain {
        focus.clearFocus()
        scope.launch {
            if (list.firstVisibleItemIndex > 10) list.scrollToItem(3)
            list.animateScrollToItem(0)
        }
    }
    // A deliberate drag dismisses the keyboard. Programmatic scrolling when typing
    // must never steal the search field's focus.
    LaunchedEffect(list, focus) {
        list.interactionSource.interactions.collect { event ->
            if (event is androidx.compose.foundation.interaction.DragInteraction.Start) focus.clearFocus()
        }
    }
}

@Composable
fun FindButton() {
    val owner = LocalPageActions.current ?: return
    IconButton(onClick = { owner.search = true }) {
        Icon(vectorResource(Res.drawable.search_24px), "搜索功能、通知、考试和成绩")
    }
}

@Composable
fun CampusNavigation(navigate: (Destination) -> Unit, content: @Composable () -> Unit) {
    val actions = remember { PageActions() }
    CompositionLocalProvider(LocalPageActions provides actions) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && (it.isCtrlPressed || it.isMetaPressed) && it.key == Key.K) {
                actions.search = true
                true
            } else false
        }) { content() }
        if (actions.search) FindSheet(navigate) { actions.search = false }
    }
}

private data class Shortcut(val name: String, val terms: String, val destination: Destination)
private val shortcuts = listOf(
    Shortcut("课表", "周课表 本周 今天", Destination.CourseSchedule),
    Shortcut("通知", "公告 学院 消息", Destination.CampusNotices),
    Shortcut("考试", "考场 座位 时间", Destination.CampusExams),
    Shortcut("成绩", "分数 学分 绩点 GPA", Destination.CampusGrades),
    Shortcut("二课", "第二课堂 活动 报名 监视 未读", Destination.Erke),
    Shortcut("抢课", "选课 找课 教学班 监视", Destination.CourseGrab),
    Shortcut("我的", "校园服务 校园卡 充值 付款码 洗澡 热水 淋浴 趣智校园 正蓝 账号 同步 设置", Destination.Settings),
    Shortcut("导入课表", "教务 导入 学校", Destination.SchoolSelectionListScreen),
    Shortcut("管理课表", "切换 学期", Destination.ManageCourseTables),
    Shortcut("管理课程", "编辑 科目", Destination.CourseManagementList),
    Shortcut("作息时间", "节次 上课 下课", Destination.TimeSlotSettings),
    Shortcut("课表外观", "字体 颜色 样式 背景", Destination.StyleSettings),
    Shortcut("课程提醒", "通知 上课 提醒", Destination.NotificationSettings),
    Shortcut("导出与分享", "备份 课表", Destination.CourseTableConversion)
)

data class FindResult(val key: String, val title: String, val note: String = "",
    val destination: Destination? = null, val notice: CampusNotice? = null, val detail: String = "")

private fun FindResult.section() = when {
    destination != null -> "功能"
    notice != null -> "通知"
    key.startsWith("exam/") -> "考试"
    else -> "成绩"
}

fun campusResults(query: String, data: CampusState, today: String = ""): List<FindResult> = buildList {
    val words = CampusQuery(query)
    shortcuts.filter { words.matches(it.name, it.terms) }.forEach {
        add(FindResult("go/" + it.name, it.name, destination = it.destination))
    }
    if (query.isBlank()) return@buildList
    val (upcoming, past) = examGroups(data.exams, today)
    (upcoming + past).filter { words.matches("考试 考场 座位", it.name, it.time, it.location, it.seat) }
        .forEachIndexed { index, e ->
            val seat = if (e.seat.isBlank()) "座位待公布" else "座位 " + e.seat
            val time = compactExamTime(e.time)
            add(FindResult("exam/" + index, e.name, (if (e in past) "往期考试 · " else "考试 · ") + time,
                detail = listOf(time, e.location.ifBlank { "考场待公布" }, seat, e.mode).filter(String::isNotBlank).joinToString("\n")))
        }
    data.grades.filter { words.matches("成绩", it.name, it.term) }.forEach {
        add(FindResult("grade/" + it.id, it.name, "成绩 · " + it.term,
            detail = it.term + "\n成绩  " + it.score + "\n学分  " + it.credit + "\n绩点  " + it.gpa))
    }
    chronologicalNotices(data.notices.filter { words.matches("通知", it.title, it.source, it.date) }).forEach {
        add(FindResult("notice/" + it.id, it.title, it.source + " · " + it.date, notice = it))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FindSheet(navigate: (Destination) -> Unit, close: () -> Unit) {
    val data by CampusHub.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf<FindResult?>(null) }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    // Keep typing responsive on large feeds. A superseded query never publishes
    // results and Enter cannot activate an item left over from another query.
    val inputs = remember(query, data.exams, data.grades, data.notices) { Any() }
    var results by remember { mutableStateOf<Pair<Any, List<FindResult>>?>(null) }
    val all = if (query.isBlank()) remember { campusResults("", CampusState()) }
        else results?.takeIf { it.first === inputs }?.second.orEmpty()
    LaunchedEffect(inputs) {
        if (query.isNotBlank()) {
            val snapshot = data
            val term = query
            val rows = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                campusResults(term, snapshot, Clock.System.now().toLocalDateTime(TimeZone.of("Asia/Shanghai")).date.toString())
            }
            results = inputs to rows
        }
    }
    val sections = remember(all) { all.groupingBy { it.section() }.eachCount() }
    var selected by remember(query) { mutableStateOf("") }
    val category = selected.takeIf { it in sections }.orEmpty()
    val matches = remember(all, category) { if (category.isEmpty()) all else all.filter { it.section() == category } }
    var cursor by remember(query, category) { mutableIntStateOf(-1) }
    fun choose(row: FindResult) {
        val dest = row.destination
        val notice = row.notice
        when {
            dest != null -> { close(); navigate(dest) }
            notice != null -> CampusHub.openNotice(notice)
            else -> selection = row
        }
    }
    LaunchedEffect(query, category) { list.scrollToItem(0) }
    LaunchedEffect(cursor) { if (cursor in matches.indices) list.animateScrollToItem(cursor) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp).onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false else when {
                event.key == Key.Escape -> { close(); true }
                matches.isEmpty() -> false
                event.key == Key.DirectionDown -> { cursor = (cursor + 1).coerceAtMost(matches.lastIndex); true }
                event.key == Key.DirectionUp -> { cursor = (cursor - 1).coerceAtLeast(0); true }
                event.key == Key.Enter && cursor in matches.indices -> { choose(matches[cursor]); true }
                else -> false
            }
        }) {
            Text("快速查找", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
            CampusSearch(query, { query = it }, "功能、通知、考试或成绩", Modifier.fillMaxWidth().focusRequester(focus)) {
                if (matches.size == 1) choose(matches.first())
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
            if (sections.size > 1) key(query) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(category.isEmpty(), { selected = "" }, label = { Text("全部") })
                    for ((name, count) in sections) FilterChip(category == name, { selected = name },
                        label = { Text(name + " " + count) })
                }
            }
            if (matches.isEmpty() && results?.first === inputs) Text("没有匹配项。试试课程简称、学院或日期。", Modifier.padding(vertical = 22.dp))
            LazyColumn(Modifier.heightIn(max = 490.dp), state = list, contentPadding = PaddingValues(vertical = 10.dp)) {
                items(matches, key = { it.key }) { result ->
                    val active = matches.getOrNull(cursor)?.key == result.key
                    Surface(shape = MaterialTheme.shapes.medium,
                        color = if (active) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent) {
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { choose(result) }
                            .heightIn(min = 48.dp).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(markedTitle(result.title, query), style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (result.note.isNotBlank()) Text(markedTitle(result.note, query), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            CampusChevron()
                        }
                    }
                }
            }
        }
    }
    selection?.let { result ->
        AlertDialog(onDismissRequest = { selection = null }, title = { Text(result.title) },
            text = { SelectionContainer { Text(result.detail) } },
            confirmButton = { TextButton(onClick = { selection = null }) { Text("返回搜索") } })
    }
}
