package com.xingheyuzhuan.shiguangschedule.ui.schedule

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.xingheyuzhuan.shiguangschedule.Destination
import com.xingheyuzhuan.shiguangschedule.data.db.main.CourseTable
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.ScheduleModeProto
import com.xingheyuzhuan.shiguangschedule.navigation.AddEditCourseChannel
import com.xingheyuzhuan.shiguangschedule.navigation.PresetCourseData
import com.xingheyuzhuan.shiguangschedule.ui.components.AdaptiveNavigationScaffold
import com.xingheyuzhuan.shiguangschedule.ui.components.CourseTablePickerDialog
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.CourseDetailBottomSheet
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.FloatingCourseBar
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.ScheduleGrid
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.ScheduleGridActions
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.ScheduleGridStyleComposed
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.ScheduleGridViewState
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.WeekSelectorBottomSheet
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.rememberScheduleGridState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.daysUntil
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource
import org.koin.compose.viewmodel.koinViewModel
import shiguangschedule.shared.generated.resources.Res
import shiguangschedule.shared.generated.resources.a11y_export
import shiguangschedule.shared.generated.resources.a11y_import
import shiguangschedule.shared.generated.resources.a11y_more_options
import shiguangschedule.shared.generated.resources.add_24px
import shiguangschedule.shared.generated.resources.download_24px
import shiguangschedule.shared.generated.resources.format_week_display
import shiguangschedule.shared.generated.resources.more_horiz_24px
import shiguangschedule.shared.generated.resources.action_add
import shiguangschedule.shared.generated.resources.action_select_table
import shiguangschedule.shared.generated.resources.snackbar_add_course_within_semester
import shiguangschedule.shared.generated.resources.share_24px
import shiguangschedule.shared.generated.resources.title_current_week
import shiguangschedule.shared.generated.resources.title_semester_not_set
import shiguangschedule.shared.generated.resources.title_vacation
import shiguangschedule.shared.generated.resources.title_vacation_until_start
import kotlin.time.Clock

/**
 * 无限时间轴的中值锚点。
 */
private const val INFINITE_PAGER_CENTER = Int.MAX_VALUE / 2

