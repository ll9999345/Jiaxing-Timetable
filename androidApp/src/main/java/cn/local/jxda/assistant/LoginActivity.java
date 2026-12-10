package cn.local.jxda.assistant;

import android.app.Activity;
import android.os.*;
import android.webkit.*;
import android.widget.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Manual login stays on the school's HTTPS pages; only a verified session is saved. */
public final class LoginActivity extends Activity {
    static volatile boolean manualLoginActive;
    static volatile long manualLoginGeneration;
    final Handler handler = new Handler(Looper.getMainLooper());
    final AtomicBoolean verifying = new AtomicBoolean();
    WebView web;
    TextView status;
    ProgressBar progress;
    boolean pageFailed, completed;
    boolean manualRequested, ownsManualGate;
    int entryAttempt;
    interface SessionProbe { boolean valid(android.content.Context context) throws Exception; }
    static SessionProbe sessionProbe = MobileApi::loggedIn;
    long generation;
    boolean currentLogin(){return !isFinishing()&&!isDestroyed()&&generation==manualLoginGeneration;}
    final Runnable slowLoad = () -> {
        if (!completed && !pageFailed && web != null && web.getProgress() < 100)
            status.setText("学校页面仍在加载，请检查手机网络；可点击重新加载");
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        generation=manualLoginGeneration;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 12);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(20, 20 + insets.getSystemWindowInsetTop(), 20, 12 + insets.getSystemWindowInsetBottom());
            return insets;
        });
        status = new TextView(this);
        status.setTextSize(16);
        status.setText("正在核对已有登录，无需重复输入…");
        root.addView(status);
        LinearLayout actions = new LinearLayout(this);
        Button retry = new Button(this); retry.setText("重新检查登录");
        retry.setOnClickListener(v -> checkExistingSession());
        actions.addView(retry, new LinearLayout.LayoutParams(0, -2, 1));
        Button back = new Button(this); back.setText("返回助手");
        back.setOnClickListener(v -> finish()); actions.addView(back);
        root.addView(actions);
        Button manual = new Button(this); manual.setText("改为手动登录（自动恢复失败时）");
        manual.setOnClickListener(v -> openManualPage()); root.addView(manual);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(progress, new LinearLayout.LayoutParams(-1, 8));
        CookieManager.getInstance().setAcceptCookie(true);
        web = new WebView(this);
        web.setVisibility(android.view.View.GONE);
        WebSettings settings = web.getSettings();
        // The school CAS login requires JavaScript. Do not expose a native bridge.
        settings.setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int value) { progress.setProgress(value); }
        });
        web.setWebViewClient(new WebViewClient() {
            private boolean schoolUrl(String value) {
                if(value==null)return false;
                android.net.Uri u=android.net.Uri.parse(value);
                return "https".equals(u.getScheme()) && u.getUserInfo()==null && (u.getPort()==-1||u.getPort()==443)
                        && ("newca.zjxu.edu.cn".equals(u.getHost()) || "twdekt.zjxu.edu.cn".equals(u.getHost()));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                if (schoolUrl(request.getUrl().toString()))return false;
                failPage("页面跳转未完成，请重新加载学校登录页"); return true;
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                if(!manualRequested)return;
                if(!schoolUrl(url)){view.stopLoading();failPage("学校登录跳转地址未通过检查");return;}
                pageFailed = false;
                String host = android.net.Uri.parse(url).getHost();
                status.setText(getString(com.xingheyuzhuan.shiguangschedule.R.string.campus_page_loading,host == null ? "" : host));
                handler.removeCallbacks(slowLoad); handler.postDelayed(slowLoad, 20_000);
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) failPage("学校页面加载失败（" + error.getErrorCode() + "），请检查网络后重试");
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame()) failPage("学校服务器返回 " + response.getStatusCode() + "，请稍后重试");
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler ssl, android.net.http.SslError error) {
                ssl.cancel(); failPage("学校页面的安全连接未通过校验，请检查网络和手机时间后重试");
            }
            @Override public void onPageFinished(WebView view, String url) {
                handler.removeCallbacks(slowLoad);
                if (!manualRequested || pageFailed || completed || isFinishing() || !schoolUrl(url) || !url.equals(view.getUrl())) return;
                android.net.Uri address = android.net.Uri.parse(url);
                if ("newca.zjxu.edu.cn".equals(address.getHost())) {
                    status.setText("请在下方学校页面完成登录；账号和密码请直接填写在学校页面"); return;
                }
                String cookie = MobileApi.webCookie();
                if (cookie == null || !"https".equals(address.getScheme()) || !"twdekt.zjxu.edu.cn".equals(address.getHost())) return;
                if (!verifying.compareAndSet(false, true)) return;
                status.setText("正在向二课平台核对登录状态…");
                new Thread(() -> {
                    try {
                        if (!MobileApi.validCookie(cookie)) {
                            runOnUiThread(() -> {if(currentLogin())status.setText("平台尚未确认登录，请点击重新加载登录页");}); return;
                        }
                        android.content.SharedPreferences p = getSharedPreferences(ErkeReader.PREF, MODE_PRIVATE);
                        if(!currentLogin())return;
                        MobileApi.saveCookie(p, cookie);
                        CookieManager.getInstance().flush();
                        p.edit().putBoolean("session_valid", true).putLong("session_verified_at", System.currentTimeMillis())
                                .putInt("autologin_tries", 0).putString("recovery_status", "手动登录已校验通过").apply();
                        GrabService.sessionUpdated();
                        runOnUiThread(() -> {
                            if(!currentLogin())return;
                            completed = true; status.setText("二课平台已确认登录，正在返回助手…");
                            handler.postDelayed(LoginActivity.this::finish, 900);
                        });
                    } catch (Exception error) {
                        runOnUiThread(() -> {if(currentLogin())status.setText("登录结果暂时无法核对，请检查网络后重试");});
                    } finally { verifying.set(false); }
                }, "verify-login").start();
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if(getIntent().getBooleanExtra("force_manual",false))openManualPage();
        else checkExistingSession();
    }
    void checkExistingSession() {
        if(completed || !currentLogin())return;
        releaseManualGate();
        final int request=++entryAttempt;
        manualRequested=false;web.stopLoading();web.setVisibility(android.view.View.GONE);
        status.setText("正在核对已有登录，无需重复输入…");
        new Thread(()->{
            boolean valid=false;Exception failure=null;
            try { valid=sessionProbe.valid(this); }
            catch(Exception error){ if(!MobileApi.isSessionError(error.getMessage()))failure=error; }
            final boolean confirmed=valid;final Exception problem=failure;
            runOnUiThread(()->{
                if(!currentLogin() || completed || manualRequested || request!=entryAttempt)return;
                android.content.SharedPreferences p=RecoveryWorker.prefs(this);
                if(confirmed) {
                    p.edit().putBoolean("session_valid",true).putLong("session_verified_at",System.currentTimeMillis())
                        .putString("recovery_status","当前二课登录有效，无需重复输入").apply();
                    completed=true;status.setText("二课登录仍然有效，正在返回助手…");
                    handler.postDelayed(this::finish,900);return;
                }
                // A network failure is not proof that the saved session has expired.
                if(problem!=null){status.setText("暂时无法核对学校登录，请检查网络后重试；没有清除已有会话");return;}
                p.edit().putBoolean("session_valid",false).apply();
                if(RecoveryWorker.enabled(this)&&!p.getString("cas_user","").isEmpty()&&!SecretStore.load(this).isEmpty()) {
                    completed=true;status.setText("会话已失效，正在使用本机资料自动恢复…");
                    android.content.Context app=getApplicationContext();finish();
                    RecoveryWorker.recover(app);
                    new Handler(Looper.getMainLooper()).postDelayed(()->RecoveryWorker.refreshSession(app),300);
                } else openManualPage();
            });
        },"verify-existing-session").start();
    }
    void openManualPage() {
        if(completed || !currentLogin())return;
        ++entryAttempt;manualRequested=true;
        manualLoginActive=true;ownsManualGate=true;generation=++manualLoginGeneration;
        web.setVisibility(android.view.View.VISIBLE);web.loadUrl(CasAutoLogin.CAS);
    }
    void releaseManualGate() {
        if(ownsManualGate&&generation==manualLoginGeneration){manualLoginActive=false;generation=++manualLoginGeneration;}
        ownsManualGate=false;
    }
    void failPage(String message) { if(!manualRequested||completed)return;pageFailed = true; handler.removeCallbacks(slowLoad); status.setText(message); }
    @Override protected void onDestroy() {
        releaseManualGate();
        handler.removeCallbacksAndMessages(null);
        if (web != null) { web.stopLoading(); web.destroy(); web = null; }
        super.onDestroy();
    }
}
