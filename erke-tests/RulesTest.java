package cn.local.jxda.assistant;
import java.time.*;
import java.util.*;
public final class RulesTest {
    static int count=0;
    static void check(boolean result){count++;if(!result)throw new AssertionError("check "+count);}
    static String event(String a,String b,String c,String d,String badge){return "模拟讲座\n教学楼\n报名时间："+a+" - "+b+"\n活动时间："+c+" - "+d+"\n"+badge;}
    public static void main(String[] args)throws Exception{
        LocalDateTime now=LocalDateTime.of(2026,10,23,12,0);
        String normal=event("26/10/23 08:00","26/10/24 09:00","26/10/24 10:00","26/10/24 11:00","招募中");
        List<Rules.Item> a=Rules.analyze(normal,"省身学院",2025,now);
        check(a.size()==1);check(a.get(0).state.equals("review"));check(a.get(0).title.equals("模拟讲座"));
        check(Rules.analyze(normal+"\n另一讲座\n体育馆\n报名时间：26/10/23 08:00 - 26/10/24 09:00\n活动时间：26/10/24 10:00 - 26/10/24 11:00\n招募中","省身学院",2025,now).size()==2);
        check(Rules.analyze(normal.replace("招募中","已报名"),"省身学院",2025,now).get(0).state.equals("registered"));
        check(Rules.analyze(normal,"省身学院",2025,now.minusDays(1)).get(0).state.equals("waiting"));
        check(Rules.analyze(normal,"省身学院",2025,now.plusDays(2)).get(0).state.equals("closed"));
        check(Rules.analyze(normal.replace("26/10/24 11:00","25/10/24 11:00"),"省身学院",2025,now).get(0).state.equals("invalid"));
        check(Rules.analyze(normal.replace("26/10/24 11:00","26/02/30 11:00"),"省身学院",2025,now).get(0).state.equals("invalid"));
        check(Rules.analyze("验证码","省身学院",2025,now).get(0).state.equals("paused"));
        check(Rules.analyze("页面缺少字段","省身学院",2025,now).isEmpty());
        String detail="报名人数 10/30\n限制学院 不限\n限制年级 2025,2024\n有无积分 有\n费用：20元\n活动简介 扫码入群";
        String s=Rules.analyze(detail,"省身学院",2025,now).get(0).summary;
        check(s.contains("学院字段匹配"));check(s.contains("年级字段匹配"));check(s.contains("收费活动排除"));check(s.contains("额外手续"));check(s.contains("本版不报名"));
        s=Rules.analyze(detail.replace("2025,2024","2024"),"省身学院",2025,now).get(0).summary;check(s.contains("年级范围不包含"));
        s=Rules.analyze(detail.replace("不限","其他学院"),"省身学院",2025,now).get(0).summary;check(s.contains("学院范围不包含"));
        String home=new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("tests/homepage_fixture.txt")),java.nio.charset.StandardCharsets.UTF_8);
        List<Rules.Item> h=Rules.analyze(home,"省身学院",2025,now);
        check(h.size()==3);check(h.get(0).state.equals("invalid"));check(h.get(1).state.equals("full"));check(h.get(2).state.equals("review"));
        check(!h.get(0).key.equals(h.get(1).key));
        check(Rules.analyze(normal.replace("招募中","已招满"),"省身学院",2025,now).get(0).state.equals("full"));
        ReadGate gate=new ReadGate();
        check(gate.onEvent(0)==1000);check(gate.onEvent(500)==-1);check(gate.onEvent(900)==-1);
        gate.begin(1000);check(gate.onEvent(1200)==14800);check(gate.onEvent(15000)==-1);
        gate.begin(16000);check(gate.onEvent(30000)==1000);gate.cancel();check(gate.onEvent(30000)==1000);
        check(a.get(0).summary.contains("地点：教学楼"));check(a.get(0).summary.contains("报名：2026/10/23 8:00"));
        String full="报名人数：10/30\n报名还未开始\n模拟文化活动\n活动分类\n劳动素质\n活动开始\n2026-10-29 13:30\n活动结束\n2026-10-29 15:30\n活动地点\n活动中心\n主办组织\n模拟组织\n限制学院\n不限\n限制年级\n不限\n有无积分\n有";
        Rules.Item d=Rules.analyze(full,"省身学院",2025,now).get(0);
        check(d.title.equals("模拟文化活动"));check(d.summary.contains("页面余量：20"));check(d.summary.contains("地点：活动中心"));check(d.summary.contains("2026/10/29 13:30"));
        check(Rules.analyze(full.replace("10/30","40/30"),"省身学院",2025,now).get(0).summary.contains("名额字段异常"));
        check(Rules.analyze(full.replace("2026-10-29 15:30","2025-10-29 15:30"),"省身学院",2025,now).get(0).summary.contains("日期倒置"));
        check(Rules.field("活动地点\n活动中心\n未知后续字段","活动地点","主办组织")==null);
        check(Rules.analyze(full+"\n无故缺席会被拉入黑名单，取消下次活动报名资格。","省身学院",2025,now).get(0).summary.contains("明确缺席处罚"));
        System.out.println("Android pure-rule checks passed: "+count);
    }
}
