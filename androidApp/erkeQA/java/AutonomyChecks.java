package cn.local.jxda.assistant;

import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Regression cases for a frozen service, late replies and the finite scheduled worker. */
final class AutonomyChecks {
    private int count;
    private void check(boolean condition, String failure) { count++; if (!condition) throw new AssertionError(failure); }
    private static void reset(SharedPreferences p) { p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit(); }
    static int run(Context c) throws Exception {
        AutonomyChecks test=new AutonomyChecks();
        MonitorHealth.OutageNotice original=MonitorHealth.networkNotice;
        try { test.health(c); }
        finally { MonitorHealth.networkNotice=original; }
        test.scheduled(c);
        test.concurrent(c);
        return test.count;
    }
    private void health(Context c) throws Exception {
        SharedPreferences p=RecoveryWorker.prefs(c);reset(p);
        NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        AtomicInteger posts=new AtomicInteger(), clears=new AtomicInteger();
        MonitorHealth.networkNotice=new MonitorHealth.OutageNotice() {
            public boolean post(Context ctx,String body) { posts.incrementAndGet();return true; }
            public void clear(Context ctx) { clears.incrementAndGet(); }
        };
        long now=System.currentTimeMillis();
        p.edit().putLong("last_cycle_at",now).putLong("service_pulse_at",now).commit();
        check(MonitorHealth.lastSuccess(p,now)==0,"heartbeat or empty cycle counted as a school read");
        MonitorHealth.failed(c,new SocketTimeoutException("timeout"),5000);
        check(posts.get()==0&&p.getInt("read_failure_count",0)==1,"first timeout posted a user warning");
        MonitorHealth.failed(c,new SocketTimeoutException("timeout"),5000);
        check(p.getInt("read_failure_count",0)==1,"concurrent errors counted twice");
        p.edit().putLong("read_first_failure_at",now-4*60_000L).putLong("read_counted_at",now-20_000L).putInt("read_failure_count",3).commit();
        MonitorHealth.failed(c,new SocketTimeoutException(),5000);
        check(posts.get()==0,"four minutes without data should still recover quietly");
        p.edit().putLong("read_first_failure_at",now-20*60_000L).putLong("read_counted_at",now-20_000L).commit();
        MonitorHealth.failed(c,new SocketTimeoutException(),5000);
        check(p.getBoolean("read_alert_active",false)&&posts.get()==1,"persistent failure had no visible status");
        long warned=p.getLong("last_read_alert_at",0);
        MonitorHealth.failed(c,new SocketTimeoutException(),5000);
        check(warned>0 && warned==p.getLong("last_read_alert_at",0),"one outage posted repeated warnings");
        MonitorHealth.activityRead(c,MonitorHealth.PROBE_READ);
        check(!p.contains("read_failure_kind")&&!p.contains("retry_cycle_at")&&clears.get()==1,"successful activity read left stale warning");
        check(MonitorHealth.serviceStale(p,System.currentTimeMillis()),"probe hid a stalled service");
        check(!MonitorHealth.oldHealthBody("学校需要本人处理登录") && MonitorHealth.oldHealthBody("超过3分钟未成功读取学校活动，正在重试"),
                "migration would remove a login notice or preserve old network warning");
        MonitorHealth.retireLegacyNotice(c);
        MonitorHealth.activityRead(c);check(!MonitorHealth.serviceStale(p,System.currentTimeMillis()),"real service read did not restore service status");
        check(MobileApi.retryAfter("120",now)==120000 && MobileApi.retryAfter("-4",now)==0 && MobileApi.retryAfter("invalid",now)==0,"invalid Retry-After handling");
        long skew=MobileApi.serverSkewMillis;
        try {
            MobileApi.serverSkewMillis=13;
            MobileApi.noteServerTime(now-10000,now,10_000);
            check(MobileApi.serverSkewMillis==13,"stalled HTTP reply changed opening clock");
            MobileApi.noteServerTime(now-100,now,200);
            check(MobileApi.serverSkewMillis==0,"fresh Date sample was dropped");
        } finally { MobileApi.serverSkewMillis=skew; }
        check(!MobileApi.isSessionError("http_403") && !MobileApi.isSessionError("unexpected_school_page")
                && !MobileApi.loginRedirect("https://unrelated.invalid/login") && MobileApi.loginRedirect("https://sso.zjxu.edu.cn/cas/login"),"generic network denial mistaken for expired login");
        check("tls".equals(MonitorHealth.kind(new javax.net.ssl.SSLHandshakeException("connection closed")))
                && "closed".equals(MonitorHealth.kind(new java.io.EOFException())),"closed TLS link shown as a login problem");
        check("certificate".equals(MonitorHealth.kind(new javax.net.ssl.SSLPeerUnverifiedException("invalid peer"))),
                "certificate error was hidden within a generic link error");
        MonitorHealth.failed(c,new MobileApi.RateLimit(120_000),5000);
        check(MonitorHealth.cooldownRemaining(p,System.currentTimeMillis())>110_000,"server retry time ignored");
        MonitorHealth.activityRead(c);check(MonitorHealth.cooldownRemaining(p,System.currentTimeMillis())>110_000,"independent successful read cancelled rate limit");
        nm.cancel(91001);reset(p);
    }

