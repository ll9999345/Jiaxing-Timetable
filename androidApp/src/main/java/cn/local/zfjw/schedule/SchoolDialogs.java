package cn.local.zfjw.schedule;
import android.app.*;
import android.content.*;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import org.json.JSONObject;

public final class SchoolDialogs {
    public static void previewIntro(Activity a){
        SharedPreferences p=a.getSharedPreferences("zfjw",0);
        if(!CampusProfile.XMUT||p.getBoolean("xmut_intro_seen_v1",false))return;
        new AlertDialog.Builder(a).setTitle("厦门理工课表 · 首次使用")
            .setMessage("请在“我的 → 教务账号”填写你本人的账号。账号密码加密保存在本机，验证码由内嵌模型识别。\n\n"+CampusProfile.ACCESS_HINT+"\n\n首次同步后请与学校课表、成绩核对。当前是适配试用版，尚未完成厦门理工真实账号验收。后台更新由 Android 调度，可能延迟；抢课入口暂未开发。")
            .setPositiveButton("开始使用",(d,w)->p.edit().putBoolean("xmut_intro_seen_v1",true).apply()).show();
    }
    static LinearLayout box(Activity a){LinearLayout b=new LinearLayout(a);b.setOrientation(LinearLayout.VERTICAL);int p=Math.round(22*a.getResources().getDisplayMetrics().density);b.setPadding(p,p/2,p,0);return b;}
    static EditText field(Activity a,LinearLayout box,String hint,String text,boolean password){EditText e=new EditText(a);e.setHint(hint);e.setText(text);e.setSingleLine();e.setInputType(InputType.TYPE_CLASS_TEXT|(password?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_NORMAL));box.addView(e);return e;}
    public static void account(Activity a,Runnable done){
        if(CampusProfile.XMUT){new AlertDialog.Builder(a).setTitle("厦门理工校园网与 VPN").setMessage(CampusProfile.ACCESS_HINT+"\n\nVPN 登录由学校官方客户端处理，本 App 不保存 VPN 密码。保存教务账号后，网络可达时自动同步。").setPositiveButton("学校官方指引",(d,w)->a.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(CampusProfile.VPN_HELP)))).setNegativeButton("关闭",null).show();return;}
        JSONObject old=SchoolAccount.load(a);LinearLayout b=box(a);TextView hint=new TextView(a);hint.setText("账号与密码只加密保存在这台手机，用于学校统一认证。验证码在本机识别；连续失败会暂停自动尝试。");b.addView(hint);
        EditText user=field(a,b,"一卡通号",old.optString("user"),false),password=field(a,b,SchoolAccount.saved(a)?"新密码（不修改可留空）":"学校密码","",true);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("学校账号").setView(b).setPositiveButton("保存",null).setNegativeButton("取消",null).setNeutralButton("忘记账号",(w,i)->{a.getSharedPreferences("zfjw",0).edit().remove("school_account_enc").apply();done.run();}).create();
        d.setOnShowListener(w->{d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.getButton(-1).setOnClickListener(v->{try{
            String value=password.getText().toString();if(value.isEmpty()&&user.getText().toString().trim().equals(old.optString("user")))value=old.optString("password");
            SchoolAccount.save(a,user.getText().toString(),value);password.setText("");d.dismiss();done.run();
        }catch(Exception error){Toast.makeText(a,"请填写账号和密码",Toast.LENGTH_SHORT).show();}});});d.show();
    }
    public static void academicAccount(Activity a,Runnable done){
        JSONObject old=AcademicAccount.load(a);LinearLayout b=box(a);TextView hint=new TextView(a);hint.setText(a.getString(com.xingheyuzhuan.shiguangschedule.R.string.academic_account_hint,CampusProfile.NAME,CampusProfile.XMUT?"\n\n学校直连入口使用 HTTP，请只在可信校园网或官方 VPN 下使用。"+CampusProfile.ACCESS_HINT:""));b.addView(hint);
        EditText user=field(a,b,"教务账号",old.optString("user"),false),password=field(a,b,AcademicAccount.saved(a)?"新密码（不修改可留空）":"教务密码","",true);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("教务账号").setView(b).setPositiveButton("保存并同步",null).setNegativeButton("取消",null).setNeutralButton("忘记账号",(w,i)->{AcademicAccount.forget(a);done.run();}).create();
        d.setOnShowListener(w->{d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.getButton(-1).setOnClickListener(v->{try{
            String value=password.getText().toString();if(value.isEmpty()&&user.getText().toString().trim().equals(old.optString("user")))value=old.optString("password");
            AcademicAccount.save(a,user.getText().toString(),value);password.setText("");d.dismiss();done.run();
        }catch(Exception error){Toast.makeText(a,"请填写教务账号和密码",Toast.LENGTH_SHORT).show();}});});d.show();
    }
    public static void connection(Activity a,Runnable done){
        SharedPreferences p=a.getSharedPreferences("zfjw",0);
        new AlertDialog.Builder(a).setTitle("同步方式").setSingleChoiceItems(new String[]{"手机直接同步 · 无需 Mac","个人教务服务 · 需要服务在线"},AcademicDataSource.phone(p)?0:1,(dialog,index)->{
            dialog.dismiss();if(index==0){p.edit().putBoolean("phone_direct",true).apply();if(!AcademicAccount.saved(a))academicAccount(a,done);else done.run();}else serviceConnection(a,done);
        }).setNegativeButton("取消",null).show();
    }
    static void serviceConnection(Activity a,Runnable done){
        SharedPreferences p=a.getSharedPreferences("zfjw",0);LinearLayout b=box(a);TextView hint=new TextView(a);hint.setText(com.xingheyuzhuan.shiguangschedule.R.string.personal_service_hint);b.addView(hint);
        EditText base=field(a,b,"服务地址",Api.base(p),false),token=field(a,b,"连接密钥（留空保留）","",true);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("同步连接").setView(b).setPositiveButton("保存",null).setNegativeButton("取消",null).create();
        d.setOnShowListener(w->{d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.getButton(-1).setOnClickListener(v->{try{
            String normalized=Api.normalize(base.getText().toString()),secret=token.getText().toString().trim();if(secret.isEmpty()&&Api.token(p).isEmpty())throw new IllegalArgumentException();
            if(secret.isEmpty()&&!normalized.equals(Api.base(p))){token.setError("更换服务地址时请重新输入密钥");token.requestFocus();return;}
            Api.saveConnection(p,normalized,secret);token.setText("");d.dismiss();done.run();
        }catch(Exception error){Toast.makeText(a,"请检查地址和连接密钥；HTTP 仅支持局域网",Toast.LENGTH_LONG).show();}});});d.show();
    }
}
