package cn.local.jxda.assistant;
public final class GrabPolicyTest {
    static int checks;
    static void check(boolean value) { checks++; if (!value) throw new AssertionError("Check " + checks); }
    public static void main(String[] args) {
        check(GrabPolicy.eligible("省身学院,医学院", "2024, 2025", "省身学院", "2025", 1, true, "学术", "学术,志愿"));
        check(GrabPolicy.eligible("不限", "不限", "省身学院", "2025", 1, true, "", ""));
        check(!GrabPolicy.eligible("不限", "2024", "省身学院", "2025", 1, true, "", ""));
        check(!GrabPolicy.eligible("医学院", "不限", "省身学院", "2025", 1, true, "", ""));
        check(!GrabPolicy.eligible("省身学院分院", "不限", "省身学院", "2025", 1, true, "", ""));
        for (double credit : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) check(!GrabPolicy.eligible("", "", "学院", "2025", credit, true, "", ""));
        check(GrabPolicy.eligible("", "", "学院", "2025", 0, false, "", ""));
        check(!GrabPolicy.eligible("", "", "学院", "2025", 1, true, "体育", "学术"));
        check(GrabPolicy.matches("医学 Lecture", "医疗，lecture")); check(!GrabPolicy.matches("医学讲座", ""));
        check(Boolean.FALSE.equals(GrabPolicy.enrolled("0"))); check(Boolean.FALSE.equals(GrabPolicy.enrolled(false)));
        check(Boolean.TRUE.equals(GrabPolicy.enrolled(1))); check(GrabPolicy.enrolled("unknown") == null); check(GrabPolicy.enrolled(null) == null);
        check(GrabPolicy.backoff(1, 60000, 300000)==60000);check(GrabPolicy.backoff(2,60000,300000)==120000);
        check(GrabPolicy.backoff(100,60000,300000)==300000);
        check(GrabPolicy.parseTime("2026-11-02T09:00:00+08:00")==GrabPolicy.parseTime("2026-11-02 09:00:00"));
        check(GrabPolicy.parseTime("invalid")==0);
        check(GrabPolicy.feeNeedsReview("报名费20元"));
        check(!GrabPolicy.feeNeedsReview("活动免费，不收取任何费用"));
        check(!GrabPolicy.feeNeedsReview("报名费：0元"));
        check(GrabPolicy.feeNeedsReview("交通自费"));
        check(GrabPolicy.requirements("扫码进群并填写问卷，否则无效").contains("问卷"));
        check(GrabPolicy.requirements("主题教育0.5").isEmpty());
        check(GrabPolicy.failureDelay(1,false)==5000);
        check(GrabPolicy.failureDelay(20,false)==60000);
        check(GrabPolicy.failureDelay(1,true)==60000);
        check(GrabPolicy.failureDelay(20,true)==900000);
        System.out.println("GrabPolicyTest: " + checks + " assertions passed");
    }
}
