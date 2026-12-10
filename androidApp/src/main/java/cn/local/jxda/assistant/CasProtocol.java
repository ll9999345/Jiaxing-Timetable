package cn.local.jxda.assistant;

import java.nio.charset.StandardCharsets;
import java.net.URLEncoder;
import java.io.IOException;
import java.util.regex.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** School CAS protocol, isolated from Android and real credentials for regression tests. */
final class CasProtocol {
    interface Portal {
        String page() throws Exception;
        String cookie() throws Exception;
        boolean valid(String cookie) throws Exception;
        String encryptionScripts() throws Exception;
        String captcha() throws Exception;
        boolean submit(String form) throws Exception;
        default String rejectionReason(){return "credentials_or_captcha_rejected";}
    }
    static final class Result {
        final String cookie, reason;
        Result(String cookie, String reason) { this.cookie=cookie; this.reason=reason; }
        boolean ok() { return cookie != null && !cookie.isEmpty(); }
    }
    static Result authenticate(Portal portal, String user, String password) throws Exception {
        String page=portal.page();
        // CAS may already have redirected back using an existing SSO ticket.
        // Verify that result before looking for a login form or asking for a captcha.
        String cookie=portal.cookie();
        if (cookie!=null && !cookie.isEmpty() && portal.valid(cookie)) return new Result(cookie,"sso_renewed");
        if (user.isEmpty() || password.isEmpty()) return new Result(null,"credentials_missing");
        String lt=hiddenValue(page,"lt"), execution=hiddenValue(page,"execution");
        if (lt.isEmpty() || execution.isEmpty()) return new Result(null,"cas_form_changed");
        String scripts=portal.encryptionScripts();
        String key=scriptValue(scripts,"aes1"), iv=scriptValue(scripts,"akey");
        String encrypted=encrypt(password,key,iv);
        String code=portal.captcha();
        if (code==null) return new Result(null,"captcha_unreadable");
        code=code.replaceAll("[^0-9A-Za-z]","");
        if (code.length()!=4) return new Result(null,"captcha_format");
        String form="username="+encode(user)+"&password="+encode(encrypted)+"&veriyCode="+encode(code)
                +"&lt="+encode(lt)+"&execution="+encode(execution)+"&_eventId=submit";
        if (!portal.submit(form)) return new Result(null,portal.rejectionReason());
        cookie=portal.cookie();
        if (cookie!=null && !cookie.isEmpty() && portal.valid(cookie)) return new Result(cookie,"credentials_verified");
        return new Result(null,"platform_session_rejected");
    }
    static String hiddenValue(String page,String name) {
        Matcher inputs=Pattern.compile("<input\\b[^>]*>",Pattern.CASE_INSENSITIVE).matcher(page);
        while(inputs.find()) {
            String tag=inputs.group();
            if (name.equals(attribute(tag,"name"))) return unescape(attribute(tag,"value"));
        }
        return "";
    }
    static String rejectionReason(String page) {
        String withoutScripts=page.replaceAll("(?is)<script\\b[^>]*>.*?</script>"," ").replaceAll("(?is)<style\\b[^>]*>.*?</style>"," ");
        Matcher message=Pattern.compile("(?is)<(?:div|span|p)\\b[^>]*\\bid\\s*=\\s*['\"]msg['\"][^>]*>(.*?)</(?:div|span|p)>").matcher(withoutScripts);
        String visible=unescape(message.find()?message.group(1):withoutScripts).replaceAll("<[^>]*>"," ").replaceAll("\\s+","");
        if(visible.contains("账号锁定")||visible.contains("账户锁定")||visible.contains("账号已锁定")||visible.contains("账户已锁定")||visible.contains("用户被锁定"))return "account_locked";
        if(visible.contains("验证码")&&(visible.contains("错误")||visible.contains("不正确")||visible.contains("有误")||visible.contains("失效")||visible.contains("过期")))return "captcha_rejected";
        if(visible.contains("密码错误")||visible.contains("密码不正确")||visible.contains("用户名或密码")||visible.contains("用户不存在")||visible.contains("账号不存在"))return "credentials_rejected";
        return "credentials_or_captcha_rejected";
    }
    /** Diagnostic contains only Chinese characters from the dedicated error element, never form values. */
    static String rejectionDiagnostic(String page) {
        Matcher m=Pattern.compile("(?is)<(?:div|span|p)\\b[^>]*\\bid\\s*=\\s*['\"]msg['\"][^>]*>(.*?)</(?:div|span|p)>").matcher(page);
        if(!m.find())return "no_error_element";
        String text=m.group(1).replaceAll("(?is)<script\\b[^>]*>.*?</script>","").replaceAll("<[^>]*>","").replaceAll("[^\\p{IsHan}]","");
        return text.isEmpty()?"empty_error_element":text.substring(0,Math.min(80,text.length()));
    }
    static String attribute(String tag,String name) {
        Matcher m=Pattern.compile("\\b"+Pattern.quote(name)+"\\s*=\\s*([\"'])(.*?)\\1",Pattern.CASE_INSENSITIVE|Pattern.DOTALL).matcher(tag);
        return m.find()?m.group(2):"";
    }
    static String scriptValue(String source,String name) {
        Matcher m=Pattern.compile("\\b"+Pattern.quote(name)+"\\s*=\\s*([\"'])([^\"'\\r\\n\\\\]+)\\1\\s*;").matcher(source);
        return m.find()?m.group(2):"";
    }
    static String unescape(String value) { return value.replace("&quot;","\"").replace("&#39;","'").replace("&lt;","<").replace("&gt;",">").replace("&amp;","&"); }
    static String encode(String value) throws Exception { return URLEncoder.encode(value,"UTF-8"); }
    static String encrypt(String password,String key,String iv) throws Exception {
        byte[] k=key.getBytes(StandardCharsets.UTF_8), v=iv.getBytes(StandardCharsets.UTF_8);
        if (!(k.length==16 || k.length==24 || k.length==32) || v.length!=16) throw new IOException("cas_encryption_changed");
        Cipher cipher=Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(k,"AES"),new IvParameterSpec(v));
        byte[] encrypted=cipher.doFinal(password.getBytes(StandardCharsets.UTF_8));
        char[] alphabet="0123456789ABCDEF".toCharArray(), hex=new char[encrypted.length*2];
        for(int i=0;i<encrypted.length;i++){hex[i*2]=alphabet[(encrypted[i]&255)>>>4];hex[i*2+1]=alphabet[encrypted[i]&15];}
        return new String(hex);
    }
}
