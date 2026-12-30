import Database from 'better-sqlite3';
import fs from 'node:fs';
import path from 'node:path';
import { nowIso, uuid, defaultSettingValue, DEFAULT_SETTINGS, jsonParseSafe } from './util.js';

export function openDb(dbPath) {
  if (dbPath !== ':memory:') fs.mkdirSync(path.dirname(dbPath), { recursive: true });
  const db = new Database(dbPath);
  db.pragma('journal_mode = WAL');
  db.pragma('foreign_keys = ON');
  db.pragma('busy_timeout = 5000');
  db.pragma('synchronous = NORMAL');
  migrate(db);
  seedDefaults(db);
  return db;
}

export function migrate(db) {
  db.exec(`
    CREATE TABLE IF NOT EXISTS books (
      id TEXT PRIMARY KEY,
      title TEXT NOT NULL DEFAULT '未命名作品',
      author TEXT NOT NULL DEFAULT '',
      intro TEXT NOT NULL DEFAULT '',
      sort_order INTEGER NOT NULL DEFAULT 0,
      revision INTEGER NOT NULL DEFAULT 1,
      created_at TEXT NOT NULL,
      updated_at TEXT NOT NULL,
      updated_by_device_id TEXT,
      deleted_at TEXT
    );
    CREATE TABLE IF NOT EXISTS volumes (
      id TEXT PRIMARY KEY,
      book_id TEXT NOT NULL REFERENCES books(id),
      title TEXT NOT NULL DEFAULT '第一卷',
      sort_order INTEGER NOT NULL DEFAULT 0,
      revision INTEGER NOT NULL DEFAULT 1,
      created_at TEXT NOT NULL,
      updated_at TEXT NOT NULL,
      updated_by_device_id TEXT,
      deleted_at TEXT
    );
    CREATE INDEX IF NOT EXISTS idx_volumes_book ON volumes(book_id, sort_order);
    CREATE TABLE IF NOT EXISTS chapters (
      id TEXT PRIMARY KEY,
      book_id TEXT NOT NULL REFERENCES books(id),
      volume_id TEXT REFERENCES volumes(id),
      title TEXT NOT NULL DEFAULT '',
      content TEXT NOT NULL DEFAULT '',
      kind TEXT NOT NULL DEFAULT 'body' CHECK (kind IN ('body','outline')),
      sort_order INTEGER NOT NULL DEFAULT 0,
      word_count INTEGER NOT NULL DEFAULT 0,
      revision INTEGER NOT NULL DEFAULT 1,
      created_at TEXT NOT NULL,
      updated_at TEXT NOT NULL,
      updated_by_device_id TEXT,
      deleted_at TEXT,
      CHECK (kind = 'outline' OR volume_id IS NOT NULL)
    );
    CREATE INDEX IF NOT EXISTS idx_chapters_vol ON chapters(book_id, volume_id, sort_order);
    CREATE INDEX IF NOT EXISTS idx_chapters_updated ON chapters(updated_at);
    CREATE TABLE IF NOT EXISTS snapshots (
      id TEXT PRIMARY KEY,
      chapter_id TEXT NOT NULL,
      book_id TEXT NOT NULL,
      title TEXT NOT NULL DEFAULT '',
      content TEXT NOT NULL DEFAULT '',
      word_count INTEGER NOT NULL DEFAULT 0,
      reason TEXT NOT NULL CHECK (reason IN ('manual','auto','beforeFormat','beforeRestore','beforeConflictResolve')),
      chapter_revision INTEGER NOT NULL DEFAULT 0,
      note TEXT NOT NULL DEFAULT '',
      created_at TEXT NOT NULL,
      created_by_device_id TEXT,
      deleted_at TEXT
    );
    CREATE INDEX IF NOT EXISTS idx_snapshots_chapter ON snapshots(chapter_id, created_at DESC);
    CREATE TABLE IF NOT EXISTS settings (
      key TEXT PRIMARY KEY,
      value_json TEXT NOT NULL,
      revision INTEGER NOT NULL DEFAULT 1,
      updated_at TEXT NOT NULL,
      updated_by_device_id TEXT
    );
    CREATE TABLE IF NOT EXISTS conflicts (
      id TEXT PRIMARY KEY,
      entity_type TEXT NOT NULL CHECK (entity_type IN ('chapter','book','volume','setting')),
      entity_id TEXT NOT NULL,
      book_id TEXT NOT NULL DEFAULT '',
      chapter_id TEXT,
      copy_chapter_id TEXT,
      reason TEXT NOT NULL,
      device_id TEXT NOT NULL,
      device_name TEXT NOT NULL DEFAULT '',
      base_revision INTEGER NOT NULL,
      server_revision INTEGER NOT NULL,
      created_at TEXT NOT NULL,
      resolved_at TEXT,
      resolution TEXT CHECK (resolution IN ('keep_both','use_copy','keep_server')),
      resolved_by_device_id TEXT
    );
    CREATE INDEX IF NOT EXISTS idx_conflicts_open ON conflicts(resolved_at, created_at DESC);
    CREATE TABLE IF NOT EXISTS devices (
      id TEXT PRIMARY KEY,
      name TEXT NOT NULL DEFAULT '',
      platform TEXT NOT NULL DEFAULT 'web',
      last_seen_at TEXT,
      created_at TEXT NOT NULL
    );
    CREATE TABLE IF NOT EXISTS change_log (
      seq INTEGER PRIMARY KEY AUTOINCREMENT,
      entity_type TEXT NOT NULL,
      entity_id TEXT NOT NULL,
      revision INTEGER,
      op TEXT NOT NULL,
      device_id TEXT,
      changed_at TEXT NOT NULL
    );
    CREATE TABLE IF NOT EXISTS sync_receipts (
      client_mutation_id TEXT PRIMARY KEY,
      device_id TEXT NOT NULL,
      entity_type TEXT NOT NULL,
      entity_id TEXT NOT NULL,
      result_json TEXT NOT NULL,
      created_at TEXT NOT NULL
    );
    CREATE TABLE IF NOT EXISTS writing_stats (
      device_id TEXT NOT NULL,
      date TEXT NOT NULL,
      words INTEGER NOT NULL DEFAULT 0,
      updated_at TEXT NOT NULL,
      PRIMARY KEY (device_id, date)
    );
    CREATE INDEX IF NOT EXISTS idx_writing_stats_date ON writing_stats(date);
    CREATE TABLE IF NOT EXISTS meta (
      key TEXT PRIMARY KEY,
      value TEXT NOT NULL
    );
    PRAGMA user_version = 1;
  `);
}

