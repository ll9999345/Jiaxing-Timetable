package cn.local.zfjw.schedule;
import org.junit.Test;
import static org.junit.Assert.*;

public class NoticeLoginTest {
    @Test public void collegeArticlesAreSupportedWithoutTrustingOtherOrigins() {
        if(CampusProfile.XMUT){assertTrue(NoticeLogin.supported("https://jwc.xmut.edu.cn/info/1.htm"));assertFalse(NoticeLogin.supported("https://jwc.zjxu.edu.cn/info/1.htm"));assertFalse(NoticeLogin.supported("https://jwc.xmut.edu.cn.evil.test/info/1.htm"));return;}
        for(String host:new String[]{"aic","jxgcxy","sfxy","sxy","sjkxxy","cfs","tyyjxb"})assertTrue(NoticeLogin.supported("https://"+host+".zjxu.edu.cn/info/1001/1.htm"));
        assertFalse(NoticeLogin.supported("https://aic.zjxu.edu.cn.evil.example/info/1001/1.htm"));
        assertFalse(NoticeLogin.supported("https://newca.zjxu.edu.cn/cas/login"));
        assertFalse(NoticeLogin.supported("https://mp.weixin.qq.com/s/example"));
    }
    @Test public void repairsHistoricalListPageJoin() throws Exception {
        if(CampusProfile.XMUT){assertEquals("https://jwc.xmut.edu.cn/info/1.htm",NoticeLogin.normalize("https://jwc.xmut.edu.cn/info/1.htm"));return;}
        assertEquals("https://medicine.zjxu.edu.cn/info/1044/6858.htm",NoticeLogin.normalize("https://medicine.zjxu.edu.cn/tzgg.htm/info/1044/6858.htm"));
        assertEquals("https://cy.zjxu.edu.cn/info/10509/89185.htm",NoticeLogin.normalize("https://cy.zjxu.edu.cn/info/10509/89185.htm"));
    }
    @Test public void rejectsCredentialExfiltrationTargets() {
        for(String url:new String[]{"https://newca.zjxu.edu.cn.evil.example/cas/login","http://newca.zjxu.edu.cn/cas/login","https://user:password@newca.zjxu.edu.cn/cas/login","file:///data/data/a","javascript:alert(1)","https://jwc.zjxu.edu.cn:8080/x"})assertFalse(url,NoticeLogin.trusted(url));
        assertEquals(!CampusProfile.XMUT,NoticeLogin.isCas("https://newca.zjxu.edu.cn/cas/login?service=x"));
        assertFalse(NoticeLogin.isCas("https://jwc.zjxu.edu.cn/cas/login"));
    }
    @Test public void schoolCallbackMayUseHttpButCasMayNot() {
        assertEquals(!CampusProfile.XMUT,NoticeLogin.trusted("http://jwc.zjxu.edu.cn/system/resource/code/auth/clogin.jsp"));
        assertFalse(NoticeLogin.trusted("http://newca.zjxu.edu.cn/cas/login"));
    }
    @Test public void articleProofRejectsLoginAndWrongArticle() throws Exception {
        String target="https://jwc.zjxu.edu.cn/info/1.htm",title="关于学生转专业工作的通知";
        assertFalse(NoticeLogin.article(new NoticeLogin.Page("https://newca.zjxu.edu.cn/cas/login",title,200),target,title));
        assertFalse(NoticeLogin.article(new NoticeLogin.Page(target,"<title>另一份学校通知</title>",200),target,title));
        assertTrue(NoticeLogin.article(new NoticeLogin.Page(target,"<h1>关于学生转专业工作的通知</h1><article>内容</article>",200),target,title));
    }
    @Test public void failedCasFormHasNoFabricatedValues() {
        assertEquals("",CasProtocol.hiddenValue("<html>changed</html>","lt"));
        assertEquals("a&b",CasProtocol.hiddenValue("<input value='a&amp;b' name='lt'>","lt"));
        assertEquals("",CasProtocol.scriptValue("changed","aes1"));
    }
    @Test public void legacyCallbackUsesTlsAndRetainsEscapes() throws Exception {
        if(CampusProfile.XMUT)return;
        String tail="/system/resource/code/auth/clogin.jsp?t=a%2Bb%26x%3D1&service=a%2Fb";
        assertEquals("https://jwc.zjxu.edu.cn"+tail,NoticeLogin.transport("http://jwc.zjxu.edu.cn:80"+tail));
        assertEquals("https://jwc.zjxu.edu.cn"+tail,NoticeLogin.normalize("http://jwc.zjxu.edu.cn"+tail));
        assertThrows(java.io.IOException.class,()->NoticeLogin.transport("http://newca.zjxu.edu.cn/cas/login"));
        assertThrows(java.io.IOException.class,()->NoticeLogin.transport("http://jwc.zjxu.edu.cn.evil.example/"));
        assertThrows(java.io.IOException.class,()->NoticeLogin.transport("https://user@jwc.zjxu.edu.cn/"));
    }
    @Test public void serviceRejectsUnsafeAddressesAndPaths() throws Exception {
        assertEquals("http://192.168.1.25:8080",Api.normalize("http://192.168.1.25:8080/"));
        for(String url:new String[]{"http://example.org","http://10.1.2.3.example.org","https://user@host/","http://127.0.0.1/?key=x"})
            assertThrows(IllegalArgumentException.class,()->Api.normalize(url));
        assertThrows(IllegalArgumentException.class,()->Api.get("https://example.org","test","//other.example/"));
    }
}
