package cn.local.jxda.assistant;

import java.io.IOException;
import java.net.*;
import java.util.*;

/** One synchronous cookie jar per login. Failed attempts never alter the working WebView session. */
final class CasCookies {
    private final CookieManager jar=new CookieManager(null,CookiePolicy.ACCEPT_ORIGINAL_SERVER);
    static final class Change {
        final String url,value;
        Change(String url,String value){this.url=url;this.value=value;}
    }
    final List<Change> changes=new ArrayList<>();
    void seed(String address,String header)throws IOException {
        if(header==null||header.isEmpty())return;
        URI uri=URI.create(address);
        for(String pair:header.split(";")){
            int eq=pair.indexOf('=');if(eq<1)continue;
            HttpCookie cookie=new HttpCookie(pair.substring(0,eq).trim(),pair.substring(eq+1).trim());
            cookie.setVersion(0);cookie.setSecure(true);cookie.setPath(uri.getPath().startsWith("/cas")?"/cas":"/dekt");
            jar.getCookieStore().add(uri,cookie);
        }
    }
    String header(String address)throws IOException {
        List<String> cookies=jar.get(URI.create(address),Collections.emptyMap()).get("Cookie");
        return cookies==null?"":String.join("; ",cookies);
    }
    void accept(String address,Map<String,List<String>> headers)throws IOException {
        jar.put(URI.create(address),headers);
        for(Map.Entry<String,List<String>> entry:headers.entrySet())
            if("Set-Cookie".equalsIgnoreCase(entry.getKey()))for(String value:entry.getValue()){
                if(changes.size()>=128)throw new IOException("cookie_limit");
                changes.add(new Change(address,value));
            }
    }
}
