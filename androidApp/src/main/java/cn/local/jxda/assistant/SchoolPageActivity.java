package cn.local.jxda.assistant;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.*;
import android.widget.*;

/** User-operated school details, reusing the same WebView cookie jar as login. */
public final class SchoolPageActivity extends Activity {
    WebView web;
    boolean pageFailed;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        String id=getIntent().getStringExtra("activity_id");
        if(id==null||!id.matches("\\d{1,9}")){finish();return;}
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(12,insets.getSystemWindowInsetTop(),12,insets.getSystemWindowInsetBottom());return insets;});
        Button back=new Button(this);back.setText("返回报名结果");back.setOnClickListener(v->finish());box.addView(back);
        TextView status=new TextView(this);status.setText("正在打开学校活动详情…");box.addView(status);
        web=new WebView(this);
        web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.getSettings().setJavaScriptEnabled(true);web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                if(!request.isForMainFrame())return false;
                android.net.Uri uri=request.getUrl();
                if("https".equals(uri.getScheme())&&"newca.zjxu.edu.cn".equals(uri.getHost())) {
                    RecoveryWorker.refreshSession(SchoolPageActivity.this);
                    Toast.makeText(SchoolPageActivity.this,RecoveryWorker.enabled(SchoolPageActivity.this)?"学校要求重新验证，助手正在尝试自动续登；成功后可再次打开详情":"请返回助手完成登录后再查看详情",Toast.LENGTH_LONG).show();finish();return true;
                }
                boolean allowed=uri.getUserInfo()==null&&(uri.getPort()==-1||uri.getPort()==443)&&"https".equals(uri.getScheme())&&"twdekt.zjxu.edu.cn".equals(uri.getHost());
                if(!allowed)status.setText("该链接在学校网页之外，请在学校页面核对后自行打开");
                return !allowed;
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon){
                android.net.Uri uri=android.net.Uri.parse(url);
                pageFailed=!"https".equals(uri.getScheme())||!"twdekt.zjxu.edu.cn".equals(uri.getHost())
                    ||uri.getUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443);
                if(pageFailed){view.stopLoading();status.setText("已停止打开校外页面");}
            }
            @Override public void onPageFinished(WebView view,String url){if(!pageFailed)status.setText("学校活动详情 · 报名、取消与后续手续由你在页面上操作");}
            @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error){if(request.isForMainFrame()){pageFailed=true;status.setText("学校详情暂时打不开，请检查网络后重新打开");}}
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest request,WebResourceResponse response){if(request.isForMainFrame()){pageFailed=true;status.setText("学校详情返回异常，请稍后重新打开");}}
            @Override public void onReceivedSslError(WebView view,SslErrorHandler handler,android.net.http.SslError error){handler.cancel();pageFailed=true;status.setText("学校安全连接未通过校验，请检查网络和手机时间");}
        });
        box.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(box);web.loadUrl(MobileApi.activityUrl(id));
    }
    @Override protected void onDestroy(){if(web!=null){web.stopLoading();web.destroy();web=null;}super.onDestroy();}
}
