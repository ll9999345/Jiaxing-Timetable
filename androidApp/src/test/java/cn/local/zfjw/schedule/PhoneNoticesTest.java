package cn.local.zfjw.schedule;

import org.json.JSONArray;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhoneNoticesTest {
    @Test public void xmutSplitYearAndNestedDayArePublicationDates()throws Exception {
        String a="<li><a href='../info/1/2.htm' title='学校测试通知完整标题'><div class='tl-data'><p>09-28</p><span>2026</span></div><h3>学校测试通知完整标题</h3></a></li>";
        assertEquals("2026-09-28",PhoneNotices.parse(a,"https://mse.xmut.edu.cn/index/tzgg.htm","",true).getJSONObject(0).getString("date"));
        String b="<li><a href='../info/1/2.htm' title='学校测试通知完整标题'><div>学校测试通知完整标题</div><div class='news-con-day'>2026-10-21</div></a></li>";
        assertEquals("2026-10-21",PhoneNotices.parse(b,"https://eea.xmut.edu.cn/xyxx/tzgg.htm","",true).getJSONObject(0).getString("date"));
    }
    @Test public void yearlessListsDoNotInventCurrentYear()throws Exception {
        String a="<li><a href='info/1/2.htm'>学校测试通知完整标题</a><i>10-30</i></li>";
        assertEquals(0,PhoneNotices.parse(a,"https://jx.xmut.edu.cn/","",true).length());
        assertEquals("",PhoneNotices.parse(a,"https://jx.xmut.edu.cn/","",false).getJSONObject(0).getString("date"));
    }
    /** Public markup observed 2026-10-31 at https://mkszyxy.zjxu.edu.cn/tzgg.htm. */
    @Test public void emptyTitleAttributeKeepsVisibleSpListNotice()throws Exception {
        String html="<div class=\"sp-list\"><ul><li id=\"line_u7_0\">"+
            "<a href=\"info/1126/3324.htm\" title=\"\">马克思主义学院关于2026年申报专业技术职务资格审查结果的公示</a>"+
            "<div class=\"sp-list-time rig\">2026-10-12</div></li></ul></div>";
        JSONArray rows=PhoneNotices.parse(html,"https://mkszyxy.zjxu.edu.cn/tzgg.htm","sp-list",true);
        assertEquals(1,rows.length());assertEquals("2026-10-12",rows.getJSONObject(0).getString("date"));
        assertTrue(rows.getJSONObject(0).getString("title").contains("资格审查结果"));
        assertEquals("https://mkszyxy.zjxu.edu.cn/info/1126/3324.htm",rows.getJSONObject(0).getString("url"));
    }
    /** Same public template uses a relative parent path at https://tyyjxb.zjxu.edu.cn/xzzx/tzgg.htm. */
    @Test public void blankTitleUsesVisibleTextAndKeepsPublicationDate()throws Exception {
        String html="<div class=\"sp-list\"><li><a href=\"../info/1186/6888.htm\" title=\"   \" target=\"_blank\">"+
            "关于举办嘉兴大学第三届运动会“扬帆杯”8人制足球比赛的通知</a>"+
            "<div class=\"sp-list-time rig\">2026-10-12</div></li></div>";
        JSONArray rows=PhoneNotices.parse(html,"https://tyyjxb.zjxu.edu.cn/xzzx/tzgg.htm","sp-list",true);
        assertEquals(1,rows.length());assertEquals("2026-10-12",rows.getJSONObject(0).getString("date"));
        assertEquals("https://tyyjxb.zjxu.edu.cn/info/1186/6888.htm",rows.getJSONObject(0).getString("url"));
    }
    @Test public void meaningfulTitleStillPreservesFullTextInsteadOfTruncatedLabel()throws Exception {
        String html="<div class=\"sp-list\"><li><a href=\"info/1/2.htm\" title=\"完整的学校课程调整公告\">学校课程调整...</a>"+
            "<div class=\"sp-list-time\">2026-10-30</div></li></div>";
        JSONArray rows=PhoneNotices.parse(html,"https://cfs.zjxu.edu.cn/tzgg.htm","sp-list",true);
        assertEquals("完整的学校课程调整公告",rows.getJSONObject(0).getString("title"));
    }
}
