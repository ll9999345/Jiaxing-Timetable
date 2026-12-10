package cn.local.jxda.assistant;

import android.app.*;
import android.content.*;
import org.json.*;
import java.util.*;

/** Eligible future openings, durable advance notices and their progress. */
final class PreheatWatch {
    static final String PREFIX="preheat_watch_";
    interface Local { boolean post(Context c,String id,JSONObject record) throws Exception; }
    static Local local=PreheatWatch::post;
    static JSONObject get(SharedPreferences p,String id) {
        try{return new JSONObject(p.getString(PREFIX+id,"{}"));}catch(Exception e){return new JSONObject();}
    }
    static boolean queue(SharedPreferences p,String id,JSONObject hd,long begin) throws JSONException {
        synchronized(GrabLedger.LOCK) {
            GrabLedger ledger=new GrabLedger(p);
            if(!p.getBoolean("auto_revive",false)||ledger.excluded(id)||ledger.previouslyConfirmed(id)
                    ||ledger.ids("booked_ids").contains(id)||ledger.ids("closed_ids").contains(id))return false;
            JSONObject old=get(p,id),r=new JSONObject().put("id",id).put("title",hd.optString("mc",id))
                    .put("begin",begin).put("deadline",GrabService.parseIso(hd.optString("bmjssj")))
                    .put("place",hd.optString("hddd")).put("start",hd.optString("hdkssj"))
                    .put("requirements",GrabPolicy.requirements(hd.optString("hdjj")));
            if(!hd.optString("hdjssj").isEmpty())r.put("end",hd.optString("hdjssj"));
            r.put("notice_points",ActivityPoints.fromSchool(hd));
            r.put("description",EnrollmentResults.description(hd.optString("hdjj")));
            boolean changed=old.optBoolean("inactive")||!old.has("id")||!r.optString("end").equals(old.optString("end"));
            for(Iterator<String> it=r.keys();it.hasNext();) {
                String key=it.next();
                if(("notice_points".equals(key)||"description".equals(key))&&!old.has(key))old.put(key,r.get(key));
                else if(!r.optString(key).equals(old.optString(key)))changed=true;
            }
            if(changed)r.put("revision",old.optInt("revision",0)+1).put("queued_at",System.currentTimeMillis());
            else r=old;
            Set<String> ids=ledger.ids("auto_watch_ids");ids.add(id);
            return p.edit().putString(PREFIX+id,r.toString()).putStringSet("auto_watch_ids",ids).commit();
        }
    }
    static void finish(SharedPreferences p,SharedPreferences.Editor edit,String id,String state) {
        JSONObject r=get(p,id);Set<String> ids=new GrabLedger(p).ids("auto_watch_ids");ids.remove(id);
        edit.putStringSet("auto_watch_ids",ids);
        if(r.has("id"))try{r.put("inactive",true).put("finished_at",System.currentTimeMillis()).put("state",state);edit.putString(PREFIX+id,r.toString());}catch(JSONException ignored){}
    }
    static void finish(SharedPreferences p,String id,String state) {
        synchronized(GrabLedger.LOCK){SharedPreferences.Editor edit=p.edit();finish(p,edit,id,state);edit.apply();}
    }
    static List<JSONObject> active(SharedPreferences p) {
        List<JSONObject> records=new ArrayList<>();
        for(String id:new GrabLedger(p).ids("auto_watch_ids")){JSONObject r=get(p,id);if(r.has("id")&&!r.optBoolean("inactive"))records.add(r);}
        records.sort(Comparator.comparingLong(r->r.optLong("begin")));return records;
    }
    static String when(long millis) {return new java.text.SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(new Date(millis));}
    static String countdown(long millis) {
        long seconds=Math.max(0,millis/1000),days=seconds/86400,hours=seconds%86400/3600,minutes=seconds%3600/60;
        return (days>0?days+"天 ":"")+(days>0||hours>0?hours+"小时 ":"")+minutes+"分 "+seconds%60+"秒";
    }
    static void acknowledge(Context c,String id) {
        synchronized(GrabLedger.LOCK) {
            SharedPreferences p=RecoveryWorker.prefs(c);JSONObject r=get(p,id);
            if(!r.has("id"))return;
            try{r.put("notice_ack_at",System.currentTimeMillis());p.edit().putString(PREFIX+id,r.toString()).apply();}catch(JSONException ignored){}
        }
        ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(1_000_000_000+Integer.parseInt(id));
    }
    static String details(JSONObject r) {
        return r.optString("title")+"\n报名开放："+when(r.optLong("begin"))
                +(r.optString("place").isEmpty()?"":"\n地点："+r.optString("place"))
                +(r.optString("start").isEmpty()?"":"\n活动时间："+ShareChannel.time(r.optString("start")))
                +(r.optString("requirements").isEmpty()||GrabPolicy.plain(r.optString("description")).contains(GrabPolicy.plain(r.optString("requirements")))?"":"\n后续要求："+r.optString("requirements"))
                +(r.optString("description").isEmpty()?"":"\n活动简介\n"+r.optString("description"));
    }
    static String body(JSONObject r) {return ActivityPoints.label(r)+"\n"+details(r)+"\n已加入盯盘，尚未报名。开放时重新核对资格与名额并尝试提交；结果另行通知。";}
    static boolean post(Context c,String id,JSONObject r) {
        EnrollmentResults.channels(c);
        NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel channel=nm.getNotificationChannel(EnrollmentResults.CHANNEL);
        if(!nm.areNotificationsEnabled()||channel==null||channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        int key=1_000_000_000+Integer.parseInt(id);
        nm.notify(key,ActivityNotice.advance(c,id,r));return true;
    }
    private static final Set<String> retired=new HashSet<>(); // guarded by GrabLedger.LOCK
    static void pump(Context c) {
        if(!RecoveryWorker.enabled(c))return;
        SharedPreferences p=RecoveryWorker.prefs(c);
        synchronized(GrabLedger.LOCK) {
            GrabLedger ledger=new GrabLedger(p);
            Set<String> blocked=ledger.ids("optout_ids");blocked.addAll(ledger.ids("closed_ids"));
            Set<String> only=p.getBoolean("watch_only",false)?ledger.ids("watch_ids"):null;
            long serverNow=MobileApi.serverNow();
            for(String key:p.getAll().keySet())if(key.startsWith(PREFIX)) {
                String id=key.substring(PREFIX.length());JSONObject r=get(p,id);
                if(!id.matches("\\d{1,9}"))continue;
                boolean expired=r.optBoolean("inactive")||r.optLong("begin")<=serverNow||
                    (r.optLong("deadline")>0&&r.optLong("deadline")<=serverNow);
                if(expired||blocked.contains(id)||only!=null&&!only.contains(id)){
                    if(retired.add(id))c.getSystemService(NotificationManager.class).cancel(1_000_000_000+Integer.parseInt(id));
                }else retired.remove(id);
            }
            for(JSONObject r:active(p))try{
                String id=r.optString("id");long now=System.currentTimeMillis();
                if(retired.contains(id))continue;
                if(r.optLong("notice_posted_at")>0||r.optLong("notice_ack_at")>0||now<r.optLong("notice_retry_at"))continue;
                boolean sent;try{sent=local.post(c,id,r);}catch(Exception unavailable){sent=false;}
                int tries=r.optInt("notice_attempts")+1;r.put("notice_attempts",tries).put("notice_status",sent?"posted_receipt_unknown":"blocked_or_failed")
                        .put("notice_retry_at",now+GrabPolicy.backoff(tries,60_000,3600_000));
                if(sent)r.put("notice_posted_at",now);
                if(!p.edit().putString(PREFIX+id,r.toString()).commit())p.edit().putString("grab_status","预热提醒记录未能保存，请检查手机存储").apply();
            }catch(JSONException ignored){}
        }
    }
}
