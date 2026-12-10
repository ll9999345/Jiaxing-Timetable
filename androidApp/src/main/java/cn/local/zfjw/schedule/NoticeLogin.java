package cn.local.zfjw.schedule;

import android.content.*;
import android.webkit.CookieManager;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded normal CAS authentication. Only the school CAS host receives credentials. */
public final class NoticeLogin {
    static final String CAS_HOST="newca.zjxu.edu.cn",CAS_BASE="https://newca.zjxu.edu.cn";
    static final Set<String> SITES=new HashSet<>(Arrays.asList("jwc.zjxu.edu.cn","cy.zjxu.edu.cn","medicine.zjxu.edu.cn",
        "jjxy.zjxu.edu.cn","sxy.zjxu.edu.cn","mkszyxy.zjxu.edu.cn","jxgcxy.zjxu.edu.cn","xxxy.zjxu.edu.cn","aic.zjxu.edu.cn",
        "sjkxxy.zjxu.edu.cn","sjxy.zjxu.edu.cn","cbcse.zjxu.edu.cn","cfxy.zjxu.edu.cn","ccea.zjxu.edu.cn","wfxy.zjxu.edu.cn",
        "cfs.zjxu.edu.cn","sfxy.zjxu.edu.cn","gjy.zjxu.edu.cn","cjy.zjxu.edu.cn","tyyjxb.zjxu.edu.cn","kjc.zjxu.edu.cn","jsfz.zjxu.edu.cn"));
    public static boolean supported(String value){try{normalize(value);return true;}catch(Exception e){return false;}}
    static final AtomicBoolean BUSY=new AtomicBoolean();
    public interface Progress {void update(String message);boolean cancelled();}
    public static String normalize(String value) throws Exception {
        URI u=new URI(value);if(!trusted(value)||CAS_HOST.equals(u.getHost()))throw new IOException("unsupported_site");
        if(ContinuingNotices.article(u))return u.toASCIIString();
        String path=u.getRawPath().replaceFirst("^/tzgg\\.htm(?=/info/)","");
        return "https://"+u.getHost()+path+(u.getRawQuery()==null?"":"?"+u.getRawQuery());
    }
    static boolean trusted(String value) {
        if(CampusProfile.XMUT)return CampusProfile.publicXmut(value);
        if(ContinuingNotices.article(value))return true;
        try{URI u=new URI(value);return u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443||u.getPort()==80)&&
            (("https".equals(u.getScheme())&&(SITES.contains(u.getHost())||CAS_HOST.equals(u.getHost())))||("http".equals(u.getScheme())&&SITES.contains(u.getHost())));}
        catch(Exception e){return false;}
    }
    // Some legacy school links encode an HTTP callback. Preserve the original
    // escaped path and query, but never send the ticket or cookies over HTTP.
    static String transport(String value)throws IOException {
        if(!trusted(value))throw new IOException("untrusted_redirect");
        URI uri=URI.create(value);
        if("https".equals(uri.getScheme()))return value;
        if(!"http".equals(uri.getScheme())||!SITES.contains(uri.getHost())||
                (uri.getPort()!=-1&&uri.getPort()!=80))throw new IOException("untrusted_redirect");
        String path=uri.getRawPath().isEmpty()?"/":uri.getRawPath();
        return "https://"+uri.getHost()+path+
                (uri.getRawQuery()==null?"":"?"+uri.getRawQuery())+
                (uri.getRawFragment()==null?"":"#"+uri.getRawFragment());
    }
    public static boolean isCas(String value){try{URI u=new URI(value);return "https".equals(u.getScheme())&&CAS_HOST.equals(u.getHost())&&"/cas/login".equals(u.getPath())&&trusted(value);}catch(Exception e){return false;}}
    static final class Page {final String url,text;final int code;Page(String u,String t,int c){url=u;text=t;code=c;}}
    static void check(Progress progress)throws IOException{if(progress.cancelled()||Thread.currentThread().isInterrupted())throw new IOException("cancelled");}
    static Page request(String address,String body,CookieManager cookies,Progress progress)throws Exception {
        for(int redirects=0;redirects<10;redirects++){
            check(progress);address=transport(address);
            if(body!=null&&!isCas(address))throw new IOException("untrusted_form");
            HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/111 Mobile Safari/537.36");
            String cookie=cookies.getCookie(address);if(cookie!=null)c.setRequestProperty("Cookie",cookie);
            try{
                if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");c.setRequestProperty("Origin",CAS_BASE);c.setRequestProperty("Referer",address);try(OutputStream out=c.getOutputStream()){out.write(body.getBytes(StandardCharsets.UTF_8));}}
                int code=c.getResponseCode();check(progress);
                for(Map.Entry<String,List<String>> h:c.getHeaderFields().entrySet())if("Set-Cookie".equalsIgnoreCase(h.getKey()))for(String v:h.getValue())cookies.setCookie(address,v);
                if(code==429)throw new IOException("rate_limited");
                if(code>=300&&code<400){String loc=c.getHeaderField("Location");if(loc==null)throw new IOException("redirect_missing");address=new URL(new URL(address),loc).toString();body=null;continue;}
                if(code!=200)throw new IOException("http_error");
                try(InputStream in=c.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                    byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){check(progress);if(bytes.size()+n>3*1024*1024)throw new IOException("response_size");bytes.write(b,0,n);}
                    return new Page(address,new String(bytes.toByteArray(),StandardCharsets.UTF_8),code);
                }
            }finally{c.disconnect();}
        }
        throw new IOException("redirect_loop");
    }
    static byte[] captcha(CookieManager cookies,Progress progress)throws Exception {
        String url=CAS_BASE+"/cas/captcha.html?s="+System.currentTimeMillis();check(progress);
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setInstanceFollowRedirects(false);
        String cookie=cookies.getCookie(url);if(cookie!=null)c.setRequestProperty("Cookie",cookie);
        try{if(c.getResponseCode()!=200)throw new IOException("captcha_network");try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>262144)throw new IOException("captcha_size");out.write(b,0,n);}check(progress);return out.toByteArray();}}
        finally{c.disconnect();}
    }
    static boolean article(Page p,String target,String title)throws Exception {
        if(p.code!=200||isCas(p.url)||!new URI(p.url).getHost().equals(new URI(target).getHost()))return false;
        if(PhoneNotices.category(title)&&target.equals(p.url)&&!LegacyNoticeTitles.title(p.text).isEmpty())return true;
        String text=org.jsoup.Jsoup.parse(p.text).text().replaceAll("\\s+","");String name=title.replaceFirst("\\s+new$","").replaceAll("\\s+","");
        return name.length()>5&&!PhoneNotices.category(name)&&text.contains(name)&&!p.text.contains("name=\"veriyCode\"");
    }
    public static String authenticate(Context ctx,String target,String title,Progress progress) {
        if(!BUSY.compareAndSet(false,true))return "busy";
        SharedPreferences prefs=ctx.getSharedPreferences("zfjw",0);
        try{
            CookieManager cookies=CookieManager.getInstance();cookies.setAcceptCookie(true);
            progress.update("正在检查学校登录状态…");Page page=request(target,null,cookies,progress);
            if(article(page,target,title)){cookies.flush();return "ok";}
            if(!isCas(page.url))return "unexpected_page";
            if(System.currentTimeMillis()<prefs.getLong("notice_login_cooldown",0))return "cooldown";
            JSONObject account=SchoolAccount.load(ctx);if(!SchoolAccount.saved(ctx))return "account_missing";
            String scripts=request(CAS_BASE+"/cas/themes/common/js/aes.js",null,cookies,progress).text+"\n"+request(CAS_BASE+"/cas/themes/common/js/jquery-3.5.0.min.js",null,cookies,progress).text;
            String encrypted=CasProtocol.encrypt(account.getString("password"),CasProtocol.scriptValue(scripts,"aes1"),CasProtocol.scriptValue(scripts,"akey"));
            for(int attempt=1;attempt<=3;attempt++){
                check(progress);String lt=CasProtocol.hiddenValue(page.text,"lt"),execution=CasProtocol.hiddenValue(page.text,"execution");
                if(lt.isEmpty()||execution.isEmpty())return "form_changed";
                progress.update("正在本机识别验证码（"+attempt+"/3）…");long began=System.currentTimeMillis();String code=MobileCaptcha.recognize(ctx,captcha(cookies,progress));
                prefs.edit().putLong("notice_ocr_ms",System.currentTimeMillis()-began).putString("notice_ocr_engine","ddddocr_on_device").apply();
                if(code==null||!code.matches("[A-Za-z0-9]{4}")){page=request(page.url,null,cookies,progress);continue;}
                String form="username="+CasProtocol.encode(account.getString("user"))+"&password="+CasProtocol.encode(encrypted)+"&veriyCode="+CasProtocol.encode(code)+"&lt="+CasProtocol.encode(lt)+"&execution="+CasProtocol.encode(execution)+"&_eventId=submit";
                progress.update("正在完成学校认证…");Page response=request(page.url,form,cookies,progress);
                if(!isCas(response.url)){
                    Page verified=request(target,null,cookies,progress);
                    if(article(verified,target,title)){cookies.flush();prefs.edit().putLong("notice_auth_verified_at",System.currentTimeMillis()).remove("notice_login_cooldown").apply();return "ok";}
                    return "article_unverified";
                }
                // Inspect only visible error text, not the page's validation scripts.
                String visible=response.text.replaceAll("(?s)<script[^>]*>.*?</script>","").replaceAll("<[^>]+>","");
                if(visible.contains("密码错误")||visible.contains("用户名或密码")||visible.contains("账号锁定")||visible.contains("账户锁定")){
                    prefs.edit().putLong("notice_login_cooldown",System.currentTimeMillis()+10*60_000).apply();return "credentials_rejected";
                }
                if(!(visible.contains("验证码错误")||visible.contains("验证码不正确")||visible.contains("验证码有误"))){prefs.edit().putLong("notice_login_cooldown",System.currentTimeMillis()+10*60_000).apply();return "login_rejected";}
                page=response;
            }
            prefs.edit().putLong("notice_login_cooldown",System.currentTimeMillis()+5*60_000).apply();return "captcha_failed";
        }catch(Exception e){String reason=e.getMessage();if("rate_limited".equals(reason))prefs.edit().putLong("notice_login_cooldown",System.currentTimeMillis()+10*60_000).apply();return "cancelled".equals(reason)?"cancelled":"rate_limited".equals(reason)?"rate_limited":"connection_failed";}
        finally{BUSY.set(false);}
    }
}
