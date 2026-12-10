package cn.local.zfjw.schedule;

import org.json.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;
import java.math.BigInteger;
import java.security.*;
import java.security.spec.RSAPublicKeySpec;
import javax.crypto.Cipher;

/** Pure protocol normalization; can be tested without Android or a student account. */
public final class JwParser {
    public static String text(JSONObject row,String... keys){for(String k:keys){Object v=row.opt(k);if(v!=null&&v!=JSONObject.NULL&&!v.toString().trim().isEmpty())return v.toString().trim();}return "";}
    static double number(String value){try{double n=Double.parseDouble(value);return Double.isFinite(n)?n:0;}catch(Exception e){return 0;}}
    static double round(double n,int places){double power=Math.pow(10,places);return Math.round(n*power)/power;}
    public static JSONObject term(String year,String code)throws JSONException {
        int y=Integer.parseInt(year);if(y<2000||y>2100||!Arrays.asList("3","12","16").contains(code))throw new JSONException("term_invalid");
        return new JSONObject().put("xnm",year).put("xqm",code).put("label",year+"-"+(y+1)+" 学年 "+("3".equals(code)?"第一学期":"12".equals(code)?"第二学期":"第三学期（短学期）"));
    }
    public static JSONObject currentTerm(LocalDate date)throws JSONException {int y=date.getMonthValue()>=9?date.getYear():date.getYear()-1;int month=date.getMonthValue();return term(""+y,month>=9||month<=1?"3":month<=6?"12":"16");}
    public static JSONArray weeks(String text)throws JSONException {
        TreeSet<Integer> out=new TreeSet<>();if(text.trim().isEmpty())return new JSONArray();
        for(String part:text.split("[,，;；、]")){
            Matcher m=Pattern.compile("\\d+").matcher(part);if(!m.find())throw new JSONException("weeks_invalid");int start=Integer.parseInt(m.group()),end=m.find()?Integer.parseInt(m.group()):start;
            if(start<1||end<start||end>60)throw new JSONException("weeks_invalid");
            for(int i=start;i<=end;i++)if((!part.contains("单")||i%2==1)&&(!part.contains("双")||i%2==0))out.add(i);
        }
        return new JSONArray(out);
    }
    public static JSONObject course(JSONObject row)throws JSONException {
        String day=text(row,"xqj");int weekday=day.matches("[1-7]")?Integer.parseInt(day):0;
        if(weekday==0)for(int i=0;i<7;i++)if(day.contains("一二三四五六日".substring(i,i+1)))weekday=i+1;
        if(day.contains("天"))weekday=7;
        Matcher m=Pattern.compile("\\d+").matcher(text(row,"jcs","jc"));if(!m.find())throw new JSONException("periods_invalid");int start=Integer.parseInt(m.group()),end=m.find()?Integer.parseInt(m.group()):start;
        if(weekday<1||start<1||end<start||end>30||text(row,"kcmc").isEmpty())throw new JSONException("course_invalid");
        return new JSONObject().put("name",text(row,"kcmc")).put("code",text(row,"kch","kch_id")).put("teacher",text(row,"xm","jsxm"))
            .put("weekday",weekday).put("periods",new JSONArray().put(start).put(end)).put("location",text(row,"cdmc")).put("weeks",weeks(text(row,"zcd"))).put("credit",number(text(row,"xf")));
    }
    public static JSONObject grade(JSONObject row)throws JSONException {
        JSONObject term=term(text(row,"xnm"),text(row,"xqm"));String score=text(row,"cj","bfzcj","zpcj"),numeric=text(row,"bfzcj");if(numeric.isEmpty())numeric=score;
        Object scoreNum=JSONObject.NULL;try{double value=Double.parseDouble(numeric);if(Double.isFinite(value))scoreNum=value;}catch(Exception ignored){}
        return new JSONObject().put("term",term.getString("label")).put("name",text(row,"kcmc")).put("code",text(row,"kch","kch_id"))
            .put("teacher",text(row,"jsxm","xm")).put("credit",number(text(row,"xf"))).put("gpa",number(text(row,"jd")))
            .put("score",score).put("score_num",scoreNum).put("nature",text(row,"kcxzmc","kclbmc")).put("department",text(row,"kkbmmc")).put("exam_type",text(row,"khfsmc","ksfs"));
    }
    /** School-provided bell times; never substitute another school's schedule. */
    public static JSONArray timeSlots(JSONArray raw,JSONArray courses)throws JSONException {
        TreeMap<Integer,JSONObject> slots=new TreeMap<>();
        for(int i=0;i<raw.length();i++){
            JSONObject r=raw.getJSONObject(i);String value=text(r,"jcmc","jc").replaceAll("[^0-9]","");
            int number;try{number=Integer.parseInt(value);}catch(Exception e){throw new JSONException("slot_number_invalid");}
            String start=text(r,"qssj"),end=text(r,"jssj");
            try{start=LocalTime.parse(start.length()==4?"0"+start:start).toString();end=LocalTime.parse(end.length()==4?"0"+end:end).toString();}catch(Exception e){throw new JSONException("slot_time_invalid");}
            if(number<1||number>40||slots.containsKey(number)||start.compareTo(end)>=0)throw new JSONException("slot_invalid");
            slots.put(number,new JSONObject().put("number",number).put("startTime",start).put("endTime",end));
        }
        if(slots.isEmpty())throw new JSONException("slots_missing");
        for(int i=1;i<=slots.size();i++)if(!slots.containsKey(i))throw new JSONException("slots_incomplete");
        for(int i=0;i<courses.length();i++)if(courses.getJSONObject(i).getJSONArray("periods").getInt(1)>slots.size())throw new JSONException("slots_do_not_cover_courses");
        return new JSONArray(slots.values());
    }
    public static JSONObject stats(JSONArray rows)throws JSONException {
        double credits=0,weighted=0,total=0;int numeric=0,failed=0;
        for(int i=0;i<rows.length();i++){JSONObject g=rows.getJSONObject(i);double c=g.optDouble("credit",0);credits+=c;weighted+=c*g.optDouble("gpa",0);if(!g.isNull("score_num")){double n=g.getDouble("score_num");numeric++;total+=n;if(n<60)failed++;}}
        return new JSONObject().put("courses",rows.length()).put("credits",round(credits,2)).put("gpa",credits>0?round(weighted/credits,3):0).put("average",numeric>0?round(total/numeric,2):0).put("failed",failed);
    }
    public static JSONObject grades(JSONArray raw)throws JSONException {
        JSONArray rows=new JSONArray(),terms=new JSONArray();Map<String,JSONArray> groups=new TreeMap<>();
        for(int i=0;i<raw.length();i++){JSONObject g=grade(raw.getJSONObject(i));rows.put(g);String name=g.getString("term");groups.computeIfAbsent(name,k->new JSONArray()).put(g);}
        for(Map.Entry<String,JSONArray> e:groups.entrySet())terms.put(stats(e.getValue()).put("term",e.getKey()));
        return new JSONObject().put("grades",rows).put("count",rows.length()).put("stats",stats(rows)).put("by_term",terms).put("updated_at",System.currentTimeMillis()/1000);
    }
    public static JSONObject exam(JSONObject r)throws JSONException {return new JSONObject().put("name",text(r,"kcmc")).put("time",text(r,"kssj","ksrq")).put("location",text(r,"cdmc","jxdd")).put("seat",text(r,"zwh","zwxh")).put("mode",text(r,"ksfsmc","khlxmc"));}
    public static String encrypt(String password,String modulus,String exponent)throws Exception {
        BigInteger n=new BigInteger(1,Base64.getDecoder().decode(modulus)),e=new BigInteger(1,Base64.getDecoder().decode(exponent));
        if(n.bitLength()<1024||n.bitLength()>8192)throw new GeneralSecurityException("invalid_key");
        Cipher c=Cipher.getInstance("RSA/ECB/PKCS1Padding");c.init(Cipher.ENCRYPT_MODE,KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n,e)));
        byte[] encrypted=c.doFinal(password.getBytes(java.nio.charset.StandardCharsets.UTF_8));int first=0;while(first<encrypted.length-1&&encrypted[first]==0)first++;
        // jsbn emits even-length unpadded hex, then hex2b64; remove leading zero bytes.
        return Base64.getEncoder().encodeToString(Arrays.copyOfRange(encrypted,first,encrypted.length));
    }
}
