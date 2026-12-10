package cn.local.jxda.assistant;

import android.app.Instrumentation;
import android.content.res.Configuration;
import android.view.View;
import android.widget.RemoteViews;
import com.xingheyuzhuan.shiguangschedule.R;
import com.xingheyuzhuan.shiguangschedule.widget.CampusWidgetProviderKt;
import android.content.*;
import android.os.Bundle;
import android.app.Activity;
import androidx.work.*;
import org.json.*;
import java.util.*;

/** Runs only in the isolated .qa APK, with INTERNET removed from its manifest. */
public final class VerificationRunner extends Instrumentation {
    int checks;
    void check(boolean value, String reason) { checks++; if (!value) throw new AssertionError(reason); }
    static class FakePortal implements GrabService.Portal {
        JSONObject ext;
        int submits;
        boolean fail, reflect = true, login = true;
        int code;
        FakePortal() throws Exception {
            ext = new JSONObject("{\"inTime\":true,\"sfbm\":\"0\",\"hd\":{\"mc\":\"测试活动\",\"xs\":1,\"kcyxy\":\"不限\",\"kcynj\":\"不限\",\"zmrs\":10,\"hdbmrs\":0}}");
        }
        public boolean loggedIn() { return login; }
        public JSONObject search(String bucket, int page, int size) throws Exception { return new JSONObject("{\"data\":[{\"id\":1}],\"totalPages\":1}"); }
        public JSONObject detail(String id) throws Exception {
            JSONObject detail=new JSONObject(ext.toString());detail.getJSONObject("hd").put("id",id);
            return new JSONObject().put("extend",detail);
        }
        public JSONObject enroll(String id) throws Exception {
            submits++;
            if (fail) throw new java.io.IOException("network_unavailable");
            if (code == 0 && reflect) ext.put("sfbm", 1);
            return new JSONObject().put("code", code).put("msg", "test");
        }
    }
    static class Harness extends GrabService {
        int alerts;
        Harness(Context c, FakePortal p) {
            attachBaseContext(c); prefs = RecoveryWorker.prefs(c); ledger = new GrabLedger(prefs); api = p;
        }
        @Override void alert(String title, String body) { alerts++; }
        @Override void sleepWhileActive(long ms) { }
        void waitForSession(long ms) { super.sleepWhileActive(ms); }
    }
    private void widgetChecks(Context c) {
        for(int mode:new int[]{Configuration.UI_MODE_NIGHT_NO,Configuration.UI_MODE_NIGHT_YES}){
            for(float scale:new float[]{1f,1.5f,2f}){
                Configuration cfg=new Configuration(c.getResources().getConfiguration());
                cfg.uiMode=(cfg.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|mode;
                cfg.fontScale=scale;
                Context host=c.createConfigurationContext(cfg);
                for(int layout:new int[]{R.layout.widget_today_compact_native,R.layout.widget_double_days_native,
                        R.layout.widget_tiny_native,R.layout.widget_list_vertical_native,R.layout.widget_item_course_common,
                        R.layout.widget_item_course_list_node,R.layout.widget_tiny_circle,R.layout.widget_loading_placeholder,
                        R.layout.widget_divider_horizontal}){
                    RemoteViews rv=new RemoteViews(c.getPackageName(),layout);
                    int tint=layout==R.layout.widget_tiny_circle?R.id.bubble_bg_image:
                            (layout==R.layout.widget_item_course_common||layout==R.layout.widget_item_course_list_node?R.id.course_indicator:0);
                    if(tint!=0)CampusWidgetProviderKt.courseTint(rv,host,tint,0xff123456,0xffabcdef);
                    if(layout==R.layout.widget_list_vertical_native){
                        rv.setTextViewText(R.id.tv_header_title,"第 18 周 星期四");
                        rv.setTextViewText(R.id.tv_header_count_summary,"今日还有 10 节课");
                    }
                    View view=rv.apply(host,new android.widget.FrameLayout(host));
                    int width=Math.round(196*host.getResources().getDisplayMetrics().density);
                    int height=Math.round(210*host.getResources().getDisplayMetrics().density);
                    view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
                    view.layout(0,0,width,height);
                    check(view.getMeasuredWidth()>0,"widget must inflate and measure");
                    if(tint!=0)check(((android.widget.ImageView)view.findViewById(tint)).getColorFilter()!=null,"widget tint");
                    if(layout==R.layout.widget_list_vertical_native){
                        View left=view.findViewById(R.id.tv_header_title),right=view.findViewById(R.id.tv_header_count_summary);
                        check(left.getWidth()>0&&right.getWidth()>0&&left.getRight()<=right.getLeft(),"header overlap");
                    }
                }
            }
        }
        Configuration en=new Configuration(c.getResources().getConfiguration());
        en.setLocale(Locale.ENGLISH);
        android.content.res.Resources res=c.createConfigurationContext(en).getResources();
        check(res.getQuantityString(R.plurals.widget_remaining_courses_format_today,1,1).contains("1 course "),"singular");
        check(res.getQuantityString(R.plurals.widget_remaining_courses_format_today,2,2).contains("2 courses "),"plural");
    }
    @Override public void onCreate(Bundle b) { super.onCreate(b); start(); }
    @Override public void onStart() {
        Bundle out = new Bundle();
        try {
            Context c = getTargetContext();
            check(c.getPackageName().endsWith(".qa"), "must run isolated QA package");
            check(c.checkSelfPermission("android.permission.INTERNET") != android.content.pm.PackageManager.PERMISSION_GRANTED, "QA must not have Internet");
            check(cn.local.zfjw.schedule.ConnectionChecks.run(c),"connection change must require a new key");
            runOnMainSync(()->widgetChecks(c));
            check(!android.security.NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("newca.zjxu.edu.cn"),"CAS requires TLS");
            check(!android.security.NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("jwzx.zjxu.edu.cn"),"academic requires TLS");
            check(!android.security.NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("twdekt.zjxu.edu.cn"),"activities require TLS");
            check(cn.local.zfjw.schedule.CourseProtocolKt.overlap("星期三第11-13节{2-9周}", "星期三第12节{9-12周}"), "Android week range overlap");
            check(!cn.local.zfjw.schedule.CourseProtocolKt.overlap("星期三第1节{1-8周(单)}", "星期三第1节{2-8周(双)}"), "Android odd/even weeks");
            com.xingheyuzhuan.shiguangschedule.CampusWallet wallet = com.xingheyuzhuan.shiguangschedule.CampusWallet.INSTANCE;
            com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction pay=com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction.CODE;
            Intent code=wallet.shortcutIntent(c,pay);
            Intent topup=wallet.shortcutIntent(c,com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction.RECHARGE);
            check(c.getPackageName().equals(code.getComponent().getPackageName()),"private shortcut");
            check(!code.getAction().equals(topup.getAction()),"distinct actions");
            check(code.getExtras()==null && topup.getExtras()==null && topup.getData()==null,"no shortcut secrets");
            check(!com.xingheyuzhuan.shiguangschedule.RechargeEntryService.Companion.arm(pay),"inactive service");
            org.json.JSONObject routes=new org.json.JSONObject("{mini:{id:'example',ext_info:'test',digest:'d',token:'t',type:'1',ext_info_1:'0'},biz:{'LauncherUI.From.Biz.Shortcut':'true','app_shortcut_custom_id':'test','LauncherUI.Shortcut.Username':'example'}}");
            java.util.List<Intent> targets=com.xingheyuzhuan.shiguangschedule.WechatRoutes.INSTANCE.parse(routes);
            check("com.tencent.mm.action.WX_SHORTCUT".equals(targets.get(0).getAction()),"mini shortcut");
            check("com.tencent.mm.action.BIZSHORTCUT".equals(targets.get(1).getAction()),"school account");
            for(Intent t:targets)check("com.tencent.mm".equals(t.getPackage()) && t.getData()==null,"only WeChat");
            com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction shower=com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction.WATER;
            Intent water=wallet.shortcutIntent(c,shower);
            check(!water.getAction().equals(code.getAction()) && !water.getAction().equals(topup.getAction()) && water.getExtras()==null,"independent water shortcut");
            check(!com.xingheyuzhuan.shiguangschedule.RechargeEntryService.Companion.arm(shower),"water never arms menu assistance");
            com.xingheyuzhuan.shiguangschedule.WechatRoutes wx=com.xingheyuzhuan.shiguangschedule.WechatRoutes.INSTANCE;
            org.json.JSONObject waterData=new org.json.JSONObject().put("water",new org.json.JSONObject(routes.getJSONObject("mini").toString()));
            Intent showerTarget=wx.parseWater(waterData);
            check("com.tencent.mm".equals(showerTarget.getPackage()) && "com.tencent.mm.action.WX_SHORTCUT".equals(showerTarget.getAction()) && showerTarget.getData()==null,"water opens only WeChat");
            boolean wrongRoute=false;
            try{wx.parseWater(routes);}catch(IllegalArgumentException expected){wrongRoute=true;}
            check(wrongRoute,"water rejects card payload");
            waterData.getJSONObject("water").put("amount",30);
            boolean extraField=false;
            try{wx.parseWater(waterData);}catch(IllegalArgumentException expected){extraField=true;}
            check(extraField,"water rejects extra fields");
            routes.getJSONObject("biz").put("amount",30);
            boolean refused=false;
            try{com.xingheyuzhuan.shiguangschedule.WechatRoutes.INSTANCE.parse(routes);}catch(IllegalArgumentException expected){refused=true;}
            check(refused,"unexpected fields rejected");
            java.util.concurrent.atomic.AtomicReference<String> rootCookie=new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicReference<String> apiCookie=new java.util.concurrent.atomic.AtomicReference<>();
            runOnMainSync(()->{
                android.webkit.CookieManager jar=android.webkit.CookieManager.getInstance();
                jar.setAcceptCookie(true);
                jar.setCookie(MobileApi.SESSION_URL,"jxda_qa_path=path-test; Path=/dekt; Secure; HttpOnly");
                rootCookie.set(jar.getCookie(MobileApi.BASE));apiCookie.set(MobileApi.webCookie());
                jar.setCookie(MobileApi.SESSION_URL,"jxda_qa_path=; Path=/dekt; Max-Age=0; Secure; HttpOnly");
            });
            check(rootCookie.get()==null || !rootCookie.get().contains("jxda_qa_path="),"cookie-path fixture incorrectly reaches the root domain");
            check(apiCookie.get()!=null && apiCookie.get().contains("jxda_qa_path=path-test"),"login omitted the school's path-scoped session");
            SharedPreferences prefs = RecoveryWorker.prefs(c);
            prefs.edit().clear().putBoolean("auto_revive",true).putStringSet("watch_ids",new HashSet<>(Arrays.asList("2746"))).commit();
            check(!RecoveryWorker.enabled(c),"upgrade unexpectedly enabled old automatic execution");
            RecoveryWorker.migrate(c);
            check(!RecoveryWorker.enabled(c) && prefs.getStringSet("watch_ids",Collections.emptySet()).contains("2746"),"migration lost watch list or auto-started");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive", true).commit();
            FakePortal p = new FakePortal(); Harness h = new Harness(c,p);
            h.inspect("1"); h.inspect("1");
            check(p.submits == 1, "duplicate entry submitted twice");
            check(h.ledger.ids("booked_ids").contains("1"), "confirmed booking not durable");
            check(new GrabLedger(prefs).ids("booked_ids").contains("1"), "restart lost booked id");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            p=new FakePortal();p.fail=true;h=new Harness(c,p);h.inspect("1");
            check("uncertain".equals(h.ledger.state("1")), "network error needs uncertain state");
            p.fail=false;new Harness(c,p).inspect("1");check(p.submits==1,"uncertain replayed after restart");
            p.ext.put("sfbm", true);h.inspect("1");check(h.ledger.ids("booked_ids").contains("1"),"readback did not reconcile");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            p=new FakePortal();p.reflect=false;h=new Harness(c,p);h.inspect("1");h.inspect("1");
            check(p.submits==1 && "uncertain".equals(h.ledger.state("1")), "code zero without readback must stay uncertain");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            p=new FakePortal();p.code=-1;h=new Harness(c,p);h.inspect("1");h.inspect("1");
            check(p.submits==1 && h.ledger.state("1").isEmpty(),"rejection backoff failed");
            prefs.edit().putLong("retry_at_1",0).commit();p.code=0;h.inspect("1");check(p.submits==2,"known rejection never retried");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            p=new FakePortal();p.ext.getJSONObject("hd").put("hdbmrs",10);h=new Harness(c,p);h.inspect("1");
            check(p.submits==0 && prefs.getLong("retry_at_1",0)>System.currentTimeMillis(),"full slot did not back off");
            prefs.edit().putLong("retry_at_1",0).commit();p.ext.getJSONObject("hd").put("hdbmrs",9);h.inspect("1");check(p.submits==1,"freed slot was never submitted");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            p=new FakePortal();p.ext.getJSONObject("hd").remove("hdbmrs");p.ext.put("bmrs",10);h=new Harness(c,p);h.inspect("1");
            check(p.submits==0,"real detail bmrs field ignored");
            prefs.edit().putLong("retry_at_1",0).commit();p.ext.remove("bmrs");h.inspect("1");check(p.submits==0,"unknown count treated as zero");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            prefs.edit().putBoolean("positive_credit_only",true).commit();
            p=new FakePortal();p.ext.getJSONObject("hd").put("xs",0);h=new Harness(c,p);h.inspect("1");check(p.submits==0,"zero credit bypass");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            p=new FakePortal();p.ext.remove("sfbm");h=new Harness(c,p);h.inspect("1");check(p.submits==0,"unknown registration flag submitted");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            p=new FakePortal();h=new Harness(c,p);h.ledger.booked("1",null);p.login=false;
            try{h.reconcile();throw new AssertionError("anonymous cancellation accepted");}catch(java.io.IOException expected){checks++;}
            check(h.ledger.ids("booked_ids").contains("1"),"anonymous check erased booking");
            prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            p=new FakePortal();h=new Harness(c,p);
            prefs.edit().putBoolean("watch_only",true).putStringSet("watch_ids",new HashSet<>(Arrays.asList("2"))).commit();
            h.inspect("1");check(p.submits==0,"watch-only scope leaked into another event");
            check(!h.ledger.claim("1"),"ledger ignored watch-only scope");
            prefs.edit().putStringSet("watch_ids",new HashSet<>(Arrays.asList("1"))).commit();
            p.ext.put("bmrs",10);h.inspect("1");
            check(p.submits==0 && prefs.getLong("retry_at_1",0)<=System.currentTimeMillis(),"focused full watch got slow per-item backoff");
            p.ext.put("bmrs",9);h.inspect("1");check(p.submits==1,"focused freed slot was not submitted");
            prefs.edit().putBoolean("watch_only",false).commit();
            Alerts.Publisher originalPublisher=Alerts.publisher;
            try{
                Alerts.publisher=(topic,title,body)->false;
                check(!Alerts.deliver(c,"qa-only","测试失败提醒","没有联网",74099),"failed push reported success");
                check(prefs.getLong("ntfy_failed_at",0)>0,"failed push was not recorded");
                Alerts.publisher=(topic,title,body)->true;
                check(Alerts.deliver(c,"qa-only","测试接受","没有联网",74100),"accepted push reported failure");
                check(prefs.getLong("ntfy_accepted_at",0)>0,"accepted push was not recorded");
            }finally{Alerts.publisher=originalPublisher;}
            GrabLedger concurrentLedger = h.ledger;
            java.util.concurrent.atomic.AtomicInteger claims = new java.util.concurrent.atomic.AtomicInteger();
            java.util.List<Thread> threads = new ArrayList<>();
            for(int i=0;i<20;i++){Thread t=new Thread(()->{if(concurrentLedger.claim("99"))claims.incrementAndGet();});threads.add(t);t.start();}
            for(Thread t:threads)t.join();
            check(claims.get()==1,"concurrent durable claim was not exclusive");
            check(!ReviveReceiver.opening(c,"1001",android.app.PendingIntent.FLAG_UPDATE_CURRENT).equals(ReviveReceiver.opening(c,"2001",android.app.PendingIntent.FLAG_UPDATE_CURRENT)),"opening intents collided");
            android.app.PendingIntent first=ReviveReceiver.opening(c,"1001",android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            android.app.PendingIntent second=ReviveReceiver.atOpening(c,"1001",android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            check(!first.equals(second),"preparation and opening must not overwrite each other");
            ReviveReceiver.cancelOpening(c,"1001");
            check(ReviveReceiver.opening(c,"1001",android.app.PendingIntent.FLAG_NO_CREATE)==null &&
                  ReviveReceiver.atOpening(c,"1001",android.app.PendingIntent.FLAG_NO_CREATE)==null,"both alarms must be cancelled");
            RecoveryWorker.schedule(c);RecoveryWorker.schedule(c);
            java.util.List<WorkInfo> jobs=WorkManager.getInstance(c).getWorkInfosForUniqueWork(RecoveryWorker.PERIODIC).get();
            check(jobs.stream().filter(w->!w.getState().isFinished()).count()==1,"duplicate periodic workers");
            LoginActivity.manualLoginActive=true;
            try {
                RecoveryWorker.refreshSession(c);
                check(!RecoveryWorker.LOGIN.get() && prefs.getInt("autologin_tries",0)==0,"automatic login raced the manual form");
            } finally { LoginActivity.manualLoginActive=false; }
            p=new FakePortal();h=new Harness(c,p);
            java.util.concurrent.CountDownLatch waiting=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.atomic.AtomicBoolean woke=new java.util.concurrent.atomic.AtomicBoolean();
            Harness sleeping=h;
            h.worker=new Thread(()->{waiting.countDown();sleeping.waitForSession(30_000);woke.set(true);});
            h.nextScan=Long.MAX_VALUE;
            GrabService.current=h;
            try {
                h.worker.start();waiting.await();GrabService.sessionUpdated();h.worker.join(1000);
                check(woke.get() && !h.worker.isInterrupted() && h.sessionRefreshed && h.nextScan==0,"verified login either stayed in backoff or interrupted a network request");
                prefs.edit().putBoolean("auto_revive",false).commit();h.sessionRefreshed=false;
                GrabService.sessionUpdated();check(!h.sessionRefreshed,"login resumed a paused monitor");
            } finally {h.worker.interrupt();GrabService.current=null;prefs.edit().putBoolean("auto_revive",true).commit();}
            RecoveryWorker.SessionLogin originalLogin=RecoveryWorker.sessionLogin;
            RecoveryWorker.SessionWait originalWait=RecoveryWorker.sessionWait;
            RecoveryWorker.SessionAlert originalAlert=RecoveryWorker.sessionAlert;
            java.util.function.Consumer<Context> originalStarter=RecoveryWorker.serviceStarter;
            try {
                java.util.List<Runnable> queued=new ArrayList<>();
                java.util.List<Long> delays=new ArrayList<>();
                java.util.List<String> warnings=new ArrayList<>();
                java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
                java.util.concurrent.atomic.AtomicInteger starts=new java.util.concurrent.atomic.AtomicInteger();
                Runnable reset=()->{
                    prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
                    RecoveryWorker.LOGIN.set(false);queued.clear();delays.clear();warnings.clear();calls.set(0);starts.set(0);
                };
                RecoveryWorker.sessionWait=(delay,action)->{delays.add(delay);queued.add(action);};
                RecoveryWorker.sessionAlert=(context,message)->warnings.add(message);
                RecoveryWorker.serviceStarter=context->starts.incrementAndGet();
                reset.run();
                RecoveryWorker.sessionLogin=(context,user,password,done)->{
                    int call=calls.incrementAndGet();done.run(call==3,call==3?"sso_renewed":"captcha_format");
                };
                RecoveryWorker.refreshSession(c);
                check(calls.get()==1 && warnings.isEmpty() && RecoveryWorker.LOGIN.get() && delays.get(0)==5000,"first captcha failure asked for manual login or skipped delay");
                RecoveryWorker.refreshSession(c);
                check(calls.get()==1,"monitor started a competing login during retry delay");
                queued.remove(0).run();
                check(calls.get()==2 && warnings.isEmpty() && delays.get(1)==15000,"second failure asked for manual login or skipped backoff");
                queued.remove(0).run();
                check(calls.get()==3 && warnings.isEmpty() && !RecoveryWorker.LOGIN.get() && prefs.getInt("autologin_tries",-1)==0,"successful retry did not clear the budget or produced a manual prompt");
                check(starts.get()==1,"successful background login left the stopped monitor idle");
                reset.run();prefs.edit().putBoolean("fgs_timed_out",true).commit();
                RecoveryWorker.sessionLogin=(context,user,password,done)->done.run(true,"sso_renewed");
                RecoveryWorker.refreshSession(c);check(starts.get()==0&&prefs.getBoolean("fgs_timed_out",false),"successful login bypassed the foreground-service time limit");
                reset.run();GrabService.running=true;
                try{RecoveryWorker.refreshSession(c);check(starts.get()==0,"successful login duplicated an already running monitor");}finally{GrabService.running=false;}
                reset.run();RecoveryWorker.sessionLogin=(context,user,password,done)->{prefs.edit().putBoolean("auto_revive",false).commit();done.run(true,"sso_renewed");};
                RecoveryWorker.refreshSession(c);check(starts.get()==0,"late login success resumed a user-paused monitor");
                reset.run();
                RecoveryWorker.sessionLogin=(context,user,password,done)->{calls.incrementAndGet();done.run(false,"captcha_format");};
                RecoveryWorker.refreshSession(c);queued.remove(0).run();queued.remove(0).run();
                check(calls.get()==3 && warnings.size()==1 && warnings.get(0).contains("连续3次") && !RecoveryWorker.LOGIN.get(),"exhausted captcha retries were not reported exactly at the limit");
                RecoveryWorker.refreshSession(c);
                check(calls.get()==3,"30-minute attempt budget was bypassed");
                reset.run();RecoveryWorker.refreshSession(c);LoginActivity.manualLoginGeneration++;
                queued.remove(0).run();
                check(calls.get()==1 && !RecoveryWorker.LOGIN.get() && warnings.isEmpty(),"delayed retry replaced a newer manual login");
                reset.run();RecoveryWorker.refreshSession(c);RecoveryWorker.pause(c);queued.remove(0).run();
                check(calls.get()==1 && !RecoveryWorker.LOGIN.get() && warnings.isEmpty(),"pause failed to stop a scheduled login retry");
                reset.run();
                RecoveryWorker.sessionLogin=(context,user,password,done)->{calls.incrementAndGet();done.run(false,"rate_limited");};
                RecoveryWorker.refreshSession(c);
                check(calls.get()==1 && queued.isEmpty() && warnings.size()==1 && warnings.get(0).contains("限制登录频率"),"rate limiting was retried as a captcha failure");
                reset.run();
                RecoveryWorker.sessionLogin=(context,user,password,done)->{calls.incrementAndGet();done.run(false,"cas_form_changed");};
                RecoveryWorker.refreshSession(c);
                check(calls.get()==1 && queued.isEmpty() && warnings.size()==1,"unknown school form was retried");
                reset.run();
                RecoveryWorker.sessionLogin=(context,user,password,done)->{calls.incrementAndGet();done.run(false,"SocketTimeoutException");};
                RecoveryWorker.refreshSession(c);queued.remove(0).run();queued.remove(0).run();
                check(calls.get()==3 && warnings.size()==1 && warnings.get(0).contains("网络") && !warnings.get(0).contains("登录页"),"network failure was misreported as a need to enter credentials");
                reset.run();
                RecoveryWorker.sessionLogin=(context,user,password,done)->{calls.incrementAndGet();done.run(false,"captcha_rejected");};
                RecoveryWorker.verifySavedCredentials(c);
                check(calls.get()==1&&queued.isEmpty()&&!RecoveryWorker.LOGIN.get()&&!prefs.contains("single_login_check")&&!prefs.contains("verify_saved_login"),"explicit credential check retried or leaked force-login flag");
                RecoveryWorker.verifySavedCredentials(c);
                check(calls.get()==1,"explicit check ignored five-minute cooldown");
                RecoveryWorker.refreshSession(c);
                check(calls.get()==1,"background login bypassed failed explicit-check budget");
                reset.run();prefs.edit().putBoolean("auto_revive",false).commit();RecoveryWorker.verifySavedCredentials(c);
                check(calls.get()==0&&!RecoveryWorker.enabled(c),"credential check resumed paused automation");
                reset.run();RecoveryWorker.sessionLogin=(context,user,password,done)->{calls.incrementAndGet();done.run(false,"credentials_rejected");};
                RecoveryWorker.refreshSession(c);RecoveryWorker.refreshSession(c);
                check(calls.get()==1&&queued.isEmpty(),"credential rejection triggered repeated login attempts");
                reset.run();prefs.edit().putString("autologin_result","account_locked").commit();RecoveryWorker.verifySavedCredentials(c);
                check(calls.get()==0&&!RecoveryWorker.LOGIN.get(),"explicit check retried a locked account");
            } finally {
                RecoveryWorker.sessionLogin=originalLogin;RecoveryWorker.sessionWait=originalWait;RecoveryWorker.sessionAlert=originalAlert;RecoveryWorker.serviceStarter=originalStarter;
                RecoveryWorker.LOGIN.set(false);LoginActivity.manualLoginActive=false;
                prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            }
            checks+=RepairChecks.run(c);
            checks+=AutonomyChecks.run(c);
            ReviveReceiver.pulse(c,true);
            check(ReviveReceiver.health(c,android.app.PendingIntent.FLAG_NO_CREATE)!=null,"missing process-independent interruption alarm");
            p=new FakePortal();h=new Harness(c,p);
            RecoveryWorker.pause(c);h.inspect("2");check(p.submits==0,"pause allowed submit");
            check(ReviveReceiver.health(c,android.app.PendingIntent.FLAG_NO_CREATE)==null,"pause left interruption alarm armed");
            check(!new GrabLedger(prefs).claim("2"),"paused ledger claim accepted");
            WorkManager.getInstance(c).cancelUniqueWork(RecoveryWorker.PERIODIC).getResult().get();
            jobs=WorkManager.getInstance(c).getWorkInfosForUniqueWork(RecoveryWorker.PERIODIC).get();
            check(jobs.stream().allMatch(w->w.getState().isFinished()),"pause left active health job");
            check(!RecoveryWorker.enabled(c),"pause not persisted");
            // Opening the actual Activity must preserve a user's pause.
            Intent launch=ErkeHost.open(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            prefs.edit().putStringSet("watch_ids",new HashSet<>(Arrays.asList("2746","2753"))).commit();launch.putExtra("watch","999");
            Activity activity=startActivitySync(launch);
            check(!RecoveryWorker.enabled(c)&&!GrabService.running,"opening app reversed pause");
            check(prefs.getStringSet("watch_ids",Collections.emptySet()).equals(new HashSet<>(Arrays.asList("2746","2753"))),"external launcher intent silently changed watch scope");
            runOnMainSync(activity::finish);
            checks+=LoginEntryChecks.run(this);
            prefs.edit().clear().commit();
            out.putString("stream", "PASS: " + checks + " Android integration assertions; no Internet permission or real enrollment.\n");
            finish(Activity.RESULT_OK,out);
        } catch(Throwable error) {
            out.putString("stream", "FAIL after " + checks + " assertions: " + android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
