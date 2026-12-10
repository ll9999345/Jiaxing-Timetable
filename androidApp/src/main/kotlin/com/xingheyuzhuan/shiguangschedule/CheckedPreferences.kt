package com.xingheyuzhuan.shiguangschedule

import android.content.SharedPreferences

/** Use only where a later operation depends on the write reaching disk.
 * androidx.core.edit discards the Boolean returned by commit even with commit=true. */
internal inline fun SharedPreferences.persistChecked(
    message: String = "无法保存数据，请检查手机存储",
    update: SharedPreferences.Editor.() -> Unit
) {
    val changes = edit()
    changes.update()
    check(changes.commit()) { message }
}
