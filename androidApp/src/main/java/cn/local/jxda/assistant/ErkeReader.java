package cn.local.jxda.assistant;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.*;
import android.view.accessibility.*;
import org.json.*;
import java.time.*;
import java.util.*;

/** No click/gesture/HTTP APIs. Read only the currently visible authorized page. */
public final class ErkeReader extends AccessibilityService {
    static volatile ErkeReader service;
    static volatile String foregroundPackage="",foregroundWindow="";
    static volatile boolean connected=false;
    static volatile String stage="等待微信页面事件";
    private final Handler readerHandler=new Handler(Looper.getMainLooper());
    private final ReadGate readGate=new ReadGate();
    private int eventWindow=-1;
    private final Runnable pendingRead=()->{readGate.begin(SystemClock.elapsedRealtime());readCurrentWindow();};
    @Override protected void onServiceConnected(){super.onServiceConnected();connected=true;service=this;}
    @Override public boolean onUnbind(Intent intent){connected=false;return super.onUnbind(intent);}
    @Override public void onDestroy(){readerHandler.removeCallbacks(pendingRead);readGate.cancel();connected=false;service=null;OcrCaptureService.foregroundChanged();super.onDestroy();}
    static final String PREF="erke_local";
    static final String CHANNEL="erke_activity";
    @Override public void onAccessibilityEvent(AccessibilityEvent event){
        if(event!=null&&event.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED){
            foregroundPackage=event.getPackageName()==null?"":event.getPackageName().toString();
            foregroundWindow=event.getClassName()==null?"":event.getClassName().toString();
            OcrCaptureService.foregroundChanged();
        }
        if(event==null||!"com.tencent.mm".contentEquals(event.getPackageName()==null?"":event.getPackageName()))return;
        eventWindow=event.getWindowId();
        // Keep only the window ID, never an asynchronously reused framework event.
        // Coalesce without postponing forever while a homepage banner animates.
        long delay=readGate.onEvent(SystemClock.elapsedRealtime());
        if(delay>=0)readerHandler.postDelayed(pendingRead,delay);
    }
    static boolean captureWindowAllowed(){
        ErkeReader s=service;if(s==null||!OcrGate.webWindow(foregroundPackage,foregroundWindow))return false;
        if(((KeyguardManager)s.getSystemService(KEYGUARD_SERVICE)).isKeyguardLocked()
            ||!((PowerManager)s.getSystemService(POWER_SERVICE)).isInteractive())return false;
        AccessibilityNodeInfo root=null;
        try{root=s.getRootInActiveWindow();return root!=null&&"com.tencent.mm".contentEquals(root.getPackageName()==null?"":root.getPackageName());}
        catch(SecurityException denied){return false;}finally{if(root!=null)root.recycle();}
    }
    private void readCurrentWindow(){
        SharedPreferences prefs=getSharedPreferences(PREF,MODE_PRIVATE);
        if(!prefs.getBoolean("armed",false))return;
        AccessibilityNodeInfo root=null;
        Rect window=new Rect();String rootSource="当前窗口";
        try{
            // Public API only: discard this service's stale node cache.
            if(Build.VERSION.SDK_INT>=33)clearCache();
            root=Build.VERSION.SDK_INT>=33?getRootInActiveWindow(0):getRootInActiveWindow();
            // Other windows' metadata is used only to select the triggering foreground window.
            for(AccessibilityWindowInfo candidate:getWindows()){
                try{
                    if(candidate.getId()!=eventWindow||candidate.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION
                        ||!(candidate.isActive()||candidate.isFocused()))continue;
                    AccessibilityNodeInfo fresh=Build.VERSION.SDK_INT>=33?candidate.getRoot(0):candidate.getRoot();
                    if(fresh!=null&&"com.tencent.mm".contentEquals(fresh.getPackageName()==null?"":fresh.getPackageName())){
                        if(root!=null&&root!=fresh)root.recycle();root=fresh;candidate.getBoundsInScreen(window);rootSource="微信事件窗口";
                    }else if(fresh!=null)fresh.recycle();
                }finally{candidate.recycle();}
            }
        }catch(SecurityException denied){stage="系统拒绝读取窗口，已暂停；不会切换方法绕过";prefs.edit().putBoolean("armed",false).apply();if(root!=null)root.recycle();return;}
        catch(RuntimeException unavailable){stage="窗口读取暂不可用，等待下次页面事件";if(root!=null)root.recycle();return;}
        if(root==null){stage="已收到微信事件，但当前窗口未提供读取节点";return;}
        try{
            if(!root.refresh()){stage="页面窗口已变化，等待下一次可读页面事件";return;}
            if(!"com.tencent.mm".contentEquals(root.getPackageName()==null?"":root.getPackageName())){stage="已收到微信事件，当前焦点窗口不是微信";return;}
            if(Build.VERSION.SDK_INT>=34&&root.isAccessibilityDataSensitive()){
                stage="系统将当前页面标记为敏感内容，读取已暂停";return;
            }
            // Search for the public webpage title before collecting any body text.
            List<AccessibilityNodeInfo> headers=root.findAccessibilityNodeInfosByText("嘉兴大学第二课堂");
            boolean valid=false;
            String headerDiagnostic="";
            if(window.isEmpty())root.getBoundsInScreen(window);
            for(AccessibilityNodeInfo n:headers){
                Rect bounds=new Rect();n.getBoundsInScreen(bounds);
                String title=n.getText()==null?"":n.getText().toString();
                String desc=n.getContentDescription()==null?"":n.getContentDescription().toString();
                if(Build.VERSION.SDK_INT>=34&&n.isAccessibilityDataSensitive()){
                    headerDiagnostic="标题节点为系统敏感内容，读取已暂停";n.recycle();continue;
                }
                headerDiagnostic="可见="+n.isVisibleToUser()+"，标题="+title.trim().equals("嘉兴大学第二课堂")+"，描述="+desc.trim().equals("嘉兴大学第二课堂")+"，标题底="+bounds.bottom+"，窗口="+window.top+"/"+window.height();
                if(n.isVisibleToUser()&&!n.isPassword()&&!n.isEditable()
                    &&bounds.bottom<=window.top+window.height()/5
                    &&(title.equals("嘉兴大学第二课堂")||desc.equals("嘉兴大学第二课堂")))valid=true;
                n.recycle();
            }
            // Some WebView providers return empty search-result nodes. Independently
            // walk the public child hierarchy, without retaining body text.
            if(!valid){int[] stats=new int[4];valid=hasPageHeader(root,window,stats,0);
                headerDiagnostic+="；遍历节点="+stats[0]+"，可见="+stats[1]+"，有文本="+stats[2]+"，标题="+stats[3];}
            if(!valid){stage=window.isEmpty()?"微信窗口未提供有效可见节点，尚未读取活动。系统授权已生效。":rootSource+"：二课标题待匹配（"+headers.size()+"）："+headerDiagnostic;return;}
            stage="已匹配二课页标题";
            StringBuilder text=new StringBuilder();
            AccessibilityNodeInfo web=findWebView(root,new int[]{0});
            if(web==null){stage="已识别二课标题，未找到可读 WebView";prefs.edit().putString("status","当前微信网页未提供可读取的 WebView 文本；未扫描其他界面。").apply();return;}
            try{collect(web,text,new int[]{0});}finally{web.recycle();}
            stage="已读取二课 WebView 文本（"+text.length()+"字符）";
            List<Rules.Item> items=Rules.analyze(text.toString(),prefs.getString("college",""),prefs.getInt("grade",0),LocalDateTime.now(Rules.ZONE));
            JSONArray array=new JSONArray();
            for(Rules.Item item:items){
                JSONObject value=new JSONObject();
                value.put("title",item.title);value.put("summary",item.summary);value.put("state",item.state);
                array.put(value);
                if(item.state.equals("review")||item.state.equals("paused")){
                    try{notifyOnce(item,prefs);}catch(Exception ignored){} // Read results survive notification failure.
                }
            }
            // Persist only bounded activity summaries, never raw tree, account or input.
            prefs.edit().putString("items",array.toString()).putLong("last_read",System.currentTimeMillis())
                .putString("status",items.isEmpty()?"已检测到二课页面，但当前不是可解析的活动列表/详情。请打开活动页并手动加载列表。":"已读取当前可见活动；没有执行报名。").apply();
        }catch(SecurityException denied){
            stage="系统拒绝读取页面，已暂停";prefs.edit().putBoolean("armed",false).apply();
        }catch(Exception ignored){
            prefs.edit().putString("status","页面读取未完成，请人工检查。未记录异常原文。").apply();
        }finally{root.recycle();}
    }
    private boolean hasPageHeader(AccessibilityNodeInfo node,Rect window,int[] stats,int depth){
        if(node==null||depth>60||++stats[0]>1500||node.isPassword()||node.isEditable()
            ||(Build.VERSION.SDK_INT>=34&&node.isAccessibilityDataSensitive()))return false;
        if(node.isVisibleToUser())stats[1]++;
        CharSequence text=node.getText(),desc=node.getContentDescription();
        if(text!=null&&text.length()>0)stats[2]++;
        boolean exact="嘉兴大学第二课堂".contentEquals(text==null?"":text)
            ||"嘉兴大学第二课堂".contentEquals(desc==null?"":desc);
        if(exact)stats[3]++;
        Rect bounds=new Rect();node.getBoundsInScreen(bounds);
        if(exact&&node.isVisibleToUser()&&!bounds.isEmpty()&&bounds.top>=window.top
            &&bounds.bottom<=window.top+window.height()/5)return true;
        for(int i=0;i<node.getChildCount()&&stats[0]<1500;i++){
            AccessibilityNodeInfo child=node.getChild(i);if(child==null)continue;
            try{if(hasPageHeader(child,window,stats,depth+1))return true;}finally{child.recycle();}
        }
        return false;
    }
    private AccessibilityNodeInfo findWebView(AccessibilityNodeInfo n,int[] count){
        if(n==null||++count[0]>1500||n.isPassword()||n.isEditable()
            ||(Build.VERSION.SDK_INT>=34&&n.isAccessibilityDataSensitive()))return null;
        CharSequence c=n.getClassName();
        if(n.isVisibleToUser()&&c!=null&&c.toString().endsWith("WebView"))return AccessibilityNodeInfo.obtain(n);
        for(int i=0;i<n.getChildCount();i++){
            AccessibilityNodeInfo child=n.getChild(i);
            if(child!=null){AccessibilityNodeInfo result=findWebView(child,count);child.recycle();if(result!=null)return result;}
        }
        return null;
    }
    private void collect(AccessibilityNodeInfo node,StringBuilder out,int[] count){
        if(node==null||++count[0]>1500||out.length()>30000||node.isPassword()||node.isEditable()
            ||(Build.VERSION.SDK_INT>=34&&node.isAccessibilityDataSensitive()))return;
        CharSequence c=node.getClassName();
        if(c!=null&&c.toString().contains("EditText"))return;
        CharSequence text=node.getText();
        if(node.isVisibleToUser()&&text!=null&&text.length()>0)out.append(text).append('\n');
        for(int i=0;i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i);
            if(child!=null){collect(child,out,count);child.recycle();}
        }
    }
    void notifyOnce(Rules.Item item,SharedPreferences prefs){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED)return;
        String id=Integer.toHexString((item.key+"|"+item.state).hashCode());
        Set<String> sent=new HashSet<>(prefs.getStringSet("notified",Collections.emptySet()));
        if(sent.contains(id))return;
        NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"二课活动提醒",NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open=PendingIntent.getActivity(this,0,ErkeHost.open(this),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify(id.hashCode(),new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("二课待核查："+item.title).setContentText("未报名。打开助手查看当前页面核查结果。")
            .setStyle(new Notification.BigTextStyle().bigText(item.summary+"\n本助手未报名。"))
            .setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build());
        if(sent.size()>=300)sent.clear();
        sent.add(id);prefs.edit().putStringSet("notified",sent).apply();
    }
    @Override public void onInterrupt(){}
}
