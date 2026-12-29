import { nowIso, countWords, normalizeNewlines, uuid, formatLocalMinute, errorResponse } from './util.js';
import {
  getEpoch, maxSeq, addChange, ensureDevice,
  rowToBook, rowToVolume, rowToChapter, rowToSnapshot, rowToSetting, rowToConflict,
} from './db.js';

const MAX_CONTENT = 2_000_000;
const MAX_MUTATIONS = 200;

function str(v, name, max = 100_000) {
  if (v === undefined || v === null) return '';
  if (typeof v !== 'string') throw errorResponse('validation-failed', `${name} 必须是字符串`);
  if (v.length > max) throw errorResponse('payload-too-large', `${name} 超过长度限制`);
  return v;
}

function int(v, fallback = 0) {
  const n = Number(v);
  return Number.isFinite(n) ? Math.trunc(n) : fallback;
}

function optStr(v, fallback = '') {
  return v === undefined || v === null ? fallback : String(v);
}

function getEntityData(db, type, id) {
  switch (type) {
    case 'book': return rowToBook(db.prepare('SELECT * FROM books WHERE id = ?').get(id));
    case 'volume': return rowToVolume(db.prepare('SELECT * FROM volumes WHERE id = ?').get(id));
    case 'chapter': return rowToChapter(db.prepare('SELECT * FROM chapters WHERE id = ?').get(id));
    case 'snapshot': return rowToSnapshot(db.prepare('SELECT * FROM snapshots WHERE id = ?').get(id));
    case 'setting': return rowToSetting(db.prepare('SELECT * FROM settings WHERE key = ?').get(id));
    case 'conflict': return rowToConflict(db.prepare('SELECT * FROM conflicts WHERE id = ?').get(id));
    default: return null;
  }
}

export function pullChanges(db, { since = 0, limit = 200 } = {}) {
  const sinceN = Number.isFinite(Number(since)) ? Math.max(0, Math.trunc(Number(since))) : 0;
  const limitN = Math.min(500, Math.max(1, Number.isFinite(Number(limit)) ? Math.trunc(Number(limit)) : 200));
  const rows = db.prepare('SELECT * FROM change_log WHERE seq > ? ORDER BY seq ASC LIMIT ?').all(sinceN, limitN + 1);
  const hasMore = rows.length > limitN;
  const page = hasMore ? rows.slice(0, limitN) : rows;
  const changes = [];
  for (const r of page) {
    changes.push({
      seq: r.seq,
      entityType: r.entity_type,
      entityId: r.entity_id,
      op: r.op,
      revision: r.revision,
      changedAt: r.changed_at,
      data: getEntityData(db, r.entity_type, r.entity_id),
    });
  }
  return {
    ok: true,
    epoch: getEpoch(db),
    nextSeq: page.length ? page[page.length - 1].seq : sinceN,
    hasMore,
    changes,
  };
}

function ensureConflictVolume(db, bookId, device, now) {
  let vol = db.prepare("SELECT * FROM volumes WHERE book_id = ? AND title = '冲突副本' AND deleted_at IS NULL ORDER BY sort_order LIMIT 1").get(bookId);
  if (vol) return vol;
  const maxRow = db.prepare('SELECT COALESCE(MAX(sort_order), 0) AS m FROM volumes WHERE book_id = ?').get(bookId);
  const id = uuid();
  const sortOrder = int(maxRow.m) + 100;
  db.prepare('INSERT INTO volumes(id, book_id, title, sort_order, revision, created_at, updated_at, updated_by_device_id) VALUES (?, ?, ?, ?, 1, ?, ?, ?)')
    .run(id, bookId, '冲突副本', sortOrder, now, now, device.id);
  addChange(db, 'volume', id, 1, 'upsert', device.id, now);
  return db.prepare('SELECT * FROM volumes WHERE id = ?').get(id);
}

function chapterTitleWithDevice(baseTitle, device, now) {
  const label = device.name && device.name.trim() ? device.name.trim() : device.id.slice(0, 6);
  return `${baseTitle || '未命名章节'}（冲突副本·${label}·${formatLocalMinute(new Date(now))}）`;
}

