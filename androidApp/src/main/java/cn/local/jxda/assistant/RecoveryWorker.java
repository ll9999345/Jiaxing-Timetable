package cn.local.jxda.assistant;

import android.app.*;
import android.content.*;
import android.os.Build;
import androidx.work.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Deferrable health work, never a way around Android's foreground-service restrictions. */
public final class RecoveryWorker extends Worker {
    static final String PERIODIC = "grab-health", RETRY = "grab-recovery";
    private static final AtomicBoolean CHECKING = new AtomicBoolean();
    static final String START_BLOCKED = "系统暂不允许连续监视";
    static final String TIMEOUT = "本轮连续监视已达到系统时限";
    static final AtomicBoolean LOGIN = new AtomicBoolean();
    interface SessionLogin { void attempt(Context c,String user,String password,CasAutoLogin.Done done); }
    interface SessionWait { void schedule(long delay,Runnable action); }
    interface SessionAlert { void show(Context c,String message); }
    static SessionLogin sessionLogin=(c,user,password,done)->CasAutoLogin.attempt(c,user,password,prefs(c).getBoolean("verify_saved_login",false),done);
    static SessionWait sessionWait=(delay,action)->new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(action,delay);
    static SessionAlert sessionAlert=RecoveryWorker::attention;
    static java.util.function.Consumer<Context> serviceStarter=c->c.startForegroundService(new Intent(c,GrabService.class));
    public RecoveryWorker(Context c, WorkerParameters p) { super(c, p); }
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(ErkeReader.PREF, Context.MODE_PRIVATE); }
    // The retired package can be re-enabled from Android settings. Never run two submitters.
    static boolean legacyActive(Context c) {
        if (c.getPackageName().endsWith(".qa")) return false;
        try { return c.getPackageManager().getApplicationInfo("cn.local.jxda.assistant",
                android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS).enabled; }
        catch (android.content.pm.PackageManager.NameNotFoundException absent) { return false; }
    }
    static boolean enabled(Context c) { return !legacyActive(c) && prefs(c).getInt("control_version", 0) >= 7 && prefs(c).getBoolean("auto_revive", false); }
    static void migrate(Context c) {
        if (prefs(c).getInt("control_version", 0) >= 7) return;
        pause(c);
        prefs(c).edit().putInt("control_version", 7).putString("grab_status", "新版已准备；请核对筛选条件后点击开始").apply();
    }
    static void schedule(Context c) {
        if (!enabled(c)) return;
        PeriodicWorkRequest work = new PeriodicWorkRequest.Builder(RecoveryWorker.class, 15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES).setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build();
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, work);
    }
    static void recover(Context c) {
        if (!enabled(c)) return;
        schedule(c);
        OneTimeWorkRequest work = new OneTimeWorkRequest.Builder(RecoveryWorker.class)
                .setInitialDelay(15, TimeUnit.SECONDS).setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build();
        WorkManager.getInstance(c).enqueueUniqueWork(RETRY, ExistingWorkPolicy.KEEP, work);
    }
    static void openingCheck(Context c) {
        if(!enabled(c))return;
        OneTimeWorkRequest work=new OneTimeWorkRequest.Builder(RecoveryWorker.class)
            .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build();
        WorkManager.getInstance(c).enqueueUniqueWork("grab-opening",ExistingWorkPolicy.KEEP,work);
    }
    static boolean pause(Context c) {
        boolean saved;
        EnrollmentRecovery.cancel();
        MonitorHealth.clearOnPause(c);
        synchronized (GrabLedger.LOCK) {
            saved=prefs(c).edit().putBoolean("auto_revive", false).putBoolean("auto_submit", false).putBoolean("armed", false)
                    .remove("verify_saved_login").remove("single_login_check")
                    .remove("service_start_requested_at").remove("stale_read_alerted").remove("health_recovery_pending")
                    .putString("grab_status", "已暂停；点击开始才会恢复").commit();
        }
        WorkManager.getInstance(c).cancelUniqueWork(PERIODIC);
        WorkManager.getInstance(c).cancelUniqueWork(RETRY);
        WorkManager.getInstance(c).cancelUniqueWork("grab-opening");
        ReviveReceiver.cancelAll(c);
        c.stopService(new Intent(c, GrabService.class));
        c.stopService(new Intent(c, OcrCaptureService.class));
        return saved;
    }
    static boolean start(Context c, boolean userAction) {
        if (!enabled(c)) return false;
        if (userAction) prefs(c).edit().putBoolean("fgs_timed_out", false).apply();
        if (prefs(c).getBoolean("fgs_timed_out", false)) { scheduleLimited(c, TIMEOUT); return false; }
        if (GrabService.running) return true;
        try {
            SharedPreferences p = prefs(c);
            long now = System.currentTimeMillis();
            long requested = p.getLong("service_start_requested_at", 0);
            if (requested <= 0 || requested > now) p.edit().putLong("service_start_requested_at", now).apply();
            else if (now - requested >= MonitorHealth.STALE_MS)
                scheduleLimited(c, START_BLOCKED);
            serviceStarter.accept(c);
            return true;
        }
        catch (RuntimeException error) { scheduleLimited(c, START_BLOCKED); return false; }
    }
    static synchronized void scheduleLimited(Context c, String reason) {
        if (!enabled(c)) return;
        SharedPreferences p=prefs(c);
        boolean entering=!p.contains("fallback_reason");
        p.edit().putString("fallback_reason",reason).apply();
        schedule(c);
        if (entering) {
            Alerts.local(c,"二课已切换为定时巡检",
                    reason+"。手机仍会在系统安排的联网时段检查和报名，打开助手可恢复连续监视。",MonitorHealth.MODE_NOTICE,false);
            recover(c);
        }
    }

    @Override public Result doWork() {
        Context c=getApplicationContext();
        if (!enabled(c) || isStopped() || !CHECKING.compareAndSet(false,true)) return Result.success();
        try {
            MonitorHealth.retireLegacyNotice(c);
            EnrollmentResults.pump(c);
            PreheatWatch.pump(c);
            runScheduledCheck(c,GrabService.school(c),this::isStopped);
            if(!isStopped()){ActivityNotice.upcoming(c);ActivityPoints.fillMissing(c);}
            return Result.success();
        } catch (Exception error) {
            if (!enabled(c) || isStopped()) return Result.success();
            if (MobileApi.isSessionError(error.getMessage())) {
                prefs(c).edit().putBoolean("session_valid",false).apply();
                refreshSession(c);
                return Result.success();
            }
            int attempt=getRunAttemptCount()+1;
            long wait=GrabPolicy.backoff(attempt,30_000L,900_000L);
            MonitorHealth.failed(c,error,wait);
            return attempt<4 ? Result.retry() : Result.success();
        } finally {
            CHECKING.set(false);
        }
    }

    static void runScheduledCheck(Context c, GrabService.Portal school, java.util.function.BooleanSupplier stopped) throws Exception {
        SharedPreferences p=prefs(c);
        long now=System.currentTimeMillis();
        if (!enabled(c) || stopped.getAsBoolean() || MonitorHealth.cooldownRemaining(p,now)>0) return;
        p.edit().putLong("recovery_checked_at",now).apply();
        boolean coverStalledService=GrabService.running && !p.getBoolean("fgs_timed_out",false);
        if (coverStalledService) {
            if (!MonitorHealth.serviceStale(p,now)) return;
            if (p.getBoolean("watch_only",false) && p.getStringSet("watch_ids",java.util.Collections.emptySet()).isEmpty()) return;
            long last=p.getLong("last_probe_at",0);
            if (last<=now && now-last<MonitorHealth.STALE_MS && p.getLong(MonitorHealth.PROBE_READ,0)>=last) return;
            p.edit().putLong("last_probe_at",now).apply();
            ScheduledActivities.probe(c,school,()->enabled(c) && !stopped.getAsBoolean());
            if (stopped.getAsBoolean() || !enabled(c)) return;
            GrabService.sessionUpdated();
            if (!MonitorHealth.serviceStale(p,System.currentTimeMillis())) return;
        } else {
            if (p.getBoolean("fgs_timed_out",false)) scheduleLimited(c,TIMEOUT);
            else start(c,false);
            if (GrabService.running || stopped.getAsBoolean() || !enabled(c)) return;
        }
        long last=p.getLong("last_fallback_attempt_at",0);
        if (last<=now && now-last<30_000L) return;
        p.edit().putLong("last_fallback_attempt_at",now).apply();
        new ScheduledActivities(c,school,ScheduledActivities.budget(c,stopped,coverStalledService)).run(coverStalledService);
    }
    static void refreshSession(Context c) {
        if (!enabled(c) || LoginActivity.manualLoginActive || !LOGIN.compareAndSet(false, true)) return;
        attemptSession(c.getApplicationContext(),LoginActivity.manualLoginGeneration);
    }
    /** Explicit UI check: one credential attempt, no polling and no resume of a saved pause. */
    static String verifySavedCredentials(Context c) {
        if(!enabled(c))return "自动报名已暂停；请使用登录检查或手动登录，暂停状态不会被改变";
        if(LoginActivity.manualLoginActive||!LOGIN.compareAndSet(false,true))return "当前正在登录，请等待本轮结束";
        SharedPreferences p=prefs(c);long now=System.currentTimeMillis();
        if(now-p.getLong("user_login_check_at",0)<300_000L){LOGIN.set(false);return "刚验证过一次，请稍后再试；每5分钟最多主动验证一次";}
        if("account_locked".equals(p.getString("autologin_result",""))){LOGIN.set(false);return "学校提示账号锁定，请先在学校认证页面处理";}
        p.edit().putLong("user_login_check_at",now).putBoolean("single_login_check",true)
            .putBoolean("verify_saved_login",true).putInt("autologin_tries",0).putLong("autologin_first_at",now).apply();
        attemptSession(c.getApplicationContext(),LoginActivity.manualLoginGeneration);
        return "正在验证本机保存的资料和验证码，本次只尝试一次";
    }
    static void attemptSession(Context c,long generation) {
        if(!enabled(c) || LoginActivity.manualLoginActive || generation!=LoginActivity.manualLoginGeneration) { prefs(c).edit().remove("verify_saved_login").remove("single_login_check").apply();LOGIN.set(false);return; }
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        if (now - p.getLong("autologin_first_at", 0) >= 30 * 60_000L)
            p.edit().putLong("autologin_first_at", now).putInt("autologin_tries", 0).apply();
        int tries = p.getInt("autologin_tries", 0);
        String user = p.getString("cas_user", ""), pass = SecretStore.load(c);
        if (tries >= 3) {
            p.edit().remove("verify_saved_login").remove("single_login_check").apply();
            LOGIN.set(false);sessionAlert.show(c,sessionFailure(p.getString("autologin_result","")));return;
        }
        int attempt=tries+1;
        if(!p.edit().putInt("autologin_tries",attempt).putString("recovery_status", "正在自动续登（第"+attempt+"/3次）").commit()){LOGIN.set(false);sessionAlert.show(c,"无法保存续登次数，请检查手机存储后重试");return;}
        sessionLogin.attempt(c, user, pass, (ok, detail) -> {
            if ("manual_login".equals(detail) || "paused".equals(detail) || !enabled(c) || LoginActivity.manualLoginActive || generation!=LoginActivity.manualLoginGeneration) {p.edit().remove("verify_saved_login").remove("single_login_check").apply();LOGIN.set(false);return;}
            p.edit().putString("autologin_result",detail).putLong("autologin_completed_at",System.currentTimeMillis())
                    .apply();
            if (ok) {
                p.edit().remove("verify_saved_login").remove("single_login_check").apply();
                LOGIN.set(false);
                p.edit().putInt("autologin_tries",0).putString("recovery_status","sso_renewed".equals(detail)?"已复用统一认证会话":"自动登录已校验通过").apply();
                if(!p.getBoolean("fgs_timed_out",false)) ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(91001);
                GrabService.sessionUpdated();
                // A WorkManager login can succeed while no monitor exists. Resume
                // it now instead of waiting for the next 15-minute health job.
                if(!GrabService.running&&!p.getBoolean("fgs_timed_out",false))start(c,false);
            } else if(attempt<3 && sessionRetryable(detail) && !p.getBoolean("single_login_check",false)) {
                long delay=attempt==1?5000:15000;
                p.edit().putString("recovery_status","续登暂未成功，"+(delay/1000)+"秒后自动重试（剩余"+(3-attempt)+"次）").apply();
                // Keep LOGIN owned throughout the delay, so the monitor and WorkManager
                // cannot start a competing login. Pause/manual login wins at execution.
                sessionWait.schedule(delay,()->attemptSession(c,generation));
            } else {
                boolean single=p.getBoolean("single_login_check",false);
                p.edit().remove("verify_saved_login").remove("single_login_check").apply();
                LOGIN.set(false);
                // Unknown forms, missing credentials and rate limits need a cooldown,
                // not another background entry point immediately trying the same thing.
                if(single||!sessionRetryable(detail)) p.edit().putInt("autologin_tries",3).apply();
                String message=single&&"captcha_rejected".equals(detail)?"本次验证码未通过，已保留已有会话；稍后可再验证":single&&"credentials_or_captcha_rejected".equals(detail)?"学校未接受本次验证，已停止重复尝试；已有会话仍单独核对":sessionFailure(detail);
                p.edit().putString("recovery_status",message).apply();
                sessionAlert.show(c,message);
            }
        });
    }
    static boolean sessionRetryable(String detail) {
        return "captcha_unreadable".equals(detail)||"captcha_format".equals(detail)||"captcha_rejected".equals(detail)
                ||"credentials_or_captcha_rejected".equals(detail)||"platform_session_rejected".equals(detail)
                ||"SocketTimeoutException".equals(detail)||"ConnectException".equals(detail)
                ||"UnknownHostException".equals(detail)||"IOException".equals(detail);
    }
    static String sessionFailure(String detail) {
        if("rate_limited".equals(detail)) return "学校暂时限制登录频率，已停止连续尝试，稍后自动再试";
        if("SocketTimeoutException".equals(detail)||"ConnectException".equals(detail)||"UnknownHostException".equals(detail)||"IOException".equals(detail))
            return "网络暂时无法完成续登，程序会稍后重试；请检查手机网络";
        if("credentials_missing".equals(detail)) return "学校认证已失效且缺少续登凭据，请打开助手完成登录";
        if("credentials_rejected".equals(detail)) return "学校拒绝了已保存的账号或密码，请在助手中更新自动续登资料";
        if("account_locked".equals(detail)) return "学校提示账号已锁定，已停止自动尝试，请在学校认证页面处理";
        if("cas_form_changed".equals(detail)||"cas_encryption_changed".equals(detail)) return "学校登录页面已变化，自动续登已停止，请打开助手处理";
        if(sessionRetryable(detail)) return "连续3次自动验证未通过，请打开学校登录页完成验证";
        return "自动续登遇到无法识别的错误，请打开助手检查";
    }
    static void attention(Context c, String body) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        String key = "recovery_alert_" + body.hashCode();
        if (now - p.getLong(key, 0) < 3600_000L) return;
        p.edit().putLong(key,now).apply();
        Alerts.send(c, "二课助手需要处理", body, 91001);
    }
}
