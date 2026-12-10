const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const { parseHTML } = require('linkedom');
const adapterPath = '../../assets/offline_repo/schools/resources/XMUT/XMUT_ZF.js';
const parser = require(adapterPath);
const source = fs.readFileSync(require.resolve(adapterPath), 'utf8');
const doc = html => parseHTML('<html><body>' + html + '</body></html>').document;
const grid = content => `<table id="kbgrid_table_0"><tbody><tr><td id="3-3">${content}</td></tr></tbody></table>`;

function limitedDom(html, {methods = ['closest', 'matches', 'remove', 'cloneNode'], collections = true} = {}) {
    const document = doc(html);
    const nodes = [document, ...document.querySelectorAll('*')];
    const collection = values => Object.assign({length: values.length}, values);
    for (const node of nodes) {
        for (const method of methods) {
            Object.defineProperty(node, method, {value: undefined, configurable: true});
        }
        if (collections) {
            if (node.children) Object.defineProperty(node, 'children', {value: collection([...node.children]), configurable: true});
            const original = node.querySelectorAll.bind(node);
            node.querySelectorAll = selector => collection([...original(selector)]);
        }
    }
    return document;
}

// 不假定代理网页给出的每个节点都有 Element 方法；禁止调用而不是简单返回空结果。
function basicDom(html, {denyMethods = true, noParents = true, mixedChildren = true} = {}) {
    const document = doc(html);
    const nodes = [document, ...document.querySelectorAll('*')];
    const collection = values => Object.assign({length: values.length}, values);
    for (const node of nodes) {
        const childNodes = [...node.childNodes];
        if (mixedChildren && node.nodeType === 1) {
            Object.defineProperty(node, 'children', {value: collection(childNodes), configurable: true});
        }
        Object.defineProperty(node, 'childNodes', {value: collection(childNodes), configurable: true});
        if (noParents) {
            for (const key of ['parentNode', 'parentElement']) Object.defineProperty(node, key, {value: undefined, configurable: true});
        }
        for (const name of ['querySelector', 'querySelectorAll', 'closest', 'matches', 'getElementsByTagName',
            'getElementsByClassName', 'getElementById', 'cloneNode', 'remove']) {
            Object.defineProperty(node, name, {value: denyMethods ? () => { throw new Error('Forbidden DOM method: ' + name); } : undefined, configurable: true});
        }
    }
    return document;
}

// 合成回归样例，不是真实学生课表。标签结构参考公开正方导出脚本：
// https://gist.github.com/leoleoasd/6ad8c94a0450c60af97990a7dcfd1c5d
// 课程名在首个 span/font，p 中的图标 title 标记字段；不能只依赖 .title。
const iconLine = (label, value, icon = '♜') =>
    `<p><span title="${label}"><font>${icon}</font></span><font>${value}</font></p>`;
const iconBlock = (name = '数字影音技术', time = '(3-4节)1-11周', room = '教学楼A301', teacher = '教师甲') =>
    `<div class="timetable_con"><span><font>${name}★</font></span>` +
    iconLine('教学班', '23291722-测试班') + iconLine('考核方式', '考查') +
    iconLine('教师', teacher) + iconLine('学分', '3.0') +
    iconLine('节/周', time, '◷') + iconLine('上课地点', room) + '</div>';

test('icon timetable without title class keeps the complete course name', () => {
    const [course] = parser.parseLoadedPage(doc(grid(iconBlock())));
    assert.deepEqual(course, {
        name: '数字影音技术', day: 3, weeks: [1,2,3,4,5,6,7,8,9,10,11],
        teacher: '教师甲', position: '教学楼A301', startSection: 3, endSection: 4
    });
});

test('name does not lose its final character when there is no trailing decoration', () => {
    const html = iconBlock('网络技术').replace('<font>网络技术★</font>', '<font>网络技术</font>');
    assert.equal(parser.parseLoadedPage(doc(grid(html)))[0].name, '网络技术');
});

test('course names containing the word period are not confused with schedule metadata', () => {
    assert.equal(parser.parseLoadedPage(doc(grid(iconBlock('数字节目制作'))))[0].name, '数字节目制作');
});

test('plain heading span and full-width odd/even schedule are supported', () => {
    const html = iconBlock('课程Ｉ', '（３－４节）１－１１周（单）').replace('<font>课程Ｉ★</font>', '课程Ｉ');
    const [course] = parser.parseLoadedPage(doc(grid(html)));
    assert.equal(course.name, '课程Ｉ');
    assert.deepEqual(course.weeks, [1,3,5,7,9,11]);
});