function insertChapterRow(db, data, device, now) {
  db.prepare(`INSERT INTO chapters(id, book_id, volume_id, title, content, kind, sort_order, word_count, revision, created_at, updated_at, updated_by_device_id, deleted_at)
    VALUES (@id, @bookId, @volumeId, @title, @content, @kind, @sortOrder, @wordCount, @revision, @createdAt, @updatedAt, @updatedByDeviceId, NULL)`)
    .run({
      id: data.id, bookId: data.bookId, volumeId: data.volumeId ?? null, title: data.title ?? '',
      content: data.content ?? '', kind: data.kind ?? 'body', sortOrder: int(data.sortOrder),
      wordCount: countWords(data.content ?? ''), revision: data.revision ?? 1,
      createdAt: data.createdAt ?? now, updatedAt: data.updatedAt ?? now, updatedByDeviceId: device.id,
    });
  addChange(db, 'chapter', data.id, data.revision ?? 1, 'upsert', device.id, now);
}

function validateChapterPlacement(db, bookId, volumeId, kind) {
  const book = db.prepare('SELECT * FROM books WHERE id = ?').get(bookId);
  if (!book) throw errorResponse('validation-failed', '章节所属作品不存在');
  if (book.deleted_at) throw errorResponse('validation-failed', '章节所属作品已删除');
  if (kind === 'outline') return { book, volume: null };
  if (!volumeId) throw errorResponse('validation-failed', '正文章节必须指定卷');
  const volume = db.prepare('SELECT * FROM volumes WHERE id = ?').get(volumeId);
  if (!volume || volume.book_id !== bookId) throw errorResponse('validation-failed', '卷不存在或不属于该书');
  if (volume.deleted_at) throw errorResponse('validation-failed', '所属卷已删除');
  return { book, volume };
}

function createConflictRecord(db, fields, device, now) {
  const id = uuid();
  db.prepare(`INSERT INTO conflicts(id, entity_type, entity_id, book_id, chapter_id, copy_chapter_id, reason, device_id, device_name, base_revision, server_revision, created_at)
    VALUES (@id, @entityType, @entityId, @bookId, @chapterId, @copyChapterId, @reason, @deviceId, @deviceName, @baseRevision, @serverRevision, @createdAt)`)
    .run({
      id, entityType: fields.entityType, entityId: fields.entityId, bookId: fields.bookId ?? '',
      chapterId: fields.chapterId ?? null, copyChapterId: fields.copyChapterId ?? null,
      reason: fields.reason, deviceId: device.id, deviceName: device.name || '',
      baseRevision: fields.baseRevision, serverRevision: fields.serverRevision, createdAt: now,
    });
  addChange(db, 'conflict', id, null, 'upsert', device.id, now);
  return db.prepare('SELECT * FROM conflicts WHERE id = ?').get(id);
}

