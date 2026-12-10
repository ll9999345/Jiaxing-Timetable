package cn.local.jxda.assistant;

import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import android.webkit.CookieManager;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.*;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.io.*;
import java.net.*;

/**
 * Best-effort unattended CAS login, done entirely on the phone.
 *
 * Flow: GET the CAS page (cookie jar) -> parse lt/execution -> GET the captcha image of the
 * same session -> OCR it locally -> POST credentials -> verify the platform session.
 * If OCR misses, the caller falls back to the human one-tap WebView login.
 */
public final class CasAutoLogin {
    static final String CAS = "https://newca.zjxu.edu.cn/cas/login"
            + "?service=https%3A%2F%2Ftwdekt.zjxu.edu.cn%2Fdekt%2F";
    static final String BASE = "https://newca.zjxu.edu.cn";

    public interface Done { void run(boolean ok, String detail); }

    public static void attempt(Context ctx, String user, String password, Done done) {
        attempt(ctx,user,password,false,done);
    }
    static void attempt(Context ctx,String user,String password,boolean verifyCredentials,Done done) {
        final long generation = LoginActivity.manualLoginGeneration;
        final String loginAddress=CAS+(verifyCredentials?"&renew=true":"");
        new Thread(() -> {
            CookieManager webCookies = CookieManager.getInstance();
            webCookies.setAcceptCookie(true);
            CasCookies cookies=new CasCookies();
            try {
                if(!verifyCredentials){
                    cookies.seed(CAS,webCookies.getCookie(CAS));
                    cookies.seed(MobileApi.SESSION_URL,webCookies.getCookie(MobileApi.SESSION_URL));
                }
                CasProtocol.Result result=CasProtocol.authenticate(new CasProtocol.Portal() {
                    boolean submitted;
                    String rejection="credentials_or_captcha_rejected";
                    public String rejectionReason(){return rejection;}
                    void check() throws IOException { ensureAllowed(ctx,generation); }
                    public String page() throws Exception { check();String page=get(loginAddress,cookies);check();return page; }
                    public String cookie() throws Exception { check();return cookies.header(MobileApi.SESSION_URL); }
                    public boolean valid(String cookie) throws Exception {
                        check();
                        if(verifyCredentials&&!submitted)return false;
                        try { boolean valid=MobileApi.validCookie(cookie);check();return valid; }
                        catch(IOException error) { if(MobileApi.isSessionError(error.getMessage())) return false;throw error; }
                    }
                    public String encryptionScripts() throws Exception {
                        check();
                        String aes=get(BASE+"/cas/themes/common/js/aes.js",cookies);
                        check();
                        String jquery=get(BASE+"/cas/themes/common/js/jquery-3.5.0.min.js",cookies);
                        check();return aes+"\n"+jquery;
                    }
                    public String captcha() throws Exception {
                        check();byte[] png=getBytes(BASE+"/cas/captcha.html?s="+System.currentTimeMillis(),cookies);
                        check();String code=ocr(ctx,png);check();return code;
                    }
                    public boolean submit(String body) throws Exception {
                        check();submitted=true;HttpURLConnection connection=open(loginAddress,cookies);
                        int status;String location;
                        try {
                            connection.setRequestMethod("POST");connection.setDoOutput(true);
                            connection.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
                            connection.setRequestProperty("Origin",BASE);
                            connection.setRequestProperty("Referer",CAS);
                            try(OutputStream stream=connection.getOutputStream()){stream.write(body.getBytes("UTF-8"));}
                            status=connection.getResponseCode();check();
                            if(status==429) throw new IOException("rate_limited");
                            acceptCookies(CAS,connection,cookies);location=connection.getHeaderField("Location");
                            if(status==200) {
                                try(InputStream in=connection.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                                    byte[] block=new byte[8192];int n;
                                    while((n=in.read(block))!=-1){if(out.size()+n>2*1024*1024)throw new IOException("response_too_large");out.write(block,0,n);}
                                    String response=out.toString("UTF-8");
                                    rejection=CasProtocol.rejectionReason(response);
                                    RecoveryWorker.prefs(ctx).edit().putString("autologin_error_summary",CasProtocol.rejectionDiagnostic(response))
                                        .putBoolean("autologin_returned_form",!CasProtocol.hiddenValue(response,"execution").isEmpty()).apply();
                                }
                            }
                            // Store only a bounded code, never a response body, cookie or credential.
                            RecoveryWorker.prefs(ctx).edit().putInt("autologin_http_status",status)
                                .putString("autologin_rejection_kind",status==200?rejection:"").apply();
                        } finally {connection.disconnect();}
                        if((status==302||status==303) && location!=null){
                            get(new URL(new URL(CAS),location).toString(),cookies);check();return true;
                        }
                        return false;
                    }
                },user,password);
                ensureAllowed(ctx,generation);
                if(result.ok()) {
                    android.content.SharedPreferences p=RecoveryWorker.prefs(ctx);
                    MobileApi.saveCookie(p,result.cookie);
                    for(CasCookies.Change change:cookies.changes)webCookies.setCookie(change.url,change.value);
                    webCookies.flush();
                    p.edit().putLong("session_verified_at",System.currentTimeMillis()).putBoolean("session_valid",true)
                            .putInt("autologin_tries",0).apply();
                }
                post(done,result.ok(),result.reason);
            } catch(Exception error) {
                String reason=error.getMessage();
                if(!("manual_login".equals(reason)||"paused".equals(reason)||"cas_encryption_changed".equals(reason)||"rate_limited".equals(reason)))
                    reason=error.getClass().getSimpleName();
                post(done,false,reason);
            }
        },"cas-autologin").start();
    }

