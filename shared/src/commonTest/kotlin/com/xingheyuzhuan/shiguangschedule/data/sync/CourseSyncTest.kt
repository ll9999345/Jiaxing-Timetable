package com.xingheyuzhuan.shiguangschedule.data.sync

import kotlin.test.*

class CourseSyncTest {
    private fun initial() = CourseSync.apply(CourseSyncState("demo-alice", CourseSyncDemoRemote.FEED), CourseSyncDemoRemote.snapshot(1))
    private fun edited() = CourseSync.edit(initial(), "lesson-001", mapOf("position" to "个人教室", "remark" to "合成备注"))
    @Test fun publicChangesKeepPersonalFieldsAndNotes() {
        val state = CourseSync.apply(edited(), CourseSyncDemoRemote.snapshot(2))
        assertEquals("个人教室", CourseSync.effective(state,"lesson-001").course.position)
        assertEquals("合成备注", CourseSync.effective(state,"lesson-001").remark)
        assertEquals(listOf("lesson-001","lesson-003"), state.courses.map { it.id })
        assertEquals("position",CourseSync.conflicts(state).single().field)
    }
    @Test fun noteDoesNotBlockUnmodifiedPublicRoom() {
        val state=CourseSync.apply(CourseSync.edit(initial(),"lesson-001",mapOf("remark" to "备注")),CourseSyncDemoRemote.snapshot(2))
        assertEquals("示例B202",CourseSync.effective(state,"lesson-001").course.position)
        assertTrue(CourseSync.conflicts(state).isEmpty())
    }
    @Test fun duplicateSyncDoesNotReopenReadNotification() {
        val state=CourseSync.acknowledge(CourseSync.apply(initial(),CourseSyncDemoRemote.snapshot(2)))
        assertEquals(state,CourseSync.apply(state,CourseSyncDemoRemote.snapshot(2).copy(courses=CourseSyncDemoRemote.snapshot(2).courses.reversed())))
        assertFalse(state.unread)
    }
    @Test fun staleRevisionAndSameRevisionMutationAreRejected() {
        val state=CourseSync.apply(initial(),CourseSyncDemoRemote.snapshot(2))
        assertFails { CourseSync.apply(state,CourseSyncDemoRemote.snapshot(1)) }
        val snap=CourseSyncDemoRemote.snapshot(2)
        assertFails { CourseSync.apply(state,snap.copy(courses=snap.courses.map { it.copy(name="改变") })) }
    }
    @Test fun differentFeedOrSchemaAreRejected() {
        assertFails { CourseSync.apply(initial(),CourseSyncDemoRemote.snapshot(2).copy(feedId="other")) }
        assertFails { CourseSync.apply(initial(),CourseSyncDemoRemote.snapshot(2).copy(schemaVersion=2)) }
    }
    @Test fun publicDeletionWithoutOverrideRemovesTheCourse() {
        val state=CourseSync.apply(initial(),CourseSyncDemoRemote.snapshot(2))
        assertTrue(state.retired.isEmpty());assertFalse(CourseSync.visible(state).any { it.course.id=="lesson-002" })
    }
    @Test fun deletionWithNoteKeepsPrivateVersionUntilExplicitResolution() {
        val state=CourseSync.apply(CourseSync.edit(initial(),"lesson-002",mapOf("remark" to "保留")),CourseSyncDemoRemote.snapshot(2))
        assertTrue(CourseSync.effective(state,"lesson-002").retired)
        assertEquals("保留",CourseSync.effective(state,"lesson-002").remark)
        assertEquals("__deleted__",CourseSync.conflicts(state).single().field)
        val kept=CourseSync.resolve(state,"lesson-002","__deleted__",true)
        assertTrue(CourseSync.conflicts(kept).isEmpty())
        assertEquals(3,CourseSync.visible(CourseSync.apply(kept,CourseSyncDemoRemote.snapshot(3))).size)
        val removed=CourseSync.resolve(state,"lesson-002","__deleted__",false)
        assertTrue(removed.retired.isEmpty());assertFalse("lesson-002" in removed.overlays)
    }
    @Test fun keepOrAcceptConflictingRoomBothPreserveNote() {
        val state=CourseSync.apply(edited(),CourseSyncDemoRemote.snapshot(2))
        val kept=CourseSync.resolve(state,"lesson-001","position",true)
        val accepted=CourseSync.resolve(state,"lesson-001","position",false)
        assertEquals("个人教室",CourseSync.effective(kept,"lesson-001").course.position)
        assertEquals("示例B202",CourseSync.effective(accepted,"lesson-001").course.position)
        assertEquals("合成备注",CourseSync.effective(accepted,"lesson-001").remark)
        assertTrue(CourseSync.conflicts(kept).isEmpty())
        assertEquals(1,CourseSync.conflicts(CourseSync.apply(kept,CourseSyncDemoRemote.snapshot(3))).size)
    }
    @Test fun unresolvedConflictSurvivesUnrelatedNewRevision() {
        val state=CourseSync.apply(edited(),CourseSyncDemoRemote.snapshot(2))
        assertEquals(1,CourseSync.conflicts(CourseSync.apply(state,CourseSyncDemoRemote.snapshot(2).copy(revision=3))).size)
    }
    @Test fun sameNamesDoNotMixStableArrangementIds() {
        val snap=CourseSyncDemoRemote.snapshot(1)
        val state=CourseSync.edit(CourseSync.apply(CourseSyncState("demo-alice",snap.feedId),snap.copy(courses=snap.courses.map { it.copy(name="同名") })),"lesson-001",mapOf("remark" to "只给001"))
        assertEquals("",CourseSync.effective(state,"lesson-002").remark)
    }
    @Test fun personalHideSurvivesPublicUpdate() {
        val state=CourseSync.apply(CourseSync.hide(initial(),"lesson-001",true),CourseSyncDemoRemote.snapshot(2))
        assertEquals(2,state.courses.size);assertEquals(1,CourseSync.visible(state).size)
        assertEquals(2,CourseSync.visible(CourseSync.hide(state,"lesson-001",false)).size)
    }
    @Test fun noOpEditsDoNotCreateAFalseDeletionConflict() {
        val state=CourseSync.edit(initial(),"lesson-002",mapOf("position" to "示例A102","remark" to ""))
        assertTrue(state.overlays.isEmpty());assertTrue(CourseSync.conflicts(CourseSync.apply(state,CourseSyncDemoRemote.snapshot(2))).isEmpty())
    }
    @Test fun invalidMixedTimeKeepsValidPersonalScheduleAndExposesConflict() {
        val state=CourseSync.edit(initial(),"lesson-001",mapOf("endSection" to "3","remark" to "时间备注"))
        val snap=CourseSyncDemoRemote.snapshot(2)
        val merged=CourseSync.apply(state,snap.copy(courses=snap.courses.map { if(it.id=="lesson-001")it.copy(startSection=5,endSection=6) else it }))
        assertTrue(CourseSync.conflicts(merged).any { it.field=="__invalid__" })
        assertEquals(1,CourseSync.effective(merged,"lesson-001").course.startSection)
        assertEquals(3,CourseSync.effective(merged,"lesson-001").course.endSection)
        assertEquals(1,CourseSync.effective(CourseSync.resolve(merged,"lesson-001","__invalid__",true),"lesson-001").course.startSection)
        val adopted=CourseSync.resolve(merged,"lesson-001","__invalid__",false)
        assertEquals(5,CourseSync.effective(adopted,"lesson-001").course.startSection)
        assertEquals("时间备注",CourseSync.effective(adopted,"lesson-001").remark)
    }
    @Test fun deletionAcknowledgementDoesNotHideAFutureDeletionAfterReinstatement() {
        val state=CourseSync.edit(initial(),"lesson-002",mapOf("remark" to "备注"))
        val removed=CourseSync.resolve(CourseSync.apply(state,CourseSyncDemoRemote.snapshot(2)),"lesson-002","__deleted__",true)
        val restored=CourseSync.apply(removed,CourseSyncDemoRemote.snapshot(1).copy(revision=3))
        val removedAgain=CourseSync.apply(restored,CourseSyncDemoRemote.snapshot(2).copy(revision=4))
        assertTrue(CourseSync.conflicts(removedAgain).any { it.courseId=="lesson-002" && it.field=="__deleted__" })
    }
    @Test fun timeConflictDoesNotRollBackUnrelatedPublicRoomUpdate() {
        val state=CourseSync.edit(initial(),"lesson-001",mapOf("endSection" to "3","remark" to "备注"))
        val snap=CourseSyncDemoRemote.snapshot(2)
        val updated=CourseSync.apply(state,snap.copy(courses=snap.courses.map { if(it.id=="lesson-001")it.copy(startSection=5,endSection=6) else it }))
        val course=CourseSync.effective(updated,"lesson-001")
        assertEquals(1,course.course.startSection);assertEquals(3,course.course.endSection)
        assertEquals("示例B202",course.course.position);assertEquals("备注",course.remark)
    }
    @Test fun invalidAndDuplicateIdsWeeksOrTimesCannotReplaceValidState() {
        val snap=CourseSyncDemoRemote.snapshot(2)
        for(c in listOf(snap.courses[0].copy(id="__proto__"),snap.courses[0].copy(weeks=listOf(0)),snap.courses[0].copy(endSection=0))) {
            assertFails { CourseSync.apply(initial(),snap.copy(courses=listOf(c))) }
        }
        assertFails { CourseSync.apply(initial(),snap.copy(courses=snap.courses+snap.courses[0])) }
        assertFails { CourseSync.edit(initial(),"lesson-001",mapOf("remark" to "x".repeat(301))) }
    }
    @Test fun cacheIdentityCannotBeSwitchedByChangingCallerScope() {
        assertFails { CourseSync.validateState(initial(),"demo-bob",CourseSyncDemoRemote.FEED) }
        assertFails { CourseSync.validateState(initial(),"demo-alice","other") }
    }
    @Test fun adoptedPublicFieldKeepsTheTimingBaselineForLaterRollback() {
        fun snap(revision: Int, end: Int) = CourseSnapshot(CourseSyncDemoRemote.FEED, revision, listOf(
            SyncCourse("lesson-001", "合成数学", "示例教师", "示例A101", 1, 1, end, listOf(1,2,3))))
        var state = CourseSync.apply(CourseSyncState("demo-alice", CourseSyncDemoRemote.FEED), snap(1, 4))
        state = CourseSync.edit(state, "lesson-001", mapOf("startSection" to "2", "endSection" to "5", "remark" to "个人时间备注"))
        state = CourseSync.apply(state, snap(2, 8))
        assertEquals(listOf("endSection"), CourseSync.conflicts(state).map { it.field })
        state = CourseSync.resolve(state, "lesson-001", "endSection", false)
        state = CourseSync.apply(state, snap(3, 1))
        assertTrue(CourseSync.conflicts(state).any { it.field == "__invalid__" })
        // An unreadable course must never fail whole-cache validation: other notes would be lost.
        CourseSync.validateState(state, "demo-alice", CourseSyncDemoRemote.FEED)
        val shown = CourseSync.effective(state, "lesson-001")
        assertEquals("个人时间备注", shown.remark)
        assertTrue(shown.course.endSection >= shown.course.startSection)
        assertEquals(1, CourseSync.visible(state).size)
        val kept = CourseSync.resolve(state, "lesson-001", "__invalid__", true)
        CourseSync.validateState(kept, "demo-alice", CourseSyncDemoRemote.FEED)
        assertEquals("个人时间备注", CourseSync.effective(kept, "lesson-001").remark)
        assertTrue(CourseSync.conflicts(kept).isEmpty())
        val adopted = CourseSync.resolve(state, "lesson-001", "__invalid__", false)
        assertEquals(1, CourseSync.effective(adopted, "lesson-001").course.endSection)
        assertEquals("个人时间备注", CourseSync.effective(adopted, "lesson-001").remark)
    }
}
