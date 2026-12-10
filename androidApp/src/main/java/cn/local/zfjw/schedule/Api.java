package cn.local.zfjw.schedule;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Read-only personal service client. Credentials never appear in a URL. */
public final class Api {
    public static String base(SharedPreferences p){return p.getString("base","");}
    public static String normalize(String value)throws Exception {
        URI u=new URI(value.trim());String scheme=u.getScheme();String host=u.getHost();
        if(host==null||!("https".equals(scheme)||"http".equals(scheme))||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!(u.getPath()==null||u.getPath().isEmpty()||"/".equals(u.getPath())))throw new IllegalArgumentException();
        if("http".equals(scheme)&&!(host.equals("localhost")||host.matches("(10|127)\\.(\\d{1,3}\\.){2}\\d{1,3}")||host.matches("192\\.168\\.\\d{1,3}\\.\\d{1,3}")||host.matches("172\\.(1[6-9]|2[0-9]|3[01])\\.\\d{1,3}\\.\\d{1,3}")||host.endsWith(".local")))throw new IllegalArgumentException();
        return new URI(scheme,null,host,u.getPort(),null,null,null).toString();
    }
    public static javax.crypto.SecretKey key()throws Exception {
        KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);
        if(!k.containsAlias("jw-service-token")){
            KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");g.init(new KeyGenParameterSpec.Builder("jw-service-token",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());g.generateKey();
        }
        return (javax.crypto.SecretKey)k.getKey("jw-service-token",null);
    }
    public static void saveToken(SharedPreferences p,String value)throws Exception {
        if(!encrypted(p.edit(),value).commit())throw new IOException();
    }
    static synchronized void saveConnection(SharedPreferences p,String base,String secret)throws Exception {
        String address=normalize(base);
        SharedPreferences.Editor edit=p.edit().putString("base",address).putBoolean("phone_direct",false);
        if(!secret.isEmpty())encrypted(edit,secret);
        else if(!address.equals(base(p))||token(p).isEmpty())throw new IllegalArgumentException();
        if(!edit.commit())throw new IOException();
    }
    private static SharedPreferences.Editor encrypted(SharedPreferences.Editor edit,String value)throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());
        String packed=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(value.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        return edit.putString("token_enc",packed).remove("token");
    }
    public static String token(SharedPreferences p)throws Exception {
        String legacy=p.getString("token","");if(!legacy.isEmpty()){saveToken(p,legacy);return legacy;}
        String packed=p.getString("token_enc","");if(packed.isEmpty())return "";String[] parts=packed.split(":");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    static JSONObject get(SharedPreferences p,String path)throws Exception {
        final String server,secret;
        synchronized(Api.class) {
            if(AcademicDataSource.phone(p))throw new IOException("academic_connection_changed");
            server=base(p);
            secret=token(p);
        }
        // Do not hold the settings lock over a network request.
        JSONObject response=get(server,secret,path);
        synchronized(Api.class) {
            if(AcademicDataSource.phone(p)||!server.equals(base(p))||!secret.equals(token(p)))
                throw new IOException("academic_connection_changed");
        }
        return response;
    }
    public static JSONObject get(String base,String token,String path)throws Exception {
        if(base.isEmpty()||token.isEmpty())throw new IOException("not_configured");
        if(!path.startsWith("/")||path.startsWith("//"))throw new IllegalArgumentException();
        HttpURLConnection c=(HttpURLConnection)new URL(normalize(base)+path).openConnection();c.setConnectTimeout(7000);c.setReadTimeout(25000);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("X-Token",token);c.setRequestProperty("Accept","application/json");
        try{
            int code=c.getResponseCode();if(code!=200)throw new IOException(code==401?"unauthorized":"http_"+code);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;
            try(InputStream in=c.getInputStream()){while((n=in.read(buffer))!=-1){bytes.write(buffer,0,n);if(bytes.size()>4*1024*1024)throw new IOException("too_large");}}
            return new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
        }finally{c.disconnect();}
    }
    public static String problem(Exception e){String msg=e.getMessage();return "unauthorized".equals(msg)?"连接密钥失效，请在设置中更新。":"not_configured".equals(msg)?"请先连接教务服务。":e instanceof org.json.JSONException?"服务返回的数据不完整，已保留原有内容。":"暂时连不上教务服务，请检查手机与 Mac 的网络及服务状态。";}
}