export function seedDefaults(db) {
  const tx = db.transaction(() => {
    const init = getMeta(db, 'initialized');
    if (!init) {
      const now = nowIso();
      if (!getMeta(db, 'sync_epoch')) setMeta(db, 'sync_epoch', uuid());
      setMeta(db, 'schema_version', '1');
      setMeta(db, 'initialized', now);
      for (const key of Object.keys(DEFAULT_SETTINGS)) {
        const existing = db.prepare('SELECT key FROM settings WHERE key = ?').get(key);
        if (!existing) {
          const value = defaultSettingValue(key);
          db.prepare('INSERT INTO settings(key, value_json, revision, updated_at) VALUES (?, ?, 1, ?)').run(key, value, now);
          addChange(db, 'setting', key, 1, 'upsert', 'server', now);
        }
      }
    }
    if (!getMeta(db, 'sync_epoch')) setMeta(db, 'sync_epoch', uuid());
  });
  tx();
}

export function getMeta(db, key) {
  const row = db.prepare('SELECT value FROM meta WHERE key = ?').get(key);
  return row ? row.value : null;
}

export function setMeta(db, key, value) {
  db.prepare('INSERT INTO meta(key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value').run(key, String(value));
}

export function getEpoch(db) {
  return getMeta(db, 'sync_epoch');
}

export function maxSeq(db) {
  const row = db.prepare('SELECT COALESCE(MAX(seq), 0) AS m FROM change_log').get();
  return Number(row.m);
}

