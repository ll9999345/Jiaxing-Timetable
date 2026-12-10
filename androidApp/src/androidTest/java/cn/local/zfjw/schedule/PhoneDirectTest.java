package cn.local.zfjw.schedule;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.xingheyuzhuan.shiguangschedule.AcademicSyncWorker;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt-in live checks on the owner's phone. No passwords or raw grades in test output. */
@RunWith(AndroidJUnit4.class)
public class PhoneDirectTest {
    @Test public void freshLoginAndAllDataWithoutPersonalService()throws Exception {
        assumeTrue("Explicit live validation required", "true".equals(InstrumentationRegistry.getArguments().getString("live")));
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();SharedPreferences p=c.getSharedPreferences("zfjw",0);
        assertTrue("Academic account must already be provisioned privately",AcademicAccount.saved(c));
        String base=p.getString("direct_test_original_base",p.getString("base",""));
        if(base.equals("http://127.0.0.1:9"))base=InstrumentationRegistry.getArguments().getString("restore_service_base",base);
        boolean busy=AcademicSyncWorker.Companion.getBUSY().compareAndSet(false,true);assertTrue("Other sync is active",busy);
        long began=System.currentTimeMillis();JSONObject evidence=new JSONObject().put("started_at",began);
        try{
            // Keep this foreground integration check visible. ColorOS can terminate a
            // headless instrumentation process before bounded network calls complete.
            InstrumentationRegistry.getInstrumentation().startActivitySync(new android.content.Intent(c,
                com.xingheyuzhuan.shiguangschedule.MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            // An unreachable local service makes accidental fallback observable.
            assertTrue(p.edit().putString("direct_test_original_base",base).putString("base","http://127.0.0.1:9").putBoolean("phone_direct",true).commit());
            JwClient.clearSession();AcademicDataSource source=new AcademicDataSource(c);
            for(String key:new String[]{"schedule","today","grades","exams","notices"}){
                JSONObject value=source.get(key,true);ScheduleData.validate(key,value);assertEquals("phone_school_direct",value.getString("sync_source"));
                if(key.equals("schedule"))assertTrue("School courses missing",value.getJSONArray("courses").length()>0);
                if(key.equals("grades")){assertTrue("School grades missing",value.getJSONArray("grades").length()>0);assertTrue(value.getJSONArray("by_term").length()>0);evidence.put("grade_summary",value.getJSONObject("stats"));}
                if(key.equals("notices")){assertEquals(21,value.getJSONArray("sources").length());assertTrue(value.getJSONArray("items").length()>0);JSONArray states=new JSONArray();for(int i=0;i<value.getJSONArray("sources").length();i++){JSONObject state=value.getJSONArray("sources").getJSONObject(i);states.put(new JSONObject().put("source",state.getString("name")).put("status",state.getString("status")).put("count",state.getInt("count")));}evidence.put("notice_sources",states);}
                AcademicSyncWorker.Companion.save(p,key,value);
                String field=key.equals("schedule")?"courses":key.equals("notices")?"items":key;
                evidence.put(key+"_count",value.optJSONArray(field)==null?JSONObject.NULL:value.getJSONArray(field).length());
                evidence.put(key+"_saved",p.getLong("saved_"+key,0));
            }
            assertTrue("Fresh login not verified",p.getLong("academic_auth_verified_at",0)>=began);
            assertEquals("ddddocr_on_device",p.getString("academic_ocr_engine",""));
            assertTrue("This login must exercise phone OCR",p.getLong("academic_ocr_at",0)>=began);
            evidence.put("fresh_login",true).put("ocr_on_phone",true).put("ocr_ms",p.getLong("academic_ocr_ms",0)).put("service_address_during_test","http://127.0.0.1:9").put("completed_at",System.currentTimeMillis());
            try(FileOutputStream out=c.openFileOutput("phone-direct-verification.json",Context.MODE_PRIVATE)){out.write(evidence.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        }finally{p.edit().putString("base",base).remove("direct_test_original_base").commit();AcademicSyncWorker.Companion.getBUSY().set(false);}
    }
}
