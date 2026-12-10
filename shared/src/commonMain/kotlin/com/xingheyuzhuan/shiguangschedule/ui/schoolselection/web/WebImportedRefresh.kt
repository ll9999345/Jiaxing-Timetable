package com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web

import com.xingheyuzhuan.shiguangschedule.data.di.AppStorage
import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport.ImportCourseJsonModel
import com.xingheyuzhuan.shiguangschedule.data.sync.*
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.FileSystem
import okio.ByteString.Companion.encodeUtf8
import kotlin.coroutines.resume
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Consumes the existing user-triggered parser result; never fetches, logs in, or writes Room. */
@OptIn(ExperimentalUuidApi::class)
class WebImportedRefresh(private val storage: AppStorage, private val fs: FileSystem,
    private val events: SendChannel<WebUiEvent>) {
    private var lastSemester = ""
    suspend fun import(tableId: String, source: String, rows: List<ImportCourseJsonModel>): String {
        require(tableId.isNotBlank() && source.isNotBlank())
        val semester = suspendCancellableCoroutine<String?> { continuation ->
            val event=WebUiEvent.ShowPrompt(PromptDialogData("刷新订阅的学期标识", "同一学期重复使用同一标识，例如2026-fall。不同学期必须使用不同标识。",lastSemester,null),
                { input,close -> if(continuation.isActive){continuation.resume(input.trim());close()} }, emptyFlow(),
                { if(continuation.isActive)continuation.resume(null) })
            if(events.trySend(event).isFailure)continuation.resume(null)
        } ?: error("刷新已取消，未保存")
        require(Regex("[A-Za-z0-9_-]{1,32}").matches(semester)) { "学期标识只允许1至32位字母、数字、下划线或连字符" }
        val feed = "import-" + "$source\n$tableId\n$semester".encodeUtf8().sha256().hex()
        val cache = FileCourseSyncCache(fs, storage.filesDir / "course-sync-import-v1")
        val repository = CourseSyncRepository("local-import", feed, cache, object : CourseSyncRemote {
            override suspend fun fetch(userId: String, feedId: String): CourseSnapshot = error("本地导入不请求网络")
        })
        val base = repository.load()
        val incoming = rows.mapIndexed { i,c ->
            require(!c.isCustomTime) { "刷新测试暂不支持自定义时间；原课表未修改" }
            SyncCourse("row-$i",c.name,c.teacher,c.position,c.day,
                requireNotNull(c.startSection),requireNotNull(c.endSection),c.weeks)
        }
        val plan = ImportedCourseRefresh.preview(base, incoming)
        val choices = mutableMapOf<Int,String>()
        val old = (base.courses + base.retired).associateBy { it.id }
        for ((index,ids) in plan.candidates) {
            val row = plan.rows[index]
            val labels = listOf("作为新增安排（不继承个人备注）") + ids.map { id ->
                val c=old.getValue(id)
                "原安排：周${c.day} ${c.startSection}–${c.endSection}节 / ${c.position} / 周次${c.weeks.joinToString()}"
            }
            val selected = suspendCancellableCoroutine<Int?> { continuation ->
                val event=WebUiEvent.ShowSingleSelection(SingleSelectionDialogData(
                    "确认${row.name}：周${row.day} ${row.startSection}–${row.endSection}节 / ${row.position} / 周次${row.weeks.joinToString()}",labels),
                    { if(continuation.isActive) continuation.resume(it) })
                if(events.trySend(event).isFailure) continuation.resume(null)
            } ?: error("刷新已取消，原课表和订阅均未修改")
            require(selected in labels.indices)
            choices[index] = if(selected==0) "" else ids[selected-1]
        }
        val next = ImportedCourseRefresh.commit(base,plan,choices) { Uuid.random().toString() }
        val changes = next.changes.filter { it.revision > base.revision }
        val confirmed = suspendCancellableCoroutine<Boolean> { continuation ->
            val details=changes.joinToString("\n") { change ->
                val c=(next.courses+base.courses).first { it.id==change.courseId }
                "${c.name}：${when(change.kind){"added"->"新增";"removed"->"来源删除";else->"修改 ${change.fields.joinToString()}"}}"
            }
            val event=WebUiEvent.ShowAlert(AlertDialogData("确认同一学期完整课表刷新（测试）",
                "请确认来源包含同一学期的全部课程；缺失安排会标为来源删除。无法自动判断网页是否最新。\n共${next.courses.size}条，变化${changes.size}条。\n$details\n仅保存本机独立订阅；原课表及作息不变。个人修改保留，有冲突需确认。", "确认保存测试订阅"),
                { if(continuation.isActive)continuation.resume(it) })
            if(events.trySend(event).isFailure)continuation.resume(false)
        }
        require(confirmed) { "刷新已取消，未保存" }
        repository.mutate { current -> require(current==base) { "预览已过期，请重新导入" };next }
        lastSemester = semester
        return feed
    }
}
