package cn.local.jxda.assistant;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ActivityPointsTest {
    @Test public void useOnlyTheStudentFlag() throws Exception {
        JSONObject hd=new JSONObject().put("yjf",true).put("sfyjf",false).put("xs",0);
        assertEquals("有积分",ActivityPoints.fromSchool(hd));
        assertEquals("无积分",ActivityPoints.fromSchool(hd.put("yjf",false).put("xs",9)));
        assertEquals("积分未公布",ActivityPoints.fromSchool(hd.put("yjf",JSONObject.NULL)));
    }
    @Test public void neverGuessFromOldHoursOrDescription() throws Exception {
        JSONObject r=new JSONObject().put("credit",3).put("points_label","0.5 积分（简介）").put("description","可得0.5积分");
        assertEquals("积分未公布",ActivityPoints.label(r));
        assertEquals("无积分",ActivityPoints.label(r.put("notice_points","无积分")));
    }
    @Test public void keepOnlyOneFlagAndNoNumericAwardInNotification()throws Exception {
        JSONObject r=new JSONObject().put("notice_points","有积分").put("description","需要签到、签退，提供1积分。")
            .put("requirements","需要签到、签退，提供1积分。另有2学时，请扫码进群。");
        String text=ActivityNotice.details(r);
        assertTrue(text.contains("签到、签退")&&text.contains("扫码进群"));
        assertTrue(text.contains("有积分")&&!text.contains("学时")&&!text.contains("1积分"));
        assertFalse(EnrollmentResults.details(r).contains("积分"));
    }
    @Test public void retainNegationInAttendanceText()throws Exception {
        assertEquals("不需要签到和签退",ActivityPoints.attendance(new JSONObject().put("description","欢迎参加。不需要签到和签退。")));
    }
}
