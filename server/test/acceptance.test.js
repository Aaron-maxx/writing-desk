import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import AdmZip from 'adm-zip';
import { openDb } from '../src/db.js';
import { buildApp } from '../src/app.js';
import { countWords } from '../src/util.js';
import { buildTxt } from '../src/export/txt.js';

const sha = (buf) => crypto.createHash('sha256').update(buf).digest('hex');

const F4_BOOK = '雨夜归人';
const F4_SHA = '1ef463df3971998c71c02c036704d47713ec52aae83a7030f5aad588c16fb259';

test('F2 字数向量与 F4 TXT 黄金哈希', () => {
  assert.equal(countWords('你好，world!\n　　A\tB 😀\n'), 12);
  const data = {
    book: { title: F4_BOOK, author: '鱼鱼', intro: '测试简介。' },
    volumes: [{ id: 'v1', title: '第一卷 归来', sortOrder: 100, createdAt: '2026-01-01T00:00:00.000Z' }],
    chapters: [
      { id: 'o1', kind: 'outline', title: '大纲', content: '主角在雨夜回到小镇。', sortOrder: 100, createdAt: '2026-01-01T00:00:00.000Z' },
      { id: 'c1', kind: 'body', volumeId: 'v1', title: '第一章 雨夜', content: '　　雨下得很大。\n　　他推开了门。', sortOrder: 100, createdAt: '2026-01-01T00:00:00.000Z' },
      { id: 'c2', kind: 'body', volumeId: 'v1', title: '第二章 旧信', content: '　　信里只有一句话：别回来。', sortOrder: 200, createdAt: '2026-01-01T00:00:00.000Z' },
    ],
  };
  const txt = buildTxt(data, {});
  assert.equal(sha(Buffer.from(txt, 'utf8')), F4_SHA);
  assert.equal(countWords(data.chapters[1].content) + countWords(data.chapters[2].content), 24);
});

