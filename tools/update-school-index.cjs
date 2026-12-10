// 保留嘉兴大学的既有配置，幂等添加厦门理工学院；输出为生成的 Protobuf 资源。
const fs = require('node:fs');
const path = require('node:path');
const indexPath = path.join(__dirname, '../assets/offline_repo/index/school_index.pb');
function varint(value) {
  const bytes = [];
  do { bytes.push((value & 127) | (value > 127 ? 128 : 0)); value = Math.floor(value / 128); } while (value);
  return Buffer.from(bytes);
}
function field(number, value) {
  const data = Buffer.isBuffer(value) ? value : Buffer.from(value);
  return Buffer.concat([varint(number * 8 + 2), varint(data.length), data]);
}
function fields(data) {
  let offset = 0;
  function read() {
    let value = 0, shift = 0, byte;
    do { byte = data[offset++]; value += (byte & 127) * 2 ** shift; shift += 7; } while (byte & 128);
    return value;
  }
  const result = [];
  while (offset < data.length) {
    const tag = read(), number = Math.floor(tag / 8), type = tag & 7;
    if (type === 0) result.push({ number, value: read() });
    else if (type === 2) { const length = read(); result.push({ number, value: data.subarray(offset, offset + length) }); offset += length; }
    else throw new Error('Unsupported protobuf field');
  }
  return result;
}
const old = fields(fs.readFileSync(indexPath));
const jiaxing = old.filter(f => f.number === 3).find(f => fields(f.value).find(v => v.number === 1)?.value.toString() === 'JXU');
if (!jiaxing) throw new Error('嘉兴大学配置缺失，停止生成');
const vpnAdapter = Buffer.concat([
  field(1, 'XMUT_VPN'), field(2, '校外：校园 VPN 登录入口'),
  Buffer.from([24, 2]), field(4, 'XMUT_ZF.js'),
  field(5, 'https://sslvpn.xmut.edu.cn/'),
  field(6, '先在 App 内登录校园 VPN，再从该页面进入教务系统，打开课表后点击执行导入。若页面要求连接 VPN 客户端，请按学校指引连接后使用教务系统直连。本入口待真机验证。'),
  field(7, '本地适配')
]);
const adapter = Buffer.concat([
  field(1, 'XMUT_ZF'), field(2, '教务系统直连（校园网 / 已连接 VPN 客户端）'),
  Buffer.from([24, 2]), field(4, 'XMUT_ZF.js'),
  field(5, 'http://jw.xmut.edu.cn/jwglxt/xtgl/login_slogin.html'),
  field(6, '适用于校园网或已连接学校 VPN 客户端的手机。自行登录后进入学生课表查询，选择学年学期并点击查询，课表完整显示后点击执行导入。仅在外部浏览器登录 WebVPN 不等于此入口已连通。'),
  field(7, '本地适配')
]);
const xmut = Buffer.concat([field(1, 'XMUT'), field(2, '厦门理工学院'), field(3, 'X'), field(4, 'XMUT'), field(5, vpnAdapter), field(5, adapter)]);
fs.writeFileSync(indexPath, Buffer.concat([Buffer.from([8, 2]), field(2, 'TIME_20261004_XMUT_VPN'), field(3, jiaxing.value), field(3, xmut)]));
console.log('学校索引：嘉兴大学、厦门理工学院');
