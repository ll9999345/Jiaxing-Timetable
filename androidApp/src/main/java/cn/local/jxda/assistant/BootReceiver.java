package cn.local.jxda.assistant;
import android.content.*;
/** Boot/package replacement only schedules work; it never starts a dataSync service directly. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent != null && (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))) {
            if (RecoveryWorker.enabled(context)) {
                android.content.SharedPreferences prefs = RecoveryWorker.prefs(context);
                for (String key : prefs.getAll().keySet()) if (key.startsWith("pending_")) {
                    try {
                        long begin = new org.json.JSONObject(prefs.getString(key, "{}")).optLong("begin");
                        if (begin > System.currentTimeMillis()) ReviveReceiver.scheduleOpening(context, key.substring(8), begin);
                    } catch (Exception ignored) { }
                }
            }
            RecoveryWorker.recover(context);
        }
    }
}