test('完整 API：同步、导出、冲突、幂等、备份、权限边界', async (t) => {
  process.env.WRITE_TEST_SILENT = '1';
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xzt-test-'));
  const backupDir = path.join(tmp, 'backups');
  const db = openDb(':memory:');
  const app = await buildApp({ db, backupDir, webDir: path.join(tmp, 'no-web') });
  const url = await app.listen({ port: 0, host: '127.0.0.1' });
  t.after(async () => { await app.close(); db.close(); fs.rmSync(tmp, { recursive: true, force: true }); });
  const api = (p) => `${url}/write/api${p}`;
  async function j(method, p, body, headers = {}) {
    const res = await fetch(api(p), { method, headers: { 'Content-Type': 'application/json', ...headers }, body: body === undefined ? undefined : JSON.stringify(body) });
    const data = await res.json().catch(() => null);
    return { status: res.status, data, res };
  }
  async function push(deviceId, deviceName, mutations) {
    return j('POST', '/sync/push', { deviceId, deviceName, platform: 'test', mutations });
  }
  async function pull(since = 0) {
    return j('GET', `/sync/pull?since=${since}&limit=500`);
  }
  const mut = (id, entityType, entityId, action, payload, baseRevision = 0) => ({
    clientMutationId: id, entityType, entityId, action, baseRevision, payload,
  });

  // 健康检查与基础静态/API
  const health = await j('GET', '/health');
  assert.equal(health.status, 200);
  assert.equal(health.data.ok, true);
  assert.equal(health.data.version, '0.1.0');

  // 初始设置同步
  const initialPull = await pull(0);
  assert.equal(initialPull.status, 200);
  assert.ok(initialPull.data.changes.some((c) => c.entityType === 'setting' && c.entityId === 'editor.theme'));

  // 创建 F4 夹具（书、卷、大纲、两章）
  const bookId = 'b-f4';
  const volId = 'v-f4';
  const outId = 'o-f4';
  const c1 = 'c-f4-1';
  const c2 = 'c-f4-2';
  const createRes = await push('dev-a', '测试设备A', [
    mut('m-b', 'book', bookId, 'upsert', { title: F4_BOOK, author: '鱼鱼', intro: '测试简介。', sortOrder: 100 }),
    mut('m-v', 'volume', volId, 'upsert', { bookId, title: '第一卷 归来', sortOrder: 100 }),
    mut('m-o', 'chapter', outId, 'upsert', { bookId, volumeId: null, title: '大纲', content: '主角在雨夜回到小镇。', kind: 'outline', sortOrder: 100 }),
    mut('m-c1', 'chapter', c1, 'upsert', { bookId, volumeId: volId, title: '第一章 雨夜', content: '　　雨下得很大。\n　　他推开了门。', kind: 'body', sortOrder: 100 }),
    mut('m-c2', 'chapter', c2, 'upsert', { bookId, volumeId: volId, title: '第二章 旧信', content: '　　信里只有一句话：别回来。', kind: 'body', sortOrder: 200 }),
  ]);
  assert.equal(createRes.status, 200);
  assert.deepEqual(createRes.data.results.map((r) => r.status), ['applied', 'applied', 'applied', 'applied', 'applied']);
  assert.ok(createRes.data.results.every((r) => r.revision === 1));

  // 导出 TXT：与黄金哈希一致、字节稳定
  const exp1 = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'txt', options: {} }) });
  assert.equal(exp1.status, 200);
  const txtBuf = Buffer.from(await exp1.arrayBuffer());
  assert.equal(sha(txtBuf), F4_SHA);
  assert.equal(exp1.headers.get('x-content-sha256'), F4_SHA);
  assert.ok(exp1.headers.get('content-disposition').includes('filename*='));
  const exp2 = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'txt', options: {} }) });
  assert.equal(sha(Buffer.from(await exp2.arrayBuffer())), F4_SHA);

  // 导出 DOCX：有效 zip，只正文时字符数（不计空格）与正文 24 一致
  const docxRes = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'docx', options: { includeOutline: false, includeBookHeader: false, includeVolumeTitles: false, includeChapterTitles: false } }) });
  assert.equal(docxRes.status, 200);
  const docxBuf = Buffer.from(await docxRes.arrayBuffer());
  assert.ok(docxBuf.length > 1000);
  const zip = new AdmZip(docxBuf);
  const xml = zip.getEntry('word/document.xml').getData().toString('utf8');
  assert.ok(xml.includes('雨下得很大'));
  const text = [...xml.matchAll(/<w:t[^>]*>([\s\S]*?)<\/w:t>/g)].map((m) => m[1]).join('')
    .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>');
  const docxChars = [...text].filter((ch) => !/\p{White_Space}/u.test(ch) && !/[\u0000-\u001f]/u.test(ch)).length;
  assert.equal(docxChars, 24, `DOCX 文本应 24 字，实际 ${docxChars}: ${JSON.stringify(text)}`);

  // 导出 PDF：有效 PDF 头
  const pdfRes = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'pdf', options: {} }) });
  assert.equal(pdfRes.status, 200);
  const pdfBuf = Buffer.from(await pdfRes.arrayBuffer());
  assert.equal(pdfBuf.subarray(0, 5).toString(), '%PDF-');
  assert.ok(pdfBuf.length > 10_000);
  assert.equal(pdfRes.headers.get('content-type'), 'application/pdf');

  // 导出包含已删章节的排除
  // 冲突夹具：A/B 离线从同一 revision 各自修改同一章
  const baseRev = createRes.data.results.find((r) => r.clientMutationId === 'm-c1').revision;
  const pushA = await push('dev-a', '设备A', [mut('m-c1-a', 'chapter', c1, 'upsert', { bookId, volumeId: volId, title: '第一章 雨夜', content: '共同开头。AAA甲设备新增的句子。', kind: 'body', sortOrder: 100 }, baseRev)]);
  assert.equal(pushA.data.results[0].status, 'applied');
  const pushB = await push('dev-b', '设备B', [mut('m-c1-b', 'chapter', c1, 'upsert', { bookId, volumeId: volId, title: '第一章 雨夜', content: '共同开头。BBB乙设备新增的句子。', kind: 'body', sortOrder: 100 }, baseRev)]);
  const rB = pushB.data.results[0];
  assert.equal(rB.status, 'conflict');
  assert.ok(rB.copy && rB.current && rB.conflict);
  assert.ok(rB.copy.title.includes('冲突副本'));
  assert.ok(rB.copy.title.includes('设备B'));
  assert.equal(rB.copy.content, '共同开头。BBB乙设备新增的句子。');
  assert.equal(rB.current.content, '共同开头。AAA甲设备新增的句子。');
  assert.equal(rB.conflict.reason, 'base_revision_mismatch');
  const copyId = rB.copy.id;
  // 冲突记录进入 pull 日志，主章节和副本都能在 pull 中找到
  const afterConflictPull = await pull(0);
  const chChanges = afterConflictPull.data.changes.filter((c) => c.entityType === 'chapter');
  assert.ok(chChanges.some((c) => c.entityId === copyId && c.data.content.includes('BBB')));
  assert.ok(afterConflictPull.data.changes.some((c) => c.entityType === 'conflict' && c.entityId === rB.conflict.id));

  // 幂等：同一 clientMutationId 重复推 3 次只产生 1 个副本
  const idemReq = { deviceId: 'dev-c', deviceName: '设备C', platform: 'test', mutations: [mut('m-idem', 'chapter', 'c-idem', 'upsert', { bookId, volumeId: volId, title: '幂等章', content: '测试幂等。', kind: 'body', sortOrder: 900 }, 0)] };
  for (let i = 0; i < 3; i++) {
    const res = await j('POST', '/sync/push', idemReq);
    const r = res.data.results[0];
    if (i === 0) assert.equal(r.status, 'applied'); else assert.equal(r.status, 'duplicate');
    if (i === 0) assert.equal(res.data.results[0].revision, 1);
  }
  const pulls2 = await pull(0);
  assert.equal(pulls2.data.changes.filter((c) => c.entityType === 'chapter' && c.entityId === 'c-idem').length, 1);

  // 冲突处理三种方式：在独立章节上测试 keep_both/keep_server/use_copy
  async function makeConflict(tag) {
    const chId = `c-cf-${tag}`;
    const cr = await push('dev-a', '设备A', [mut(`m-create-${tag}`, 'chapter', chId, 'upsert', { bookId, volumeId: volId, title: `冲突章${tag}`, content: '初始。', kind: 'body', sortOrder: 1000 }, 0)]);
    const rev = cr.data.results[0].revision;
    const a = await push('dev-a', '设备A', [mut(`m-a-${tag}`, 'chapter', chId, 'upsert', { bookId, volumeId: volId, title: `冲突章${tag}`, content: '云端版本。', kind: 'body', sortOrder: 1000 }, rev)]);
    assert.equal(a.data.results[0].status, 'applied');
    const b = await push('dev-b', '设备B', [mut(`m-b-${tag}`, 'chapter', chId, 'upsert', { bookId, volumeId: volId, title: `冲突章${tag}`, content: '本机版本。', kind: 'body', sortOrder: 1000 }, rev)]);
    assert.equal(b.data.results[0].status, 'conflict');
    return { chId, copyId: b.data.results[0].copy.id, conflictId: b.data.results[0].conflict.id };
  }
  const cfKeep = await makeConflict('kb');
  const rk = await j('POST', `/conflicts/${cfKeep.conflictId}/resolve`, { resolution: 'keep_both', deviceId: 'dev-a', deviceName: '设备A' });
  assert.equal(rk.status, 200);
  assert.equal(rk.data.conflict.resolution, 'keep_both');
  const rb = await j('POST', `/conflicts/${cfKeep.conflictId}/resolve`, { resolution: 'keep_both' });
  assert.equal(rb.status, 200);
  assert.equal(rb.data.alreadyResolved, true);
  const conflictDiff = await j('POST', `/conflicts/${cfKeep.conflictId}/resolve`, { resolution: 'keep_server' });
  assert.equal(conflictDiff.status, 409);

  const cfServer = await makeConflict('ks');
  const rs = await j('POST', `/conflicts/${cfServer.conflictId}/resolve`, { resolution: 'keep_server' });
  assert.equal(rs.status, 200);
  const mainAfterServer = (await j('GET', `/chapters/${cfServer.chId}?includeDeleted=1`)).data.chapter;
  assert.equal(mainAfterServer.content, '云端版本。');
  const copyAfterServer = (await j('GET', `/chapters/${cfServer.copyId}?includeDeleted=1`)).data.chapter;
  assert.ok(copyAfterServer.deletedAt);

  const cfCopy = await makeConflict('uc');
  const ru = await j('POST', `/conflicts/${cfCopy.conflictId}/resolve`, { resolution: 'use_copy' });
  assert.equal(ru.status, 200);
  const mainAfterCopy = (await j('GET', `/chapters/${cfCopy.chId}`)).data.chapter;
  assert.equal(mainAfterCopy.content, '本机版本。');
  const snapsAfter = (await j('GET', `/chapters/${cfCopy.chId}/snapshots?withContent=1`)).data.snapshots;
  assert.ok(snapsAfter.some((s) => s.reason === 'beforeConflictResolve' && s.content === '云端版本。'));

  // 删除墓碑 & 更新-删除冲突
  const delRes = await push('dev-a', '设备A', [mut('m-del', 'chapter', c2, 'delete', {}, 1)]);
  assert.equal(delRes.data.results[0].status, 'applied');
  const tomb = (await j('GET', `/chapters/${c2}?includeDeleted=1`)).data.chapter;
  assert.ok(tomb.deletedAt);
  assert.equal((await j('GET', `/chapters/${c2}`)).status, 404);
  // 用旧 revision 编辑已删章节 → update_delete 冲突，内容保存为副本
  const updDeleted = await push('dev-b', '设备B', [mut('m-upd-del', 'chapter', c2, 'upsert', { bookId, volumeId: volId, title: '第二章 旧信', content: '删后编辑不应丢。', kind: 'body', sortOrder: 200 }, 1)]);
  assert.equal(updDeleted.data.results[0].status, 'conflict');
  assert.equal(updDeleted.data.results[0].conflict.reason, 'update_delete');
  assert.equal(updDeleted.data.results[0].copy.content, '删后编辑不应丢。');

  // 导出应排除已删章节（c2）
  const expAfterDelete = await fetch(api('/export'), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ bookId, format: 'txt', options: {} }) });
  const txtAfterDelete = Buffer.from(await expAfterDelete.arrayBuffer()).toString('utf8');
  assert.ok(!txtAfterDelete.includes('信里只有一句话：别回来。'));

  // 设置冲突：旧 baseRevision 被拒并返回 current
  const setInit = (await j('GET', '/books')).status;
  assert.equal(setInit, 200);
  const st0 = initialPull.data.changes.find((c) => c.entityType === 'setting' && c.entityId === 'editor.theme');
  const stA = await push('dev-a', '设备A', [mut('m-set-a', 'setting', 'editor.theme', 'upsert', { key: 'editor.theme', valueJson: '"night"' }, st0.revision)]);
  assert.equal(stA.data.results[0].status, 'applied');
  const stB = await push('dev-b', '设备B', [mut('m-set-b', 'setting', 'editor.theme', 'upsert', { key: 'editor.theme', valueJson: '"eye"' }, st0.revision)]);
  assert.equal(stB.data.results[0].status, 'conflict');
  assert.equal(stB.data.results[0].reason, 'settings_stale');
  assert.equal(JSON.parse(stB.data.results[0].current.valueJson), 'night');

  // 快照幂等：同 id 推送两次只保留一条
  const snapPayload = { chapterId: c1, bookId, title: '第一章 雨夜', content: '快照内容。', reason: 'manual', chapterRevision: 2, note: '测试快照' };
  const sn1 = await push('dev-a', '设备A', [mut('m-snap-1', 'snapshot', 'snap-1', 'upsert', snapPayload, 0)]);
  assert.equal(sn1.data.results[0].status, 'applied');
  const sn2 = await push('dev-a', '设备A', [mut('m-snap-2', 'snapshot', 'snap-1', 'upsert', snapPayload, 0)]);
  assert.ok(['duplicate', 'applied'].includes(sn2.data.results[0].status));
  const snapList = (await j('GET', `/chapters/${c1}/snapshots`)).data.snapshots;
  assert.equal(snapList.filter((s) => s.id === 'snap-1').length, 1);

  // 备份导出与导入
  const backupExp = await fetch(api('/backup/export'));
  assert.equal(backupExp.status, 200);
  assert.equal(backupExp.headers.get('content-type'), 'application/zip');
  const backupBuf = Buffer.from(await backupExp.arrayBuffer());
  const bzip = new AdmZip(backupBuf);
  const manifest = JSON.parse(bzip.getEntry('manifest.json').getData().toString('utf8'));
  const dataJson = bzip.getEntry('data.json').getData();
  assert.equal(manifest.format, 'xiezuotai-backup');
  assert.equal(manifest.dataSha256, sha(dataJson));
  const parsed = JSON.parse(dataJson.toString('utf8'));
  assert.equal(manifest.counts.books, parsed.books.length);
  assert.equal(manifest.counts.chapters, parsed.chapters.length);
  assert.ok(Array.isArray(parsed.books) && parsed.books.length >= 1);

  // 修改数据（删除/改标题/新增）再导入旧备份，恢复原状并换 epoch
  const beforeBook = (await j('GET', `/books/${bookId}`)).data.book;
  const mutate = await push('dev-a', '设备A', [mut('m-title-x', 'book', bookId, 'upsert', { title: '被改掉的书名' }, beforeBook.revision)]);
  assert.equal(mutate.data.results[0].status, 'applied');
  assert.equal((await j('GET', `/books/${bookId}`)).data.book.title, '被改掉的书名');
  const epochBefore = manifest.epoch;
  const form = new FormData();
  form.append('file', new Blob([backupBuf], { type: 'application/zip' }), 'backup.zip');
  const imp = await fetch(api('/backup/import'), { method: 'POST', body: form });
  assert.equal(imp.status, 200);
  const impData = await imp.json();
  assert.equal(impData.ok, true);
  assert.equal(impData.counts.books, manifest.counts.books);
  assert.notEqual(impData.epoch, epochBefore);
  assert.ok(impData.preImportBackup && fs.existsSync(impData.preImportBackup));
  assert.equal((await j('GET', `/books/${bookId}`)).data.book.title, F4_BOOK);
  assert.equal((await j('GET', '/sync/meta')).data.epoch, impData.epoch);

  // 坏包：改动 manifest sha 后被拒，且不改变当前数据
  const badZip = new AdmZip(backupBuf);
  const badManifest = JSON.parse(badZip.getEntry('manifest.json').getData().toString('utf8'));
  badManifest.dataSha256 = '0'.repeat(64);
  badZip.updateFile('manifest.json', Buffer.from(JSON.stringify(badManifest), 'utf8'));
  const badForm = new FormData();
  badForm.append('file', new Blob([badZip.toBuffer()], { type: 'application/zip' }), 'bad.zip');
  const badImp = await fetch(api('/backup/import'), { method: 'POST', body: badForm });
  assert.equal(badImp.status, 422);
  assert.equal((await j('GET', `/books/${bookId}`)).data.book.title, F4_BOOK);

  // 错误处理
  const noBook = await j('POST', '/export', { bookId: 'nope', format: 'txt' });
  assert.equal(noBook.status, 404);
  const badFormat = await j('POST', '/export', { bookId, format: 'exe' });
  assert.equal(badFormat.status, 400);
});
