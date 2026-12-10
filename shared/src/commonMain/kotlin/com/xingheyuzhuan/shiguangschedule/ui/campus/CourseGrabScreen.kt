package com.xingheyuzhuan.shiguangschedule.ui.campus

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.Destination
import com.xingheyuzhuan.shiguangschedule.ui.components.AdaptiveNavigationScaffold

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseGrabScreen(onNavigate:(Destination)->Unit) {
    AdaptiveNavigationScaffold(Destination.CourseGrab,onNavigate) { navPadding ->
        Box(Modifier.fillMaxSize().padding(bottom=navPadding.calculateBottomPadding())) {
            com.xingheyuzhuan.shiguangschedule.SelectionTab.content.current()
        }
    }
}
