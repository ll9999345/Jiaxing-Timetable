package cn.local.zfjw.schedule;
import org.json.*;
import org.junit.Test;
import java.time.LocalDate;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import javax.crypto.Cipher;
import static org.junit.Assert.*;

public class JwParserTest {
    @Test public void coursesRetainOddEvenAndRejectMalformedSpans()throws Exception {
        assertEquals("[1,3,5,7,10,12]",JwParser.weeks("1-8周（单）,10-12周(双)").toString());
        JSONObject r=new JSONObject("{kcmc:'病理学',xqj:'星期三',jcs:'3-5节',zcd:'1-8周',cdmc:'教室'}");
        JSONObject c=JwParser.course(r);assertEquals(3,c.getInt("weekday"));assertEquals("[3,5]",c.getJSONArray("periods").toString());
        r.put("jcs","5-3节");assertThrows(JSONException.class,()->JwParser.course(r));
        assertThrows(JSONException.class,()->JwParser.weeks("未公布"));
        assertThrows(JSONException.class,()->JwParser.weeks("1-999999周"));
    }
    @Test public void totalAndTermStatsIncludeZeroGpaAndNumericGradeConversion()throws Exception {
        JSONArray raw=new JSONArray("[{xnm:2025,xqm:3,kcmc:'A',xf:2,jd:0,cj:50},{xnm:2025,xqm:12,kcmc:'B',xf:3,jd:4,cj:'优秀',bfzcj:90},{xnm:2025,xqm:12,kcmc:'C',xf:1,jd:3,cj:'良好'}]");
        JSONObject result=JwParser.grades(raw),stats=result.getJSONObject("stats");assertEquals(3,stats.getInt("courses"));assertEquals(6,stats.getDouble("credits"),0);assertEquals(2.5,stats.getDouble("gpa"),0);assertEquals(70,stats.getDouble("average"),0);assertEquals(1,stats.getInt("failed"));
        assertEquals(2,result.getJSONArray("by_term").length());assertEquals("优秀",result.getJSONArray("grades").getJSONObject(1).getString("score"));
    }
    @Test public void calendarAndExamFallbacksAreExplicit()throws Exception {
        assertEquals("2025",JwParser.currentTerm(LocalDate.of(2026,1,15)).getString("xnm"));
        assertEquals("12",JwParser.currentTerm(LocalDate.of(2026,3,1)).getString("xqm"));
        assertEquals("16",JwParser.currentTerm(LocalDate.of(2026,7,1)).getString("xqm"));
        JSONObject e=JwParser.exam(new JSONObject("{kcmc:'考试',ksrq:'2026-11-01',jxdd:'教室',zwxh:0,khlxmc:'闭卷'}"));assertEquals("0",e.getString("seat"));assertEquals("教室",e.getString("location"));
    }
    @Test public void rsaMatchesSchoolJsbnWithoutLeadingByteAssumptions()throws Exception {
        KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");generator.initialize(1024);KeyPair pair=generator.generateKeyPair();RSAPublicKey publicKey=(RSAPublicKey)pair.getPublic();
        String encrypted=JwParser.encrypt("本地回归-abc",Base64.getEncoder().encodeToString(publicKey.getModulus().toByteArray()),Base64.getEncoder().encodeToString(publicKey.getPublicExponent().toByteArray()));
        Cipher decrypt=Cipher.getInstance("RSA/ECB/PKCS1Padding");decrypt.init(Cipher.DECRYPT_MODE,pair.getPrivate());assertEquals("本地回归-abc",new String(decrypt.doFinal(Base64.getDecoder().decode(encrypted)),java.nio.charset.StandardCharsets.UTF_8));
    }
    @Test public void academicCredentialsCannotFollowAnotherOrigin(){
        assertTrue(JwClient.trusted(CampusProfile.ORIGIN+"/jwglxt/xtgl/login_slogin.html"));
        for(String url:new String[]{"http://jwzx.zjxu.edu.cn/a","https://jwzx.zjxu.edu.cn.evil.example/a","https://x@jwzx.zjxu.edu.cn/a","https://jwzx.zjxu.edu.cn:8443/a","https://newca.zjxu.edu.cn/cas/login"})assertFalse(url,JwClient.trusted(url));
    }
    @Test public void publicFeedUsesPublicationLabelNotEventDate()throws Exception {
        String html="<div class='sp-list'><li><a href='info/1001/2.htm' title='2026-11-01举办职业规划比赛'>标题</a><span>2026-10-30</span></li><li><a href='javascript:alert(1)'>不能执行网页脚本</a></li></div>";
        JSONArray rows=PhoneNotices.parse(html,"https://medicine.zjxu.edu.cn/tzgg.htm","sp-list",true);assertEquals(1,rows.length());assertEquals("2026-10-30",rows.getJSONObject(0).getString("date"));assertEquals("https://medicine.zjxu.edu.cn/info/1001/2.htm",rows.getJSONObject(0).getString("url"));
        assertEquals(0,PhoneNotices.parse("<a href='/info/1.htm'>2026-11-01只有活动日期没有发布时间</a>","https://medicine.zjxu.edu.cn/","",true).length());
    }
    @Test public void dayTileAndLiteralWindowLinksWorkWithoutExecutingJavascript()throws Exception {
        String html="<div class='notice'><div onclick=\"window.open('/info/1/22.htm', '_blank')\"><b>30</b><span>2026.10</span><h3>校内活动公告标题</h3></div></div>";
        JSONArray rows=PhoneNotices.parse(html,"https://jjxy.zjxu.edu.cn/","notice",false);assertEquals(1,rows.length());assertEquals("https://jjxy.zjxu.edu.cn/info/1/22.htm",rows.getJSONObject(0).getString("url"));
        assertEquals("2026-10-30",PhoneNotices.date("30 2026.10"));
        assertEquals("",PhoneNotices.date("2026-02-30"));
    }
}
