package cn.local.jxda.assistant;

import android.content.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;
import org.json.*;

/** The student activity detail uses yjf. It is a flag, never an amount or an award receipt. */
final class ActivityPoints {
    static String fromSchool(JSONObject hd){
        Boolean flag=GrabPolicy.enrolled(hd.opt("yjf"));
        return flag==null?"积分未公布":flag?"有积分":"无积分";
    }
    static String label(JSONObject record){
        String status=record.optString("notice_points");
        if("有积分".equals(status)||"无积分".equals(status))return status;
        return "积分未公布";
    }
    static String attendance(JSONObject r){
        String description=GrabPolicy.plain(r.optString("description"));
        if(description.isEmpty())return "";
        for(String part:description.split("[。！？;；]")){
            Matcher m=Pattern.compile("签到|签退|签出|打卡").matcher(part);
            if(m.find()){
                int begin=Math.max(0,m.start()-30),end=Math.min(part.length(),m.start()+42);
                return (begin>0?"…":"")+part.substring(begin,end)+(end<part.length()?"…":"");
            }
        }
        return "";
    }

    // Only enrich records already on this device. Never infer participation from presence/absence here.
    static int fillHistory(SharedPreferences p,JSONArray rows)throws JSONException {
        if(rows==null)return 0;
        int count=0;
        synchronized(GrabLedger.LOCK){
            Set<String> ids=new GrabLedger(p).ids("booked_ids");
            SharedPreferences.Editor edit=p.edit();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i),hd=row==null?null:row.optJSONObject("hdjl");
                if(hd==null)continue;
                String id=hd.optString("id");
                if(!ids.contains(id)||!id.matches("\\d{1,9}"))continue;
                JSONObject result=EnrollmentResults.get(p,id);
                if(!id.equals(result.optString("id"))||result.optBoolean("inactive")||result.has("notice_points"))continue;
                JSONObject booked=new JSONObject(p.getString("booked_"+id,"{}"));
                if(!booked.has("title")||!result.optString("title").equals(hd.optString("mc")))continue;
                String label=fromSchool(hd);
                result.put("notice_points",label);booked.put("notice_points",label);
                edit.putString(EnrollmentResults.PREFIX+id,result.toString()).putString("booked_"+id,booked.toString());
                count++;
            }
            if(count>0)edit.apply();
        }
        return count;
    }
    private static final AtomicBoolean busy=new AtomicBoolean();
    static void fillMissing(Context context){
        Context c=context.getApplicationContext();SharedPreferences p=RecoveryWorker.prefs(c);
        long now=System.currentTimeMillis();
        if(p.getLong("points_history_retry",0)>now||!RecoveryWorker.enabled(c)||!busy.compareAndSet(false,true))return;
        p.edit().putLong("points_history_retry",now+900000).apply();
        new Thread(()->{
            try{
                boolean missing=false;
                for(String id:new GrabLedger(p).ids("booked_ids")){
                    if(!EnrollmentResults.get(p,id).has("notice_points")){missing=true;break;}
                }
                if(missing){
                    String session=MobileApi.cookie(p);
                    if(session.isEmpty()||!RecoveryWorker.enabled(c))return;
                    JSONObject form=new JSONObject().put("queryType","1").put("hdfl","").put("ffzt","").put("keyword","");
                    JSONObject data=MobileApi.requireOk(MobileApi.postWithCookie("wdhd",form,session),"wdhd");
                    if(!session.equals(MobileApi.cookie(p))||!RecoveryWorker.enabled(c))return;
                    fillHistory(p,data.getJSONObject("extend").getJSONArray("list"));
                }
                p.edit().putLong("points_history_retry",System.currentTimeMillis()+86400000L).apply();
            }catch(Exception unavailable){ /* optional history enrichment retries separately from live monitoring */ }
            finally{busy.set(false);}
        },"erke-history-points").start();
    }
}
