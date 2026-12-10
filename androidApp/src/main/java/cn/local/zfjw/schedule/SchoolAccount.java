package cn.local.zfjw.schedule;

import android.content.*;
import android.util.Base64;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.io.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;

/** School account encrypted with this app's non-exportable Android Keystore key. */
public final class SchoolAccount {
    public static JSONObject load(Context context) {
        try {
            String value=context.getSharedPreferences("zfjw",0).getString("school_account_enc","");
            if(value.isEmpty())return new JSONObject();
            String[] parts=value.split(":");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,Api.key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
            return new JSONObject(new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8));
        } catch(Exception error){return new JSONObject();}
    }
    public static boolean saved(Context c){JSONObject a=load(c);return !a.optString("user").isEmpty()&&!a.optString("password").isEmpty();}
    public static void save(Context context,String user,String password)throws Exception {
        if(user.trim().isEmpty()||password.isEmpty())throw new IllegalArgumentException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,Api.key());
        String raw=new JSONObject().put("user",user.trim()).put("password",password).toString();
        String packed=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(raw.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        if(!context.getSharedPreferences("zfjw",0).edit().putString("school_account_enc",packed).remove("notice_login_cooldown").commit())throw new IOException("save_failed");
    }
    /** Optional one-use local provisioning; never accepted from an exported component. */
    public static void consumePrivateImport(Context context) throws Exception {
        File file=new File(context.getFilesDir(),"school-account-import.json");if(!file.exists())return;
        if(file.length()>8192)throw new IOException("invalid_import");
        try(InputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[1024];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            JSONObject a=new JSONObject(out.toString("UTF-8"));save(context,a.getString("user"),a.getString("password"));
        }
        if(!file.delete())throw new IOException("import_cleanup_failed");
    }
}
