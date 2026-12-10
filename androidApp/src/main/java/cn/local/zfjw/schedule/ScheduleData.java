package cn.local.zfjw.schedule;
import org.json.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Calendar math is independent of refresh state, so yesterday's cache still rolls forward. */
public final class ScheduleData {
    public static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    // Preserves the timetable settings already chosen by this user; not an official campus-wide schedule.
    public static final String[] PERIODS={"08:00-08:40","08:45-09:25","09:45-10:25","10:30-11:10","11:15-11:55","13:30-14:10","14:15-14:55","15:15-15:55","16:00-16:40","16:45-17:25","18:30-19:10","19:15-19:55","20:00-20:40","21:45-22:25","21:55-22:35","22:05-22:45","22:15-22:55","22:25-23:05","22:35-23:15"};
    public static LocalDate today(){return LocalDate.now(ZONE);}
    public static LocalDate monday(JSONObject anchor,String override){
        try{LocalDate explicit=LocalDate.parse(override);if(explicit.getDayOfWeek()==DayOfWeek.MONDAY)return explicit;}catch(Exception ignored){}
        try{LocalDate date=LocalDate.parse(anchor.getString("date"));int week=anchor.getInt("week");return date.minusDays(date.getDayOfWeek().getValue()-1).minusWeeks(week-1);}catch(Exception ignored){return null;}
    }
    public static int week(LocalDate first,LocalDate day){return first==null?0:(int)Math.floorDiv(ChronoUnit.DAYS.between(first,day),7)+1;}
    public static boolean valid(JSONObject c){JSONArray p=c.optJSONArray("periods");return c.optInt("weekday")>=1&&c.optInt("weekday")<=7&&p!=null&&p.length()==2&&p.optInt(0)>=1&&p.optInt(1)>=p.optInt(0)&&p.optInt(1)<=30&&!c.optString("name").isEmpty();}
    public static boolean inWeek(JSONObject c,int week){if(week<1)return false;JSONArray weeks=c.optJSONArray("weeks");if(weeks==null)return false;if(weeks.length()==0)return true;for(int i=0;i<weeks.length();i++)if(weeks.optInt(i)==week)return true;return false;}
    public static List<JSONObject> courses(JSONObject schedule,int week,int day){List<JSONObject> out=new ArrayList<>();JSONArray cs=schedule.optJSONArray("courses");if(cs==null)return out;for(int i=0;i<cs.length();i++){JSONObject c=cs.optJSONObject(i);if(c!=null&&valid(c)&&inWeek(c,week)&&(day==0||c.optInt("weekday")==day))out.add(c);}out.sort(Comparator.comparingInt(c->c.optJSONArray("periods").optInt(0)));return out;}
    public static int maxPeriod(JSONObject s){int n=13;JSONArray cs=s.optJSONArray("courses");if(cs!=null)for(int i=0;i<cs.length();i++){JSONObject c=cs.optJSONObject(i);if(c!=null&&valid(c))n=Math.max(n,c.optJSONArray("periods").optInt(1));}return n;}
    public static int maxWeek(JSONObject s){int n=20;JSONArray cs=s.optJSONArray("courses");if(cs!=null)for(int i=0;i<cs.length();i++){JSONObject c=cs.optJSONObject(i);JSONArray w=c==null?null:c.optJSONArray("weeks");if(w!=null)for(int j=0;j<w.length();j++)n=Math.max(n,Math.min(60,w.optInt(j)));}return n;}
    public static String periodTime(int n){return n>=1&&n<=PERIODS.length?PERIODS[n-1]:"";}
    public static String span(JSONObject c){JSONArray p=c.optJSONArray("periods");if(p==null)return "节次待核对";int a=p.optInt(0),b=p.optInt(1);String start=periodTime(a),end=periodTime(b);return "第 "+a+"–"+b+" 节"+(start.isEmpty()||end.isEmpty()?"":" · "+start.substring(0,5)+"–"+end.substring(6));}
    public static String weeks(JSONObject c){JSONArray w=c.optJSONArray("weeks");if(w==null)return "周次待核对";if(w.length()==0)return "每周";StringJoiner j=new StringJoiner("、");for(int i=0;i<w.length();i++)j.add(String.valueOf(w.optInt(i)));return "第 "+j+" 周";}
    public static void validate(String key,JSONObject d)throws JSONException {
        String array=key.equals("schedule")?"courses":key.equals("notices")?"items":key.equals("grades")?"grades":key.equals("exams")?"exams":null;
        if(array!=null&&d.optJSONArray(array)==null)throw new JSONException("missing array");
        if(key.equals("schedule")){JSONArray cs=d.getJSONArray("courses");for(int i=0;i<cs.length();i++)if(!valid(cs.getJSONObject(i)))throw new JSONException("invalid course");if(d.optJSONObject("term")==null)throw new JSONException("missing term");}
        if(key.equals("today")&&(!d.has("week")||!d.has("date")))throw new JSONException("missing calendar");
        if(key.equals("gpa")&&(!d.has("gpa")||!d.has("credits")||!d.has("courses")))throw new JSONException("missing grades");
    }
    public static final class Slot {final JSONObject course;final int start,end;int lane,lanes;Slot(JSONObject c){course=c;start=c.optJSONArray("periods").optInt(0);end=c.optJSONArray("periods").optInt(1);}}
    public static List<Slot> layout(List<JSONObject> courses){
        List<Slot> slots=new ArrayList<>();for(JSONObject c:courses)slots.add(new Slot(c));slots.sort(Comparator.comparingInt(s->s.start));
        for(int i=0;i<slots.size();){int j=i,end=slots.get(i).end;while(j+1<slots.size()&&slots.get(j+1).start<=end){j++;end=Math.max(end,slots.get(j).end);}List<Integer> ends=new ArrayList<>();
            for(int k=i;k<=j;k++){Slot s=slots.get(k);int lane=0;while(lane<ends.size()&&ends.get(lane)>=s.start)lane++;if(lane==ends.size())ends.add(s.end);else ends.set(lane,s.end);s.lane=lane;}
            for(int k=i;k<=j;k++)slots.get(k).lanes=ends.size();i=j+1;
        }return slots;
    }
}
