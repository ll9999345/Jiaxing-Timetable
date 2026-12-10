package cn.local.zfjw.schedule;

import android.content.*;
import org.json.*;
import java.io.IOException;
import java.time.LocalDate;

/** Each refresh batch chooses one source. Phone mode never calls the Mac or any proxy. */
public final class AcademicDataSource {
    final Context context;final SharedPreferences prefs;final boolean phone;final JwClient school;final String accountSnapshot,calendarTerm;
    public AcademicDataSource(Context context){this.context=context.getApplicationContext();prefs=context.getSharedPreferences("zfjw",0);phone=phone(prefs);school=phone?new JwClient(context):null;accountSnapshot=prefs.getString("academic_account_enc","");JSONObject oldTerm=cached("schedule").optJSONObject("term");calendarTerm=prefs.getString("phone_calendar_term",oldTerm==null?"":oldTerm.optString("label"));}
    public static boolean phone(SharedPreferences prefs){return prefs.getBoolean("phone_direct",true);}
    public static boolean configured(Context context){SharedPreferences p=context.getSharedPreferences("zfjw",0);return phone(p)||!Api.base(p).isEmpty();}
    JSONObject cached(String key){try{return new JSONObject(prefs.getString("cache_"+key,"{}"));}catch(Exception e){return new JSONObject();}}
    public JSONObject get(String key,boolean force)throws Exception {
        JSONObject result;
        if(phone){
            switch(key){
                case "schedule":result=school.schedule();break;
                case "grades":result=school.grades();break;
                case "exams":result=school.exams();break;
                case "notices":{
                    result=PhoneNotices.collect(context,cached("notices"));JSONObject state=new JSONObject().put("name","教务系统").put("checked_at",System.currentTimeMillis()/1000);
                    try{
                        JSONArray rows=school.notices(),all=result.getJSONArray("items");
                        java.util.Map<String,JSONObject> merged=new java.util.LinkedHashMap<>();
                        for(int i=0;i<all.length();i++)PhoneNotices.putNotice(merged,all.getJSONObject(i));
                        for(int i=0;i<rows.length();i++)PhoneNotices.putNotice(merged,rows.getJSONObject(i));
                        result.put("items",PhoneNotices.ordered(merged.values()));
                        state.put("count",rows.length()).put("status","ok").put("error","");
                    }
                    catch(Exception e){state.put("count",0).put("status","error").put("error","教务系统通知暂未更新");}
                    result.getJSONArray("sources").put(state);result.put("count",result.getJSONArray("items").length());break;
                }
                case "today":{
                    LocalDate now=ScheduleData.today();JSONObject schedule=cached("schedule"),term=schedule.optJSONObject("term");
                    JSONObject current=JwParser.currentTerm(now);if(term==null||!current.getString("label").equals(term.optString("label")))throw new IOException("academic_calendar_missing");
                    String week1=prefs.getString("week1","");LocalDate first=ScheduleData.monday(cached("today"),week1);
                    if(first==null||!calendarTerm.equals(current.getString("label")))throw new IOException("academic_calendar_missing");
                    prefs.edit().putString("phone_calendar_term",calendarTerm).apply();
                    result=new JSONObject().put("date",now.toString()).put("week",ScheduleData.week(first,now)).put("term",current);break;
                }
                default:throw new IOException("unknown_academic_resource");
            }
            if(!accountSnapshot.equals(prefs.getString("academic_account_enc",""))||!phone(prefs))throw new IOException("academic_connection_changed");
            result.put("sync_source","phone_school_direct");
        }else{
            String path="/api/"+key+(key.equals("grades")?"?all=1&":key.equals("notices")?"?limit=1000&":"?")+(force?"refresh=1":"");
            result=Api.get(prefs,path);
            if(key.equals("notices")&&force){if(result.optBoolean("all_sources_failed",false)||result.getJSONArray("items").length()==0)throw new IOException("notice_sources_unavailable");result=Api.get(prefs,"/api/notices?limit=1000");}
            result.put("sync_source","personal_service");
        }
        ScheduleData.validate(key,result);return result;
    }
    public static String problem(Exception e,boolean phone){
        if(!phone)return Api.problem(e);
        String message=e.getMessage()==null?"":e.getMessage();
        if(CampusProfile.XMUT&&(e instanceof java.net.ConnectException||e instanceof java.net.SocketTimeoutException||e instanceof java.net.UnknownHostException||message.startsWith("academic_http_")||e instanceof javax.net.ssl.SSLException))return "暂时无法连接厦门理工教务。请先连接校园网或学校官方 VPN，再点击同步；现有内容保留。";
        switch(message){
            case "academic_account_missing":return "请在“我的 → 教务账号”保存学校教务系统账号，随后手机会自动同步。";
            case "academic_credentials_rejected":return "学校拒绝了教务账号或密码。请在“我的 → 教务账号”核对，已暂停自动重试以避免锁号。";
            case "academic_login_cooldown":return "登录连续失败后已暂缓重试；检查教务账号后会立即恢复。";
            case "academic_captcha_failed":return "本机验证码识别暂未通过，5 分钟后自动重试。已保留上次内容。";
            case "academic_slider_required":case "academic_external_login":case "academic_login_changed":return "学校登录方式发生变化，需要重新适配；已保留本机内容。";
            case "academic_rate_limited":return "学校暂时限制请求频率，稍后自动重试。";
            case "academic_calendar_missing":return "学期起始周尚未核对，已保留原课表的日期设置。";
            case "notice_sources_unavailable":return "学校通知网站暂时无法连接，已保留上次通知。";
            default:return e instanceof JSONException||e instanceof IllegalArgumentException?"学校返回的数据不完整，已保留原有内容。":"手机暂时连不上学校网站，联网后会自动重试。";
        }
    }
}
