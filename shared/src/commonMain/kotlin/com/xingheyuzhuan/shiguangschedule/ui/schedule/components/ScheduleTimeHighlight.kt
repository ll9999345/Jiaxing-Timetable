package com.xingheyuzhuan.shiguangschedule.ui.schedule.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** 深色用高亮青色，浅色用深蓝高光及深色日期块，文字始终保持高对比。 */
internal data class ScheduleHighlightColors(
    val accent: Color,
    val onAccent: Color,
    val date: Color,
    val onDate: Color,
    val column: Color,
    val row: Color,
    val halo: Color
)

internal fun scheduleHighlightColors(surface: Color): ScheduleHighlightColors =
    if (surface.luminance() < 0.5f) {
        val accent = Color(0xFF80DEEA)
        ScheduleHighlightColors(accent, Color(0xFF102329), accent, Color(0xFF102329),
            accent.copy(alpha = 0.10f), accent.copy(alpha = 0.15f), Color(0xFF101318))
    } else {
        val accent = Color(0xFF1565C0)
        ScheduleHighlightColors(accent, Color.White, Color(0xFF202124), Color.White,
            accent.copy(alpha = 0.07f), accent.copy(alpha = 0.11f), Color.White)
    }
