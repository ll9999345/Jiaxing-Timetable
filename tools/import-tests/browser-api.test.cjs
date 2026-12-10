// Chromium 中模拟教务 API、zftal 原型污染及真实桥接脚本；不访问真实校园网。
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const root=path.resolve(__dirname,'../..');
const adapter=fs.readFileSync(path.join(root,'assets/offline_repo/schools/resources/XMUT/XMUT_ZF.js'),'utf8');
const protocol=fs.readFileSync(path.join(root,'shared/src/commonMain/kotlin/com/xingheyuzhuan/shiguangschedule/ui/schoolselection/web/WebBridgeProtocol.kt'),'utf8');
const bridge=protocol.split('val JS_BRIDGE_INIT = """')[1].split('""".trimIndent()')[0];
const line=(title,value)=>`<p><span title="${title}">♜</span><font>${value}</font></p>`;
const html='<input id="xnm" value="2026"><input id="xqm" value="3"><table id="kbgrid_table_0"><tr><td id="2-1"><div class="timetable_con"><span>新媒体产品项目管理★</span>'+line('节/周','(1-4节)2-16周(双)')+line('上课地点','明理2-301')+line('教师','教师甲')+line('节/周','(3-4节)1-15周(单)')+line('上课地点','明理9-208')+line('教师','教师乙')+'</div></td></tr></table>';
const records=[{kcmc:'新媒体产品项目管理',xqj:'2',jcs:'1-4',zcd:'2-16周(双)',cdmc:'明理2-301',xm:'教师甲'},
 {kcmc:'新媒体产品项目管理',xqj:'2',jcs:'3-4',zcd:'1-15周(单)',cdmc:'明理9-208',xm:'教师乙'},
 {kcmc:'新闻前沿外刊选读',xqj:'4',jcs:'7-8',zcd:'1-15周(单)',cdmc:'明理2-204',xm:'教师丙'}];
const slots=[['08:20','09:05'],['09:10','09:55'],['10:15','11:00'],['11:05','11:50'],['14:20','15:05'],['15:10','15:55'],['16:15','17:00'],['17:05','17:50']].map(([qssj,jssj],i)=>({jcmc:String(i+1),qssj,jssj}));
let browser;
test.before(async()=>{const {chromium}=require('playwright-core');browser=await chromium.launch({executablePath:process.env.CHROMIUM_EXECUTABLE_PATH,headless:true});});
test.after(async()=>{if(browser)await browser.close();});
async function run({api=true,empty=false,invalid=false,confirm=true,failSave=false}={}) {
 const context=await browser.newContext(),requests=[];
 try {
  await context.route('**/*',async route=>{
   const request=route.request(),url=new URL(request.url());
   if(url.hostname!=='sslvpn.example.edu.cn')return route.abort();
   if(url.pathname.endsWith('xskbcx_cxXskbcxIndex.html'))return route.fulfill({contentType:'text/html; charset=utf-8',body:html});
   requests.push({path:url.pathname,body:request.postData()});
   if(!api)return route.abort();
   if(url.pathname.endsWith('xskbcx_cxXsgrkb.html'))return route.fulfill({contentType:'application/json',body:JSON.stringify({kbList:empty?[]:invalid?[...records,{...records[0],zcd:'错误'}]:records})});
   if(url.pathname.endsWith('xskbcx_cxRjc.html'))return route.fulfill({contentType:'application/json',body:JSON.stringify(slots)});
   return route.abort();
  });
  const page=await context.newPage();
  await page.goto('https://sslvpn.example.edu.cn/http/abc123/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N253508');
  const before=await page.content();
  const result=await page.evaluate(async({adapter,bridge,confirm,failSave})=>{
   const calls=[],original={filter:Array.prototype.filter,some:Array.prototype.some,every:Array.prototype.every};
   Array.prototype.filter=function(f){const out=[];for(let i=0;i<this.length;i++)if(f(i,this[i]))out.push(this[i]);return out;};
   Array.prototype.some=function(f){for(let i=0;i<this.length;i++)if(f(i,this[i]))return true;return false;};
   Array.prototype.every=function(f){for(let i=0;i<this.length;i++)if(!f(i,this[i]))return false;return true;};
   const poisoned=Array.prototype.filter;
   window._shiguangNativeBridge={postMessage(raw){
    const message=JSON.parse(raw),payload=message.payload?JSON.parse(message.payload):null;
    calls.push({action:message.action,payload});
    if(!message.callbackId)return;
    if(message.action==='showAlert')window._shiguangNativeCallback(message.callbackId,true,confirm);
    else if(message.action==='saveImportedTimetable'||message.action==='saveImportedCourses')window._shiguangNativeCallback(message.callbackId,!failSave,failSave?'模拟存储失败':true);
    else throw new Error('Unexpected action');
   }};
   try {
    (0,eval)(bridge);await (0,eval)(adapter);
    return {calls,prototypeKept:Array.prototype.filter===poisoned};
   } finally {for(const key of Object.keys(original))Array.prototype[key]=original[key];}
  },{adapter,bridge,confirm,failSave});
  assert.equal(await page.content(),before,'学校 DOM 不应被导入修改');assert.equal(result.prototypeKept,true,'导入器不得改写网页原型');
  return {calls:result.calls,requests};
 }finally{await context.close();}
}
test('Chromium poisoned arrays + full API + real bridge preserve current-week records and slots',async()=>{
 const {calls,requests}=await run();assert.deepEqual(calls.map(c=>c.action),['showAlert','saveImportedTimetable','showToast','notifyTaskCompletion']);
 const data=JSON.parse(calls[1].payload.timetableJsonString);assert.equal(data.courses.length,3);assert.equal(data.timeSlots[0].startTime,'08:20');
 assert.deepEqual(data.courses.filter(c=>c.weeks.includes(5)).map(c=>[c.day,c.startSection,c.position]),[[2,3,'明理9-208'],[4,7,'明理2-204']]);
 for(const request of requests){assert.match(request.path,/^\/http\/abc123\/jwglxt\/kbcx\//);assert.match(request.body,/xnm=2026&xqm=3/);}
});
test('Chromium poisoned arrays + unavailable API retain both DOM arrangements',async()=>{
 const {calls}=await run({api:false});assert.equal(calls.length,4,JSON.stringify(calls));assert.equal(calls[1].action,'saveImportedCourses');const records=JSON.parse(calls[1].payload.coursesJsonString);assert.equal(records.length,2);assert.equal(records[1].position,'明理9-208');
});
test('Chromium empty or partial API never falls back to stale DOM',async()=>{
 for(const options of [{empty:true},{invalid:true}]){const {calls}=await run(options);assert.equal(calls.length,1);assert.equal(calls[0].payload.titleText,'导入未完成');}
});
test('Chromium cancel and failed native combined save never report success',async()=>{
 const cancelled=await run({confirm:false});assert.equal(cancelled.calls.length,1);
 const failed=await run({failSave:true});assert.deepEqual(failed.calls.map(c=>c.action),['showAlert','saveImportedTimetable','showAlert']);assert.equal(failed.calls.at(-1).payload.titleText,'导入未完成');
});
