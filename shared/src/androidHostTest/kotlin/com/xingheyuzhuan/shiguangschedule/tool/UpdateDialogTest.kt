package com.xingheyuzhuan.shiguangschedule.tool

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.xingheyuzhuan.shiguangschedule.ui.settings.additional.UpdateResultDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "zh-rCN-w411dp-h860dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class UpdateDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun missingSourceShowsServiceNotOpenAndCanBeDismissed() {
        val visible = mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                UpdateResultDialog(visible.value, UpdateStatus.NotConfigured,
                    onDismiss = { visible.value = false }, onDownloadClick = {})
            }
        }
        compose.onNodeWithText("更新服务尚未开通").assertIsDisplayed()
        compose.onNodeWithText("确定").performClick()
        assertFalse(visible.value)
    }

    @Test fun checkingCanBeCancelledWithoutWaitingForTheNetwork() {
        var dismissed = false
        compose.setContent {
            MaterialTheme {
                UpdateResultDialog(true, UpdateStatus.Checking, onDismiss = { dismissed = true }, onDownloadClick = {})
            }
        }
        compose.onNodeWithText("取消").performClick()
        kotlin.test.assertTrue(dismissed)
    }

    @Test fun longReleaseNotesKeepTheDownloadActionAccessibleAndRequireATap() {
        var opened: String? = null
        val release = UpdateStatus.Found("0.1.12", "更新说明\n".repeat(1000),
            "https://example.com/app.apk", 46, "a".repeat(64), 4_000_000)
        compose.setContent {
            MaterialTheme {
                UpdateResultDialog(true, release, onDismiss = {}, onDownloadClick = { opened = it })
            }
        }
        assertEquals(null, opened)
        compose.onNodeWithText("下载更新").assertIsDisplayed().performClick()
        assertEquals(release.targetUrl, opened)
    }
}
