package cn.local.zfjw.schedule;

import android.content.*;
import android.webkit.CookieManager;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Read-only school client. Academic credentials and session cookies go only to jwzx over TLS. */
public final class JwClient {
    static final String BASE=CampusProfile.ORIGIN,LOGIN="/jwglxt/xtgl/login_slogin.html",INDEX="/jwglxt/xtgl/index_initMenu.html";
    static final String SCHEDULE="/jwglxt/kbcx/xskbcx_cxXsKb.html",GRADES="/jwglxt/cjcx/cjcx_cxDgXscj.html",EXAMS="/jwglxt/kwgl/kscx_cxXsksxxIndex.html";
    private final Context context;
    private final SharedPreferences prefs;
    private final CookieManager cookies;
    private boolean checked;
    private Exception authFailure;
    public JwClient(Context context){this.context=context.getApplicationContext();prefs=context.getSharedPreferences("zfjw",0);cookies=CookieManager.getInstance();cookies.setAcceptCookie(true);}
    public static void clearSession(){
        CookieManager jar=CookieManager.getInstance();String raw=jar.getCookie(BASE+INDEX);
        if(raw!=null)for(String entry:raw.split(";")){String name=entry.split("=",2)[0].trim();for(String path:new String[]{"/","/jwglxt","/jwglxt/"})jar.setCookie(BASE+LOGIN,name+"=; Path="+path+"; Max-Age=0"+(CampusProfile.XMUT?"":"; Secure"));}
        jar.flush();
    }
    static boolean trusted(String address){return CampusProfile.trustedAcademic(address,CampusProfile.XMUT);}

