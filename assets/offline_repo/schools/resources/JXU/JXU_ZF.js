// 嘉兴大学正方教务导入适配器 v2 (2026-09-28)。只读取已加载的课表，不读取账号密码。
// 上游格式参考：https://github.com/XingHeYuZhuan/shiguang_warehouse
(function () {
    'use strict';
    function normalize(value) {
        return String(value || '').replace(/[０-９]/g, c => String(c.charCodeAt(0) - 65296))
            .replace(/（/g, '(').replace(/）/g, ')').replace(/[‐‑–—－~～至]/g, '-')
            .replace(/[，、；;]/g, ',').replace(/：/g, ':').replace(/\s+/g, ' ').trim();
    }
    function text(node) { return normalize(node && node.textContent); }
    function parserSections(value) {
        const match = normalize(value).replace(/\s/g, '').match(/^\(?第?(\d+)(?:-(\d+))?节?\)?$/);
        if (!match) return [];
        const start = Number(match[1]), end = Number(match[2] || match[1]);
        if (start < 1 || end < start || end > 40) return [];
        return Array.from({ length: end - start + 1 }, (_, i) => start + i);
    }
    function parserWeeks(value) {
        const source = normalize(value).replace(/^(?:上课时间|周次|周数|时间)\s*:?\s*/, '')
            .replace(/\s|周|第/g, '');
        if (!source) return [];
        const weeks = new Set();
        for (const segment of source.split(',')) {
            const match = segment.match(/^(\d+)(?:-(\d+))?(?:\(([单双])\)|([单双]))?$/);
            if (!match) return [];
            const start = Number(match[1]), end = Number(match[2] || match[1]);
            const parity = match[3] || match[4];
            if (start < 1 || end < start || end > 60) return [];
            for (let i = start; i <= end; i++) {
                if (parity === '单' && i % 2 !== 1 || parity === '双' && i % 2 !== 0) continue;
                weeks.add(i);
            }
        }
        return Array.from(weeks).sort((a, b) => a - b);
    }
    function parserInfo(value) {
        const source = normalize(value);
        const match = source.match(/\(?\s*第?\s*(\d+\s*(?:-\s*\d+)?)\s*节\s*\)?/);
        if (!match) return [[], []];
        return [parserSections(match[1]), parserWeeks(source.replace(match[0], ''))];
    }
    function field(node, kind, fallbackIndex) {
        const lines = Array.from(node.querySelectorAll('p'));
        const label = kind === 'teacher' ? /^(?:教师|任课教师|授课教师)\s*:?\s*/ : /^(?:上课地点|教学地点|教室|地点)\s*:?\s*/;
        const fallback = lines[fallbackIndex];
        // 字段缺失时不能把下一行的“教师”误当“地点”。
        const line = lines.find(p => label.test(text(p))) ||
            (fallback && !/^(?:教师|任课教师|授课教师|上课地点|教学地点|教室|地点|周次|周数)\s*:/.test(text(fallback)) ? fallback : null);
        return text(line).replace(label, '').trim();
    }
    function course(node, day, sections, weeks) {
        const name = text(node.querySelector('.title')).replace(/[●★○]/g, '').trim();
        if (!name) throw new Error('有课程名称无法识别，未替换原课表。');
        if (!(day >= 1 && day <= 7) || !sections.length || !weeks.length) {
            throw new Error(name + '的星期、节次或周次无法识别，未替换原课表。请切换教务网页的表格/列表视图后重试。');
        }
        // 地点或教师暂未安排不等于没有课程。
        return { name, day, weeks, teacher: field(node, 'teacher', 2),
            position: field(node, 'position', 1), startSection: sections[0], endSection: sections[sections.length - 1] };
    }
    function parserTable(doc) {
        const results = [];
        for (const td of doc.querySelectorAll('#kbgrid_table_0 td')) {
            const nodes = Array.from(td.querySelectorAll('.timetable_con'));
            if (!nodes.length && td.querySelector('.title')) nodes.push(td);
            for (const node of nodes) {
                const info = Array.from(node.querySelectorAll('p')).find(p => /节/.test(text(p)));
                const parsed = parserInfo(text(info));
                const day = Number((td.id.match(/^(\d+)-/) || [])[1]);
                results.push(course(node, day, parsed[0], parsed[1]));
            }
        }
        return results;
    }
    function parserList(doc) {
        const results = [];
        const bodies = Array.from(doc.querySelectorAll('#kblist_table tbody'));
        bodies.forEach((body, index) => {
            const heading = text(body.querySelector('tr'));
            const dayMatch = heading.match(/(?:星期|周)([一二三四五六日天1-7])/);
            const labels = '一二三四五六日';
            let day = dayMatch ? (dayMatch[1] === '天' ? 7 : labels.indexOf(dayMatch[1]) + 1 || Number(dayMatch[1])) : 0;
            // 七个星期 tbody 或前面多一个表头 tbody；不再跳过每个 tbody 的第一门课。
            if (!day && (bodies.length === 7 || bodies.length === 8)) day = index + (bodies.length === 7 ? 1 : 0);
            let sections = [];
            for (const row of body.querySelectorAll('tr')) {
                const cells = Array.from(row.children).filter(n => n.tagName === 'TD');
                if (!cells.length) continue;
                if (!cells[0].querySelector('.title')) sections = parserSections(text(cells[0]));
                for (const cell of cells) {
                    const nodes = Array.from(cell.querySelectorAll('.timetable_con'));
                    if (!nodes.length && cell.querySelector('.title')) nodes.push(cell);
                    for (const node of nodes) {
                        const lines = Array.from(node.querySelectorAll('p'));
                        const info = lines.find(p => /(?:周次|周数|\d\s*周|\d\s*\(\s*[单双])/.test(text(p))) || lines[0];
                        results.push(course(node, day, sections, parserWeeks(text(info))));
                    }
                }
            }
        });
        return results;
    }
    function findDocuments(root, result, depth) {
        if (!root || depth > 4 || result.indexOf(root) >= 0 || result.length > 20) return;
        result.push(root);
        for (const frame of root.querySelectorAll('iframe, frame')) {
            try { findDocuments(frame.contentDocument, result, depth + 1); } catch (_) { /* 不绕过跨域限制 */ }
        }
    }
    function parseLoadedPage(root) {
        const docs = [];
        findDocuments(root, docs, 0);
        for (const doc of docs) {
            const type = doc.querySelector('#shcPDF');
            const listFirst = type && type.getAttribute('data-type') === 'list';
            const parsers = listFirst ? [parserList, parserTable] : [parserTable, parserList];
            for (const parser of parsers) {
                const courses = parser(doc);
                if (courses.length) {
                    const unique = new Map();
                    courses.forEach(c => unique.set(JSON.stringify(c), c));
                    return Array.from(unique.values());
                }
            }
        }
        throw new Error('当前页面未识别到课程。请登录后进入“学生课表查询”，选择学年学期并点击查询，等课程显示后再导入。原课表不会被清空。');
    }
    async function runImportFlow() {
        const bridge = window.shiguangBridge;
        const promise = window.shiguangBridgePromise;
        try {
            // 不重新 fetch 地址，以免得到登录页/空壳页或丢失用户已选学期。
            const courses = parseLoadedPage(document);
            const first = Math.min.apply(null, courses.map(c => c.weeks[0]));
            const last = Math.max.apply(null, courses.map(c => c.weeks[c.weeks.length - 1]));
            const confirmed = await promise.showAlert('确认导入课表',
                '已识别 ' + courses.length + ' 条上课安排，覆盖第 ' + first + '–' + last + ' 周。\n确认后替换所选目标课表的课程，并自动切换到该课表。开学日期和作息设置保持不变。', '确认导入');
            if (!confirmed) return;
            await promise.saveImportedCourses(JSON.stringify(courses));
            bridge.showToast('课程导入成功，共 ' + courses.length + ' 条上课安排。');
            bridge.notifyTaskCompletion();
        } catch (error) {
            await promise.showAlert('导入未完成', String(error.message || error), '知道了');
        }
    }
    if (typeof module !== 'undefined' && module.exports) {
        module.exports = { parserSections, parserWeeks, parserInfo, parserTable, parserList, parseLoadedPage, runImportFlow };
    } else {
        return runImportFlow();
    }
})();
