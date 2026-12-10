package cn.local.jxda.assistant;
public final class OcrGateTest {
    static int n=0;
    static void check(boolean ok){n++;if(!ok)throw new AssertionError("OCR gate "+n);}
    public static void main(String[] args){
        check(OcrGate.webWindow("com.tencent.mm","com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI"));
        check(!OcrGate.webWindow("com.tencent.mm","com.tencent.mm.ui.chatting.variants.ChattingMainUI"));
        check(!OcrGate.webWindow("com.tencent.mm","com.tencent.mm.ui.LauncherUI"));
        check(!OcrGate.webWindow("other","com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI"));
        check(!OcrGate.webWindow(null,null));
        check(OcrGate.header("嘉兴大学第二课堂\ntwdekt.zjxu.edu.cn\n"));
        check(OcrGate.header("嘉兴大学 第 二课堂\ntwdekt.zjxu.edu.cn"));
        check(!OcrGate.header("嘉兴大学第二课堂"));
        check(!OcrGate.header("twdekt.zjxu.edu.cn"));
        check(!OcrGate.header("嘉兴大学第二课堂\ntwdekt.zjxu.edu.cn.example.com"));
        check(!OcrGate.header("转发嘉兴大学第二课堂\ntwdekt.zjxu.edu.cn"));
        check(!OcrGate.header("嘉兴大学第二课堂\ntwdekt.zjxu.edu.com"));
        check(!OcrGate.header(null));
        check(OcrGate.normalize("报名 时间：26 / 10 / 25 12 : 30 — 26/10/25 13:00").equals("报名时间:26/10/25 12:30 - 26/10/25 13:00"));
        check(OcrGate.normalize("2O/1O/25").equals("2O/1O/25"));
        System.out.println("OCR privacy/normalization assertions passed: "+n);
    }
}
