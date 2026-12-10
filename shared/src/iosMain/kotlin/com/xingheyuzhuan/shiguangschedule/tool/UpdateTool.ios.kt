package com.xingheyuzhuan.shiguangschedule.tool

/** iOS 不提供 Android APK 的应用内更新入口。 */
actual object PlatformUpdateStrategy {
    actual val isUpdateSupported: Boolean = false

    actual fun openUrl(url: String): Boolean = false
}
