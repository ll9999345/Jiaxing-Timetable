package com.xingheyuzhuan.shiguangschedule.data.repository

import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport.ImportCourseJsonModel
import kotlin.test.Test
import kotlin.test.assertFailsWith

class WebImportValidationTest {
    private val course = ImportCourseJsonModel(name = "课程", teacher = "", position = "", day = 4,
        startSection = 11, endSection = 12, weeks = listOf(6, 7))
    private val sections = (1..14).toSet()

    @Test fun missingTeacherAndRoomAreValid() {
        validateWebImport(listOf(course), sections)
    }

    @Test fun rejectInvisiblePayloadsBeforeReplacement() {
        listOf(emptyList(), listOf(course.copy(weeks = emptyList())), listOf(course.copy(day = 0)),
            listOf(course.copy(startSection = null)), listOf(course.copy(endSection = 10)),
            listOf(course.copy(weeks = listOf(0))), listOf(course.copy(name = " "))).forEach {
            assertFailsWith<IllegalArgumentException> { validateWebImport(it, sections) }
        }
    }

    @Test fun rejectUnconfiguredSectionsInsteadOfSilentlyHidingCourses() {
        assertFailsWith<IllegalArgumentException> { validateWebImport(listOf(course), (1..10).toSet()) }
        assertFailsWith<IllegalArgumentException> { validateWebImport(listOf(course), emptySet()) }
    }
}