    static void ensureAllowed(Context ctx,long generation) throws IOException {
        if(LoginActivity.manualLoginActive || generation!=LoginActivity.manualLoginGeneration) throw new IOException("manual_login");
        if(!RecoveryWorker.enabled(ctx)) throw new IOException("paused");
    }

    static void post(Done done, boolean ok, String detail) {
        new Handler(Looper.getMainLooper()).post(() -> done.run(ok, detail));
    }

    static HttpURLConnection open(String address, CasCookies cookies) throws IOException {
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol()) || !("newca.zjxu.edu.cn".equals(url.getHost()) || "twdekt.zjxu.edu.cn".equals(url.getHost())))
            throw new IOException("untrusted_redirect");
        HttpURLConnection c = (HttpURLConnection)url.openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(20000); c.setInstanceFollowRedirects(false);
        String cookie = cookies.header(address); if (!cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/111 Mobile Safari/537.36");
        return c;
    }
    static void acceptCookies(String url, HttpURLConnection c, CasCookies cookies) throws IOException {
        cookies.accept(url,c.getHeaderFields());
    }
    static String get(String url, CasCookies cookies) throws IOException { return new String(getBytes(url, cookies), "UTF-8"); }
    static byte[] getBytes(String url, CasCookies cookies) throws IOException {
        for (int redirects = 0; redirects < 8; redirects++) {
            HttpURLConnection c = open(url, cookies);
            try {
                int status = c.getResponseCode(); acceptCookies(url, c, cookies);
                if(status==429) throw new IOException("rate_limited");
                if (status >= 300 && status < 400) {
                    String location = c.getHeaderField("Location");
                    if (location == null) throw new IOException("missing_redirect");
                    url = new URL(new URL(url), location).toString(); continue;
                }
                if (status != 200) throw new IOException("cas_http_" + status);
                try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) != -1) {
                        if (out.size() + n > 2 * 1024 * 1024) throw new IOException("response_too_large");
                        out.write(buf, 0, n);
                    }
                    return out.toByteArray();
                }
            } finally { c.disconnect(); }
        }
        throw new IOException("redirect_limit");
    }

    static String ocr(Context ctx, byte[] png) {
        long began=System.currentTimeMillis();
        try {
            String value=MobileCaptcha.recognize(ctx,png);
            if(value!=null&&value.matches("[A-Za-z0-9]{4}")) {
                RecoveryWorker.prefs(ctx).edit().putString("captcha_engine","ddddocr_on_device")
                        .putLong("captcha_elapsed_ms",System.currentTimeMillis()-began).apply();
                return value;
            }
        }catch(Exception error){RecoveryWorker.prefs(ctx).edit().putString("captcha_model_error",error.getClass().getSimpleName()).apply();}
        RecoveryWorker.prefs(ctx).edit().putString("captcha_engine","mlkit_fallback").apply();
        try {
            Bitmap bitmap = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.length);
            if (bitmap == null) return null;
            TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            final CountDownLatchBox box = new CountDownLatchBox();
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener(text -> { box.value = text.getText(); box.done(); })
                    .addOnFailureListener(e -> box.done());
            try { box.await(8000); return box.value; }
            finally { recognizer.close(); bitmap.recycle(); }
        } catch (Exception error) {
            return null;
        }
    }

    static final class CountDownLatchBox {
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        volatile String value = null;
        void done() { latch.countDown(); }
        boolean await(long ms) { try { return latch.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (InterruptedException e) { return false; } }
    }
}
