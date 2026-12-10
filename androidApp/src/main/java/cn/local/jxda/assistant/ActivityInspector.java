package cn.local.jxda.assistant;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Both Android execution modes use the same eligibility, durable claim and school readback. */
final class ActivityInspector {
    // One activity at a time across a thawed service and its scheduled backup.
    private static final Set<String> inProgress=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Context context;
    private final SharedPreferences prefs;
    private final GrabLedger ledger;
    private final GrabService.Portal api;
    private final Map<String, Long> pendingOpen;
    private final BooleanSupplier allowed;
    private final Runnable pulse, afterResult;
    private final String readSource;
    private final BiConsumer<String,String> notify;

    ActivityInspector(Context context, GrabService.Portal api, Map<String,Long> pendingOpen, BooleanSupplier allowed,
                      Runnable pulse, BiConsumer<String,String> notify, Runnable afterResult, String readSource) {
        this.context = context;
        this.prefs = RecoveryWorker.prefs(context);
        this.ledger = new GrabLedger(prefs);
        this.api = api;
        this.pendingOpen = pendingOpen;
        this.allowed = allowed;
        this.pulse = pulse;
        this.notify = notify;
        this.afterResult = afterResult;
        this.readSource = readSource;
    }

    static boolean checkInProgress(String id) { return inProgress.contains(id); }

    private boolean active() { return allowed.getAsBoolean() && RecoveryWorker.enabled(context); }

    private JSONObject checkedDetail(String id) throws Exception {
        JSONObject ext=api.detail(id).optJSONObject("extend");
        JSONObject hd=ext==null?null:ext.optJSONObject("hd");
        return hd!=null && id.equals(hd.optString("id")) ? ext : null;
    }

    boolean qualifies(JSONObject hd) {
        if(!hd.has("kcyxy")||hd.isNull("kcyxy")||!hd.has("kcynj")||hd.isNull("kcynj"))return false;
        return GrabPolicy.eligible(hd.optString("kcyxy", ""), hd.optString("kcynj", ""),
                prefs.getString("college",""), String.valueOf(prefs.getInt("grade",0)),
                hd.optDouble("xs", Double.NaN), prefs.getBoolean("positive_credit_only", false),
                hd.optString("flmc", hd.optString("hdfl", "")), prefs.getString("category_allowlist", ""));
    }
    void applyListHint(JSONObject row,String id) {
        long quota=GrabPolicy.count(row.opt("zmrs")),taken=GrabPolicy.count(row.opt("hdbmrs"));
        // A newly freed slot in a fresh list must override only capacity backoff,
        // never an unknown submission, eligibility decision or platform rejection.
        if(quota>0&&taken>=0&&taken<quota&&prefs.getBoolean("full_wait_"+id,false))
            prefs.edit().remove("retry_at_"+id).remove("retry_count_"+id).remove("full_wait_"+id).apply();
    }

    void inspect(String id) throws Exception {
        if (!active() || !id.matches("\\d{1,9}") || !inProgress.add(id)) return;
        try { inspectSelected(id); }
        finally { inProgress.remove(id); }
    }

