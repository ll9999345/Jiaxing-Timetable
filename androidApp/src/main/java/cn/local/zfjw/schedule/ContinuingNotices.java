package cn.local.zfjw.schedule;

import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.jsoup.Jsoup;

/** Public continuing education site. Parse only its JSON data, never execute portal scripts. */
final class ContinuingNotices {
    static final String HOST="jdjxjy.mh.chaoxing.com", ROOT="https://"+HOST+"/";
    private static final Set<String> PUBLIC = new HashSet<>(Arrays.asList(HOST,
            "jdshpx.mh.chaoxing.com","jdxljy.mh.chaoxing.com"));
    static boolean article(URI uri) {
        return "https".equals(uri.getScheme()) && PUBLIC.contains(uri.getHost())
            && uri.getUserInfo()==null && (uri.getPort()==-1||uri.getPort()==443)
            && uri.normalize().getPath().startsWith("/engine2/");
    }
    static boolean article(String url) {
        try{return article(URI.create(url));}catch(RuntimeException bad){return false;}
    }
    private static String field(String html,String key) throws IOException {
        Matcher m=Pattern.compile("\\bvar\\s+"+key+"\\s*=\\s*['\"]?([A-Za-z0-9_-]{1,128})['\"]?\\s*;").matcher(html);
        if(!m.find())throw new IOException("继续教育学院页面缺少栏目参数");
        return m.group(1);
    }
    static String feed(String html) throws IOException {
        return ROOT+"entry/application/view/4749741/data?sversion="+field(html,"sversion")
            +"&wfwfid="+field(html,"p_wfwfid")+"&websiteId="+field(html,"websiteId")+"&pageId="+field(html,"pageId");
    }
    static JSONArray parse(String response) throws Exception {
        JSONObject object=new JSONObject(response);
        if(object.optInt("code")!=1)throw new IOException("继续教育学院栏目暂不可用");
        String html=object.getJSONObject("data").getString("div");
        Matcher data=Pattern.compile("(?m)\\bthis\\.datas\\s*=\\s*(\\[[^\\r\\n]*\\])\\s*;").matcher(html);
        if(!data.find())throw new IOException("继续教育学院栏目格式已变化");
        JSONArray entries=new JSONArray(data.group(1)),rows=new JSONArray();
        for(int i=0;i<entries.length();i++){
            JSONObject r=entries.optJSONObject(i);
            if(r==null||r.isNull("title"))continue;
            String title=Jsoup.parse(r.optString("title")).text().trim();
            String date=PhoneNotices.date(r.optString("publishTime"));
            URI url;
            try{url=URI.create(ROOT).resolve(r.optString("url"));}catch(IllegalArgumentException bad){continue;}
            if(title.isEmpty()||date.isEmpty()||!HOST.equals(url.getHost())||!article(url))continue;
            rows.put(new JSONObject().put("title",title).put("date",date).put("url",url.toASCIIString()));
        }
        return rows;
    }
    static JSONArray collect(String home)throws Exception {
        return parse(PhoneNotices.get(feed(home),HOST));
    }
}
