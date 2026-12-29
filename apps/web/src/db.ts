import Dexie, { type Table } from 'dexie';
import type {
  Book, Chapter, Conflict, EntityType, OutboxEntry, SettingRow, Snapshot, Volume,
} from './types';

export class WritingDatabase extends Dexie {
  books!: Table<Book, string>;
  volumes!: Table<Volume, string>;
  chapters!: Table<Chapter, string>;
  snapshots!: Table<Snapshot, string>;
  settings!: Table<SettingRow, string>;
  conflicts!: Table<Conflict, string>;
  outbox!: Table<OutboxEntry, string>;
  meta!: Table<{ key: string; value: string }, string>;

  constructor() {
    super('writing-desk');
    this.version(1).stores({
      books: 'id, updatedAt, deletedAt, dirty',
      volumes: 'id, bookId, sortOrder, deletedAt, dirty',
      chapters: 'id, bookId, volumeId, kind, sortOrder, updatedAt, deletedAt, dirty',
      snapshots: 'id, chapterId, createdAt, reason, deletedAt, dirty',
      settings: 'key',
      conflicts: 'id, resolvedAt, createdAt',
      outbox: 'clientMutationId, entityId, entityType, createdAt',
      meta: 'key',
    });
  }
}

export const db = new WritingDatabase();

export function nowIso(): string {
  return new Date().toISOString();
}

export function newId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') return crypto.randomUUID();
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

export async function queueMutation(
  entityType: EntityType,
  entityId: string,
  action: 'upsert' | 'delete',
  payload: Record<string, unknown>,
  baseRevision: number,
): Promise<OutboxEntry> {
  return db.transaction('rw', db.outbox, async () => {
    const items = await db.outbox.where('entityType').equals(entityType).toArray();
    const existing = items.find((e) => e.entityId === entityId);
    const now = nowIso();
    if (existing) {
      existing.action = action;
      existing.payload = payload;
      existing.createdAt = now;
      await db.outbox.put(existing);
      return existing;
    }
    const entry: OutboxEntry = {
      clientMutationId: newId(),
      entityType,
      entityId,
      action,
      payload,
      baseRevision: Number.isFinite(baseRevision) ? baseRevision : 0,
      createdAt: now,
    };
    await db.outbox.add(entry);
    return entry;
  });
}

export async function setLocalMeta(key: string, value: string): Promise<void> {
  await db.meta.put({ key, value });
}

export async function getLocalMeta(key: string): Promise<string | null> {
  const row = await db.meta.get(key);
  return row ? row.value : null;
}

export async function setSettingValue(key: string, value: unknown): Promise<SettingRow> {
  const valueJson = JSON.stringify(value);
  return db.transaction('rw', db.settings, db.outbox, async () => {
    const existing = await db.settings.get(key);
    const now = nowIso();
    const base = existing?.baseRevision ?? existing?.revision ?? 0;
    const row: SettingRow = {
      key,
      valueJson,
      revision: existing?.revision ?? 0,
      updatedAt: now,
      updatedByDeviceId: existing?.updatedByDeviceId ?? null,
      dirty: 1,
      baseRevision: base,
    };
    await db.settings.put(row);
    await queueMutation('setting', key, 'upsert', { key, valueJson }, base);
    return row;
  });
}

export async function getOutboxForEntity(entityType: EntityType, entityId: string): Promise<OutboxEntry | undefined> {
  const items = await db.outbox.where('entityType').equals(entityType).toArray();
  return items.find((e) => e.entityId === entityId);
}

export function chapterPayload(ch: Chapter): Record<string, unknown> {
  return {
    bookId: ch.bookId,
    volumeId: ch.volumeId,
    title: ch.title,
    content: ch.content,
    kind: ch.kind,
    sortOrder: ch.sortOrder,
  };
}

export function bookPayload(b: Book): Record<string, unknown> {
  return { title: b.title, author: b.author, intro: b.intro, sortOrder: b.sortOrder };
}

export function volumePayload(v: Volume): Record<string, unknown> {
  return { bookId: v.bookId, title: v.title, sortOrder: v.sortOrder };
}

export function snapshotPayload(s: Snapshot): Record<string, unknown> {
  return {
    chapterId: s.chapterId, bookId: s.bookId, title: s.title, content: s.content,
    reason: s.reason, chapterRevision: s.chapterRevision, note: s.note,
  };
}
