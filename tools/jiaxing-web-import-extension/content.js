(() => {
  'use strict';

  const HOST_ID = '__jiaxing_schedule_exporter__';
  if (document.getElementById(HOST_ID)) return;

  const host = document.createElement('div');
  host.id = HOST_ID;
  host.style.cssText = 'position:fixed;inset:0;width:100vw;height:100vh;z-index:2147483647;pointer-events:none;';

  const shadow = host.attachShadow({ mode: 'open' });
  shadow.innerHTML = `
    <style>
      :host { all: initial; }
      * { box-sizing: border-box; }
      button { font: 14px -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; cursor: pointer; }
      #trigger {
        position: absolute; right: 22px; bottom: 22px; pointer-events: auto;
        border: 0; border-radius: 999px; padding: 12px 18px;
        color: #fff; background: #5966b8; box-shadow: 0 8px 24px rgba(36, 45, 100, .28);
      }
      #trigger:hover { background: #4b58a6; }
      #panel[hidden] { display: none; }
      #panel { position: absolute; inset: 0; pointer-events: auto; font: 14px -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; color: #25293a; }
      .backdrop { position: absolute; inset: 0; background: rgba(20, 24, 42, .42); }
      .dialog {
        position: absolute; left: 50%; top: 50%; width: min(560px, calc(100vw - 32px));
        transform: translate(-50%, -50%); padding: 22px; border-radius: 18px;
        background: #f8f8ff; box-shadow: 0 18px 60px rgba(10, 15, 40, .35);
      }
      .header { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
      .title { font-size: 18px; font-weight: 700; }
      #close { width: 30px; height: 30px; padding: 0; border: 0; border-radius: 50%; color: #66708c; background: #e8e9f5; font-size: 22px; line-height: 30px; }
      #message { margin: 14px 0 0; color: #5d657b; line-height: 1.65; white-space: pre-wrap; }
      #preview { max-height: 280px; overflow: auto; margin: 14px 0 0; padding: 12px; border-radius: 10px; background: #eceefb; color: #454d67; font: 13px/1.65 ui-monospace, SFMono-Regular, Menlo, monospace; white-space: pre-wrap; }
      .privacy { margin-top: 12px; color: #7b8296; font-size: 12px; line-height: 1.55; }
      .actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 18px; }
      .actions button { border: 0; border-radius: 9px; padding: 10px 14px; }
      #copy { color: #5966b8; background: #e4e7fb; }
      #download { color: #fff; background: #5966b8; }
      .error #preview { color: #a83d58; background: #fdecef; }
    </style>
    <button id="trigger" type="button">导出嘉大课表 JSON</button>
    <div id="panel" hidden>
      <div class="backdrop" id="backdrop"></div>
      <section class="dialog" role="dialog" aria-modal="true" aria-label="导出嘉大课表">
        <div class="header">
          <div class="title">嘉大课表本地导出</div>
          <button id="close" type="button" aria-label="关闭">×</button>
        </div>
        <div id="message"></div>
        <pre id="preview"></pre>
        <div class="privacy">只读取当前页面已经显示的课程表 DOM；不会读取密码框、验证码，不会发起网络请求，也不会上传数据。</div>
        <div class="actions">
          <button id="copy" type="button">复制 JSON</button>
          <button id="download" type="button">下载 JSON 文件</button>
        </div>
      </section>
    </div>
  `;
  document.documentElement.appendChild(host);

  const trigger = shadow.querySelector('#trigger');
  const panel = shadow.querySelector('#panel');
  const message = shadow.querySelector('#message');
  const preview = shadow.querySelector('#preview');
  const copyButton = shadow.querySelector('#copy');
  const downloadButton = shadow.querySelector('#download');
  let lastPayload = null;

  const DAY_LABELS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日'];
  const COLORS = [
    '#E987A4', '#E7A0B9', '#7AA6E8', '#A996E8', '#70D6CA', '#E7B66C',
    '#82C9E8', '#E58AA9', '#A6D58D', '#F2BE7E', '#91C6E8', '#C4A0E8'
  ];

  function cleanText(value) {
    return String(value || '')
      .replace(/\u00a0/g, ' ')
      .replace(/[\t\r\n]+/g, ' ')
      .replace(/\s{2,}/g, ' ')
      .trim();
  }

  function nodeText(node) {
    return cleanText(node ? node.textContent : '');
  }

  function cleanName(value) {
    return cleanText(value).replace(/[●★○◆◇]/g, '').trim();
  }

  function cleanTeacher(value) {
    return cleanText(value).replace(/^(教师|老师)\s*[:：]?\s*/g, '').trim();
  }

  function cleanLocation(value) {
    let location = cleanText(value).replace(/^(上课地点|地点)\s*[:：]?\s*/g, '').trim();
    const atIndex = location.lastIndexOf('@');
    if (atIndex >= 0) location = location.slice(atIndex).trim();
    return location.replace(/^@/, '');
  }

  function parseSections(value) {
    const match = cleanText(value).match(/(\d+)\s*[-~至]\s*(\d+)\s*节?/);
    if (!match) return [];
    const start = Number(match[1]);
    const end = Number(match[2]);
    if (!Number.isInteger(start) || !Number.isInteger(end) || start > end) return [];
    return Array.from({ length: end - start + 1 }, (_, index) => start + index);
  }

  function parseWeeks(value) {
    const source = cleanText(value)
      .replace(/[周次：:]/g, '')
      .replace(/[，；、]/g, ',')
      .replace(/[（）]/g, match => (match === '（' ? '(' : ')'));
    const weeks = new Set();

    source.split(',').forEach(segment => {
      const regex = /(\d+)\s*(?:[-~至]\s*(\d+))?\s*(?:\(\s*([单双])\s*\))?/g;
      let match;
      while ((match = regex.exec(segment)) !== null) {
        const start = Number(match[1]);
        const end = match[2] ? Number(match[2]) : start;
        const flag = match[3] || '';
        if (!Number.isInteger(start) || !Number.isInteger(end) || start > end) continue;
        for (let week = start; week <= end; week += 1) {
          if (flag === '单' && week % 2 !== 1) continue;
          if (flag === '双' && week % 2 !== 0) continue;
          weeks.add(week);
        }
      }
    });

    return Array.from(weeks).sort((left, right) => left - right);
  }

  function parseInfo(value) {
    const source = cleanText(value).replace(/[（）]/g, match => (match === '（' ? '(' : ')'));
    const match = source.match(/\(\s*(\d+)\s*[-~至]\s*(\d+)\s*节\s*\)/);
    if (!match) return { sections: [], weeks: [] };
    const sections = parseSections(`${match[1]}-${match[2]}`);
    const weeks = parseWeeks(source.slice(match.index + match[0].length));
    return { sections, weeks };
  }

  function fieldFromParagraphs(container, index) {
    const paragraphs = container ? container.querySelectorAll('p') : [];
    const paragraph = paragraphs[index];
    if (!paragraph) return '';
    return nodeText(paragraph);
  }

  function getCourseName(container) {
    const title = container && container.querySelector('.title');
    return cleanName(nodeText(title || container));
  }

  function parseGrid() {
    const courses = [];
    const cells = document.querySelectorAll('#kbgrid_table_0 td.td_wrap');
    cells.forEach(cell => {
      const id = String(cell.id || '');
      const idMatch = id.match(/^(\d+)/);
      const day = idMatch ? Number(idMatch[1]) : Number(cell.dataset.day);
      if (!Number.isInteger(day) || day < 1 || day > 7) return;

      cell.querySelectorAll('.timetable_con.text-left, .timetable_con').forEach(container => {
        const name = getCourseName(container);
        const info = parseInfo(fieldFromParagraphs(container, 0));
        const position = cleanLocation(fieldFromParagraphs(container, 1));
        const teacher = cleanTeacher(fieldFromParagraphs(container, 2));
        addCourse(courses, { name, day, position, teacher, sections: info.sections, weeks: info.weeks });
      });
    });
    return courses;
  }

  function parseList() {
    const courses = [];
    document.querySelectorAll('#kblist_table tbody').forEach((tbody, tbodyIndex) => {
      const day = tbodyIndex;
      if (day < 1 || day > 7) return;
      let sections = [];
      Array.from(tbody.querySelectorAll('tr')).slice(1).forEach(row => {
        const cells = row.querySelectorAll('td');
        if (!cells.length) return;
        const infoCell = cells.length > 1 ? cells[1] : cells[0];
        if (cells.length > 1) sections = parseSections(nodeText(cells[0]));

        const name = cleanName(nodeText(infoCell.querySelector('.title') || infoCell));
        const fonts = infoCell.querySelectorAll('p font');
        const weeks = parseWeeks(nodeText(fonts[0] || infoCell.querySelector('p')));
        const position = cleanLocation(nodeText(fonts[1] || ''));
        const teacher = cleanTeacher(nodeText(fonts[2] || ''));
        addCourse(courses, { name, day, position, teacher, sections, weeks });
      });
    });
    return courses;
  }

  function addCourse(courses, item) {
    if (!item.name || !item.sections.length || !item.weeks.length) return;
    const startSection = item.sections[0];
    const endSection = item.sections[item.sections.length - 1];
    const key = [item.name, item.day, startSection, endSection, item.position, item.teacher, item.weeks.join('-')].join('|');
    if (courses.some(course => course._key === key)) return;
    courses.push({
      name: item.name,
      day: item.day,
      weeks: item.weeks,
      teacher: item.teacher,
      position: item.position,
      startSection,
      endSection,
      color: courses.length % COLORS.length,
      _key: key
    });
  }

  function buildPayload(courses) {
    const normalizedCourses = courses.map((course, index) => {
      const { _key, ...safeCourse } = course;
      return {
        id: `jiaxing-${Date.now().toString(36)}-${index + 1}`,
        ...safeCourse
      };
    });
    const maxWeek = normalizedCourses.reduce((max, course) => Math.max(max, ...course.weeks), 0);
    return {
      tableName: '嘉兴大学课表',
      semesterTotalWeeks: Math.max(20, maxWeek || 20),
      courses: normalizedCourses,
      config: {
        semesterStartDate: null,
        semesterTotalWeeks: Math.max(20, maxWeek || 20),
        firstDayOfWeek: 1
      }
    };
  }

  function courseSummary(course) {
    const range = course.startSection === course.endSection
      ? `第${course.startSection}节`
      : `第${course.startSection}-${course.endSection}节`;
    const location = course.position ? ` | ${course.position}` : ' | 未识别地点';
    return `${DAY_LABELS[course.day - 1]} ${range} ${course.name}${location}`;
  }

  function openPanel(title, text, payload, isError = false) {
    panel.hidden = false;
    panel.classList.toggle('error', isError);
    message.textContent = `${title}\n${text}`;
    preview.textContent = payload
      ? payload.courses.slice(0, 8).map(courseSummary).join('\n') + (payload.courses.length > 8 ? '\n……' : '')
      : '';
    lastPayload = payload;
    copyButton.disabled = !payload;
    downloadButton.disabled = !payload;
    copyButton.style.opacity = payload ? '1' : '.45';
    downloadButton.style.opacity = payload ? '1' : '.45';
  }

  function extract() {
    const typeElement = document.querySelector('#shcPDF');
    const type = typeElement && typeElement.dataset ? typeElement.dataset.type : '';
    let courses = [];
    if (type === 'list' || (!type && document.querySelector('#kblist_table'))) {
      courses = parseList();
    } else if (document.querySelector('#kbgrid_table_0')) {
      courses = parseGrid();
    } else if (document.querySelector('#kblist_table')) {
      courses = parseList();
    } else {
      throw new Error('没有找到课表表格。请先进入“信息查询 → 个人课表查询”，选择学年学期并点击“查询”。');
    }
    if (!courses.length) {
      throw new Error('找到了课表页面，但没有解析出课程。请确认课程已经显示，并尝试切换到网格视图后再导出。');
    }
    return buildPayload(courses);
  }

  function downloadPayload() {
    if (!lastPayload) return;
    const blob = new Blob([JSON.stringify(lastPayload, null, 2)], { type: 'application/json;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = '嘉兴大学课表.json';
    document.body.appendChild(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    message.textContent = '已生成 JSON 文件\n请把它发送到微信文件传输助手，再在小程序中选择文件导入。';
  }

  async function copyPayload() {
    if (!lastPayload) return;
    const value = JSON.stringify(lastPayload, null, 2);
    try {
      await navigator.clipboard.writeText(value);
    } catch (error) {
      const textarea = document.createElement('textarea');
      textarea.value = value;
      textarea.style.cssText = 'position:fixed;left:-9999px;top:-9999px;';
      document.body.appendChild(textarea);
      textarea.select();
      document.execCommand('copy');
      textarea.remove();
    }
    message.textContent = 'JSON 已复制到剪贴板\n可以粘贴到小程序的“粘贴 JSON”输入框。';
  }

  trigger.addEventListener('click', () => {
    try {
      const payload = extract();
      openPanel('解析成功', `共找到 ${payload.courses.length} 门课程，请先检查下面的地点示例。`, payload);
    } catch (error) {
      openPanel('导出失败', error.message || '无法解析当前页面。', null, true);
    }
  });
  copyButton.addEventListener('click', copyPayload);
  downloadButton.addEventListener('click', downloadPayload);
  shadow.querySelector('#close').addEventListener('click', () => { panel.hidden = true; });
  shadow.querySelector('#backdrop').addEventListener('click', () => { panel.hidden = true; });
})();
