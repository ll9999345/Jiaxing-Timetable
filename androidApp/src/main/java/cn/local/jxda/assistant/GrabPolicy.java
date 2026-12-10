package cn.local.jxda.assistant;

import java.time.*;
import java.util.*;

/** Pure decisions shared by every discovery route; no network or Android state. */
final class GrabPolicy {
    static final long SESSION_CHECK_MS = 6 * 3600_000L;

    static Set<String> tokens(String value) {
        Set<String> out = new LinkedHashSet<>();
        if (value != null) for (String part : value.split("[,，;；\\n]")) {
            String token = part.trim();
            if (!token.isEmpty()) out.add(token);
        }
        return out;
    }

    static boolean eligible(String colleges, String grades, String college, String grade,
                            double credit, boolean positiveOnly, String category, String categories) {
        if (colleges != null && !colleges.isEmpty() && !colleges.contains("不限")
                && !tokens(colleges).contains(college.trim())) return false;
        if (grades != null && !grades.isEmpty() && !grades.contains("不限")
                && !tokens(grades).contains(grade.trim())) return false;
        if (positiveOnly && (!Double.isFinite(credit) || credit <= 0)) return false;
        Set<String> allowed = tokens(categories);
        return allowed.isEmpty() || allowed.contains(category == null ? "" : category.trim());
    }

    static boolean matches(String title, String keywords) {
        String normalized = title == null ? "" : title.toLowerCase(Locale.ROOT);
        for (String word : tokens(keywords))
            if (normalized.contains(word.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    static Boolean enrolled(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        if ("true".equalsIgnoreCase(s) || "1".equals(s)) return true;
        if ("false".equalsIgnoreCase(s) || "0".equals(s)) return false;
        return null;
    }

    static long backoff(int failures, long base, long cap) {
        long result = base;
        for (int i = 1; i < failures && result < cap; i++) result = Math.min(cap, result * 2);
        return Math.min(cap, result);
    }

    static long count(Object value) {
        try {
            double number = Double.parseDouble(String.valueOf(value));
            return Double.isFinite(number) && number >= 0 && number == Math.floor(number) ? (long)number : -1;
        } catch (RuntimeException invalid) { return -1; }
    }

    static String plain(String value) {
        return value == null ? "" : value.replaceAll("(?is)<[^>]+>"," ")
                .replace("&nbsp;"," ").replace("&amp;","&").replaceAll("\\s+"," ").trim();
    }
    static boolean feeNeedsReview(String description) {
        String s=plain(description).replaceAll("不(?:需|用)?(?:收取|缴纳|支付|收)?(?:任何)?(?:报名费|活动费|费用|费)","")
                .replaceAll("免费|免收.{0,5}费用|(?:报名费|活动费|费用|收费)[:： ]*0(?:\\.0+)?元","");
        return java.util.regex.Pattern.compile("报名费|活动费|缴费|付费|自费|收取.{0,8}费用|(?:费用|收费|缴纳|支付|交纳|收取|需交).{0,12}[1-9][0-9]*(?:\\.[0-9]+)?元").matcher(s).find();
    }
    static String requirements(String description) {
        String s=plain(description);
        if(!java.util.regex.Pattern.compile("扫码|扫描|进群|入群|问卷|报名表|面试|审核|自备").matcher(s).find())return "";
        return s.length()>700?s.substring(0,700)+"…请查看活动详情":s;
    }
    static long failureDelay(int failures,boolean rateLimited) {
        return rateLimited?backoff(failures,60_000,900_000):backoff(failures,5_000,60_000);
    }

    static long parseTime(String text) {
        if (text == null || text.trim().isEmpty()) return 0;
        try { return OffsetDateTime.parse(text).toInstant().toEpochMilli(); }
        catch (RuntimeException ignored) { }
        try { return LocalDateTime.parse(text.replace(' ', 'T')).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli(); }
        catch (RuntimeException ignored) { return 0; }
    }
}
