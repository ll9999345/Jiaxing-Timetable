package cn.local.zfjw.schedule;

import java.net.URI;
import com.xingheyuzhuan.shiguangschedule.BuildConfig;

/** Build identity isolates both schools' encrypted credentials, cookies and timetable databases. */
public final class CampusProfile {
    public static final boolean XMUT=BuildConfig.XMUT;
    public static final String NAME=XMUT?"厦门理工学院":"嘉兴大学";
    public static final String ORIGIN=XMUT?"http://jw.xmut.edu.cn":"https://jwzx.zjxu.edu.cn";
    public static final String NOTICE_ASSET=XMUT?"xmut-notice-sources.json":"campus-notice-sources.json";
    public static final String VPN_HELP="https://nic.xmut.edu.cn/fwzn/VPNzn.htm";
    public static final String ACCESS_HINT=XMUT?"请连接厦门理工校园网或学校官方 VPN 后同步；普通校外网络可能无法访问教务。首次请核对第一周日期与作息。":"";
    public static boolean trustedAcademic(String address,boolean xmut){
        try{
            URI u=new URI(address);
            if(u.getUserInfo()!=null||u.getFragment()!=null)return false;
            String host=xmut?"jw.xmut.edu.cn":"jwzx.zjxu.edu.cn";
            if(!host.equals(u.getHost()))return false;
            return ("https".equals(u.getScheme())&&(u.getPort()==-1||u.getPort()==443))||
                (xmut&&"http".equals(u.getScheme())&&(u.getPort()==-1||u.getPort()==80));
        }catch(Exception e){return false;}
    }
    public static boolean publicXmut(String address){
        try{URI u=new URI(address);String h=u.getHost();return h!=null&&(h.equals("xmut.edu.cn")||h.endsWith(".xmut.edu.cn"))&&
            "https".equals(u.getScheme())&&(u.getPort()==-1||u.getPort()==443)&&u.getUserInfo()==null;}catch(Exception e){return false;}
    }
}