export function addChange(db, entityType, entityId, revision, op, deviceId, changedAt = nowIso()) {
  const info = db.prepare(
    'INSERT INTO change_log(entity_type, entity_id, revision, op, device_id, changed_at) VALUES (?, ?, ?, ?, ?, ?)'
  ).run(entityType, entityId, revision ?? null, op, deviceId ?? null, changedAt);
  return Number(info.lastInsertRowid);
}

export function ensureDevice(db, id, name, platform = 'web') {
  if (!id) return null;
  const now = nowIso();
  const idStr = String(id).slice(0, 80);
  const nameStr = String(name ?? '').slice(0, 80);
  const existing = db.prepare('SELECT * FROM devices WHERE id = ?').get(idStr);
  if (!existing) {
    db.prepare('INSERT INTO devices(id, name, platform, last_seen_at, created_at) VALUES (?, ?, ?, ?, ?)')
      .run(idStr, nameStr || '未命名设备', platform, now, now);
  } else {
    db.prepare('UPDATE devices SET name = CASE WHEN ? <> \'\' THEN ? ELSE name END, platform = ?, last_seen_at = ? WHERE id = ?')
      .run(nameStr, nameStr, platform, now, idStr);
  }
  return db.prepare('SELECT * FROM devices WHERE id = ?').get(idStr);
}

export function rowToBook(r) {
  if (!r) return null;
  return {
    id: r.id, title: r.title, author: r.author, intro: r.intro, sortOrder: r.sort_order,
    revision: r.revision, createdAt: r.created_at, updatedAt: r.updated_at,
    updatedByDeviceId: r.updated_by_device_id, deletedAt: r.deleted_at,
  };
}

export function rowToVolume(r) {
  if (!r) return null;
  return {
    id: r.id, bookId: r.book_id, title: r.title, sortOrder: r.sort_order,
    revision: r.revision, createdAt: r.created_at, updatedAt: r.updated_at,
    updatedByDeviceId: r.updated_by_device_id, deletedAt: r.deleted_at,
  };
}

export function rowToChapter(r) {
  if (!r) return null;
  return {
    id: r.id, bookId: r.book_id, volumeId: r.volume_id, title: r.title, content: r.content,
    kind: r.kind, sortOrder: r.sort_order, wordCount: r.word_count, revision: r.revision,
    createdAt: r.created_at, updatedAt: r.updated_at,
    updatedByDeviceId: r.updated_by_device_id, deletedAt: r.deleted_at,
  };
}

export function rowToChapterMeta(r) {
  const c = rowToChapter(r);
  if (!c) return null;
  const { content, ...meta } = c;
  return meta;
}

export function rowToSnapshot(r) {
  if (!r) return null;
  return {
    id: r.id, chapterId: r.chapter_id, bookId: r.book_id, title: r.title, content: r.content,
    wordCount: r.word_count, reason: r.reason, chapterRevision: r.chapter_revision,
    note: r.note, createdAt: r.created_at, createdByDeviceId: r.created_by_device_id, deletedAt: r.deleted_at,
  };
}

export function rowToSetting(r) {
  if (!r) return null;
  return {
    key: r.key, valueJson: r.value_json, revision: r.revision,
    updatedAt: r.updated_at, updatedByDeviceId: r.updated_by_device_id,
  };
}

export function rowToConflict(r) {
  if (!r) return null;
  return {
    id: r.id, entityType: r.entity_type, entityId: r.entity_id, bookId: r.book_id,
    chapterId: r.chapter_id, copyChapterId: r.copy_chapter_id, reason: r.reason,
    deviceId: r.device_id, deviceName: r.device_name, baseRevision: r.base_revision,
    serverRevision: r.server_revision, createdAt: r.created_at,
    resolvedAt: r.resolved_at, resolution: r.resolution, resolvedByDeviceId: r.resolved_by_device_id,
  };
}

export function rowToDevice(r) {
  if (!r) return null;
  return { id: r.id, name: r.name, platform: r.platform, lastSeenAt: r.last_seen_at, createdAt: r.created_at };
}

export function settingValue(db, key) {
  const row = db.prepare('SELECT value_json FROM settings WHERE key = ?').get(key);
  if (!row) return DEFAULT_SETTINGS[key];
  return jsonParseSafe(row.value_json, DEFAULT_SETTINGS[key]);
}