function applyChapter(db, mut, device, now) {
  const id = String(mut.entityId || '');
  if (!id) throw errorResponse('bad-request', '缺少 entityId');
  const action = mut.action;
  const baseRevision = mut.baseRevision === undefined || mut.baseRevision === null ? 0 : int(mut.baseRevision);
  const existing = db.prepare('SELECT * FROM chapters WHERE id = ?').get(id);
  const payload = mut.payload || {};
  if (action === 'upsert') {
    const content = normalizeNewlines(str(payload.content ?? existing?.content ?? '', 'content', MAX_CONTENT));
    const title = str(payload.title ?? existing?.title ?? '', 'title', 500);
    const kind = payload.kind ?? existing?.kind ?? 'body';
    if (!['body', 'outline'].includes(kind)) throw errorResponse('validation-failed', 'kind 只能是 body 或 outline');
    if (!existing) {
      const bookId = payload.bookId ?? existing?.book_id;
      if (!bookId) throw errorResponse('validation-failed', '缺少 bookId');
      let volumeId = kind === 'outline' ? null : (payload.volumeId ?? null);
      validateChapterPlacement(db, bookId, volumeId, kind);
      let sortOrder = payload.sortOrder;
      if (sortOrder === undefined || sortOrder === null) {
        const row = kind === 'outline'
          ? db.prepare("SELECT COALESCE(MAX(sort_order), 0) AS m FROM chapters WHERE book_id = ? AND kind = 'outline'").get(bookId)
          : db.prepare('SELECT COALESCE(MAX(sort_order), 0) AS m FROM chapters WHERE book_id = ? AND volume_id = ?').get(bookId, volumeId);
        sortOrder = int(row.m) + 100;
      }
      insertChapterRow(db, {
        id, bookId, volumeId, title, content, kind, sortOrder, revision: 1,
        createdAt: now, updatedAt: now,
      }, device, now);
      return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'chapter', entityId: id, revision: 1, updatedAt: now };
    }
    if (baseRevision !== existing.revision) {
      const copyId = uuid();
      const copyKind = kind;
      let copyVolumeId = null;
      if (copyKind !== 'outline') {
        let vol = null;
        if (existing.volume_id) {
          vol = db.prepare('SELECT * FROM volumes WHERE id = ?').get(existing.volume_id);
          if (vol && vol.deleted_at) vol = null;
        }
        if (!vol) vol = ensureConflictVolume(db, existing.book_id, device, now);
        copyVolumeId = vol.id;
      }
      let copySortOrder = payload.sortOrder;
      if (copySortOrder === undefined || copySortOrder === null) {
        if (copyKind === 'outline') {
          copySortOrder = int(db.prepare("SELECT COALESCE(MAX(sort_order), 0) AS m FROM chapters WHERE book_id = ? AND kind = 'outline'").get(existing.book_id).m) + 100;
        } else {
          copySortOrder = int(db.prepare('SELECT COALESCE(MAX(sort_order), 0) AS m FROM chapters WHERE volume_id = ?').get(copyVolumeId).m) + 100;
        }
      }
      insertChapterRow(db, {
        id: copyId, bookId: existing.book_id, volumeId: copyVolumeId, kind: copyKind,
        title: chapterTitleWithDevice(title || existing.title, device, now), content,
        sortOrder: copySortOrder, revision: 1, createdAt: now, updatedAt: now,
      }, device, now);
      const conflict = createConflictRecord(db, {
        entityType: 'chapter', entityId: existing.id, bookId: existing.book_id,
        chapterId: existing.id, copyChapterId: copyId,
        reason: existing.deleted_at ? 'update_delete' : 'base_revision_mismatch',
        baseRevision, serverRevision: existing.revision,
      }, device, now);
      const current = db.prepare('SELECT * FROM chapters WHERE id = ?').get(existing.id);
      const copy = db.prepare('SELECT * FROM chapters WHERE id = ?').get(copyId);
      return {
        clientMutationId: mut.clientMutationId, status: 'conflict', entityType: 'chapter', entityId: id,
        revision: existing.revision, updatedAt: existing.updated_at, seq: maxSeq(db),
        conflict: rowToConflict(conflict), current: rowToChapter(current), copy: rowToChapter(copy),
      };
    }
    // base revision matched: update
    const bookId = existing.book_id;
    const nextKind = kind;
    const nextVolumeId = nextKind === 'outline' ? null : (payload.volumeId !== undefined ? payload.volumeId : existing.volume_id);
    validateChapterPlacement(db, bookId, nextVolumeId, nextKind);
    const nextTitle = title;
    const normalContent = content;
    const revision = existing.revision + 1;
    db.prepare(`UPDATE chapters SET volume_id = ?, title = ?, content = ?, kind = ?, sort_order = ?, word_count = ?, revision = ?, updated_at = ?, updated_by_device_id = ?, deleted_at = NULL WHERE id = ?`)
      .run(nextVolumeId, nextTitle, normalContent, nextKind, payload.sortOrder !== undefined ? int(payload.sortOrder, existing.sort_order) : existing.sort_order,
        countWords(normalContent), revision, now, device.id, id);
    addChange(db, 'chapter', id, revision, 'upsert', device.id, now);
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'chapter', entityId: id, revision, updatedAt: now };
  }
  if (action === 'delete') {
    if (!existing) {
      return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'chapter', entityId: id, revision: 0, updatedAt: now };
    }
    if (existing.deleted_at) {
      return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'chapter', entityId: id, revision: existing.revision, updatedAt: existing.updated_at };
    }
    if (baseRevision !== existing.revision) {
      const conflict = createConflictRecord(db, {
        entityType: 'chapter', entityId: existing.id, bookId: existing.book_id, chapterId: existing.id,
        copyChapterId: null, reason: 'delete_update', baseRevision, serverRevision: existing.revision,
      }, device, now);
      return {
        clientMutationId: mut.clientMutationId, status: 'conflict', entityType: 'chapter', entityId: id,
        revision: existing.revision, updatedAt: existing.updated_at, seq: maxSeq(db),
        conflict: rowToConflict(conflict), current: rowToChapter(existing),
      };
    }
    const revision = existing.revision + 1;
    db.prepare('UPDATE chapters SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, revision, now, device.id, id);
    addChange(db, 'chapter', id, revision, 'delete', device.id, now);
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'chapter', entityId: id, revision, updatedAt: now };
  }
  throw errorResponse('bad-request', '不支持的 action');
}

