package com.xingheyuzhuan.shiguangschedule.ui.settings.sync

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.di.AppStorage
import com.xingheyuzhuan.shiguangschedule.data.sync.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import org.koin.compose.koinInject

/** A synthetic subscription lives in a separate cache; existing Room schedules are not migrated. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseSyncScreen(onBack: () -> Unit, storage: AppStorage = koinInject(), fs: FileSystem = koinInject(), importFeedId: String? = null, projectionRepository:CourseProjectionRepository?=null) {
    val imported = importFeedId != null
    val cache = remember(storage, fs, imported) { FileCourseSyncCache(fs, storage.filesDir / if(imported) "course-sync-import-v1" else "course-sync-demo-v1") }
    val remote = remember { CourseSyncDemoRemote() }
    var user by remember { mutableStateOf(if(imported) "local-import" else "demo-alice") }
    val repository = remember(user, cache, importFeedId) { CourseSyncRepository(user, importFeedId ?: CourseSyncDemoRemote.FEED, cache, remote) }
    var state by remember(user, importFeedId) { mutableStateOf<CourseSyncState?>(null) }
    var busy by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("读取独立测试缓存…") }
    var selected by remember(user, importFeedId) { mutableStateOf("lesson-001") }
    var room by remember(user, importFeedId) { mutableStateOf("") }
    var note by remember(user, importFeedId) { mutableStateOf("") }
    var pendingDeletion by remember(user, importFeedId) { mutableStateOf<CourseConflict?>(null) }
    val scope = rememberCoroutineScope()
    fun updateEditor(value: CourseSyncState) {
        val course = CourseSync.visible(value).firstOrNull { it.course.id == selected }
        room = course?.course?.position.orEmpty(); note = course?.remark.orEmpty()
    }
    fun synchronize() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) { repository.sync() }
                state = outcome.state; online = outcome.online; updateEditor(outcome.state)
                message = outcome.error ?: "已同步到公共版本 ${outcome.state.revision}；个人覆盖保留"
            } catch (error: Exception) { message = error.message ?: "缓存不可读取，请保留数据并检查" }
            finally { busy = false }
        }
    }
    fun mutate(operation: (CourseSyncState) -> CourseSyncState) {
        if (busy) return
        busy = true
        scope.launch {
            try { val next = withContext(Dispatchers.IO) { repository.mutate(operation) }; state = next; updateEditor(next); message = "已保存到当前测试用户的本地缓存" }
            catch (error: Exception) { message = error.message ?: "保存失败，未报告成功" }
            finally { busy = false }
        }
    }
    LaunchedEffect(repository) {
        state = null; busy = true
        try {
            val cached = withContext(Dispatchers.IO) { repository.load() }
            remote.revision = maxOf(remote.revision, cached.revision.coerceAtLeast(1))
            state = cached; updateEditor(cached)
            val outcome = withContext(Dispatchers.IO) { if(imported) CourseSyncOutcome(repository.load(),true) else repository.sync() }
            state = outcome.state; online = outcome.online; updateEditor(outcome.state)
            message = outcome.error ?: if(imported) "本机导入版本 ${outcome.state.revision} 已读取" else "示例订阅已读取，公共版本 ${outcome.state.revision}"
        } catch (error: Exception) { message = error.message ?: "读取失败" }
        finally { busy = false }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("课程同步 · 测试") }, navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }) }) { padding ->
        Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if(imported) "来自手动网页导入的本机测试订阅。需返回同一课表重新导入以获取变化；没有后台学校连接。" else "合成课表示例；尚未连接 Supabase。学校调课来源未接通。", style = MaterialTheme.typography.bodyMedium)
            Text(if(imported) "本机导入订阅 · 个人修改仅本机保存" else "当前测试用户：${if (user == "demo-alice") "甲" else "乙"} · ${if (online) "最近同步成功" else "离线缓存"}")
            Text(message)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if(!imported) Button(enabled = !busy, onClick = { user = if (user == "demo-alice") "demo-bob" else "demo-alice" }) { Text("切换测试用户") }
                OutlinedButton(enabled = !busy, onClick = { if(imported) scope.launch { state=withContext(Dispatchers.IO){repository.load()};message="已重读本机缓存；获取学校变化请重新手动导入" } else synchronize() }) { Text(if(imported) "重读本机缓存" else "立即同步") }
            }
            if(!imported) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = { remote.connected = !remote.connected; online = remote.connected; if (remote.connected) synchronize() else message = "已模拟断网，课程及备注仍可读取和编辑" }) { Text(if (remote.connected) "模拟断网" else "恢复连接并同步") }
                OutlinedButton(enabled = !busy && remote.revision < 3, onClick = { remote.revision += 1; message = "已模拟管理员发布版本 ${remote.revision}，点击立即同步" }) { Text("模拟公共更新") }
            }
            val current = state?.takeIf { it.userId == user }
            if (current != null) {
                if(imported && projectionRepository!=null) CourseProjectionControls(current,repository,projectionRepository){message=it}
                Text("已缓存版本 ${current.revision} · ${if (current.unread) "有未读课程变更" else "变更已读"}")
                TextButton(enabled = !busy, onClick = { mutate(CourseSync::acknowledge) }) { Text("标记变更已读") }
                current.changes.takeLast(6).reversed().forEach { Text("v${it.revision} ${it.courseId}：${when(it.kind) { "added" -> "新增"; "removed" -> "公共删除"; else -> "修改 ${it.fields.joinToString()}" }}") }
                CourseSync.conflicts(current).forEach { conflict ->
                    Card {
                        Column(Modifier.padding(12.dp)) {
                            Text("待确认：${conflict.courseId} / ${conflict.field}")
                            Text("个人：${conflict.personal ?: "无"}；公共：${conflict.remote ?: "已删除或时间范围冲突"}")
                            Row {
                                TextButton(enabled = !busy, onClick = { mutate { CourseSync.resolve(it, conflict.courseId, conflict.field, true) } }) { Text("保留个人版本") }
                                TextButton(enabled = !busy, onClick = { if (conflict.field == "__deleted__") pendingDeletion = conflict else mutate { CourseSync.resolve(it, conflict.courseId, conflict.field, false) } }) { Text("采用公共版本") }
                            }
                        }
                    }
                }
                CourseSync.visible(current).forEach { course ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(course.course.name, style = MaterialTheme.typography.titleMedium)
                            Text("周${course.course.day} ${course.course.startSection}–${course.course.endSection}节 · ${course.course.position}")
                            Text("个人备注：${course.remark.ifEmpty { "未填写" }}")
                            if (course.retired) Text("公共课程已删除，个人版本仍保留")
                            TextButton(enabled = !busy, onClick = { selected = course.course.id; updateEditor(current) }) { Text("编辑此课程的个人覆盖") }
                        }
                    }
                }
                if (CourseSync.visible(current).any { it.course.id == selected }) {
                    Text("编辑 $selected（仅当前测试用户）")
                    OutlinedTextField(room, { room = it.take(200) }, label = { Text("个人教室") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(note, { note = it.take(300) }, label = { Text("个人备注") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    Button(enabled = !busy, onClick = { val r = room; val n = note; mutate { CourseSync.edit(it, selected, mapOf("position" to r, "remark" to n)) } }) { Text("保存个人修改") }
                }
            }
        }
    }
    pendingDeletion?.let { conflict ->
        AlertDialog(onDismissRequest = { pendingDeletion = null }, title = { Text("采用公共删除？") },
            text = { Text("这会移除该示例课程的个人版本和备注；保留个人版本则继续离线可读。") },
            confirmButton = { TextButton(onClick = { pendingDeletion = null; mutate { CourseSync.resolve(it, conflict.courseId, conflict.field, false) } }) { Text("确认采用删除") } },
            dismissButton = { TextButton(onClick = { pendingDeletion = null }) { Text("保留") } })
    }
}
