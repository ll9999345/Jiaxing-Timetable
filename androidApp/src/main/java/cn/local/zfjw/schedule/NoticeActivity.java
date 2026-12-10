package cn.local.zfjw.schedule;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.JSONObject;
import java.util.concurrent.*;

/** School article browser. No JavaScript bridge and no credential injection into article pages. */
public final class NoticeActivity extends Activity {
    WebView web;TextView status;String target,title;volatile boolean closed,manual;boolean attempted;int generation;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    TextView action(String label,Runnable click){TextView v=new TextView(this);v.setText(label);v.setTextSize(15);v.setTextColor(0xffdadbe5);int d=Math.round(getResources().getDisplayMetrics().density*16);v.setPadding(d,d,d,d);v.setGravity(Gravity.CENTER);v.setOnClickListener(w->click.run());return v;}
    void manualOpen(){manual=true;generation++;status.setText("已切换为手动操作");web.loadUrl(target);}
    @Override public void onCreate(Bundle state){super.onCreate(state);setTheme(android.R.style.Theme_Material_NoActionBar);
        try{target=NoticeLogin.normalize(getIntent().getStringExtra("url"));title=getIntent().getStringExtra("title");if(title==null||title.length()>500)throw new Exception();}
        catch(Exception e){Toast.makeText(this,"暂不支持这条通知的地址",Toast.LENGTH_LONG).show();finish();return;}
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff111318);root.setOnApplyWindowInsetsListener((v,in)->{v.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());return in;});
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);TextView back=action("‹ 返回",this::finish);bar.addView(back);
        TextView heading=new TextView(this);heading.setText("学校通知");heading.setTextColor(Color.WHITE);heading.setTextSize(17);bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        TextView account=action("账号",()->{manual=true;generation++;SchoolDialogs.account(this,()->{manual=false;attempted=false;authenticate();});});if(!CampusProfile.XMUT)bar.addView(account);TextView more=action("⋯",()->{});more.setOnClickListener(v->{PopupMenu menu=new PopupMenu(this,more);menu.getMenu().add("手动登录").setOnMenuItemClickListener(item->{manualOpen();return true;});menu.getMenu().add("重新加载").setOnMenuItemClickListener(item->{manual=false;attempted=false;authenticate();return true;});menu.show();});bar.addView(more);root.addView(bar);
        status=new TextView(this);status.setTextSize(13);status.setTextColor(0xffbfc5d0);int pad=Math.round(12*getResources().getDisplayMetrics().density);status.setPadding(pad,pad/3,pad,pad);root.addView(status);
        web=new WebView(this);root.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);root.requestApplyInsets();
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){String url=request.getUrl().toString();
                if(NoticeLogin.trusted(url)){
                    try{
                        String safe=NoticeLogin.transport(url);
                        if(safe.equals(url))return false;
                        if(request.isForMainFrame()&&"GET".equals(request.getMethod()))view.loadUrl(safe);
                    }catch(java.io.IOException invalid){status.setText("通知地址未通过检查");}
                    return true;
                }
                if(request.hasGesture()&&("http".equals(request.getUrl().getScheme())||"https".equals(request.getUrl().getScheme())))new AlertDialog.Builder(NoticeActivity.this).setMessage("此链接位于学校通知站点之外，使用浏览器打开？").setPositiveButton("打开",(d,w)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception ignored){}}).setNegativeButton("取消",null).show();
                return true;
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon){
                if(!NoticeLogin.trusted(url)||!url.startsWith("https://")){view.stopLoading();status.setText("已停止打开未核实的通知页面");}
            }
            @Override public void onPageFinished(WebView view,String url){
                if(closed)return;
                if(NoticeLogin.isCas(url)){if(!manual&&!attempted)authenticate();else status.setText("学校需要认证 · 可在此手动登录或更新保存的账号");}
                else if(NoticeLogin.trusted(url)){
                    if(PhoneNotices.category(title)&&url.equals(target)){
                        web.evaluateJavascript("document.documentElement.outerHTML.slice(0,32000)",raw->{
                            if(closed||!url.equals(web.getUrl()))return;
                            try{
                                String label=LegacyNoticeTitles.title(new org.json.JSONArray("["+raw+"]").getString(0));
                                if(label.isEmpty())return;
                                title=label;
                                SharedPreferences prefs=getSharedPreferences("zfjw",0);
                                JSONObject cache=new JSONObject(prefs.getString("cache_notices","{}"));
                                org.json.JSONArray rows=cache.getJSONArray("items");
                                for(int i=0;i<rows.length();i++){
                                    JSONObject row=rows.getJSONObject(i);
                                    if(target.equals(row.optString("url"))&&PhoneNotices.category(row.optString("title"))){
                                        row.put("title",label);row.remove("title_retry_at");
                                    }
                                    row.remove("archive_retry_at");
                                }
                                prefs.edit().putString("cache_notices",cache.toString()).apply();
                                status.setText("学校原文已打开");
                            }catch(Exception ignored){}
                        });
                    }
                    web.evaluateJavascript("document.body?document.body.innerText.slice(0,150000):''",value->{
                        if(closed||!url.equals(web.getUrl()))return;
                        try{String body=new org.json.JSONArray("["+value+"]").getString(0).replaceAll("\\s+","");String expected=title.replaceFirst("\\s+new$","").replaceAll("\\s+","");
                            if(!expected.isEmpty()&&!PhoneNotices.category(expected)&&body.contains(expected)){status.setText("学校原文已打开");CookieManager.getInstance().flush();getSharedPreferences("zfjw",0).edit().putLong("notice_article_rendered_at",System.currentTimeMillis()).putString("notice_article_host",Uri.parse(url).getHost()).apply();}
                        }catch(Exception ignored){}
                    });
                }
            }
            @Override public void onReceivedSslError(WebView v,SslErrorHandler handler,SslError e){handler.cancel();status.setText("学校证书校验失败，暂时无法打开");}
            @Override public void onReceivedError(WebView v,WebResourceRequest request,WebResourceError error){if(request.isForMainFrame())status.setText("暂时无法加载学校页面，请检查网络后重试");}
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest request,WebResourceResponse error){if(request.isForMainFrame())status.setText(error.getStatusCode()==404?"学校原文已移动或撤下，请返回查看其他通知":"学校页面暂时无法读取（"+error.getStatusCode()+"）");}
        });
        if(state!=null&&web.restoreState(state)!=null){manual=state.getBoolean("manual");attempted=state.getBoolean("attempted");}
        else authenticate();
    }
    void authenticate(){if(closed||manual)return;if(CampusProfile.XMUT||ContinuingNotices.article(target)){status.setText("正在打开学校原文…");web.loadUrl(target);return;}attempted=true;final int ticket=++generation;
        status.setText("正在打开学校通知…");worker.execute(()->{
            String result=NoticeLogin.authenticate(this,target,title,new NoticeLogin.Progress(){public boolean cancelled(){return closed||manual||ticket!=generation;}public void update(String text){runOnUiThread(()->{if(!cancelled())status.setText(text);});}});
            runOnUiThread(()->{if(closed||manual||ticket!=generation)return;
                String message;
                switch(result){case "unexpected_page":message="正在加载学校页面，尚未核对标题";break;case "ok":message="正在打开学校原文…";break;case "account_missing":message="尚未保存学校账号，点右上角“账号”设置";break;case "credentials_rejected":message="学校未接受账号或密码，请更新保存的账号";break;case "cooldown":case "captcha_failed":message="自动认证暂未通过，已暂停重试；可手动登录";break;case "rate_limited":message="学校限制了请求频率，稍后再试";break;default:message="自动登录暂未完成，可在学校页面手动登录";}
                status.setText(message);getSharedPreferences("zfjw",0).edit().putString("notice_last_result",result).apply();web.loadUrl(target);
            });
        });
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);web.saveState(out);out.putBoolean("manual",manual);out.putBoolean("attempted",attempted);}
    @Override public void onDestroy(){closed=true;generation++;worker.shutdownNow();if(web!=null){web.stopLoading();web.destroy();}super.onDestroy();}
}
