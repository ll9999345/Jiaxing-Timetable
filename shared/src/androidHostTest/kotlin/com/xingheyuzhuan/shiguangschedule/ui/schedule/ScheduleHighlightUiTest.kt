package com.xingheyuzhuan.shiguangschedule.ui.schedule

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.db.main.Course
import com.xingheyuzhuan.shiguangschedule.data.db.main.CourseWeek
import com.xingheyuzhuan.shiguangschedule.data.db.main.CourseWithWeeks
import com.xingheyuzhuan.shiguangschedule.data.db.main.TimeSlot
import com.xingheyuzhuan.shiguangschedule.data.model.ScheduleGridStyle
import com.xingheyuzhuan.shiguangschedule.data.repository.defaultTimeSlots
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.*
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.ScheduleGridStyleComposed.Companion.toComposedStyle
import com.xingheyuzhuan.shiguangschedule.ui.theme.LocalIsDarkTheme
import com.xingheyuzhuan.shiguangschedule.ui.theme.ShiguangScheduleTheme
import kotlinx.datetime.LocalTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File
import kotlin.test.assertTrue
import kotlin.math.roundToInt
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "zh-rCN-w411dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ScheduleHighlightUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun render(dark: Boolean, todayIndex: Int = 1, locateLate: Boolean = false) {
        val slots = if (locateLate) defaultTimeSlots.map { it.copy(courseTableId = "preview") } else listOf("08:00" to "08:40", "08:45" to "09:25", "09:45" to "10:25",
            "10:30" to "11:10", "11:15" to "11:55", "13:30" to "14:10",
            "14:15" to "14:55", "15:15" to "15:55")
            .mapIndexed { i, (start, end) -> TimeSlot(i + 1, start, end, "preview") }
        fun meeting(id: String, name: String, day: Int, start: Int, end: Int, color: Int) = CourseWithWeeks(
            Course(id, "preview", name, "教师", "仁心楼135", day, start, end,
                customStartTime = null, customEndTime = null, colorInt = color), listOf(CourseWeek(id, 7)))
        val courses = listOf(meeting("immune", "医学免疫学", 1, 1, 2, 0),
            meeting("english", "雅思英语(省)III", 2, 1, 2, 1),
            meeting("physiology", "生理学", 2, 3, 4, 4),
            meeting("ethics", "医学伦理学", 1, 3, 4, 2),
            meeting("stats", "医学统计与分析", 1, 6, 7, 3))
        val style = ScheduleGridStyle(sectionHeightDp = 76f).toComposedStyle()
        val viewState = ScheduleGridViewState(listOf("12", "13", "14", "15", "16", "17", "18"), "10月", "第7周",
            slots, mergeScheduleCourses(courses, slots, 7), true, todayIndex, 1,
            currentTime = if (todayIndex < 0) null else if (locateLate) LocalTime(22, 5) else LocalTime(10, 5))
        lateinit var previewState: ScheduleGridState
        compose.setContent {
            CompositionLocalProvider(LocalIsDarkTheme provides dark) {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Box(Modifier.size(390.dp, 740.dp).background(MaterialTheme.colorScheme.surface).testTag("schedule")) {
                    previewState = rememberScheduleGridState(androidx.compose.foundation.rememberScrollState())
                    ScheduleGrid(previewState,
                        viewState, object : ScheduleGridActions {
                            override fun onCourseBlockClicked(block: MergedCourseBlock) {}
                            override fun onGridCellClicked(day: Int, section: Int) {}
                            override fun onTimeSlotClicked() {}
                        }, style)
                }
            }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("current-time-clock").assertDoesNotExist()
        if (todayIndex < 0) {
            compose.onNodeWithTag("current-section-pill", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("today-date-pill", useUnmergedTree = true).assertDoesNotExist()
        } else {
            val section = compose.onNodeWithTag("current-section-pill", useUnmergedTree = true).fetchSemanticsNode().size
            val date = compose.onNodeWithTag("today-date-pill", useUnmergedTree = true).fetchSemanticsNode().size
            assertTrue(abs(section.height - date.height) <= 2, "pill sizes: section=$section date=$date")
            assertTrue(section.width == date.width, "pill widths: section=$section date=$date")
        }
        assertTrue(previewState.gridScrollState.value == 0, "时间刷新不应自动改变浏览位置")
        val bounds = compose.onNodeWithTag("schedule").fetchSemanticsNode().boundsInRoot
        lateinit var bitmap: Bitmap
        compose.runOnUiThread {
            // Robolectric 未触发窗口 PixelCopy 重绘；直接绘制已布局的真实 Compose View。
            val root = compose.activity.findViewById<View>(android.R.id.content)
            bitmap = Bitmap.createBitmap(bounds.width.roundToInt(), bounds.height.roundToInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.translate(-bounds.left, -bounds.top)
            root.draw(canvas)
        }
        assertTrue(bitmap.width > 500 && bitmap.height > 1000)
        val sampledColors = mutableSetOf<Int>()
        for (x in 0 until bitmap.width step 13) for (y in 0 until bitmap.height step 13) sampledColors.add(bitmap.getPixel(x, y))
        assertTrue(sampledColors.size > 12, "Compose截图没有实际绘制内容")
        val output = File(System.getProperty("schedule.preview.dir"),
            if (locateLate) "late-no-clock.png" else if (todayIndex < 0) "other-week.png" else if (dark) "dark.png" else "light.png")
        output.parentFile!!.mkdirs()
        output.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun lightTheme() = render(false)
    @Test fun darkTheme() = render(true)
    @Test fun otherWeek() = render(true, -1)
    @Test fun lateTimeDoesNotAddClockOrMoveScroll() = render(true, locateLate = true)

    private fun exportAppTheme(dark: Boolean) {
        var tokens: Map<String, String> = emptyMap()
        compose.setContent {
            ShiguangScheduleTheme(darkTheme = dark, dynamicColor = false) {
                val c = MaterialTheme.colorScheme
                tokens = mapOf("surface" to c.surface, "onSurface" to c.onSurface,
                    "onSurfaceVariant" to c.onSurfaceVariant, "primary" to c.primary,
                    "onPrimary" to c.onPrimary, "secondaryContainer" to c.secondaryContainer,
                    "onSecondaryContainer" to c.onSecondaryContainer, "outline" to c.outline,
                    "outlineVariant" to c.outlineVariant, "surfaceContainer" to c.surfaceContainer,
                    "surfaceContainerHigh" to c.surfaceContainerHigh, "error" to c.error)
                    .mapValues { (_, value) -> "#%06x".format(value.toArgb() and 0xffffff) }
                Box(Modifier.size(390.dp, 740.dp).background(c.surface))
            }
        }
        compose.waitForIdle()
        assertTrue(tokens.size == 12)
        val output = File(System.getProperty("schedule.preview.dir"), "app-theme-${if (dark) "dark" else "light"}.json")
        output.parentFile!!.mkdirs()
        output.writeText(tokens.entries.joinToString(prefix = "{\n", postfix = "\n}\n", separator = ",\n") { (k, v) -> "  \"$k\": \"$v\"" })
    }

    @Test fun exportLightAppTheme() = exportAppTheme(false)
    @Test fun exportDarkAppTheme() = exportAppTheme(true)
}
