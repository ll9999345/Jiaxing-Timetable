package cn.local.jxda.assistant;

import android.app.*;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.accessibility.AccessibilityManager;
import android.widget.*;
import org.json.*;
import java.time.*;
import java.util.*;

/** Shared Android actions behind the Compose 二课 tab. There is one task and one launcher. */
public abstract class ErkeHost extends androidx.appcompat.app.AppCompatActivity {
    SharedPreferences prefs;
    final kotlinx.coroutines.flow.MutableStateFlow<Long> refresh =
        kotlinx.coroutines.flow.StateFlowKt.MutableStateFlow(0L);
    final kotlinx.coroutines.flow.MutableStateFlow<String> target =
        kotlinx.coroutines.flow.StateFlowKt.MutableStateFlow("");
    void render(){ refresh.setValue(System.nanoTime()); }
    static Intent open(Context c){
        return new Intent(c,com.xingheyuzhuan.shiguangschedule.MainActivity.class).setAction("campus.SHOW_ERKE");
    }
    protected final void routeErke(Intent intent){
        if(!"campus.SHOW_ERKE".equals(intent.getAction()))return;
        String id=intent.getStringExtra("result_id"),watch=intent.getStringExtra("watch_id");
        target.setValue(id!=null&&id.matches("[0-9]{1,9}")?"result/"+id:
            watch!=null&&watch.matches("[0-9]{1,9}")?"watch/"+watch:"home");
        com.xingheyuzhuan.shiguangschedule.ErkeTab.INSTANCE.getRequests().setValue(System.nanoTime());
        intent.setAction(null);intent.removeExtra("result_id");intent.removeExtra("watch_id");
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        prefs=RecoveryWorker.prefs(this);
        RecoveryWorker.migrate(this);
        MonitorHealth.retireLegacyNotice(this);
        ReviveReceiver.scheduleKeepAlive(this);
        routeErke(getIntent());
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);routeErke(intent);
    }
    @Override protected void onResume(){
        super.onResume();
        if(RecoveryWorker.enabled(this)) RecoveryWorker.start(this,true);
        render();
    }
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    void setEnabledByUser(boolean run){
        if(!run){if(!RecoveryWorker.pause(this))toast("本次已暂停，但未能保存。请检查手机存储后再次暂停");ErkeReader.stage="已暂停";render();return;}
        if(RecoveryWorker.legacyActive(this)){toast("请先停用旧版嘉大二课助手，避免重复报名");return;}
        if(prefs.getString("college","").trim().isEmpty() || prefs.getInt("grade",0)<2000 || prefs.getInt("grade",0)>2100){
            toast("请先填写自己的学院和入学年份，保存后再开启监视");profile();return;
        }
        if(MobileApi.cookie(prefs).isEmpty() && SecretStore.load(this).isEmpty()){
            toast("请先登录二课或保存续登资料");return;
        }
        if(!prefs.edit().putBoolean("auto_revive",true).commit()){prefs.edit().putBoolean("auto_revive",false).apply();toast("未能保存监视开关，请检查手机存储");return;}
        RecoveryWorker.schedule(this);RecoveryWorker.start(this,true);render();
    }
    void notifySettings(){
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
    }
    void wechat(){
        Intent i=getPackageManager().getLaunchIntentForPackage("com.tencent.mm");
        if(i!=null)startActivity(i);else toast("请手动打开微信");
    }
    void capture(){
        if(!ErkeReader.connected){toast("请先在无障碍设置里启用二课页面读取");return;}
        stopService(new Intent(this,OcrCaptureService.class));
        startActivityForResult(((MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE)).createScreenCaptureIntent(),75);
    }
    void watches(){
            EditText input=new EditText(this);
            input.setHint("活动ID，多个用逗号分隔，例如 1001,1002");
            java.util.Set<String> current=prefs.getStringSet("watch_ids",new java.util.HashSet<String>());
            input.setText(android.text.TextUtils.join(",", current));
            new AlertDialog.Builder(this).setTitle("监视名单").setView(input)
                .setMessage("这些活动即使不在列表里，也会按 ID 直查；截止后自动停止。重新添加已停止的 ID 会重新核对，但不会绕过报名截止或资格限制。")
                .setPositiveButton("保存",(d,w)->{
                    java.util.Set<String> next=new java.util.HashSet<>();
                    for(String part:input.getText().toString().split("[,，、\\s]+")){
                        String id=part.trim();
                        if(id.matches("\\d{1,9}"))next.add(id);
                    }
                    if(!new GrabLedger(prefs).setWatches(next)){toast("未能保存监视列表，请检查手机存储");return;}
                    int saved=new GrabLedger(prefs).ids("watch_ids").size();
                    Toast.makeText(this,"已保存 "+saved+" 个监视活动"+(saved<next.size()?"；已排除的活动继续跳过":""),Toast.LENGTH_SHORT).show();
                    render();
                }).setNegativeButton("取消",null).show();

    }
    void cancelAll(){
        new AlertDialog.Builder(this).setTitle("退掉全部 "+prefs.getStringSet("booked_ids",Collections.emptySet()).size()+" 项报名？")
            .setMessage("将先暂停自动报名，再逐条取消并回查。失败项保留，取消后不再自动报名。")
            .setPositiveButton("确认取消",(d,w)->{
                RecoveryWorker.pause(this);
                new Thread(()->{
                    GrabLedger ledger=new GrabLedger(prefs);StringBuilder log=new StringBuilder();
                    for(String id:ledger.ids("booked_ids")){
                        try{
                            String result = SingleCancellation.withdraw(ledger, SingleCancellation.school(this), id);
                            if (SingleCancellation.CONFIRMED.equals(result))
                                ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancel(EnrollmentResults.notificationId(id));
                            log.append(id).append("：").append(result).append('\n');
                        }catch(Exception e){log.append("需要核实 ").append(id).append('\n');}
                    }
                    runOnUiThread(()->{new AlertDialog.Builder(this).setTitle("取消结果").setMessage(log.toString()).setPositiveButton("好",null).show();render();});
                }).start();
            }).setNegativeButton("暂不",null).show();

    }
    boolean accessibilityEnabled(){
        if(ErkeReader.connected)return true;
        String configured=Settings.Secure.getString(getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if(configured!=null)for(String entry:configured.split(":")){
            ComponentName component=ComponentName.unflattenFromString(entry);
            if(new ComponentName(this,ErkeReader.class).equals(component))return true;
        }
        AccessibilityManager manager=(AccessibilityManager)getSystemService(ACCESSIBILITY_SERVICE);
        if(manager==null)return false;
        for(AccessibilityServiceInfo info:manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)){
            if(info.getResolveInfo()!=null&&info.getResolveInfo().serviceInfo!=null){
                android.content.pm.ServiceInfo service=info.getResolveInfo().serviceInfo;
                if(getPackageName().equals(service.packageName)&&ErkeReader.class.getName().equals(service.name))return true;
            }
        }
        return false;
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request!=75)return;
        if(result!=RESULT_OK||data==null){OcrCaptureService.status="本次屏幕捕获未授权，未启动";return;}
        Intent capture=new Intent(this,OcrCaptureService.class).putExtra("result_code",result).putExtra("result_data",data);
        startForegroundService(capture);
        Intent wechat=getPackageManager().getLaunchIntentForPackage("com.tencent.mm");if(wechat!=null)startActivity(wechat);
    }
    void monitorSettings(){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(24,12,24,12);
        CheckBox watchOnly=new CheckBox(this);watchOnly.setText("仅自动报名监视名单中的活动");watchOnly.setChecked(prefs.getBoolean("watch_only",false));box.addView(watchOnly);
        CheckBox positive=new CheckBox(this);positive.setText("仅报名有学时的活动（旧版可选筛选）");positive.setChecked(prefs.getBoolean("positive_credit_only",false));box.addView(positive);
        EditText categories=new EditText(this);categories.setHint("分类白名单（名称或ID），逗号分隔；留空不限");categories.setText(prefs.getString("category_allowlist",""));box.addView(categories);
        EditText words=new EditText(this);words.setHint("活动标题关键词，逗号分隔");words.setText(prefs.getString("watch_keywords",""));box.addView(words);
        new AlertDialog.Builder(this).setTitle("筛选与监视").setMessage("不勾选第一项时，会自动发现并报名符合本人资格、无费用提示的活动。指定名单约5秒检查，新活动约15秒扫描；关键词是额外补充，约5分钟轮转。平台或网络可能导致延迟。").setView(box)
          .setPositiveButton("保存",(d,w)->{
              prefs.edit().putBoolean("watch_only",watchOnly.isChecked()).putBoolean("positive_credit_only",positive.isChecked()).putString("category_allowlist",categories.getText().toString().trim())
                .putString("watch_keywords",words.getText().toString().trim()).putStringSet("keyword_ids",new HashSet<String>()).putInt("keyword_page",1).apply();
              if(GrabService.current!=null){GrabService.current.nextPreheat=0;GrabService.sessionUpdated();}render();
          }).setNegativeButton("取消",null).show();
    }
    void backgroundSettings(){
        String[] choices={"应用电池与后台设置","精确闹钟权限"};
        new AlertDialog.Builder(this).setTitle("系统可能限制后台运行").setItems(choices,(d,index)->{
            Intent intent=new Intent(index==1&&Build.VERSION.SDK_INT>=31?Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM:Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.parse("package:"+getPackageName()));
            try{startActivity(intent);}catch(Exception e){Toast.makeText(this,"请到系统设置中打开本应用的后台运行权限",Toast.LENGTH_LONG).show();}
        }).setNegativeButton("返回",null).show();
    }
    void reviewUncertain(){
        java.util.List<String> ids=new java.util.ArrayList<>();
        for(String key:prefs.getAll().keySet())if(key.startsWith("attempt_"))ids.add(key.substring(8));
        if(ids.isEmpty()){Toast.makeText(this,"没有待核实提交",Toast.LENGTH_SHORT).show();return;}
        Collections.sort(ids);
        new AlertDialog.Builder(this).setTitle("查看待核实的报名").setItems(ids.toArray(new String[0]),
                (d,index)->checkUncertain(ids.get(index),false,0)).setNegativeButton("返回",null).show();
    }

    void checkUncertain(String id, boolean retryRequested, long reviewedAttempt) {
        Context app=getApplicationContext();
        GrabLedger ledger=new GrabLedger(prefs);
        long attempt=prefs.getLong("submit_started_"+id,0);
        new Thread(()->{
            String message;
            boolean offerRetry=false;
            try {
                boolean enrolled=SingleCancellation.readState(SingleCancellation.school(app),id);
                if (enrolled) message="学校显示已报名。助手会在巡检时同步这条记录。";
                else if (ledger.excluded(id) || ledger.previouslyConfirmed(id)) message="学校显示未报名，此活动已受到重报保护。";
                else if (retryRequested) message=ledger.allowVerifiedRetry(id,reviewedAttempt)
                        ? "已允许本活动在下次监视时重新核对资格和名额。"
                        : "这条报名状态已变化，请重新查看。";
                else {
                    message="学校目前显示未报名。默认保留这次提交的保护；如果还想参加，可以单独允许这项活动重试。";
                    offerRetry=!ledger.state(id).isEmpty() && !ActivityInspector.checkInProgress(id);
                }
            } catch (Exception e) { message="暂时无法核实学校状态，已保留本条的重复提交保护。"; }
            String result=message;
            boolean retry=offerRetry;
            runOnUiThread(()->{
                if (isFinishing() || isDestroyed()) return;
                AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("活动 "+id).setMessage(result).setNegativeButton("关闭",null);
                if (retry) dialog.setPositiveButton("允许本条重试",(d,w)->checkUncertain(id,true,attempt));
                dialog.show();
            });
        },"review-school-registration").start();
    }

    String watchSummary(){
        StringBuilder s=new StringBuilder(prefs.getBoolean("watch_only",false)?"报名范围：仅指定名单，仍需符合本人资格且无费用提示":"报名范围：自动发现符合本人资格且无费用提示的活动，并继续盯指定名单");
        for(String id:new java.util.TreeSet<>(prefs.getStringSet("watch_ids",new HashSet<String>()))){
            long at=prefs.getLong("activity_checked_"+id,0);
            s.append('\n').append(id).append("：").append(prefs.getString("activity_status_"+id,"待检查"));
            if(at>0)s.append(" · ").append(new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.CHINA).format(new java.util.Date(at)));
        }
        s.append("\n报名截止后自动停止检查；已报活动保留结果与参加提醒。");
        return s.toString();
    }
    String preheatMessage(String id,long now){
        JSONObject r=PreheatWatch.get(prefs,id);
        long remaining=r.optLong("begin")-now;
        String state=r.optBoolean("inactive")?r.optString("state"):!RecoveryWorker.enabled(this)?"已暂停；恢复后才会报名":remaining>0?"距开放约 "+PreheatWatch.countdown(remaining):prefs.getString("activity_status_"+id,"等待平台确认开放");
        return PreheatWatch.details(r)+"\n\n当前状态："+state
                +"\n提前提醒："+(r.optLong("notice_ack_at")>0?"你已确认收到":r.optLong("notice_posted_at")>0?"已提交手机通知，点我已看到可确认":remaining<=0?"未在开放前发出":"等待发送或重试");
    }
    void testNotification(){
        EnrollmentResults.channels(this);
        NotificationManager nm=getSystemService(NotificationManager.class);
        NotificationChannel ch=nm.getNotificationChannel(EnrollmentResults.CHANNEL);
        if(!nm.areNotificationsEnabled()||ch==null||ch.getImportance()==NotificationManager.IMPORTANCE_NONE){
            toast("请先允许报名结果通知");notifySettings();return;
        }
        PendingIntent open=PendingIntent.getActivity(this,702,open(this),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        try{
            String line="有积分  ·  明天 14:00  ·  图书馆报告厅";
            nm.notify("local-test",702,ActivityNotice.card(this,EnrollmentResults.CHANNEL,
                "通知测试 · 校园讲座",line,line+"\n示例要求为签到、签退。\n仅预览本机通知，未报名，也未转发。",open)
                .setTimeoutAfter(90000).build());
            toast("已提交通知，请检查横幅或通知中心");
        }catch(SecurityException denied){toast("通知被系统拦截，请检查通知权限");}
    }
    void configurePersonalPush(){
        EditText topic=new EditText(this);
        topic.setSingleLine(true);
        topic.setText(prefs.getString("ntfy_topic",""));
        if(topic.length()==0)topic.setText(newTopic());
        topic.setSelectAllOnFocus(true);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("个人备用推送")
            .setMessage("请在 ntfy.sh 订阅下方主题，也可以填入已有的私人主题。开启后会把活动和运行提醒发送给该主题的订阅者。知道主题名的人都可订阅，请保密。同学分享单独设置。")
            .setView(topic).setNegativeButton("取消",null).setPositiveButton("保存并开启",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=topic.getText().toString().trim();
            if(!value.matches("[a-zA-Z0-9_-]{1,64}")){topic.setError("请填写 1 到 64 位字母、数字、下划线或短横线");return;}
            if(value.equals(prefs.getString("share_topic",""))){topic.setError("请使用独立的个人主题");return;}
            prefs.edit().putString("ntfy_topic",value).putBoolean("remote_push_enabled",true)
                .putString("ntfy_status","已开启，请确认已订阅个人主题").apply();
            dialog.dismiss();render();
        });
    }
    private static String newTopic(){return "campus-"+UUID.randomUUID().toString().replace("-","");}
    void shareChannel(){
        String topic=prefs.getString("share_topic","");
        if(topic.isEmpty()||!prefs.getBoolean("share_enabled",false)) {
            topic=ShareChannel.enable(this);if(topic.isEmpty()){toast("未能保存分享设置，请检查手机存储");return;}EnrollmentResults.pump(this);
        }
        final String invitation="二课报名动态分享\n在 iPhone 安装 ntfy：https://apps.apple.com/app/id1625396347\n在 ntfy 添加订阅，服务器：https://ntfy.sh\n主题："+topic
                +"\n允许通知后即可接收。只分享活动信息，不包含账号密码，也不会替你报名。\n网页查看：https://ntfy.sh/"+topic
                +"\n请只把这个分享频道交给需要接收的同学。";
        new AlertDialog.Builder(this).setTitle("同学只接收活动通知").setMessage(invitation)
                .setPositiveButton("复制订阅说明",(d,w)->{
                    ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("报名动态订阅",invitation));
                    Toast.makeText(this,"已复制，可转发给同学",Toast.LENGTH_SHORT).show();
                }).setNeutralButton("关闭同学分享",(d,w)->{if(!prefs.edit().putBoolean("share_enabled",false).commit())toast("本次已关闭分享，但未能保存。请检查手机存储");render();})
                .setNegativeButton("关闭说明",null).show();
    }
    private static final Set<String> cancelling = java.util.concurrent.ConcurrentHashMap.newKeySet();

    void chooseWithdrawal(String id, String title) {
        new AlertDialog.Builder(this).setTitle(title)
            .setMessage("退报会释放这一场的名额。也可以保留现在的名额，只禁止助手以后再抢。")
            .setNegativeButton("返回", null)
            .setNeutralButton("只禁止重报", (d,w) -> {
                boolean saved = new GrabLedger(prefs).exclude(id);
                if (saved) ReviveReceiver.cancelOpening(this,id);
                Toast.makeText(this, saved ? "已永久禁止重报，保留当前名额" : "保存失败，请重试", Toast.LENGTH_LONG).show();
                render();
            })
            .setPositiveButton("确认退掉名额", (d,w) -> {
                if (!cancelling.add(id)) return;
                Context app = getApplicationContext();
                new Thread(() -> {
                    try {
                        String result = SingleCancellation.withdraw(new GrabLedger(prefs), SingleCancellation.school(app), id);
                        ReviveReceiver.cancelOpening(app,id);
                        if (SingleCancellation.CONFIRMED.equals(result))
                            ((NotificationManager)app.getSystemService(NOTIFICATION_SERVICE)).cancel(EnrollmentResults.notificationId(id));
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            render();
                            new AlertDialog.Builder(this).setTitle(title).setMessage(result).setPositiveButton("知道了", null).show();
                        });
                    } finally { cancelling.remove(id); }
                }, "withdraw-selected-activity").start();
            }).show();
    }

    void credentials(){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(32,12,32,12);
        TextView hint=new TextView(this);hint.setText("续登密码只加密保存在本机。当前账号已有资料时，留空表示保留密码；更新后会在手机上自动验证。");box.addView(hint);
        String currentUser=prefs.getString("cas_user","");
        EditText user=new EditText(this);user.setHint("一卡通号");user.setSingleLine(true);user.setText(currentUser);user.setEnabled(currentUser.isEmpty());box.addView(user);
        EditText password=new EditText(this);password.setSingleLine(true);password.setHint("新密码（留空保留已有密码）");password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);box.addView(password);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("管理当前账号的自动续登资料").setView(box).setPositiveButton("保存",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(RecoveryWorker.LOGIN.get()){Toast.makeText(this,"当前正在续登，请本轮结束后保存",Toast.LENGTH_SHORT).show();return;}
            String account=user.getText().toString().trim(),secret=password.getText().toString();
            if(account.isEmpty()||(secret.isEmpty()&&SecretStore.load(this).isEmpty())){Toast.makeText(this,"请填写一卡通号和密码",Toast.LENGTH_SHORT).show();return;}
            if(!secret.isEmpty()&&!SecretStore.save(this,secret)){Toast.makeText(this,"手机未能安全保存密码，请重试",Toast.LENGTH_LONG).show();return;}
            if(!prefs.edit().putString("cas_user",account).putInt("autologin_tries",0).putLong("autologin_first_at",0).commit()){toast("未能保存账号设置，请检查手机存储");return;}
            password.setText("");dialog.dismiss();
            if(RecoveryWorker.enabled(this)){prefs.edit().putBoolean("verify_saved_login",true).apply();RecoveryWorker.refreshSession(this);}
            Toast.makeText(this,RecoveryWorker.enabled(this)?"已保存，正在验证自动续登":"已保存；自动报名仍保持暂停",Toast.LENGTH_LONG).show();render();
        }));dialog.show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    void profile(){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(28,10,28,10);
        EditText college=new EditText(this);college.setHint("学院");college.setText(prefs.getString("college",""));box.addView(college);
        EditText grade=new EditText(this);grade.setInputType(2);grade.setHint("入学年份");if(prefs.contains("grade"))grade.setText(String.valueOf(prefs.getInt("grade",0)));box.addView(grade);
        new AlertDialog.Builder(this).setTitle("本机筛选资料").setView(box).setPositiveButton("保存",(d,w)->{
            try{int year=Integer.parseInt(grade.getText().toString());String name=college.getText().toString().trim();if(year<2000||year>2100||name.isEmpty()||name.length()>30)throw new IllegalArgumentException();prefs.edit().putString("college",name).putInt("grade",year).apply();render();}catch(Exception e){Toast.makeText(this,"请填写有效学院和四位入学年份",Toast.LENGTH_SHORT).show();}
        }).setNegativeButton("取消",null).show();
    }
    void demo(){
        String sample="模拟学术讲座\n教学楼\n报名时间：26/10/23 08:00 - 26/10/24 09:00\n活动时间：26/10/24 10:00 - 26/10/24 11:00\n招募中";
        List<Rules.Item> rows=Rules.analyze(sample,"省身学院",2025,LocalDateTime.of(2026,10,23,12,0));
        new AlertDialog.Builder(this).setTitle("本地样例 · 未报名").setMessage(rows.isEmpty()?"样例未解析":rows.get(0).title+"\n"+rows.get(0).summary).setPositiveButton("知道了",null).show();
    }
}
