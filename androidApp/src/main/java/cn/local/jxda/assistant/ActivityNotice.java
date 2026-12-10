package cn.local.jxda.assistant;

import android.app.*;
import android.content.*;
import android.net.Uri;
import com.xingheyuzhuan.shiguangschedule.R;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.json.JSONObject;

/** One activity per notification. Only explicit, revision-matched actions acknowledge it. */
final class ActivityNotice {
    static final int ICON=R.drawable.ic_erke_notice;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    private static String stamp(long t,String format){
        return Instant.ofEpochMilli(t).atZone(ZONE).format(DateTimeFormatter.ofPattern(format,Locale.CHINA));
    }
    static String clean(String s){return s.replaceAll("\\s+"," ").trim();}
    static String name(JSONObject r){
        String s=clean(r.optString("title"));return s.isEmpty()?"二课活动 "+r.optString("id"):s;
    }
    static String place(JSONObject r){
        String s=clean(r.optString("place"));return s.isEmpty()?"地点待公布":s;
    }
    static String time(JSONObject r,boolean range){
        long start=GrabPolicy.parseTime(r.optString("start")),end=GrabPolicy.parseTime(r.optString("end"));
        if(start<=0)return r.optString("start").isEmpty()?"时间待公布":clean(r.optString("start"));
        String first=stamp(start,"M月d日 E HH:mm");
        if(!range||end<=start)return first;
        boolean same=stamp(start,"yyyyMMdd").equals(stamp(end,"yyyyMMdd"));
        return first+"–"+stamp(end,same?"HH:mm":"M月d日 HH:mm");
    }
    static String summary(JSONObject r){return ActivityPoints.label(r)+" · "+time(r,false)+" · "+place(r);}
    static String heading(JSONObject r){
        String kind=r.optBoolean("inactive")?"已取消":!r.optString("update_reason").isEmpty()?"活动有变动":
            "automatic".equals(r.optString("source"))?"报名成功":"test".equals(r.optString("source"))?"通知测试":"已报记录";
        return kind+" · "+name(r);
    }
    static String details(JSONObject r){
        StringBuilder s=new StringBuilder(time(r,true)).append("\n").append(place(r));
        s.append("  ·  ").append(ActivityPoints.label(r));
        String req=followUp(r);
        if(!req.isEmpty())s.append("\n").append(req);
        return s.toString();
    }
    // Keep the full school wording in the app. The banner has one short points indicator.
    static String followUp(JSONObject r){
        String req=clean(r.optString("requirements")),attendance=ActivityPoints.attendance(r);
        String text=attendance.isEmpty()||req.contains(attendance)?req:attendance+"。"+req;
        Set<String> keep=new LinkedHashSet<>();
        boolean omitted=false;
        for(String clause:text.split("[，,。；;！？]")){
            String part=clause.trim();
            if(part.isEmpty())continue;
            if(part.contains("学时")||part.contains("积分")){omitted=true;continue;}
            if(part.matches(".*(?:签到|签退|签出|打卡|扫码|扫描|进群|入群|问卷|报名表|面试|审核|自备).*"))keep.add(part);
        }
        String line=String.join("，",keep);
        if(line.length()>140)line=line.substring(0,140)+"…";
        if(omitted||(!req.isEmpty()&&!line.equals(req)))line+=(line.isEmpty()?"":" · ")+"参加要求见详情";
        return line;
    }
    static String receipt(JSONObject r){
        if(r.optLong("registered_at")>0)return "学校报名记录 "+stamp(r.optLong("registered_at"),"M月d日 HH:mm:ss");
        if("automatic".equals(r.optString("source"))&&r.optLong("at")>0)
            return "助手确认 "+stamp(r.optLong("at"),"M月d日 HH:mm:ss")+"，学校未提供报名时间";
        return EnrollmentResults.source(r);
    }
    static String opening(JSONObject r){
        return r.optLong("begin")>0?stamp(r.optLong("begin"),"M月d日 HH:mm:ss")+" 开放":"开放时间待确认";
    }
    static Notification.Builder card(Context c,String channel,String title,String line,String expanded,PendingIntent open){
        return new Notification.Builder(c,channel).setSmallIcon(ICON).setColor(0xff5263c8)
            .setCategory(Notification.CATEGORY_EVENT).setSubText("二课").setContentTitle(title).setContentText(line)
            .setStyle(new Notification.BigTextStyle().setBigContentTitle(title).bigText(expanded))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true);
    }
    static PendingIntent open(Context c,String id,boolean watch){
        String key=watch?"watch_id":"result_id";
        Intent i=ErkeHost.open(c).setData(Uri.parse("jxda://"+key+"/"+id)).putExtra(key,id);
        return PendingIntent.getActivity(c,0,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    static Notification.Action acknowledge(Context c,String id,boolean watch,int revision){
        Intent i=new Intent(c,ResultAckReceiver.class).setData(Uri.parse("jxda://seen/"+(watch?"watch":"result")+"/"+id+"/"+revision))
            .putExtra("event",id).putExtra("watch",watch).putExtra("revision",revision);
        PendingIntent seen=PendingIntent.getBroadcast(c,0,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null,"我已看到",seen).build();
    }
    static Notification result(Context c,String id,JSONObject r){
        String text=details(r)+"\n"+receipt(r);
        if(!r.optString("update_reason").isEmpty())text+="\n"+r.optString("update_reason");
        return card(c,EnrollmentResults.CHANNEL,heading(r),summary(r),text,open(c,id,false))
            .addAction(acknowledge(c,id,false,r.optInt("revision",1))).build();
    }
    static Notification advance(Context c,String id,JSONObject r){
        long left=Math.max(1000,r.optLong("begin")-MobileApi.serverNow());
        String title="待开放 · "+name(r),line=opening(r);
        return card(c,EnrollmentResults.CHANNEL,title,ActivityPoints.label(r)+" · "+line+" · "+place(r),
            line+"，已加入监视，尚未报名\n"+details(r),open(c,id,true))
            .setWhen(System.currentTimeMillis()+left).setUsesChronometer(true).setChronometerCountDown(true).setTimeoutAfter(left)
            .addAction(acknowledge(c,id,true,r.optInt("revision",1))).build();
    }
    static void upcoming(Context c) {
        SharedPreferences p=RecoveryWorker.prefs(c);
        if(!p.getBoolean("arrival_reminder",true)||!RecoveryWorker.enabled(c))return;
        long now=System.currentTimeMillis();
        synchronized(GrabLedger.LOCK){
            for(String id:new GrabLedger(p).ids("booked_ids")){
                String key="booked_"+id;
                if(p.getLong(key+"_remind_retry",0)>now)continue;
                boolean already=p.getBoolean(key+"_reminded",false);
                String topic=p.getBoolean("remote_push_enabled",false)?p.getString("ntfy_topic",""):"";
                boolean remote=!topic.isEmpty()&&!p.getBoolean(key+"_remind_remote",false);
                if(already&&!remote)continue;
                try{
                    JSONObject r=new JSONObject(p.getString(key,"{}"));
                    long left=GrabPolicy.parseTime(r.optString("start"))-now;
                    if(left<=0||left>24*3600_000L||r.optBoolean("inactive"))continue;
                    String title="即将参加 · "+name(r),text=details(r);
                    JSONObject result=EnrollmentResults.get(p,id);
                    if(result.optBoolean("clear_attendance"))continue;
                    Alerts.channels(c);
                    NotificationManager nm=c.getSystemService(NotificationManager.class);
                    NotificationChannel ch=nm.getNotificationChannel(GrabService.CHANNEL_ALERT);
                    boolean sent=already;
                    if(!already&&nm.areNotificationsEnabled()&&ch!=null&&ch.getImportance()!=NotificationManager.IMPORTANCE_NONE){
                        try{
                            nm.notify("attendance:"+id,0,card(c,GrabService.CHANNEL_ALERT,title,summary(r),text,open(c,id,false))
                                .setCategory(Notification.CATEGORY_REMINDER).setTimeoutAfter(left).build());
                            sent=true;
                        }catch(SecurityException denied){ /* keep retry eligible */ }
                    }
                    if(sent&&!already)p.edit().putBoolean(key+"_reminded",true).apply();
                    if(!sent||remote)p.edit().putLong(key+"_remind_retry",now+180000).apply();
                    else p.edit().remove(key+"_remind_retry").apply();
                    if(remote){
                        int revision=result.optInt("revision",1);
                        new Thread(()->{
                            boolean ok=Alerts.deliverRemoteOnly(c,topic,title,text);
                            synchronized(GrabLedger.LOCK){
                                if(ok&&EnrollmentResults.get(p,id).optInt("revision",1)==revision)
                                    p.edit().putBoolean(key+"_remind_remote",true).apply();
                            }
                        },"attendance-push").start();
                    }
                }catch(Exception unavailable){p.edit().putLong(key+"_remind_retry",now+180000).apply();}
            }
        }
    }
}