    private static class School extends VerificationRunner.FakePortal {
        int lists, sessions;
        Set<String> registered=new HashSet<>();
        Set<String> inspected=new HashSet<>();
        final Set<String> listIds=new LinkedHashSet<>(Arrays.asList("3016","70","71","72","73","74"));
        boolean breakList;
        School() throws Exception {}
        @Override public boolean loggedIn(){ sessions++; return login; }
        @Override public JSONObject search(String bucket,int page,int size) throws Exception {
            lists++; if (breakList) throw new SocketTimeoutException("timeout");
            JSONArray rows=new JSONArray();for(String id:listIds) rows.put(new JSONObject().put("id",id));
            return new JSONObject().put("data",rows).put("totalPages",2);
        }
        @Override public JSONObject detail(String id) throws Exception {
            inspected.add(id);
            JSONObject e=new JSONObject(ext.toString());JSONObject hd=e.getJSONObject("hd");hd.put("id",id);hd.put("mc","离线验证 "+id);
            hd.put("bmjssj", "2099-01-01 12:00:00");
            if ("71".equals(id)) hd.put("kcyxy","其他学院");
            if ("72".equals(id)) hd.put("hdjj","报名费20元");
            if ("73".equals(id)) hd.put("bmjssj","2000-01-01 12:00:00");
            if ("74".equals(id)) hd.put("zmrs",2).put("hdbmrs",2);
            e.put("sfbm",registered.contains(id));return new JSONObject().put("extend",e);
        }
        @Override public JSONObject enroll(String id) throws Exception {
            submits++;registered.add(id);return new JSONObject().put("code",0);
        }
    }

