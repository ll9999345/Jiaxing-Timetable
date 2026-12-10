// 合成课程数据，不包含真实学生账号；与旧版错误机制对应的回归测试。
const test=require('node:test'), assert=require('node:assert/strict'), fs=require('node:fs'), vm=require('node:vm');
const {parseHTML}=require('linkedom');
const source=fs.readFileSync(require.resolve('../../assets/offline_repo/schools/resources/XMUT/XMUT_ZF.js'),'utf8');
const parser=require('../../assets/offline_repo/schools/resources/XMUT/XMUT_ZF.js');
const line=(label,value)=>`<p><span title="${label}">♜</span><font>${value}</font></p>`;
const meeting=(info,room,teacher)=>line('节/周',info)+line('上课地点',room)+line('教师',teacher);
const block='<div class="timetable_con"><span>新媒体产品项目管理★</span>'+meeting('(1-4节)2-16周(双)','明理2-301','教师甲')+meeting('(3-4节)1-15周(单)','明理9-208','教师乙')+'</div>';
const grid=content=>'<table id="kbgrid_table_0"><tr><td id="2-1">'+content+'</td></tr></table>';
const list=content=>'<button id="shcPDF" data-type="list"></button><table id="kblist_table"><tbody><tr><th>星期二</th></tr><tr><td>1-4节</td><td>'+content+'</td></tr></tbody></table>';
const doc=html=>parseHTML('<html><body>'+html+'</body></html>').document;
const records=[
 {kcmc:'新媒体产品项目管理',xqj:'2',jcs:'1-4',zcd:'2-16周(双)',cdmc:'明理2-301',xm:'教师甲'},
 {kcmc:'新媒体产品项目管理',xqj:'2',jcs:'3-4',zcd:'1-15周(单)',cdmc:'明理9-208',xm:'教师乙'},
 {kcmc:'新闻前沿外刊选读',xqj:'2',jcs:'7-8',zcd:'2-16周(双)',cdmc:'明理7-403',xm:'教师丙'},
 {kcmc:'新闻前沿外刊选读',xqj:'4',jcs:'7-8',zcd:'1-15周(单)',cdmc:'明理2-204',xm:'教师丁'}
];
const slots=[['08:20','09:05'],['09:10','09:55'],['10:15','11:00'],['11:05','11:50'],['14:20','15:05'],['15:10','15:55'],['16:15','17:00'],['17:05','17:50']].map(([qssj,jssj],i)=>({jcmc:String(i+1),qssj,jssj}));
const poison=`
Array.prototype.filter=function(f){const out=[];for(let i=0;i<this.length;i++)if(f(i,this[i]))out.push(this[i]);return out;};
Array.prototype.some=function(f){for(let i=0;i<this.length;i++)if(f(i,this[i]))return true;return false;};
Array.prototype.every=function(f){for(let i=0;i<this.length;i++)if(!f(i,this[i]))return false;return true;};`;
async function run(html,{polluted=false,api=false,body={kbList:records},apiFail=false,slotFail=false,confirm=true,saveFail=false,url='https://sslvpn.example.edu.cn/http/abc123/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N253508'}={}) {
 const document=doc(html), calls=[], requests=[];
 if(api) {
   document.body.insertAdjacentHTML('afterbegin','<input id="xnm" value="2026"><input id="xqm" value="3">');
   Object.defineProperty(document,'location',{value:{href:url}});
 }
 const context=vm.createContext({document,URL,AbortController,setTimeout,clearTimeout,
  fetch:async(address,options)=>{requests.push({address,options});if(apiFail)throw new Error('unavailable');
   const schedule=address.includes('cxRjc');if(schedule&&slotFail)throw new Error('unavailable slots');
   return {ok:true,json:async()=>schedule?slots:body};},
  window:{shiguangBridge:{showToast:m=>calls.push(['toast',m]),notifyTaskCompletion:()=>calls.push(['complete'])},
   shiguangBridgePromise:{showAlert:async(t,m)=>{calls.push(['alert',t,m]);return confirm;},
    saveImportedCourses:async p=>{calls.push(['courses',JSON.parse(p)]);if(saveFail)throw new Error('模拟保存失败');},
    saveImportedTimetable:async p=>{calls.push(['timetable',JSON.parse(p)]);if(saveFail)throw new Error('模拟保存失败');}}}});
 if(polluted)vm.runInContext(poison,context);
 await vm.runInContext(source,context);
 return {calls,requests};
}
for(const [mode,html] of [['grid',grid(block)],['list',list(block)]]) {
 test(`${mode}: same course retains each meeting and room`,()=>{
  const result=parser.parseLoadedPage(doc(html));assert.equal(result.length,2);
  assert.deepEqual(result.filter(c=>c.weeks.includes(5)).map(c=>[c.startSection,c.endSection,c.position,c.teacher]),[[3,4,'明理9-208','教师乙']]);
 });
 test(`${mode}: zftal poisoned filter/some/every cannot drop records`,async()=>{
  const {calls,requests}=await run(html,{polluted:true});assert.equal(requests.length,0);
  assert.equal(calls[1][0],'courses');assert.equal(calls[1][1].length,2);assert.equal(calls.at(-1)[0],'complete');
 });
}
test('unlabelled repeated meetings retain each local teacher and classroom',()=>{
 const html=grid('<div class="timetable_con"><span class="title">测试课</span><p>(1-2节)2-16周(双)</p><p>教室甲</p><p>教师甲</p><p>(3-4节)1-15周(单)</p><p>教室乙</p><p>教师乙</p></div>');
 assert.deepEqual(parser.parseLoadedPage(doc(html)).map(c=>[c.position,c.teacher]),[['教室甲','教师甲'],['教室乙','教师乙']]);
});
test('second malformed meeting aborts instead of keeping only the first',()=>{
 assert.throws(()=>parser.parseLoadedPage(doc(grid(block.replace('(3-4节)1-15周(单)','(3-4节)未知周次')))),/周次/);
});
test('API preserves Tuesday/Thursday meetings and week-5 rooms',()=>{
 const result=parser.parseApiCourses({kbList:[...records,records[0]]});assert.equal(result.length,4);
 assert.deepEqual(result.filter(c=>c.weeks.includes(5)).map(c=>[c.name,c.day,c.startSection,c.position]),[
  ['新媒体产品项目管理',2,3,'明理9-208'],['新闻前沿外刊选读',4,7,'明理2-204']]);
});
test('API blank teacher and classroom are valid; invalid and empty records are rejected',()=>{
 assert.equal(parser.parseApiCourses({kbList:[{...records[0],xm:'',cdmc:''}]}).length,1);
 for(const kbList of [[],[...records,{...records[0],zcd:''}],[{...records[0],jcs:'0'}]])assert.throws(()=>parser.parseApiCourses({kbList}));
});
test('school slots use returned hours and cover all imported courses',()=>{
 const result=parser.parseApiTimeSlots(slots,parser.parseApiCourses({kbList:records}));assert.equal(result[0].startTime,'08:20');assert.equal(result[6].startTime,'16:15');
 for(const bad of [slots.slice(1),slots.slice(0,4),[...slots,slots[0]],slots.map((s,i)=>i===0?{...s,qssj:'25:00'}:s)])assert.throws(()=>parser.parseApiTimeSlots(bad,parser.parseApiCourses({kbList:records})));
});
test('API uses selected semester and same-origin VPN prefix; saves once with slots',async()=>{
 const {calls,requests}=await run(grid(block),{api:true,polluted:true});assert.equal(requests.length,2);
 for(const r of requests){assert.match(r.address,/^https:\/\/sslvpn\.example\.edu\.cn\/http\/abc123\/jwglxt\/kbcx\//);assert.equal(r.options.credentials,'include');assert.equal(r.options.redirect,'error');assert.match(r.options.body,/xnm=2026&xqm=3/);}
 assert.deepEqual(calls.map(c=>c[0]),['alert','timetable','toast','complete']);assert.equal(calls[1][1].courses.length,4);assert.equal(calls[1][1].timeSlots.length,8);
});
test('working API takes precedence over a malformed or incomplete DOM',async()=>{
 const {calls}=await run(grid('<div class="timetable_con"><p>不完整网页</p></div>'),{api:true});assert.equal(calls[1][0],'timetable');assert.equal(calls[1][1].courses.length,4);
});
test('network failure falls back visibly to multi-meeting DOM and preserves existing time',async()=>{
 const {calls}=await run(grid(block),{api:true,apiFail:true,polluted:true});assert.equal(calls[1][0],'courses');assert.equal(calls[1][1].length,2);assert.match(calls[0][2],/当前网页解析/);assert.match(calls[0][2],/保留现有时间/);
});
test('slot failure keeps complete API courses and does not invent school hours',async()=>{
 const {calls}=await run(grid(block),{api:true,slotFail:true});assert.equal(calls[1][0],'courses');assert.equal(calls[1][1].length,4);assert.match(calls[0][2],/未取得完整学校作息/);
});
test('valid empty API and one invalid API record must not import stale DOM',async()=>{
 for(const body of [{kbList:[]},{kbList:[...records,{...records[0],zcd:'错误'}]}]){
  const {calls}=await run(grid(block),{api:true,body});assert.equal(calls.length,1);assert.equal(calls[0][1],'导入未完成');
 }
});
test('cancel or failed combined save never signals completion',async()=>{
 const cancelled=await run(grid(block),{api:true,confirm:false});assert.equal(cancelled.calls.length,1);
 const failed=await run(grid(block),{api:true,saveFail:true});assert.equal(failed.calls.at(-1)[1],'导入未完成');assert.equal(failed.calls.some(c=>c[0]==='complete'||c[0]==='toast'),false);
});
test('unknown API path does not send a request or guess a school address',async()=>{
 const {calls,requests}=await run(grid(block),{api:true,url:'https://sslvpn.example.edu.cn/portal'});assert.equal(requests.length,0);assert.equal(calls[1][0],'courses');
});
test('fixed importer invokes no page-redefined array callback methods',()=>{
 assert.doesNotMatch(source,/\.(?:filter|some|every|find|map|forEach)\s*\(/);
});
