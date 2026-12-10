// 本地 Chromium + 合成正方页面；不能替代学生真实手机/WebVPN 验收。
// 使用电脑已有的 playwright-core 和 Chromium，不下载软件或访问学校。
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const source = fs.readFileSync(path.join(__dirname, '../../assets/offline_repo/schools/resources/XMUT/XMUT_ZF.js'), 'utf8');
const line = (label, value) => `<p><span class="glyphicon" title="${label}">♜</span><font>${value}</font></p>`;
const block = (name, info = '(11-12节)6-7周') => `<div class="timetable_con">\n<!-- text-node guard -->\n<span><font>${name}★</font></span>` +
    line('教学班', '合成测试班') + line('考核方式', '考查') + line('节/周', info) +
    line('教师', '测试教师') + line('上课地点', '明理9-301') + '</div>';
const grid = html => `<table id="kbgrid_table_0"><tbody><tr><td id="4-11">${html}</td></tr></tbody></table>`;
const list = html => `<button id="shcPDF" data-type="list"></button><table id="kblist_table"><tbody><tr><th>星期四</th></tr><tr><td>第11-12节</td><td>${html}</td></tr></tbody></table>`;
let browser;
test.before(async () => {
    assert.ok(process.env.CHROMIUM_EXECUTABLE_PATH, 'Set CHROMIUM_EXECUTABLE_PATH to the existing local Chromium binary');
    const {chromium} = require('playwright-core');
    browser = await chromium.launch({executablePath:process.env.CHROMIUM_EXECUTABLE_PATH, headless:true});
});
test.after(async () => { if (browser) await browser.close(); });

async function run(html, {mode = 'native', confirm = true, failSave = false, script = source} = {}) {
    const context = await browser.newContext();
    // 所有网络均禁止，课表/账号数据不会发送到学校或其他服务器。
    await context.route('**/*', route => route.abort());
    try {
        const page = await context.newPage();
        await page.setContent(html);
        const before = await page.content();
        const result = await page.evaluate(async ({mode,confirm,failSave,script}) => {
            const calls = [], nodes = [document, ...document.querySelectorAll('*')];
            if (mode !== 'native') {
                for (const node of nodes) {
                    const methods = mode === 'missing-p-selector' ? (node.tagName === 'P' ? ['querySelectorAll'] : []) :
                        ['querySelector','querySelectorAll','closest','matches','cloneNode','remove','getElementsByTagName','getElementsByClassName','getElementById','getAttribute'];
                    for (const method of methods) Object.defineProperty(node, method, {value:undefined, configurable:true});
                }
            }
            window.shiguangBridge = {showToast:message => calls.push(['toast',message]), notifyTaskCompletion:() => calls.push(['complete'])};
            window.shiguangBridgePromise = {
                showAlert:async (title,message) => {calls.push(['alert',title,message]); return confirm;},
                saveImportedCourses:async payload => {calls.push(['save',JSON.parse(payload)]); if(failSave) throw new Error('模拟存储失败');}
            };
            window.fetch = () => {throw new Error('Network must not be used');};
            await (0, eval)(script);
            return calls;
        }, {mode,confirm,failSave,script});
        assert.equal(await page.content(), before, 'School HTML must not be mutated');
        return result;
    } finally { await context.close(); }
}

for (const mode of ['native','missing-p-selector','no-element-methods']) {
    for (const [name,html] of [['grid',grid(block('新媒体产品项目管理'))],['list',list(block('新媒体产品项目管理'))]]) {
        test(`Chromium ${mode} ${name}: course fields and bridge completion`, async () => {
            const calls = await run(html, {mode});
            assert.deepEqual(calls.map(c => c[0]), ['alert','save','toast','complete']);
            assert.deepEqual(calls[1][1], [{name:'新媒体产品项目管理', day:4, weeks:[6,7], teacher:'测试教师', position:'明理9-301', startSection:11, endSection:12}]);
        });
    }
}
test('Chromium protected mode: cancellation, login page, malformed course and storage failure', async () => {
    const options = {mode:'no-element-methods'};
    const cancelled = await run(grid(block('测试课')), {...options,confirm:false});
    const empty = await run('<div>合成登录页面</div>', options);
    const invalid = await run(grid(block('测试课') + block('不完整课','(11-12节)未知周次')), options);
    for (const calls of [cancelled,empty,invalid]) assert.equal(calls.some(c => c[0] === 'save' || c[0] === 'complete'), false);
    const failed = await run(grid(block('测试课')), {...options,failSave:true});
    assert.equal(failed.some(c => c[0] === 'complete' || c[0] === 'toast'), false);
    assert.match(failed.at(-1)[2], /模拟存储失败/);
});
test('Chromium reproduces the exact node.querySelectorAll error from the delivered v0.1.7 APK', async () => {
    const apk = path.join(__dirname, '../../../Desktop/课表v0.1.7.apk');
    const oldScript = execFileSync('python3', ['-c',
        'import io,sys,zipfile; a=zipfile.ZipFile(sys.argv[1]); n=next(n for n in a.namelist() if n.endswith("/offline_schools.zip")); z=zipfile.ZipFile(io.BytesIO(a.read(n))); sys.stdout.buffer.write(z.read("schools/resources/XMUT/XMUT_ZF.js"))', apk], {encoding:'utf8'});
    const calls = await run(grid(block('测试课')), {mode:'missing-p-selector',script:oldScript});
    assert.equal(calls.length, 1);
    assert.equal(calls[0][1], '导入未完成');
    assert.match(calls[0][2], /node\.querySelectorAll is not a function/);
});
