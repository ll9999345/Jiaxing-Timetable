package com.xingheyuzhuan.shiguangschedule.data.sync

import com.xingheyuzhuan.shiguangschedule.data.di.AppStorage
import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport.ImportCourseJsonModel
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import java.nio.file.Files
import kotlin.test.*

class WebImportedRefreshTest {
    private val path=Files.createTempDirectory("import-refresh-synthetic-").toString().toPath()
    private val storage=object:AppStorage {
        override val filesDir=path
        override val cacheDir=path/"cache"
        override fun getDatabasePath(dbName:String)=(path/dbName).toString()
    }
    private val events=Channel<WebUiEvent>(Channel.UNLIMITED)
    private val importer=WebImportedRefresh(storage,FileSystem.SYSTEM,events)
    private val row=ImportCourseJsonModel(name="合成数学",teacher="合成教师",position="A101",day=1,startSection=1,endSection=2,weeks=listOf(1,2))
    private val cache=FileCourseSyncCache(FileSystem.SYSTEM,path/"course-sync-import-v1")
    @AfterTest fun cleanup(){FileSystem.SYSTEM.deleteRecursively(path)}
    private suspend fun prompt(semester:String="2026-fall") {
        val event=withTimeout(5000){events.receive()} as WebUiEvent.ShowPrompt
        event.onRequestValidation(semester){}
    }
    private suspend fun confirm(value:Boolean=true){(withTimeout(5000){events.receive()} as WebUiEvent.ShowAlert).callback(value)}
    private suspend fun choose(value:Int?){(withTimeout(5000){events.receive()} as WebUiEvent.ShowSingleSelection).callback(value)}
    private suspend fun CoroutineScope.seed():String {
        val task=async{importer.import("table-a","JXU/JXU_ZF.js",listOf(row))};prompt();confirm();return task.await()
    }
    @Test fun existingParserResultFlowsThroughPreviewCacheAndKeepsStableIdentity()=runBlocking {
        val feed=seed();val first=cache.read("local-import",feed)!!;val id=first.courses.single().id
        cache.write(CourseSync.edit(first,id,mapOf("remark" to "合成备注")))
        val update=async{importer.import("table-a","JXU/JXU_ZF.js",listOf(row.copy(position="B202",day=3)))}
        prompt();choose(1);confirm();assertEquals(feed,update.await())
        val next=cache.read("local-import",feed)!!
        assertEquals(id,next.courses.single().id);assertEquals(3,next.courses.single().day)
        assertEquals("合成备注",CourseSync.effective(next,id).remark)
        val retry=async{importer.import("table-a","JXU/JXU_ZF.js",listOf(row.copy(position="B202",day=3)))}
        prompt();confirm();retry.await();assertEquals(next,cache.read("local-import",feed))
    }
    @Test fun cancelledMatchingAndConfirmationNeverModifySavedSubscription()=runBlocking {
        val feed=seed();val original=cache.read("local-import",feed)
        supervisorScope {
            val task=async{importer.import("table-a","JXU/JXU_ZF.js",listOf(row.copy(day=5)))}
            prompt();choose(null);assertFails{task.await()}
        }
        assertEquals(original,cache.read("local-import",feed))
        supervisorScope {
            val task=async{importer.import("table-a","JXU/JXU_ZF.js",emptyList())}
            prompt();confirm(false);assertFails{task.await()}
        }
        assertEquals(original,cache.read("local-import",feed))
    }
    @Test fun semesterAndTargetTableHaveSeparateNamespaces()=runBlocking {
        val fall=seed()
        val springTask=async{importer.import("table-a","JXU/JXU_ZF.js",listOf(row))}
        prompt("2027-spring");confirm();val spring=springTask.await()
        assertNotEquals(fall,spring);assertEquals(1,cache.read("local-import",fall)!!.revision)
        assertEquals(1,cache.read("local-import",spring)!!.revision)
        val other=async{importer.import("table-b","JXU/JXU_ZF.js",listOf(row))}
        prompt();confirm();assertNotEquals(fall,other.await())
    }
    @Test fun editWhileConfirmationIsOpenRejectsRefreshAndKeepsNewNote()=runBlocking {
        val feed=seed();val first=cache.read("local-import",feed)!!;val id=first.courses.single().id
        supervisorScope {
            val task=async{importer.import("table-a","JXU/JXU_ZF.js",emptyList())}
            prompt();val dialog=withTimeout(5000){events.receive()} as WebUiEvent.ShowAlert
            cache.write(CourseSync.edit(first,id,mapOf("remark" to "预览中编辑")))
            dialog.callback(true);assertFails{task.await()}
        }
        val saved=cache.read("local-import",feed)!!;assertEquals(1,saved.revision)
        assertEquals("预览中编辑",CourseSync.effective(saved,id).remark)
    }
}