    static String form(Map<String,String> fields)throws Exception {StringJoiner out=new StringJoiner("&");for(Map.Entry<String,String> e:fields.entrySet())out.add(URLEncoder.encode(e.getKey(),"UTF-8")+"="+URLEncoder.encode(e.getValue(),"UTF-8"));return out.toString();}
    static class Response {final String url;final byte[] bytes;Response(String url,byte[] bytes){this.url=url;this.bytes=bytes;}String text(){return new String(bytes,StandardCharsets.UTF_8);}}
    Response request(String path,Map<String,String> fields)throws Exception {
        String address=(path.startsWith("https://")||path.startsWith("http://"))?path:BASE+path;
        for(int redirect=0;redirect<6;redirect++){
            if(Thread.currentThread().isInterrupted())throw new IOException("cancelled");
            if(!trusted(address))throw new IOException("academic_external_login");
            HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();c.setConnectTimeout(8000);c.setReadTimeout(16000);c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/111 Mobile Safari/537.36");
            boolean loginRequest=address.contains("/xtgl/login_")||address.contains("/kaptcha");
            c.setRequestProperty("Referer",BASE+(loginRequest?LOGIN:INDEX));c.setRequestProperty("Accept","application/json, text/html;q=0.9, */*;q=0.8");
            String cookie=cookies.getCookie(address);if(cookie!=null)c.setRequestProperty("Cookie",cookie);
            try{
                if(fields!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded;charset=UTF-8");c.setRequestProperty("Origin",BASE);if(!loginRequest)c.setRequestProperty("X-Requested-With","XMLHttpRequest");try(OutputStream out=c.getOutputStream()){out.write(form(fields).getBytes(StandardCharsets.UTF_8));}}
                int status=c.getResponseCode();
                for(Map.Entry<String,List<String>> h:c.getHeaderFields().entrySet())if("Set-Cookie".equalsIgnoreCase(h.getKey()))for(String value:h.getValue())cookies.setCookie(address,value);
                if(status==401||status==901)throw new IOException("academic_session_expired");
                if(status==429)throw new IOException("academic_rate_limited");
                if(status>=300&&status<400){String location=c.getHeaderField("Location");if(location==null)throw new IOException("academic_redirect");address=new URL(new URL(address),location).toString();fields=null;continue;}
                if(status!=200)throw new IOException("academic_http_"+status);
                try(InputStream in=c.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                    byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new IOException("cancelled");if(bytes.size()+n>4*1024*1024)throw new IOException("academic_response_size");bytes.write(b,0,n);}
                    return new Response(address,bytes.toByteArray());
                }
            }finally{c.disconnect();}
        }
        throw new IOException("academic_redirect_loop");
    }
    static boolean loggedIn(Response response){String s=response.text();return !response.url.contains("login_slogin")&&s.length()>500&&response.url.contains("index_")&&Jsoup.parse(s).selectFirst("input[name=yhm], input#yhm")==null;}
    void ensure()throws Exception {
        if(authFailure!=null)throw authFailure;
        if(checked)return;
        try{
            if(!AcademicAccount.saved(context))throw new IOException("academic_account_missing");
            try{if(loggedIn(request(INDEX,null))){checked=true;return;}}
            catch(IOException e){if(!"academic_session_expired".equals(e.getMessage()))throw e;}
            login();checked=true;
        }catch(Exception e){authFailure=e;throw e;}
    }
    void login()throws Exception {
        if(System.currentTimeMillis()<prefs.getLong("academic_login_cooldown",0))throw new IOException("academic_login_cooldown");
        JSONObject account=AcademicAccount.load(context);if(!AcademicAccount.saved(context))throw new IOException("academic_account_missing");
        for(int attempt=0;attempt<3;attempt++){
            Response page=request(LOGIN,null);Document document=Jsoup.parse(page.text(),page.url);
            if(document.selectFirst("input[name=yhm], input#yhm")==null)throw new IOException("academic_login_changed");
            Map<String,String> fields=new LinkedHashMap<>();
            for(Element input:document.select("input[name]"))if(!input.attr("name").equals("mm"))fields.put(input.attr("name"),input.attr("value"));
            if(page.text().contains("zfcaptchaLogin"))throw new IOException("academic_slider_required");
            JSONObject key=new JSONObject(request("/jwglxt/xtgl/login_getPublicKey.html?time="+System.currentTimeMillis(),null).text());
            fields.put("yhm",account.getString("user"));fields.put("mm",JwParser.encrypt(account.getString("password"),key.getString("modulus"),key.optString("exponent","AQAB")));fields.put("language","zh_CN");
            if(document.selectFirst("input[name=yzm]")!=null){
                byte[] image=request("/jwglxt/kaptcha?time="+System.currentTimeMillis(),null).bytes;
                if(image.length>262144)throw new IOException("captcha_size");
                long began=System.currentTimeMillis();String code=MobileCaptcha.recognize(context,image);
                prefs.edit().putLong("academic_ocr_at",began).putLong("academic_ocr_ms",System.currentTimeMillis()-began).putString("academic_ocr_engine","ddddocr_on_device").apply();
                if(code==null||!code.matches("[A-Za-z0-9]{4,6}"))continue;
                fields.put("yzm",code);
            }
            Response response=request(LOGIN,fields);String visible=Jsoup.parse(response.text()).text();
            if(visible.contains("密码错误")||visible.contains("用户名或密码不正确")||visible.contains("用户名或密码错误")||visible.contains("用户不存在")||visible.contains("账号被锁定")||visible.contains("账户已锁定")||visible.contains("该用户已被禁用")){
                cooldown(30);throw new IOException("academic_credentials_rejected");
            }
            if(visible.contains("验证码错误")||visible.contains("验证码不正确")||visible.contains("验证码已失效")||visible.contains("验证码过期"))continue;
            if(loggedIn(response)||loggedIn(request(INDEX,null))){cookies.flush();prefs.edit().remove("academic_login_cooldown").putLong("academic_auth_verified_at",System.currentTimeMillis()).apply();return;}
            cooldown(10);throw new IOException("academic_login_rejected");
        }
        cooldown(5);throw new IOException("academic_captcha_failed");
    }
    void cooldown(int minutes){prefs.edit().putLong("academic_login_cooldown",System.currentTimeMillis()+minutes*60_000L).apply();}
    JSONObject json(String path,Map<String,String> form)throws Exception {
        ensure();
        for(int attempt=0;attempt<2;attempt++){
            try{
                Response response=request(path,form);
                if(response.url.contains("login_slogin")||response.text().contains("id=\"yhm\""))throw new IOException("academic_session_expired");
                return new JSONObject(response.text());
            }catch(IOException e){
                if(!"academic_session_expired".equals(e.getMessage())||attempt>0)throw e;
                try{login();}catch(Exception failure){authFailure=failure;throw failure;}
            }
        }
        throw new IOException("academic_session_expired");
    }
    public JSONObject schedule()throws Exception {
        JSONObject term=JwParser.currentTerm(ScheduleData.today());Map<String,String> data=new LinkedHashMap<>();data.put("xnm",term.getString("xnm"));data.put("xqm",term.getString("xqm"));data.put("kzlx","ck");
        JSONObject payload=json(SCHEDULE+"?gnmkdm=N2151",data);JSONArray raw=payload.optJSONArray("kbList");if(raw==null)raw=payload.optJSONArray("items");if(raw==null)throw new JSONException("academic_schedule_invalid");
        JSONArray rows=new JSONArray();for(int i=0;i<raw.length();i++)rows.put(JwParser.course(raw.getJSONObject(i)));
        JSONObject result=new JSONObject().put("courses",rows).put("count",rows.length()).put("term",term).put("updated_at",System.currentTimeMillis()/1000);
        if(CampusProfile.XMUT)try{
            JSONArray slots=new JSONArray(request("/jwglxt/kbcx/xskbcx_cxRjc.html?gnmkdm=N2151",data).text());
            result.put("time_slots",JwParser.timeSlots(slots,rows));
        }catch(Exception e){result.put("time_slots_status","学校作息未读取成功，请在作息设置核对；不套用嘉大时间");}
        return result;
    }
    JSONArray pages(String endpoint,String module,Map<String,String> query)throws Exception {
        JSONArray rows=new JSONArray();String previous="";
        for(int page=1;page<=30;page++){
            Map<String,String> data=new LinkedHashMap<>(query);data.put("_search","false");data.put("queryModel.showCount","100");data.put("queryModel.currentPage",""+page);data.put("queryModel.sortName","");data.put("queryModel.sortOrder","asc");data.put("time","0");
            JSONObject payload=json(endpoint+"?doType=query&gnmkdm="+module,data);JSONArray items=payload.optJSONArray("items");if(items==null)throw new JSONException("academic_rows_invalid");
            String signature=items.toString();if(page>1&&items.length()>0&&signature.equals(previous))throw new IOException("academic_pagination_repeated");previous=signature;
            for(int i=0;i<items.length();i++)rows.put(items.getJSONObject(i));
            int total=payload.optInt("totalResult",-1);
            if(items.length()==0){if(total>rows.length())throw new IOException("academic_page_incomplete");return rows;}
            if((total>=0&&rows.length()>=total)||(total<0&&items.length()<100))return rows;
        }
        throw new IOException("academic_page_limit");
    }
    public JSONObject grades()throws Exception {
        // Blank term filters are supported by the school's actual endpoint: no guessed term limit.
        Map<String,String> data=new LinkedHashMap<>();data.put("xnm","");data.put("xqm","");return JwParser.grades(pages(GRADES,"N305005",data));
    }
    public JSONObject exams()throws Exception {
        JSONObject term=JwParser.currentTerm(ScheduleData.today());Map<String,String> data=new LinkedHashMap<>();data.put("xnm",term.getString("xnm"));data.put("xqm",term.getString("xqm"));
        JSONArray raw=pages(EXAMS,"N358105",data),rows=new JSONArray();for(int i=0;i<raw.length();i++)rows.put(JwParser.exam(raw.getJSONObject(i)));
        return new JSONObject().put("exams",rows).put("count",rows.length()).put("term",term).put("updated_at",System.currentTimeMillis()/1000);
    }
    public JSONArray notices()throws Exception {
        ensure();Response page=request(INDEX,null);if(!loggedIn(page))throw new IOException("academic_session_expired");
        Document doc=Jsoup.parse(page.text(),BASE);JSONArray rows=new JSONArray();Set<String> seen=new HashSet<>();
        for(Element e:doc.select("a[href]")){
            String path=e.attr("href"),title=e.hasAttr("title")?e.attr("title"):e.text();
            if(!path.toLowerCase(Locale.ROOT).contains("tzgg")||title.length()<6)continue;
            String url=new URL(new URL(BASE+"/"),path).toString();if(!trusted(url)||!seen.add(url))continue;
            Element block=e.closest("li,tr");String date=block==null?"":PhoneNotices.date(block.text().replace(e.text(),""));
            rows.put(new JSONObject().put("title",title).put("url",url).put("date",date).put("source","教务系统").put("key","教务系统|"+url));
        }
        return rows;
    }
}
