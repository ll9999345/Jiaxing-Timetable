package com.xingheyuzhuan.shiguangschedule.ui.components

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItemColors
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xingheyuzhuan.shiguangschedule.Destination
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

import shiguangschedule.shared.generated.resources.Res
import shiguangschedule.shared.generated.resources.account_circle_24px
import shiguangschedule.shared.generated.resources.account_circle_filled_24px
import shiguangschedule.shared.generated.resources.bolt_campus_24px
import shiguangschedule.shared.generated.resources.bolt_campus_filled
import shiguangschedule.shared.generated.resources.campus_cap
import shiguangschedule.shared.generated.resources.campus_cap_filled
import shiguangschedule.shared.generated.resources.notifications_campus_24px
import shiguangschedule.shared.generated.resources.notifications_campus_filled
import shiguangschedule.shared.generated.resources.ticket_campus
import shiguangschedule.shared.generated.resources.ticket_campus_filled
import shiguangschedule.shared.generated.resources.view_agenda_24px
import shiguangschedule.shared.generated.resources.view_agenda_filled_24px
import shiguangschedule.shared.generated.resources.view_week_24px
import shiguangschedule.shared.generated.resources.view_week_filled_24px

private data class NavItemData(
    val label: String,
    val destination: Destination,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

// Keep the hit area, label baseline and selected semantics on the parent tab.
// Both drawings occupy the same box. Only layer properties change while a
// transition runs, so rapid selections can reverse without shifting neighbours.
@Composable
private fun CampusTabIcon(item: NavItemData, selected: Boolean) {
    val progress = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 850f),
        label = "Campus tab selection"
    )
    val size = if (item.destination == Destination.CourseSchedule) 29.dp else 24.dp
    Box(Modifier.size(size).graphicsLayer {
        val t = progress.value.coerceIn(0f, 1f)
        scaleX = 1f + .055f * t
        scaleY = scaleX
        translationY = -0.5.dp.toPx() * t
    }) {
        Icon(item.unselectedIcon, contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = (1f - progress.value).coerceIn(0f, 1f) })
        Icon(item.selectedIcon, contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) })
    }
}

/**
 * 自适应导航栏组件
 */
@Composable
fun AdaptiveNavigationScaffold(
    currentDestination: Destination,
    onTabSelected: (Destination) -> Unit,
    modifier: Modifier = Modifier,
    showNavigation: Boolean = true,
    isTransparent: Boolean = false,
    contentColor: Color? = null,
    navigationModifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit
) {
    val navItems = listOf(
        NavItemData("通知", Destination.CampusNotices, vectorResource(Res.drawable.notifications_campus_filled), vectorResource(Res.drawable.notifications_campus_24px)),
        NavItemData("考试", Destination.CampusExams, vectorResource(Res.drawable.view_agenda_filled_24px), vectorResource(Res.drawable.view_agenda_24px)),
        NavItemData("成绩", Destination.CampusGrades, vectorResource(Res.drawable.campus_cap_filled), vectorResource(Res.drawable.campus_cap)),
        NavItemData("课表", Destination.CourseSchedule, vectorResource(Res.drawable.view_week_filled_24px), vectorResource(Res.drawable.view_week_24px)),
        NavItemData("二课", Destination.Erke, vectorResource(Res.drawable.ticket_campus_filled), vectorResource(Res.drawable.ticket_campus)),
        NavItemData("抢课", Destination.CourseGrab, vectorResource(Res.drawable.bolt_campus_filled), vectorResource(Res.drawable.bolt_campus_24px)),
        NavItemData("我的", Destination.Settings, vectorResource(Res.drawable.account_circle_filled_24px), vectorResource(Res.drawable.account_circle_24px))
    )

    val page = com.xingheyuzhuan.shiguangschedule.ui.campus.LocalPageActions.current
    fun select(item: NavItemData) {
        if (currentDestination::class == item.destination::class) { page?.again?.invoke(); return }
        onTabSelected(item.destination)
    }
    val textSize = 12.sp

    val finalContentColor = contentColor ?: MaterialTheme.colorScheme.onSurface
    val finalSubTextColor = finalContentColor.copy(alpha = 0.7f)

    val itemColors: NavigationSuiteItemColors = NavigationSuiteDefaults.itemColors(
        navigationBarItemColors = NavigationBarItemDefaults.colors(
            indicatorColor = if (isTransparent) Color.Transparent else MaterialTheme.colorScheme.secondaryContainer,
            selectedIconColor = if (contentColor != null) finalContentColor else MaterialTheme.colorScheme.onSecondaryContainer,
            selectedTextColor = if (contentColor != null) finalContentColor else MaterialTheme.colorScheme.onSurface,
            unselectedIconColor = if (contentColor != null) finalSubTextColor else MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = if (contentColor != null) finalSubTextColor else MaterialTheme.colorScheme.onSurfaceVariant
        ),
        navigationRailItemColors = NavigationRailItemDefaults.colors(
            indicatorColor = if (isTransparent) Color.Transparent else MaterialTheme.colorScheme.secondaryContainer,
            selectedIconColor = if (contentColor != null) finalContentColor else MaterialTheme.colorScheme.onSecondaryContainer,
            selectedTextColor = if (contentColor != null) finalContentColor else MaterialTheme.colorScheme.onSurface,
            unselectedIconColor = if (contentColor != null) finalSubTextColor else MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = if (contentColor != null) finalSubTextColor else MaterialTheme.colorScheme.onSurfaceVariant
        )
    )

    val layoutType = if (!showNavigation) {
        NavigationSuiteType.None
    } else {
        NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2())
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (layoutType) {
            NavigationSuiteType.NavigationRail -> {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = if (isTransparent) Color.Transparent else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight().verticalScroll(rememberScrollState())
                    ) {
                        navItems.forEach { item ->
                            val isSelected = currentDestination::class == item.destination::class
                            NavigationRailItem(
                                selected = isSelected,
                                onClick = { select(item) },
                                icon = { CampusTabIcon(item, isSelected) },
                                label = { Text(item.label, fontSize = textSize, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal, maxLines = 1) },
                                colors = itemColors.navigationRailItemColors
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        content(PaddingValues(0.dp))
                    }
                }
            }
            NavigationSuiteType.NavigationBar -> {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    bottomBar = {
                        NavigationBar(
                            containerColor = if (isTransparent) Color.Transparent else MaterialTheme.colorScheme.surface,
                            modifier = navigationModifier
                        ) {
                            navItems.forEach { item ->
                                val isSelected = currentDestination::class == item.destination::class
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = { select(item) },
                                    icon = { CampusTabIcon(item, isSelected) },
                                    label = { Text(item.label, fontSize = textSize, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal, maxLines = 1) },
                                    colors = itemColors.navigationBarItemColors
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    content(innerPadding)
                }
            }
            else -> {
                content(PaddingValues(0.dp))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun AdaptiveNavigationScaffoldPreview() {
    MaterialTheme {
        AdaptiveNavigationScaffold(
            currentDestination = Destination.CourseSchedule,
            onTabSelected = {}
        ) { _ ->
            // Preview Content
        }
    }
}