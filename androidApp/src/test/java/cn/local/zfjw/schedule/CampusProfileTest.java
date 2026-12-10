package cn.local.zfjw.schedule;
import org.junit.Test;
import org.json.*;
import static org.junit.Assert.*;

public class CampusProfileTest {
    @Test public void credentialOriginsCannotCrossSchoolsOrPorts(){
        assertTrue(CampusProfile.trustedAcademic("http://jw.xmut.edu.cn/jwglxt/a",true));
        assertTrue(CampusProfile.trustedAcademic("https://jw.xmut.edu.cn/jwglxt/a",true));
        assertFalse(CampusProfile.trustedAcademic("http://jw.xmut.edu.cn/jwglxt/a",false));
        assertFalse(CampusProfile.trustedAcademic("https://jwzx.zjxu.edu.cn/jwglxt/a",true));
        for(String s:new String[]{"https://jw.xmut.edu.cn.evil.test/a","https://user@jw.xmut.edu.cn/a","http://jw.xmut.edu.cn:8080/a","file:///a","https://jwc.xmut.edu.cn/a"})assertFalse(s,CampusProfile.trustedAcademic(s,true));
    }
    @Test public void publicNoticesDoNotTrustLookalikes(){
        assertTrue(CampusProfile.publicXmut("https://cs.xmut.edu.cn/info/1.htm"));
        assertFalse(CampusProfile.publicXmut("https://cs.xmut.edu.cn.evil.test/a"));
        assertFalse(CampusProfile.publicXmut("https://xmut.edu.cn@evil.test/a"));
        assertFalse(CampusProfile.publicXmut("https://cs.xmut.edu.cn:8443/a"));
    }
    @Test public void schoolBellTimesCoverCoursesWithoutGuessing()throws Exception {
        JSONArray raw=new JSONArray("[{jcmc:'第1节',qssj:'8:20',jssj:'9:05'},{jcmc:'第2节',qssj:'09:15:00',jssj:'10:00:00'}]");
        JSONArray result=JwParser.timeSlots(raw,new JSONArray("[{periods:[1,2]}]"));
        assertEquals("08:20",result.getJSONObject(0).getString("startTime"));
        assertEquals("10:00",result.getJSONObject(1).getString("endTime"));
        try{JwParser.timeSlots(raw,new JSONArray("[{periods:[1,3]}]"));fail("incomplete periods accepted");}catch(JSONException expected){}
        try{JwParser.timeSlots(new JSONArray("[{jcmc:1,qssj:'10:00',jssj:'09:00'}]"),new JSONArray());fail("reversed times accepted");}catch(JSONException expected){}
    }
}
