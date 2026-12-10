package cn.local.jxda.assistant;
import java.util.*;

public final class CasCookiesTest {
    static int checks;
    static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception {
        String cas="https://newca.zjxu.edu.cn/cas/login",platform="https://twdekt.zjxu.edu.cn/dekt/mobile/index";
        CasCookies first=new CasCookies();
        first.accept(cas,Collections.singletonMap("Set-Cookie",Arrays.asList("JSESSIONID=first; Path=/cas; Secure; HttpOnly")));
        check(first.header(cas).contains("JSESSIONID=first"),"response cookie was not immediately available to next request");
        check(first.header(cas.replace("login","captcha.html")).contains("JSESSIONID=first"),"captcha lost its login session");
        check(first.header(platform).isEmpty(),"CAS cookie leaked to a different school host");
        first.accept(cas,Collections.singletonMap("Set-Cookie",Arrays.asList("JSESSIONID=next; Path=/cas; Secure; HttpOnly")));
        check(first.header(cas).contains("JSESSIONID=next")&&!first.header(cas).contains("first"),"replaced cookie was duplicated");
        first.accept(platform,Collections.singletonMap("Set-Cookie",Arrays.asList("JSESSIONID=platform; Path=/dekt; Secure")));
        check(first.header(platform).contains("platform")&&!first.header(platform).contains("next"),"platform session path/host mixed with CAS");
        CasCookies isolated=new CasCookies();check(isolated.header(cas).isEmpty()&&isolated.header(platform).isEmpty(),"forced verification reused working sessions");
        CasCookies reused=new CasCookies();reused.seed(cas,"JSESSIONID=old; TGC=sso");reused.seed(platform,"JSESSIONID=working");
        check(reused.header(cas).contains("TGC=sso")&&!reused.header(cas).contains("working"),"SSO seed crossed host boundaries");
        check(reused.header(platform).contains("working")&&!reused.header(platform).contains("sso"),"working-platform seed crossed host boundaries");
        check(reused.changes.isEmpty(),"read-only seed would rewrite browser cookies");
        check(first.header(cas.replace("https:","http:")).isEmpty(),"secure authentication cookies allowed HTTP");
        first.accept(cas,Collections.singletonMap("Set-Cookie",Arrays.asList("JSESSIONID=deleted; Max-Age=0; Path=/cas; Secure")));
        check(first.header(cas).isEmpty(),"expired response cookie survived");
        check(reused.header(cas).contains("old"),"failed isolated attempt altered another session");
        System.out.println("CasCookiesTest: "+checks+" assertions passed");
    }
}
