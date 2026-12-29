import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { openDb } from '../src/db.js';
import { buildApp } from '../src/app.js';

test('回收站恢复：同 revision upsert 清除卷/章/书墓碑', async (t) => {
  process.env.WRITE_TEST_SILENT = '1';
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xzt-restore-'));
  const db = openDb(':memory:');
  const app = await buildApp({ db, backupDir: path.join(tmp, 'backups'), webDir: path.join(tmp, 'no-web') });
  const url = await app.listen({ port: 0, host: '127.0.0.1' });
  t.after(async () => { await app.close(); db.close(); fs.rmSync(tmp, { recursive: true, force: true }); });
  const api = (p) => `${url}/write/api${p}`;
  const j = async (method, p, body) => {
    const res = await fetch(api(p), { method, headers: { 'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
    return { status: res.status, data: await res.json().catch(() => null) };
  };
  const push = (mutations) => j('POST', '/sync/push', { deviceId: 'dev-test', deviceName: '测试机', platform: 'test', mutations });
  let seq = 0;
  const mut = (entityType, entityId, action, payload, baseRevision) => ({
    clientMutationId: `m-${++seq}`, entityType, entityId, action, payload, baseRevision,
  });
  const pullAll = async () => {
    let since = 0;
    const changes = [];
    for (;;) {
      const res = await j('GET', `/sync/pull?since=${since}&limit=500`);
      changes.push(...res.data.changes);
      since = res.data.nextSeq;
      if (!res.data.hasMore) break;
    }
    return changes;
  };
  const findChange = (changes, type, id) => changes.filter((c) => c.entityType === type && c.entityId === id).at(-1);

  const created = await push([
    mut('book', 'b1', 'upsert', { title: '测试书', author: '', intro: '', sortOrder: 100 }, 0),
    mut('volume', 'v1', 'upsert', { bookId: 'b1', title: '第一卷', sortOrder: 100 }, 0),
    mut('chapter', 'c1', 'upsert', { bookId: 'b1', volumeId: 'v1', title: '第一章', content: '正文。', kind: 'body', sortOrder: 100 }, 0),
  ]);
  assert.deepEqual(created.data.results.map((r) => r.status), ['applied', 'applied', 'applied']);

  // 删除卷：服务端级联软删除卷与章，revision +1
  const del = await push([mut('volume', 'v1', 'delete', {}, 1)]);
  assert.equal(del.data.results[0].status, 'applied');
  let changes = await pullAll();
  const deletedVol = findChange(changes, 'volume', 'v1').data;
  const deletedCh = findChange(changes, 'chapter', 'c1').data;
  assert.ok(deletedVol.deletedAt);
  assert.ok(deletedCh.deletedAt);
  const volRev = deletedVol.revision;
  const chRev = deletedCh.revision;

  // 客户端恢复：本地 deletedAt 清空后以当前 baseRevision upsert，服务端必须清墓碑
  const restoreVol = await push([mut('volume', 'v1', 'upsert', { bookId: 'b1', title: '第一卷', sortOrder: 100 }, volRev)]);
  assert.equal(restoreVol.data.results[0].status, 'applied');
  const restoreCh = await push([mut('chapter', 'c1', 'upsert', { bookId: 'b1', volumeId: 'v1', title: '第一章', content: '正文。', kind: 'body', sortOrder: 100 }, chRev)]);
  assert.equal(restoreCh.data.results[0].status, 'applied');
  changes = await pullAll();
  assert.equal(findChange(changes, 'volume', 'v1').data.deletedAt, null);
  assert.equal(findChange(changes, 'chapter', 'c1').data.deletedAt, null);
  assert.equal(findChange(changes, 'chapter', 'c1').data.content, '正文。');

  // 删除书再恢复书，同样清墓碑
  const delBook = await push([mut('book', 'b1', 'delete', {}, 1)]);
  assert.equal(delBook.data.results[0].status, 'applied');
  changes = await pullAll();
  const bookRev = findChange(changes, 'book', 'b1').data.revision;
  const restoreBook = await push([mut('book', 'b1', 'upsert', { title: '测试书', author: '', intro: '', sortOrder: 100 }, bookRev)]);
  assert.equal(restoreBook.data.results[0].status, 'applied');
  changes = await pullAll();
  assert.equal(findChange(changes, 'book', 'b1').data.deletedAt, null);
});
