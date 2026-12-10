package cn.local.zfjw.schedule;

import android.content.Context;
import android.content.SharedPreferences;

/** Isolated test storage and Android Keystore. No remote requests. */
public final class ConnectionChecks {
    public static boolean run(Context c) throws Exception {
        SharedPreferences p = c.getSharedPreferences("qa_connection", Context.MODE_PRIVATE);
        if (!p.edit().clear().commit()) return false;
        String first = "https://one.example", next = "https://two.example";
        try {
            Api.saveConnection(p, first, "first-test-key");
            Api.saveConnection(p, first + "/", "");
            if (!"first-test-key".equals(Api.token(p)) || p.contains("token")) return false;
            try {
                Api.saveConnection(p, next, "");
                return false;
            } catch (IllegalArgumentException expected) {
                if (!first.equals(Api.base(p)) || !"first-test-key".equals(Api.token(p))) return false;
            }
            Api.saveConnection(p, next, "replacement-test-key");
            return next.equals(Api.base(p)) && "replacement-test-key".equals(Api.token(p));
        } finally {
            p.edit().clear().apply();
        }
    }
}
