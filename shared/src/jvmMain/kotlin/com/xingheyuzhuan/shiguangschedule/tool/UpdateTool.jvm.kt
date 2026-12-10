package com.xingheyuzhuan.shiguangschedule.tool

/** Desktop builds do not offer Android package installation. */
actual object PlatformUpdateStrategy {
    actual val isUpdateSupported: Boolean = false
    actual fun openUrl(url: String): Boolean = false
}
