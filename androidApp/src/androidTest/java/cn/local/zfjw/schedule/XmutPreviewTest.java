package cn.local.zfjw.schedule;
import android.content.*;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.xingheyuzhuan.shiguangschedule.AcademicSyncWorker;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Public retrieval only. Never provisions or submits an academic account. */
@RunWith(AndroidJUnit4.class)
public class XmutPreviewTest {
    @Test public void publicFeedsAndFreshInstallIsolation()throws Exception {
        assumeTrue(CampusProfile.XMUT&&"true".equals(InstrumentationRegistry.getArguments().getString("public_live")));
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("cn.local.xmut.schedule",c.getPackageName());
        assertFalse("Do not run this fresh-install check after a classmate has saved an account",AcademicAccount.saved(c));
        assertFalse(SchoolAccount.saved(c));
        assertTrue(AcademicSyncWorker.Companion.getBUSY().compareAndSet(false,true));
        JSONObject result=new JSONObject().put("package",c.getPackageName()).put("live_account_verified",false);
        try{
            InstrumentationRegistry.getInstrumentation().startActivitySync(new Intent(c,com.xingheyuzhuan.shiguangschedule.MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try{new AcademicDataSource(c).get("grades",true);fail("Missing account should not submit credentials");}
            catch(IOException expected){assertEquals("academic_account_missing",expected.getMessage());}
            JSONObject notices=PhoneNotices.collect(c,new JSONObject());assertTrue(notices.getJSONArray("items").length()>0);
            JSONArray sources=notices.getJSONArray("sources");
            for(int i=0;i<sources.length();i++)assertTrue(sources.getJSONObject(i).getString("url").contains(".xmut.edu.cn/"));
            result.put("notice_count",notices.getJSONArray("items").length()).put("sources",sources).put("account_isolation_passed",true);
            AcademicSyncWorker.Companion.save(c.getSharedPreferences("zfjw",0),"notices",notices);
            try(InputStream in=c.getAssets().open("captcha-ddddocr.onnx")){assertTrue(in.available()>50_000_000);}
            result.put("embedded_model",true);
            try{JwClient.Response page=new JwClient(c).request(JwClient.LOGIN,null);result.put("academic_login_page_reachable",page.text().contains("yhm"));}
            catch(Exception error){result.put("academic_login_page_reachable",false).put("academic_network_error",error.getClass().getSimpleName());}
            result.put("completed_at",System.currentTimeMillis());
            try(FileOutputStream out=c.openFileOutput("xmut-public-verification.json",Context.MODE_PRIVATE)){out.write(result.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        }finally{AcademicSyncWorker.Companion.getBUSY().set(false);}
    }
}