function applyVolume(db, mut, device, now) {
  const id = String(mut.entityId || '');
  if (!id) throw errorResponse('bad-request', '缺少 entityId');
  const baseRevision = mut.baseRevision === undefined || mut.baseRevision === null ? 0 : int(mut.baseRevision);
  const existing = db.prepare('SELECT * FROM volumes WHERE id = ?').get(id);
  const payload = mut.payload || {};
  if (mut.action === 'upsert') {
    if (!existing) {
      const bookId = payload.bookId;
      if (!bookId) throw errorResponse('validation-failed', '缺少 bookId');
      const book = db.prepare('SELECT * FROM books WHERE id = ?').get(bookId);
      if (!book) throw errorResponse('validation-failed', '作品不存在');
      if (book.deleted_at) throw errorResponse('validation-failed', '作品已删除');
      const title = str(payload.title ?? '新卷', 'title', 500);
      let sortOrder = payload.sortOrder;
      if (sortOrder === undefined || sortOrder === null) {
        sortOrder = int(db.prepare('SELECT COALESCE(MAX(sort_order), 0) AS m FROM volumes WHERE book_id = ?').get(bookId).m) + 100;
      }
      db.prepare('INSERT INTO volumes(id, book_id, title, sort_order, revision, created_at, updated_at, updated_by_device_id) VALUES (?, ?, ?, ?, 1, ?, ?, ?)')
        .run(id, bookId, title, int(sortOrder), now, now, device.id);
      addChange(db, 'volume', id, 1, 'upsert', device.id, now);
      return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'volume', entityId: id, revision: 1, updatedAt: now };
    }
    if (baseRevision !== existing.revision) {
      return {
        clientMutationId: mut.clientMutationId, status: 'conflict', entityType: 'volume', entityId: id,
        reason: 'base_revision_mismatch', revision: existing.revision, updatedAt: existing.updated_at,
        current: rowToVolume(existing),
      };
    }
    const nextTitle = payload.title !== undefined ? str(payload.title, 'title', 500) : existing.title;
    const nextSort = payload.sortOrder !== undefined ? int(payload.sortOrder, existing.sort_order) : existing.sort_order;
    const revision = existing.revision + 1;
    db.prepare('UPDATE volumes SET title = ?, sort_order = ?, revision = ?, updated_at = ?, updated_by_device_id = ?, deleted_at = NULL WHERE id = ?')
      .run(nextTitle, nextSort, revision, now, device.id, id);
    addChange(db, 'volume', id, revision, 'upsert', device.id, now);
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'volume', entityId: id, revision, updatedAt: now };
  }
  if (mut.action === 'delete') {
    if (!existing) return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'volume', entityId: id, revision: 0, updatedAt: now };
    if (existing.deleted_at) return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'volume', entityId: id, revision: existing.revision, updatedAt: existing.updated_at };
    if (baseRevision !== existing.revision) {
      return { clientMutationId: mut.clientMutationId, status: 'conflict', entityType: 'volume', entityId: id, reason: 'delete_update', revision: existing.revision, updatedAt: existing.updated_at, current: rowToVolume(existing) };
    }
    const chapters = db.prepare('SELECT * FROM chapters WHERE volume_id = ? AND deleted_at IS NULL').all(id);
    for (const c of chapters) {
      const rev = c.revision + 1;
      db.prepare('UPDATE chapters SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, rev, now, device.id, c.id);
      addChange(db, 'chapter', c.id, rev, 'delete', device.id, now);
    }
    const revision = existing.revision + 1;
    db.prepare('UPDATE volumes SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, revision, now, device.id, id);
    addChange(db, 'volume', id, revision, 'delete', device.id, now);
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'volume', entityId: id, revision, updatedAt: now };
  }
  throw errorResponse('bad-request', '不支持的 action');
}

