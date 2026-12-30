import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import AdmZip from 'adm-zip';
import { openDb } from '../src/db.js';
import { buildApp } from '../src/app.js';

test('P1 服务端：搜索替换、TXT 拆章导入、统计聚合、模板/EPUB/MD 导出', async (t) => {
  process.env.WRITE_TEST_SILENT = '1';
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xzt-p1-'));
  const db = openDb(':memory:');
  const app = await buildApp({ db, backupDir: path.join(tmp, 'backups'), webDir: path.join(tmp, 'no-web') });
  const url = await app.listen({ port: 0, host: '127.0.0.1' });
  t.after(async () => { await app.close(); db.close(); fs.rmSync(tmp, { recursive: true, force: true }); });
  const api = (p) => `${url}/write/api${p}`;
  const j = async (method, p, body) => {
    const res = await fetch(api(p), { method, headers: { 'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
    return { status: res.status, data: await res.json().catch(() => null) };
  };

  // P1-05：预览按 Chapter / Volume 规则拆章，确认后导入为书
  const txt = '第一卷 雨夜\n第一章 雨夜\n　　雨下得很大。\n　　他推开了门。\n第二章 旧信\n　　雨夜的信里只有一句话：别回来。\n';
  const preview = await j('POST', '/import/txt/preview', { text: txt, title: '雨夜归人' });
  assert.equal(preview.status, 200);
  assert.equal(preview.data.chapters.length, 2);
  assert.equal(preview.data.chapters[0].title, '第一章 雨夜');
  assert.equal(preview.data.volumes.length, 1);
  assert.equal(preview.data.volumes[0].title, '第一卷 雨夜');
  const imported = await j('POST', '/import/txt', { title: '雨夜归人', author: '鱼鱼', intro: '简介', text: txt });
  assert.equal(imported.status, 200);
  assert.equal(imported.data.counts.chapters, 2);
  const bookId = imported.data.book.id;
  const chapters = (await j('GET', `/books/${bookId}?withContent=1`)).data.book.chapters;
  assert.equal(chapters.length, 2);
  assert.ok(chapters[0].content.includes('雨下得很大'));

  // 搜索命中与片段
  const search = await j('GET', `/search?bookId=${bookId}&q=${encodeURIComponent('雨')}`);
  assert.equal(search.status, 200);
  assert.equal(search.data.total, 2);
  assert.equal(search.data.matches.length, 2);
  assert.ok(search.data.matches[0].snippets[0].match === '雨');

  // P1-01：跨章替换前后逐章快照，章节 revision 递增
  const beforeSnap = db.prepare('SELECT COUNT(*) AS n FROM snapshots WHERE book_id = ?').get(bookId).n;
  const rep = await j('POST', '/replace', { bookId, query: '雨', replacement: '雪', caseSensitive: false, deviceId: 'tester' });
  assert.equal(rep.status, 200);
  assert.equal(rep.data.totalReplaced, 2);
  assert.equal(rep.data.chapters.length, 2);
  const afterSnap = db.prepare('SELECT COUNT(*) AS n FROM snapshots WHERE book_id = ?').get(bookId).n;
  assert.equal(afterSnap - beforeSnap, 2);
  const afterCh = (await j('GET', `/chapters/${chapters[0].id}`)).data.chapter;
  assert.ok(afterCh.content.includes('雪下得很大'));
  assert.equal(afterCh.revision, 2);
  const snaps = (await j('GET', `/chapters/${chapters[0].id}/snapshots?withContent=1`)).data.snapshots;
  assert.ok(snaps.some((s) => s.note.includes('跨章替换前') && s.content.includes('雨下得很大')));

  // P1-02：章节备注/标签与角色卡走 setting 同步键
  const push0 = await j('POST', '/sync/push', {
    deviceId: 'dev-meta', deviceName: '元数据设备', platform: 'test',
    mutations: [
      { clientMutationId: 'meta-1', entityType: 'setting', entityId: `chapter.meta.${chapters[0].id}`, action: 'upsert', baseRevision: 0, payload: { key: `chapter.meta.${chapters[0].id}`, valueJson: JSON.stringify({ note: '重点章', tags: ['伏笔'] }) } },
      { clientMutationId: 'meta-2', entityType: 'setting', entityId: `book.characters.${bookId}`, action: 'upsert', baseRevision: 0, payload: { key: `book.characters.${bookId}`, valueJson: JSON.stringify([{ id: 'p1', name: '沈青', identity: '主角', relations: '父子', note: '' }]) } },
    ],
  });
  assert.deepEqual(push0.data.results.map((r) => r.status), ['applied', 'applied']);
  const metaPull = await j('GET', '/sync/pull?since=0&limit=500');
  assert.ok(metaPull.data.changes.some((c) => c.entityType === 'setting' && c.entityId === `book.characters.${bookId}`));
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM settings WHERE key = ?').get(`chapter.meta.${chapters[0].id}`).n, 1);

  // P1-03：两台设备同一天字数服务端聚合
  const s1 = await j('POST', '/stats/daily', { deviceId: 'dev-a', deviceName: 'A', date: '2026-12-30', words: 1200 });
  const s2 = await j('POST', '/stats/daily', { deviceId: 'dev-b', deviceName: 'B', date: '2026-12-30', words: 800 });
  assert.equal(s1.status, 200); assert.equal(s2.status, 200);
  const stats = await j('GET', '/stats/daily?days=7');
  assert.equal(stats.status, 200);
  const todayRow = stats.data.days.find((d) => d.date === '2026-12-30');
  assert.equal(todayRow.words, 2000);
  assert.equal(todayRow.devices, 2);
  assert.equal(stats.data.goal, 2000);

  // P1-06：Markdown / EPUB / 七猫模板导出
  const mdRes = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'md', options: {} }) });
  assert.equal(mdRes.status, 200);
  const md = await mdRes.text();
  assert.ok(md.includes('# 雨夜归人'));
  assert.ok(md.includes('### 第一章 雨夜'));
  assert.ok(md.includes('雪下得很大'));

  const epubRes = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'epub', options: {} }) });
  assert.equal(epubRes.status, 200);
  const epubBuf = Buffer.from(await epubRes.arrayBuffer());
  const ez = new AdmZip(epubBuf);
  const entries = ez.getEntries();
  assert.equal(entries[0].entryName, 'mimetype');
  assert.equal(entries[0].header.method, 0);
  assert.equal(ez.getEntry('mimetype').getData().toString('utf8'), 'application/epub+zip');
  assert.ok(ez.getEntry('META-INF/container.xml'));
  assert.ok(ez.getEntry('OEBPS/content.opf').getData().toString('utf8').includes('雨夜归人'));
  const xhtmlNames = entries.map((e) => e.entryName).filter((n) => n.startsWith('OEBPS/text/') && n.endsWith('.xhtml'));
  assert.ok(xhtmlNames.length >= 2);
  const allXhtml = xhtmlNames.map((n) => ez.getEntry(n).getData().toString('utf8')).join('\n');
  assert.ok(allXhtml.includes('雪下得很大'));

  const qimaoRes = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'txt', options: { template: 'qimao' } }) });
  const qimao = Buffer.from(await qimaoRes.arrayBuffer()).toString('utf8');
  assert.ok(qimao.includes('书名：雨夜归人'));
  assert.ok(qimao.includes('作者：鱼鱼'));

  // P1-09 + 备份含统计：导出备份含 writingStats
  const backupExp = await fetch(api('/backup/export'));
  const bzip = new AdmZip(Buffer.from(await backupExp.arrayBuffer()));
  const backupData = JSON.parse(bzip.getEntry('data.json').getData().toString('utf8'));
  assert.equal(backupData.writingStats.length, 2);
  const manifest = JSON.parse(bzip.getEntry('manifest.json').getData().toString('utf8'));
  assert.equal(manifest.counts.writingStats, 2);
});

