package cn.local.jxda.assistant;

import android.content.Context;
import org.json.JSONObject;
import java.io.IOException;

/** Persist the user's choice before contacting the school; only verified account state completes a withdrawal. */
final class SingleCancellation {
    interface Portal {
        boolean loggedIn() throws Exception;
        JSONObject detail(String id) throws Exception;
        void withdraw(String id) throws Exception;
    }
    static final String CONFIRMED = "学校已确认未报名，此活动已永久排除。";
    static final String STILL_BOOKED = "学校仍显示已报名，本机已永久禁止重报。";
    static final String UNKNOWN = "学校退报结果待核实，本机已永久禁止重报。";

    static Portal school(Context context) {
        return new Portal() {
            public boolean loggedIn() throws Exception { return MobileApi.loggedIn(context); }
            public JSONObject detail(String id) throws Exception { return MobileApi.detail(context, id); }
            public void withdraw(String id) throws Exception { MobileApi.cancel(context, id); }
        };
    }

    static boolean readState(Portal school, String id) throws Exception {
        if (!school.loggedIn()) throw new IOException("session_expired");
        JSONObject ext = school.detail(id).optJSONObject("extend");
        JSONObject hd = ext == null ? null : ext.optJSONObject("hd");
        if (hd == null || !id.equals(hd.optString("id"))) throw new IOException("wrong_activity");
        Boolean booked = GrabPolicy.enrolled(ext.opt("sfbm"));
        if (booked == null) throw new IOException("unknown_enrollment");
        return booked;
    }

    static String withdraw(GrabLedger ledger, Portal school, String id) {
        if (!ledger.exclude(id)) return "本机未能保存排除设置，请重试。";
        try {
            if (readState(school, id)) {
                try { school.withdraw(id); }
                catch (Exception unknownResponse) { /* The server may already have accepted it. Read back once. */ }
                if (readState(school, id)) return STILL_BOOKED;
            }
            ledger.cancelled(id);
            return CONFIRMED;
        } catch (Exception unavailable) {
            return UNKNOWN;
        }
    }
}
