import { nowIso, errorResponse, jsonParseSafe } from './util.js';
import { addChange } from './db.js';

/**
 * P2-01 富文本/图文混排文档模型（与纯文本正文并存）。
 * 设计原则：正文 content 始终是纯文本、权威来源；图文文档作为独立 setting 存储
 * （key: chapter.rich.<chapterId>），随现有同步通道同步，旧数据/旧客户端不受影响。
 * 文档只允许白名单块类型，不存储/渲染任意 HTML。
 */

export const RICH_VERSION = 1;
export const MAX_BLOCKS = 2000;
export const MAX_BLOCK_TEXT = 20000;
export const MAX_DOC_JSON = 512 * 1024;

const ASSET_ID_RE = /^[a-f0-9]{64}\.(png|jpg|jpeg|webp|gif)$/;

export function richSettingKey(chapterId) {
  return `chapter.rich.${chapterId}`;
}

function str(v, max) {
  return String(v ?? '').slice(0, max);
}

function normalizeBlock(raw, index) {
  if (!raw || typeof raw !== 'object') throw errorResponse('validation-failed', `第 ${index + 1} 个内容块无效`);
  const type = String(raw.type || '');
  if (type === 'paragraph' || type === 'quote' || type === 'heading') {
    const text = str(raw.text, MAX_BLOCK_TEXT);
    if (type === 'heading') {
      const level = Math.trunc(Number(raw.level) || 2);
      return { type, text, level: Math.min(3, Math.max(1, level)) };
    }
    return { type, text };
  }
  if (type === 'image') {
    const assetId = String(raw.assetId || '');
    if (!ASSET_ID_RE.test(assetId)) throw errorResponse('validation-failed', `第 ${index + 1} 个图片块 assetId 无效`);
    return {
      type,
      assetId,
      alt: str(raw.alt, 200),
      caption: str(raw.caption, 500),
    };
  }
  throw errorResponse('validation-failed', `第 ${index + 1} 个内容块类型不支持：${type}`);
}

export function validateRichDoc(raw) {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) throw errorResponse('validation-failed', '图文文档必须是对象');
  if (!Array.isArray(raw.blocks)) throw errorResponse('validation-failed', '图文文档缺少 blocks 数组');
  if (raw.blocks.length > MAX_BLOCKS) throw errorResponse('validation-failed', `内容块超过上限 ${MAX_BLOCKS}`);
  const blocks = raw.blocks.map(normalizeBlock);
  const doc = { version: RICH_VERSION, blocks };
  if (JSON.stringify(doc).length > MAX_DOC_JSON) throw errorResponse('payload-too-large', '图文文档过大（上限 512KB）');
  return doc;
}

/** 从图文文档派生纯文本（用于“写回正文”与导出兼容）。 */
export function richToPlainText(doc) {
  const blocks = Array.isArray(doc?.blocks) ? doc.blocks : [];
  const parts = [];
  for (const b of blocks) {
    if (b.type === 'paragraph' || b.type === 'quote' || b.type === 'heading') {
      if (b.text && String(b.text).trim() !== '') parts.push(String(b.text));
    } else if (b.type === 'image') {
      parts.push(`[图片：${b.alt || b.assetId || '未命名'}]`);
    }
  }
  return parts.join('\n\n');
}

/** 纯文本 → 图文文档（按空行/换行拆段，供“从正文重建”）。 */
export function plainTextToRich(text) {
  const normalized = String(text ?? '').replace(/\r\n?/g, '\n').replace(/\uFEFF/g, '');
  const blocks = [];
  for (const line of normalized.split('\n')) {
    if (line.trim() === '') continue;
    blocks.push({ type: 'paragraph', text: line });
    if (blocks.length >= MAX_BLOCKS) break;
  }
  return { version: RICH_VERSION, blocks };
}

export function getRichDoc(db, chapterId) {
  const row = db.prepare('SELECT value_json, revision FROM settings WHERE key = ?').get(richSettingKey(chapterId));
  if (!row) return null;
  const parsed = jsonParseSafe(row.value_json, null);
  if (!parsed || typeof parsed !== 'object') return null;
  try {
    return { doc: validateRichDoc(parsed), revision: row.revision };
  } catch {
    return null;
  }
}

export function saveRichDoc(db, chapterId, rawDoc, deviceId = 'server') {
  const chapter = db.prepare('SELECT id FROM chapters WHERE id = ? AND deleted_at IS NULL').get(chapterId);
  if (!chapter) throw errorResponse('not-found', '章节不存在');
  const doc = validateRichDoc(rawDoc);
  const key = richSettingKey(chapterId);
  const now = nowIso();
  const existing = db.prepare('SELECT revision FROM settings WHERE key = ?').get(key);
  let revision;
  if (!existing) {
    revision = 1;
    db.prepare('INSERT INTO settings(key, value_json, revision, updated_at, updated_by_device_id) VALUES (?, ?, 1, ?, ?)')
      .run(key, JSON.stringify(doc), now, String(deviceId));
  } else {
    revision = existing.revision + 1;
    db.prepare('UPDATE settings SET value_json = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE key = ?')
      .run(JSON.stringify(doc), revision, now, String(deviceId), key);
  }
  addChange(db, 'setting', key, revision, 'upsert', String(deviceId), now);
  return { doc, revision, updatedAt: now };
}

export function deleteRichDoc(db, chapterId, deviceId = 'server') {
  const key = richSettingKey(chapterId);
  const existing = db.prepare('SELECT revision FROM settings WHERE key = ?').get(key);
  if (!existing) return { deleted: false };
  const revision = existing.revision + 1;
  const now = nowIso();
  db.prepare('DELETE FROM settings WHERE key = ?').run(key);
  addChange(db, 'setting', key, revision, 'delete', String(deviceId), now);
  return { deleted: true, revision };
}

/** 读取整本书的图文文档，键为 chapterId。 */
export function getBookRichDocs(db, bookId) {
  const chapters = db.prepare('SELECT id FROM chapters WHERE book_id = ? AND deleted_at IS NULL').all(bookId);
  const out = {};
  for (const c of chapters) {
    const got = getRichDoc(db, c.id);
    if (got) out[c.id] = got.doc;
  }
  return out;
}

function escapeHtml(s) {
  return String(s ?? '').replace(/[&<>"']/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]));
}

/** 图文文档 → HTML 片段（图片 src 由调用方给出；导出时内嵌 data URI）。 */
export function richToHtml(doc, { assetSrc = (id) => `assets/${id}` } = {}) {
  const blocks = Array.isArray(doc?.blocks) ? doc.blocks : [];
  const out = [];
  for (const b of blocks) {
    if (b.type === 'paragraph') {
      out.push(`<p>${escapeHtml(b.text).replace(/\n/g, '<br>')}</p>`);
    } else if (b.type === 'quote') {
      out.push(`<blockquote>${escapeHtml(b.text).replace(/\n/g, '<br>')}</blockquote>`);
    } else if (b.type === 'heading') {
      const level = Math.min(3, Math.max(1, Number(b.level) || 2));
      out.push(`<h${level}>${escapeHtml(b.text)}</h${level}>`);
    } else if (b.type === 'image') {
      const caption = b.caption ? `<figcaption>${escapeHtml(b.caption)}</figcaption>` : '';
      out.push(`<figure><img src="${escapeHtml(assetSrc(b.assetId))}" alt="${escapeHtml(b.alt || '')}">${caption}</figure>`);
    }
  }
  return out.join('\n');
}
