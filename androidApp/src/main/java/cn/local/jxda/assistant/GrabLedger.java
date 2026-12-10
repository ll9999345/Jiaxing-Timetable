package cn.local.jxda.assistant;

import android.content.SharedPreferences;
import java.util.*;

/** Synchronous claims survive process death; unknown outcomes can only be reconciled. */
final class GrabLedger {
    static final Object LOCK = new Object();
    final SharedPreferences prefs;
    GrabLedger(SharedPreferences prefs) { this.prefs = prefs; }
    Set<String> ids(String key) { return new HashSet<>(prefs.getStringSet(key, Collections.emptySet())); }
    String state(String id) { return prefs.getString("attempt_" + id, ""); }

    // A past confirmed enrollment stays protected even if an older restore omitted booked_ids.
    boolean previouslyConfirmed(String id) {
        org.json.JSONObject result = EnrollmentResults.get(prefs, id);
        return id.equals(result.optString("id")) && !"test".equals(result.optString("source"));
    }

    boolean excluded(String id) { return prefs.getStringSet("optout_ids", Collections.emptySet()).contains(id); }

    boolean claim(String id) {
        synchronized (LOCK) {
            if (!prefs.getBoolean("auto_revive", false) || ids("booked_ids").contains(id)
                    || excluded(id) || previouslyConfirmed(id) || ids("closed_ids").contains(id) || !state(id).isEmpty()
                    || (prefs.getBoolean("watch_only", false) && !ids("watch_ids").contains(id))) return false;
            return prefs.edit().putString("attempt_" + id, "submitting")
                    .putLong("submit_started_" + id, System.currentTimeMillis()).commit();
        }
    }

    void uncertain(String id) {
        synchronized (LOCK) { prefs.edit().putString("attempt_" + id, "uncertain").apply(); }
    }

    boolean allowVerifiedRetry(String id, long reviewedAttempt) {
        synchronized (LOCK) {
            String state=state(id);
            if (excluded(id) || previouslyConfirmed(id) || ids("booked_ids").contains(id) || ActivityInspector.checkInProgress(id)
                    || (!"uncertain".equals(state) && !"submitting".equals(state))
                    || prefs.getLong("submit_started_"+id,0)!=reviewedAttempt) return false;
            return prefs.edit().remove("attempt_"+id).commit();
        }
    }

    void rejected(String id) {
        synchronized (LOCK) { prefs.edit().remove("attempt_" + id).apply(); }
    }

    void closed(String id,String status) {
        synchronized (LOCK) {
            Set<String> closed=ids("closed_ids"),watches=ids("watch_ids"),keywords=ids("keyword_ids");
            closed.add(id);watches.remove(id);keywords.remove(id);
            SharedPreferences.Editor edit=prefs.edit().putStringSet("closed_ids",closed).putStringSet("watch_ids",watches)
                    .putStringSet("keyword_ids",keywords).putString("activity_status_"+id,status)
                    .remove("retry_at_"+id).remove("retry_count_"+id).remove("full_wait_"+id);
            PreheatWatch.finish(prefs,edit,id,status);edit.apply();
        }
    }

    boolean setWatches(Set<String> watches) {
        synchronized (LOCK) {
            watches = new HashSet<>(watches);
            watches.removeAll(ids("optout_ids"));
            Set<String> closed=ids("closed_ids");closed.removeAll(watches);
            return prefs.edit().putStringSet("watch_ids",new HashSet<>(watches)).putStringSet("closed_ids",closed).commit();
        }
    }

    boolean booked(String id, String record) {
        synchronized (LOCK) {
            if (excluded(id)) return false;
            Set<String> ids = ids("booked_ids"); ids.add(id);
            SharedPreferences.Editor e = prefs.edit().putStringSet("booked_ids", ids)
                    .remove("attempt_" + id).remove("retry_at_" + id).remove("retry_count_" + id);
            PreheatWatch.finish(prefs,e,id,"本人已报名，已回查确认");
            if (record != null) {
                e.putString("booked_" + id, record);
                EnrollmentResults.queue(prefs,e,id,record);
            }
            return e.commit();
        }
    }

    // Stop future automatic actions immediately. Keep the booked item until the school confirms cancellation.
    boolean exclude(String id) {
        synchronized (LOCK) {
            SharedPreferences.Editor edit = prefs.edit();
            removeFromQueues(id, edit);
            return edit.commit();
        }
    }

    private void removeFromQueues(String id, SharedPreferences.Editor edit) {
        Set<String> optout = ids("optout_ids");
        optout.add(id);
        edit.putStringSet("optout_ids", optout);
        for (String key : new String[]{"watch_ids", "keyword_ids"}) {
            Set<String> ids = ids(key);
            if (ids.remove(id)) edit.putStringSet(key, ids);
        }
        edit.remove("pending_" + id).remove("retry_at_" + id).remove("retry_count_" + id).remove("full_wait_" + id);
        PreheatWatch.finish(prefs, edit, id, "已设为不再自动报名");
    }

    void cancelled(String id) {
        synchronized (LOCK) {
            Set<String> booked = ids("booked_ids");
            booked.remove(id);
            SharedPreferences.Editor edit=prefs.edit().putStringSet("booked_ids", booked)
                    .remove("attempt_" + id).remove("booked_" + id);
            removeFromQueues(id, edit);
            org.json.JSONObject r=EnrollmentResults.get(prefs,id);
            if(r.has("id") && !r.optBoolean("inactive"))try{
                r.put("inactive",true).put("cancelled_at",System.currentTimeMillis()).put("revision",r.optInt("revision",1)+1);
                edit.putString(EnrollmentResults.PREFIX+id,r.toString());
            }catch(org.json.JSONException ignored){}
            if (!edit.commit()) {
                // Keep the in-memory exclusion and stop new submissions on storage failure.
                prefs.edit().putBoolean("auto_revive",false).putBoolean("auto_submit",false)
                        .putString("grab_status","取消记录未能写入，已暂停。请检查存储并核对排除列表").apply();
            }
        }
    }
}
