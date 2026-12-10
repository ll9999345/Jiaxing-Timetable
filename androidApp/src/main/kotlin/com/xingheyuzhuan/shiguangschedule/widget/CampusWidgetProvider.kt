package com.xingheyuzhuan.shiguangschedule.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.widget.RemoteViews
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.xingheyuzhuan.shiguangschedule.widget.compact.CompactNativeProvider
import com.xingheyuzhuan.shiguangschedule.widget.double_days.DoubleDaysNativeProvider
import com.xingheyuzhuan.shiguangschedule.widget.list_vertical.ListVerticalNativeProvider
import com.xingheyuzhuan.shiguangschedule.widget.tiny.TinyNativeProvider

/** Android disables one provider at a time. The periodic jobs serve all four. */
abstract class CampusWidgetProvider : AppWidgetProvider() {
    override fun onEnabled(context: Context) = WorkManagerHelper.schedulePeriodicWork(context)

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        // Repair schedules lost on an older version. KEEP preserves their original cadence.
        WorkManagerHelper.schedulePeriodicWork(context)
        WorkManager.getInstance(context).enqueueUniqueWork(
            "campus.widget.refresh", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WidgetUiUpdateWorker>().build()
        )
    }

    override fun onDisabled(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val providers = listOf(CompactNativeProvider::class.java, DoubleDaysNativeProvider::class.java,
            ListVerticalNativeProvider::class.java, TinyNativeProvider::class.java)
        if (providers.none { manager.getAppWidgetIds(ComponentName(context, it)).isNotEmpty() }) {
            WorkManagerHelper.cancelAllWork(context)
        }
    }
}

fun RemoteViews.courseTint(context: Context, id: Int, light: Int, dark: Int) {
    if (Build.VERSION.SDK_INT >= 31) {
        setColorInt(id, "setColorFilter", light, dark)
    } else {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        setInt(id, "setColorFilter", if (night == Configuration.UI_MODE_NIGHT_YES) dark else light)
    }
}