/**
 * 周课表主屏幕组件
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun WeeklyScheduleScreen(
    onNavigate: (Destination) -> Unit,
    onBack: () -> Unit,
    viewModel: WeeklyScheduleViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val anchor = androidx.compose.runtime.saveable.rememberSaveable {
        Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()
    }
    val pagerAnchorDate = remember(anchor) { LocalDate.parse(anchor) }
    var toolsOpen by remember { mutableStateOf(false) }
    val clockFlow = remember {
        flow {
            while (true) {
                emit(Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()))
                delay(15_000)
            }
        }
    }
    val now by clockFlow.collectAsStateWithLifecycle(
        initialValue = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    )
    val today = now.date

    val coroutineScope = rememberCoroutineScope()

    val snackbarMsg = stringResource(Res.string.snackbar_add_course_within_semester)

    // 辅助函数：计算基于目标星期几的上一周/本周对应日期偏移
    fun getPreviousOrSameDay(date: LocalDate, targetDayOfWeek: DayOfWeek): LocalDate {
        var current = date
        while (current.dayOfWeek != targetDayOfWeek) {
            current = current.plus(-1, DateTimeUnit.DAY)
        }
        return current
    }

    val pagerState = rememberPagerState(
        initialPage = INFINITE_PAGER_CENTER + getPreviousOrSameDay(pagerAnchorDate, DayOfWeek(uiState.firstDayOfWeek)).daysUntil(uiState.pagerMondayDate) / 7,
        pageCount = { Int.MAX_VALUE }
    )

    LaunchedEffect(pagerState, uiState.firstDayOfWeek, pagerAnchorDate) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { pageIndex ->
                val offsetWeeks = (pageIndex - INFINITE_PAGER_CENTER).toLong()
                val firstDay = DayOfWeek(uiState.firstDayOfWeek)
                val thisMonday = getPreviousOrSameDay(pagerAnchorDate, firstDay)
                val targetMonday = thisMonday.plus(offsetWeeks * 7, DateTimeUnit.DAY)
                viewModel.updatePagerDate(targetMonday)
            }
    }

    val firstDay = DayOfWeek(uiState.firstDayOfWeek)
    val anchorWeek = getPreviousOrSameDay(pagerAnchorDate, firstDay)
    val currentPageToday = INFINITE_PAGER_CENTER + anchorWeek.daysUntil(getPreviousOrSameDay(today, firstDay)) / 7
    val semesterPage = uiState.semesterStartDate?.let {
        INFINITE_PAGER_CENTER + anchorWeek.daysUntil(getPreviousOrSameDay(it, firstDay)) / 7
    }

    // UI 交互控制弹窗标志位
    var showWeekSelector by remember { mutableStateOf(false) }
    var showTableSwitcher by remember { mutableStateOf(false) }
    var isGridHolding by remember { mutableStateOf(false) }
    var selectedBlockForDetail by remember { mutableStateOf<MergedCourseBlock?>(null) }

    val composedStyle by remember(uiState.style) {
        derivedStateOf { with(ScheduleGridStyleComposed) { uiState.style.toComposedStyle() } }
    }

    val floatingCourse = uiState.floatingCourse

    val floatingDuration by remember(floatingCourse, composedStyle.scheduleMode) {
        derivedStateOf {
            if (floatingCourse != null) {
                val start = floatingCourse.course.startSection?.toFloat() ?: 1f
                val end = floatingCourse.course.endSection?.toFloat() ?: 1f

                if (composedStyle.scheduleMode == ScheduleModeProto.TIME_24H_MODE) {
                    (end - start).coerceAtLeast(1.0f)
                } else {
                    (end - start + 1f).coerceAtLeast(1.0f)
                }
            } else {
                1.0f
            }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val gridScrollState = rememberScrollState()
    com.xingheyuzhuan.shiguangschedule.ui.campus.OnTabAgain {
        if (!isGridHolding && floatingCourse == null) {
            coroutineScope.launch { pagerState.animateScrollToPage(currentPageToday) }
            coroutineScope.launch { gridScrollState.animateScrollTo(0) }
        }
    }

    val customTextColor = composedStyle.pageTextColor ?: MaterialTheme.colorScheme.onSurface
    val customSubTextColor = customTextColor.copy(alpha = 0.7f)

    val away = pagerState.currentPage != currentPageToday
    val shownDate = if (away) anchorWeek.plus(7L * (pagerState.currentPage - INFINITE_PAGER_CENTER), DateTimeUnit.DAY) else today
    val displayDate = shownDate.year.toString() + "/" + shownDate.month.number + "/" + shownDate.day + if (away) " 起" else ""
    val displayStatus = when {
        !uiState.isSemesterSet || uiState.semesterStartDate == null -> {
            stringResource(Res.string.title_semester_not_set)
        }
        uiState.daysUntilStart > 0 -> {
            stringResource(Res.string.title_vacation_until_start, uiState.daysUntilStart.toString())
        }
        uiState.weekIndexInPager != null && uiState.weekIndexInPager!! in 1..uiState.totalWeeks -> {
            val weekText = stringResource(Res.string.title_current_week, uiState.weekIndexInPager.toString())
            if (uiState.currentWeekNumber == null) "$weekText  学期已结束" else weekText
        }
        else -> {
            stringResource(Res.string.title_vacation)
        }
    }

    val collapseFraction = scrollBehavior.state.collapsedFraction

    val navHideFraction = if (floatingCourse != null) 1f else collapseFraction

    val systemNavigationBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    AdaptiveNavigationScaffold(
        currentDestination = Destination.CourseSchedule,
        onTabSelected = { dest -> onNavigate(dest) },
        showNavigation = true,
        isTransparent = composedStyle.backgroundImagePath.isNotEmpty(),
        contentColor = customTextColor,
        navigationModifier = Modifier.graphicsLayer {
            val insetPx = systemNavigationBarInset.toPx()
            translationY = (size.height + insetPx) * navHideFraction
            alpha = 1f - navHideFraction
        },
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        val animatedBottomBarHeight = remember(innerPadding, navHideFraction, floatingCourse, systemNavigationBarInset) {
            if (floatingCourse != null) {
                0.dp
            } else {
                val rawBarHeight = (innerPadding.calculateBottomPadding() - systemNavigationBarInset).coerceAtLeast(0.dp)
                rawBarHeight * (1f - navHideFraction)
            }
        }

        val totalBottomOffset = systemNavigationBarInset + animatedBottomBarHeight

        Box(modifier = Modifier.fillMaxSize()) {
            if (composedStyle.backgroundImagePath.isNotEmpty()) {
                AsyncImage(
                    model = composedStyle.backgroundImagePath,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                containerColor = Color.Transparent,
                contentWindowInsets = ScaffoldDefaults.contentWindowInsets.exclude(WindowInsets.navigationBars),
                topBar = {
                    TopAppBar(
                        title = {
                            Column(
                                modifier = Modifier
                                    .clickable(onClickLabel = if (semesterPage == null) "设置学期" else "选择周次") {
                                        if (!uiState.isSemesterSet || uiState.semesterStartDate == null) {
                                            onNavigate(Destination.Settings)
                                        } else {
                                            showWeekSelector = true
                                        }
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                Text(
                                    text = displayDate,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = customTextColor
                                )
                                Text(
                                    text = displayStatus,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = customSubTextColor
                                )
                            }
                        },
                        actions = {
                            if (away && !isGridHolding && floatingCourse == null) {
                                androidx.compose.material3.TextButton(onClick = {
                                    coroutineScope.launch { pagerState.animateScrollToPage(currentPageToday) }
                                }) { Text("本周", color = customTextColor) }
                            }
                            IconButton(onClick = { onNavigate(Destination.AddEditCourse()) }) {
                                Icon(vectorResource(Res.drawable.add_24px), contentDescription = "添加课程", tint = customTextColor)
                            }
                            Box {
                                IconButton(onClick = { toolsOpen = true }) {
                                    Icon(vectorResource(Res.drawable.more_horiz_24px),
                                        contentDescription = "课表工具", tint = customTextColor)
                                }
                                DropdownMenu(expanded = toolsOpen, onDismissRequest = { toolsOpen = false }) {
                                    DropdownMenuItem(text = { Text("切换课表") },
                                        leadingIcon = { Icon(vectorResource(Res.drawable.more_horiz_24px), null) },
                                        onClick = { toolsOpen = false; showTableSwitcher = true })
                                    DropdownMenuItem(text = { Text("导入课表") },
                                        leadingIcon = { Icon(vectorResource(Res.drawable.download_24px), null) },
                                        onClick = { toolsOpen = false; onNavigate(Destination.SchoolSelectionListScreen) })
                                    DropdownMenuItem(text = { Text("导出与分享") },
                                        leadingIcon = { Icon(vectorResource(Res.drawable.share_24px), null) },
                                        onClick = { toolsOpen = false; onNavigate(Destination.CourseTableConversion) })
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent,
                        ),
                        scrollBehavior = scrollBehavior
                    )
                },
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(bottom = totalBottomOffset)
                    )
                }
            ) { scaffoldInnerPadding ->

                val dynamicBottomPadding = scaffoldInnerPadding.calculateBottomPadding() + totalBottomOffset

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .padding(
                            start = scaffoldInnerPadding.calculateStartPadding(LayoutDirection.Ltr),
                            top = scaffoldInnerPadding.calculateTopPadding(),
                            end = scaffoldInnerPadding.calculateEndPadding(LayoutDirection.Ltr),
                            bottom = dynamicBottomPadding
                        )
                        .fillMaxSize(),
                    beyondViewportPageCount = 1,
                    userScrollEnabled = !isGridHolding
                ) { pageIndex ->

                    val pageMondayDate = remember(pageIndex, uiState.firstDayOfWeek) {
                        val offsetWeeks = (pageIndex - INFINITE_PAGER_CENTER).toLong()
                        val firstDay = DayOfWeek(uiState.firstDayOfWeek)
                        getPreviousOrSameDay(pagerAnchorDate, firstDay).plus(offsetWeeks * 7, DateTimeUnit.DAY)
                    }

                    val pageYearString = remember(pageMondayDate) {
                        "${pageMondayDate.month.number}月"
                    }

                    val pageDateStrings = remember(pageMondayDate) {
                        (0..6).map { i ->
                            val d = pageMondayDate.plus(i.toLong(), DateTimeUnit.DAY)
                            d.day.toString()
                        }
                    }

                    val pageTodayIndex = remember(pageMondayDate, today) {
                        val weekDates = (0..6).map { pageMondayDate.plus(it.toLong(), DateTimeUnit.DAY) }
                        weekDates.indexOf(today)
                    }

                    val pageCourses = uiState.courseCache[pageMondayDate.toString()] ?: emptyList()
                    val gridState = rememberScheduleGridState(gridScrollState = gridScrollState)

                    val weekIndex = semesterPage?.let { pageIndex - it + 1 }
                    val totalWeeks = uiState.totalWeeks
                    val weekStr = if (weekIndex != null && weekIndex in 1..totalWeeks) {
                        stringResource(Res.string.format_week_display, weekIndex)
                    } else {
                        null
                    }

                    val gridViewState = remember(pageDateStrings, pageYearString, uiState, pageCourses, pageTodayIndex, weekStr, now) {
                        ScheduleGridViewState(
                            dates = pageDateStrings,
                            currentYear = pageYearString,
                            currentWeek = weekStr,
                            timeSlots = uiState.timeSlots,
                            mergedCourses = pageCourses,
                            showWeekends = uiState.showWeekends,
                            todayIndex = pageTodayIndex,
                            firstDayOfWeek = uiState.firstDayOfWeek,
                            currentSectionIndex = if (pageTodayIndex >= 0) uiState.currentSectionIndex else -1,
                            currentTime = if (pageTodayIndex >= 0) now.time else null
                        )
                    }

                    val gridActions = remember(uiState, floatingDuration, snackbarMsg) {
                        object : ScheduleGridActions {
                            override fun onCourseBlockClicked(block: MergedCourseBlock) {
                                selectedBlockForDetail = block
                            }

                            override fun onGridCellClicked(day: Int, section: Int) {
                                if (floatingCourse != null) {
                                    val targetWeek = uiState.weekIndexInPager ?: uiState.currentWeekNumber ?: return
                                    val startSec = section.toFloat()
                                    val endSec = if (composedStyle.scheduleMode == ScheduleModeProto.TIME_24H_MODE) {
                                        startSec + floatingDuration
                                    } else {
                                        startSec + floatingDuration - 1f
                                    }

                                    coroutineScope.launch {
                                        viewModel.updateCourseTimeByFloatingGesture(
                                            targetWeek = targetWeek,
                                            targetDay = day,
                                            startSection = startSec,
                                            endSection = endSec
                                        )
                                    }
                                } else {
                                    val currentWeek = uiState.weekIndexInPager ?: 0
                                    val isCurrentPageValid = currentWeek in 1..uiState.totalWeeks

                                    if (isCurrentPageValid) {
                                        coroutineScope.launch {
                                            val currentWeekSet = setOf(currentWeek)
                                            val presetData = if (composedStyle.scheduleMode == ScheduleModeProto.TIME_24H_MODE) {
                                                val startHour = section.coerceIn(0, 23)
                                                val endHour = (startHour + 1) % 24

                                                val startTimeStr = "${startHour.toString().padStart(2, '0')}:00"
                                                val endTimeStr = "${endHour.toString().padStart(2, '0')}:00"

                                                PresetCourseData(
                                                    day = day,
                                                    isCustomTime = true,
                                                    customStartTime = startTimeStr,
                                                    customEndTime = endTimeStr,
                                                    presetWeeks = currentWeekSet
                                                )
                                            } else {
                                                PresetCourseData(
                                                    day = day,
                                                    startSection = section,
                                                    endSection = section,
                                                    isCustomTime = false,
                                                    presetWeeks = currentWeekSet
                                                )
                                            }

                                            AddEditCourseChannel.sendEvent(presetData)
                                            onNavigate(Destination.AddEditCourse())
                                        }
                                    } else {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(snackbarMsg)
                                        }
                                    }
                                }
                            }

                            override fun onTimeSlotClicked() {
                                onNavigate(Destination.TimeSlotSettings)
                            }

                            override fun onHoldStateChanged(isHolding: Boolean) {
                                isGridHolding = isHolding
                            }

                            override fun onCourseMovedWithinGrid(
                                block: MergedCourseBlock,
                                newDay: Int,
                                newStartSection: Float,
                                newEndSection: Float
                            ) {
                                val currentWeek = uiState.weekIndexInPager ?: 0
                                if (currentWeek in 1..uiState.totalWeeks) {
                                    block.courses.firstOrNull()?.course?.id?.let { courseId ->
                                        coroutineScope.launch {
                                            viewModel.updateCourseTimeByGesture(
                                                courseId = courseId,
                                                targetDay = newDay,
                                                startSection = newStartSection,
                                                endSection = newEndSection
                                            )
                                        }
                                    }
                                } else {
                                    coroutineScope.launch { snackbarHostState.showSnackbar(snackbarMsg) }
                                }
                            }

                            override fun onCourseTimeAdjusted(
                                block: MergedCourseBlock,
                                newStart: Float,
                                newEnd: Float
                            ) {
                                val currentWeek = uiState.weekIndexInPager ?: 0
                                if (currentWeek in 1..uiState.totalWeeks) {
                                    block.courses.firstOrNull()?.course?.id?.let { courseId ->
                                        coroutineScope.launch {
                                            viewModel.updateCourseTimeByGesture(
                                                courseId = courseId,
                                                targetDay = block.day,
                                                startSection = newStart,
                                                endSection = newEnd
                                            )
                                        }
                                    }
                                } else {
                                    coroutineScope.launch { snackbarHostState.showSnackbar(snackbarMsg) }
                                }
                            }

                            override fun onInitiateFloatingMode(block: MergedCourseBlock) {
                                val targetCourseWrapper = block.courses.firstOrNull()
                                val currentWeek = uiState.weekIndexInPager ?: uiState.currentWeekNumber
                                if (targetCourseWrapper != null && currentWeek != null) {
                                    viewModel.enterFloatingMode(
                                        course = targetCourseWrapper,
                                        sourceWeek = currentWeek
                                    )
                                }
                            }
                        }
                    }

                    ScheduleGrid(
                        state = gridState,
                        viewState = gridViewState,
                        actions = gridActions,
                        style = composedStyle,
                        modifier = Modifier
                    )
                }
            }
            FloatingCourseBar(
                floatingCourse = floatingCourse,
                onCancelClick = { viewModel.exitFloatingMode() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp + systemNavigationBarInset)
            )
        }
    }

    // 周次选择弹窗
    if (showWeekSelector) {
        WeekSelectorBottomSheet(
            totalWeeks = uiState.totalWeeks,
            currentWeek = semesterPage?.let { currentPageToday - it + 1 },
            selectedWeek = semesterPage?.let { pagerState.currentPage - it + 1 },
            onWeekSelected = { week ->
                semesterPage?.let { first ->
                    coroutineScope.launch { pagerState.animateScrollToPage(first + week - 1) }
                }
                showWeekSelector = false
            },
            onDismissRequest = { showWeekSelector = false }
        )
    }

    // 课表切换弹窗
    if (showTableSwitcher) {
        CourseTablePickerDialog(
            title = stringResource(Res.string.action_select_table),
            onDismissRequest = { showTableSwitcher = false },
            onTableSelected = { table: CourseTable ->
                viewModel.switchCourseTable(table.id)
                showTableSwitcher = false
            }
        )
    }

    // 课程详情弹窗
    if (selectedBlockForDetail != null) {
        CourseDetailBottomSheet(
            block = selectedBlockForDetail!!,
            onDismissRequest = { selectedBlockForDetail = null },
            onEditClick = { courseId ->
                selectedBlockForDetail = null
                onNavigate(Destination.AddEditCourse(courseId = courseId))
            }
        )
    }
}
