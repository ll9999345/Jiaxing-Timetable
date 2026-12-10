package cn.local.jxda.assistant;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.service.notification.StatusBarNotification;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Activity reads, session checks and process heartbeats are separate signals. */
final class MonitorHealth {
    static final long STALE_MS = 180_000L;
    static final long WARN_AFTER_MS = 15 * 60_000L;
    static final String LAST_READ = "activity_read_at";
    static final String SERVICE_READ="service_activity_read_at", PERIODIC_READ="last_fallback_at", PROBE_READ="last_probe_success_at";
    static final int NETWORK_NOTICE = 91002, MODE_NOTICE = 91003;
    private static final String FIRST = "read_first_failure_at", COUNT = "read_failure_count",
            POSTED = "read_alert_active", REASON = "read_failure_kind";
    private static final String LIMITED = "rate_limited";
    interface OutageNotice {
        boolean post(Context c,String body);
        void clear(Context c);
    }
    static OutageNotice networkNotice=new OutageNotice() {
        public boolean post(Context c,String body) { return Alerts.local(c,"二课暂时读不到学校活动",body,NETWORK_NOTICE,false); }
        public void clear(Context c) { manager(c).cancel(NETWORK_NOTICE); }
    };

    static void activityRead(Context context) { activityRead(context,SERVICE_READ); }

    static synchronized void activityRead(Context context, String source) {
        SharedPreferences p = RecoveryWorker.prefs(context);
        long now = System.currentTimeMillis();
        boolean recovering = p.contains(FIRST) || p.contains("health_recovery_pending") || p.contains("last_error_reason");
        long previous = p.getLong(LAST_READ, 0);
        long lastSource=p.getLong(source,0);
        if (!recovering && previous <= now && now - previous < 5_000L && lastSource<=now && now-lastSource<5_000L) return;
        boolean posted = p.getBoolean(POSTED,false);
        SharedPreferences.Editor e = p.edit().putLong(LAST_READ,now).putLong(source,now).remove(FIRST).remove(COUNT).remove(REASON)
                .remove("read_link").remove("read_error_class")
                .remove(POSTED).remove("read_counted_at").remove("read_last_failure_at").remove("read_next_retry_at")
                .remove("retry_cycle_at").remove("last_error_reason").remove("stale_read_alerted").remove("health_recovery_pending");
        if (recovering) e.putString("recovery_status", "已恢复读取学校活动");
        e.apply();
        if (posted) networkNotice.clear(context);
    }

    static long lastSuccess(SharedPreferences p, long now) {
        long read = p.getLong(LAST_READ,0);
        return read > 0 && read <= now ? read : 0;
    }

    static boolean stale(SharedPreferences prefs, long now) {
        long baseline = Math.max(lastSuccess(prefs,now), prefs.getLong("service_started_at",0));
        return baseline <= 0 || baseline > now || now - baseline >= STALE_MS;
    }

    static boolean serviceStale(SharedPreferences p,long now) {
        long read=p.getLong(SERVICE_READ,0), started=p.getLong("service_started_at",0);
        long baseline=Math.max(read>now ? 0 : read, started>now ? 0 : started);
        return baseline<=0 || now-baseline>=STALE_MS;
    }