    private void inspectSelected(String id) throws Exception {
        if (ledger.excluded(id)) { clearPending(id); return; }
        if(prefs.getBoolean("watch_only",false)&&!ledger.ids("watch_ids").contains(id)){clearPending(id);return;}
        if (ledger.ids("closed_ids").contains(id)) { clearPending(id); return; }
        JSONObject prepared=PreheatWatch.get(prefs,id);
        if(!prepared.optBoolean("inactive")&&prepared.optLong("deadline")>0&&prepared.optLong("deadline")<=MobileApi.serverNow()) {
            closed(id,new JSONObject().put("mc",prepared.optString("title",id)),prepared.optLong("deadline"),false);return;
        }
        pulse.run();
        if (ledger.ids("booked_ids").contains(id)) { clearPending(id); return; }
        if (prefs.getLong("retry_at_" + id, 0) > System.currentTimeMillis()) { clearPending(id); return; }
        JSONObject ext = checkedDetail(id);
        JSONObject hd = ext == null ? null : ext.optJSONObject("hd");
        if (!active()) return;
        if (hd == null) { defer(id, 300_000); return; }

        MonitorHealth.activityRead(context,readSource);
        prefs.edit().putLong("activity_checked_" + id, System.currentTimeMillis()).apply();
        prefs.edit().remove("full_wait_"+id).apply();
        if (hd.isNull("flmc") && prefs.contains("category_" + id)) hd.put("flmc", prefs.getString("category_" + id, ""));
        Boolean booked = GrabPolicy.enrolled(ext.opt("sfbm"));
        if (Boolean.TRUE.equals(booked)) { confirm(id, hd, ext); return; }
        if (ledger.excluded(id)) { clearPending(id); return; }
        if (ledger.previouslyConfirmed(id)) {
            if (Boolean.FALSE.equals(booked) && api.loggedIn()) ledger.cancelled(id);
            clearPending(id);
            return;
        }
        if (!ledger.state(id).isEmpty()) { clearPending(id); return; } // Unknown outcome: read-only reconciliation.
        if (booked == null || !qualifies(hd)) {
            PreheatWatch.finish(prefs,id,"最新资格或报名状态未通过，已停止盯盘");
            prefs.edit().putString("activity_status_" + id, "状态未知或未通过筛选").apply(); defer(id, 300_000); return;
        }
        if (prefs.getBoolean("watch_only", false) && !ledger.ids("watch_ids").contains(id)) return;
        if(GrabPolicy.feeNeedsReview(hd.optString("hdjj"))) {
            PreheatWatch.finish(prefs,id,"涉及费用，已停止盯盘");
            prefs.edit().putString("activity_status_"+id,"涉及费用，已跳过自动报名").apply();
            defer(id,3600_000);alertOnce(id,"二课活动需要核对费用",hd.optString("mc",id)+"：涉及费用，未自动报名。");return;
        }
        long end = GrabPolicy.parseTime(hd.optString("bmjssj"));
        long activityEnd=GrabPolicy.parseTime(hd.optString("hdjssj"));
        if(activityEnd>0&&activityEnd<=MobileApi.serverNow()) {
            closed(id,hd,activityEnd,true);return;
        }
        if (end > 0 && end <= MobileApi.serverNow()) {
            closed(id,hd,end,false);return;
        }
        long begin = GrabPolicy.parseTime(hd.optString("bmkssj"));
        if(begin>MobileApi.serverNow()) {
            if(end>0&&begin>=end){PreheatWatch.finish(prefs,id,"报名时间字段异常，已停止盯盘");defer(id,300_000);return;}
            if(PreheatWatch.queue(prefs,id,hd,begin)) {
                if(!Objects.equals(pendingOpen.get(id), begin)) {
                    pendingOpen.put(id, begin);
                    prefs.edit().putString("pending_" + id, new JSONObject().put("begin", begin).put("title", hd.optString("mc")).toString()).apply();
                    ReviveReceiver.scheduleOpening(context, id, begin);
                }
                prefs.edit().putString("activity_status_"+id,"已盯住，等待 "+PreheatWatch.when(begin)+" 开放").apply();
                PreheatWatch.pump(context);
            }
            return;
        }
        if (!Boolean.TRUE.equals(GrabPolicy.enrolled(ext.opt("inTime")))) {
            if(begin>0&&MobileApi.serverNow()-begin>=0&&MobileApi.serverNow()-begin<60_000) {
                // The Date header and inTime flag can straddle the opening second.
                // Keep this event in the near-opening queue instead of losing a minute.
                pendingOpen.put(id,MobileApi.serverNow()+1000);
                prefs.edit().putString("activity_status_"+id,"开放时间刚到，正在快速核对报名窗口").apply();
            } else defer(id, 60_000);
            return;
        }
        long quota = GrabPolicy.count(hd.opt("zmrs")), taken = GrabPolicy.count(ext.opt("bmrs"));
        if(quota<0){prefs.edit().putString("activity_status_"+id,"名额信息不完整，等待重新核对").apply();defer(id,60_000);return;}
        if (taken < 0) taken = GrabPolicy.count(hd.opt("bmrs"));
        if (taken < 0) taken = GrabPolicy.count(hd.opt("hdbmrs"));
        if (quota > 0 && taken < 0) { defer(id, 300_000); return; }
        prefs.edit().putString("activity_status_" + id, (quota > 0 ? taken + "/" + quota : "名额不限")
                + (quota > 0 && taken >= quota ? " · 满额监视中" : " · 检查提交条件")).apply();
        if (quota > 0 && taken >= quota) {
            prefs.edit().putBoolean("full_wait_"+id,true).apply();
            // Explicit watch IDs retain their fast cadence; full-list candidates can
            // also resume immediately when a later list shows a released slot.
            if (ledger.ids("watch_ids").contains(id)||ledger.ids("auto_watch_ids").contains(id)) defer(id, 0);
            else backoff(id);
            return;
        }
        if (!active()) return;
        // A quarantined result must not keep the entire scanner in opening priority.
        if (!ledger.state(id).isEmpty()) {clearPending(id);return;}
        long verified = prefs.getLong("session_verified_at",0);
        if (!prefs.getBoolean("session_valid",false) || verified > System.currentTimeMillis() || System.currentTimeMillis()-verified > 30_000L) {
            if (!api.loggedIn()) throw new java.io.IOException("session_expired");
            prefs.edit().putBoolean("session_valid",true).putLong("session_verified_at",System.currentTimeMillis()).apply();
        }
        if (!active() || !ledger.claim(id)) return;
        clearPending(id);
        if (!active() || ledger.excluded(id)) { ledger.rejected(id); return; }
        JSONObject answer = null;
        try { answer = api.enroll( id); }
        catch (Exception error) {
            ledger.uncertain(id);
            try {
                JSONObject check = checkedDetail(id);
                if (check != null && Boolean.TRUE.equals(GrabPolicy.enrolled(check.opt("sfbm")))) { confirm(id, hd, check); return; }
            } catch (Exception ignored) { }
            notify.accept("二课报名结果待核实", hd.optString("mc", id) + "：请求结果不明，已阻止重复提交，请查看我的活动。");
            if ("rate_limited".equals(error.getMessage())) throw error;
            return;
        }
        prefs.edit().putInt("submit_code_"+id,answer.optInt("code",-999)).putLong("submit_answer_at_"+id,System.currentTimeMillis()).apply();
        try {
            JSONObject check = checkedDetail(id);
            if (check != null && Boolean.TRUE.equals(GrabPolicy.enrolled(check.opt("sfbm")))) { confirm(id, hd, check); return; }
            if (answer.has("code") && answer.optInt("code", 0) != 0) {
                ledger.rejected(id); backoff(id);
                String msg = answer.optString("msg", "请求被拒绝");
                if (msg.contains("登录")) throw new java.io.IOException("session_expired");
                alertOnce(id, "二课报名暂未成功", hd.optString("mc", id) + "：" + msg);
                return;
            }
        } catch (Exception error) {
            if (ledger.state(id).isEmpty()) throw error;
        }
        ledger.uncertain(id);
        notify.accept("二课报名结果待核实", hd.optString("mc", id) + "：未读到本人已报名状态，已停止重复提交。");
        afterResult.run();
    }

