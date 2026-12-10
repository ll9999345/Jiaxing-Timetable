package com.xingheyuzhuan.shiguangschedule.data.db.main

import androidx.room3.*
import com.xingheyuzhuan.shiguangschedule.data.sync.ProjectionCourse

@Entity(tableName="course_projection",foreignKeys=[ForeignKey(entity=CourseTable::class,
    parentColumns=["id"],childColumns=["tableId"],onDelete=ForeignKey.CASCADE)])
data class CourseProjectionRecord(@PrimaryKey val tableId:String,val payload:String)

data class ProjectionTargetSnapshot(val table:CourseTable,val courses:List<ProjectionCourse>,
    val slots:List<TimeSlot>,val config:CourseTableConfig?,val record:CourseProjectionRecord?)

@Dao interface CourseProjectionDao {
    @Query("SELECT * FROM course_tables ORDER BY createdAt, id") suspend fun tables():List<CourseTable>
    @Query("SELECT * FROM course_tables WHERE id=:tableId") suspend fun table(tableId:String):CourseTable?
    @Transaction @Query("SELECT * FROM courses WHERE courseTableId=:tableId ORDER BY id")
    suspend fun courses(tableId:String):List<CourseWithWeeks>
    @Query("SELECT * FROM time_slots WHERE courseTableId=:tableId ORDER BY number") suspend fun slots(tableId:String):List<TimeSlot>
    @Query("SELECT * FROM course_table_config WHERE courseTableId=:tableId") suspend fun config(tableId:String):CourseTableConfig?
    @Query("SELECT * FROM course_projection WHERE tableId=:tableId") suspend fun record(tableId:String):CourseProjectionRecord?
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun put(record:CourseProjectionRecord)
    @Query("DELETE FROM course_projection WHERE tableId=:tableId") suspend fun detach(tableId:String)
    @Query("DELETE FROM courses WHERE courseTableId=:tableId") suspend fun clearCourses(tableId:String)
    @Insert(onConflict=OnConflictStrategy.ABORT) suspend fun insertCourses(rows:List<Course>)
    @Insert(onConflict=OnConflictStrategy.ABORT) suspend fun insertWeeks(rows:List<CourseWeek>)

    @Transaction suspend fun snapshot(tableId:String):ProjectionTargetSnapshot = ProjectionTargetSnapshot(
        requireNotNull(table(tableId)){"目标课表已删除"},courses(tableId).map { row -> val c=row.course
            ProjectionCourse(c.id,c.name,c.teacher,c.position,c.day,c.startSection,c.endSection,
                row.weeks.map{it.weekNumber}.sorted(),c.colorInt,c.remark.orEmpty(),c.isCustomTime,c.customStartTime,c.customEndTime)
        },slots(tableId),config(tableId),record(tableId))

    /** Rechecks every target row/config/slot and writes rows, weeks and baseline in one Room transaction. */
    @Transaction suspend fun commit(expected:ProjectionTargetSnapshot,rows:List<ProjectionCourse>,record:CourseProjectionRecord?) {
        require(snapshot(expected.table.id)==expected){"预览后主课表、配置或关联已变化，请重新预览"}
        if(rows==expected.courses){if(record!=expected.record){if(record==null)detach(expected.table.id)else put(record)};return}
        clearCourses(expected.table.id)
        insertCourses(rows.map{c->Course(c.id,expected.table.id,c.name,c.teacher,c.position,c.day,c.startSection,c.endSection,
            c.isCustomTime,c.customStartTime,c.customEndTime,c.color,c.remark.ifEmpty{null})})
        insertWeeks(rows.flatMap{c->c.weeks.map{CourseWeek(c.id,it)}})
        if(record==null)detach(expected.table.id) else put(record)
    }
    @Transaction suspend fun detachIfUnchanged(expected:ProjectionTargetSnapshot) {
        require(snapshot(expected.table.id)==expected){"主课表已变化，请重新预览"};detach(expected.table.id)
    }
}
