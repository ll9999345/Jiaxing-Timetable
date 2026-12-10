package cn.local.zfjw.schedule;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class NoticeFeedsTest {
    @Test public void categoryBeforeSameArticleDoesNotStealTitleOrDate()throws Exception{
        String a="<a href='content.jsp?wbnewsid=1'>";
        String html="<li><span>"+a+"[通知公告]</a>2026-12-09</span>"+a+"期末考试安排通知<span>new</span></a></li>";
        JSONArray rows=PhoneNotices.parse(html,"https://jwc.zjxu.edu.cn/","",true);
        assertEquals(1,rows.length());
        assertEquals("期末考试安排通知",rows.getJSONObject(0).getString("title"));
        assertEquals("2026-12-09",rows.getJSONObject(0).getString("date"));
        assertEquals("补选通知完整版",LegacyNoticeTitles.title("<meta name=ArticleTitle content=补选通知完整版>"));
        assertEquals("",LegacyNoticeTitles.title("<title>统一身份认证-嘉兴大学</title><input type=password>"));
    }
    @Test public void publicPortalUsesLiveVersionAndKeepsEscapedQuery()throws Exception{
        String url=ContinuingNotices.feed("var sversion='def'; var websiteId=22;var p_wfwfid=33; var pageId=44;");
        assertTrue(url.endsWith("sversion=def&wfwfid=33&websiteId=22&pageId=44"));
        String path="/engine2/general-rest/test?x=t%3Dabc%26p%3D4";
        JSONObject item=new JSONObject().put("title","年末通知").put("publishTime","2026-12-08 15:30:00").put("url",path);
        JSONArray data=new JSONArray().put(item).put(new JSONObject(item.toString()).put("url","//unrelated.test/engine2/abc"))
                .put(new JSONObject().put("title","缺少日期").put("url",path)).put(new JSONObject());
        String feed=new JSONObject().put("code",1).put("data",new JSONObject().put("div","<script>this.datas = "+data+";</script>")).toString();
        JSONArray rows=ContinuingNotices.parse(feed);
        assertEquals(1,rows.length());
        assertEquals("2026-12-08 15:30:00",rows.getJSONObject(0).getString("date"));
        String link=rows.getJSONObject(0).getString("url");
        assertTrue(link.endsWith(path));assertEquals(link,NoticeLogin.normalize(link));
        assertFalse(NoticeLogin.trusted("https://jdjxjy.mh.chaoxing.com.other.test/engine2/test"));
        assertFalse(NoticeLogin.trusted("https://jdjxjy.mh.chaoxing.com/cas/login"));
    }
    @Test(expected=java.io.IOException.class) public void nonDataScriptsAreNeverEvaluated()throws Exception{
        ContinuingNotices.parse("{\"code\":1,\"data\":{\"div\":\"this.datas = execute();\"}}");
    }
    @Test public void archiveMatchesExactSchoolAndId()throws Exception{
        java.util.Map<String,JSONObject> rows=new java.util.HashMap<>();
        JSONObject r=new JSONObject().put("title","[通知公告]");
        rows.put("15",r);
        String page="<a href='https://elsewhere.test/content.jsp?wbnewsid=15'>不能使用这个标题</a>"
            +"<a href='content.jsp?wbnewsid=15'>[通知公告]</a>"
            +"<a href='content.jsp?wbnewsid=15' title='学校原始完整标题'>学校原始...</a>"
            +"<a href='list.jsp?page=2'>下页</a>";
        assertEquals(LegacyNoticeTitles.BASE+"list.jsp?page=2",LegacyNoticeTitles.applyList(page,LegacyNoticeTitles.LIST,rows));
        assertEquals("学校原始完整标题",r.getString("title"));assertTrue(rows.isEmpty());
    }
}
