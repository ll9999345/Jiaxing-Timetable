package cn.local.jxda.assistant;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;

/** Pure local text rules. A positive button is never proof of eligibility. */
public final class Rules {
    static final String DATE="(?:\\d{4}|\\d{2})[/-]\\d{1,2}[/-]\\d{1,2}\\s+\\d{1,2}:\\d{2}";
    static final Pattern WINDOW=Pattern.compile("报名时间\\s*[:：]?\\s*("+DATE+")\\s*-\\s*("+DATE+")\\s*活动时间\\s*[:：]?\\s*("+DATE+")\\s*-\\s*("+DATE+")");
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("uuuu/M/d H:mm").withResolverStyle(java.time.format.ResolverStyle.STRICT);
    public static class Item {
        public String title, summary, key, state;
        Item(String t,String s,String k,String st){title=t;summary=s;key=k;state=st;}
    }
    public static LocalDateTime date(String value){
        String s=value.trim().replace('-','/');
        if(s.indexOf('/')==2)s="20"+s;
        return LocalDateTime.parse(s,FORMAT);
    }
    public static List<Item> analyze(String text,String college,int grade,LocalDateTime now){
        List<Item> items=new ArrayList<>();
        if(text.matches("(?s).*(验证码|请重新登录|操作频繁|排队中).*")){
            items.add(new Item("需要你操作","遇到验证、会话失效或平台限制，已暂停识别；请正常处理。","pause","paused"));return items;
        }
        Matcher matcher=WINDOW.matcher(text);
        int previousEnd=0;
        while(matcher.find() && items.size()<30){
            String prefix=text.substring(previousEnd,matcher.start()).trim();
            String[] lines=prefix.split("\\n+");
            String title=lines.length>=2?lines[lines.length-2].trim():"未识别活动标题";
            String location=lines.length>=2?lines[lines.length-1].trim():"地点未读取";
            if(title.length()>160)title=title.substring(0,160);
            String key=title+"|"+matcher.group(3)+"|"+matcher.group(4);
            int next=text.indexOf("报名时间",matcher.end());
            String badges=text.substring(matcher.end(),next<0?text.length():next);
            String state,reason;
            try{
                LocalDateTime open=date(matcher.group(1)),close=date(matcher.group(2));
                LocalDateTime start=date(matcher.group(3)),end=date(matcher.group(4));
                if(!open.isBefore(close)||!start.isBefore(end)||close.isAfter(end)){
                    state="invalid";reason="日期异常，不能自动处理";
                }else if(badges.matches("(?s)^\\s*(?:招募中\\s*)?已报名.*")){
                    state="registered";reason="页面显示已报名，跳过重复报名";
                }else if(badges.matches("(?s)^\\s*(?:(?:招募中|已结束)\\s*)?已招满.*")){
                    state="full";reason="页面显示已招满，不能自动报名";
                }else if(now.isAfter(close)||now.equals(close)){
                    state="closed";reason="报名已结束";
                }else if(now.isBefore(open)){
                    state="waiting";reason="尚未开放；开放时间 "+open.format(FORMAT);
                }else{
                    state="review";reason="正在报名窗口内；列表不能证明学院、年级、费用及附加资格，请打开详情核查";
                }
                items.add(new Item(title,reason+"\n报名："+open.format(FORMAT)+" — "+close.format(FORMAT)+"\n活动："+start.format(FORMAT)+" — "+end.format(FORMAT)+"\n地点："+location,key,state));
            }catch(RuntimeException e){items.add(new Item(title,"日期缺失或无效，需人工核查",key,"invalid"));}
            previousEnd=matcher.end();
        }
        if(items.isEmpty() && text.contains("报名人数")){
            List<String> reasons=new ArrayList<>();
            String detailTitle="当前详情核查";
            int category=text.indexOf("活动分类");
            if(category>0){String[] heading=text.substring(0,category).trim().split("\\n+");String candidate=heading[heading.length-1].trim();if(!candidate.isEmpty()&&candidate.length()<=160)detailTitle=candidate;}
            Matcher capacity=Pattern.compile("报名人数\\s*[:：]?\\s*(\\d+)\\s*/\\s*(\\d+)").matcher(text);
            if(capacity.find()){
                try{int used=Integer.parseInt(capacity.group(1)),total=Integer.parseInt(capacity.group(2));
                    reasons.add(total>0&&used<=total?"报名人数："+used+"/"+total+"；页面余量："+(total-used):"名额字段异常，不能判定余量");
                }catch(NumberFormatException e){reasons.add("名额字段异常，不能判定余量");}
            }else reasons.add("名额未读取");
            String start=field(text,"活动开始","活动结束"),end=field(text,"活动结束","活动地点");
            if(start!=null&&end!=null){try{LocalDateTime a=date(start),b=date(end);reasons.add(a.isBefore(b)?"活动："+a.format(FORMAT)+" — "+b.format(FORMAT):"活动日期倒置，不能自动处理");}catch(RuntimeException e){reasons.add("活动日期不完整，需人工核查");}}
            else reasons.add("活动时间未完整读取");
            String place=field(text,"活动地点","主办组织");if(place!=null&&!place.isEmpty())reasons.add("地点："+place);
            String colleges=field(text,"限制学院","限制年级");
            String grades=field(text,"限制年级","有无积分");
            if(colleges==null)reasons.add("学院资格未读取");
            else if(!colleges.equals("不限") && !Arrays.asList(colleges.split("[,，、;；\\s]+",-1)).contains(college))reasons.add("学院范围不包含 "+college);
            else reasons.add("学院字段匹配 "+college);
            if(grades==null)reasons.add("年级资格未读取");
            else if(!grades.equals("不限")&&!Pattern.compile("(?<!\\d)"+grade+"(?!\\d)").matcher(grades).find())reasons.add("年级范围不包含 "+grade);
            else reasons.add("年级字段匹配 "+grade);
            if(text.contains("扫码")||text.contains("入群")||text.contains("填表"))reasons.add("存在额外手续，需人工处理");
            Matcher money=Pattern.compile("(?:活动费用|报名费用|费用)\\s*[:：]\\s*(\\d+(?:\\.\\d+)?)\\s*元").matcher(text);
            if(money.find()&&Double.parseDouble(money.group(1))>0)reasons.add("收费活动排除");
            else if(!Pattern.compile("(?:活动费用|报名费用|费用)\\s*[:：]\\s*(?:免费|0元)").matcher(text).find())reasons.add("未明确免费，费用待核查");
            if(text.contains("只能")&&text.contains("积分"))reasons.add("可能存在重复积分限制，请核对已参加活动");
            if(text.contains("黑名单")||text.matches("(?s).*取消.{0,8}(下次|下一次)活动报名资格.*")||text.contains("缺席扣分"))
                reasons.add("发现明确缺席处罚或报名资格限制，不能自动放行；需核对具体条款");
            reasons.add("退报和缺席规则、完整资格及已有报名尚未核实；本版不报名");
            items.add(new Item(detailTitle,String.join("\n",reasons),"detail|"+detailTitle+"|"+start+"|"+end,"detail"));
        }
        return items;
    }
    static String field(String text,String label,String next){
        Matcher m=Pattern.compile(label+"\\s*[:：]?\\s*(.*?)(?="+next+")",Pattern.DOTALL).matcher(text);
        return m.find()?m.group(1).trim():null;
    }
}