test('icon metadata is not mistaken for a missing room or teacher', () => {
    const html = iconBlock().replace(iconLine('上课地点', '教学楼A301'), '').replace(iconLine('教师', '教师甲'), '');
    const [course] = parser.parseLoadedPage(doc(grid(html)));
    assert.equal(course.position, '');
    assert.equal(course.teacher, '');
});

test('blank icon fields remain blank rather than borrowing the next field', () => {
    const [course] = parser.parseLoadedPage(doc(grid(iconBlock('测试课', '(1-2节)1-8周', '', ''))));
    assert.equal(course.position, '');
    assert.equal(course.teacher, '');
});

test('empty legacy title element can use the separate heading span', () => {
    const html = iconBlock().replace('<span><font>数字影音技术★</font></span>', '<span class="title"></span><span><font>数字影音技术◆</font></span>');
    assert.equal(parser.parseLoadedPage(doc(grid(html)))[0].name, '数字影音技术');
});

test('title p is excluded from positional field fallback', () => {
    const html = '<div class="timetable_con"><p class="title">测试课</p><p>(1-2节)1-8周</p><p>教学楼A301</p><p>教师甲</p></div>';
    const [course] = parser.parseLoadedPage(doc(grid(html)));
    assert.equal(course.teacher, '教师甲');
    assert.equal(course.position, '教学楼A301');
});

test('reported missing closest method is reproduced by a limited DOM', () => {
    const document = limitedDom(grid(iconBlock()), {methods: ['closest'], collections: false});
    assert.equal(typeof document.querySelector('p').closest, 'undefined');
    const [course] = parser.parseLoadedPage(document);
    assert.equal(course.name, '数字影音技术');
    assert.equal(course.teacher, '教师甲');
    assert.equal(course.position, '教学楼A301');
    assert.deepEqual(course.weeks, [1,2,3,4,5,6,7,8,9,10,11]);
});

test('limited DOM excludes nested title p and does not mutate the loaded page', () => {
    const html = '<div class="timetable_con"><div class="title"><p>测试课★</p></div>' +
        iconLine('节/周', '(1-2节)1-8周', '◷') + iconLine('上课地点', '教学楼A301') + iconLine('教师', '教师甲') + '</div>';
    const document = limitedDom(grid(html));
    assert.equal(typeof document.querySelectorAll('p').forEach, 'undefined');
    assert.equal(document.querySelectorAll('p')[Symbol.iterator], undefined);
    const before = document.toString();
    const [course] = parser.parseLoadedPage(document);
    assert.equal(course.name, '测试课');
    assert.equal(course.teacher, '教师甲');
    assert.equal(course.position, '教学楼A301');
    assert.equal(document.toString(), before);
});

test('limited DOM also supports list mode and non-iterable child collections', () => {
    const html = '<button id="shcPDF" data-type="list"></button><table id="kblist_table"><tbody>' +
        '<tr><th>星期三</th></tr><tr><td>第3-4节</td><td>' + iconBlock() + '</td></tr></tbody></table>';
    const [course] = parser.parseLoadedPage(limitedDom(html));
    assert.equal(course.name, '数字影音技术');
    assert.equal(course.day, 3);
    assert.equal(course.startSection, 3);
    assert.equal(course.endSection, 4);
});

test('reported missing querySelectorAll works without any DOM selector method', () => {
    const document = basicDom(grid(iconBlock()), {denyMethods: false});
    assert.equal(document.querySelectorAll, undefined);
    const [course] = parser.parseLoadedPage(document);
    assert.equal(course.name, '数字影音技术');
    assert.equal(course.position, '教学楼A301');
    assert.equal(course.teacher, '教师甲');
    assert.deepEqual(course.weeks, [1,2,3,4,5,6,7,8,9,10,11]);
});

test('a p element with no querySelectorAll does not cause the reported node error', () => {
    const document = doc(grid(iconBlock()));
    for (const p of document.querySelectorAll('p')) Object.defineProperty(p, 'querySelectorAll', {value: undefined});
    assert.equal(parser.parseLoadedPage(document)[0].name, '数字影音技术');
});

test('all selector methods may throw; whitespace/comment children are never treated as elements', () => {
    const html = '\n<!-- heading -->\n' + iconBlock().replace('<span><font>', '\n<!-- name -->\n<span><font>');
    assert.equal(parser.parseLoadedPage(basicDom(grid(html)))[0].name, '数字影音技术');
});

