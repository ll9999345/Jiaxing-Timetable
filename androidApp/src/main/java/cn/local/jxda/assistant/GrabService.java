package cn.local.jxda.assistant;

import android.app.*;
import android.content.*;
import android.os.*;
import org.json.*;
import java.util.*;

/** One serial owner for scanning, scheduled openings, watch IDs and submission. */
public class GrabService extends Service {
    static final String CHANNEL_INFO = "grab_info", CHANNEL_ALERT = "grab_alert", CHANNEL_QUIET = "grab_quiet";
    static final long HEARTBEAT_INTERVAL_MS = 6 * 3600_000L;
    static final long OPENING_PRIORITY_MS = 45_000;
    static volatile boolean running;
    static volatile GrabService current;
    static volatile String status = "未启动";
    volatile boolean stop;
    Thread worker;
    PowerManager.WakeLock monitorWakeLock;
    long wakeLockRenewAt;
    long notificationRefreshAt;
    interface Portal {
        boolean loggedIn() throws Exception;
        JSONObject search(String status, int page, int size) throws Exception;
        JSONObject detail(String id) throws Exception;
        JSONObject enroll(String id) throws Exception;
    }
    static Portal school(Context context) {
        return new Portal() {
            public boolean loggedIn() throws Exception { return MobileApi.loggedIn(context); }
            public JSONObject search(String status, int page, int size) throws Exception { return MobileApi.search(context, status, page, size); }
            public JSONObject detail(String id) throws Exception { return MobileApi.detail(context, id); }
            public JSONObject enroll(String id) throws Exception { if(!RecoveryWorker.enabled(context))throw new java.io.IOException("paused"); return MobileApi.enroll(context, id); }
        };
    }
    Portal api = school(this);
    private ActivityInspector inspector;
    SharedPreferences prefs;
    GrabLedger ledger;
    volatile long nextScan;
    volatile boolean sessionRefreshed;
    long nextPreheat, nextKeyword, nextReconcile;
    android.net.ConnectivityManager.NetworkCallback networkCallback;
    final Map<String, Long> pendingOpen = new HashMap<>();

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        prefs = getSharedPreferences(ErkeReader.PREF, MODE_PRIVATE);
        ledger = new GrabLedger(prefs);
        if (intent != null && "STOP".equals(intent.getAction())) {
            RecoveryWorker.pause(this); stopSelf(); return START_NOT_STICKY;
        }
        if (!RecoveryWorker.enabled(this)) { stopSelf(); return START_NOT_STICKY; }
        NotificationManager nm = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL_INFO, "自动报名状态", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CHANNEL_ALERT, "报名提醒", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel(CHANNEL_QUIET, "后台状态与恢复提醒", NotificationManager.IMPORTANCE_LOW));
        PendingIntent pause = PendingIntent.getService(this, 91, new Intent(this, GrabService.class).setAction("STOP"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            startForeground(74100, new Notification.Builder(this, CHANNEL_INFO)
                    .setSmallIcon(ActivityNotice.ICON).setContentTitle("二课 · 正在准备检查")
                    .setContentIntent(PendingIntent.getActivity(this,74100,ErkeHost.open(this),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
                    .setContentText("点开查看报名进度").setOnlyAlertOnce(true)
                    .addAction(new Notification.Action.Builder(null, "暂停监视", pause).build()).setOngoing(true).build());
        } catch (RuntimeException blocked) {
            prefs.edit().putString("grab_status", "系统限制后台启动，请打开应用恢复").apply();
            RecoveryWorker.scheduleLimited(this, RecoveryWorker.START_BLOCKED);
            stopSelf(); return START_NOT_STICKY;
        }
        if (worker != null && worker.isAlive()) return START_STICKY;
        if (current != null && current != this && current.worker != null && current.worker.isAlive()) {
            stopSelf(); return START_NOT_STICKY;
        }
        MonitorHealth.retireLegacyNotice(this);
        retireClosedWatches(prefs);
        current = this; running = true; stop = false;
        try { cn.local.zfjw.schedule.CourseJobs.INSTANCE.erkeState(this,true); } catch (RuntimeException ignored) {}
        prefs.edit().remove("fallback_reason").apply();
        MonitorHealth.clearModeNotice(this);
        PowerManager power = (PowerManager)getSystemService(POWER_SERVICE);
        monitorWakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, getPackageName() + ":activity-watch");
        monitorWakeLock.setReferenceCounted(false);
        refreshWakeLock();
        prefs.edit().putLong("service_started_at", System.currentTimeMillis()).remove("service_start_requested_at").apply();
        ReviveReceiver.pulse(this, true);
        RecoveryWorker.schedule(this);
        EnrollmentResults.migrate(this);
        if(networkCallback==null) {
            networkCallback=new android.net.ConnectivityManager.NetworkCallback(){
                private android.net.Network validated;
                @Override public void onAvailable(android.net.Network network) { sessionUpdated(); }
                @Override public void onCapabilitiesChanged(android.net.Network network, android.net.NetworkCapabilities capabilities) {
                    if (capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        if (!network.equals(validated)) { validated=network; sessionUpdated(); }
                    } else if (network.equals(validated)) validated=null;
                }
                @Override public void onLost(android.net.Network network) { if (network.equals(validated)) validated=null; }
            };
            ((android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(networkCallback);
        }
        for (String key : prefs.getAll().keySet()) if (key.startsWith("pending_")) {
            try {
                if(ledger.excluded(key.substring(8)) || ledger.ids("closed_ids").contains(key.substring(8))){clearPending(key.substring(8));continue;}
                JSONObject value = new JSONObject(prefs.getString(key, "{}"));
                long begin = value.optLong("begin");
                if (begin > 0) {pendingOpen.put(key.substring(8), begin);ReviveReceiver.scheduleOpening(this,key.substring(8),begin);}
            } catch (Exception ignored) { }
        }
        worker = new Thread(this::loop, "grab-loop"); worker.start();
        return START_STICKY;
    }

    boolean active() { return !stop && RecoveryWorker.enabled(this); }
    static void sessionUpdated() {
        GrabService service = current;
        if (service == null || !service.active()) return;
        service.sessionRefreshed = true;
        service.nextScan = 0;
    }
    void loop() {
        int failures = 0;
        boolean checkSession = true;
        try {
            while (active()) {
                EnrollmentResults.pump(this);
                PreheatWatch.pump(this);
                if (sessionRefreshed) { sessionRefreshed = false; nextScan = 0; checkSession = true; }
                refreshWakeLock();
                ReviveReceiver.pulse(this, false);
                long wait = 1000;
                try {
                    long now = SystemClock.elapsedRealtime();
                    long cooldown = MonitorHealth.cooldownRemaining(prefs, System.currentTimeMillis());
                    if (cooldown > 0) { sleepWhileActive(Math.min(cooldown, 30_000L)); continue; }
                    // Leave the last 45 seconds free of bulk searches and extra
                    // session probes. The detail/submit path still validates auth.
                    if(openingSoon(OPENING_PRIORITY_MS)) {priorityChecks();sleepWhileActive(200);continue;}
                    boolean due = pendingOpen.values().stream().anyMatch(t -> t <= MobileApi.serverNow());
                    if (now >= nextScan || due) {
                        if (checkSession || !prefs.getBoolean("session_valid", false) ||
                                System.currentTimeMillis() - prefs.getLong("session_verified_at", 0) >= 300_000L) {
                            if (!api.loggedIn()) throw new java.io.IOException("session_expired");
                            prefs.edit().putLong("session_verified_at", System.currentTimeMillis()).putBoolean("session_valid", true).apply();
                            checkSession = false;
                        }
                        priorityChecks();
                        if (now >= nextReconcile && !openingSoon(OPENING_PRIORITY_MS)) {
                            nextReconcile = now + 300_000;
                            reconcile();
                        }
                        if (!prefs.getBoolean("watch_only", false) && now >= nextPreheat) {
                            cycle(); scan("1", Integer.MAX_VALUE);
                            // The school's open/preheat buckets omit some real open activities.
                            // Always inspect the front of the full list and rotate older pages.
                            discoverPage(1);discoverPage(2);
                            nextPreheat = now + 15_000;
                            prefs.edit().putLong("discovery_success_at",System.currentTimeMillis())
                                    .putString("discovery_status","新活动快速扫描正常；预热全分页＋完整列表持续扫描").apply();
                        }
                        if(!prefs.getBoolean("watch_only",false))fullScanStep();
                        if (!prefs.getBoolean("watch_only", false) && now >= nextKeyword) {
                            nextKeyword = now + 300_000;
                            discoverKeywords();
                        }
                        if(!active())break;
                        remindBooked(); ActivityPoints.fillMissing(this); heartbeat(); failures = 0;
                        status = "最近检查 " + new java.text.SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date())
                                + " · 已确认报名 " + ledger.ids("booked_ids").size() + " 条";
                        prefs.edit().putString("grab_status", status).putLong("last_cycle_at", System.currentTimeMillis()).apply();
                        // Only a real read clears a data outage; an idle cycle may have no school data.
                    }
                } catch (Exception error) {
                    String reason = String.valueOf(error.getMessage());
                    wait = GrabPolicy.failureDelay(++failures, "rate_limited".equals(reason));
                    status = MonitorHealth.problem(error);
                    if (MobileApi.isSessionError(reason)) {
                        status = "会话失效，正在尝试自动续登";
                        prefs.edit().putBoolean("session_valid", false).apply();
                        RecoveryWorker.refreshSession(this);
                    } else {
                        MonitorHealth.failed(this, error, wait);
                    }
                    prefs.edit().putString("grab_status", status).apply();
                }
                sleepWhileActive(wait);
            }
        } finally {
            if (current == this) {
                running = false; current = null;
                if (!prefs.getBoolean("auto_revive", false)) prefs.edit().putString("grab_status", "已暂停；点击开始才会恢复").apply();
                releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
            }
        }
    }

    void sleepWhileActive(long delay) {
        long until = SystemClock.elapsedRealtime() + delay;
        while (active() && !sessionRefreshed && SystemClock.elapsedRealtime() < until) {
            refreshWakeLock();
            ReviveReceiver.pulse(this, false);
            try { Thread.sleep(Math.min(500, Math.max(1, until - SystemClock.elapsedRealtime()))); }
            catch (InterruptedException ignored) { return; }
        }
    }

    boolean openingSoon(long lead) {
        long now=MobileApi.serverNow();
        return pendingOpen.values().stream().anyMatch(t->t<=now+lead);
    }
    void cycle() throws Exception { if (!prefs.getBoolean("watch_only", false)) scan("2", Integer.MAX_VALUE); }
    void priorityChecks() throws Exception {
        long now=MobileApi.serverNow();
        List<String> due=new ArrayList<>(pendingOpen.keySet());due.sort(Comparator.comparingLong(pendingOpen::get));
        for(String id:due)if(active()&&pendingOpen.containsKey(id)&&pendingOpen.get(id)<=now)inspect(id);
        if(openingSoon(OPENING_PRIORITY_MS))return;
        long elapsed = SystemClock.elapsedRealtime();
        if(elapsed<nextScan)return;
        nextScan=elapsed+5_000;
        Set<String> watches=ledger.ids("watch_ids");
        if(!prefs.getBoolean("watch_only",false)){watches.addAll(ledger.ids("keyword_ids"));watches.addAll(ledger.ids("auto_watch_ids"));}
        for(String id:watches){
            if(!active()||openingSoon(OPENING_PRIORITY_MS))break;
            Long opening=pendingOpen.get(id);
            if(opening!=null&&opening>now+120_000&&System.currentTimeMillis()-prefs.getLong("activity_checked_"+id,0)<300_000)continue;
            inspect(id);
        }
    }
    void fullScanStep() throws Exception {
        if(!active()||prefs.getBoolean("watch_only",false)||System.currentTimeMillis()<prefs.getLong("full_scan_next_at",0))return;
        int page=Math.max(1,prefs.getInt("full_scan_page",1));
        for(int batch=0;batch<3&&active()&&!openingSoon(OPENING_PRIORITY_MS);batch++) {
            int pages=discoverPage(page);if(pages<0)return;
            prefs.edit().putInt("full_scan_pages",pages).putInt("full_scan_last_page",page).putLong("full_scan_progress_at",System.currentTimeMillis()).apply();
            if(page>=pages) {
                prefs.edit().putInt("full_scan_page",1).putLong("full_scan_completed_at",System.currentTimeMillis())
                        .putLong("full_scan_next_at",System.currentTimeMillis()+300_000).apply();return;
            }
            prefs.edit().putInt("full_scan_page",++page).apply();
        }
    }
    int discoverPage(int page) throws Exception {
        if(!active()||prefs.getBoolean("watch_only",false))return 0;
        if(openingSoon(OPENING_PRIORITY_MS))return -1;
        JSONObject data=api.search("5",page,50);
        JSONArray rows=data.optJSONArray("data");
        if(rows==null)throw new java.io.IOException("invalid_search_payload");
        MonitorHealth.activityRead(this);
        for(int i=0;i<rows.length()&&active();i++) {
            priorityChecks();
            if(openingSoon(OPENING_PRIORITY_MS))return -1;
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String id=row.optString("id");if(!id.matches("\\d{1,9}"))continue;
            long end=parseIso(row.optString("bmjssj")),activityEnd=parseIso(row.optString("hdjssj"));
            if(end>0&&end<MobileApi.serverNow()&&!Boolean.TRUE.equals(GrabPolicy.enrolled(row.opt("sfbm"))))continue;
            if(activityEnd>0&&activityEnd<MobileApi.serverNow())continue;
            if(!row.isNull("flmc"))prefs.edit().putString("category_"+id,row.optString("flmc")).apply();
            applyListHint(row,id);
            inspect(id);
        }
        return active()?Math.max(1,data.optInt("totalPages",1)):-1;
    }
    void scan(String bucket, int limitPages) throws Exception {
        int pages = 1;
        for (int page = 1; page <= pages && page <= limitPages && active(); page++) {
            if(openingSoon(OPENING_PRIORITY_MS))return;
            JSONObject payload = api.search( bucket, page, 20);
            pages = Math.max(1, payload.optInt("totalPages", 1));
            JSONArray rows = payload.optJSONArray("data");
            if (rows == null) throw new java.io.IOException("invalid_search_payload");
            MonitorHealth.activityRead(this);
            for (int i = 0; i < rows.length() && active(); i++) {
                priorityChecks();
                if(openingSoon(OPENING_PRIORITY_MS))return;
                JSONObject row = rows.optJSONObject(i);
                if (row != null) {
                    String eventId = row.optString("id", "");
                    if (!row.isNull("flmc")) prefs.edit().putString("category_" + eventId, row.optString("flmc")).apply();
                    applyListHint(row,eventId);
                    inspect(eventId);
                }
            }
        }
    }

    void discoverKeywords() throws Exception {
        String keywords = prefs.getString("watch_keywords", "");
        if (keywords.trim().isEmpty()) return;
        int page = Math.max(1, prefs.getInt("keyword_page", 1)), pages = page;
        Set<String> matched = ledger.ids("keyword_ids");
        for (int count = 0; count < 10 && active(); count++, page++) {
            priorityChecks();
            if(openingSoon(OPENING_PRIORITY_MS))break;
            JSONObject data = api.search( "5", page, 20);
            pages = Math.max(1, data.optInt("totalPages", 1));
            JSONArray rows = data.optJSONArray("data");
            if (rows == null) throw new java.io.IOException("invalid_search_payload");
            MonitorHealth.activityRead(this);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String id = row.optString("id", "");
                long end = parseIso(row.optString("bmjssj"));
                if ((end > 0 && end <= MobileApi.serverNow()) || ledger.ids("closed_ids").contains(id)) { matched.remove(id); continue; }
                if (id.matches("\\d{1,9}") && GrabPolicy.matches(row.optString("mc"), keywords) && matched.size() < 500)
                    matched.add(id);
            }
            if (page >= pages) { page = 0; break; }
        }
        prefs.edit().putStringSet("keyword_ids", matched).putInt("keyword_page", page == 0 ? 1 : page)
                .putString("keyword_status", "已发现 " + matched.size() + " 条；下批第 " + (page == 0 ? 1 : page) + "/" + pages + " 页").apply();
    }

    private ActivityInspector inspector() {
        if (inspector == null) {
            inspector = new ActivityInspector(this, api, pendingOpen, this::active,
                    () -> { if (monitorWakeLock != null) ReviveReceiver.pulse(this, false); },
                    this::alert, () -> sleepWhileActive(900), MonitorHealth.SERVICE_READ);
        }
        return inspector;
    }
    void inspect(String id) throws Exception { inspector().inspect(id); }
    void applyListHint(JSONObject row, String id) { inspector().applyListHint(row,id); }
    void clearPending(String id) { inspector().clearPending(id); }

    static void retireClosedWatches(SharedPreferences prefs) {
        GrabLedger ledger=new GrabLedger(prefs);
        for(String id:ledger.ids("watch_ids")) {
            String state=prefs.getString("activity_status_"+id,"");
            if(state.startsWith("报名已截止")||state.startsWith("活动已结束"))
                ledger.closed(id,"报名已截止，已停止检查");
        }
    }
    void reconcile() throws Exception {
        for (String id : ledger.ids("booked_ids")) {
            if (!active()) return;
            priorityChecks();
            if (openingSoon(OPENING_PRIORITY_MS)) return;
            inspector().reconcileBooked(id);
        }
        for (String key : prefs.getAll().keySet()) if (key.startsWith("attempt_") && active()) inspect(key.substring(8));
    }
    static long parseIso(String value) { return GrabPolicy.parseTime(value); }
    void remindBooked() { ActivityNotice.upcoming(this); }
    void heartbeat() {
        if(!prefs.getBoolean("heartbeat_alert",false))return;
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("last_heartbeat_at", 0) < HEARTBEAT_INTERVAL_MS) return;
        prefs.edit().putLong("last_heartbeat_at", now).apply();
        alert("二课巡检摘要",MonitorHealth.detail(this,now)+" · 已报 "+ledger.ids("booked_ids").size()+" 项，待开放 "+pendingOpen.size()+" 项");
    }
    void alert(String title, String body) { Alerts.send(this, title, body, body.hashCode()); }
    void refreshWakeLock() {
        if (monitorWakeLock != null && active() && SystemClock.elapsedRealtime() >= wakeLockRenewAt) {
            // Bound each lease; onTimeout still obeys Android's foreground-service budget.
            monitorWakeLock.acquire(3600_000L);
            wakeLockRenewAt = SystemClock.elapsedRealtime() + 1800_000L;
        }
        if(monitorWakeLock!=null&&active()&&SystemClock.elapsedRealtime()>=notificationRefreshAt) {
            notificationRefreshAt=SystemClock.elapsedRealtime()+15_000;
            long now=System.currentTimeMillis();
            long last=MonitorHealth.lastSuccess(prefs,now);
            String state="二课 · "+MonitorHealth.state(this,true,now);
            String detail=MonitorHealth.detail(this,now);
            String hint=last>0?"距上次读取":"等待首次读取";
            PendingIntent open=PendingIntent.getActivity(this,74100,ErkeHost.open(this),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent pause=PendingIntent.getService(this,91,new Intent(this,GrabService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(74100,new Notification.Builder(this,CHANNEL_INFO)
                    .setSmallIcon(ActivityNotice.ICON).setContentTitle(state).setColor(0xff5263c8)
                    .setSubText(hint).setShowWhen(last>0).setWhen(last).setUsesChronometer(last>0)
                    .setContentText(detail).setStyle(new Notification.BigTextStyle().bigText(detail+
                        "\n待开放 "+pendingOpen.size()+" 项  ·  已报 "+ledger.ids("booked_ids").size()+" 项"))
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setContentIntent(open).addAction(new Notification.Action.Builder(null,"暂停监视",pause).build()).setOngoing(true).setOnlyAlertOnce(true).build());
        }
    }
    void releaseWakeLock() { if (monitorWakeLock != null && monitorWakeLock.isHeld()) monitorWakeLock.release(); }
    @Override public void onTaskRemoved(Intent rootIntent) {
        if (RecoveryWorker.enabled(this)) RecoveryWorker.recover(this);
        super.onTaskRemoved(rootIntent);
    }
    @Override public void onTimeout(int startId, int fgsType) {
        stop = true;
        if (worker != null) worker.interrupt();
        prefs.edit().putBoolean("fgs_timed_out", true).putString("grab_status", "已切换为系统定时巡检").apply();
        ReviveReceiver.cancelHealth(this);
        RecoveryWorker.scheduleLimited(this, RecoveryWorker.TIMEOUT);
        releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
    }
    @Override public void onDestroy() {
        if(networkCallback!=null) {
            try{((android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(networkCallback);}catch(RuntimeException ignored){}
            networkCallback=null;
        }
        stop = true; if (worker != null) worker.interrupt();
        if (current == this) { running = false; if (worker == null || !worker.isAlive()) current = null; }
        releaseWakeLock();
        if (RecoveryWorker.enabled(this) && !prefs.getBoolean("fgs_timed_out", false)) RecoveryWorker.recover(this);
        if (current == this || current == null) {
            try { cn.local.zfjw.schedule.CourseJobs.INSTANCE.erkeState(this,false); } catch (RuntimeException ignored) {}
        }
        super.onDestroy();
    }
}
