"""Check the actual navigation mapping and draw both states directly from the Android paths."""
import re
from pathlib import Path
from xml.etree import ElementTree as ET

root = Path(__file__).resolve().parents[1]
common = root / 'shared/src/commonMain'
nav = next(common.rglob('NavigationComponents.kt')).read_text()
items = re.findall(r'NavItemData\("(.+?)", Destination\.(\w+), vectorResource\(Res.drawable\.(\w+)\), vectorResource\(Res.drawable\.(\w+)\)\)', nav)
assert [x[0] for x in items] == list('通知 考试 成绩 课表 二课 抢课 我的'.split())
assert len({icon for item in items for icon in item[2:]}) == 14
assert nav.count('icon = { CampusTabIcon(item, isSelected) }') == 2
ns = '{http://schemas.android.com/apk/res/android}'
out = ['<svg xmlns="http://www.w3.org/2000/svg" width="840" height="240" viewBox="0 0 840 240">',
       '<title>课表导航图标，上排未选中，下排选中</title>',
       '<rect width="840" height="240" rx="24" fill="#16171e"/>']
seen = set()
for i, (label, _, solid, line) in enumerate(items):
    x = 120*i + 60
    for active, icon in enumerate((line, solid)):
        y = 50 + 100*active
        if active:
            out.append(f'<rect x="{x-45}" y="{y-31}" width="90" height="62" rx="31" fill="#42465e"/>')
        scale = (2.17 if label == '课表' else 1.8) * (1.055 if active else 1)
        color = '#e0e4ff' if active else '#c4c6d2'
        out.append(f'<g transform="translate({x} {y}) scale({scale}) translate(-12 -12)" fill="{color}">')
        vector = ET.parse(common/'composeResources/drawable'/(icon+'.xml')).getroot()
        paths = []
        for p in vector.findall('path'):
            d = p.get(ns+'pathData')
            width = p.get(ns+'strokeWidth')
            style = (f'fill="none" stroke="{color}" stroke-width="{width}" stroke-linejoin="round" stroke-linecap="round"'
                     if width else 'fill-rule="evenodd"')
            paths.append((d, width))
            out.append(f'<path {style} d="{d}"/>')
        assert paths and tuple(paths) not in seen, icon
        seen.add(tuple(paths))
        out.append('</g>')
    out.append(f'<text x="{x}" y="217" text-anchor="middle" font-size="23" fill="#eef0ff" font-family="sans-serif">{label}</text>')
out.append('</svg>')
(root/'docs/navigation.svg').write_text('\n'.join(out)+'\n')
print('7 destinations, 14 distinct vectors, bar and rail share selection logic')
