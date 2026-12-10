package cn.local.jxda.assistant;

import android.app.*;
import android.content.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Durable per-activity results. A posted notification is never a read receipt. */
final class EnrollmentResults {
    static final String PREFIX="enrollment_result_", CHANNEL="enrollment_results";
    static final Object LOCK=GrabLedger.LOCK;
    static final Set<String> SENDING=ConcurrentHashMap.newKeySet();
    interface Local { boolean post(Context c,String id,JSONObject result) throws Exception; }
    static Local local=EnrollmentResults::post;
    static Alerts.Publisher publisher=Ntfy::publish;
    static int notificationId(String id){return 1_000_000+Integer.parseInt(id);}

    static JSONObject get(SharedPreferences p,String id) {
        try{return new JSONObject(p.getString(PREFIX+id,"{}"));}catch(Exception e){return new JSONObject();}
    }
    static void queue(SharedPreferences p,SharedPreferences.Editor edit,String id,String booking) {
        if((p.contains(PREFIX+id)&&!get(p,id).optBoolean("inactive"))||booking==null)return;
        try {
            JSONObject r=new JSONObject(booking).put("id",id).put("ack_at",0).put("revision",get(p,id).optInt("revision",0)+1)
                    .put("local_attempts",0).put("remote_attempts",0)
                    .put("next_local_at",0).put("next_remote_at",0);
            if("restored".equals(r.optString("source")))r.put("restored_quiet_revision",r.optInt("revision"))
                    .put("local_status","restored_in_app_not_resent").put("share_status","restored_record_not_resent");
            edit.putString(PREFIX+id,r.toString());
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    static void migrate(Context c) {
        SharedPreferences p=RecoveryWorker.prefs(c);
        synchronized(GrabLedger.LOCK) {
            SharedPreferences.Editor edit=p.edit();
            for(String id:p.getStringSet("booked_ids",Collections.emptySet())) {
                try {
                    JSONObject r=new JSONObject(p.getString("booked_"+id,"{}"));
                    if(!r.has("title"))continue;
                    if(!r.has("source"))r.put("source","legacy");
                    queue(p,edit,id,r.toString());
                }catch(JSONException ignored){}
            }
            edit.apply();
        }
    }
    static int unread(SharedPreferences p) {
        int n=0;
        for(String key:p.getAll().keySet())if(key.startsWith(PREFIX)){
            JSONObject r=get(p,key.substring(PREFIX.length()));if(!r.optBoolean("inactive")&&r.optLong("ack_at")==0)n++;
        }
        return n;
    }
    static void requirements(SharedPreferences p,String id,String value) {
        if(value.isEmpty())return;
        try{revise(p,id,new JSONObject().put("requirements",value));}catch(JSONException ignored){}
    }
    static void refresh(SharedPreferences p,String id,JSONObject hd) {
        try{revise(p,id,new JSONObject().put("title",hd.optString("mc",id)).put("place",hd.optString("hddd"))
                .put("start",hd.optString("hdkssj")).put("end",hd.optString("hdjssj")).put("notice_points",ActivityPoints.fromSchool(hd))
                .put("requirements",GrabPolicy.requirements(hd.optString("hdjj"))).put("description",description(hd.optString("hdjj"))));}catch(JSONException ignored){}
    }
    static String description(String raw) {
        String value=android.text.Html.fromHtml(raw==null?"":raw,android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                .replace('\uFFFC',' ').replace('\u00a0',' ').replaceAll("\\n{3,}","\n\n").trim();
        if(raw!=null&&raw.toLowerCase(java.util.Locale.ROOT).contains("<img"))value+="\n\n简介含图片或二维码，请点‘打开学校详情’查看原图。";
        return value;
    }
    static long registeredAt(JSONObject extend) {
        JSONObject booking=extend==null?null:extend.optJSONObject("hdbm");
        return booking==null?0:GrabPolicy.parseTime(booking.optString("bmsj"));
    }
    // Enrich the audit record without replaying an old success notification.
    static void registration(SharedPreferences p,String id,JSONObject extend) {
        long time=registeredAt(extend);if(time<=0)return;
        synchronized(LOCK){
            JSONObject r=get(p,id);if(!r.has("id")||r.optBoolean("inactive")||r.optLong("registered_at")==time)return;
            try{
                JSONObject booking=new JSONObject(p.getString("booked_"+id,"{}"));
                r.put("registered_at",time);booking.put("registered_at",time);
                p.edit().putString(PREFIX+id,r.toString()).putString("booked_"+id,booking.toString()).apply();
            }catch(JSONException ignored){}
        }
    }
    static String preciseTime(long time) {
        return java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.of("Asia/Shanghai"))
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
    static String enrollmentTime(JSONObject r) {
        if(r.optLong("registered_at")>0)return "报名成功："+preciseTime(r.optLong("registered_at"))+"（学校记录，北京时间）";
        if("automatic".equals(r.optString("source"))&&r.optLong("at")>0)
            return "助手回查确认："+preciseTime(r.optLong("at"))+"（学校未返回报名时间）";
        return "报名成功时间：原始时间未恢复";
    }
    static String details(JSONObject r) {
        return enrollmentTime(r)+"\n举办时间："+(r.optString("start").isEmpty()?"待学校公布":ShareChannel.time(r.optString("start")))
                +(r.optString("end").isEmpty()?"":" 至 "+ShareChannel.time(r.optString("end")))+"（北京时间）"
                +"\n地点："+(r.optString("place").isEmpty()?"待学校公布":r.optString("place"));
    }
    static void revise(SharedPreferences p,String id,JSONObject values) {
        synchronized(LOCK) {
            JSONObject r=get(p,id);if(!r.has("id")||r.optBoolean("inactive"))return;
            try {
                List<String> changes=new ArrayList<>();boolean changed=false,enriched=false;JSONObject booking=new JSONObject(p.getString("booked_"+id,"{}"));
                for(Iterator<String> it=values.keys();it.hasNext();) {
                    String key=it.next();boolean same=r.optString(key).equals(values.optString(key));
                    if(("description".equals(key)||"notice_points".equals(key))&&!r.has(key)){r.put(key,values.get(key));booking.put(key,values.get(key));enriched=true;continue;}
                    if(!same){
                        String label;
                        switch(key){
                            case "start":case "end":label="时间";break;
                            case "place":label="地点";break;
                            case "requirements":label="参加要求";break;
                            case "description":label="活动简介";break;
                            case "notice_points":label="活动信息";break;
                            case "title":label="名称";break;
                            default:label="活动信息";
                        }
                        if(!changes.contains(label))changes.add(label);
                        changed=true;r.put(key,values.get(key));booking.put(key,values.get(key));}
                }
                if(!changed){if(enriched)p.edit().putString(PREFIX+id,r.toString()).putString("booked_"+id,booking.toString()).apply();return;}
                r.put("revision",r.optInt("revision",1)+1).put("ack_at",0).put("local_post_count",0).put("local_attempts",0).put("next_local_at",0)
                        .put("remote_accepted_at",0).put("remote_attempts",0).put("next_remote_at",0).put("updated_at",System.currentTimeMillis())
                        .put("update_reason",String.join("、",changes)+"已更新，请核对");
                for(String key:Arrays.asList("local_posted_at","local_status","remote_status","remote_failed_at"))r.remove(key);
                SharedPreferences.Editor edit=p.edit().putString("booked_"+id,booking.toString());
                if(changes.contains("时间")||changes.contains("地点")){
                    r.put("clear_attendance",true);
                    edit.remove("booked_"+id+"_reminded").remove("booked_"+id+"_remind_remote").remove("booked_"+id+"_remind_retry");
                }
                if(!edit.putString(PREFIX+id,r.toString()).commit())p.edit().putString("grab_status","活动变更未能保存，请检查手机存储").apply();
            }catch(JSONException ignored){}
        }
    }
    static String source(JSONObject r) {
        if(r.optBoolean("inactive"))return "已取消或平台已显示未报名；已停止重报和结果提醒";
        String value=r.optString("source");
        return "automatic".equals(value)?"助手提交后回查确认":
                "existing".equals(value)?"同步已有报名（本次未提交）":"restored".equals(value)?"从学校恢复已有报名（原提交来源已丢失，本次未提交）":"test".equals(value)?"通知链路验证（未报名）":"历史已报记录（提交来源未记录）";
    }
    static String title(JSONObject r) {return "automatic".equals(r.optString("source"))?"二课自动报名已确认":"test".equals(r.optString("source"))?"二课通知验证":"二课已报名记录";}
    static String body(JSONObject r) {
        String next=ActivityNotice.followUp(r);
        return r.optString("title","活动")+"\n"+ActivityPoints.label(r)+"\n"+details(r)+"\n"+source(r)
                +(r.optString("update_reason").isEmpty()?"":"\n"+r.optString("update_reason"))
                +(next.isEmpty()?"":"\n后续要求："+next)+"\n请在助手中查看并确认收到。";
    }
    static void channels(Context c) {
        NotificationChannel ch=new NotificationChannel(CHANNEL,"报名结果与未读提醒",NotificationManager.IMPORTANCE_HIGH);
        ch.enableVibration(true);
        ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).createNotificationChannel(ch);
    }
    static boolean post(Context c,String id,JSONObject r) {
        channels(c);
        NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel channel=nm.getNotificationChannel(CHANNEL);
        if(!nm.areNotificationsEnabled()||channel==null||channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        nm.notify(notificationId(id),ActivityNotice.result(c,id,r));
        return true;
    }
    static void acknowledge(Context c,String id) {
        if(id==null||!id.matches("\\d{1,9}"))return;
        synchronized(LOCK){
            SharedPreferences p=RecoveryWorker.prefs(c);JSONObject r=get(p,id);
            if(!r.has("id"))return;
            try{r.put("ack_at",System.currentTimeMillis());p.edit().putString(PREFIX+id,r.toString()).apply();}catch(JSONException ignored){}
        }
        ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(notificationId(id));
    }
    private static final Set<String> retired=new HashSet<>(); // guarded by LOCK
    static void pump(Context context) {
        Context c=context.getApplicationContext();SharedPreferences p=RecoveryWorker.prefs(c);
        for(String key:p.getAll().keySet()) {
            if(!key.startsWith(PREFIX))continue;
            String id=key.substring(PREFIX.length());
            synchronized(LOCK) {
                JSONObject r=get(p,id);long now=System.currentTimeMillis();
                if(r.optBoolean("inactive")){
                    if(retired.add(id)){
                        NotificationManager nm=c.getSystemService(NotificationManager.class);
                        nm.cancel(notificationId(id));nm.cancel("attendance:"+id,0);
                    }
                    continue;
                }
                retired.remove(id);
                if(r.optBoolean("clear_attendance")){
                    c.getSystemService(NotificationManager.class).cancel("attendance:"+id,0);
                    r.remove("clear_attendance");p.edit().putString(key,r.toString()).apply();
                }
                if(quietRecovery(r))continue;
                ShareChannel.pump(c,p,id,r);r=get(p,id);
                if(r.optLong("ack_at")>0)continue;
                try {
                    int attempts=r.optInt("local_attempts");
                    if(r.optInt("local_post_count")<(p.getBoolean("repeat_unread",false)?3:1)&&now>=r.optLong("next_local_at")) {
                        boolean sent;
                        try{sent=local.post(c,id,r);}catch(Exception e){sent=false;}
                        r.put("local_attempts",attempts+1).put("local_status",sent?"posted_unconfirmed":"blocked_or_failed")
                                .put("local_checked_at",now).put("next_local_at",now+(attempts==0?180_000:600_000));
                        if(sent)r.put("local_posted_at",now).put("local_post_count",r.optInt("local_post_count")+1);
                        if(!p.edit().putString(key,r.toString()).commit())p.edit().putString("grab_status","提醒记录未能保存，请检查手机存储").apply();
                    }
                    String topic=p.getBoolean("remote_push_enabled",false)?p.getString("ntfy_topic",""):"";
                    int tries=r.optInt("remote_attempts");
                    if(!topic.isEmpty()&&r.optLong("remote_accepted_at")==0&&tries<6&&now>=r.optLong("next_remote_at")&&SENDING.add(id)) {
                        r.put("remote_attempts",tries+1).put("next_remote_at",now+GrabPolicy.backoff(tries+1,60_000,3600_000));
                        if(!p.edit().putString(key,r.toString()).commit()){SENDING.remove(id);continue;}
                        final String heading=ActivityNotice.heading(r),message=body(r);
                        final int revision=r.optInt("revision",1);
                        new Thread(()->{
                            try{
                                if(!p.getBoolean("remote_push_enabled",false)||!topic.equals(p.getString("ntfy_topic","")))return;
                                JSONObject current=get(p,id);
                                if(current.optBoolean("inactive")||current.optInt("revision",1)!=revision)return;
                                boolean ok=publisher.publish(topic,heading,message);
                                synchronized(LOCK){
                                    JSONObject latest=get(p,id);
                                    if(latest.optInt("revision",1)!=revision)return;
                                    latest.put("remote_status",ok?"server_accepted_receipt_unknown":"failed_will_retry");
                                    latest.put(ok?"remote_accepted_at":"remote_failed_at",System.currentTimeMillis());
                                    if(!p.edit().putString(key,latest.toString()).commit())p.edit().putString("grab_status","推送回执未能保存，请检查手机存储").apply();
                                }
                            }catch(Exception ignored){}finally{SENDING.remove(id);}
                        },"result-notification").start();
                    }
                }catch(JSONException ignored){}
            }
        }
    }
    static boolean quietRecovery(JSONObject r) {
        return r.optInt("restored_quiet_revision",0)>=r.optInt("revision",1);
    }
}
