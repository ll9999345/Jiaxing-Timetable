package cn.local.jxda.assistant;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Publish one message to an ntfy topic (no account, no real-name). */
public final class Ntfy {
    static final String SERVER = "https://ntfy.sh";

    static boolean publish(String topic, String title, String message) {
        if (topic == null || topic.trim().isEmpty()) return false;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(SERVER).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            String body = new org.json.JSONObject()
                    .put("topic", topic.trim())
                    .put("title", title)
                    .put("message", message)
                    .put("priority", 4)
                    .put("tags", new org.json.JSONArray().put("bell"))
                    .toString();
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(payload.length);
            OutputStream out = connection.getOutputStream();
            out.write(payload);
            out.close();
            return connection.getResponseCode() == 200;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
