package com.xingheyuzhuan.shiguangschedule.data.sync

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.xingheyuzhuan.shiguangschedule.data.db.main.*
import com.xingheyuzhuan.shiguangschedule.ui.settings.sync.CourseProjectionControls
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="zh-rCN-w411dp-h860dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class CourseProjectionControlsTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val directory=Files.createTempDirectory("projection-ui-synthetic-")
    private val db=Room.databaseBuilder<MainAppDatabase>(context=RuntimeEnvironment.getApplication(),name=directory.resolve("test.db").toString(),factory={MainAppDatabaseConstructor.initialize()}).setDriver(AndroidSQLiteDriver()).build()
    private val source=AtomicReference(snapshot())
    private val shown=mutableStateOf(source.get())
    private val cache=object:CourseSyncCache{override fun read(userId:String,feedId:String)=source.get();override fun write(state:CourseSyncState){source.set(state)}}
    private val subscription=CourseSyncRepository("local-import","feed",cache,object:CourseSyncRemote{override suspend fun fetch(userId:String,feedId:String)=error("No real network in synthetic UI test")})
    private fun snapshot(rev:Int=1,room:String="A101",day:Int=1)=CourseSync.apply(CourseSyncState("local-import","feed"),CourseSnapshot("feed",rev,listOf(SyncCourse("source-a","合成数学","合成教师",room,day,1,2,listOf(1,2)))))
    private fun start(){
        runBlocking {
            db.courseTableDao().insert(CourseTable("target","合成主课表",1))
            db.courseTableConfigDao().insertOrUpdate(CourseTableConfig("target",semesterStartDate="2026-09-07"))
            db.timeSlotDao().insertAll(listOf(TimeSlot(1,"08:00","08:40","target"),TimeSlot(2,"08:45","09:25","target")))
            db.courseDao().replaceImportedCourses("target",listOf(Course("main-a","target","合成数学","合成教师","A101",1,1,2,customStartTime=null,customEndTime=null,colorInt=4,remark="主课表合成备注")),listOf(CourseWeek("main-a",1),CourseWeek("main-a",2)))
        }
        compose.setContent{MaterialTheme{var message by remember{mutableStateOf("")};Column(Modifier.verticalScroll(rememberScrollState())){CourseProjectionControls(shown.value,subscription,CourseProjectionRepository(db)){message=it};Text(message)}}}
    }
    private fun click(text:String){val node=compose.onNodeWithText(text);if(runCatching{node.assertIsDisplayed()}.isFailure)node.performScrollTo();node.performClick();compose.waitForIdle()}
    private fun preview(){click("预览应用到主课表");compose.waitUntil(15_000){compose.onAllNodesWithText("合成主课表").fetchSemanticsNodes().isNotEmpty()};click("合成主课表");compose.waitUntil(15_000){compose.onAllNodesWithText("确认更新选定主课表").fetchSemanticsNodes().isNotEmpty()};compose.waitForIdle()}
    private fun apply(){click("确认更新选定主课表");compose.waitUntil(15_000){compose.onAllNodesWithText("确认更新选定主课表").fetchSemanticsNodes().isEmpty()};compose.waitForIdle()}
    @After fun close(){db.close();directory.toFile().deleteRecursively()}
    @Test fun previewCancelThenConfirmUpdatesActualMainTableAndUndoRestores(){
        start();preview();assertNull(runBlocking{db.courseProjectionDao().record("target")});click("取消应用预览");assertNull(runBlocking{db.courseProjectionDao().record("target")})
        preview();apply();source.set(snapshot(2,"B202",3));compose.runOnIdle{shown.value=source.get()};preview();apply()
        assertEquals("B202",runBlocking{db.courseProjectionDao().courses("target").single().course.position})
        assertEquals("主课表合成备注",runBlocking{db.courseProjectionDao().courses("target").single().course.remark})
        click("撤销上次应用");compose.waitUntil(15_000){compose.onAllNodesWithText("合成主课表").fetchSemanticsNodes().isNotEmpty()};click("合成主课表")
        compose.waitUntil(15_000){compose.onAllNodesWithText("撤销上次主课表应用？").fetchSemanticsNodes().isNotEmpty()};click("确认")
        compose.waitUntil(15_000){compose.onAllNodesWithText("上次主课表应用已撤销").fetchSemanticsNodes().isNotEmpty()}
        assertEquals("A101",runBlocking{db.courseProjectionDao().courses("target").single().course.position})
    }
    @Test fun mainRoomConflictRequiresButtonChoiceAndPreservesNoteAndPublicTiming(){
        start();preview();apply();runBlocking{val c=db.courseProjectionDao().courses("target").single().course;db.courseDao().update(c.copy(position="个人教室"))}
        source.set(snapshot(2,"B202",3));compose.runOnIdle{shown.value=source.get()};preview()
        compose.onNodeWithText("确认更新选定主课表").assertIsNotEnabled();click("保留主课表");apply()
        val c=runBlocking{db.courseProjectionDao().courses("target").single().course};assertEquals("个人教室",c.position);assertEquals(3,c.day);assertEquals("主课表合成备注",c.remark)
    }
    @Test fun sourceChangeAfterPreviewRejectsMainWrite(){
        start();preview();source.set(snapshot(2,"B202",3));click("确认更新选定主课表")
        compose.waitUntil(15_000){compose.onAllNodesWithText("订阅在预览后已变化，请重新预览").fetchSemanticsNodes().isNotEmpty()}
        assertNull(runBlocking{db.courseProjectionDao().record("target")});assertEquals("A101",runBlocking{db.courseProjectionDao().courses("target").single().course.position})
    }
}
