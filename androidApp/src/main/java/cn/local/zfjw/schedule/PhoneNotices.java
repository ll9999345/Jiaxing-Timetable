package cn.local.zfjw.schedule;

import android.content.Context;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Public college feeds have no access to either school account or authenticated cookies. */
public final class PhoneNotices {
    static String date(String text){
        Matcher m=Pattern.compile("(?<!\\d)(20\\d{2})[-./年]\\s*(\\d{1,2})[-./月]\\s*(\\d{1,2})(?!\\d)").matcher(text);
        try{if(m.find()){
            LocalDate day=LocalDate.of(Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)));
            String rest=text.substring(m.end()).replaceFirst("^日","");
            Matcher time=Pattern.compile("^[T\\s]+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?").matcher(rest);
            if(!time.find())return day.toString();
            try {
                String iso=day+"T"+String.format(Locale.ROOT,"%02d",Integer.parseInt(time.group(1)))+":"+time.group(2)+":"+(time.group(3)==null?"00":time.group(3));
                String suffix=rest.substring(time.end());
                java.time.LocalDateTime local=java.time.LocalDateTime.parse(iso);
                Matcher offset=Pattern.compile("^(?:[.]\\d+)?(Z|[+-]\\d{2}:?\\d{2})").matcher(suffix);
                if(offset.find())local=local.atOffset(java.time.ZoneOffset.of(offset.group(1))).atZoneSameInstant(java.time.ZoneId.of("Asia/Shanghai")).toLocalDateTime();
                return local.format(java.time.format.DateTimeFormatter.ofPattern(time.group(3)==null?"yyyy-MM-dd HH:mm":"yyyy-MM-dd HH:mm:ss",Locale.ROOT));
            } catch(java.time.DateTimeException badClock){return day.toString();}
        }
            m=Pattern.compile("\\s*(\\d{1,2})\\s+(20\\d{2})[./-](\\d{1,2})\\s*").matcher(text);
            if(m.matches())return LocalDate.of(Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)),Integer.parseInt(m.group(1))).toString();
            m=Pattern.compile("\\s*(\\d{1,2})[-./](\\d{1,2})\\s+(20\\d{2})\\s*").matcher(text);
            if(m.matches())return LocalDate.of(Integer.parseInt(m.group(3)),Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2))).toString();
        }catch(Exception ignored){}return "";
    }
    static boolean category(String s){return s.trim().matches("[【\\[][^【】\\[\\]]{1,20}[】\\]]");}
    static String cleanTitle(String s){return s.trim().replaceFirst("(?i)\\s*new$","").trim();}
    static String href(Element e){if(e.tagName().equals("a"))return e.attr("href");Matcher m=Pattern.compile("\\s*window\\.open\\(['\"]([^'\"]+)['\"]\\s*,\\s*['\"]_\\w+['\"]\\)\\s*;?\\s*").matcher(e.attr("onclick"));return m.matches()?m.group(1):"";}
    static String absolute(String base,Element e){try{return new URL(new URL(base),href(e)).toString();}catch(Exception ignored){return "";}}
    public static JSONArray parse(String html,String base,String scope,boolean requireDate)throws JSONException {
        Document document=Jsoup.parse(html,base);document.select("script,style").remove();List<Element> roots=scope.isEmpty()?Collections.singletonList(document):document.getElementsByClass(scope);
        JSONArray rows=new JSONArray();Set<String> seen=new HashSet<>();
        for(Element root:roots){
            List<Element> candidates=new ArrayList<>();for(Element e:root.getAllElements()){String link=href(e);if(!link.isEmpty()&&!link.matches("(?i)^(#|javascript:|mailto:|tel:).*$"))candidates.add(e);}
            for(Element element:candidates){String url=absolute(base,element),title=element.attr("title").trim();
                // Several college templates emit title="" on every notice. Use the visible title.
                if(title.isEmpty())title=element.text();
                // The category and article anchors point to the same URL. The category comes first.
                if(base.startsWith("https://jwc.zjxu.edu.cn/")) {
                    if(category(title))continue;
                    title=cleanTitle(title);
                }
                title=title.replaceAll("\\s+"," ").trim();
                if(!(url.startsWith("https://")||url.startsWith("http://"))||title.length()<6||seen.contains(url)||!Pattern.compile("/info/|content\\.jsp|article\\.jsp|/art/|/s/|/mh/.*(?:article|news)|[?&](?:id|newsId)=",Pattern.CASE_INSENSITIVE).matcher(url).find())continue;
                String published="";Element block=element;
                while(block!=null){Set<String> links=new HashSet<>();for(Element c:candidates)if(c==block||c.parents().contains(block))links.add(absolute(base,c));if(links.size()>1)break;
                    List<String> dates=new ArrayList<>();for(Element t:block.select("time[datetime]"))dates.add(t.attr("datetime"));for(Element d:block.getAllElements())if(d.className().toLowerCase(Locale.ROOT).matches(".*(date|time|day|data).*"))dates.add(d.text());
                    for(Element d:block.getAllElements())if((d.tagName().equals("span")||d.tagName().equals("time"))&&d.text().trim().length()<=20)dates.add(d.text());
                    for(String candidate:dates){published=date(candidate);if(!published.isEmpty())break;}
                    if(published.isEmpty()&&(block.tagName().equals("li")||block.tagName().equals("tr")))published=date(block.text().replace(element.text(),""));
                    if(!published.isEmpty()||block==root||block.tagName().equals("li")||block.tagName().equals("tr")||(block==element&&!element.tagName().equals("a")))break;block=block.parent();
                }
                if(requireDate&&published.isEmpty())continue;
                title=title.replaceFirst("^20\\d{2}[-./年]\\d{1,2}[-./月]\\d{1,2}[日\\s]*","").trim();seen.add(url);rows.put(new JSONObject().put("title",title).put("url",url).put("date",published));
            }
        }
        return rows;
    }
    static String get(String address,String expectedHost)throws Exception {
        return download(address,expectedHost,null,true);
    }
    static String download(String address,String expectedHost,String cookie,boolean redirects)throws Exception {
        for(int i=0;i<5;i++){
            URI uri=new URI(address);if(!"https".equals(uri.getScheme())||!expectedHost.equals(uri.getHost())||uri.getUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443))throw new IOException("通知列表跳转到其他登录页");
            HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(6000);
            if(cookie!=null)c.setRequestProperty("Cookie",cookie);
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/111 Mobile Safari/537.36");
            try{int status=c.getResponseCode();if(status>=300&&status<400){if(!redirects)return "";String location=c.getHeaderField("Location");if(location==null)throw new IOException("网站返回异常跳转");address=new URL(new URL(address),location).toString();continue;}
                if(status!=200)throw new IOException("网站返回 "+status);
                try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(out.size()+n>3*1024*1024)throw new IOException("网页过大");out.write(b,0,n);}return out.toString("UTF-8");
                }
            }finally{c.disconnect();}
        }throw new IOException("网站重复跳转");
    }
    static String articleDate(String html) {
        Element stamp=Jsoup.parse(html).selectFirst(".article .articleTime");
        return stamp==null?"":date(stamp.text());
    }
    static void putNotice(Map<String,JSONObject> rows,JSONObject row)throws JSONException {
        String key=row.optString("source")+"|"+row.optString("url");
        JSONObject old=rows.get(key);
        if(old!=null) {
            String d=old.optString("date"),fresh=row.optString("date");
            if(fresh.isEmpty() || (fresh.length()==10 && d.startsWith(fresh+" ")))row.put("date",d);
            if(old.has("date_retry_at"))row.put("date_retry_at",old.optLong("date_retry_at"));
        }
        row.put("key",key);
        rows.put(key,row);
    }
    // This college omits publication dates from its list. Only read the article's
    // explicit publication field, never a meeting date in the title or body.
    static void fillArticleDates(Collection<JSONObject> rows)throws JSONException {
        int budget=4;
        long now=System.currentTimeMillis();
        for(JSONObject row:rows) {
            String url=row.optString("url");
            if(!row.optString("date").isEmpty() || !url.startsWith("https://aic.zjxu.edu.cn/info/") ||
               row.optLong("date_retry_at")>now)continue;
            if(budget--==0)break;
            String stamp="";
            try{stamp=articleDate(get(url,"aic.zjxu.edu.cn"));}catch(Exception unavailable){ /* retry later */ }
            if(stamp.isEmpty())row.put("date_retry_at",now+6*3600_000L);
            else {row.put("date",stamp);row.remove("date_retry_at");}
        }
    }
    static JSONArray ordered(Collection<JSONObject> values) {
        List<JSONObject> rows=new ArrayList<>(values);
        rows.sort(Comparator.comparing((JSONObject r)->r.optString("date")).reversed());
        return new JSONArray(rows);
    }
    static JSONObject source(JSONObject source)throws Exception {
        List<String> urls=new ArrayList<>();String url=source.getString("url"),name=source.getString("name");urls.add(url);JSONArray extra=source.optJSONArray("extra_paths");if(extra!=null)for(int i=0;i<extra.length();i++)urls.add(new URL(new URL(url),"/"+extra.getString(i)).toString());
        Map<String,JSONObject> unique=new LinkedHashMap<>();List<String> errors=new ArrayList<>();
        for(String path:urls)try{
            String html=get(path,new URI(url).getHost());
            JSONArray rows=ContinuingNotices.ROOT.equals(path)?ContinuingNotices.collect(html):parse(html,path,source.optString("scope"),source.optBoolean("require_date",true));if(rows.length()==0)throw new IOException("网站未提供可读取的通知列表");
            for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);String key=name+"|"+row.getString("url");row.put("source",name).put("key",key);unique.put(key,row);}
        }catch(Exception e){errors.add(e instanceof IOException&&e.getMessage()!=null&&e.getMessage().matches("[\\p{IsHan} 0-9]+")?e.getMessage():"网站暂时无法连接");}
        List<JSONObject> sorted=new ArrayList<>(unique.values());sorted.sort(Comparator.comparing((JSONObject r)->r.optString("date")).reversed());if(sorted.size()>60)sorted=sorted.subList(0,60);
        JSONObject state=new JSONObject().put("name",name).put("url",url).put("count",sorted.size()).put("status",errors.isEmpty()?"ok":sorted.isEmpty()?"error":"partial").put("error",String.join("；",new LinkedHashSet<>(errors))).put("checked_at",System.currentTimeMillis()/1000);
        return new JSONObject().put("items",new JSONArray(sorted)).put("source",state);
    }
    public static JSONObject collect(Context context,JSONObject previous)throws Exception {
        JSONArray sources;try(InputStream in=context.getAssets().open(CampusProfile.NOTICE_ASSET);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);sources=new JSONArray(out.toString("UTF-8"));}
        ExecutorService pool=Executors.newFixedThreadPool(6);List<Callable<JSONObject>> work=new ArrayList<>();for(int i=0;i<sources.length();i++){JSONObject src=sources.getJSONObject(i);work.add(()->source(src));}
        Map<String,JSONObject> retained=new LinkedHashMap<>();JSONArray old=previous.optJSONArray("items");if(old!=null)for(int i=0;i<old.length();i++){JSONObject row=old.getJSONObject(i);retained.put(row.optString("source")+"|"+row.optString("url"),row);}
        JSONArray states=new JSONArray();int fresh=0;
        try{
            for(Future<JSONObject> future:pool.invokeAll(work)){
                JSONObject result=future.get();states.put(result.getJSONObject("source"));JSONArray rows=result.getJSONArray("items");fresh+=rows.length();
                for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);putNotice(retained,row);}
            }
        }finally{pool.shutdownNow();}
        if(fresh==0)throw new IOException("notice_sources_unavailable");
        LegacyNoticeTitles.repair(retained.values());
        fillArticleDates(retained.values()); JSONArray rows=ordered(retained.values());
        return new JSONObject().put("items",rows).put("sources",states).put("count",rows.length()).put("fresh_count",fresh).put("all_sources_failed",false).put("updated_at",System.currentTimeMillis()/1000);
    }
}