test('basic DOM reads nested title and multiline name without needing parent methods', () => {
    const html = '<div class="timetable_con"><div class="title"><p>新媒体<br>产品项目管理★</p></div>' +
        iconLine('节/周', '(11-12节)6-7周', '◷') + iconLine('上课地点', '明理9-301') + iconLine('教师', '教师甲') + '</div>';
    const [course] = parser.parseLoadedPage(basicDom(grid(html)));
    assert.equal(course.name, '新媒体产品项目管理');
    assert.deepEqual(course.weeks, [6,7]);
    assert.equal(course.startSection, 11);
    assert.equal(course.endSection, 12);
    assert.equal(course.position, '明理9-301');
});

test('basic DOM list handles rowspan and week-only fields', () => {
    const html = '<button id="shcPDF" data-type="list"></button><table id="kblist_table"><tbody>' +
        '<tr><th>星期四</th></tr><tr><td rowspan="2">第11-12节</td><td>' + iconBlock('晚课甲', '6-7周') + '</td></tr>' +
        '<tr><td>' + iconBlock('晚课乙', '(11-12节)9周') + '</td></tr></tbody></table>';
    assert.deepEqual(parser.parseLoadedPage(basicDom(html)).map(c => [c.name,c.day,c.startSection,c.endSection,c.weeks]),
        [['晚课甲',4,11,12,[6,7]], ['晚课乙',4,11,12,[9]]]);
});

test('missing or throwing getAttribute uses the read-only attribute collection', () => {
    for (const getter of [undefined, () => { throw new Error('blocked getter'); }]) {
        const document = doc(grid(iconBlock()));
        const nodes = [...document.querySelectorAll('*')];
        for (const node of nodes) Object.defineProperty(node, 'getAttribute', {value: getter, configurable: true});
        const [course] = parser.parseLoadedPage(document);
        assert.equal(course.name, '数字影音技术');
        assert.equal(course.day, 3);
        assert.equal(course.position, '教学楼A301');
        assert.equal(course.teacher, '教师甲');
    }
});

test('basic DOM same-origin iframe works and inaccessible frames are ignored safely', () => {
    const outer = doc('<iframe id="unavailable"></iframe><iframe id="loaded"></iframe>');
    Object.defineProperty(outer.querySelector('#unavailable'), 'contentDocument', {get() { throw new Error('cross origin'); }});
    Object.defineProperty(outer.querySelector('#loaded'), 'contentDocument', {value: basicDom(grid(iconBlock()))});
    assert.equal(parser.parseLoadedPage(outer)[0].name, '数字影音技术');
});

test('a cyclic node collection stops import with an actionable message', () => {
    const root = {nodeType: 9};
    const element = {nodeType: 1, tagName: 'DIV', childNodes: {length:1, 0:root}};
    root.childNodes = {length:1, 0:element};
    assert.throws(() => parser.parseLoadedPage(root), /网页节点结构异常/);
});

test('oversized node collections stop rather than freezing or saving incomplete courses', () => {
    assert.throws(() => parser.parseLoadedPage({nodeType:9, childNodes:{length:50001}}), /节点过多/);
});

