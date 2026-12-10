const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const { parseHTML } = require('linkedom');
const adapterPath = process.env.TIMETABLE_ADAPTER_PATH || '../../assets/offline_repo/schools/resources/JXU/JXU_ZF.js';
const parser = require(adapterPath);
const source = fs.readFileSync(require.resolve(adapterPath), 'utf8');
const doc = html => parseHTML('<html><body>' + html + '</body></html>').document;
const block = (name = '测试课', info = '（３－４节）２－１６周（双）', room = '', teacher = '') =>
    `<div class="timetable_con"><span class="title">${name}</span><p><span></span><font>${info}</font></p><p>上课地点：${room}</p><p>教师 ：${teacher}</p></div>`;
const grid = content => `<table id="kbgrid_table_0"><tbody><tr><td id="3-3" class="td_wrap">${content}</td></tr></tbody></table>`;

test('single sections, full-width digits, ranges and parity', () => {
    assert.deepEqual(parser.parserSections('第３节'), [3]);
    assert.deepEqual(parser.parserSections('11–12节'), [11, 12]);
    assert.deepEqual(parser.parserInfo('上课时间：（３－４节）２－８周（双）'), [[3, 4], [2, 4, 6, 8]]);
    assert.deepEqual(parser.parserWeeks('周数：1–5(单周)，8，10-12周'), [1, 3, 5, 8, 10, 11, 12]);
    for (const bad of ['0', '4-2', '1-99999', '未知', '1-4,错误']) assert.deepEqual(parser.parserWeeks(bad), []);
});
test('grid without jQuery, font title, or PDF button; blank room/teacher retained', () => {
    const [course] = parser.parseLoadedPage(doc(grid(block())));
    assert.equal(course.name, '测试课');
    assert.equal(course.day, 3);
    assert.equal(course.position, '');
    assert.equal(course.teacher, '');
    assert.deepEqual(course.weeks, [2, 4, 6, 8, 10, 12, 14, 16]);
});
test('legacy desktop markup and full classroom names retained', () => {
    const [course] = parser.parseLoadedPage(doc(grid(block('<font>测试课★</font>', '(1-2节)1-16周', '梁林校区 博学楼402', '教师甲'))));
    assert.equal(course.name, '测试课');
    assert.equal(course.position, '梁林校区 博学楼402');
    assert.equal(course.teacher, '教师甲');
});
test('list mode keeps first course, single section and rowspan continuation', () => {
    const cell = (name, weeks) => `<td><div class="title">${name}</div><p>周数：${weeks}</p><p>上课地点：</p><p>教师：</p></td>`;
    const html = `<button id="shcPDF" data-type="list"></button><table id="kblist_table"><tbody><tr><th>星期四</th></tr><tr><td rowspan="2">第11-12节</td>${cell('晚课', '6-7周')}</tr><tr>${cell('另一周', '9周')}</tr><tr><td>3节</td>${cell('单节课', '1-8周(单)')}</tr></tbody></table>`;
    const courses = parser.parseLoadedPage(doc(html));
    assert.deepEqual(courses.map(c => [c.name, c.day, c.startSection, c.endSection]), [['晚课', 4, 11, 12], ['另一周', 4, 11, 12], ['单节课', 4, 3, 3]]);
    assert.deepEqual(courses[0].weeks, [6, 7]);
});
test('seven list bodies without extra header retain first rows', () => {
    const bodies = Array.from({length:7}, (_, i) => `<tbody><tr><td>1-2节</td><td>${block('课'+i, '周数：1-3周')}</td></tr></tbody>`).join('');
    const courses = parser.parserList(doc('<table id="kblist_table">' + bodies + '</table>'));
    assert.deepEqual(courses.map(c => c.day), [1,2,3,4,5,6,7]);
});
test('same-origin iframe is readable without re-fetching webpage', () => {
    const outer = doc('<iframe></iframe>');
    Object.defineProperty(outer.querySelector('iframe'), 'contentDocument', {value: doc(grid(block()))});
    assert.equal(parser.parseLoadedPage(outer).length, 1);
});
test('one malformed course stops replacement instead of silently importing partial data', () => {
    assert.throws(() => parser.parseLoadedPage(doc(grid(block() + block('坏格式', '(3节)未知周次')))), /坏格式/);
});
async function run(html, { confirm = true, failSave = false } = {}) {
    const calls = [];
    await vm.runInNewContext(source, {
        document: doc(html),
        window: {
            shiguangBridge: { showToast: message => calls.push(['toast', message]), notifyTaskCompletion: () => calls.push(['complete']) },
            shiguangBridgePromise: {
                showAlert: async (title, message) => { calls.push(['alert', title, message]); return confirm; },
                saveImportedCourses: async payload => { calls.push(['save', JSON.parse(payload)]); if (failSave) throw new Error('存储失败'); }
            }
        },
        fetch() { throw new Error('must not fetch'); }
    });
    return calls;
}
test('cancel, invalid page and database failure never announce completion', async () => {
    const cancelled = await run(grid(block()), {confirm:false});
    const empty = await run('<p>登录页面</p>');
    const failed = await run(grid(block()), {failSave:true});
    for (const calls of [cancelled, empty, failed]) assert.equal(calls.some(c => c[0] === 'complete'), false);
    for (const calls of [cancelled, empty]) assert.equal(calls.some(c => c[0] === 'save'), false);
    assert.match(failed.at(-1)[2], /存储失败/);
});
test('successful import saves parsed records before completion, with visible count', async () => {
    const calls = await run(grid(block()));
    assert.match(calls[0][2], /1 条上课安排/);
    assert.equal(calls[1][0], 'save');
    assert.equal(calls[1][1][0].startSection, 3);
    assert.equal(calls.at(-1)[0], 'complete');
});
