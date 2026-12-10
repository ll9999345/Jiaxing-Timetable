// 厦门理工学院正方适配器：已登录页面同源课程接口优先，基础 DOM 解析兜底。
// 上游格式参考：https://github.com/XingHeYuZhuan/shiguang_warehouse
// 图标格式参考：https://gist.github.com/leoleoasd/6ad8c94a0450c60af97990a7dcfd1c5d
// 数组方法污染及 API 字段参考：ShiGuangSchedule/shiguang_warehouse resources/UJS/ujs_zhengfang_v9.0.js
// 作息接口字段参考：zaochih/zf-to-ics extension/content.js、extension/lib.js
(function () {
    'use strict';
    // 正方 zftal 会把 filter/some/every 的回调参数改成 (index,value)。不修改网页原型。
    function arrayFilter(list, predicate) {
        const result = [];
        for (let i = 0; i < list.length; i++) if (predicate(list[i], i)) result.push(list[i]);
        return result;
    }
    function arrayFind(list, predicate) {
        for (let i = 0; i < list.length; i++) if (predicate(list[i], i)) return list[i];
        return undefined;
    }
    function arraySome(list, predicate) { return arrayFind(list, predicate) !== undefined; }
    function arrayMap(list, transform) {
        const result = [];
        for (let i = 0; i < list.length; i++) result.push(transform(list[i], i));
        return result;
    }
    function normalize(value) {
        return String(value || '').replace(/[０-９]/g, c => String(c.charCodeAt(0) - 65296))
            .replace(/（/g, '(').replace(/）/g, ')').replace(/[‐‑–—－~～至]/g, '-')
            .replace(/[，、；;]/g, ',').replace(/：/g, ':').replace(/\s+/g, ' ').trim();
    }
    function tag(node) {
        if (!node || node.nodeType !== 1) return '';
        return String(node.tagName || node.nodeName || '').toUpperCase();
    }
    function attribute(node, name) {
        if (!tag(node)) return '';
        // 属性 getter 也可能被代理包装；缺少方法时从基础属性集合读取。
        if (typeof node.getAttribute === 'function') {
            try {
                const value = node.getAttribute(name);
                if (value != null) return String(value);
            } catch (_) { /* 使用只读属性集合，不修改原网页 */ }
        }
        const attributes = node.attributes;
        if (attributes && attributes.length) {
            for (let i = 0; i < attributes.length; i++) {
                const item = attributes[i];
                if (item && String(item.name || item.nodeName).toLowerCase() === name) {
                    return String(item.value != null ? item.value : item.nodeValue || '');
                }
            }
        }
        // 某些对象的 id/className getter 内部仍会调用缺失的 getAttribute。
        try {
            if (name === 'id' && typeof node.id === 'string') return node.id;
            if (name === 'class' && typeof node.className === 'string') return node.className;
        } catch (_) { /* 没有该属性，不向页面写入补丁 */ }
        return '';
    }
    function children(node) {
        if (!node) return [];
        const list = node.childNodes || node.children;
        const result = [];
        if (list && Number.isFinite(list.length)) {
            if (list.length > 50000) throw new Error('网页节点过多，未替换原课表。请切换列表视图重试。');
            for (let i = 0; i < list.length; i++) if (list[i]) result.push(list[i]);
        } else if (node.documentElement && node.documentElement !== node) {
            result.push(node.documentElement);
        }
        return result;
    }
    function elements(node) { return arrayFilter(children(node), child => tag(child)); }
    function findAll(root, predicate, exclude) {
        const result = [], pending = children(root).reverse(), seen = new Set();
        // 只用基础节点属性遍历；不调用任何 querySelector/matches/closest 等网页方法。
        while (pending.length) {
            const node = pending.pop();
            if (seen.has(node)) throw new Error('网页节点结构异常，未替换原课表。请切换列表视图重试。');
            seen.add(node);
            if (seen.size > 50000) throw new Error('网页节点过多，未替换原课表。请切换列表视图重试。');
            if (exclude && exclude(node)) continue;
            if (tag(node) && predicate(node)) result.push(node);
            const nested = children(node);
            for (let i = nested.length - 1; i >= 0; i--) pending.push(nested[i]);
        }
        return result;
    }
    function first(root, predicate) { return findAll(root, predicate)[0] || null; }
    function byId(root, id) { return first(root, node => attribute(node, 'id') === id); }
    function byClass(root, name) { return findAll(root, node => hasClass(node, name)); }
    function byTag(root, name) { return findAll(root, node => tag(node) === name); }
    function text(node) { return lineValue(node, false); }
    function hasClass(node, name) {
        const classes = attribute(node, 'class');
        return (' ' + normalize(classes) + ' ').indexOf(' ' + name + ' ') >= 0;
    }
    function labelKind(value) {
        const label = normalize(value).replace(/:$/, '').trim();
        if (/^(?:课程名|课程名称)$/.test(label)) return 'name';
        if (/^(?:节\/周|节次\/周次|上课时间|节次|周次|周数|时间)$/.test(label)) return 'time';
        if (/^(?:教师|任课教师|授课教师)$/.test(label)) return 'teacher';
        if (/^(?:上课地点|教学地点|教室|地点)$/.test(label)) return 'position';
        if (/^(?:教学班|教学班名称|选课课号|课程代码|课程性质|课程类别|考核方式|学分|学时|人数)$/.test(label)) return 'metadata';
        return '';
    }
    function lineKind(node) {
        if (!tag(node)) return '';
        for (const marker of [node].concat(findAll(node, child =>
            attribute(child, 'title') || attribute(child, 'data-original-title')))) {
            const kind = labelKind(attribute(marker, 'title') || attribute(marker, 'data-original-title'));
            if (kind) return kind;
        }
        const prefix = text(node).match(/^([^:]{1,8}):/);
        return prefix ? labelKind(prefix[1]) : '';
    }
    function lineValue(node, stripIcons = true) {
        if (!node) return '';
        const pending = [node], seen = new Set();
        let value = '';
        while (pending.length) {
            const current = pending.pop();
            if (seen.has(current) || seen.size > 50000) throw new Error('网页节点结构异常，未替换原课表。');
            seen.add(current);
            if (current.nodeType === 3 || current.nodeType === 4) {
                value += current.nodeValue || current.textContent || '';
                continue;
            }
            const name = tag(current);
            if (!name || ['SVG', 'SCRIPT', 'STYLE'].indexOf(name) >= 0) continue;
            if (stripIcons && arraySome(['glyphicon', 'iconfont', 'fa', 'fas', 'far'], icon => hasClass(current, icon))) continue;
            const label = labelKind(attribute(current, 'title') || attribute(current, 'data-original-title'));
            if (stripIcons && label && /^[\s\uE000-\uF8FF\u2300-\u23FF\u25A0-\u26FF]*$/.test(current.textContent || '')) continue;
            const nested = children(current);
            if (!nested.length) value += current.textContent || '';
            for (let i = nested.length - 1; i >= 0; i--) pending.push(nested[i]);
        }
        return normalize(value);
    }
    function detailLines(node) {
        return arrayFilter(findAll(node, child => tag(child) === 'P', child => hasClass(child, 'title')),
            p => lineKind(p) !== 'name');
    }
    function courseName(node) {
        const clean = value => normalize(value).replace(/^〖调〗\s*/, '').replace(/[●★○☆◆◇]+\s*$/, '').trim();
        const explicit = first(node, child => hasClass(child, 'title'));
        const named = clean(lineValue(explicit));
        if (named) return named;
        // 部分正方页面没有 .title；课程名是课程块首个独立 span/font。
        // 不从整个课程块取文本，避免把教师、教学班、学分等误当课程名。
        for (const heading of elements(node)) {
            if (!['SPAN', 'P', 'FONT'].includes(tag(heading))) continue;
            const kind = lineKind(heading);
            // 无标签的 p 是详情行，不尝试从详情行猜测缺失课程名。
            if (tag(heading) === 'P' && kind !== 'name') return '';
            if (kind && kind !== 'name') continue;
            const value = clean(lineValue(heading)).replace(/^(?:课程名称|课程名)\s*:\s*/, '');
            if (!value) continue;
            if (/^\(?第?\d+(?:\s*-\s*\d+)?\s*(?:节|周)/.test(value) || /^\d+(?:[.,-]\d+)*$/.test(value) ||
                /^[\s\uE000-\uF8FF\u2300-\u23FF\u25A0-\u26FF]+$/.test(value)) return '';
            return value;
        }
        return '';
    }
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
    function fieldFromLines(lines, kind, fallbackIndex) {
        const label = kind === 'teacher' ? /^(?:教师|任课教师|授课教师)\s*(?::\s*|$)/ : /^(?:上课地点|教学地点|教室|地点)\s*(?::\s*|$)/;
        const labelled = arrayFind(lines, p => lineKind(p) === kind || label.test(text(p)));
        if (labelled) return lineValue(labelled).replace(label, '').trim();
        // 图标字段可能调序或增加“教学班/考核/学分”行，缺失字段不能按行号猜测。
        if (arraySome(lines, p => lineKind(p))) return '';
        const fallback = lines[fallbackIndex];
        return lineValue(fallback).replace(label, '').trim();
    }
    function course(node, day, sections, weeks, lines = detailLines(node)) {
        const name = courseName(node);
        if (!name) throw new Error('有课程名称无法识别，未替换原课表。请切换教务网页的“列表”视图后重试。');
        if (!(day >= 1 && day <= 7) || !sections.length || !weeks.length) {
            throw new Error(name + '的星期、节次或周次无法识别，未替换原课表。请切换教务网页的表格/列表视图后重试。');
        }
        // 地点或教师暂未安排不等于没有课程。
        return { name, day, weeks, teacher: fieldFromLines(lines, 'teacher', 2),
            position: fieldFromLines(lines, 'position', 1), startSection: sections[0], endSection: sections[sections.length - 1] };
    }
    function arrangements(node, day, rowSections = []) {
        const lines = detailLines(node), times = [];
        for (let i = 0; i < lines.length; i++) {
            if (lineKind(lines[i]) === 'time' || /\d\s*(?:-\s*\d+)?\s*节/.test(text(lines[i]))) times.push(i);
        }
        if (!times.length && rowSections.length && lines.length) times.push(0);
        if (!times.length) return [course(node, day, [], [])]; // 明确失败，不能漏掉坏格式。
        const result = [], common = lines.slice(0, times[0]);
        for (let i = 0; i < times.length; i++) {
            const start = times[i], end = i + 1 < times.length ? times[i + 1] : lines.length;
            const local = times.length === 1 ? lines : lines.slice(start, end);
            const value = lineValue(lines[start]), parsed = parserInfo(value);
            const sections = parsed[0].length ? parsed[0] : rowSections;
            if (rowSections.length && parsed[0].length && arraySome(parsed[0], section => rowSections.indexOf(section) < 0)) {
                throw new Error(courseName(node) + '的节次与列表行不一致，未替换原课表。请切换表格视图后重试。');
            }
            const item = course(node, day, sections, parsed[0].length ? parsed[1] : parserWeeks(value), local);
            // 标题前后的公共标记可共享；绝不拿上一条安排的地点/教师填下一条。
            if (times.length > 1) {
                if (!item.teacher && !arraySome(local, p => lineKind(p) === 'teacher')) item.teacher = fieldFromLines(common, 'teacher', -1);
                if (!item.position && !arraySome(local, p => lineKind(p) === 'position')) item.position = fieldFromLines(common, 'position', -1);
            }
            result.push(item);
        }
        return result;
    }
    function parserTable(doc) {
        const results = [];
        for (const td of byTag(byId(doc, 'kbgrid_table_0'), 'TD')) {
            const nodes = byClass(td, 'timetable_con');
            if (!nodes.length && first(td, child => hasClass(child, 'title'))) nodes.push(td);
            for (const node of nodes) {
                const day = Number((attribute(td, 'id').match(/^(\d+)-/) || [])[1]);
                for (const item of arrangements(node, day)) results.push(item);
            }
        }
        return results;
    }
    function parserList(doc) {
        const results = [];
        const bodies = byTag(byId(doc, 'kblist_table'), 'TBODY');
        for (let index = 0; index < bodies.length; index++) {
            const body = bodies[index];
            const heading = text(first(body, child => tag(child) === 'TR'));
            const dayMatch = heading.match(/(?:星期|周)([一二三四五六日天1-7])/);
            const labels = '一二三四五六日';
            let day = dayMatch ? (dayMatch[1] === '天' ? 7 : labels.indexOf(dayMatch[1]) + 1 || Number(dayMatch[1])) : 0;
            // 七个星期 tbody 或前面多一个表头 tbody；不再跳过每个 tbody 的第一门课。
            if (!day && (bodies.length === 7 || bodies.length === 8)) day = index + (bodies.length === 7 ? 1 : 0);
            let sections = [];
            for (const row of byTag(body, 'TR')) {
                const cells = arrayFilter(elements(row), n => tag(n) === 'TD');
                if (!cells.length) continue;
                if (!first(cells[0], child => hasClass(child, 'timetable_con') || hasClass(child, 'title'))) sections = parserSections(text(cells[0]));
                for (const cell of cells) {
                    const nodes = byClass(cell, 'timetable_con');
                    if (!nodes.length && first(cell, child => hasClass(child, 'title'))) nodes.push(cell);
                    for (const node of nodes) {
                        for (const item of arrangements(node, day, sections)) results.push(item);
                    }
                }
            }
        }
        return results;
    }
    function findDocuments(root, result, depth) {
        if (!root || depth > 4 || result.indexOf(root) >= 0 || result.length >= 20) return;
        result.push(root);
        for (const frame of findAll(root, node => ['IFRAME', 'FRAME'].includes(tag(node)))) {
            try { findDocuments(frame.contentDocument, result, depth + 1); } catch (_) { /* 不绕过跨域限制 */ }
        }
    }
    function parseLoadedPage(root) {
        const docs = [];
        findDocuments(root, docs, 0);
        for (const doc of docs) {
            const type = byId(doc, 'shcPDF');
            const listFirst = type && attribute(type, 'data-type') === 'list';
            const parsers = listFirst ? [parserList, parserTable] : [parserTable, parserList];
            for (const parser of parsers) {
                const courses = parser(doc);
                if (courses.length) {
                    const unique = new Map();
                    for (const c of courses) unique.set(JSON.stringify(c), c);
                    return Array.from(unique.values());
                }
            }
        }
        throw new Error('当前页面未识别到课程。请登录后进入“学生课表查询”，选择学年学期并点击查询，等课程显示后再导入。原课表不会被清空。');
    }
    function parseApiCourses(data) {
        if (!data || !Array.isArray(data.kbList)) throw new Error('教务接口未返回完整课程列表。');
        if (!data.kbList.length) throw new Error('所选学期的教务接口返回空课表，原课表已保留。');
        const unique = new Map();
        for (const raw of data.kbList) {
            if (!raw || typeof raw !== 'object') throw new Error('教务课程记录不完整，原课表已保留。');
            const name = normalize(raw.kcmc), day = Number(raw.xqj);
            const sections = parserSections(raw.jcs || raw.jc), weeks = parserWeeks(raw.zcd);
            if (!name || !Number.isInteger(day) || !(day >= 1 && day <= 7) || !sections.length || !weeks.length) {
                throw new Error((name || '某门课程') + '的星期、节次或周次不完整，未替换原课表。');
            }
            const item = {name, day, weeks, teacher:normalize(raw.xm), position:normalize(raw.cdmc),
                startSection:sections[0], endSection:sections[sections.length - 1]};
            unique.set(JSON.stringify(item), item);
        }
        return Array.from(unique.values());
    }
    function parseApiTimeSlots(data, courses) {
        if (!Array.isArray(data) || !data.length) throw new Error('教务作息数据不可用。');
        const result = [], numbers = new Set();
        function time(value) {
            const match = normalize(value).match(/^(\d{1,2}):(\d{2})(?::00)?$/);
            if (!match || Number(match[1]) > 23 || Number(match[2]) > 59) throw new Error('教务作息时间格式不完整。');
            return match[1].padStart(2, '0') + ':' + match[2];
        }
        for (const raw of data) {
            const number = Number(normalize(raw && raw.jcmc).replace(/^第|节$/g, ''));
            if (!Number.isInteger(number) || number < 1 || number > 40 || numbers.has(number)) throw new Error('教务作息节次无效或重复。');
            const startTime = time(raw.qssj), endTime = time(raw.jssj);
            if (startTime >= endTime) throw new Error('教务作息开始时间必须早于结束时间。');
            numbers.add(number); result.push({number,startTime,endTime});
        }
        result.sort((a,b) => a.number - b.number);
        for (let i = 0; i < result.length; i++) if (result[i].number !== i + 1) throw new Error('教务作息节次不连续。');
        for (const c of courses) if (c.endSection > result.length) throw new Error('教务作息未覆盖所有课程节次。');
        return result;
    }
    function apiContext(root) {
        const docs = []; findDocuments(root, docs, 0);
        for (const doc of docs) {
            try {
                const loc = doc.location || (doc.defaultView && doc.defaultView.location);
                if (!loc || !loc.href) continue;
                const current = new URL(loc.href);
                if (!/^https?:$/.test(current.protocol)) continue;
                const xnmNode = byId(doc, 'xnm'), xqmNode = byId(doc, 'xqm');
                const xnm = normalize(xnmNode && (xnmNode.value || attribute(xnmNode, 'value')));
                const xqm = normalize(xqmNode && (xqmNode.value || attribute(xqmNode, 'value')));
                if (!/^\d{4}$/.test(xnm) || !/^\d{1,2}$/.test(xqm)) continue; // 不猜学年学期。
                let boundary = current.pathname.lastIndexOf('/kbcx/');
                if (boundary < 0) {
                    const jw = current.pathname.lastIndexOf('/jwglxt/');
                    if (jw >= 0) boundary = jw + '/jwglxt'.length;
                }
                if (boundary < 0) continue; // 无法确定 WebVPN 前缀时不拼校内地址。
                const prefix = current.pathname.slice(0, boundary);
                const moduleNode = byId(doc, 'gnmkdm');
                const module = current.searchParams.get('gnmkdm') || (moduleNode && moduleNode.value) || 'N2151';
                if (!/^[A-Za-z0-9_-]{1,40}$/.test(module)) continue;
                const suffix = '?gnmkdm=' + encodeURIComponent(module);
                const courseUrl = new URL(prefix + '/kbcx/xskbcx_cxXsgrkb.html' + suffix, current.origin);
                const slotsUrl = new URL(prefix + '/kbcx/xskbcx_cxRjc.html' + suffix, current.origin);
                if (courseUrl.origin !== current.origin || slotsUrl.origin !== current.origin) continue;
                return {courseUrl:courseUrl.href,slotsUrl:slotsUrl.href,xnm,xqm};
            } catch (_) { /* 不绕过同源限制 */ }
        }
        return null;
    }
    async function postJson(url, context) {
        const controller = typeof AbortController === 'function' ? new AbortController() : null;
        let timer;
        try {
            const operation = (async () => {
                const response = await fetch(url, {method:'POST',credentials:'include',redirect:'error',
                    headers:{'Content-Type':'application/x-www-form-urlencoded;charset=UTF-8','X-Requested-With':'XMLHttpRequest'},
                    body:'xnm=' + encodeURIComponent(context.xnm) + '&xqm=' + encodeURIComponent(context.xqm) + '&kzlx=ck&xsdm=&kclbdm=&xqh_id=1',
                    ...(controller ? {signal:controller.signal} : {})});
                if (!response.ok) throw new Error('教务数据接口暂不可用。');
                return await response.json();
            })();
            const timeout = new Promise((_, reject) => {
                timer = setTimeout(() => { if (controller) controller.abort(); reject(new Error('教务接口读取超时。')); }, 8000);
            });
            return await Promise.race([operation, timeout]);
        } finally { if (timer !== undefined) clearTimeout(timer); }
    }
    async function readImportData(root) {
        const context = typeof fetch === 'function' ? apiContext(root) : null;
        if (context) {
            let data;
            try { data = await postJson(context.courseUrl, context); } catch (_) { /* 页面解析兜底，并在确认框注明 */ }
            if (data && Array.isArray(data.kbList)) {
                // 完整响应中的空/坏记录不回退旧页面，避免导入错误学期或部分课程。
                const courses = parseApiCourses(data);
                let timeSlots = null;
                try { timeSlots = parseApiTimeSlots(await postJson(context.slotsUrl, context), courses); } catch (_) { /* 保留现有作息 */ }
                const practiceCount = Array.isArray(data.sjkList) ? data.sjkList.length : 0;
                return {courses,timeSlots,source:'教务完整课程接口',practiceCount};
            }
        }
        return {courses:parseLoadedPage(root),timeSlots:null,source:'当前网页解析（未取得完整接口数据）',practiceCount:0};
    }
    async function runImportFlow() {
        const bridge = window.shiguangBridge;
        const promise = window.shiguangBridgePromise;
        try {
            const data = await readImportData(document), courses = data.courses;
            const first = Math.min.apply(null, arrayMap(courses, c => c.weeks[0]));
            const last = Math.max.apply(null, arrayMap(courses, c => c.weeks[c.weeks.length - 1]));
            const names = Array.from(new Set(arrayMap(courses, c => c.name)));
            const slotsNote = data.timeSlots ? '\n已读取学校作息：第1节 ' + data.timeSlots[0].startTime + '–' + data.timeSlots[0].endTime + '。仅替换目标课表的默认作息；自定义作息保留。' : '\n未取得完整学校作息，本次保留现有时间。请在作息设置中核对厦理工时间。';
            const practiceNote = data.practiceCount ? '\n另有 ' + data.practiceCount + ' 门集中实践安排没有固定星期/节次，请在教务网页核对并手动添加。' : '';
            const confirmed = await promise.showAlert('确认导入课表',
                '数据来源：' + data.source + '。\n已识别 ' + courses.length + ' 条上课安排，覆盖第 ' + first + '–' + last + ' 周。\n课程示例：' +
                names.slice(0, 5).join('、') + (names.length > 5 ? '等' : '') +
                '。' + slotsNote + practiceNote + '\n请核对后确认。保存成功后替换目标课表课程并切换，开学日期及其他设置不变。', '确认导入');
            if (!confirmed) return;
            if (data.timeSlots) {
                if (typeof promise.saveImportedTimetable !== 'function') throw new Error('请安装新版 APK 后导入学校作息，原课表已保留。');
                await promise.saveImportedTimetable(JSON.stringify({courses,timeSlots:data.timeSlots}));
            } else {
                await promise.saveImportedCourses(JSON.stringify(courses));
            }
            bridge.showToast('课程导入成功，共 ' + courses.length + ' 条上课安排。');
            bridge.notifyTaskCompletion();
        } catch (error) {
            await promise.showAlert('导入未完成', String(error.message || error), '知道了');
        }
    }
    if (typeof module !== 'undefined' && module.exports) {
        module.exports = { parserSections, parserWeeks, parserInfo, parserTable, parserList, parseLoadedPage,
            parseApiCourses, parseApiTimeSlots, apiContext, readImportData, runImportFlow };
    } else {
        return runImportFlow();
    }
})();