test('XMUT adapter never invokes selector or mutation APIs on page nodes', () => {
    assert.doesNotMatch(source, /\.(?:querySelectorAll|querySelector|closest|matches|cloneNode|remove|getElementsByTagName|getElementsByClassName|getElementById)\s*\(/);
});

test('icon list keeps combined period/week values and rowspan continuation', () => {
    const html = '<button id="shcPDF" data-type="list"></button><table id="kblist_table"><tbody>' +
        '<tr><th>星期三</th></tr><tr><td rowspan="2">第3-4节</td><td>' + iconBlock() + '</td></tr>' +
        '<tr><td>' + iconBlock('另一课程', '(3-4节)12-16周') + '</td></tr></tbody></table>';
    const courses = parser.parseLoadedPage(doc(html));
    assert.deepEqual(courses.map(c => [c.name, c.day, c.startSection, c.endSection]), [
        ['数字影音技术',3,3,4], ['另一课程',3,3,4]
    ]);
    assert.deepEqual(courses[1].weeks, [12,13,14,15,16]);
});

test('icon list with week-only rows still takes periods from the row header', () => {
    const html = '<table id="kblist_table"><tbody><tr><th>星期三</th></tr><tr><td>第3-4节</td><td>' +
        iconBlock('测试课', '1-11周') + '</td></tr></tbody></table>';
    const [course] = parser.parseLoadedPage(doc(html));
    assert.equal(course.startSection, 3);
    assert.equal(course.endSection, 4);
    assert.equal(course.weeks.length, 11);
});

test('conflicting row periods and course periods do not silently import wrong times', () => {
    const html = '<table id="kblist_table"><tbody><tr><th>星期三</th></tr><tr><td>第1-2节</td><td>' +
        iconBlock() + '</td></tr></tbody></table>';
    assert.throws(() => parser.parseLoadedPage(doc(html)), /节次/);
});

test('class or teacher metadata alone must not become a course title', () => {
    const malformed = iconBlock().replace('<span><font>数字影音技术★</font></span>', '');
    assert.throws(() => parser.parseLoadedPage(doc(grid(malformed))), /课程名称无法识别/);
});

test('unknown detail labels must not be used to invent a missing course name', () => {
    const malformed = iconBlock().replace('<span><font>数字影音技术★</font></span>', iconLine('其他未知字段', '不是课程名称'));
    assert.throws(() => parser.parseLoadedPage(doc(grid(malformed))), /课程名称无法识别/);
});

test('malformed course prevents importing only the remaining valid courses', () => {
    const malformed = iconBlock('未知格式', '(3-4节)未知周次');
    assert.throws(() => parser.parseLoadedPage(doc(grid(iconBlock() + malformed))), /未知格式/);
});

test('classless icon courses inside a same-origin VPN iframe are readable', () => {
    const outer = doc('<iframe></iframe>');
    Object.defineProperty(outer.querySelector('iframe'), 'contentDocument', {value: doc(grid(iconBlock()))});
    assert.equal(parser.parseLoadedPage(outer)[0].name, '数字影音技术');
});

async function run(html, {confirm = true, failSave = false, limited = false, basic = false} = {}) {
    const calls = [];
    await vm.runInNewContext(source, {
        document: basic ? basicDom(html) : limited ? limitedDom(html) : doc(html),
        window: {
            shiguangBridge: {showToast: message => calls.push(['toast', message]), notifyTaskCompletion: () => calls.push(['complete'])},
            shiguangBridgePromise: {
                showAlert: async (title, message) => { calls.push(['alert', title, message]); return confirm; },
                saveImportedCourses: async payload => { calls.push(['save', JSON.parse(payload)]); if (failSave) throw new Error('存储失败'); }
            }
        },
        fetch() { throw new Error('不得重新获取登录页面或上传课表'); }
    });
    return calls;
}

test('successful icon import uses the loaded page and saves before completing', async () => {
    const calls = await run(grid(iconBlock()));
    assert.equal(calls[0][1], '确认导入课表');
    assert.match(calls[0][2], /课程示例：数字影音技术/);
    assert.equal(calls[1][0], 'save');
    assert.equal(calls[1][1][0].name, '数字影音技术');
    assert.equal(calls.at(-1)[0], 'complete');
});

test('missing names or cancellation never save; failed saves never announce success', async () => {
    const malformed = iconBlock().replace('<span><font>数字影音技术★</font></span>', '');
    const invalid = await run(grid(iconBlock() + malformed));
    const cancelled = await run(grid(iconBlock()), {confirm: false});
    const failed = await run(grid(iconBlock()), {failSave: true});
    for (const calls of [invalid, cancelled]) assert.equal(calls.some(c => c[0] === 'save'), false);
    for (const calls of [invalid, cancelled, failed]) assert.equal(calls.some(c => c[0] === 'complete'), false);
    assert.match(failed.at(-1)[2], /存储失败/);
});

test('limited DOM import saves before completing; malformed input still does not save', async () => {
    const calls = await run(grid(iconBlock()), {limited: true});
    assert.equal(calls[0][1], '确认导入课表');
    assert.equal(calls[1][0], 'save');
    assert.equal(calls[1][1][0].name, '数字影音技术');
    assert.equal(calls.at(-1)[0], 'complete');
    const malformed = iconBlock().replace('<span><font>数字影音技术★</font></span>', '');
    const invalid = await run(grid(iconBlock() + malformed), {limited: true});
    assert.equal(invalid.some(c => c[0] === 'save' || c[0] === 'complete'), false);
    assert.match(invalid.at(-1)[2], /课程名称无法识别/);
});

test('basic DOM bridge still waits for confirmation and successful storage', async () => {
    const success = await run(grid(iconBlock()), {basic: true});
    assert.deepEqual(success.map(c => c[0]), ['alert','save','toast','complete']);
    const cancelled = await run(grid(iconBlock()), {basic: true, confirm: false});
    const malformed = iconBlock().replace('<span><font>数字影音技术★</font></span>', '');
    const invalid = await run(grid(iconBlock() + malformed), {basic: true});
    for (const calls of [cancelled, invalid]) assert.equal(calls.some(c => c[0] === 'save' || c[0] === 'complete'), false);
    const failed = await run(grid(iconBlock()), {basic: true, failSave: true});
    assert.equal(failed.some(c => c[0] === 'complete'), false);
    assert.match(failed.at(-1)[2], /存储失败/);
});