function applyBook(db, mut, device, now) {
  const id = String(mut.entityId || '');
  if (!id) throw errorResponse('bad-request', '缺少 entityId');
  const baseRevision = mut.baseRevision === undefined || mut.baseRevision === null ? 0 : int(mut.baseRevision);
  const existing = db.prepare('SELECT * FROM books WHERE id = ?').get(id);
  const payload = mut.payload || {};
  if (mut.action === 'upsert') {
    if (!existing) {
      const title = str(payload.title ?? '未命名作品', 'title', 500);
      const author = str(payload.author ?? '', 'author', 500);
      const intro = str(payload.intro ?? '', 'intro', 50_000);
      const sortOrder = payload.sortOrder !== undefined ? int(payload.sortOrder) : int(db.prepare('SELECT COALESCE(MAX(sort_order), 0) AS m FROM books').get().m) + 100;
      db.prepare('INSERT INTO books(id, title, author, intro, sort_order, revision, created_at, updated_at, updated_by_device_id) VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?)')
        .run(id, title, author, intro, sortOrder, now, now, device.id);
      addChange(db, 'book', id, 1, 'upsert', device.id, now);
      return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'book', entityId: id, revision: 1, updatedAt: now };
    }
    if (baseRevision !== existing.revision) {
      return {
        clientMutationId: mut.clientMutationId, status: 'conflict', entityType: 'book', entityId: id,
        reason: 'base_revision_mismatch', revision: existing.revision, updatedAt: existing.updated_at,
        current: rowToBook(existing),
      };
    }
    const nextTitle = payload.title !== undefined ? str(payload.title, 'title', 500) : existing.title;
    const nextAuthor = payload.author !== undefined ? str(payload.author, 'author', 500) : existing.author;
    const nextIntro = payload.intro !== undefined ? str(payload.intro, 'intro', 50_000) : existing.intro;
    const nextSort = payload.sortOrder !== undefined ? int(payload.sortOrder, existing.sort_order) : existing.sort_order;
    const revision = existing.revision + 1;
    db.prepare('UPDATE books SET title = ?, author = ?, intro = ?, sort_order = ?, revision = ?, updated_at = ?, updated_by_device_id = ?, deleted_at = NULL WHERE id = ?')
      .run(nextTitle, nextAuthor, nextIntro, nextSort, revision, now, device.id, id);
    addChange(db, 'book', id, revision, 'upsert', device.id, now);
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'book', entityId: id, revision, updatedAt: now };
  }
  if (mut.action === 'delete') {
    if (!existing) return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'book', entityId: id, revision: 0, updatedAt: now };
    if (existing.deleted_at) return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'book', entityId: id, revision: existing.revision, updatedAt: existing.updated_at };
    if (baseRevision !== existing.revision) {
      return { clientMutationId: mut.clientMutationId, status: 'conflict', entityType: 'book', entityId: id, reason: 'delete_update', revision: existing.revision, updatedAt: existing.updated_at, current: rowToBook(existing) };
    }
    const volumes = db.prepare('SELECT * FROM volumes WHERE book_id = ? AND deleted_at IS NULL').all(id);
    for (const v of volumes) {
      const chs = db.prepare('SELECT * FROM chapters WHERE volume_id = ? AND deleted_at IS NULL').all(v.id);
      for (const c of chs) {
        const rev = c.revision + 1;
        db.prepare('UPDATE chapters SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, rev, now, device.id, c.id);
        addChange(db, 'chapter', c.id, rev, 'delete', device.id, now);
      }
      const vrev = v.revision + 1;
      db.prepare('UPDATE volumes SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, vrev, now, device.id, v.id);
      addChange(db, 'volume', v.id, vrev, 'delete', device.id, now);
    }
    const outlines = db.prepare("SELECT * FROM chapters WHERE book_id = ? AND kind = 'outline' AND deleted_at IS NULL").all(id);
    for (const c of outlines) {
      const rev = c.revision + 1;
      db.prepare('UPDATE chapters SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, rev, now, device.id, c.id);
      addChange(db, 'chapter', c.id, rev, 'delete', device.id, now);
    }
    const revision = existing.revision + 1;
    db.prepare('UPDATE books SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, revision, now, device.id, id);
    addChange(db, 'book', id, revision, 'delete', device.id, now);
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'book', entityId: id, revision, updatedAt: now };
  }
  throw errorResponse('bad-request', '不支持的 action');
}

function applySnapshot(db, mut, device, now) {
  const id = String(mut.entityId || '');
  if (!id) throw errorResponse('bad-request', '缺少 entityId');
  const existing = db.prepare('SELECT * FROM snapshots WHERE id = ?').get(id);
  const payload = mut.payload || {};
  if (mut.action === 'upsert') {
    if (existing) {
      return { clientMutationId: mut.clientMutationId, status: 'duplicate', entityType: 'snapshot', entityId: id, revision: null, updatedAt: existing.created_at, snapshot: rowToSnapshot(existing) };
    }
    const chapterId = String(payload.chapterId || '');
    const bookId = String(payload.bookId || '');
    if (!chapterId || !bookId) throw errorResponse('validation-failed', '快照缺少 chapterId 或 bookId');
    const content = normalizeNewlines(str(payload.content ?? '', 'content', MAX_CONTENT));
    const reason = payload.reason || 'manual';
    if (!['manual', 'auto', 'beforeFormat', 'beforeRestore', 'beforeConflictResolve'].includes(reason)) throw errorResponse('validation-failed', '快照 reason 非法');
    db.prepare(`INSERT INTO snapshots(id, chapter_id, book_id, title, content, word_count, reason, chapter_revision, note, created_at, created_by_device_id)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`)
      .run(id, chapterId, bookId, str(payload.title ?? '', 'title', 500), content, countWords(content), reason,
        int(payload.chapterRevision), str(payload.note ?? '', 'note', 1000), now, device.id);
    addChange(db, 'snapshot', id, null, 'upsert', device.id, now);
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'snapshot', entityId: id, revision: null, updatedAt: now };
  }
  if (mut.action === 'delete') {
    if (!existing) return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'snapshot', entityId: id, revision: null, updatedAt: now };
    if (!existing.deleted_at) {
      db.prepare('UPDATE snapshots SET deleted_at = ? WHERE id = ?').run(now, id);
      addChange(db, 'snapshot', id, null, 'delete', device.id, now);
    }
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'snapshot', entityId: id, revision: null, updatedAt: now };
  }
  throw errorResponse('bad-request', '不支持的 action');
}

