package cn.local.jxda.assistant;

import android.app.*;
import android.content.*;

/** Both result notifications and service failures use the same verified delivery path. */
final class Alerts {
    interface Publisher { boolean publish(String topic, String title, String body); }
    static Publisher publisher = Ntfy::publish;

    static void channels(Context c) {
        NotificationManager nm = (NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(GrabService.CHANNEL_ALERT, "报名提醒", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel(GrabService.CHANNEL_QUIET, "后台状态与恢复提醒", NotificationManager.IMPORTANCE_LOW));
    }
    static boolean local(Context c, String title, String body, int id, boolean audible) {
        channels(c);
        NotificationManager nm = (NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (!nm.areNotificationsEnabled()) return false;
        NotificationChannel channel=nm.getNotificationChannel(audible?GrabService.CHANNEL_ALERT:GrabService.CHANNEL_QUIET);
        if(channel==null||channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        PendingIntent open = PendingIntent.getActivity(c, 91001, ErkeHost.open(c), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try{nm.notify(id, new Notification.Builder(c, audible ? GrabService.CHANNEL_ALERT : GrabService.CHANNEL_QUIET)
                .setSmallIcon(ActivityNotice.ICON).setContentTitle(title).setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body)).setContentIntent(open).setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE).build());}catch(RuntimeException blocked){return false;}
        RecoveryWorker.prefs(c).edit().putLong("notification_local_at", System.currentTimeMillis()).apply();
        return true;
    }
    static void send(Context context, String title, String body, int id) {
        Context c = context.getApplicationContext();
        SharedPreferences p = RecoveryWorker.prefs(c);
        String topic = p.getBoolean("remote_push_enabled",false)?p.getString("ntfy_topic", ""):"";
        // A server accepting ntfy does not prove that any phone received it.
        // Keep the native phone alert audible even when remote delivery is configured.
        boolean localPosted=local(c, title, body, id, true);
        p.edit().putString("notification_last_title", title).putLong("notification_requested_at", System.currentTimeMillis()).apply();
        if (topic.isEmpty()) {p.edit().putString("ntfy_status","使用助手本机提醒；远程推送未开启").apply();return;}
        new Thread(() -> deliver(c, topic, title, body, id, localPosted), "notification-delivery").start();
    }
    static boolean deliver(Context c, String topic, String title, String body, int id) {
        return deliver(c,topic,title,body,id,false);
    }
    static boolean deliverRemoteOnly(Context c,String topic,String title,String body) {
        return deliver(c,topic,title,body,0,false,false);
    }
    static boolean deliver(Context c,String topic,String title,String body,int id,boolean localPosted) {
        return deliver(c,topic,title,body,id,localPosted,true);
    }
    private static boolean deliver(Context c,String topic,String title,String body,int id,boolean localPosted,boolean allowFallback) {
        boolean accepted;
        try{accepted=publisher.publish(topic,title,body);}catch(RuntimeException failed){accepted=false;}
        SharedPreferences.Editor e = RecoveryWorker.prefs(c).edit();
        if (accepted) e.putLong("ntfy_accepted_at", System.currentTimeMillis()).putString("ntfy_status", "通知服务器已接受（收件待核对）");
        else if(!allowFallback)e.putLong("ntfy_failed_at",System.currentTimeMillis()).putString("ntfy_status","参加前远程推送失败，将重试");
        else {
            boolean fallback = localPosted || local(c, title, body + "\n远程推送失败，已改为本机提醒。", id, true);
            e.putLong("ntfy_failed_at", System.currentTimeMillis()).putString("ntfy_status", fallback
                    ? "远程推送失败，已提交本机有声提醒" : "远程推送失败，本机通知也未获授权");
        }
        e.apply();
        return accepted;
    }
}
