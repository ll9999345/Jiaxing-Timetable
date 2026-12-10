"""Run locally after choosing 我的 > 校园服务 > 设置. No network or plaintext files."""
import argparse,os,sys,re,json,subprocess,shlex
from cryptography.hazmat.primitives import serialization,hashes
from cryptography.hazmat.primitives.asymmetric import padding
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
pkg='cn.local.jiaxing.timetable'
base='/sdcard/Android/data/'+pkg+'/files/'
def adb(*args,**kw):
    return subprocess.check_output([os.getenv('ADB','adb'),*args],**kw)
def collect(raw,name,action):
    matches=raw.split('shortLabel='+name+',')[1:]
    for row in matches:
        # Never borrow the extras of a different shortcut when one has no bundle.
        row=row.split('shortLabel=',1)[0]
        head,sep,body=row.partition('PersistableBundle[{')
        if sep and len(head)<1800 and 'pkg=com.tencent.mm ' in head and 'act=com.tencent.mm.action.'+action+' ' in head and 'longLabel='+name+',' in head:
            return dict(re.findall(r'(?:^|, )([\w.]+)=([^,]*)',body.split('}]',1)[0]))
    raise ValueError('请在微信把「'+name+'」添加到桌面后重试')
def main():
    parser=argparse.ArgumentParser(description="连接本机微信快捷方式")
    parser.add_argument('--water',action='store_true',help='只连接趣智校园，保留校园卡')
    water=parser.parse_args().water
    path=base+('campus-water-link/' if water else 'campus-link/')
    aad=(pkg+(':water' if water else '')).encode()
    pub=serialization.load_der_public_key(adb('exec-out','cat',path+'public.der'))
    output=adb('shell','dumpsys','shortcut').decode('utf8','replace')
    if water:
        data=dict(water=collect(output,'趣智校园','WX_SHORTCUT'))
    else:
        data=dict(mini=collect(output,'校园e码通','WX_SHORTCUT'),biz=collect(output,'嘉兴大学校园卡','BIZSHORTCUT'))
    key=os.urandom(32)
    nonce=os.urandom(12)
    packet=pub.encrypt(key,padding.OAEP(mgf=padding.MGF1(hashes.SHA1()),algorithm=hashes.SHA256(),label=None))
    packet+=nonce+AESGCM(key).encrypt(nonce,json.dumps(data).encode(),aad)
    adb('shell','-T','cat > '+shlex.quote(path+'in.sealed'),input=packet)
    print('已送到本机，请在课表点「完成连接」。')
if __name__=='__main__':
    try:main()
    except Exception as exc:
        print(str(exc) if str(exc).startswith('请在微信') else '未连接。请检查 adb、手机连接和课表中的连接页面。',file=sys.stderr)
        sys.exit(1)
