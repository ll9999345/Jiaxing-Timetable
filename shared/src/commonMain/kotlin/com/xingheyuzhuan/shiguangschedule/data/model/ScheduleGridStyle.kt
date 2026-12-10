package com.xingheyuzhuan.shiguangschedule.data.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.BorderTypeProto
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.DualColorProto
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.ScheduleGridStyleProto
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.ScheduleModeProto

// 1. Compose 业务模型

/**
 * 浅色和深色模式下的颜色对。
 */
data class DualColor(val light: Color, val dark: Color)

/**
 * 课表网格样式配置的业务模型
 * 所有尺寸（Dp）属性使用 Float，颜色（Color）属性使用 Long。
 */
data class ScheduleGridStyle(
    // Grid 尺寸 (单位: Float/Dp)
    val timeColumnWidthDp: Float = DEFAULT_TIME_COLUMN_WIDTH,
    val dayHeaderHeightDp: Float = DEFAULT_DAY_HEADER_HEIGHT,
    val sectionHeightDp: Float = DEFAULT_SECTION_HEIGHT,

    // CourseBlock 外观 (单位: Float/Dp & Float)
    val courseBlockCornerRadiusDp: Float = DEFAULT_BLOCK_CORNER_RADIUS,
    val courseBlockOuterPaddingDp: Float = DEFAULT_BLOCK_OUTER_PADDING,
    val courseBlockInnerPaddingDp: Float = DEFAULT_BLOCK_INNER_PADDING,
    val courseBlockAlphaFloat: Float = DEFAULT_BLOCK_ALPHA,

    // 颜色列表
    val courseColorMaps: List<DualColor> = DEFAULT_COLOR_MAPS,

    val courseBlockFontScale: Float = DEFAULT_FONT_SCALE,

    // 界面开关与布局控制
    val hideGridLines: Boolean = false,
    val hideSectionTime: Boolean = false,
    val hideDateUnderDay: Boolean = false,
    val showStartTime: Boolean = false,
    val hideLocation: Boolean = false,
    val hideTeacher: Boolean = false,
    val removeLocationAt: Boolean = false,
    val textAlignCenterHorizontal: Boolean = false,
    val textAlignCenterVertical: Boolean = false,
    val borderType: BorderTypeProto = BorderTypeProto.BORDER_TYPE_NONE,
    val scheduleMode: ScheduleModeProto = ScheduleModeProto.SECTION_MODE,
    val pageTextColorLong: Long? = null,
    val courseTextColorLong: Long? = null,

    // 背景壁纸路径 (存储在私有目录下的绝对路径)
    val backgroundImagePath: String? = null
) {

    fun generateRandomColorIndex(): Int {
        if (courseColorMaps.isEmpty()) return 0
        return kotlin.random.Random.nextInt(courseColorMaps.size)
    }

    companion object {
        // --- 默认常量
        val DEFAULT_TIME_COLUMN_WIDTH = 40f
        val DEFAULT_DAY_HEADER_HEIGHT = 36f
        val DEFAULT_SECTION_HEIGHT = 70f
        val DEFAULT_BLOCK_CORNER_RADIUS = 8f
        val DEFAULT_BLOCK_OUTER_PADDING = 2f
        val DEFAULT_BLOCK_INNER_PADDING = 4f
        val DEFAULT_BLOCK_ALPHA = 1f
        val DEFAULT_FONT_SCALE = 1f

        val DEFAULT_COLOR_MAPS = listOf(
            DualColor(light = Color(0xFFE987A4), dark = Color(0xFF8B3F59)),
            DualColor(light = Color(0xFFE7A0B9), dark = Color(0xFF8D5068)),
            DualColor(light = Color(0xFF7AA6E8), dark = Color(0xFF3B5D99)),
            DualColor(light = Color(0xFFA996E8), dark = Color(0xFF5D4A9B)),
            DualColor(light = Color(0xFF70D6CA), dark = Color(0xFF2D887D)),
            DualColor(light = Color(0xFFE7B66C), dark = Color(0xFF986B2C)),
            DualColor(light = Color(0xFF82C9E8), dark = Color(0xFF397A9A)),
            DualColor(light = Color(0xFFE58AA9), dark = Color(0xFF8A3E5C)),
            DualColor(light = Color(0xFFA6D58D), dark = Color(0xFF5D873E)),
            DualColor(light = Color(0xFFF2BE7E), dark = Color(0xFFA06E32)),
            DualColor(light = Color(0xFF91C6E8), dark = Color(0xFF477D9F)),
            DualColor(light = Color(0xFFC4A0E8), dark = Color(0xFF76519B)),
        )

        /**
         * 默认样式对象，用于首次启动或重置样式。
         */
        val DEFAULT = ScheduleGridStyle(
            timeColumnWidthDp = DEFAULT_TIME_COLUMN_WIDTH,
            dayHeaderHeightDp = DEFAULT_DAY_HEADER_HEIGHT,
            sectionHeightDp = DEFAULT_SECTION_HEIGHT,
            courseBlockCornerRadiusDp = DEFAULT_BLOCK_CORNER_RADIUS,
            courseBlockOuterPaddingDp = DEFAULT_BLOCK_OUTER_PADDING,
            courseBlockInnerPaddingDp = DEFAULT_BLOCK_INNER_PADDING,
            courseBlockAlphaFloat = DEFAULT_BLOCK_ALPHA,
            courseColorMaps = DEFAULT_COLOR_MAPS,
            courseBlockFontScale = DEFAULT_FONT_SCALE,
            hideGridLines = false,
            hideSectionTime = false,
            hideDateUnderDay = false,
            showStartTime = false,
            hideLocation = false,
            hideTeacher = false,
            removeLocationAt = false,
            textAlignCenterHorizontal = false,
            textAlignCenterVertical = false,
            borderType = BorderTypeProto.BORDER_TYPE_NONE,
            scheduleMode = ScheduleModeProto.SECTION_MODE,
            pageTextColorLong = null,
            courseTextColorLong = null,
            backgroundImagePath = null
        )
    }
}