    private void scheduled(Context c) throws Exception {
        SharedPreferences p=RecoveryWorker.prefs(c);reset(p);
        boolean wasRunning=GrabService.running;
        EnrollmentResults.Local local=EnrollmentResults.local;
        java.util.function.Consumer<Context> starter=RecoveryWorker.serviceStarter;
        AtomicInteger starts=new AtomicInteger();
        try {
            GrabService.running=false;RecoveryWorker.serviceStarter=context->starts.incrementAndGet();
            EnrollmentResults.local=(ctx,id,row)->true;
            GrabLedger ledger=new GrabLedger(p);ledger.exclude("3016");
            p.edit().putBoolean("fgs_timed_out",true).putString("fallback_reason",RecoveryWorker.TIMEOUT).commit();
            School school=new School();school.breakList=true;
            try { RecoveryWorker.runScheduledCheck(c,school,()->false); throw new AssertionError("dropped read error"); }
            catch (SocketTimeoutException expected) { MonitorHealth.failed(c,expected,1000); }
            check(starts.get()==0 && school.submits==0 && !p.contains("last_fallback_at"),"timeout worker attempted foreground or reported a read before data");
            school.breakList=false;
            p.edit().putLong("last_fallback_attempt_at",System.currentTimeMillis()-60_000).commit();
            RecoveryWorker.runScheduledCheck(c,school,()->false);
            check(starts.get()==0 && p.getBoolean("fgs_timed_out",false) && p.getLong("last_fallback_at",0)>0,"periodic worker bypassed OS timeout or did not read activities");
            check(school.registered.equals(Collections.singleton("70")) && school.submits==1,"fallback bypassed eligibility, fee, deadline or capacity checks");
            check(!school.inspected.contains("3016") && ledger.excluded("3016")&&ledger.ids("booked_ids").contains("70"),"opt-out lost or successful booking not confirmed");
            check(!p.contains("read_failure_kind")&&p.contains("scheduled_pass_at"),"returning data did not recover after timeout");
            int lists=school.lists;RecoveryWorker.runScheduledCheck(c,school,()->false);
            check(lists==school.lists,"overlapping worker reran the same pass");
            school.registered.remove("70");p.edit().remove("last_fallback_attempt_at").commit();
            RecoveryWorker.runScheduledCheck(c,school,()->false);
            check(school.submits==1 && ledger.excluded("70"),"manual school cancellation was re-enrolled by scheduled work");
            p.edit().putBoolean("watch_only",true).putStringSet("watch_ids",new HashSet<>(Arrays.asList("71","3016"))).remove("last_fallback_attempt_at").commit();
            lists=school.lists;RecoveryWorker.runScheduledCheck(c,school,()->false);
            check(lists==school.lists && school.submits==1,"scheduled pass ignored watch-only mode");
            p.edit().putBoolean("auto_revive",false).remove("last_fallback_attempt_at").commit();
            int sessions=school.sessions;RecoveryWorker.runScheduledCheck(c,school,()->false);
            check(sessions==school.sessions,"periodic worker resumed a saved pause");
            reset(p);school=new School();school.login=false;
            try { new ScheduledActivities(c,school,()->true).run(false); throw new AssertionError("accepted invalid session"); }
            catch(IOException e) { check("session_expired".equals(e.getMessage())&&school.submits==0&&school.lists==0,"failed login submitted or scanned"); }
            reset(p);school=new School();school.listIds.clear();school.listIds.add("70");
            GrabService.running=true;
            p.edit().putLong("service_started_at",System.currentTimeMillis()-600_000).commit();
            RecoveryWorker.runScheduledCheck(c,school,()->false);
            check(MonitorHealth.periodicMode(p,System.currentTimeMillis()),"scheduled takeover shown as continuous");
            check(school.submits==1&&p.contains(MonitorHealth.PROBE_READ)&&p.contains(MonitorHealth.PERIODIC_READ)&&!p.contains(MonitorHealth.SERVICE_READ),
                    "frozen but nominally running service was never covered or reported false recovery");
            MonitorHealth.activityRead(c);sessions=school.sessions;RecoveryWorker.runScheduledCheck(c,school,()->false);
            check(school.sessions==sessions && school.submits==1 && !MonitorHealth.periodicMode(p,System.currentTimeMillis()),"scheduled probe competed with a healthy service");
            reset(p);p.edit().putLong("platform_retry_after",System.currentTimeMillis()+100_000).commit();
            school=new School();RecoveryWorker.runScheduledCheck(c,school,()->false);
            check(school.sessions==0 && school.lists==0,"recovery sent requests during platform cooldown");
            reset(p);GrabService.running=false;
            School wrong=new School(){
                @Override public JSONObject detail(String id)throws Exception {
                    JSONObject d=super.detail(id); d.getJSONObject("extend").getJSONObject("hd").put("id","999");return d;
                }
            };
            new ScheduledActivities(c,wrong,()->true).run(false);
            check(wrong.submits==0,"wrong activity detail proceeded to enrollment");
            reset(p);check(!ScheduledActivities.budget(c,()->true,true).getAsBoolean(),"stopped worker kept checking");
        } finally {
            GrabService.running=wasRunning;EnrollmentResults.local=local;RecoveryWorker.serviceStarter=starter;
            reset(p);MonitorHealth.clearModeNotice(c);
        }
    }

    private void concurrent(Context c) throws Exception {
        SharedPreferences p=RecoveryWorker.prefs(c);reset(p);
        CountDownLatch waiting=new CountDownLatch(1),release=new CountDownLatch(1);
        School school=new School(){
            @Override public JSONObject detail(String id)throws Exception {
                waiting.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new IOException("timeout");return super.detail(id);
            }
        };
        ActivityInspector first=new ActivityInspector(c,school,new HashMap<>(),()->true,()->{},(a,b)->{},()->{},MonitorHealth.SERVICE_READ);
        ActivityInspector second=new ActivityInspector(c,school,new HashMap<>(),()->true,()->{},(a,b)->{},()->{},MonitorHealth.PERIODIC_READ);
        ExecutorService pool=Executors.newSingleThreadExecutor();
        EnrollmentResults.Local old=EnrollmentResults.local;EnrollmentResults.local=(ctx,id,r)->true;
        try {
            Future<?> f=pool.submit(()->{first.inspect("75");return null;});
            check(waiting.await(3,TimeUnit.SECONDS),"first check failed to start");
            second.inspect("75");check(school.submits==0,"restored service competed with a scheduled check");
            release.countDown();f.get(5,TimeUnit.SECONDS);second.inspect("75");
            check(school.submits==1&&new GrabLedger(p).ids("booked_ids").contains("75"),"duplicate submission after a service thaw");
            GrabLedger ledger=new GrabLedger(p);
            check(ledger.claim("80"),"uncertain test setup");ledger.uncertain("80");
            long at=p.getLong("submit_started_80",0);
            check(RecoveryWorker.enabled(c) && !ledger.allowVerifiedRetry("80",at+1) && !ledger.state("80").isEmpty(),
                    "newer submission was unlocked or helper globally paused");
            ledger.exclude("80");check(!ledger.allowVerifiedRetry("80",at) && RecoveryWorker.enabled(c),"manual review cleared a permanent opt-out");
        } finally {release.countDown();pool.shutdownNow();EnrollmentResults.local=old;reset(p);}
    }
}