    static String kind(Exception error) {
        String message = String.valueOf(error.getMessage()).toLowerCase(Locale.ROOT);
        if (LIMITED.equals(message)) return LIMITED;
        for (Throwable cause=error; cause!=null; cause=cause.getCause()) {
            if (cause instanceof java.security.cert.CertificateException || cause instanceof javax.net.ssl.SSLPeerUnverifiedException) return "certificate";
            if (cause instanceof SocketTimeoutException) return "timeout";
            if (cause instanceof UnknownHostException) return "dns";
        }
        if (error instanceof javax.net.ssl.SSLException || message.contains("ssl handshake") || message.contains("handshake failed")) return "tls";
        if (message.contains("reset by peer") || message.contains("connection reset") || message.contains("closed by peer")
                || message.contains("unexpected end of stream") || error instanceof java.io.EOFException) return "closed";
        if (error instanceof java.net.ConnectException || message.contains("failed to connect")) return "connect";
        if (error instanceof SocketTimeoutException || message.contains("timeout") || message.contains("timed out")) return "timeout";
        if (error instanceof UnknownHostException || message.contains("unable to resolve host")) return "dns";
        if (message.contains("unreachable") || "offline".equals(message)) return "offline";
        if (message.startsWith("http_5") || message.contains("maintenance")) return "server";
        if (message.startsWith("http_403")) return "access";
        if (message.contains("invalid_") || message.startsWith("unexpected_") || error instanceof org.json.JSONException) return "format";
        return "network";
    }
    private static String reason(String kind) {
        switch (kind) {
            case "timeout": return "学校响应超时";
            case "dns": return "当前网络未能解析学校地址";
            case "offline": return "手机网络暂不可用";
            case "server": return "学校服务暂不可用";
            case "tls": return "与学校建立安全连接时中断";
            case "certificate": return "学校连接的安全证书未通过校验";
            case "closed": return "与学校的连接中途断开";
            case "connect": return "当前网络暂时连不上学校";
            case LIMITED: return "学校要求降低请求频率";
            case "access": return "学校暂时拒绝访问";
            case "format": return "学校返回的数据暂时无法读取";
            default: return "暂时连不上学校";
        }
    }
    static String problem(Exception error) { return reason(kind(error)); }

