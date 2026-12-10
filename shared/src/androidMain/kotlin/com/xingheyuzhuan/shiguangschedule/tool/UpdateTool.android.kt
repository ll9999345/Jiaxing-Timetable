package com.xingheyuzhuan.shiguangschedule.tool

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

actual object PlatformUpdateStrategy : KoinComponent {
    actual val isUpdateSupported: Boolean = true

    actual fun openUrl(url: String): Boolean = try {
        val context: Context = get()
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        true
    } catch (_: Exception) {
        false
    }
}
