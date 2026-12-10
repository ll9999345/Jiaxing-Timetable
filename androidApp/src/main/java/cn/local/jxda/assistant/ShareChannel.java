package cn.local.jxda.assistant;

import android.content.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Separate, opt-in activity-only feed; it cannot operate the recipient's account. */
final class ShareChannel {
    static final Set<String> SENDING=ConcurrentHashMap.newKeySet();
    static Alerts.Publisher publisher=Ntfy::publish;
    static String enable(Context c) {
        SharedPreferences p=RecoveryWorker.prefs(c);String topic=p.getString("share_topic","");
        if(topic.isEmpty())topic="jxda-share-"+UUID.randomUUID().toString().replace("-","");
        if(!p.edit().putString("share_topic",topic).putBoolean("share_enabled",true).commit()){p.edit().putBoolean("share_enabled",false).apply();return "";}
        return topic;
    }
    static String time(String value) {
        long t=GrabPolicy.parseTime(value);
        if(t==0)return value;
        return java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.of("Asia/Shanghai"))
                .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"));
    }
    static String message(JSONObject r,String id) {
        String next=ActivityNotice.followUp(r);
        return "同学已在二课报名："+r.optString("title","活动")
                +"\n"+EnrollmentResults.enrollmentTime(r)+"\n时间："+time(r.optString("start"))+" 至 "+time(r.optString("end"))
                +"\n"+ActivityPoints.label(r)+"\n地点："+r.optString("place")+(next.isEmpty()?"":"\n后续要求："+next)
                +"\n这只是报名动态，没有为收件人报名。请自行核对资格和余量，用自己的账号决定是否报名。"
                +"\n"+MobileApi.activityUrl(id);
    }
    static void pump(Context c,SharedPreferences p,String id,JSONObject r) {
        if(!p.getBoolean("share_enabled",false)||r.optBoolean("inactive")||"test".equals(r.optString("source"))||EnrollmentResults.quietRecovery(r))return;
        if(!p.getStringSet("booked_ids",Collections.emptySet()).contains(id))return;
        long end=GrabPolicy.parseTime(r.optString("end"));if(end>0&&end<System.currentTimeMillis())return;
        String topic=p.getString("share_topic","");if(topic.isEmpty())return;
        int revision=r.optInt("revision",1),tries=r.optInt("share_attempts");
        if(r.optInt("share_revision")==revision&&r.optLong("share_accepted_at")>0)return;
        if(r.optInt("share_revision")!=revision)tries=0;
        if(tries>=6||(r.optInt("share_revision")==revision&&System.currentTimeMillis()<r.optLong("next_share_at"))||!SENDING.add(id))return;
        try {
            r.put("share_revision",revision).put("share_accepted_at",0).put("share_attempts",tries+1)
                    .put("next_share_at",System.currentTimeMillis()+GrabPolicy.backoff(tries+1,60_000,3600_000));
            if(!p.edit().putString(EnrollmentResults.PREFIX+id,r.toString()).commit()){SENDING.remove(id);return;}
            String message=message(r,id);
            new Thread(()->{
                try {
                    if(!p.getBoolean("share_enabled",false)||!topic.equals(p.getString("share_topic","")))return;
                    JSONObject current=EnrollmentResults.get(p,id);
                    if(current.optBoolean("inactive")||current.optInt("revision",1)!=revision)return;
                    boolean ok=publisher.publish(topic,"同学的二课报名动态",message);
                    synchronized(EnrollmentResults.LOCK) {
                        JSONObject latest=EnrollmentResults.get(p,id);
                        if(latest.optInt("revision",1)!=revision)return;
                        latest.put("share_status",ok?"server_accepted_iphone_receipt_unknown":"failed_will_retry")
                                .put(ok?"share_accepted_at":"share_failed_at",System.currentTimeMillis());
                        if(!p.edit().putString(EnrollmentResults.PREFIX+id,latest.toString())
                                .putString("share_status",ok?"分享服务器已接受；同学收件待核对":"分享发送失败，稍后自动重试").commit())p.edit().putString("share_status","分享回执未能保存，请检查手机存储").apply();
                    }
                }catch(Exception ignored){}finally{SENDING.remove(id);}
            },"activity-share").start();
        }catch(JSONException error){SENDING.remove(id);}
    }
}
