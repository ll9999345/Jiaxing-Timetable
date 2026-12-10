package com.xingheyuzhuan.shiguangschedule.data.sync

import com.xingheyuzhuan.shiguangschedule.data.db.main.*
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.encodeUtf8
import org.koin.core.annotation.Single

data class MainProjectionPreview(val target:ProjectionTargetSnapshot,val preview:ProjectionPreview)

@Single class CourseProjectionRepository(private val db:MainAppDatabase) {
    private val json=Json{encodeDefaults=true}
    private val dao get()=db.courseProjectionDao()
    suspend fun tables()=dao.tables()
    private fun read(record:CourseProjectionRecord?)=record?.let{
        require(it.payload.encodeUtf8().size<=4*1024*1024){"关联数据过大，已保留原课表"}
        json.decodeFromString<CourseProjectionState>(it.payload)
    }
    private fun record(tableId:String,state:CourseProjectionState?)=state?.let{
        val payload=json.encodeToString(it);require(payload.encodeUtf8().size<=4*1024*1024){"撤销记录过大，未保存"}
        CourseProjectionRecord(tableId,payload)
    }
    suspend fun preview(tableId:String,source:CourseSyncState):MainProjectionPreview {
        val target=dao.snapshot(tableId)
        val config=requireNotNull(target.config){"请先设置目标课表的开学日期和学期配置"}
        require(!config.semesterStartDate.isNullOrBlank()){"请先设置目标课表的开学日期"}
        require(runCatching{kotlinx.datetime.LocalDate.parse(config.semesterStartDate)}.isSuccess){"目标课表开学日期无效，请先检查学期配置"}
        val courses=CourseSync.visible(source).map{it.course}
        require(courses.all{c->c.weeks.all{it<=config.semesterTotalWeeks}}){"订阅周次超出目标课表学期，请先检查学期配置"}
        val numbers=target.slots.map{it.number}.toSet()
        require(courses.all{c->(c.startSection..c.endSection).all{it in numbers}}){"订阅节次在目标课表作息中不存在，请先检查作息"}
        return MainProjectionPreview(target,CourseProjection.preview(source,target.courses,read(target.record)))
    }
    suspend fun apply(preview:MainProjectionPreview,result:ProjectionResult) {
        require(result.state.binding.userId==preview.preview.source.userId&&result.state.binding.feedId==preview.preview.source.feedId)
        dao.commit(preview.target,result.courses,record(preview.target.table.id,result.state))
    }
    suspend fun undoPreview(tableId:String):ProjectionTargetSnapshot=dao.snapshot(tableId)
    suspend fun undo(target:ProjectionTargetSnapshot) {
        val (courses,state)=CourseProjection.undo(target.courses,requireNotNull(read(target.record)){"没有可撤销的应用"})
        dao.commit(target,courses,record(target.table.id,state))
    }
    suspend fun detach(target:ProjectionTargetSnapshot)=dao.detachIfUnchanged(target)
}
