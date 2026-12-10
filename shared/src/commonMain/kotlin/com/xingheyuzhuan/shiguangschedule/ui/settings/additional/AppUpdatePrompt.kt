package com.xingheyuzhuan.shiguangschedule.ui.settings.additional

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.xingheyuzhuan.shiguangschedule.tool.PlatformUpdateStrategy
import com.xingheyuzhuan.shiguangschedule.tool.UpdateChecker
import com.xingheyuzhuan.shiguangschedule.tool.UpdateStatus
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

/** No notification permission, background task, APK download, or automatic installation. */
@Composable
fun AppUpdatePrompt(updateChecker: UpdateChecker = koinInject()) {
    if (!PlatformUpdateStrategy.isUpdateSupported) return
    val currentVersionCode: Int = koinInject(named("AppVersionCode"))
    val currentVersionName: String = koinInject(named("AppVersionName"))
    val lifecycleOwner = LocalLifecycleOwner.current
    var status by remember { mutableStateOf<UpdateStatus>(UpdateStatus.Idle) }

    LaunchedEffect(lifecycleOwner, currentVersionCode) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val result = updateChecker.checkAutomatically(currentVersionCode, currentVersionName)
            if (result is UpdateStatus.Found) status = result
        }
    }

    fun dismiss() {
        (status as? UpdateStatus.Found)?.let { updateChecker.dismissAutomaticPrompt(it.versionCode) }
        status = UpdateStatus.Idle
    }

    UpdateResultDialog(
        showDialog = status is UpdateStatus.Found || status is UpdateStatus.Error,
        updateStatus = status,
        onDismiss = { dismiss() },
        onDownloadClick = { url ->
            (status as? UpdateStatus.Found)?.let { updateChecker.dismissAutomaticPrompt(it.versionCode) }
            if (updateChecker.launchUpdate(url)) dismiss()
            else status = UpdateStatus.Error("无法打开下载地址，请稍后重试。")
        }
    )
}
