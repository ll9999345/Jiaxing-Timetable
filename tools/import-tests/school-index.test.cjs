const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const repo = path.resolve(__dirname, '../../assets/offline_repo');

// 独立解码实际打包用的索引，避免只验证 YAML、却漏掉二进制索引。
function decodeFields(data) {
    let offset = 0;
    function readVarint() {
        let value = 0;
        for (let shift = 0; shift < 49; shift += 7) {
            assert.ok(offset < data.length, 'truncated varint');
            const byte = data[offset++];
            value += (byte & 127) * 2 ** shift;
            if (!(byte & 128)) return value;
        }
        throw new Error('invalid varint');
    }
    const fields = [];
    while (offset < data.length) {
        const tag = readVarint();
        const type = tag & 7;
        if (type === 0) fields.push([tag >> 3, readVarint()]);
        else {
            assert.equal(type, 2);
            const length = readVarint();
            assert.ok(offset + length <= data.length, 'truncated field');
            fields.push([tag >> 3, data.subarray(offset, offset + length)]);
            offset += length;
        }
    }
    return fields;
}
const text = (fields, number) => fields.find(([n]) => n === number)?.[1].toString();
const index = decodeFields(fs.readFileSync(path.join(repo, 'index/school_index.pb')));
const schools = index.filter(([n]) => n === 3).map(([, body]) => decodeFields(body));
const xmut = schools.find(fields => text(fields, 1) === 'XMUT');
const entries = xmut.filter(([n]) => n === 5).map(([, body]) => decodeFields(body));

test('school index retains only Jiaxing and XMUT with distinct school folders', () => {
    assert.deepEqual(schools.map(fields => text(fields, 1)), ['JXU', 'XMUT']);
    assert.deepEqual(schools.map(fields => text(fields, 4)), ['JXU', 'XMUT']);
    assert.equal(index.find(([n]) => n === 1)[1], 2);
});

test('XMUT offers VPN first and the correct HTTP direct entry', () => {
    assert.deepEqual(entries.map(fields => text(fields, 1)), ['XMUT_VPN', 'XMUT_ZF']);
    assert.deepEqual(entries.map(fields => text(fields, 5)), [
        'https://sslvpn.xmut.edu.cn/',
        'http://jw.xmut.edu.cn/jwglxt/xtgl/login_slogin.html'
    ]);
    for (const fields of entries) {
        assert.equal(fields.find(([n]) => n === 3)[1], 2);
        assert.equal(text(fields, 4), 'XMUT_ZF.js');
        assert.ok(fs.existsSync(path.join(repo, 'schools/resources/XMUT', text(fields, 4))));
    }
});

test('binary entries match the readable adapter configuration', () => {
    const yaml = fs.readFileSync(path.join(repo, 'schools/resources/XMUT/adapters.yaml'), 'utf8');
    for (const fields of entries) {
        for (const [number, key] of [[1, 'adapter_id'], [2, 'adapter_name'], [4, 'asset_js_path'], [5, 'import_url'], [6, 'description']]) {
            assert.ok(yaml.includes(`${key}: "${text(fields, number)}"`), `missing ${key}`);
        }
    }
});

test('VPN entry warns about the possible client requirement without claiming verification', () => {
    assert.match(text(entries[0], 6), /VPN 客户端/);
    assert.match(text(entries[0], 6), /待真机验证/);
    assert.match(text(entries[1], 6), /外部浏览器/);
});
