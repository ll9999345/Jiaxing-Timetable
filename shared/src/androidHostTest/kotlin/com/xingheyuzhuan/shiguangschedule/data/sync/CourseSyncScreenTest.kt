package com.xingheyuzhuan.shiguangschedule.data.sync

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.xingheyuzhuan.shiguangschedule.data.di.AppStorage
import com.xingheyuzhuan.shiguangschedule.ui.settings.sync.CourseSyncScreen
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="zh-rCN-w411dp-h860dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class CourseSyncScreenTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val directory=Files.createTempDirectory("course-sync-ui-").toString().toPath()
    private val storage=object:AppStorage {
        override val filesDir=directory
        override val cacheDir=directory/"cache"
        override fun getDatabasePath(dbName:String)=(directory/dbName).toString()
    }
    @After fun cleanup(){FileSystem.SYSTEM.deleteRecursively(directory)}
    private fun start(){
        compose.setContent { MaterialTheme { CourseSyncScreen({},storage,FileSystem.SYSTEM) } }
        compose.waitUntil(15_000){compose.onAllNodesWithText("合成数学").fetchSemanticsNodes().isNotEmpty()}
        idle()
    }
    private fun idle(){compose.waitUntil(15_000){runCatching { compose.onNodeWithText("立即同步").assertIsEnabled();true }.getOrDefault(false)};compose.waitForIdle()}
    private fun click(label:String){compose.onNodeWithText(label).performScrollTo().performClick();compose.waitForIdle()}
    private fun editNote(value:String){compose.onNodeWithText("个人备注").performScrollTo().performTextReplacement(value)}
    @Test fun noteAndRoomArePreservedUntilTheUserResolvesPublicConflict(){
        start()
        compose.onNodeWithText("个人教室").performScrollTo().performTextReplacement("个人教室A")
        editNote("甲的合成备注");click("保存个人修改");idle()
        click("模拟公共更新");click("立即同步")
        compose.waitUntil(15_000){compose.onAllNodesWithText("待确认：lesson-001 / position").fetchSemanticsNodes().isNotEmpty()}
        click("采用公共版本");idle()
        compose.onNodeWithText("个人备注：甲的合成备注").assertExists()
        compose.onNodeWithText("周1 1–2节 · 示例B202").assertExists()
    }
    @Test fun switchingUserDoesNotShowThePreviousUsersPrivateNote(){
        start();editNote("甲的独立备注");click("保存个人修改");idle();click("切换测试用户")
        compose.waitUntil(15_000){compose.onAllNodesWithText("当前测试用户：乙",substring=true).fetchSemanticsNodes().isNotEmpty()};idle()
        compose.onAllNodesWithText("甲的独立备注",substring=true).assertCountEquals(0)
        click("切换测试用户")
        compose.waitUntil(15_000){compose.onAllNodesWithText("个人备注：甲的独立备注").fetchSemanticsNodes().isNotEmpty()}
    }
    @Test fun offlineEditSurvivesReconnectAndFetchesTheNextPublicRevision(){
        start();click("模拟断网");editNote("离线合成备注");click("保存个人修改");idle()
        click("模拟公共更新");click("恢复连接并同步")
        compose.waitUntil(15_000){compose.onAllNodesWithText("已缓存版本 2",substring=true).fetchSemanticsNodes().isNotEmpty()};idle()
        compose.onNodeWithText("个人备注：离线合成备注").assertExists()
        compose.onNodeWithText("周1 1–2节 · 示例B202").assertExists()
    }
    @Test fun importedListReadsOwnFileAndEditsNotesWithoutDemoPublication(){
        val state=CourseSync.apply(CourseSyncState("local-import","import-synthetic"),CourseSnapshot("import-synthetic",1,
            listOf(SyncCourse("import-a","导入合成课程","合成教师","A101",2,3,4,listOf(1,2)))))
        FileCourseSyncCache(FileSystem.SYSTEM,directory/"course-sync-import-v1").write(state)
        compose.setContent { MaterialTheme { CourseSyncScreen({},storage,FileSystem.SYSTEM,"import-synthetic") } }
        compose.waitUntil(15_000){compose.onAllNodesWithText("导入合成课程").fetchSemanticsNodes().isNotEmpty()}
        compose.waitForIdle()
        compose.onAllNodesWithText("模拟公共更新").assertCountEquals(0)
        compose.onAllNodesWithText("切换测试用户").assertCountEquals(0)
        click("编辑此课程的个人覆盖");editNote("导入合成备注");click("保存个人修改")
        compose.waitUntil(15_000){compose.onAllNodesWithText("个人备注：导入合成备注").fetchSemanticsNodes().isNotEmpty()}
        val saved=FileCourseSyncCache(FileSystem.SYSTEM,directory/"course-sync-import-v1").read("local-import","import-synthetic")!!
        kotlin.test.assertEquals("导入合成备注",CourseSync.effective(saved,"import-a").remark)
    }
}
