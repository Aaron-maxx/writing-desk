import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import AdmZip from 'adm-zip';
import { openDb } from '../src/db.js';
import { buildApp } from '../src/app.js';
import { validateRichDoc, richToPlainText, plainTextToRich } from '../src/rich.js';
import { validatePluginManifest } from '../src/plugins.js';

const PNG_1X1 = Buffer.from(
  '89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4890000000d49444154789c6300010000050001' +
  '0d0a2db40000000049454e44ae426082', 'hex');

async function startApp(t, extra = {}) {
  process.env.WRITE_TEST_SILENT = '1';
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xzt-p2-'));
  const db = openDb(':memory:');
  const app = await buildApp({ db, backupDir: path.join(tmp, 'backups'), webDir: path.join(tmp, 'no-web'), dataDir: tmp, ...extra });
  const url = await app.listen({ port: 0, host: '127.0.0.1' });
  t.after(async () => { await app.close(); db.close(); fs.rmSync(tmp, { recursive: true, force: true }); });
  const api = (p) => `${url}/write/api${p}`;
  const j = async (method, p, body) => {
    const res = await fetch(api(p), { method, headers: body === undefined ? {} : { 'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
    return { status: res.status, data: await res.json().catch(() => null), headers: res.headers };
  };
  return { tmp, db, app, url, api, j };
}

async function makeBook(j) {
  const imported = await j('POST', '/import/txt', { title: '图文之书', author: '鱼鱼', intro: '简介', text: '第一章 开场\n　　雨下得很大。\n第二章 继续\n　　他推开了门。\n' });
  assert.equal(imported.status, 200);
  const bookId = imported.data.book.id;
  const book = (await j('GET', `/books/${bookId}?withContent=1`)).data.book;
  return { bookId, book };
}

test('P2-01 图文文档模型：白名单校验、纯文本往返、旧数据兼容', () => {
  const doc = validateRichDoc({ version: 1, blocks: [
    { type: 'heading', text: '小标题', level: 9 },
    { type: 'paragraph', text: '第一段' },
    { type: 'quote', text: '引用' },
    { type: 'image', assetId: `${'a'.repeat(64)}.png`, alt: '插图', caption: '图注' },
  ] });
  assert.equal(doc.blocks[0].level, 3);
  assert.equal(doc.blocks.length, 4);
  assert.equal(richToPlainText(doc), '小标题\n\n第一段\n\n引用\n\n[图片：插图]');
  assert.throws(() => validateRichDoc({ blocks: [{ type: 'script', text: 'alert(1)' }] }), /类型不支持/);
  assert.throws(() => validateRichDoc({ blocks: [{ type: 'image', assetId: '../../etc/passwd' }] }), /assetId 无效/);
  assert.throws(() => validateRichDoc({ blocks: 'x' }), /blocks/);
  const rebuilt = plainTextToRich('　　第一段\n　　第二段');
  assert.deepEqual(rebuilt.blocks.map((b) => b.text), ['　　第一段', '　　第二段']);
  assert.deepEqual(plainTextToRich(''), { version: 1, blocks: [] });
});

test('P2-01 服务端：图文存取、图片上传、随 setting 同步、HTML 导出内嵌图片、纯文本导出不回归', async (t) => {
  const { tmp, db, api, j } = await startApp(t);
  const { bookId, book } = await makeBook(j);
  const ch1 = book.chapters[0];
  const ch2 = book.chapters[1];
  const before = ch1.content;

  // 上传 PNG
  const form = new FormData();
  form.append('file', new Blob([PNG_1X1], { type: 'image/png' }), 'pixel.png');
  const up = await fetch(api('/assets'), { method: 'POST', body: form });
  assert.equal(up.status, 200);
  const asset = (await up.json()).asset;
  assert.match(asset.id, /^[a-f0-9]{64}\.png$/);
  assert.equal(asset.mime, 'image/png');
  assert.equal(asset.size, PNG_1X1.length);
  assert.ok(fs.existsSync(path.join(tmp, 'assets', asset.id)));

  // 非法文件与路径穿越
  const badForm = new FormData();
  badForm.append('file', new Blob([Buffer.from('<script>alert(1)</script>')], { type: 'image/png' }), 'x.png');
  const badUp = await fetch(api('/assets'), { method: 'POST', body: badForm });
  assert.equal(badUp.status, 422);
  const trav = await fetch(api('/assets/..%2F..%2Fetc%2Fpasswd'));
  assert.equal(trav.status, 404);

  // 读取图片
  const img = await fetch(api(`/assets/${asset.id}`));
  assert.equal(img.status, 200);
  assert.equal(img.headers.get('content-type'), 'image/png');
  assert.deepEqual(Buffer.from(await img.arrayBuffer()), PNG_1X1);

  // 保存图文文档
  const doc = { version: 1, blocks: [
    { type: 'heading', text: '雨夜', level: 2 },
    { type: 'paragraph', text: '　　雨下得很大。' },
    { type: 'image', assetId: asset.id, alt: '雨夜插图', caption: '图 1' },
  ] };
  const put = await j('PUT', `/rich/${ch1.id}`, { doc, deviceId: 'tester' });
  assert.equal(put.status, 200);
  assert.equal(put.data.revision, 1);
  const got = await j('GET', `/rich/${ch1.id}`);
  assert.deepEqual(got.data.doc, doc);
  assert.ok(got.data.plainText.includes('雨下得很大'));
  // 纯文本正文完全未被改动
  assert.equal(db.prepare('SELECT content FROM chapters WHERE id = ?').get(ch1.id).content, before);
  // 通过 setting 同步键随书同步
  const pull = await j('GET', '/sync/pull?since=0&limit=500');
  assert.ok(pull.data.changes.some((c) => c.entityType === 'setting' && c.entityId === `chapter.rich.${ch1.id}`));
  // 不存在的章节 404
  assert.equal((await j('PUT', '/rich/nope', { doc })).status, 404);

  // HTML 导出：图文块渲染 + 图片 data URI + 无图文章节仍走纯文本
  const htmlRes = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'html', options: {} }) });
  assert.equal(htmlRes.status, 200);
  const html = await htmlRes.text();
  assert.ok(html.includes('<!DOCTYPE html>'));
  assert.ok(html.includes('<h2 class="chapter">第一章 开场</h2>'));
  assert.ok(html.includes('<h2>雨夜</h2>'));
  assert.ok(html.includes(`data:image/png;base64,${PNG_1X1.toString('base64')}`));
  assert.ok(html.includes('<figcaption>图 1</figcaption>'));
  assert.ok(html.includes('他推开了门'));

  // 原有 TXT 导出保持纯文本、不含图文块
  const txtRes = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'txt', options: {} }) });
  const txt = await txtRes.text();
  assert.ok(txt.includes('雨下得很大'));
  assert.ok(!txt.includes('<figure>'));

  // 删除图文文档不影响正文
  const del = await j('DELETE', `/rich/${ch1.id}`);
  assert.equal(del.data.deleted, true);
  assert.equal((await j('GET', `/rich/${ch1.id}`)).data.doc, null);
  assert.equal(db.prepare('SELECT content FROM chapters WHERE id = ?').get(ch1.id).content, before);
  void ch2;
});

