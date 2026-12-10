package cn.local.zfjw.schedule

import androidx.core.net.toUri

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import com.xingheyuzhuan.shiguangschedule.ui.campus.CampusSearch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun stamp(ms: Long): String = Instant.ofEpochMilli(ms)
    .atZone(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))

internal class Catalog(private val host: ComponentActivity, private val scope: CoroutineScope) {
    var user by mutableStateOf(owner(host))
    var school by mutableStateOf<CoursePortal?>(null)
    var courses by mutableStateOf(emptyList<Group>())
    var expanded by mutableStateOf(emptyList<Offer>())
    var more by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var updated by mutableLongStateOf(0L)
    private var page = 0
    var query by mutableStateOf("")
        private set
    private var ownerGeneration = 0L
    private var job: Job? = null
    private var queued: Pair<String, String>? = null

    private fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        val generation = ownerGeneration
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == ownerGeneration && queued == null) error = readable(e)
            } finally {
                if (generation == ownerGeneration && currentCoroutineContext().isActive) {
                    busy = false
                    val pending = queued
                    queued = null
                    if (pending != null) refresh(pending.first, pending.second)
                }
            }
        }
    }

    fun refresh(term: String, control: String = "") {
        val current = owner(host)
        if (user != current) {
            ownerGeneration++
            queued = null
            query = ""
            error = ""
            more = false
            job?.cancel()
            busy = false
            school = null
            courses = emptyList()
            expanded = emptyList()
            updated = 0
            user = current
        }
        if (current.isEmpty()) return
        if (busy) {
            queued = term to control
            return
        }
        run {
            val fresh = withContext(Dispatchers.IO) { portal(host, current, control) }
            if (owner(host) != current || queued != null) return@run
            val search = term.trim()
            val first = if (fresh.round.key.isNotEmpty()) {
                withContext(Dispatchers.IO) { fresh.search(search) }
            } else Page(emptyList(), false)
            if (owner(host) != current || queued != null) return@run
            // Replace the related fields together. Failed refreshes leave the previous list readable.
            school = fresh
            updated = System.currentTimeMillis()
            expanded = emptyList()
            courses = first.rows
            more = first.more
            query = search
            page = 0
        }
    }

    private suspend fun loadPage(source: CoursePortal, index: Int) {
        val result = withContext(Dispatchers.IO) { source.search(query, index) }
        if (queued != null || source !== school || owner(host) != user) return
        courses = (courses + result.rows).distinctBy { it.key }
        page = index
        more = result.more && result.rows.isNotEmpty()
    }

    fun next() = run { school?.let { loadPage(it, page + 1) } }
    fun toggle(group: Group) {
        if (expanded.firstOrNull()?.course == group) {
            expanded = emptyList()
            return
        }
        run {
            val source = school ?: return@run
            val rows = withContext(Dispatchers.IO) { source.expand(group) }
            if (queued == null && source === school && owner(host) == user) expanded = rows
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp), content = content)
    }
}

@Composable
private fun Detail(value: String, highlight: Boolean = false) {
    if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.bodySmall,
        color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RoundPanel(round: Round, updated: Long, notice: () -> Unit) {
    var dates by remember(round.key) { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(listOf(round.term, round.name).filter { it.isNotEmpty() }.joinToString("  "),
                Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (round.currentPlan) TextButton(onClick = { dates = !dates }) {
                Text(if (dates) "收起" else "轮次时间")
            }
        }
        if (round.open) {
            Detail(if (round.capped) "限额选课 · 主班和配套班均有余量时可提交" else "不限额预选 · 超额课程由学校筛选", true)
        } else Detail(round.reason, true)
        Detail(listOfNotNull(round.credits.takeIf { it.isNotBlank() }?.let { "已选 $it 学分" },
            round.max.takeIf { it.toDoubleOrNull()?.let { n -> n > 0 } == true }?.let { "学期上限 $it" },
            round.categoryMax.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0 }?.let { "本类上限 $it" }).joinToString("  ·  "))
        Detail("最近核对 " + stamp(updated))
        if (dates) {
            Detail("2026 年 12 月 · 北京时间")
            Detail("首轮预选   8 日 09:30 至 14 日 23:00\n限额补退   15 日 15:00 至 21 日 23:00\n只补选       23 日 09:30 至 31 日 23:00")
            TextButton(onClick = notice) { Text("查看教务处原文") }
        }
    }
}