function applySetting(db, mut, device, now) {
  const key = String(mut.entityId || '');
  if (!key) throw errorResponse('bad-request', '缺少 setting key');
  const existing = db.prepare('SELECT * FROM settings WHERE key = ?').get(key);
  const baseRevision = mut.baseRevision === undefined || mut.baseRevision === null ? 0 : int(mut.baseRevision);
  if (mut.action !== 'upsert') throw errorResponse('bad-request', '设置不支持删除');
  const payload = mut.payload || {};
  const valueJson = typeof payload.valueJson === 'string' ? payload.valueJson : JSON.stringify(payload.value ?? null);
  try { JSON.parse(valueJson); } catch { throw errorResponse('validation-failed', 'valueJson 不是合法 JSON'); }
  if (!existing) {
    db.prepare('INSERT INTO settings(key, value_json, revision, updated_at, updated_by_device_id) VALUES (?, ?, 1, ?, ?)').run(key, valueJson, now, device.id);
    addChange(db, 'setting', key, 1, 'upsert', device.id, now);
    return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'setting', entityId: key, revision: 1, updatedAt: now };
  }
  if (baseRevision !== existing.revision) {
    return {
      clientMutationId: mut.clientMutationId, status: 'conflict', entityType: 'setting', entityId: key,
      reason: 'settings_stale', revision: existing.revision, updatedAt: existing.updated_at,
      current: rowToSetting(existing),
    };
  }
  const revision = existing.revision + 1;
  db.prepare('UPDATE settings SET value_json = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE key = ?').run(valueJson, revision, now, device.id, key);
  addChange(db, 'setting', key, revision, 'upsert', device.id, now);
  return { clientMutationId: mut.clientMutationId, status: 'applied', entityType: 'setting', entityId: key, revision, updatedAt: now };
}

