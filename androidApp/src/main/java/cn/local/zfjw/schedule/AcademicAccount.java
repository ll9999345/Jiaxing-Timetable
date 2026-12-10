package cn.local.zfjw.schedule;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;

/** The academic-system account is separate from the CAS account. Never exported or bundled. */
public final class AcademicAccount {
    public static JSONObject load(Context context) {
        try {
            String packed=context.getSharedPreferences("zfjw",0).getString("academic_account_enc","");
            if(packed.isEmpty())return new JSONObject();
            String[] parts=packed.split(":");Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,Api.key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
            return new JSONObject(new String(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8));
        } catch(Exception e){return new JSONObject();}
    }
    public static boolean saved(Context context){JSONObject a=load(context);return !a.optString("user").isEmpty()&&!a.optString("password").isEmpty();}
    public static synchronized void save(Context context,String user,String password)throws Exception {
        if(user.trim().isEmpty()||password.isEmpty())throw new IllegalArgumentException();
        JSONObject previous=load(context);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,Api.key());
        String raw=new JSONObject().put("user",user.trim()).put("password",password).toString();
        String packed=Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(raw.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        SharedPreferences.Editor edit=context.getSharedPreferences("zfjw",0).edit().putString("academic_account_enc",packed).putBoolean("phone_direct",true).remove("academic_login_cooldown");
        if(!previous.optString("user").isEmpty()&&!previous.optString("user").equals(user.trim())) {
            CourseJobs.INSTANCE.accountLeaving(context,previous.optString("user"));
            for(String key:new String[]{"grades","gpa","exams","schedule","today"})edit.remove("cache_"+key).remove("saved_"+key);
            // Personal timetable tables are retained. A new account's table requires review.
        }
        if(!edit.commit())throw new IOException("account_save_failed");
        JwClient.clearSession();
    }
    public static synchronized void forget(Context context){CourseJobs.INSTANCE.accountLeaving(context,load(context).optString("user"));context.getSharedPreferences("zfjw",0).edit().remove("academic_account_enc").remove("academic_login_cooldown").apply();JwClient.clearSession();}
    public static void consumePrivateImport(Context context)throws Exception {
        File f=new File(context.getFilesDir(),"academic-account-import.json");if(!f.exists())return;
        if(f.length()>8192)throw new IOException("invalid_import");
        try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] b=new byte[1024];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            JSONObject a=new JSONObject(out.toString("UTF-8"));save(context,a.getString("user"),a.getString("password"));
        }
        if(!f.delete())throw new IOException("import_cleanup_failed");
    }
}
