package com.xingheyuzhuan.shiguangschedule

import androidx.core.content.edit

import android.content.Context
import android.content.SharedPreferences
import androidx.work.*
import cn.local.zfjw.schedule.Api
import cn.local.zfjw.schedule.AcademicDataSource
import cn.local.zfjw.schedule.ScheduleData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Best-effort background refresh. Android schedules periodic work; this is not a real-time timer. */
class AcademicSyncWorker(context: Context, parameters: WorkerParameters): CoroutineWorker(context,parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val p=applicationContext.getSharedPreferences("zfjw",0)
        val phone=AcademicDataSource.phone(p)
        if(!AcademicDataSource.configured(applicationContext) || (!phone && android.os.Build.VERSION.SDK_INT>=37 && applicationContext.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK")!=android.content.pm.PackageManager.PERMISSION_GRANTED))return@withContext Result.success()
        if(!BUSY.compareAndSet(false,true))return@withContext Result.success()
        try {
            val source=AcademicDataSource(applicationContext)
            val connection=CampusScheduleSync.connectionStamp(p)
            val failures=mutableListOf<String>()
            for(key in listOf("schedule","today","grades","exams","notices")) {
                try {
                    val previous=if(key=="schedule")CampusScheduleSync.cached(p) else JSONObject()
                    val value=source.get(key,true)
                    saveCurrent(p, key, value, connection)
                    if(key=="schedule")CampusScheduleSync.reconcile(applicationContext,p,value,previous,connection)
                }
                catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
                catch(e:Exception){val message=AcademicDataSource.problem(e,phone);failures.add(message);if(key=="schedule")CampusScheduleSync.status(p,"课表更新暂未完成，原课表已保留 · $message")}
            }
            if(failures.isEmpty())p.edit { remove("background_sync_error").putLong("background_sync_at",System.currentTimeMillis()) }
            else p.edit { putString("background_sync_error",failures.distinct().joinToString("；")) }
            Result.success()
        } finally {BUSY.set(false)}
    }

    companion object {
        val BUSY=AtomicBoolean()
        fun schedule(context: Context) {
            val request=PeriodicWorkRequestBuilder<AcademicSyncWorker>(15,TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("campus-academic-sync",ExistingPeriodicWorkPolicy.KEEP,request)
        }
        fun saveCurrent(p: SharedPreferences, key: String, value: JSONObject, expected: String) {
            synchronized(cn.local.zfjw.schedule.AcademicAccount::class.java) {
                check(CampusScheduleSync.connectionStamp(p) == expected) { "academic_connection_changed" }
                save(p, key, value)
            }
        }

        fun save(p:SharedPreferences,key:String,value:JSONObject) {
            // Only a fresh, identical teaching schedule may reconnect the prior baseline.
            // A cached launch, changed credentials or a different table must not silently adopt it.
            if(key=="schedule" && p.contains("move_pending_connection")) {
                val expected=p.getString("move_pending_connection","")
                val matched=expected==CampusScheduleSync.connectionStamp(p) &&
                    value.optString("sync_source")=="phone_school_direct" &&
                    runCatching { CampusSchedulePolicy.signature(value)==p.getString("campus_schedule_signature_v2","") }.getOrDefault(false)
                p.persistChecked {
                    remove("move_pending_connection")
                    if(matched)putString("campus_schedule_owner",expected)
                }
            }
            val now=System.currentTimeMillis()
            p.persistChecked("cache_write_failed") {
                putString("cache_$key",value.toString()).putLong("saved_$key",now)
                if(key=="grades") {
                    val stats=JSONObject(value.getJSONObject("stats").toString()).put("by_term",value.getJSONArray("by_term"))
                    ScheduleData.validate("gpa",stats)
                    putString("cache_gpa",stats.toString()).putLong("saved_gpa",now)
                }
            }
        }
    }
}
