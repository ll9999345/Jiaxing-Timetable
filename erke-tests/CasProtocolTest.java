package cn.local.jxda.assistant;

import java.io.IOException;

public final class CasProtocolTest {
    static int checks;
    static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    // Fixed public test vector. These are the first sixteen hex digits and a rotation.
    static final String HEX="0123456789abcdef";
    static final String KEY=HEX, IV=HEX.substring(10)+HEX.substring(0,10);
    static final String ASCII_CIPHERTEXT="B05B91392155795C33B72EB25431A3B6BA29E31F86BAD4EDC5EB40679CD76B95";
    static final String FORM="<input value='LT-test&amp;x' type='hidden' name='lt'><input name = \"execution\" value=\"e1s1\">";
    static class Fake implements CasProtocol.Portal {
        String page=FORM, scripts="var aes1='"+KEY+"';var akey=\""+IV+"\";", code="aB12", sent="";
        boolean loggedIn, accepted=true, readback=true, networkFailure;
        int captchaCalls, submits, scriptsCalls;
        public String page(){return page;}
        public String cookie(){return "SESSION=qa-only";}
        public boolean valid(String cookie)throws Exception{if(networkFailure)throw new IOException("timeout");return submits==0?loggedIn:readback;}
        public String encryptionScripts(){scriptsCalls++;return scripts;}
        public String captcha(){captchaCalls++;return code;}
        public boolean submit(String form){submits++;sent=form;return accepted;}
    }
    public static void main(String[] args)throws Exception {
        // Expected ciphertexts were generated with the school's public CryptoJS AES script,
        // using only these synthetic inputs and keys (no account credentials).
        check(CasProtocol.encrypt("example-password",KEY,IV).equals(ASCII_CIPHERTEXT),"ASCII CryptoJS vector");
        check(CasProtocol.encrypt("测试密码",KEY,IV).equals("D48DBB828352957581E5FEE3970A7934"),"UTF8 CryptoJS vector");
        check(CasProtocol.encrypt("1234567890abcdef",KEY,IV).equals("E83F7B3044AB0ADC144227924B058357BCE82D8DB9B7DDC24EDE1C141C671E59"),"full-block PKCS7 vector");
        check(CasProtocol.hiddenValue(FORM,"lt").equals("LT-test&x"),"attribute order and HTML entity");
        check(CasProtocol.hiddenValue(FORM,"execution").equals("e1s1"),"quoted execution field");
        check(CasProtocol.hiddenValue(FORM,"missing").isEmpty(),"missing token stays missing");
        check(CasProtocol.scriptValue("var aes1='"+KEY+"';","aes1").equals(KEY),"public encryption key parsing");
        check(CasProtocol.scriptValue("var akey = \""+IV+"\";","akey").equals(IV),"public IV parsing");
        try{CasProtocol.encrypt("synthetic","",IV);throw new AssertionError("plaintext fallback");}catch(IOException e){check("cas_encryption_changed".equals(e.getMessage()),"missing encryption fails closed");}
        Fake p=new Fake();p.loggedIn=true;p.page="<html>Authenticated platform</html>";
        CasProtocol.Result r=CasProtocol.authenticate(p,"","");
        check(r.ok() && r.reason.equals("sso_renewed"),"SSO redirect was mistaken for a missing form");
        check(p.submits==0 && p.captchaCalls==0 && p.scriptsCalls==0,"valid SSO unnecessarily used a password or captcha");
        p=new Fake();r=CasProtocol.authenticate(p,"student+test","example-password");
        check(r.ok() && r.reason.equals("credentials_verified") && p.submits==1,"encrypted credential login flow");
        check(p.sent.contains("password="+ASCII_CIPHERTEXT) && !p.sent.contains("example-password"),"plaintext credential sent");
        check(p.sent.contains("username=student%2Btest") && p.sent.contains("lt=LT-test%26x") && p.sent.contains("veriyCode=aB12"),"form encoding and case preservation");
        p=new Fake();p.code="ambiguous";r=CasProtocol.authenticate(p,"test","synthetic");
        check(!r.ok() && r.reason.equals("captcha_format") && p.submits==0,"bad captcha submitted");
        p=new Fake();p.accepted=false;r=CasProtocol.authenticate(p,"test","synthetic");
        check(!r.ok() && p.submits==1,"rejected credentials retried within one attempt");
        p=new Fake();p.readback=false;r=CasProtocol.authenticate(p,"test","synthetic");
        check(!r.ok() && r.reason.equals("platform_session_rejected"),"redirect without platform verification accepted");
        p=new Fake();r=CasProtocol.authenticate(p,"","");
        check(!r.ok() && r.reason.equals("credentials_missing") && p.submits==0,"missing credentials submitted");
        p=new Fake();p.page="<html>Changed school form</html>";r=CasProtocol.authenticate(p,"test","synthetic");
        check(!r.ok() && r.reason.equals("cas_form_changed") && p.submits==0,"unknown school form submitted");
        p=new Fake();p.networkFailure=true;
        try{CasProtocol.authenticate(p,"test","synthetic");throw new AssertionError("network ignored");}catch(IOException e){check(p.submits==0 && p.captchaCalls==0,"network failure triggered credential submission");}
        check(CasProtocol.rejectionReason("<script>var error='用户名或密码错误';</script><div id='msg' class='errors'>验证码错误</div>").equals("captcha_rejected"),"validation script falsely identified a password failure");
        check(CasProtocol.rejectionReason("<div id=\"msg\">用户名或密码错误</div>").equals("credentials_rejected"),"wrong password was retried as OCR failure");
        check(CasProtocol.rejectionReason("<div id='msg'>账号已锁定</div>").equals("account_locked"),"locked account was retried");
        check(CasProtocol.rejectionReason("<div id='msg'></div><script>var text='验证码错误';</script>").equals("credentials_or_captcha_rejected"),"unrelated script supplied a false diagnosis");
        p=new Fake(){public String rejectionReason(){return "credentials_rejected";}};p.accepted=false;
        check(CasProtocol.authenticate(p,"test","synthetic").reason.equals("credentials_rejected"),"platform rejection classification was discarded");
        check(CasProtocol.rejectionReason("<div id='msg'>验证码输入有误</div>").equals("captcha_rejected"),"captcha input-error variant missed");
        check(CasProtocol.rejectionDiagnostic("<input name='password' value='private'><div id='msg'>验证码错误 12345 abcdef</div>").equals("验证码错误"),"diagnostic retained form values or identifiers");
        check(CasProtocol.rejectionDiagnostic("<div id='msg'></div>").equals("empty_error_element"),"empty server error was fabricated");
        System.out.println("CasProtocolTest: "+checks+" assertions passed");
    }
}