function applyMutation(db, mut, device, now) {
  if (!mut || typeof mut !== 'object') throw errorResponse('bad-request', 'mutation 非法');
  if (!mut.clientMutationId) throw errorResponse('bad-request', '缺少 clientMutationId');
  if (!mut.entityId) throw errorResponse('bad-request', '缺少 entityId');
  switch (mut.entityType) {
    case 'chapter': return applyChapter(db, mut, device, now);
    case 'volume': return applyVolume(db, mut, device, now);
    case 'book': return applyBook(db, mut, device, now);
    case 'snapshot': return applySnapshot(db, mut, device, now);
    case 'setting': return applySetting(db, mut, device, now);
    default: throw errorResponse('bad-request', '不支持的 entityType');
  }
}

export function pushMutations(db, body = {}) {
  const deviceId = String(body.deviceId || '');
  if (!deviceId) throw errorResponse('bad-request', '缺少 deviceId');
  const deviceName = String(body.deviceName || '').slice(0, 80);
  const platform = String(body.platform || 'web').slice(0, 20);
  const mutations = Array.isArray(body.mutations) ? body.mutations : [];
  if (mutations.length > MAX_MUTATIONS) throw errorResponse('payload-too-large', `单次 push 最多 ${MAX_MUTATIONS} 条 mutations`);
  const now = nowIso();
  const results = [];
  const outer = db.transaction(() => {
    const device = ensureDevice(db, deviceId, deviceName, platform);
    const applyOne = db.transaction((mut) => {
      const dupRow = db.prepare('SELECT result_json FROM sync_receipts WHERE client_mutation_id = ?').get(String(mut.clientMutationId || ''));
      if (dupRow) {
        const cached = JSON.parse(dupRow.result_json);
        return { ...cached, status: 'duplicate' };
      }
      const result = applyMutation(db, mut, device, now);
      if (result.status !== 'rejected') {
        db.prepare('INSERT OR REPLACE INTO sync_receipts(client_mutation_id, device_id, entity_type, entity_id, result_json, created_at) VALUES (?, ?, ?, ?, ?, ?)')
          .run(String(mut.clientMutationId), deviceId, String(mut.entityType || ''), String(mut.entityId || ''), JSON.stringify(result), now);
      }
      return result;
    });
    for (const mut of mutations) {
      try {
        results.push(applyOne(mut));
      } catch (err) {
        results.push({
          clientMutationId: mut?.clientMutationId ?? null, status: 'rejected',
          entityType: mut?.entityType ?? null, entityId: mut?.entityId ?? null,
          error: { code: err.code || 'validation-failed', message: err.message || 'mutation 被拒绝' },
        });
      }
    }
  });
  outer();
  return { ok: true, epoch: getEpoch(db), nextSeq: maxSeq(db), results };
}