    void confirm(String id, JSONObject hd, JSONObject ext) throws Exception {
        boolean known = ledger.ids("booked_ids").contains(id);
        boolean submitted=!ledger.state(id).isEmpty();
        JSONObject record = new JSONObject().put("title", hd.optString("mc", id)).put("place", hd.optString("hddd"))
                .put("start", hd.optString("hdkssj")).put("end", hd.optString("hdjssj"))
                .put("notice_points",ActivityPoints.fromSchool(hd)).put("at", System.currentTimeMillis()).put("registered_at",EnrollmentResults.registeredAt(ext))
                .put("source",submitted?"automatic":"existing")
                .put("submit_started_at",submitted?prefs.getLong("submit_started_"+id,0):0)
                .put("requirements",GrabPolicy.requirements(hd.optString("hdjj"))).put("description",EnrollmentResults.description(hd.optString("hdjj")));
        if (!ledger.booked(id, record.toString())) { clearPending(id); return; }
        clearPending(id);
        prefs.edit().putString("activity_status_" + id, "本人已报名，已回查确认").apply();
        if (!known) EnrollmentResults.pump(context);
        afterResult.run();
    }
    void reconcileBooked(String id) throws Exception {
        if (!active() || !ledger.ids("booked_ids").contains(id)) return;
        long end=GrabPolicy.parseTime(EnrollmentResults.get(prefs,id).optString("end"));
        if (end>0 && end<=MobileApi.serverNow()) return;
        JSONObject ext=checkedDetail(id);
        JSONObject hd=ext==null?null:ext.optJSONObject("hd");
        if (!active() || hd==null) return;
        MonitorHealth.activityRead(context,readSource);
        prefs.edit().putLong("activity_checked_"+id,System.currentTimeMillis()).apply();
        Boolean booked=GrabPolicy.enrolled(ext.opt("sfbm"));
        if (Boolean.TRUE.equals(booked)) {
            EnrollmentResults.refresh(prefs,id,hd);
            EnrollmentResults.registration(prefs,id,ext);
        } else if (Boolean.FALSE.equals(booked)) {
            if (!api.loggedIn()) throw new java.io.IOException("session_expired");
            if (active()) { ledger.cancelled(id); clearPending(id); }
        }
    }

    void clearPending(String id) {
        boolean scheduled = pendingOpen.remove(id) != null || prefs.contains("pending_" + id);
        if (scheduled) {
            prefs.edit().remove("pending_" + id).apply();
            ReviveReceiver.cancelOpening(context, id);
        }
    }
    void closed(String id,JSONObject hd,long deadline,boolean ended) {
        boolean watched=ledger.ids("watch_ids").contains(id)||ledger.ids("auto_watch_ids").contains(id);
        ledger.closed(id,(ended?"活动已结束":"报名已截止")+"，已停止检查");clearPending(id);
        if(watched&&prefs.getLong("closed_notice_"+id,0)!=deadline) {
            prefs.edit().putLong("closed_notice_"+id,deadline).apply();
            notify.accept("监视活动"+(ended?"已结束":"报名已截止"),hd.optString("mc",id)+"：平台显示本人未报名，已移出监视名单并停止检查。");
        }
    }
    void defer(String id, long ms) { clearPending(id); prefs.edit().putLong("retry_at_" + id, System.currentTimeMillis() + ms).apply(); }
    void backoff(String id) {
        int count = Math.min(10, prefs.getInt("retry_count_" + id, 0) + 1);
        prefs.edit().putInt("retry_count_" + id, count).apply();
        defer(id, GrabPolicy.backoff(count, 60_000, 300_000));
    }
    void alertOnce(String id, String title, String body) {
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("notified_full_" + id, 0) < 3600_000L) return;
        prefs.edit().putLong("notified_full_" + id, now).apply(); notify.accept(title, body);
    }
}
