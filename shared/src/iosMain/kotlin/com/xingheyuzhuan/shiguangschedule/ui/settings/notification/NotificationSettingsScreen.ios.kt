package com.xingheyuzhuan.shiguangschedule.ui.settings.notification

import androidx.compose.runtime.Composable

/**
 * iOS 的通知调度尚未接入 UserNotifications。
 * 先提供合法的 expect/actual，让课表、网页导入等核心功能可以独立运行。
 */
@Composable
actual fun PlatformGeneralSettingsSection(
    uiState: NotificationSettingsUiState,
    viewModel: NotificationSettingsViewModel
) {
    // iOS 通知权限和本地通知重复规则待真实设备联调后实现。
}

@Composable
actual fun PlatformNotificationDialogDispatcher(
    uiState: NotificationSettingsUiState,
    viewModel: NotificationSettingsViewModel
) {
    // iOS 通知设置弹窗暂不派发。
}
