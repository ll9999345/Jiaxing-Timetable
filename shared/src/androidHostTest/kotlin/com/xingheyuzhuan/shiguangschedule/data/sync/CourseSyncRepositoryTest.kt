package com.xingheyuzhuan.shiguangschedule.data.sync

import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import java.nio.file.Files

class CourseSyncRepositoryTest {
    private val fs=FileSystem.SYSTEM
    private fun temp()=Files.createTempDirectory("course-sync-test-").toString().toPath()
    @Test fun twoUsersDoNotShareNotesOrCacheFiles() = runBlocking {
        val dir=temp()
        try {
            val cache=FileCourseSyncCache(fs,dir);val remote=CourseSyncDemoRemote()
            val a=CourseSyncRepository("demo-alice",CourseSyncDemoRemote.FEED,cache,remote)
            val b=CourseSyncRepository("demo-bob",CourseSyncDemoRemote.FEED,cache,remote)
            a.sync();a.mutate { CourseSync.edit(it,"lesson-001",mapOf("remark" to "甲的私有备注")) };b.sync()
            assertEquals("",CourseSync.effective(b.load(),"lesson-001").remark)
            assertEquals("甲的私有备注",CourseSync.effective(a.load(),"lesson-001").remark)
            assertEquals(2,fs.list(dir).size)
        } finally { fs.deleteRecursively(dir) }
    }
    @Test fun diskCacheSurvivesRepositoryRecreationOfflineAndReconnect() = runBlocking {
        val dir=temp()
        try {
            val cache=FileCourseSyncCache(fs,dir);val remote=CourseSyncDemoRemote()
            val a=CourseSyncRepository("demo-alice",CourseSyncDemoRemote.FEED,cache,remote)
            a.sync();remote.connected=false
            a.mutate { CourseSync.edit(it,"lesson-001",mapOf("remark" to "离线备注","position" to "个人教室")) }
            val reopened=CourseSyncRepository("demo-alice",CourseSyncDemoRemote.FEED,cache,remote)
            val offline=reopened.sync();assertFalse(offline.online);assertEquals(1,offline.state.revision)
            assertEquals("离线备注",CourseSync.effective(offline.state,"lesson-001").remark)
            remote.connected=true;remote.revision=2
            val online=reopened.sync();assertTrue(online.online);assertEquals(2,online.state.revision)
            assertEquals("个人教室",CourseSync.effective(online.state,"lesson-001").course.position)
            assertEquals(1,CourseSync.conflicts(online.state).size)
            assertEquals(1,fs.list(dir).size) // no abandoned partial files
        } finally { fs.deleteRecursively(dir) }
    }
    @Test fun cacheWriteFailureDoesNotAdvanceRevisionOrClaimSuccess() = runBlocking {
        var cached:CourseSyncState?=null;var fail=false
        val cache=object:CourseSyncCache {
            override fun read(userId:String,feedId:String)=cached
            override fun write(state:CourseSyncState){if(fail)error("模拟写入失败");cached=state}
        }
        val remote=CourseSyncDemoRemote();val r=CourseSyncRepository("demo-alice",CourseSyncDemoRemote.FEED,cache,remote)
        r.sync();fail=true;remote.revision=2
        val result=r.sync();assertFalse(result.online);assertEquals(1,r.load().revision)
    }
    @Test fun mismatchedIdentityOnDiskIsRejectedWithoutReinitializingOrOverwriting() = runBlocking {
        val dir=temp()
        try {
            val cache=FileCourseSyncCache(fs,dir);val remote=CourseSyncDemoRemote();val r=CourseSyncRepository("demo-alice",CourseSyncDemoRemote.FEED,cache,remote)
            r.sync();val file=fs.list(dir).single();val original=r.load().copy(userId="demo-bob")
            fs.write(file){writeUtf8(Json.encodeToString(original))}
            val before=fs.read(file){readUtf8()}
            assertFails { r.load() };assertFails { r.sync() }
            assertEquals(before,fs.read(file){readUtf8()})
        } finally { fs.deleteRecursively(dir) }
    }
    @Test fun repeatedSyncIsIdempotentAfterNotificationRead() = runBlocking {
        val dir=temp()
        try {
            val r=CourseSyncRepository("demo-alice",CourseSyncDemoRemote.FEED,FileCourseSyncCache(fs,dir),CourseSyncDemoRemote())
            r.sync();val read=r.mutate(CourseSync::acknowledge);assertEquals(read,r.sync().state)
        } finally { fs.deleteRecursively(dir) }
    }
    @Test fun operationCannotWriteAnotherUserThroughRepository() = runBlocking {
        val dir=temp()
        try {
            val r=CourseSyncRepository("demo-alice",CourseSyncDemoRemote.FEED,FileCourseSyncCache(fs,dir),CourseSyncDemoRemote())
            r.sync();assertFails { r.mutate { it.copy(userId="demo-bob") } }
            assertEquals("demo-alice",r.load().userId)
        } finally { fs.deleteRecursively(dir) }
    }
}
