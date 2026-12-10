package cn.local.zfjw.schedule;
import com.xingheyuzhuan.shiguangschedule.ui.campus.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class NoticeOrderTest {
    CampusNotice n(String id,String source,String date){return new CampusNotice(id,id,source,date,"");}
    @Test public void acrossSourcesAndUnknownDates(){
        var input=Arrays.asList(n("a","医学院","2025-12-31"),n("b","教务处",""),
            n("c","其他","2026年2月9日"),n("d","其他","2026/10/1 09:20"),
            n("e","医学院","2026-10-01"),n("f","其他","2026.10.1 10:00:04"),
            n("g","教务处","2026-02-30"),n("h","另一学院","2026-10-01"));
        assertEquals(List.of("f","d","e","h","c","a","b","g"),NoticeOrderKt.chronologicalNotices(input).stream().map(CampusNotice::getId).toList());
    }
    @Test public void keepsPublishedTimeAndConvertsOffset()throws Exception{
        assertEquals("2026-12-09 09:03",PhoneNotices.date("2026年12月9日 9:03"));
        assertEquals("2026-12-09 00:08:19",PhoneNotices.date("2026-12-08T16:08:19Z"));
        assertEquals("2026-12-09",PhoneNotices.date("2026-12-09 28:00"));
        assertEquals("2026-12-09 10:30",PhoneNotices.parse("<li><a href='info/1/2.htm'>学校测试通知完整标题</a><time datetime='2026-12-09T10:30+08:00'>12月9日</time></li>","https://example.edu/","",true).getJSONObject(0).getString("date"));
    }

    @Test public void detailUsesPublicationAndRetainsItAcrossRefresh() throws Exception {
        String html="<div class=article><div class=articleTime>2025/02/21</div>活动时间 2026-12-09</div>";
        assertEquals("2025-02-21",PhoneNotices.articleDate(html));
        assertEquals("",PhoneNotices.articleDate("活动时间 2026-12-09"));
        var rows=new LinkedHashMap<String,org.json.JSONObject>();
        for(String date:List.of("2025-02-21",""))
            PhoneNotices.putNotice(rows,new org.json.JSONObject().put("source","学院").put("url","u").put("date",date));
        PhoneNotices.putNotice(rows,new org.json.JSONObject().put("source","教务系统").put("url","v").put("date","2026-01-02"));
        assertEquals(2,rows.size());
        assertEquals("2026-01-02",PhoneNotices.ordered(rows.values()).getJSONObject(0).getString("date"));
        assertEquals("2025-02-21",PhoneNotices.ordered(rows.values()).getJSONObject(1).getString("date"));
    }
}
