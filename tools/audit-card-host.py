#!/usr/bin/env python3
"""Offline Android manifest review. No phone, network, account data or APK execution.

Usage: python3 tools/audit-card-host.py /path/to/installed-base.apk [...]
Requires Android SDK aapt2 in PATH. Repeat for any split APKs providing activities.
Declarations alone cannot establish whether a destination opens or works.
"""
import argparse
import json
import re
import subprocess
import xml.etree.ElementTree as ET


def dump(apk, kind, *args):
    p = subprocess.run(['aapt2', 'dump', kind, apk, *args], capture_output=True, text=True)
    if p.returncode:
        raise RuntimeError(f'aapt2 could not read {kind} ({p.returncode})')
    return p.stdout


def tree(text):
    root = ET.Element('root')
    stack = [(-1, root)]
    for line in text.splitlines():
        m = re.match(r'(\s*)([EA]): (.+)', line)
        if not m:
            continue
        depth = len(m[1])
        while stack[-1][0] >= depth:
            stack.pop()
        parent = stack[-1][1]
        if m[2] == 'E':
            stack.append((depth, ET.SubElement(parent, m[3].split()[0])))
        else:
            key, sep, value = m[3].partition('=')
            if sep:
                key = key.split('(')[0].split(':')[-1]
                parent.set(key, value.split(' (Raw:')[0].strip('"'))
    return root


def short_ids(apk, app):
    ids = {n.get('resource') for n in app.findall('.//meta-data[@name="android.app.shortcuts"]')}
    if not ids:
        return []
    table = dump(apk, 'resources')
    result = set()
    for identifier in ids:
        if not identifier or not re.fullmatch('@0x[0-9a-fA-F]+', identifier):
            raise ValueError('Unknown shortcut resource format')
        entry = re.search(r'resource '+re.escape(identifier[1:])+r' [^\n]*\n\s*\([^)]*\) \(file\) (\S+)', table)
        if not entry:
            raise ValueError('Shortcut resource not resolved')
        xml = tree(dump(apk, 'xmltree', '--file', entry[1]))
        result.update(n.get('shortcutId', '?') for n in xml.findall('.//shortcut'))
    return sorted(result)


def review(apk):
    manifest = tree(dump(apk, 'xmltree', '--file', 'AndroidManifest.xml')).find('manifest')
    if manifest is None or manifest.find('application') is None:
        raise ValueError('Unrecognized manifest')
    app = manifest.find('application')
    attrs = ('allowUntrustedActivityEmbedding', 'knownActivityEmbeddingCerts')
    activities = app.findall('activity') + app.findall('activity-alias')
    interesting = ('BaseStandardActivity', 'Recharge', 'RechargeRoad', 'AppBrandUI00',
                   'MMWebViewUI', 'BaseDeepLinkActivity', 'SplashActivity', 'MainActivity')
    def exported(n):
        return n.get('exported', 'implicit true' if n.find('intent-filter') is not None else 'implicit false')
    return {
        'package': manifest.get('package'), 'version': manifest.get('versionName'),
        'activities_including_aliases': len(activities),
        'embedding_declarations': [
            [n.get('name', n.tag), attr, n.get(attr)] for n in [app]+activities for attr in attrs if attr in n.attrib
        ],
        'selected_entry_export_flags': {
            n.get('name'): exported(n) for n in activities if n.get('name', '').split('.')[-1] in interesting
        },
        'widget_providers': [
            n.get('name') for n in app.findall('receiver')
            if n.find('intent-filter/action[@name="android.appwidget.action.APPWIDGET_UPDATE"]') is not None
        ],
        'static_shortcut_ids_default_resources': short_ids(apk, app),
    }


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', nargs='+')
    print(json.dumps([review(path) for path in parser.parse_args().apk], indent=2, ensure_ascii=False))