test('P2-02 AI 辅助：未配置如实提示、密钥不回显、调用 OpenAI 兼容端点、错误处理', async (t) => {
  const { tmp, api, j } = await startApp(t);
  const status0 = await j('GET', '/ai/status');
  assert.equal(status0.status, 200);
  assert.equal(status0.data.configured, false);
  assert.equal(status0.data.hasKey, false);
  const assist0 = await j('POST', '/ai/assist', { action: 'continue', text: '雨下得很大。' });
  assert.equal(assist0.status, 503);
  assert.match(assist0.data.error.message, /未配置/);

  // 假上游：校验 Bearer 与请求体
  const seen = [];
  const upstream = http.createServer((req, res) => {
    let body = '';
    req.on('data', (c) => { body += c; });
    req.on('end', () => {
      seen.push({ url: req.url, auth: req.headers.authorization, body: JSON.parse(body) });
      if (req.headers.authorization !== 'Bearer sk-test-secret') {
        res.writeHead(401, { 'Content-Type': 'application/json' });
        res.end('{"error":"bad key"}');
        return;
      }
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ model: 'mock-1', choices: [{ message: { content: '  他推开了门。  ' } }], usage: { prompt_tokens: 10, completion_tokens: 5 } }));
    });
  });
  await new Promise((r) => upstream.listen(0, '127.0.0.1', r));
  t.after(() => upstream.close());
  const upstreamUrl = `http://127.0.0.1:${upstream.address().port}/v1`;

  // 非法端点校验
  const bad = await j('POST', '/ai/config', { endpoint: 'ftp://x', model: 'm', apiKey: 'k' });
  assert.equal(bad.status, 422);
  const bad2 = await j('POST', '/ai/config', { endpoint: 'http://user:pass@127.0.0.1:1/v1', model: 'm' });
  assert.equal(bad2.status, 422);

  const saved = await j('POST', '/ai/config', { endpoint: upstreamUrl, model: 'mock-1', apiKey: 'sk-test-secret' });
  assert.equal(saved.status, 200);
  assert.equal(saved.data.configured, true);
  assert.equal(saved.data.hasKey, true);
  assert.ok(!JSON.stringify(saved.data).includes('sk-test-secret'));
  const status1 = await j('GET', '/ai/status');
  assert.ok(!JSON.stringify(status1.data).includes('sk-test-secret'));
  assert.equal(status1.data.endpointHost, `127.0.0.1:${upstream.address().port}`);
  // 配置文件权限 0600
  assert.equal(fs.statSync(path.join(tmp, 'ai-config.json')).mode & 0o777, 0o600);
  // 备份 ZIP 不包含 AI 密钥（密钥只在本机配置文件里，不进备份包）
  const bzip = new AdmZip(Buffer.from(await (await fetch(api('/backup/export'))).arrayBuffer()));
  const backupText = bzip.getEntries().map((e) => e.getData().toString('utf8')).join('\n');
  assert.ok(!backupText.includes('sk-test-secret'));

  const cont = await j('POST', '/ai/assist', { action: 'continue', text: '雨下得很大。' });
  assert.equal(cont.status, 200);
  assert.equal(cont.data.text, '他推开了门。');
  assert.equal(seen.length, 1);
  assert.equal(seen[0].url, '/v1/chat/completions');
  assert.equal(seen[0].auth, 'Bearer sk-test-secret');
  assert.equal(seen[0].body.model, 'mock-1');
  assert.equal(seen[0].body.messages[0].role, 'system');
  assert.ok(seen[0].body.messages[1].content.includes('雨下得很大'));

  const polish = await j('POST', '/ai/assist', { action: 'polish', text: '雨下得很大。', instruction: '更简洁' });
  assert.equal(polish.status, 200);
  const gen = await j('POST', '/ai/assist', { action: 'generate', instruction: '写一个雨夜开场的片段' });
  assert.equal(gen.status, 200);
  assert.equal(seen.length, 3);
  assert.ok(seen[2].body.messages[1].content.includes('雨夜开场'));
  // 生成缺要求 / 润色缺正文
  assert.equal((await j('POST', '/ai/assist', { action: 'generate', instruction: '' })).status, 422);
  assert.equal((await j('POST', '/ai/assist', { action: 'polish', text: '' })).status, 422);

  // 更换密钥后上游 401 → 503 且不泄露密钥
  await j('POST', '/ai/config', { endpoint: upstreamUrl, model: 'mock-1', apiKey: 'wrong-key' });
  const fail = await j('POST', '/ai/assist', { action: 'continue', text: '雨下得很大。' });
  assert.equal(fail.status, 503);
  assert.match(fail.data.error.message, /401/);
  assert.ok(!JSON.stringify(fail.data).includes('wrong-key'));

  // 不清空密钥只改模型
  const keep = await j('POST', '/ai/config', { endpoint: upstreamUrl, model: 'mock-2' });
  assert.equal(keep.data.hasKey, true);
  assert.equal(keep.data.model, 'mock-2');
  // 清空配置
  const cleared = await j('DELETE', '/ai/config');
  assert.equal(cleared.data.configured, false);
  assert.equal((await j('POST', '/ai/assist', { action: 'continue', text: 'x' })).status, 503);
});