test('P1-09 WebDAV：上传每日备份、远端列表与恢复演练', async (t) => {
  process.env.WRITE_TEST_SILENT = '1';
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xzt-webdav-'));
  const backupDir = path.join(tmp, 'backups');
  const store = new Map();
  const server = http.createServer((req, res) => {
    const name = decodeURIComponent((req.url || '').split('/').filter(Boolean).pop() || '');
    if (req.method === 'MKCOL') { res.writeHead(201); res.end(); return; }
    if (req.method === 'PUT') {
      const chunks = [];
      req.on('data', (c) => chunks.push(c));
      req.on('end', () => { store.set(name, Buffer.concat(chunks)); res.writeHead(201); res.end(); });
      return;
    }
    if (req.method === 'PROPFIND') {
      const hrefs = [...store.keys()].map((n) => `<D:href>/dav/backups/${encodeURIComponent(n)}</D:href>`).join('');
      res.writeHead(207, { 'Content-Type': 'application/xml' });
      res.end(`<?xml version="1.0"?><D:multistatus xmlns:D="DAV:">${hrefs}</D:multistatus>`);
      return;
    }
    if (req.method === 'GET') {
      const data = store.get(name);
      if (!data) { res.writeHead(404); res.end(); return; }
      res.writeHead(200, { 'Content-Type': 'application/octet-stream' });
      res.end(data);
      return;
    }
    res.writeHead(405); res.end();
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const port = server.address().port;
  const oldEnv = { url: process.env.WRITE_WEBDAV_URL, user: process.env.WRITE_WEBDAV_USER, pass: process.env.WRITE_WEBDAV_PASSWORD, dir: process.env.WRITE_WEBDAV_DIR };
  process.env.WRITE_WEBDAV_URL = `http://127.0.0.1:${port}/dav`;
  process.env.WRITE_WEBDAV_USER = 'tester';
  process.env.WRITE_WEBDAV_PASSWORD = 'test-pass';
  process.env.WRITE_WEBDAV_DIR = 'backups';
  const db = openDb(':memory:');
  const app = await buildApp({ db, backupDir, webDir: path.join(tmp, 'no-web') });
  const url = await app.listen({ port: 0, host: '127.0.0.1' });
  t.after(async () => {
    await app.close(); db.close();
    await new Promise((resolve) => server.close(resolve));
    if (oldEnv.url === undefined) delete process.env.WRITE_WEBDAV_URL; else process.env.WRITE_WEBDAV_URL = oldEnv.url;
    if (oldEnv.user === undefined) delete process.env.WRITE_WEBDAV_USER; else process.env.WRITE_WEBDAV_USER = oldEnv.user;
    if (oldEnv.pass === undefined) delete process.env.WRITE_WEBDAV_PASSWORD; else process.env.WRITE_WEBDAV_PASSWORD = oldEnv.pass;
    if (oldEnv.dir === undefined) delete process.env.WRITE_WEBDAV_DIR; else process.env.WRITE_WEBDAV_DIR = oldEnv.dir;
    fs.rmSync(tmp, { recursive: true, force: true });
  });
  const api = (p) => `${url}/write/api${p}`;
  const status = await (await fetch(api('/backup/remote/status'))).json();
  assert.equal(status.configured, true);
  assert.equal(status.dir, 'backups');
  const upRes = await fetch(api('/backup/remote/upload'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
  const up = await upRes.json();
  assert.equal(upRes.status, 200, JSON.stringify(up));
  assert.equal(up.ok, true);
  assert.ok(store.size >= 1);
  const remoteName = [...store.keys()].find((n) => /^write-\d{4}-\d{2}-\d{2}\.db$/.test(n));
  assert.ok(remoteName, [...store.keys()].join(','));
  const drillRes = await fetch(api('/backup/remote/drill'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
  const drill = await drillRes.json();
  assert.equal(drillRes.status, 200, JSON.stringify(drill));
  assert.equal(drill.ok, true);
  assert.equal(drill.remoteFile, remoteName);
  assert.equal(drill.integrity, 'ok');
  assert.ok(fs.existsSync(drill.downloadedPath));
  assert.ok(drill.tables.includes('books'));
});
