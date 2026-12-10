package cn.local.jxda.assistant;

import android.content.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** The same endpoints the WeChat H5 calls. Cookie comes from the WebView login. */
public final class MobileApi {
    static final String BASE = "https://twdekt.zjxu.edu.cn";
    static final String SESSION_URL = BASE + "/dekt/mobile/index";
    static final String ME = "c3lzLmluZGV4Lm0=";   // base64("sys.index.m")
    static final String PREF = ErkeReader.PREF;

    /** Server clock minus local clock, learned from the Date header of every call. */
    static volatile long serverSkewMillis = 0;

    static final class RateLimit extends IOException {
        final long retryAfterMs;
        RateLimit(long delay) { super("rate_limited"); retryAfterMs = delay; }
    }
    static long retryAfter(String header, long now) {
        if (header == null) return 0;
        try {
            long seconds = Long.parseLong(header.trim());
            return Math.min(Math.max(0,seconds),Long.MAX_VALUE/4000L)*1000L;
        } catch (NumberFormatException ignored) {
            try { return Math.max(0, java.time.ZonedDateTime.parse(header.trim(),java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()-now); }
            catch (RuntimeException invalid) { return 0; }
        }
    }

    static void noteServerTime(long server, long received, long elapsed) {
        // Responses delayed by radio sleep or a stalled connection are poor clock samples.
        if (elapsed >= 0 && elapsed <= 4000L && server > 0) serverSkewMillis=server+elapsed/2-received;
    }

    static boolean loginRedirect(String location) {
        if (location == null) return false;
        try {
            URL url = new URL(new URL(BASE),location);
            String host = url.getHost().toLowerCase(java.util.Locale.ROOT);
            String path = url.getPath().toLowerCase(java.util.Locale.ROOT);
            return (host.endsWith(".zjxu.edu.cn") || host.equals("zjxu.edu.cn"))
                    && (path.endsWith("/login") || path.contains("/cas/login") || path.contains("/authserver/login"));
        } catch (MalformedURLException ignored) { return false; }
    }

    static long serverNow() { return System.currentTimeMillis() + serverSkewMillis; }
    static String activityUrl(String id) {
        if(id==null||!id.matches("\\d{1,9}"))throw new IllegalArgumentException("invalid_activity_id");
        return BASE+"/dekt/wx/index#/hd-detail?hdId="+id;
    }

    static String cookie(SharedPreferences prefs) { return prefs.getString("session_cookie", ""); }
    // The school sets SESSION with Path=/dekt; a root-domain lookup omits it.
    static String webCookie() { return android.webkit.CookieManager.getInstance().getCookie(SESSION_URL); }
    static void saveCookie(SharedPreferences prefs, String value) { prefs.edit().putString("session_cookie", value == null ? "" : value).apply(); }

    static JSONObject post(Context ctx, String path, JSONObject form) throws IOException, JSONException {
        SharedPreferences prefs = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        return postWithCookie(path, form, cookie(prefs));
    }
    static JSONObject postWithCookie(String path, JSONObject form, String cookie) throws IOException, JSONException {
        if (cookie.isEmpty()) throw new IOException("no_session");
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(BASE + "/dekt/mobile/" + path).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Cookie", cookie);
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            connection.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            connection.setRequestProperty("Accept", "application/json, text/plain, */*");
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/111 Mobile Safari/537.36 MicroMessenger/8.0.44");
            StringBuilder body = new StringBuilder();
            if (form != null) {
                java.util.Iterator<String> keys = form.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (body.length() > 0) body.append('&');
                    body.append(URLEncoder.encode(key, "UTF-8")).append('=').append(URLEncoder.encode(form.optString(key), "UTF-8"));
                }
            }
            if (body.length() > 0) body.append('&');
            body.append(".me=").append(URLEncoder.encode(ME, "UTF-8"));
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(payload.length);
            OutputStream out = connection.getOutputStream();
            out.write(payload);
            out.close();
            long sentAt = android.os.SystemClock.elapsedRealtime();
            int status = connection.getResponseCode();
            String dateHeader = connection.getHeaderField("Date");
            if (dateHeader != null) {
                try {
                    java.text.SimpleDateFormat http = new java.text.SimpleDateFormat(
                            "EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US);
                    java.util.Date server = http.parse(dateHeader);
                    noteServerTime(server.getTime(), System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime()-sentAt);
                } catch (Exception ignored) { }
            }
            if (status == 401 || (status >= 300 && status < 400 && loginRedirect(connection.getHeaderField("Location"))))
                throw new IOException("session_expired");
            if (status == 429) throw new RateLimit(retryAfter(connection.getHeaderField("Retry-After"),System.currentTimeMillis()));
            if (status != 200) throw new IOException("http_" + status);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (InputStream stream = connection.getInputStream()) {
                byte[] chunk = new byte[8192];
                int read;
                while ((read = stream.read(chunk)) != -1) {
                    if (buffer.size()+read > 4*1024*1024) throw new IOException("invalid_oversized_response");
                    buffer.write(chunk,0,read);
                }
            }
            String text = new String(buffer.toByteArray(), StandardCharsets.UTF_8).trim();
            if (!text.startsWith("{")) throw new IOException("unexpected_school_page");
            return new JSONObject(text);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** A 200 with code != 0 means the session or the call was rejected: never treat it as data. */
    static JSONObject requireOk(JSONObject payload, String where) throws IOException {
        if(!payload.has("code")||!String.valueOf(payload.opt("code")).matches("-?\\d+"))throw new IOException("invalid_"+where+"_response");
        String code = String.valueOf(payload.opt("code"));
        if (!"0".equals(code)) throw new IOException(where + "_code_" + code);
        return payload;
    }

    /** True only when the platform recognises our session for write operations. */
    static boolean loggedIn(Context ctx) throws IOException, JSONException {
        return validCookie(cookie(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)));
    }
    static boolean validCookie(String value) throws IOException, JSONException {
        JSONObject payload = requireOk(postWithCookie("index", new JSONObject(), value), "index");
        JSONObject extend = payload.optJSONObject("extend");
        if (extend == null || GrabPolicy.enrolled(extend.opt("login")) == null) throw new IOException("invalid_index_response");
        return Boolean.TRUE.equals(GrabPolicy.enrolled(extend.opt("login")));
    }
    static boolean isSessionError(String message) {
        return "session_expired".equals(message) || "no_session".equals(message) || "not_json_login_page".equals(message);
    }

    static JSONObject home(Context ctx) throws IOException, JSONException {
        return requireOk(post(ctx, "home", new JSONObject()), "home");
    }

    static JSONObject search(Context ctx, String status, int page, int limit) throws IOException, JSONException {
        JSONObject form = new JSONObject();
        form.put("s0", ""); form.put("s1", status); form.put("s2", ""); form.put("s3", "1");
        form.put("page", String.valueOf(page)); form.put("limit", String.valueOf(limit));
        return requireOk(post(ctx, "search", form), "search");
    }

    static JSONObject detail(Context ctx, String hdId) throws IOException, JSONException {
        JSONObject form = new JSONObject(); form.put("hdId", hdId);
        return requireOk(post(ctx, "detail", form), "detail");
    }

    static JSONObject enroll(Context ctx, String hdId) throws IOException, JSONException {
        JSONObject form = new JSONObject(); form.put("hdId", hdId);
        return post(ctx, "bm", form);
    }

    static JSONObject cancel(Context ctx, String hdId) throws IOException, JSONException {
        JSONObject form = new JSONObject(); form.put("hdId", hdId);
        return post(ctx, "qxbm", form);
    }
}
