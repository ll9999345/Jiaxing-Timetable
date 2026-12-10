package com.xingheyuzhuan.shiguangschedule.data.sync

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import com.xingheyuzhuan.shiguangschedule.data.db.main.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.io.File
import kotlin.test.*

@RunWith(RobolectricTestRunner::class)
@Config(manifest=Config.NONE,sdk=[28])
class CourseProjectionDatabaseTest {
    private val directory=Files.createTempDirectory("projection-db-synthetic-")
    private fun database(path:String=directory.resolve("test.db").toString())=Room.databaseBuilder<MainAppDatabase>(
        context=RuntimeEnvironment.getApplication(),name=path,factory={MainAppDatabaseConstructor.initialize()})
        .setDriver(AndroidSQLiteDriver()).build()
    private fun source(rev:Int=1,room:String="A101",day:Int=1)=CourseSync.apply(CourseSyncState("local-import","feed"),CourseSnapshot("feed",rev,
        listOf(SyncCourse("source-a","合成数学","合成教师",room,day,1,2,listOf(1,2)))))
    private suspend fun seed(db:MainAppDatabase){
        db.courseTableDao().insert(CourseTable("target","主课表",1));db.courseTableDao().insert(CourseTable("other","其他课表",2))
        db.courseTableConfigDao().insertOrUpdate(CourseTableConfig("target",semesterStartDate="2026-09-07"))
        db.timeSlotDao().insertAll(listOf(TimeSlot(1,"08:00","08:40","target","第一节"),TimeSlot(2,"08:45","09:25","target")))
        db.courseDao().replaceImportedCourses("target",listOf(Course("local-a","target","合成数学","合成教师","A101",1,1,2,
            customStartTime=null,customEndTime=null,colorInt=4,remark="已有私人备注")),listOf(CourseWeek("local-a",1),CourseWeek("local-a",2)))
    }
    private fun result(p:MainProjectionPreview):ProjectionResult=CourseProjection.resolve(CourseProjection.draft(p.preview,emptyMap()){ "new-course" },emptyMap())
    @AfterTest fun clean(){directory.toFile().deleteRecursively()}
    @Test fun confirmedProjectionChangesActualMainRowsAndKeepsConfigHoursOtherTableAndNotes()=runBlocking {
        val db=database();try{
            seed(db);val repo=CourseProjectionRepository(db);val before=db.courseProjectionDao().snapshot("target")
            val first=repo.preview("target",source());repo.apply(first,result(first))
            val p=repo.preview("target",source(2,"B202",3));repo.apply(p,result(p))
            val after=db.courseProjectionDao().snapshot("target");assertEquals(before.slots,after.slots);assertEquals(before.config,after.config)
            assertEquals("local-a",after.courses.single().id);assertEquals("已有私人备注",after.courses.single().remark)
            assertEquals("B202",after.courses.single().position);assertEquals(3,after.courses.single().day);assertEquals(4,after.courses.single().color)
            val rendered=com.xingheyuzhuan.shiguangschedule.ui.schedule.mergeScheduleCourses(db.courseProjectionDao().courses("target"),after.slots,1)
            assertEquals(3,rendered.single().day);assertEquals("B202",rendered.single().courses.single().course.position)
            assertTrue(db.courseProjectionDao().snapshot("other").courses.isEmpty())
            val again=repo.preview("target",source(2,"B202",3));repo.apply(again,result(again));assertEquals(after,db.courseProjectionDao().snapshot("target"))
            repo.undo(after);assertEquals(p.target.courses,db.courseProjectionDao().snapshot("target").courses)
        }finally{db.close()}
    }
    @Test fun previewDoesNotWriteAndConcurrentMainEditRejectsWholeApply()=runBlocking {
        val db=database();try{seed(db);val repo=CourseProjectionRepository(db);val before=db.courseProjectionDao().snapshot("target")
            val p=repo.preview("target",source());assertEquals(before,db.courseProjectionDao().snapshot("target"))
            val c=db.courseProjectionDao().courses("target").single().course;db.courseDao().update(c.copy(remark="预览中新备注"))
            assertFails{repo.apply(p,result(p))};val after=db.courseProjectionDao().snapshot("target")
            assertNull(after.record);assertEquals("预览中新备注",after.courses.single().remark)
        }finally{db.close()}
    }
    @Test fun failedWeekInsertionRollsBackMainRowsAndAssociationInSameTransaction()=runBlocking {
        val db=database();try{seed(db);val repo=CourseProjectionRepository(db);val first=repo.preview("target",source());repo.apply(first,result(first))
            val before=db.courseProjectionDao().snapshot("target");val p=repo.preview("target",source(2,"B202",3));val r=result(p)
            assertFails{repo.apply(p,r.copy(courses=r.courses.map{it.copy(weeks=listOf(1,1))}))}
            assertEquals(before,db.courseProjectionDao().snapshot("target"))
        }finally{db.close()}
    }
    @Test fun undoAfterPersonalEditRefusesAndDetachKeepsAllCourses()=runBlocking {
        val db=database();try{seed(db);val repo=CourseProjectionRepository(db);val p=repo.preview("target",source());repo.apply(p,result(p))
            val c=db.courseProjectionDao().courses("target").single().course;db.courseDao().update(c.copy(remark="应用后新备注"))
            val before=db.courseProjectionDao().snapshot("target");assertFails{repo.undo(before)};assertEquals(before,db.courseProjectionDao().snapshot("target"))
            repo.detach(before);val after=db.courseProjectionDao().snapshot("target");assertNull(after.record);assertEquals(before.courses,after.courses)
        }finally{db.close()}
    }
    @Test fun subscriptionChangeWhilePreviewIsOpenRejectsBeforeMainCommit()=runBlocking {
        val db=database();try{seed(db);val repo=CourseProjectionRepository(db);var cached=source()
            val cache=object:CourseSyncCache{override fun read(userId:String,feedId:String)=cached;override fun write(state:CourseSyncState){cached=state}}
            val sub=CourseSyncRepository("local-import","feed",cache,object:CourseSyncRemote{override suspend fun fetch(userId:String,feedId:String)=error("no network")})
            val p=repo.preview("target",cached);sub.mutate{CourseSync.edit(it,"source-a",mapOf("remark" to "订阅新备注"))}
            assertFails{sub.withSnapshot(p.preview.source){repo.apply(p,result(p))}}
            assertNull(db.courseProjectionDao().snapshot("target").record)
        }finally{db.close()}
    }
    @Test fun actualVersion5DatabaseMigratesTo6WithoutChangingExistingCourseOrConfiguration()=runBlocking {
        val file=directory.resolve("v5.db").toString()
        val schema=Json.parseToJsonElement(File(requireNotNull(System.getProperty("course.projection.schema5"))).readText()).jsonObject.getValue("database").jsonObject
        AndroidSQLiteDriver().open(file).use{connection->
            for(entity in schema.getValue("entities").jsonArray){val e=entity.jsonObject;val name=e.getValue("tableName").jsonPrimitive.content
                connection.execSQL(e.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}",name))
                e["indices"]?.jsonArray?.forEach{connection.execSQL(it.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}",name))}
            }
            schema.getValue("setupQueries").jsonArray.forEach{connection.execSQL(it.jsonPrimitive.content)}
            connection.execSQL("INSERT INTO course_tables VALUES ('v5','Existing synthetic table',1)")
            connection.execSQL("INSERT INTO courses VALUES ('old','v5','Existing synthetic course','Teacher','A101',1,1,2,0,NULL,NULL,5,'Synthetic private note')")
            connection.execSQL("INSERT INTO course_weeks VALUES ('old',1)")
            connection.execSQL("INSERT INTO course_table_config VALUES ('v5',1,'2026-09-07',20,40,10,1)")
            connection.execSQL("INSERT INTO time_slots VALUES (1,'08:00','08:40','v5','Original alias')")
            connection.execSQL("PRAGMA user_version=5")
        }
        val db=database(file);try{val target=db.courseProjectionDao().snapshot("v5")
            assertEquals("Synthetic private note",target.courses.single().remark);assertEquals(5,target.courses.single().color)
            assertEquals(listOf(1),target.courses.single().weeks);assertNull(target.record)
            assertEquals("2026-09-07",target.config!!.semesterStartDate);assertTrue(target.config.showWeekends)
            assertEquals("Original alias",target.slots.single().alias);assertEquals("08:00",target.slots.single().startTime)
        }finally{db.close()}
    }
    @Test fun deliberateFullReplacementDetachesOldProjectionAndFailedReplacementRollsItBack()=runBlocking {
        val db=database();try{seed(db);val repo=CourseProjectionRepository(db);val p=repo.preview("target",source());repo.apply(p,result(p))
            val before=db.courseProjectionDao().snapshot("target");val c=db.courseProjectionDao().courses("target").single().course
            assertFails{db.courseDao().replaceImportedCourses("target",listOf(c.copy(id="replacement")),listOf(CourseWeek("replacement",1),CourseWeek("replacement",1)))}
            assertEquals(before,db.courseProjectionDao().snapshot("target"))
            db.courseDao().replaceImportedCourses("target",listOf(c.copy(id="replacement")),listOf(CourseWeek("replacement",1)))
            assertNull(db.courseProjectionDao().snapshot("target").record)
        }finally{db.close()}
    }
}
