package cn.local.jxda.assistant;
import android.content.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Authenticated reads only: this interface cannot enroll or cancel. */
final class EnrollmentRecovery {
    interface Portal { boolean loggedIn() throws Exception; JSONObject page(int page) throws Exception; JSONObject detail(String id) throws Exception; }
    interface Progress { void update(int page,int pages,int confirmed); }
    static final AtomicBoolean BUSY=new AtomicBoolean();
    static final AtomicLong GENERATION=new AtomicLong();
    static void cancel(){GENERATION.incrementAndGet();}
    static int sync(SharedPreferences p,Portal portal,Progress progress,java.util.function.BooleanSupplier current) throws Exception {
        if(!portal.loggedIn())throw new java.io.IOException("session_expired");
        Set<String> seen=new HashSet<>();int confirmed=0,pages=1;
        for(int page=1;page<=pages;page++) {
            if(!current.getAsBoolean())throw new java.io.IOException("cancelled");
            JSONObject payload=portal.page(page);JSONArray rows=payload.optJSONArray("data");
            if(rows==null)throw new java.io.IOException("invalid_search_payload");
            pages=Math.max(1,payload.optInt("totalPages",1));
            for(int i=0;i<rows.length();i++) {
                if(!current.getAsBoolean())throw new java.io.IOException("cancelled");
                JSONObject row=rows.optJSONObject(i);if(row==null||!Boolean.TRUE.equals(GrabPolicy.enrolled(row.opt("sfbm"))))continue;
                long listedEnd=GrabPolicy.parseTime(row.optString("hdjssj"));
                if(listedEnd>0&&listedEnd<=MobileApi.serverNow())continue;
                String id=row.optString("id");if(!id.matches("\\d{1,9}")||!seen.add(id))continue;
                JSONObject ext=portal.detail(id).optJSONObject("extend");
                if(ext==null||!Boolean.TRUE.equals(GrabPolicy.enrolled(ext.opt("sfbm")))||ext.optJSONObject("hd")==null)continue;
                if(!id.equals(ext.getJSONObject("hd").optString("id")))continue;
                long activityEnd=GrabPolicy.parseTime(ext.getJSONObject("hd").optString("hdjssj"));
                if(activityEnd>0&&activityEnd<=MobileApi.serverNow())continue;
                if(!portal.loggedIn())throw new java.io.IOException("session_expired");
                synchronized(GrabLedger.LOCK){
                    if(!current.getAsBoolean())throw new java.io.IOException("cancelled");
                    if (new GrabLedger(p).excluded(id)) continue;
                    JSONObject existing=EnrollmentResults.get(p,id),hd=ext.getJSONObject("hd");
                    if(existing.has("id")&&!existing.optBoolean("inactive")) {
                        new GrabLedger(p).booked(id,existing.toString());EnrollmentResults.refresh(p,id,hd);EnrollmentResults.registration(p,id,ext);
                    } else {
                        JSONObject record=new JSONObject().put("title",hd.optString("mc",id)).put("place",hd.optString("hddd"))
                            .put("start",hd.optString("hdkssj")).put("end",hd.optString("hdjssj")).put("notice_points",ActivityPoints.fromSchool(hd))
                            .put("source","restored").put("at",System.currentTimeMillis()).put("registered_at",EnrollmentResults.registeredAt(ext)).put("requirements",GrabPolicy.requirements(hd.optString("hdjj"))).put("description",EnrollmentResults.description(hd.optString("hdjj")));
                        new GrabLedger(p).booked(id,record.toString());
                    }
                    p.edit().putString("activity_status_"+id,"本人已报名，已从学校恢复记录").putLong("activity_checked_"+id,System.currentTimeMillis()).apply();
                }
                confirmed++;
            }
            progress.update(page,pages,confirmed);
        }
        if(!current.getAsBoolean())throw new java.io.IOException("cancelled");
        if(!portal.loggedIn())throw new java.io.IOException("session_expired");
        return confirmed;
    }
    static void start(Context context) {
        if(!BUSY.compareAndSet(false,true))return;
        Context c=context.getApplicationContext();SharedPreferences p=RecoveryWorker.prefs(c);long generation=GENERATION.incrementAndGet();
        p.edit().putString("sync_existing_status","正在同步尚未结束的已有报名（只读）").apply();
        new Thread(()->{
            try {
                int count=sync(p,new Portal(){
                    public boolean loggedIn()throws Exception{return MobileApi.loggedIn(c);}
                    public JSONObject page(int page)throws Exception{return MobileApi.search(c,"5",page,50);}
                    public JSONObject detail(String id)throws Exception{return MobileApi.detail(c,id);}
                },(page,pages,n)->p.edit().putString("sync_existing_status","同步已有报名："+page+"/"+pages+" 页，已确认 "+n+" 条").apply(),()->GENERATION.get()==generation);
                p.edit().putLong("sync_existing_completed_at",System.currentTimeMillis()).putString("sync_existing_status","已从学校确认 "+count+" 条未结束的已有报名；没有提交或取消活动").apply();
                Alerts.send(c,"二课报名记录已同步","已回查确认 "+count+" 条已有报名，可在助手中查看。此次没有提交或取消报名。",74131);
            }catch(Exception error){
                p.edit().putString("sync_existing_status","cancelled".equals(error.getMessage())?"已有报名同步已暂停":MobileApi.isSessionError(error.getMessage())?"同步需要有效登录，请先登录后重试":"同步暂未完成；已确认记录保留，可稍后重试").apply();
            }finally{BUSY.set(false);}
        },"restore-existing-enrollments").start();
    }
}