// 2. Proto ⇔ Compose 转换扩展函数

fun DualColorProto.toCompose(): DualColor {
    // Wire 中属性是直接访问的，long 类型不需要 toInt (除非颜色存储逻辑需要)
    return DualColor(
        light = Color(this.light_color), // Wire 属性名是下划线风格
        dark = Color(this.dark_color)
    )
}

fun DualColor.toProto(): DualColorProto {
    // Wire 不使用 Builder，而是直接构造类或使用 copy()
    return DualColorProto(
        light_color = this.light.toArgb().toLong(),
        dark_color = this.dark.toArgb().toLong()
    )
}

/**
 * Protobuf -> ScheduleGridStyle 转换 function
 */
fun ScheduleGridStyleProto.toCompose(): ScheduleGridStyle {
    val d = ScheduleGridStyle.DEFAULT

    return ScheduleGridStyle(
        // Wire 中不使用 hasXXX() 判定，而是直接判定是否为 null 或默认值 (Proto3)
        // 1. 基础布局尺寸 (Wire 生成的是可空或带默认值的属性)
        timeColumnWidthDp = this.time_column_width_dp ?: d.timeColumnWidthDp,
        dayHeaderHeightDp = this.day_header_height_dp ?: d.dayHeaderHeightDp,
        sectionHeightDp = this.section_height_dp ?: d.sectionHeightDp,

        // 2. 课程块外观
        courseBlockCornerRadiusDp = this.course_block_corner_radius_dp ?: d.courseBlockCornerRadiusDp,
        courseBlockOuterPaddingDp = this.course_block_outer_padding_dp ?: d.courseBlockOuterPaddingDp,
        courseBlockInnerPaddingDp = this.course_block_inner_padding_dp ?: d.courseBlockInnerPaddingDp,

        // 3. 透明度与缩放
        courseBlockAlphaFloat = this.course_block_alpha_float ?: d.courseBlockAlphaFloat,
        courseBlockFontScale = this.course_block_font_scale ?: d.courseBlockFontScale,

        // 5. 列表转换 (Wire 中 List 不会是 null，为空则是 EmptyList)
        courseColorMaps = if (this.course_color_maps.isEmpty()) d.courseColorMaps else this.course_color_maps.map { it.toCompose() },

        // 6. 开关映射
        hideGridLines = this.hide_grid_lines ?: d.hideGridLines,
        hideSectionTime = this.hide_section_time ?: d.hideSectionTime,
        hideDateUnderDay = this.hide_date_under_day ?: d.hideDateUnderDay,
        showStartTime = this.show_start_time ?: d.showStartTime,
        hideLocation = this.hide_location ?: d.hideLocation,
        hideTeacher = this.hide_teacher ?: d.hideTeacher,
        removeLocationAt = this.remove_location_at ?: d.removeLocationAt,
        pageTextColorLong = this.page_text_color_long,
        courseTextColorLong = this.course_text_color_long,

        // 7. 对齐与边框
        textAlignCenterHorizontal = this.text_align_center_horizontal ?: d.textAlignCenterHorizontal,
        textAlignCenterVertical = this.text_align_center_vertical ?: d.textAlignCenterVertical,
        borderType = this.border_type ?: d.borderType,
        scheduleMode = this.schedule_mode ?: d.scheduleMode,

        // 8. 背景图路径映射
        backgroundImagePath = if (!this.background_image_path.isNullOrEmpty()) this.background_image_path else null
    )
}

/**
 * ScheduleGridStyle -> Protobuf 转换 (用于写入)
 */
fun ScheduleGridStyle.toProto(): ScheduleGridStyleProto {
    return ScheduleGridStyleProto(
        time_column_width_dp = this.timeColumnWidthDp,
        day_header_height_dp = this.dayHeaderHeightDp,
        section_height_dp = this.sectionHeightDp,
        course_block_corner_radius_dp = this.courseBlockCornerRadiusDp,
        course_block_outer_padding_dp = this.courseBlockOuterPaddingDp,
        course_block_inner_padding_dp = this.courseBlockInnerPaddingDp,
        course_block_alpha_float = this.courseBlockAlphaFloat,
        course_block_font_scale = this.courseBlockFontScale,
        course_color_maps = this.courseColorMaps.map { it.toProto() },
        hide_grid_lines = this.hideGridLines,
        hide_section_time = this.hideSectionTime,
        hide_date_under_day = this.hideDateUnderDay,
        show_start_time = this.showStartTime,
        hide_location = this.hideLocation,
        hide_teacher = this.hideTeacher,
        remove_location_at = this.removeLocationAt,
        text_align_center_horizontal = this.textAlignCenterHorizontal,
        text_align_center_vertical = this.textAlignCenterVertical,
        border_type = this.borderType,
        schedule_mode = this.scheduleMode,

        page_text_color_long = this.pageTextColorLong,
        course_text_color_long = this.courseTextColorLong,
        background_image_path = this.backgroundImagePath ?: ""
    )
}
