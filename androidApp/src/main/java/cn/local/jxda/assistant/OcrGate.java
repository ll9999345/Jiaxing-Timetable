package cn.local.jxda.assistant;

/** Pure, fail-closed policy. OCR is evidence to review, never eligibility proof. */
public final class OcrGate {
    public static boolean webWindow(String pkg,String window){
        return "com.tencent.mm".equals(pkg)&&("com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI".equals(window)
            ||"com.tencent.mm.plugin.webview.ui.tools.WebViewUI".equals(window));
    }
    public static boolean header(String text){
        if(text==null)return false;
        boolean title=false,domain=false;
        for(String line:text.split("\\n")){
            String s=line.replaceAll("\\s+","");
            if(s.equals("嘉兴大学第二课堂"))title=true;
            if(s.equalsIgnoreCase("twdekt.zjxu.edu.cn"))domain=true;
        }
        return title&&domain;
    }
    public static String normalize(String text){
        return text.replace('\u2014','-').replace('\u2013','-').replace('\uFF1A',':')
            .replaceAll("(?<=\\d)\\s*/\\s*(?=\\d)","/")
            .replaceAll("(?<=\\d)\\s*:\\s*(?=\\d)",":")
            .replaceAll("(?<=[\\p{IsHan}]) +(?=[\\p{IsHan}])","");
    }
}