    private static String link(Context c) {
        ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkCapabilities caps;
        try { caps=cm==null?null:cm.getNetworkCapabilities(cm.getActiveNetwork()); }
        catch (RuntimeException unavailable) { return "网络状态暂不可用"; }
        if (caps==null) return "当前没有网络连接";
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) return "当前网络需要认证";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "当前使用 VPN";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "当前使用 Wi-Fi";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "当前使用移动网络";
        return "当前网络";
    }

    static synchronized void failed(Context c, Exception error, long retryInMs) {
        SharedPreferences p=RecoveryWorker.prefs(c);
        if (!RecoveryWorker.enabled(c)) return;
        long now=System.currentTimeMillis(), first=p.getLong(FIRST,0), last=p.getLong("read_counted_at",0);
        String type=kind(error);
        int count=p.getInt(COUNT,0);
        if (first<=0 || first>now || last>now) { first=now; count=0; }
        // A service and a system job reporting the same failure must not inflate the incident.
        boolean distinct = count==0 || now-last>=10_000L;
        if (distinct) count++;
        long requested = error instanceof MobileApi.RateLimit ? ((MobileApi.RateLimit)error).retryAfterMs : 0;
        long retryAt=now+Math.max(retryInMs,requested);
        SharedPreferences.Editor e=p.edit().putLong(FIRST,first).putInt(COUNT,count).putString(REASON,type)
                .putString("read_link",link(c)).putString("read_error_class",error.getClass().getSimpleName())
                .putLong("read_last_failure_at",now).putLong("last_cycle_error_at",now).putLong("read_next_retry_at",retryAt)
                .putLong("retry_cycle_at",retryAt).putString("last_error_reason",type);
        if (distinct) e.putLong("read_counted_at",now);
        if (LIMITED.equals(type)) e.putLong("platform_retry_after",Math.max(p.getLong("platform_retry_after",0),retryAt));
        e.apply();
        if (count >= 3 && now-first >= WARN_AFTER_MS && stale(p,now) && !p.getBoolean(POSTED,false)) {
            String body=reason(type)+"。助手会自动再试，网络恢复后继续检查。上次读到活动 "+lastReadLabel(p,now)+"。";
            if (networkNotice.post(c,body))
                p.edit().putBoolean(POSTED,true).putLong("last_read_alert_at",now).apply();
        }
    }
    static long cooldownRemaining(SharedPreferences p,long now) {
        return Math.max(0, p.getLong("platform_retry_after",0)-now);
    }
    static String lastReadLabel(SharedPreferences p,long now) {
        long v=lastSuccess(p,now);
        if (v==0) return "尚无记录";
        return new SimpleDateFormat(now-v < 86400_000L ? "HH:mm:ss" : "MM-dd HH:mm",Locale.CHINA).format(new Date(v));
    }
    static boolean periodicMode(SharedPreferences p,long now) {
        long backup = p.getLong(PERIODIC_READ,0);
        return p.getBoolean("fgs_timed_out",false) || p.contains("fallback_reason") ||
                (backup>0 && backup<=now && backup>p.getLong(SERVICE_READ,0) && serviceStale(p,now));
    }
    static String state(Context c,boolean running,long now) {
        SharedPreferences p=RecoveryWorker.prefs(c);
        if (!RecoveryWorker.enabled(c)) return "已暂停";
        boolean limited=periodicMode(p,now);
        if (p.getBoolean("watch_only",false) && p.getStringSet("watch_ids",java.util.Collections.emptySet()).isEmpty()) return "等待添加监视活动";
        if (p.contains(REASON)) return (limited ? "定时巡检 · " : "")+reason(p.getString(REASON,"network"));
        if (limited) return "系统定时巡检";
        if (!running) return "正在恢复监视";
        if (!p.getBoolean("session_valid",false)) return "正在核对学校登录";
        if (lastSuccess(p,now)==0) return "正在读取学校活动";
        return serviceStale(p,now) ? "正在复查连续监视" : "正在监视";
    }
    static String detail(Context c,long now) {
        SharedPreferences p=RecoveryWorker.prefs(c);
        if (!RecoveryWorker.enabled(c)) return "点击开始后恢复";
        String last="上次读到学校活动 "+lastReadLabel(p,now);
        if (periodicMode(p,now)) return last+" · 系统约每15分钟安排联网巡检，可能延迟";
        if (p.contains(REASON)) {
            long left=Math.max(p.getLong("read_next_retry_at",0),p.getLong("platform_retry_after",0))-now;
            return last+" · "+p.getString("read_link","正在检查网络")+(left>0 ? " · 约"+(left>=60_000 ? ((left+59_999)/60_000)+"分钟" : ((left+999)/1000)+"秒")+"后自动重试" : " · 正在自动重试");
        }
        return last;
    }

    private static NotificationManager manager(Context c) { return (NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE); }
    static void clearModeNotice(Context c) { manager(c).cancel(MODE_NOTICE); }
    static void clearOnPause(Context c) {
        networkNotice.clear(c); clearModeNotice(c);
        RecoveryWorker.prefs(c).edit().remove(FIRST).remove(COUNT).remove(REASON).remove(POSTED).remove("read_next_retry_at")
                .remove("read_link").remove("read_error_class")
                .remove("read_counted_at").remove("read_last_failure_at").remove("retry_cycle_at").remove("last_error_reason").remove("fallback_reason").apply();
    }
    static boolean oldHealthBody(String body) {
        return body.startsWith("超过3分钟未成功读取学校活动") || body.startsWith("后台服务仍在，但检查超过3分钟")
                || body.startsWith("二课检查中断：网络") || body.startsWith("系统运行时限已到")
                || body.startsWith("后台监视已中断，正在尝试恢复");
    }
    static synchronized void retireLegacyNotice(Context c) {
        SharedPreferences p=RecoveryWorker.prefs(c);
        if (p.getBoolean("health_notice_migrated_v20",false)) return;
        // The previous version used the same notification ID for network, login and system errors.
        try {
            for (StatusBarNotification n:manager(c).getActiveNotifications()) {
                if (n.getId()!=91001) continue;
                String body=String.valueOf(n.getNotification().extras.getCharSequence(Notification.EXTRA_TEXT));
                if (oldHealthBody(body)) manager(c).cancel(91001);
            }
            p.edit().putBoolean("health_notice_migrated_v20",true).apply();
        } catch (RuntimeException ignored) { /* Recheck after notification access becomes available. */ }
    }
}