@Composable
private fun SectionInfo(s: Section, capped: Boolean) {
    Text(listOf(s.groupName, s.number).filter { it.isNotBlank() }.joinToString("  "),
        style = MaterialTheme.typography.titleSmall)
    Detail(s.info())
    Detail(listOf(s.school, s.kind, s.note).filter { it.isNotBlank() }.joinToString("  ·  "))
    Detail(s.occupancy(capped), true)
}

@Composable
private fun ClassPanel(source: CoursePortal, offer: Offer, targets: List<Target>, enabled: Boolean,
    watch: (Choice) -> Unit, submit: (Choice) -> Unit, show: () -> Unit) {
    var picks by remember(offer) {
        mutableStateOf(offer.groups.mapValues { it.value.singleOrNull()?.section?.id })
    }
    val choice = remember(offer, picks) { runCatching { offer.pick(picks.values.filterNotNull()).first }.getOrNull() }
    Panel {
        SectionInfo(offer.main.section, source.round.capped)
        offer.groups.forEach { (group, options) ->
            HorizontalDivider()
            Detail(if (options.size == 1) "随主班一起选" else "请选择配套班")
            options.forEach { option ->
                val s = option.section
                val select = { picks = picks + (group to s.id) }
                Row(if (options.size > 1) Modifier.fillMaxWidth().clickable { select() } else Modifier.fillMaxWidth()) {
                    if (options.size > 1) RadioButton(picks[group] == s.id, onClick = { select() })
                    Column(Modifier.weight(1f)) { SectionInfo(s, source.round.capped) }
                }
            }
        }
        if (choice == null) {
            Detail(if (picks.containsValue(null)) "请选齐配套班" else "班次资料不完整，请刷新")
        } else {
            val selected = source.verdict(choice)
            val restriction = source.restriction(choice)
            val task = targets.firstOrNull { it.id == choice.key && it.active }
            Detail(selected ?: restriction.orEmpty(), true)
            if (task != null) {
                TextButton(onClick = show) { Text("查看监视任务") }
            } else if (selected == null && source.round.open && source.mine.none { it.course == choice.course.key }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { watch(choice) }, enabled = enabled) { Text("仅提醒") }
                    if (restriction == null) FilledTonalButton(onClick = { submit(choice) }, enabled = enabled) {
                        Text(if (choice.round.capped) "有余量自动选" else "预选此班")
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetPanel(t: Target, remove: () -> Unit, resolve: () -> Unit) {
    Panel {
        Text(t.choice.course.title, style = MaterialTheme.typography.titleSmall)
        val status = when (t.stage) {
            Stage.WATCH -> if (t.mode == Mode.ALERT) "仅提醒" else "自动选课中"
            Stage.VERIFY -> "只核对结果"
            Stage.DONE -> "已结束"
            Stage.PAUSED -> "已暂停"
        }
        Detail(t.choice.round.name + "  ·  " + status, true)
        t.choice.all.forEach { Detail(it.number + "  " + it.info()) }
        Detail(t.choice.availability())
        Text(t.note, style = MaterialTheme.typography.bodyMedium)
        if (t.checked > 0) Detail("上次核对 " + stamp(t.checked))
        if (t.active && t.due > 0) Detail("预计下次 " + stamp(t.due))
        if (t.stage == Stage.VERIFY) {
            TextButton(onClick = resolve) { Text("我已在学校核对") }
        } else {
            TextButton(onClick = remove) { Text(if (t.active) "停止并移除" else "移除本地记录") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseScreen(host: ComponentActivity, catalog: Catalog) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val openWatch by CourseJobs.openWatch.collectAsState()
    LaunchedEffect(openWatch) {
        if (openWatch) {
            tab = 1
            CourseJobs.openWatch.value = false
        }
    }
    val updated by CourseJobs.changes.collectAsState()
    var refreshKey by remember { mutableLongStateOf(0) }
    val tasks = remember(updated, catalog.user, refreshKey) { CourseJobs.targets(host, catalog.user) }
    // Do not restore an empty monitor as the user's course catalogue.
    LaunchedEffect(Unit) {
        if (!openWatch && tab == 1 && tasks.isEmpty()) tab = 0
    }
    var confirm by remember(catalog.user) { mutableStateOf<Choice?>(null) }
    var removal by remember(catalog.user) { mutableStateOf<Target?>(null) }
    var reconcile by remember(catalog.user) { mutableStateOf<Target?>(null) }
    var message by remember { mutableStateOf("") }
    val states = List(3) { rememberLazyListState() }
    com.xingheyuzhuan.shiguangschedule.ui.campus.ReturnToTop(states[tab])
    val school = catalog.school
    val control = school?.let { it.categories.getOrNull(it.category)?.control }.orEmpty()
    fun refresh(category: String = control) {
        focus.clearFocus()
        catalog.refresh(query, category)
    }
    fun local(action: () -> Unit) {
        message = ""
        try { action() } catch (e: Exception) { message = readable(e) }
    }
    fun add(c: Choice, mode: Mode) = local {
        CourseJobs.add(host, catalog.user, c, mode)
        tab = 1
        scope.launch { states[1].scrollToItem(0) }
    }
    DisposableEffect(host) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshKey = System.nanoTime()
        }
        host.lifecycle.addObserver(observer)
        onDispose { host.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refreshKey) {
        if (catalog.user != owner(host)) {
            query = ""
            refresh("")
        } else if (catalog.updated == 0L || System.currentTimeMillis() - catalog.updated > 60000) refresh()
    }
    LaunchedEffect(tasks.map { it.stage }) {
        if (tasks.any { it.stage == Stage.DONE && it.checked > catalog.updated } && school != null) refresh()
    }
    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0), topBar = {
        Column {
            CenterAlignedTopAppBar(expandedHeight = 48.dp, title = {
                Text("抢课", style = MaterialTheme.typography.titleMedium)
            }, actions = {
                TextButton(enabled = !catalog.busy, onClick = {
                    message = ""
                    refresh()
                    if (tasks.any { it.active }) {
                        runCatching { CourseJobs.resume(host) }
                        CourseJobs.kick(host, true)
                    }
                }) { Text("刷新") }
            })
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("找课", "监视 " + tasks.count { it.active }, "已选 " + (school?.mine?.size ?: "—")).forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = {
                        tab = index
                        if (index == 2 && System.currentTimeMillis() - catalog.updated > 15000) refresh()
                    }, text = { Text(title) })
                }
            }
            com.xingheyuzhuan.shiguangschedule.ui.campus.DelayedProgress(catalog.busy)
            val error = message.ifBlank { catalog.error }
            if (error.isNotBlank()) Text(error, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).imePadding(),
            state = states[tab], contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (tab == 0 && school == null && catalog.busy) item { Detail("正在读取可选课程…") }
            if (catalog.user.isBlank() || catalog.error.isNotEmpty()) item {
                TextButton(onClick = { SchoolDialogs.academicAccount(host) { refresh("") } }) { Text("设置教务账号") }
            }
            if (school != null && tab != 1) item {
                RoundPanel(school.round, catalog.updated) { host.startActivity(Intent(Intent.ACTION_VIEW, SCHOOL_NOTICE.toUri())) }
            }
            when (tab) {
                0 -> if (school != null && school.round.key.isNotEmpty()) {
                    if (school.categories.size > 1) item {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            school.categories.forEach { cat ->
                                FilterChip(cat.control == control, { refresh(cat.control) }, enabled = !catalog.busy, label = { Text(cat.title) })
                            }
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CampusSearch(query, { value ->
                                val clearing = value.isEmpty() && query.isNotEmpty()
                                query = value
                                if (clearing && (catalog.query.isNotBlank() || catalog.busy)) catalog.refresh("", control)
                            }, "课程号、课程名或教学班", Modifier.weight(1f)) { refresh() }
                            TextButton(onClick = { refresh() }) { Text("查询") }
                        }
                    }
                    if (query.trim() != catalog.query && !catalog.busy) item {
                        Detail("下方仍是上次查询结果，点「查询」更新")
                    }
                    if (catalog.courses.isEmpty() && query.trim() == catalog.query && !catalog.busy && catalog.error.isEmpty()) item {
                        Detail("没有匹配课程，请调整关键词")
                        if (query.isNotBlank()) TextButton(onClick = { query = ""; refresh() }) { Text("查看本类全部课程") }
                    }
                    catalog.courses.forEach { course ->
                        item("group:" + course.key) {
                            val expanded = catalog.expanded.firstOrNull()?.course == course
                            Surface(enabled = !catalog.busy, onClick = { catalog.toggle(course) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                Row(Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(course.title, style = MaterialTheme.typography.titleSmall)
                                        Detail(course.code + "  ·  " + course.credit + " 学分  ·  " + course.classes + " 个班")
                                    }
                                    if (school.mine.any { it.course == course.key }) Detail("已列入已选  ", true)
                                    Detail(if (expanded) "收起" else "看班次", true)
                                }
                            }
                        }
                        if (catalog.expanded.firstOrNull()?.course == course) {
                            items(catalog.expanded, key = { "class:" + it.main.section.id }) { offer ->
                                ClassPanel(school, offer, tasks, !catalog.busy && catalog.error.isBlank() && query.trim() == catalog.query,
                                    { add(it, Mode.ALERT) }, { confirm = it }, { tab = 1 })
                            }
                        }
                    }
                    if (catalog.more) item {
                        TextButton(enabled = !catalog.busy, onClick = { catalog.next() }) { Text("加载更多课程") }
                    }
                }
                1 -> {
                    item {
                        if (tasks.isEmpty()) {
                            Text("还没有监视的课程", style = MaterialTheme.typography.titleMedium)
                            Detail("可选课程在「找课」里。选好教学班后，可设置余量提醒或自动选课。")
                            Button(onClick = { tab = 0; if (school == null && !catalog.busy) refresh() }) { Text("查看可选课程") }
                        }
                        else Detail("移除只影响本机任务。退课请到教务系统办理。")
                        if (tasks.any { it.active }) {
                            Detail(if (CourseJobs.erke || CourseJobs.foreground) "后台通常约每 30 秒核对，网络和系统调度可能延迟"
                                else "系统正在限制后台运行，检查间隔可能延长。点刷新可立即核对。")
                        }
                        if (!CourseJobs.notifications(host)) TextButton(onClick = {
                            host.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, host.packageName))
                        }) { Text("开启选课通知") }
                    }
                    items(tasks, key = { it.nonce }) { t ->
                        TargetPanel(t, { removal = t }, { reconcile = t })
                    }
                }
                2 -> {
                    if (school != null && school.mine.isEmpty()) item {
                        Detail(if (school.round.key.isEmpty()) "当前无法读取已选，请按教务处安排查询" else "学校当前已选列表为空")
                    }
                    items(school?.mine.orEmpty()) { row ->
                        Panel {
                            Text(row.title, style = MaterialTheme.typography.titleSmall)
                            Detail((if (row.confirmed) "学校已确认" else "待筛选") + "  ·  " + row.credits + " 学分", true)
                            Detail(row.number)
                            Detail(row.info)
                            Detail(row.time)
                        }
                    }
                }
            }
        }
    }
    confirm?.let { c ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(if (c.round.capped) "开启自动选课？" else "提交本轮预选？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(c.course.title + "  ·  " + c.course.credit + " 学分")
                    c.all.forEach { SectionInfo(it, c.round.capped) }
                    Text(if (c.round.capped) "确认后，本轮有余量时会自动向学校提交以上班次。" else "确认后将向学校提交预选。超额时需等待学校筛选。")
                    if (!c.round.canDrop) Text("本轮学校限制退课，请核对班次。")
                }
            },
            confirmButton = { Button(onClick = { confirm = null; add(c, Mode.AUTO) }) { Text("确认自动提交") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } })
    }
    removal?.let { t ->
        AlertDialog(onDismissRequest = { removal = null }, title = { Text("移除这条监视记录？") },
            text = { Text(t.choice.course.title + "\n只移除本机任务，已选课程会保留。") },
            confirmButton = { TextButton(onClick = {
                removal = null
                local { CourseJobs.remove(host, catalog.user, t) }
            }) { Text("移除") } },
            dismissButton = { TextButton(onClick = { removal = null }) { Text("保留") } })
    }
    reconcile?.let { t ->
        AlertDialog(onDismissRequest = { reconcile = null }, title = { Text("结束结果核对？") },
            text = { Text("请先核实教务系统里的已选记录。结束后如需再次提交，须重新选择班次。") },
            confirmButton = { TextButton(onClick = { reconcile = null; local { CourseJobs.resolveManually(host, catalog.user, t) } }) { Text("已核对，结束") } },
            dismissButton = { TextButton(onClick = { reconcile = null }) { Text("继续核对") } })
    }
}
