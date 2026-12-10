package cn.local.jxda.assistant;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.*;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.*;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import org.json.*;
import java.time.*;
import java.util.*;

/** Normal per-session MediaProjection. No network, image files, or submission. */
public final class OcrCaptureService extends Service {
    static volatile OcrCaptureService active;
    static volatile String status="本机 OCR 未启动";
    static final String STOP="cn.local.jxda.assistant.STOP_CAPTURE";
    final Handler main=new Handler(Looper.getMainLooper());
    MediaProjection projection;VirtualDisplay display;ImageReader images;TextRecognizer recognizer;
    boolean stopped=false,busy=false,confirmed=false;long lastRead=0,started=0;int width,height;
    final Runnable guard=new Runnable(){public void run(){
        if(stopped)return;
        if(ErkeReader.captureWindowAllowed()){
            confirmed=true;
            if(display==null){try{startDisplay();}catch(SecurityException denied){halt("系统拒绝捕获，已停止；不会绕过");return;}
                catch(Exception failed){halt("无法创建当前页面捕获，已停止");return;}}
        }
        else if(confirmed||SystemClock.elapsedRealtime()-started>15000){halt("已离开已知二课网页窗口，屏幕捕获已停止");return;}
        main.postDelayed(this,200);
    }};
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||STOP.equals(intent.getAction())){halt("屏幕捕获已停止");return START_NOT_STICKY;}
        if(active!=null&&active!=this){stopSelf();return START_NOT_STICKY;}
        active=this;started=SystemClock.elapsedRealtime();
        try{
            NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("erke_capture","二课本机屏幕识别",NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,75,new Intent(this,OcrCaptureService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,"erke_capture").setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("二课本机识别正在运行").setContentText("仅核验二课页面；切换页面自动停止；不上传截图")
                .addAction(new Notification.Action.Builder(null,"停止捕获",stop).build()).setOngoing(true).build();
            if(Build.VERSION.SDK_INT>=29)startForeground(74002,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);else startForeground(74002,n);
            int code=intent.getIntExtra("result_code",0);Intent data=intent.getParcelableExtra("result_data");
            projection=((MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE)).getMediaProjection(code,data);
            projection.registerCallback(new MediaProjection.Callback(){@Override public void onStop(){halt("系统结束屏幕捕获");}},main);
            DisplayMetrics dm=new DisplayMetrics();((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
            width=dm.widthPixels;height=dm.heightPixels;
            images=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,2);
            images.setOnImageAvailableListener(this::onFrame,main);
            recognizer=TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            status="等待确认二课网页；仅在本机识别";main.post(guard);
        }catch(SecurityException denied){halt("系统拒绝屏幕捕获，已停止；不会绕过");}
        catch(Exception failed){halt("屏幕捕获初始化失败，已停止；请查看系统提示");}
        return START_NOT_STICKY;
    }
    void startDisplay(){
        DisplayMetrics dm=getResources().getDisplayMetrics();
        display=projection.createVirtualDisplay("ErkeLocalRead",width,height,dm.densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,images.getSurface(),null,main);
    }
    static void foregroundChanged(){OcrCaptureService s=active;if(s!=null&&s.confirmed&&!ErkeReader.captureWindowAllowed())s.halt("离开二课网页窗口，捕获已立即停止");}
    void onFrame(ImageReader reader){
        Image image=null;Bitmap frame=null;
        try{
            image=reader.acquireLatestImage();if(image==null||stopped||busy||!ErkeReader.captureWindowAllowed())return;
            confirmed=true;long now=SystemClock.elapsedRealtime();if(now-lastRead<15000)return;
            lastRead=now;busy=true;
            Image.Plane plane=image.getPlanes()[0];int pixels=plane.getPixelStride(),stride=plane.getRowStride();
            Bitmap padded=Bitmap.createBitmap(stride/pixels,height,Bitmap.Config.ARGB_8888);padded.copyPixelsFromBuffer(plane.getBuffer());
            frame=Bitmap.createBitmap(padded,0,0,width,height);if(frame!=padded)padded.recycle();
            final Bitmap full=frame;frame=null;
            // Read only the toolbar first. Never OCR the body of an unconfirmed page.
            final Bitmap header=Bitmap.createBitmap(full,0,0,width,Math.max(1,height/8));
            recognizer.process(InputImage.fromBitmap(header,0)).addOnSuccessListener(result->{
                header.recycle();
                if(stopped||!ErkeReader.captureWindowAllowed()||!OcrGate.header(lines(result))){full.recycle();busy=false;halt("顶部标题或学校域名不匹配，停止捕获；未识别页面正文");return;}
                status="已确认二课标题与域名，识别当前活动区域";
                recognizer.process(InputImage.fromBitmap(full,0)).addOnSuccessListener(body->{
                    try{if(!stopped&&ErkeReader.captureWindowAllowed())save(body);}finally{full.recycle();busy=false;}
                }).addOnFailureListener(error->{full.recycle();busy=false;halt("本机文字识别失败，已暂停；不自动重试");});
            }).addOnFailureListener(error->{header.recycle();full.recycle();busy=false;halt("顶部文字识别失败，已停止；不自动重试");});
        }catch(SecurityException denied){busy=false;halt("系统拒绝捕获，已停止；不绕过保护页面");}
        catch(Exception failed){busy=false;halt("当前图像不可用，已停止");}
        finally{if(image!=null)image.close();if(frame!=null)frame.recycle();}
    }
    static String lines(Text result){
        List<Text.Line> all=new ArrayList<>();for(Text.TextBlock block:result.getTextBlocks())all.addAll(block.getLines());
        all.sort((a,b)->{Rect x=a.getBoundingBox(),y=b.getBoundingBox();if(x==null||y==null)return 0;return Math.abs(x.centerY()-y.centerY())<12?Integer.compare(x.left,y.left):Integer.compare(x.top,y.top);});
        StringBuilder s=new StringBuilder();for(Text.Line line:all)if(s.length()<30000)s.append(line.getText()).append('\n');return s.toString();
    }
    void save(Text text){
        SharedPreferences prefs=getSharedPreferences(ErkeReader.PREF,MODE_PRIVATE);
        List<Rules.Item> rows=Rules.analyze(OcrGate.normalize(lines(text)),prefs.getString("college",""),prefs.getInt("grade",0),LocalDateTime.now(Rules.ZONE));
        JSONArray out=new JSONArray();
        try{for(Rules.Item item:rows){JSONObject row=new JSONObject();row.put("title",item.title);row.put("state",item.state);row.put("summary","截图 OCR；准确率未校准，不作为自动提交依据\n"+item.summary);out.put(row);
                if((item.state.equals("review")||item.state.equals("paused"))&&ErkeReader.service!=null){try{ErkeReader.service.notifyOnce(item,prefs);}catch(Exception ignored){}}}
            status="本机 OCR 完成："+rows.size()+" 条活动；未报名";
            prefs.edit().putString("items",out.toString()).putLong("last_read",System.currentTimeMillis()).putString("status",rows.isEmpty()?"已确认二课页面，但当前区域未完整识别活动字段；未报名。":status).apply();
            for(Rules.Item item:rows)if(item.state.equals("paused")){halt("识别到登录/验证/平台限制，已停止捕获；需正常处理");break;}
        }catch(Exception ignored){halt("活动字段整理失败，已停止；不记录原始识别文本");}
    }
    void halt(String reason){
        if(stopped)return;stopped=true;status=reason;main.removeCallbacksAndMessages(null);
        if(display!=null){display.release();display=null;}if(images!=null){images.close();images=null;}
        if(projection!=null){MediaProjection p=projection;projection=null;p.stop();}
        if(recognizer!=null){recognizer.close();recognizer=null;}
        if(active==this)active=null;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){halt("捕获服务已结束");super.onDestroy();}
}
