import AdmZip from 'adm-zip';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { nowIso, uuid, sha256Hex, errorResponse, formatLocalDate, APP_VERSION, SCHEMA_VERSION } from './util.js';
import {
  getEpoch, setMeta, maxSeq,
  rowToBook, rowToVolume, rowToChapter, rowToSnapshot, rowToSetting, rowToConflict, rowToDevice,
  addChange,
} from './db.js';

const MAX_ZIP = 100 * 1024 * 1024;

function snapshotTimestamp(d = new Date()) {
  const p = (n, w = 2) => String(n).padStart(w, '0');
  return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}`;
}

export async function backupDatabase(db, destPath) {
  fs.mkdirSync(path.dirname(destPath), { recursive: true });
  await db.backup(destPath);
  try { fs.chmodSync(destPath, 0o600); } catch { /* ignore */ }
  return destPath;
}

export function exportBackupZip(db) {
  const data = {
    books: db.prepare('SELECT * FROM books ORDER BY sort_order ASC, created_at ASC').all().map(rowToBook),
    volumes: db.prepare('SELECT * FROM volumes ORDER BY book_id ASC, sort_order ASC, created_at ASC').all().map(rowToVolume),
    chapters: db.prepare('SELECT * FROM chapters ORDER BY book_id ASC, volume_id ASC, sort_order ASC, created_at ASC').all().map(rowToChapter),
    snapshots: db.prepare('SELECT * FROM snapshots ORDER BY created_at ASC').all().map(rowToSnapshot),
    settings: db.prepare('SELECT * FROM settings ORDER BY key ASC').all().map(rowToSetting),
    conflicts: db.prepare('SELECT * FROM conflicts ORDER BY created_at ASC').all().map(rowToConflict),
    devices: db.prepare('SELECT * FROM devices ORDER BY created_at ASC').all().map(rowToDevice),
    writingStats: db.prepare('SELECT device_id, date, words, updated_at FROM writing_stats ORDER BY device_id ASC, date ASC').all()
      .map((r) => ({ deviceId: r.device_id, date: r.date, words: r.words, updatedAt: r.updated_at })),
  };
  const dataBuf = Buffer.from(JSON.stringify(data), 'utf8');
  const manifest = {
    format: 'xiezuotai-backup',
    formatVersion: 1,
    schemaVersion: SCHEMA_VERSION,
    appVersion: APP_VERSION,
    exportedAt: nowIso(),
    epoch: getEpoch(db),
    counts: {
      books: data.books.length,
      volumes: data.volumes.length,
      chapters: data.chapters.length,
      snapshots: data.snapshots.length,
      settings: data.settings.length,
      conflicts: data.conflicts.length,
      devices: data.devices.length,
      writingStats: data.writingStats.length,
    },
    dataSha256: crypto.createHash('sha256').update(dataBuf).digest('hex'),
  };
  const zip = new AdmZip();
  zip.addFile('manifest.json', Buffer.from(JSON.stringify(manifest, null, 2), 'utf8'));
  zip.addFile('data.json', dataBuf);
  const buf = zip.toBuffer();
  return { buffer: buf, manifest };
}

export function parseBackupZip(buffer) {
  if (!Buffer.isBuffer(buffer) || buffer.length === 0) throw errorResponse('validation-failed', '备份文件为空');
  if (buffer.length > MAX_ZIP) throw errorResponse('payload-too-large', '备份 ZIP 超过 100MB');
  let zip;
  try { zip = new AdmZip(buffer); } catch { throw errorResponse('validation-failed', '不是合法的 ZIP 文件'); }
  const entries = zip.getEntries();
  const names = entries.map((e) => e.entryName).sort();
  if (names.length !== 2 || names[0] !== 'data.json' || names[1] !== 'manifest.json') {
    throw errorResponse('validation-failed', '备份 ZIP 必须且只能包含 manifest.json 与 data.json');
  }
  const manifestEntry = zip.getEntry('manifest.json');
  const dataEntry = zip.getEntry('data.json');
  if (manifestEntry.isDirectory || dataEntry.isDirectory) throw errorResponse('validation-failed', 'ZIP 条目非法');
  let manifest, data;
  try { manifest = JSON.parse(manifestEntry.getData().toString('utf8')); } catch { throw errorResponse('validation-failed', 'manifest.json 不是合法 JSON'); }
  const dataBuf = dataEntry.getData();
  const actualSha = crypto.createHash('sha256').update(dataBuf).digest('hex');
  if (!manifest || manifest.format !== 'xiezuotai-backup' || manifest.formatVersion !== 1 || manifest.schemaVersion !== 1) {
    throw errorResponse('validation-failed', '备份格式不受支持');
  }
  if (typeof manifest.dataSha256 !== 'string' || manifest.dataSha256 !== actualSha) {
    throw errorResponse('validation-failed', 'data.json sha256 校验失败');
  }
  try { data = JSON.parse(dataBuf.toString('utf8')); } catch { throw errorResponse('validation-failed', 'data.json 不是合法 JSON'); }
  if (!data || typeof data !== 'object' || Array.isArray(data)) throw errorResponse('validation-failed', 'data.json 结构非法');
  const required = ['books', 'volumes', 'chapters', 'snapshots', 'settings', 'conflicts'];
  for (const key of required) {
    if (!Array.isArray(data[key])) throw errorResponse('validation-failed', `data.json 缺少数组 ${key}`);
  }
  if (!Array.isArray(data.devices)) data.devices = [];
  if (!Array.isArray(data.writingStats)) data.writingStats = [];
  for (const key of ['books', 'volumes', 'chapters', 'snapshots', 'settings', 'conflicts', 'devices', 'writingStats']) {
    if (manifest.counts && manifest.counts[key] !== undefined && manifest.counts[key] !== data[key].length) {
      throw errorResponse('validation-failed', `manifest counts 与 data.json 的 ${key} 数量不一致`);
    }
  }
  validateData(data);
  return { manifest, data };
}

function uniqueStrings(arr, name) {
  const set = new Set();
  for (const item of arr) {
    if (!item || typeof item !== 'object') throw errorResponse('validation-failed', `${name} 条目非法`);
    if (typeof item.id !== 'string' || !item.id) throw errorResponse('validation-failed', `${name} 缺少 id`);
    if (set.has(item.id)) throw errorResponse('validation-failed', `${name} id 重复：${item.id}`);
    set.add(item.id);
  }
  return set;
}

function validateData(data) {
  const bookIds = uniqueStrings(data.books, 'books');
  const volumeIds = uniqueStrings(data.volumes, 'volumes');
  const chapterIds = uniqueStrings(data.chapters, 'chapters');
  uniqueStrings(data.snapshots, 'snapshots');
  uniqueStrings(data.conflicts, 'conflicts');
  uniqueStrings(data.devices, 'devices');
  const settingKeys = new Set();
  for (const s of data.settings) {
    if (!s || typeof s !== 'object' || typeof s.key !== 'string' || !s.key) throw errorResponse('validation-failed', 'setting 缺少 key');
    if (settingKeys.has(s.key)) throw errorResponse('validation-failed', `setting key 重复：${s.key}`);
    if (typeof s.valueJson !== 'string') throw errorResponse('validation-failed', `setting ${s.key} 缺少 valueJson`);
    try { JSON.parse(s.valueJson); } catch { throw errorResponse('validation-failed', `setting ${s.key} 的 valueJson 非法`); }
    settingKeys.add(s.key);
  }
  for (const v of data.volumes) {
    if (!bookIds.has(v.bookId)) throw errorResponse('validation-failed', `卷 ${v.id} 引用了不存在的作品`);
  }
  for (const c of data.chapters) {
    if (!bookIds.has(c.bookId)) throw errorResponse('validation-failed', `章节 ${c.id} 引用了不存在的作品`);
    if (c.kind !== 'outline' && (!c.volumeId || !volumeIds.has(c.volumeId))) {
      throw errorResponse('validation-failed', `章节 ${c.id} 引用了不存在的卷`);
    }
    if (typeof c.content !== 'string') throw errorResponse('validation-failed', `章节 ${c.id} content 非法`);
  }
  for (const s of data.snapshots) {
    if (!chapterIds.has(s.chapterId)) throw errorResponse('validation-failed', `快照 ${s.id} 引用了不存在的章节`);
    if (!bookIds.has(s.bookId)) throw errorResponse('validation-failed', `快照 ${s.id} 引用了不存在的作品`);
  }
  for (const c of data.conflicts) {
    if (c.copyChapterId && !chapterIds.has(c.copyChapterId)) throw errorResponse('validation-failed', `冲突 ${c.id} 引用了不存在的副本`);
  }
  for (const s of data.writingStats) {
    if (!s || typeof s !== 'object' || typeof s.deviceId !== 'string' || !s.deviceId) throw errorResponse('validation-failed', 'writingStats 缺少 deviceId');
    if (typeof s.date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(s.date)) throw errorResponse('validation-failed', 'writingStats.date 非法');
    if (!Number.isFinite(Number(s.words)) || Number(s.words) < 0) throw errorResponse('validation-failed', 'writingStats.words 非法');
  }
}

export async function importBackupZip(db, buffer, { backupDir } = {}) {
  const { data, manifest } = parseBackupZip(buffer);
  const dir = backupDir || process.env.WRITE_BACKUP_DIR || '/root/backups/写作台';
  fs.mkdirSync(dir, { recursive: true });
  const preImportPath = path.join(dir, `pre-import-${snapshotTimestamp()}.db`);
  await backupDatabase(db, preImportPath);

  const now = nowIso();
  const newEpoch = uuid();
  const tx = db.transaction(() => {
    for (const table of ['snapshots', 'conflicts', 'chapters', 'volumes', 'books', 'settings', 'devices', 'writing_stats', 'change_log', 'sync_receipts']) {
      db.prepare(`DELETE FROM ${table}`).run();
    }
    const insertBook = db.prepare(`INSERT INTO books(id, title, author, intro, sort_order, revision, created_at, updated_at, updated_by_device_id, deleted_at)
      VALUES (@id, @title, @author, @intro, @sortOrder, @revision, @createdAt, @updatedAt, @updatedByDeviceId, @deletedAt)`);
    for (const b of data.books) {
      insertBook.run({
        id: b.id, title: b.title ?? '未命名作品', author: b.author ?? '', intro: b.intro ?? '',
        sortOrder: Number.isFinite(Number(b.sortOrder)) ? Math.trunc(Number(b.sortOrder)) : 0,
        revision: Number.isFinite(Number(b.revision)) ? Math.trunc(Number(b.revision)) : 1,
        createdAt: b.createdAt || now, updatedAt: b.updatedAt || now,
        updatedByDeviceId: b.updatedByDeviceId ?? null, deletedAt: b.deletedAt ?? null,
      });
    }
    const insertVolume = db.prepare(`INSERT INTO volumes(id, book_id, title, sort_order, revision, created_at, updated_at, updated_by_device_id, deleted_at)
      VALUES (@id, @bookId, @title, @sortOrder, @revision, @createdAt, @updatedAt, @updatedByDeviceId, @deletedAt)`);
    for (const v of data.volumes) {
      insertVolume.run({
        id: v.id, bookId: v.bookId, title: v.title ?? '', sortOrder: Number.isFinite(Number(v.sortOrder)) ? Math.trunc(Number(v.sortOrder)) : 0,
        revision: Number.isFinite(Number(v.revision)) ? Math.trunc(Number(v.revision)) : 1,
        createdAt: v.createdAt || now, updatedAt: v.updatedAt || now,
        updatedByDeviceId: v.updatedByDeviceId ?? null, deletedAt: v.deletedAt ?? null,
      });
    }
    const insertChapter = db.prepare(`INSERT INTO chapters(id, book_id, volume_id, title, content, kind, sort_order, word_count, revision, created_at, updated_at, updated_by_device_id, deleted_at)
      VALUES (@id, @bookId, @volumeId, @title, @content, @kind, @sortOrder, @wordCount, @revision, @createdAt, @updatedAt, @updatedByDeviceId, @deletedAt)`);
    for (const c of data.chapters) {
      const kind = c.kind === 'outline' ? 'outline' : 'body';
      insertChapter.run({
        id: c.id, bookId: c.bookId, volumeId: kind === 'outline' ? null : (c.volumeId ?? null),
        title: c.title ?? '', content: c.content ?? '', kind,
        sortOrder: Number.isFinite(Number(c.sortOrder)) ? Math.trunc(Number(c.sortOrder)) : 0,
        wordCount: Number.isFinite(Number(c.wordCount)) ? Math.trunc(Number(c.wordCount)) : 0,
        revision: Number.isFinite(Number(c.revision)) ? Math.trunc(Number(c.revision)) : 1,
        createdAt: c.createdAt || now, updatedAt: c.updatedAt || now,
        updatedByDeviceId: c.updatedByDeviceId ?? null, deletedAt: c.deletedAt ?? null,
      });
    }
    const insertSnapshot = db.prepare(`INSERT INTO snapshots(id, chapter_id, book_id, title, content, word_count, reason, chapter_revision, note, created_at, created_by_device_id, deleted_at)
      VALUES (@id, @chapterId, @bookId, @title, @content, @wordCount, @reason, @chapterRevision, @note, @createdAt, @createdByDeviceId, @deletedAt)`);
    for (const s of data.snapshots) {
      insertSnapshot.run({
        id: s.id, chapterId: s.chapterId, bookId: s.bookId, title: s.title ?? '', content: s.content ?? '',
        wordCount: Number.isFinite(Number(s.wordCount)) ? Math.trunc(Number(s.wordCount)) : 0,
        reason: s.reason || 'manual', chapterRevision: Number.isFinite(Number(s.chapterRevision)) ? Math.trunc(Number(s.chapterRevision)) : 0,
        note: s.note ?? '', createdAt: s.createdAt || now, createdByDeviceId: s.createdByDeviceId ?? null, deletedAt: s.deletedAt ?? null,
      });
    }
    const insertSetting = db.prepare('INSERT INTO settings(key, value_json, revision, updated_at, updated_by_device_id) VALUES (@key, @valueJson, @revision, @updatedAt, @updatedByDeviceId)');
    for (const s of data.settings) {
      insertSetting.run({
        key: s.key, valueJson: s.valueJson,
        revision: Number.isFinite(Number(s.revision)) ? Math.trunc(Number(s.revision)) : 1,
        updatedAt: s.updatedAt || now, updatedByDeviceId: s.updatedByDeviceId ?? null,
      });
    }
    const insertConflict = db.prepare(`INSERT INTO conflicts(id, entity_type, entity_id, book_id, chapter_id, copy_chapter_id, reason, device_id, device_name, base_revision, server_revision, created_at, resolved_at, resolution, resolved_by_device_id)
      VALUES (@id, @entityType, @entityId, @bookId, @chapterId, @copyChapterId, @reason, @deviceId, @deviceName, @baseRevision, @serverRevision, @createdAt, @resolvedAt, @resolution, @resolvedByDeviceId)`);
    for (const c of data.conflicts) {
      insertConflict.run({
        id: c.id, entityType: c.entityType || 'chapter', entityId: c.entityId || '', bookId: c.bookId || '',
        chapterId: c.chapterId ?? null, copyChapterId: c.copyChapterId ?? null, reason: c.reason || 'base_revision_mismatch',
        deviceId: c.deviceId || 'unknown', deviceName: c.deviceName || '',
        baseRevision: Number.isFinite(Number(c.baseRevision)) ? Math.trunc(Number(c.baseRevision)) : 0,
        serverRevision: Number.isFinite(Number(c.serverRevision)) ? Math.trunc(Number(c.serverRevision)) : 0,
        createdAt: c.createdAt || now, resolvedAt: c.resolvedAt ?? null, resolution: c.resolution ?? null,
        resolvedByDeviceId: c.resolvedByDeviceId ?? null,
      });
    }
    const insertDevice = db.prepare('INSERT INTO devices(id, name, platform, last_seen_at, created_at) VALUES (@id, @name, @platform, @lastSeenAt, @createdAt)');
    for (const d of data.devices) {
      insertDevice.run({ id: d.id, name: d.name || '', platform: d.platform || 'web', lastSeenAt: d.lastSeenAt ?? null, createdAt: d.createdAt || now });
    }
    const insertStat = db.prepare('INSERT OR REPLACE INTO writing_stats(device_id, date, words, updated_at) VALUES (?, ?, ?, ?)');
    for (const s of data.writingStats) {
      insertStat.run(String(s.deviceId), String(s.date), Math.max(0, Math.trunc(Number(s.words) || 0)), s.updatedAt || now);
    }
    // 重建变更日志：所有导入实体按固定顺序作为 upsert，客户端可从 0 全量重拉
    const log = (type, id, revision, createdAt) => addChange(db, type, id, revision ?? null, 'upsert', 'backup-import', createdAt || now);
    for (const b of data.books) log('book', b.id, b.revision, b.updatedAt);
    for (const v of data.volumes) log('volume', v.id, v.revision, v.updatedAt);
    for (const c of data.chapters) log('chapter', c.id, c.revision, c.updatedAt);
    for (const s of data.snapshots) log('snapshot', s.id, null, s.createdAt);
    for (const s of data.settings) log('setting', s.key, s.revision, s.updatedAt);
    for (const c of data.conflicts) log('conflict', c.id, null, c.createdAt);
    setMeta(db, 'sync_epoch', newEpoch);
    setMeta(db, 'schema_version', String(SCHEMA_VERSION));
    setMeta(db, 'initialized', now);
  });
  tx();
  return {
    ok: true,
    counts: {
      books: data.books.length, volumes: data.volumes.length, chapters: data.chapters.length,
      snapshots: data.snapshots.length, settings: data.settings.length,
      conflicts: data.conflicts.length, devices: data.devices.length,
      writingStats: data.writingStats.length,
    },
    epoch: newEpoch,
    nextSeq: maxSeq(db),
    preImportBackup: preImportPath,
    manifestVersion: manifest.formatVersion,
  };
}

/** 每日自动备份：生成 write-YYYY-MM-DD.db，检查 integrity_check，保留 14 天 + 每月 1 份 6 个月。 */
export async function runDailyBackup(db, backupDir) {
  fs.mkdirSync(backupDir, { recursive: true });
  const now = new Date();
  const dailyPath = path.join(backupDir, `write-${formatLocalDate(now)}.db`);
  const tmpPath = `${dailyPath}.tmp`;
  await db.backup(tmpPath);
  const checkDb = new (await import('better-sqlite3')).default(tmpPath, { readonly: true });
  let integrity = 'unknown';
  try { integrity = checkDb.pragma('integrity_check', { simple: true }); } finally { checkDb.close(); }
  if (integrity !== 'ok') {
    for (const p of [tmpPath, `${tmpPath}-wal`, `${tmpPath}-shm`]) { try { fs.unlinkSync(p); } catch { /* ignore */ } }
    throw new Error(`备份完整性检查失败：${integrity}`);
  }
  fs.renameSync(tmpPath, dailyPath);
  for (const suffix of ['-wal', '-shm']) { try { fs.unlinkSync(`${tmpPath}${suffix}`); } catch { /* ignore */ } }
  fs.chmodSync(dailyPath, 0o600);

  const files = fs.readdirSync(backupDir).filter((f) => /^write-\d{4}-\d{2}-\d{2}\.db$/.test(f)).sort();
  // 保留最近 14 份每日
  const keep = new Set(files.slice(-14));
  // 每月最后一份保留 6 个月（按月份分组取每组最后一份）
  const monthly = new Map();
  for (const f of files) { const m = f.slice(6, 13); monthly.set(m, f); }
  for (const f of [...monthly.values()].slice(-6)) keep.add(f);
  for (const f of files) {
    if (!keep.has(f)) { try { fs.unlinkSync(path.join(backupDir, f)); } catch { /* ignore */ } }
  }
  return { path: dailyPath, integrity, dailyKept: [...keep].filter((f) => files.includes(f)).length, totalFiles: files.length };
}