test('P2-04 插件/主题：内置主题与导出插件、声明式安全校验、非法插件只报错不执行', async (t) => {
  const userDir = fs.mkdtempSync(path.join(os.tmpdir(), 'xzt-plugins-'));
  const mk = (name, obj) => {
    fs.mkdirSync(path.join(userDir, name), { recursive: true });
    fs.writeFileSync(path.join(userDir, name, 'plugin.json'), JSON.stringify(obj));
  };
  mk('theme-custom', { schemaVersion: 1, id: 'theme-custom', name: '自定义', version: '0.1.0', type: 'theme', theme: { tokens: { bg: '#ffffff', accent: 'var(--x)' } } });
  mk('bad-css', { schemaVersion: 1, id: 'bad-css', name: '坏主题', version: '0.1.0', type: 'theme', theme: { tokens: { bg: 'url(http://evil/x)' } } });
  mk('bad-id', { schemaVersion: 1, id: 'Bad ID', name: '坏 ID', version: '0.1.0', type: 'theme', theme: { tokens: { bg: '#fff' } } });
  mk('bad-export', { schemaVersion: 1, id: 'bad-export', name: '坏导出', version: '0.1.0', type: 'export', export: { format: 'txt', template: '{{title}}{{evil}}' } });
  mk('bad-type', { schemaVersion: 1, id: 'bad-type', name: '坏类型', version: '0.1.0', type: 'script', script: 'alert(1)' });
  fs.mkdirSync(path.join(userDir, 'no-manifest'), { recursive: true });
  t.after(() => fs.rmSync(userDir, { recursive: true, force: true }));

  const { api, j } = await startApp(t);
  // 直接验证校验函数
  assert.throws(() => validatePluginManifest({ schemaVersion: 1, id: 'xx', name: 'x', version: '1.0.0', type: 'theme', theme: { tokens: { bg: 'red; } body{display:none' } } }), /不合法/);
  assert.throws(() => validatePluginManifest({ schemaVersion: 1, id: 'xx', name: 'x', version: '1.0.0', type: 'theme', theme: { tokens: { evil: '#fff' } } }), /不允许的键/);
  assert.throws(() => validatePluginManifest({ schemaVersion: 1, id: 'xx', name: 'x', version: '1.0.0', type: 'export', export: { format: 'exe', template: 'x' } }), /format/);
  assert.throws(() => validatePluginManifest({ schemaVersion: 1, id: 'xx', name: 'x', version: '1.0.0', type: 'export', export: { format: 'txt', template: '{{evil}}' } }), /未知占位符/);

  // 用户插件目录通过 WRITE_PLUGINS_DIR 生效（每次请求重新读取）
  const prevEnv = process.env.WRITE_PLUGINS_DIR;
  process.env.WRITE_PLUGINS_DIR = userDir;
  t.after(() => { if (prevEnv === undefined) delete process.env.WRITE_PLUGINS_DIR; else process.env.WRITE_PLUGINS_DIR = prevEnv; });
  const list = await j('GET', '/plugins');
  assert.equal(list.status, 200);
  const ids = list.data.plugins.map((p) => p.id);
  assert.ok(ids.includes('theme-warm-paper'));
  assert.ok(ids.includes('theme-night-ink'));
  assert.ok(ids.includes('export-chapter-list'));
  assert.ok(ids.includes('export-html-simple'));
  assert.ok(ids.includes('theme-custom'));
  assert.ok(!ids.includes('bad-css'));
  assert.ok(!ids.includes('bad-export'));
  assert.ok(!ids.includes('bad-type'));
  assert.ok(list.data.errors.some((e) => e.dir === 'bad-css'));
  assert.ok(list.data.errors.some((e) => e.dir === 'bad-export'));
  assert.ok(!JSON.stringify(list.data).includes('http://evil'));
  // 用户插件与内置合并后，内置仍可见
  assert.equal(list.data.plugins.find((p) => p.id === 'theme-warm-paper').type, 'theme');

  const { bookId } = await makeBook(j);
  const exportRes = await fetch(api('/export/plugin'), {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ bookId, pluginId: 'export-chapter-list' }),
  });
  assert.equal(exportRes.status, 200);
  const exported = await exportRes.text();
  assert.ok(exported.includes('书名：图文之书'));
  assert.ok(exported.includes('作者：鱼鱼'));
  assert.ok(exported.includes('第一章 开场'));
  assert.ok(exported.includes('雨下得很大'));
  assert.ok(exported.includes('目录：'));
  assert.match(exportRes.headers.get('content-disposition'), /export\.txt/);

  const htmlRes = await fetch(api('/export/plugin'), {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ bookId, pluginId: 'export-html-simple' }),
  });
  assert.equal(htmlRes.status, 200);
  assert.ok((await htmlRes.text()).includes('<h1>图文之书</h1>'));

  const unknown = await fetch(api('/export/plugin'), {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ bookId, pluginId: 'no-such-plugin' }),
  });
  assert.equal(unknown.status, 404);
  const themeAsExport = await fetch(api('/export/plugin'), {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ bookId, pluginId: 'theme-warm-paper' }),
  });
  assert.equal(themeAsExport.status, 404);
});