export function resolveConflict(db, conflictId, resolution, deviceId = 'server', deviceName = '') {
  if (!['keep_both', 'use_copy', 'keep_server'].includes(resolution)) throw errorResponse('bad-request', 'resolution 只能是 keep_both / use_copy / keep_server');
  const conflict = db.prepare('SELECT * FROM conflicts WHERE id = ?').get(conflictId);
  if (!conflict) throw errorResponse('not-found', '冲突不存在');
  if (conflict.resolved_at) {
    if (conflict.resolution === resolution) return { ok: true, conflict: rowToConflict(conflict), alreadyResolved: true };
    throw errorResponse('conflict', '冲突已用其他方式解决');
  }
  const now = nowIso();
  const device = { id: deviceId || 'server', name: deviceName || '' };
  ensureDevice(db, device.id, device.name, 'web');
  const tx = db.transaction(() => {
    if (resolution === 'use_copy') {
      if (!conflict.copy_chapter_id) throw errorResponse('validation-failed', '该冲突没有副本');
      const master = db.prepare('SELECT * FROM chapters WHERE id = ?').get(conflict.chapter_id || conflict.entity_id);
      const copy = db.prepare('SELECT * FROM chapters WHERE id = ?').get(conflict.copy_chapter_id);
      if (!master || !copy) throw errorResponse('not-found', '冲突涉及的章节不存在');
      const snapshotId = uuid();
      db.prepare(`INSERT INTO snapshots(id, chapter_id, book_id, title, content, word_count, reason, chapter_revision, note, created_at, created_by_device_id)
        VALUES (?, ?, ?, ?, ?, ?, 'beforeConflictResolve', ?, ?, ?, ?)`)
        .run(snapshotId, master.id, master.book_id, master.title, master.content, countWords(master.content), master.revision, '解决冲突前自动快照', now, device.id);
      addChange(db, 'snapshot', snapshotId, null, 'upsert', device.id, now);
      const masterRev = master.revision + 1;
      db.prepare('UPDATE chapters SET content = ?, word_count = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?')
        .run(copy.content, countWords(copy.content), masterRev, now, device.id, master.id);
      addChange(db, 'chapter', master.id, masterRev, 'upsert', device.id, now);
      if (!copy.deleted_at) {
        const copyRev = copy.revision + 1;
        db.prepare('UPDATE chapters SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, copyRev, now, device.id, copy.id);
        addChange(db, 'chapter', copy.id, copyRev, 'delete', device.id, now);
      }
      db.prepare('UPDATE conflicts SET resolved_at = ?, resolution = ?, resolved_by_device_id = ? WHERE id = ?').run(now, resolution, device.id, conflictId);
      addChange(db, 'conflict', conflictId, null, 'upsert', device.id, now);
    } else if (resolution === 'keep_server') {
      if (conflict.copy_chapter_id) {
        const copy = db.prepare('SELECT * FROM chapters WHERE id = ?').get(conflict.copy_chapter_id);
        if (copy && !copy.deleted_at) {
          const copyRev = copy.revision + 1;
          db.prepare('UPDATE chapters SET deleted_at = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?').run(now, copyRev, now, device.id, copy.id);
          addChange(db, 'chapter', copy.id, copyRev, 'delete', device.id, now);
        }
      }
      db.prepare('UPDATE conflicts SET resolved_at = ?, resolution = ?, resolved_by_device_id = ? WHERE id = ?').run(now, resolution, device.id, conflictId);
      addChange(db, 'conflict', conflictId, null, 'upsert', device.id, now);
    } else {
      // keep_both: 主章节与副本都保留，仅标记已解决
      db.prepare('UPDATE conflicts SET resolved_at = ?, resolution = ?, resolved_by_device_id = ? WHERE id = ?').run(now, resolution, device.id, conflictId);
      addChange(db, 'conflict', conflictId, null, 'upsert', device.id, now);
    }
  });
  tx();
  return { ok: true, conflict: rowToConflict(db.prepare('SELECT * FROM conflicts WHERE id = ?').get(conflictId)), nextSeq: maxSeq(db), epoch: getEpoch(db) };
}
