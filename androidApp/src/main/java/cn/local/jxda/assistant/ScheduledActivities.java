package cn.local.jxda.assistant;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;

/** One bounded JobScheduler/WorkManager pass; long-lived checks are owned by GrabService. */
final class ScheduledActivities {
    private static final int PAGE_SIZE = 4;
    private static final String[] BUCKETS = {"2","1","5"};
    private final Context context;
    private final SharedPreferences prefs;
    private final GrabService.Portal school;
    private final BooleanSupplier allowed;
    private final ActivityInspector inspector;
    private final GrabLedger ledger;

    ScheduledActivities(Context context, GrabService.Portal school, BooleanSupplier allowed) {
        this.context=context;
        this.prefs=RecoveryWorker.prefs(context);
        this.school=school;
        this.allowed=allowed;
        this.ledger=new GrabLedger(prefs);
        inspector=new ActivityInspector(context,school,new HashMap<>(),allowed,()->{},
                (title,body)->Alerts.send(context,title,body,body.hashCode()),()->{},MonitorHealth.PERIODIC_READ);
    }

    static void verifySession(Context c, GrabService.Portal school) throws Exception {
        if (!school.loggedIn()) throw new IOException("session_expired");
        long now=System.currentTimeMillis();
        RecoveryWorker.prefs(c).edit().putBoolean("session_valid",true).putLong("session_verified_at",now)
                .putLong("session_checked_at",now).apply();
    }

    static void probe(Context c, GrabService.Portal school, BooleanSupplier allowed) throws Exception {
        if (!allowed.getAsBoolean()) return;
        verifySession(c,school);
        if (!allowed.getAsBoolean()) return;
        if (school.search("5",1,1).optJSONArray("data")==null) throw new IOException("invalid_search_payload");
        if (allowed.getAsBoolean()) MonitorHealth.activityRead(c,MonitorHealth.PROBE_READ);
    }

    boolean run(boolean sessionAlreadyVerified) throws Exception {
        if (!allowed.getAsBoolean() || !RecoveryWorker.enabled(context)) return false;
        if (!sessionAlreadyVerified) verifySession(context,school);
        if (!allowed.getAsBoolean()) return false;
        Set<String> seen=new HashSet<>();
        List<String> watch=new ArrayList<>(ledger.ids("watch_ids"));
        boolean listedOnly=prefs.getBoolean("watch_only",false);
        if (!listedOnly) {
            for (JSONObject pending:PreheatWatch.active(prefs)) {
                String id=pending.optString("id");
                if (!watch.contains(id)) watch.add(id);
            }
        }
        Collections.sort(watch);
        int start=watch.isEmpty()?0:Math.floorMod(prefs.getInt("scheduled_watch_cursor",0),watch.size());
        for (int i=0;i<Math.min(4,watch.size()) && allowed.getAsBoolean();i++) {
            int index=(start+i)%watch.size();
            String id=watch.get(index);
            if (seen.add(id)) inspector.inspect(id);
            if (!allowed.getAsBoolean()) return false;
            prefs.edit().putInt("scheduled_watch_cursor",(index+1)%watch.size()).apply();
        }
        if (!listedOnly) {
            int bucket=Math.floorMod(prefs.getInt("scheduled_bucket",0),BUCKETS.length);
            for (int i=0;i<BUCKETS.length && allowed.getAsBoolean();i++) {
                int index=(bucket+i)%BUCKETS.length;
                // Rotate the first bucket on the next job even if today's link is slow.
                prefs.edit().putInt("scheduled_bucket",(index+1)%BUCKETS.length).apply();
                page(BUCKETS[index],seen);
            }
        }
        if (allowed.getAsBoolean()) {
            List<String> booked=new ArrayList<>(ledger.ids("booked_ids"));
            Collections.sort(booked);
            if (!booked.isEmpty()) {
                int i=Math.floorMod(prefs.getInt("scheduled_booked_cursor",0),booked.size());
                inspector.reconcileBooked(booked.get(i));
                prefs.edit().putInt("scheduled_booked_cursor",(i+1)%booked.size()).apply();
            }
        }
        if (!allowed.getAsBoolean()) return false;
        prefs.edit().putLong("scheduled_pass_at",System.currentTimeMillis()).apply();
        return true;
    }

    private void page(String bucket, Set<String> seen) throws Exception {
        String key="scheduled_bucket_"+bucket;
        int page=Math.max(1,prefs.getInt(key+"_page",1));
        JSONObject payload=school.search(bucket,page,PAGE_SIZE);
        JSONArray rows=payload.optJSONArray("data");
        if (rows==null) throw new IOException("invalid_search_payload");
        if (!allowed.getAsBoolean()) return;
        MonitorHealth.activityRead(context,MonitorHealth.PERIODIC_READ);
        int pages=Math.max(1,payload.optInt("totalPages",1));
        int first=Math.max(0,prefs.getInt(key+"_row",0));
        int stop=Math.min(rows.length(),first+PAGE_SIZE);
        for (int i=first;i<stop;i++) {
            if (!allowed.getAsBoolean()) return;
            JSONObject row=rows.optJSONObject(i);
            String id=row==null?"":row.optString("id");
            if (row!=null && id.matches("\\d{1,9}")) {
                long end=GrabPolicy.parseTime(row.optString("bmjssj"));
                long finish=GrabPolicy.parseTime(row.optString("hdjssj"));
                if ((finish<=0 || finish>MobileApi.serverNow()) && (end<=0 || end>MobileApi.serverNow()) && seen.add(id)) {
                    if (!row.isNull("flmc")) prefs.edit().putString("category_"+id,row.optString("flmc")).apply();
                    inspector.applyListHint(row,id);
                    inspector.inspect(id);
                }
            }
            if (!allowed.getAsBoolean()) return;
            prefs.edit().putInt(key+"_row",i+1).apply();
        }
        if (stop==rows.length()) prefs.edit().putInt(key+"_row",0).putInt(key+"_page",page>=pages?1:page+1).apply();
    }

    static BooleanSupplier budget(Context c, BooleanSupplier stopped, boolean coverStalledService) {
        long limit=SystemClock.elapsedRealtime()+90_000L;
        return () -> RecoveryWorker.enabled(c) && !stopped.getAsBoolean() && SystemClock.elapsedRealtime()<limit
                && (!GrabService.running || (coverStalledService && MonitorHealth.serviceStale(RecoveryWorker.prefs(c),System.currentTimeMillis())));
    }
}

