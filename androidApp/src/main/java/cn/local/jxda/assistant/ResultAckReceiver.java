package cn.local.jxda.assistant;
import android.content.*;
import org.json.JSONObject;

/** A stale action cannot dismiss a later change of venue or opening time. */
public final class ResultAckReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent intent){
        String id=intent.getStringExtra("event");
        if(id==null||!id.matches("\\d{1,9}"))return;
        boolean watch=intent.getBooleanExtra("watch",false);
        synchronized(GrabLedger.LOCK){
            SharedPreferences p=RecoveryWorker.prefs(c);
            JSONObject r=watch?PreheatWatch.get(p,id):EnrollmentResults.get(p,id);
            if(!r.has("id")||r.optInt("revision",1)!=intent.getIntExtra("revision",-1))return;
            if(watch)PreheatWatch.acknowledge(c,id);else EnrollmentResults.acknowledge(c,id);
        }
    }
}
