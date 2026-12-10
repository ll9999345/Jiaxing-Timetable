package cn.local.jxda.assistant;

import android.app.*;
import android.content.*;
import android.net.Uri;

/** Opening and missed-heartbeat alarms survive ordinary process death. */
public final class ReviveReceiver extends BroadcastReceiver {
    static final int REQUEST_KEEPALIVE = 74121;
    static final String HEALTH = "cn.local.jxda.assistant.HEALTH";
    static final long HEALTH_TIMEOUT_MS = 120_000;
    static PendingIntent health(Context c, int flags) {
        return PendingIntent.getBroadcast(c, 74123, new Intent(c, ReviveReceiver.class)
                .setAction(HEALTH).setData(Uri.parse("jxda://health")), flags | PendingIntent.FLAG_IMMUTABLE);
    }
    static void pulse(Context c, boolean force) {
        android.content.SharedPreferences p = RecoveryWorker.prefs(c);
        if (!RecoveryWorker.enabled(c) || p.getBoolean("fgs_timed_out", false)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        long previous = p.getLong("service_pulse_elapsed", 0);
        if (!force && now >= previous && now - previous < 30_000) return;
        p.edit().putLong("service_pulse_elapsed", now).putLong("service_pulse_at", System.currentTimeMillis()).apply();
        AlarmManager alarms = (AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent fire = health(c, PendingIntent.FLAG_UPDATE_CURRENT);
        long at = now + HEALTH_TIMEOUT_MS;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) throw new SecurityException();
            // This is the user's explicit missed-monitor reminder. ColorOS deferred
            // ordinary exact alarms in the screen-off process-death test.
            PendingIntent show = PendingIntent.getActivity(c, 74123, ErkeHost.open(c),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(System.currentTimeMillis() + HEALTH_TIMEOUT_MS, show), fire);
            p.edit().putString("alarm_status", "系统中断提醒已安排：约2分钟无心跳时检查；状态栏可能显示下一次提醒时间").apply();
        } catch (SecurityException blocked) {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, fire);
            p.edit().putString("alarm_status", "精确闹钟未授权；中断提醒可能明显延迟").apply();
        }
    }
    static PendingIntent opening(Context c, String id, int flags) {
        return PendingIntent.getBroadcast(c, 74122, new Intent(c, ReviveReceiver.class)
                .setData(Uri.parse("jxda://opening/" + id)).putExtra("event", id), flags | PendingIntent.FLAG_IMMUTABLE);
    }
    // ColorOS can freeze the monitor again between preparation and the opening.
    // Keep a separate, cancellable wake-up. Only the normal inspector may submit.
    static PendingIntent atOpening(Context c,String id,int flags) {
        return PendingIntent.getBroadcast(c,74124,new Intent(c,ReviveReceiver.class)
            .setData(Uri.parse("jxda://start/"+id)).putExtra("event",id),flags|PendingIntent.FLAG_IMMUTABLE);
    }
    @Override public void onReceive(Context c, Intent intent) {
        if (!RecoveryWorker.enabled(c)) return;
        if (intent != null && intent.hasExtra("event") && new GrabLedger(RecoveryWorker.prefs(c)).excluded(intent.getStringExtra("event"))) return;
        boolean openingNow=intent!=null && intent.getData()!=null && "start".equals(intent.getData().getHost());
        if(openingNow){
            String id=intent.getStringExtra("event");
            if(id==null || !RecoveryWorker.prefs(c).contains("pending_"+id))return;
            GrabService.sessionUpdated();
        }
        if (intent != null && HEALTH.equals(intent.getAction())) {
            android.content.SharedPreferences p = RecoveryWorker.prefs(c);
            if (p.getBoolean("fgs_timed_out", false)) return;
            long age = android.os.SystemClock.elapsedRealtime() - p.getLong("service_pulse_elapsed", 0);
            if (age >= 0 && age < HEALTH_TIMEOUT_MS) return;
            p.edit().putLong("watchdog_fired_at", System.currentTimeMillis()).apply();
            // A delayed heartbeat alone cannot tell whether a restart will fail.
            // start() reports actual system limits and the worker verifies school reads.
            p.edit().putBoolean("health_recovery_pending", true).putString("recovery_status", "收到心跳超时提醒，正在复查监视服务").apply();
        }
        if (intent != null && intent.getData() != null) RecoveryWorker.start(c, false);
        if(openingNow && !GrabService.running)RecoveryWorker.openingCheck(c);
        RecoveryWorker.recover(c);
    }
    static void scheduleKeepAlive(Context c) { RecoveryWorker.schedule(c); }
    static void scheduleOpening(Context c, String id, long begin) {
        if (!RecoveryWorker.enabled(c)) return;
        AlarmManager alarms = (AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        long now=System.currentTimeMillis(),start=begin-MobileApi.serverSkewMillis;
        PendingIntent show=PendingIntent.getActivity(c,74122,ErkeHost.open(c),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        // A service restored inside the two-minute window is already preparing.
        cancel(alarms,opening(c,id,PendingIntent.FLAG_NO_CREATE));
        cancel(alarms,atOpening(c,id,PendingIntent.FLAG_NO_CREATE));
        if(start-now>120_000)arm(c,alarms,start-120_000,show,opening(c,id,PendingIntent.FLAG_UPDATE_CURRENT));
        if(start>now)arm(c,alarms,start,show,atOpening(c,id,PendingIntent.FLAG_UPDATE_CURRENT));
    }
    private static void cancel(AlarmManager alarms,PendingIntent intent){
        if(intent!=null){alarms.cancel(intent);intent.cancel();}
    }
    private static void arm(Context c,AlarmManager alarms,long at,PendingIntent show,PendingIntent fire){
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) throw new SecurityException();
            alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), fire);
        } catch (SecurityException e) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire);
            RecoveryWorker.prefs(c).edit().putString("alarm_status", "精确闹钟未授权；唤醒可能延迟").apply();
        }
    }
    static void cancelOpening(Context c, String id) {
        AlarmManager alarms = (AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        cancel(alarms,atOpening(c,id,PendingIntent.FLAG_NO_CREATE));
        PendingIntent p = opening(c, id, PendingIntent.FLAG_NO_CREATE);
        if (p != null) { alarms.cancel(p); p.cancel(); }
        // Cancel the legacy hash-based alarm too when upgrading.
        PendingIntent old = PendingIntent.getBroadcast(c, 74122 + Math.abs(id.hashCode() % 1000), new Intent(c, ReviveReceiver.class), PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (old != null) { alarms.cancel(old); old.cancel(); }
    }
    static void cancelAll(Context c) {
        cancelHealth(c);
        for (String key : RecoveryWorker.prefs(c).getAll().keySet()) if (key.startsWith("pending_")) cancelOpening(c, key.substring(8));
        PendingIntent old = PendingIntent.getBroadcast(c, REQUEST_KEEPALIVE, new Intent(c, ReviveReceiver.class), PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (old != null) { ((AlarmManager)c.getSystemService(Context.ALARM_SERVICE)).cancel(old); old.cancel(); }
    }
    static void cancelHealth(Context c) {
        PendingIntent warning = health(c, PendingIntent.FLAG_NO_CREATE);
        if (warning != null) { ((AlarmManager)c.getSystemService(Context.ALARM_SERVICE)).cancel(warning); warning.cancel(); }
    }
}
