package cn.local.zfjw.schedule;

import android.webkit.CookieManager;
import java.net.URI;
import java.util.*;
import java.util.regex.*;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;

/** Repair retained category-only titles in small batches, without starting a login. */
final class LegacyNoticeTitles {
    static String title(String html) {
        Document d=Jsoup.parse(html);
        if(d.selectFirst("input[type=password],form#casLoginForm")!=null)return "";
        Element meta=d.selectFirst("meta[name=ArticleTitle],meta[name=ContentTitle]");
        String title=meta==null?"":meta.attr("content").trim();
        if(title.isEmpty()){
            String t=d.title();
            String stripped=t.replaceFirst("\\s*[-–—_]\\s*嘉兴大学.*$","").trim();
            if(!stripped.equals(t))title=stripped;
        }
        return title.length()>=5 && title.length()<=500 && !PhoneNotices.category(title)
            && !title.matches(".*(统一身份|页面不存在|未找到|访问错误|拒绝访问|身份认证|错误提示).*") ? title : "";
    }
    static final String BASE="https://jwc.zjxu.edu.cn/";
    static final String LIST=BASE+"list.jsp?urltype=tree.TreeTempUrl&wbtreeid=1046";
    static String id(URI u) {
        if(!BASE.concat("content.jsp").equals(u.getScheme()+"://"+u.getRawAuthority()+u.getRawPath()))return "";
        Matcher m=Pattern.compile("(?:^|&)wbnewsid=([0-9]+)(?:&|$)").matcher(String.valueOf(u.getQuery()));
        return m.find()?m.group(1):"";
    }
    static String applyList(String html,String base,Map<String,JSONObject> missing)throws Exception {
        Document doc=Jsoup.parse(html,base);
        String next="";
        for(Element link:doc.select("a[href]")){
            URI uri;
            try{uri=URI.create(link.absUrl("href"));}catch(IllegalArgumentException bad){continue;}
            String label=link.text().trim();
            if(("下页".equals(label)||"下一页".equals(label)||"next".equalsIgnoreCase(link.attr("rel")))
                    &&uri.toString().startsWith(BASE+"list.jsp?"))next=uri.toString();
            String key=id(uri);
            if(!missing.containsKey(key))continue;
            String value=PhoneNotices.cleanTitle(link.attr("title").trim());
            if(value.isEmpty()||PhoneNotices.category(value))value=PhoneNotices.cleanTitle(label);
            if(value.length()<5||PhoneNotices.category(value)||value.endsWith("...")||value.endsWith("…"))continue;
            missing.remove(key).put("title",value).remove("title_retry_at");
        }
        return next;
    }
    // Only reuse a school session on the matching host. Never post credentials,
    // follow redirects to another site or keep an archive copy on disk.
    static void repair(Collection<JSONObject> rows) {
        Map<String,JSONObject> missing=new LinkedHashMap<>();
        long now=System.currentTimeMillis(),until=now+9000;
        for(JSONObject r:rows){
            if(!"教务处".equals(r.optString("source"))||!PhoneNotices.category(r.optString("title")))continue;
            try{String key=id(URI.create(r.getString("url")));if(!key.isEmpty())missing.put(key,r);}
            catch(Exception malformed){ /* leave the original row intact */ }
        }
        if(missing.isEmpty())return;
        try{
            CookieManager cookies=CookieManager.getInstance();
            boolean due=false;
            for(JSONObject row:missing.values())if(row.optLong("archive_retry_at")<=now){due=true;break;}
            if(due){
                String url=LIST;
                Set<String> seen=new HashSet<>();
                while(!missing.isEmpty()&&!url.isEmpty()&&seen.size()<6&&seen.add(url)&&System.currentTimeMillis()<until){
                    String html=PhoneNotices.download(url,"jwc.zjxu.edu.cn",cookies.getCookie(url),false);
                    url=applyList(html,url,missing);
                }
                for(JSONObject row:missing.values())row.put("archive_retry_at",now+3600000);
            }
            int budget=6;
            for(JSONObject r:missing.values()){
                if(budget<=0||System.currentTimeMillis()>until||Thread.currentThread().isInterrupted())break;
                if(r.optLong("title_retry_at")>now)continue;
                String url=r.getString("url");
                budget--;
                String value=title(PhoneNotices.download(url,"jwc.zjxu.edu.cn",cookies.getCookie(url),false));
                if(!value.isEmpty()){r.put("title",value);r.remove("title_retry_at");r.remove("archive_retry_at");}
                else r.put("title_retry_at",now+3600000);
            }
        }catch(Exception unavailable){ /* keep all cached notices */ }
    }
}
