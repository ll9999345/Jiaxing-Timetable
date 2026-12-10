package cn.local.jxda.assistant;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ActivityNoticeTest {
    @Test public void beijingRangeCrossesMidnight() throws Exception {
        JSONObject r=new JSONObject().put("start","2026-12-09T15:30:00Z").put("end","2026-12-09T17:00:00Z");
        assertEquals("12月9日 周三 23:30–12月10日 01:00",ActivityNotice.time(r,true));
        r.put("end","2026-12-09 23:45:00");
        assertEquals("12月9日 周三 23:30–23:45",ActivityNotice.time(r,true));
    }
    @Test public void missingDataStaysUnknown() throws Exception {
        JSONObject r=new JSONObject().put("id","42");
        assertEquals("积分未公布 · 时间待公布 · 地点待公布",ActivityNotice.summary(r));
        assertEquals("已报记录 · 二课活动 42",ActivityNotice.heading(r));
        assertFalse(ActivityNotice.details(r).contains("学时"));
        assertEquals("开放时间待确认",ActivityNotice.opening(r));
    }
    @Test public void receiptsPreserveSource() throws Exception {
        JSONObject r=new JSONObject().put("source","automatic").put("at",GrabPolicy.parseTime("2026-12-09 09:08:07"));
        assertTrue(ActivityNotice.receipt(r).contains("助手确认 12月9日 09:08:07"));
        r.put("registered_at",GrabPolicy.parseTime("2026-12-09 09:08:05"));
        assertEquals("学校报名记录 12月9日 09:08:05",ActivityNotice.receipt(r));
    }
    @Test public void updatesAndCancellationsAreDistinct() throws Exception {
        JSONObject r=new JSONObject().put("source","automatic").put("title","  校园\n  讲座 ");
        assertEquals("报名成功 · 校园 讲座",ActivityNotice.heading(r));
        r.put("update_reason","地点已更新");
        assertEquals("活动有变动 · 校园 讲座",ActivityNotice.heading(r));
        assertEquals("已取消 · 校园 讲座",ActivityNotice.heading(r.put("inactive",true)));
    }
    @Test public void detailsIncludeConditionsAndPoints() throws Exception {
        JSONObject r=new JSONObject().put("requirements","签到、签退").put("credit",9).put("description","可获得0.5积分").put("notice_points","有积分").put("place","图书馆");
        assertTrue(ActivityNotice.details(r).contains("图书馆  ·  有积分\n签到、签退"));
    }
}
