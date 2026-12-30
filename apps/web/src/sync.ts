import {
  db, getLocalMeta, setLocalMeta, nowIso, newId,
} from './db';
import type { Book, Chapter, Conflict, OutboxEntry, SettingRow, Snapshot, Volume } from './types';

export interface DeviceInfo { deviceId: string; deviceName: string; platform: string }
export interface SyncResult {
  ok: boolean;
  offline?: boolean;
  error?: string;
  pushed?: number;
  pulled?: number;
  conflicts?: number;
  changedChapters?: string[];
  settingsChanged?: boolean;
  epochReset?: boolean;
}

const DEVICE_ID_KEY = 'writingdesk.deviceId';
const DEVICE_NAME_KEY = 'writingdesk.deviceName';

export function getDeviceInfo(): DeviceInfo {
  let deviceId = '';
  let deviceName = '';
  try {
    deviceId = localStorage.getItem(DEVICE_ID_KEY) || '';
    deviceName = localStorage.getItem(DEVICE_NAME_KEY) || '';
    if (!deviceId) {
      deviceId = newId();
      localStorage.setItem(DEVICE_ID_KEY, deviceId);
    }
  } catch {
    if (!deviceId) deviceId = newId();
  }
  const ua = typeof navigator !== 'undefined' ? navigator.userAgent : '';
  const platform = /Android/i.test(ua) ? 'android' : (/iPhone|iPad|iPod/i.test(ua) ? 'ios' : (/Mac/i.test(ua) ? 'mac' : (/Windows/i.test(ua) ? 'windows' : 'linux')));
  if (!deviceName) {
    const label = platform === 'android' ? 'Android 浏览器' : platform === 'ios' ? 'iOS 浏览器' : platform === 'mac' ? 'Mac 浏览器' : platform === 'windows' ? 'Windows 浏览器' : 'Linux 浏览器';
    deviceName = `Web · ${label}`;
    try { localStorage.setItem(DEVICE_NAME_KEY, deviceName); } catch { /* ignore */ }
  }
  return { deviceId, deviceName, platform: 'web' };
}

export function setDeviceName(name: string): void {
  try { localStorage.setItem(DEVICE_NAME_KEY, name.slice(0, 80)); } catch { /* ignore */ }
}

export function apiUrl(path: string): string {
  const clean = path.replace(/^\/+/, '');
  const base = getApiBase() || desktopDefaultBase();
  if (base) return `${base.replace(/\/+$/, '')}/api/${clean}`;
  return new URL(`api/${clean}`, document.baseURI).toString();
}

// P2-03 桌面客户端：Tauri WebView 里页面不是从服务端源加载，需要显式服务地址；
// 浏览器里留空即沿用同源 /write/api。
export function getApiBase(): string {
  try { return (localStorage.getItem('writingdesk.apiBase') || '').trim(); } catch { return ''; }
}

export function setApiBase(base: string): void {
  try {
    const clean = String(base || '').trim().replace(/\/+$/, '');
    if (clean) localStorage.setItem('writingdesk.apiBase', clean);
    else localStorage.removeItem('writingdesk.apiBase');
  } catch { /* ignore */ }
}

export function hasBasicAuth(): boolean {
  try { return Boolean(localStorage.getItem('writingdesk.basicAuth')); } catch { return false; }
}

export function setBasicAuth(username: string, password: string): void {
  try {
    if (!username && !password) { localStorage.removeItem('writingdesk.basicAuth'); return; }
    localStorage.setItem('writingdesk.basicAuth', btoa(unescape(encodeURIComponent(`${username}:${password}`))));
  } catch { /* ignore */ }
}

function desktopDefaultBase(): string {
  if (typeof window === 'undefined') return '';
  const w = window as unknown as { __TAURI_INTERNALS__?: unknown; __TAURI__?: unknown };
  return w.__TAURI_INTERNALS__ || w.__TAURI__ ? 'http://127.0.0.1:3090/write' : '';
}

function apiAuthHeaders(): Record<string, string> {
  const base = getApiBase() || desktopDefaultBase();
  if (!base) return {};
  try {
    const raw = localStorage.getItem('writingdesk.basicAuth');
    if (raw) return { Authorization: `Basic ${raw}` };
  } catch { /* ignore */ }
  return {};
}

type FetchLike = (input: string, init?: RequestInit) => Promise<Response>;

let tauriFetchPromise: Promise<FetchLike | null> | null = null;

async function desktopFetch(): Promise<FetchLike | null> {
  if (typeof window === 'undefined') return null;
  const w = window as unknown as { __TAURI_INTERNALS__?: unknown; __TAURI__?: unknown };
  if (!(w.__TAURI_INTERNALS__ || w.__TAURI__)) return null;
  if (!tauriFetchPromise) {
    tauriFetchPromise = import('@tauri-apps/plugin-http')
      .then((mod) => ((mod.fetch as unknown) as FetchLike))
      .catch(() => null);
  }
  return tauriFetchPromise;
}

export async function apiFetch(path: string, init?: RequestInit): Promise<Response> {
  const crossOrigin = Boolean(getApiBase() || desktopDefaultBase());
  const headers = { ...apiAuthHeaders(), ...(init?.headers || {}) };
  // 桌面客户端（Tauri）走原生 HTTP 插件：绕过 WebView 的跨源限制与 basic auth 预检
  const nativeFetch = await desktopFetch();
  if (nativeFetch) {
    return nativeFetch(apiUrl(path), { ...init, headers });
  }
  return fetch(apiUrl(path), {
    ...init,
    credentials: crossOrigin ? 'omit' : 'same-origin',
    headers,
  });
}

export class ApiError extends Error {
  code: string;
  status: number;
  constructor(message: string, code = 'internal', status = 500) {
    super(message);
    this.code = code;
    this.status = status;
  }
}

async function readError(res: Response): Promise<ApiError> {
  let code = 'http-error';
  let message = `请求失败（HTTP ${res.status}）`;
  try {
    const data = await res.json() as { error?: { code?: string; message?: string } };
    if (data?.error?.code) code = data.error.code;
    if (data?.error?.message) message = data.error.message;
  } catch { /* ignore */ }
  if (res.status === 401) {
    code = 'unauthorized';
    message = '需要站点密码验证（浏览器 basic auth）';
  }
  return new ApiError(message, code, res.status);
}

async function fetchJson<T = any>(path: string, init?: RequestInit): Promise<T> {
  let res: Response;
  try {
    res = await apiFetch(path, {
      ...init,
      headers: { 'Content-Type': 'application/json', ...(init?.headers || {}) },
    });
  } catch {
    throw new ApiError('无法连接服务器（离线或网络错误）', 'network', 0);
  }
  if (!res.ok) throw await readError(res);
  return await res.json() as T;
}

let syncPromise: Promise<SyncResult> | null = null;

export function syncNow(): Promise<SyncResult> {
  if (syncPromise) return syncPromise;
  const run = (async (): Promise<SyncResult> => {
    if (typeof navigator !== 'undefined' && navigator.onLine === false) {
      return { ok: false, offline: true, error: '当前离线，改动已保存在本机，联网后自动同步' };
    }
    const device = getDeviceInfo();
    try {
      const pushedInfo = await pushOutbox(device);
      const pulledInfo = await pullAll(device);
      await setLocalMeta('lastSyncAt', nowIso());
      const conflicts = (await db.conflicts.toArray()).filter((c) => !c.resolvedAt).length;
      return {
        ok: true,
        pushed: pushedInfo.count,
        pulled: pulledInfo.count,
        conflicts,
        changedChapters: pulledInfo.changedChapters,
        settingsChanged: pulledInfo.settingsChanged || pushedInfo.settingsChanged,
        epochReset: pulledInfo.epochReset,
      };
    } catch (err) {
      const message = err instanceof Error ? err.message : '同步失败';
      return { ok: false, error: message };
    }
  })();
  syncPromise = run;
  run.finally(() => { if (syncPromise === run) syncPromise = null; });
  return run;
}

async function clearLocalEntities(): Promise<void> {
  await db.transaction('rw', [db.books, db.volumes, db.chapters, db.snapshots, db.settings, db.conflicts], async () => {
    await Promise.all([
      db.books.clear(), db.volumes.clear(), db.chapters.clear(),
      db.snapshots.clear(), db.settings.clear(), db.conflicts.clear(),
    ]);
  });
}

async function applyPullChanges(changes: any[]): Promise<{ changedChapters: Set<string>; settingsChanged: boolean; count: number }> {
  const changedChapters = new Set<string>();
  let settingsChanged = false;
  let count = 0;
  await db.transaction('rw', [db.books, db.volumes, db.chapters, db.snapshots, db.settings, db.conflicts, db.outbox], async () => {
    const outbox = await db.outbox.toArray();
    const pending = new Set(outbox.map((e) => `${e.entityType}:${e.entityId}`));
    for (const ch of changes) {
      const type = ch.entityType as string;
      const id = ch.entityId as string;
      if (!type || !id) continue;
      if (pending.has(`${type}:${id}`)) continue; // 本地有未推送草稿：保留本地，推送时由服务端判定冲突
      const data = ch.data;
      if (!data) continue;
      count++;
      if (type === 'book') {
        const row: Book = { ...(data as Book), dirty: 0, baseRevision: Number(data.revision) || 0 };
        await db.books.put(row);
      } else if (type === 'volume') {
        const row: Volume = { ...(data as Volume), dirty: 0, baseRevision: Number(data.revision) || 0 };
        await db.volumes.put(row);
      } else if (type === 'chapter') {
        const row: Chapter = { ...(data as Chapter), dirty: 0, baseRevision: Number(data.revision) || 0 };
        await db.chapters.put(row);
        changedChapters.add(row.id);
      } else if (type === 'snapshot') {
        const row: Snapshot = { ...(data as Snapshot), dirty: 0 };
        await db.snapshots.put(row);
      } else if (type === 'setting') {
        const row: SettingRow = { ...(data as SettingRow), dirty: 0, baseRevision: Number(data.revision) || 0 };
        await db.settings.put(row);
        settingsChanged = true;
      } else if (type === 'conflict') {
        await db.conflicts.put(data as Conflict);
      }
    }
  });
  return { changedChapters, settingsChanged, count };
}

async function pullAll(device: DeviceInfo): Promise<{ count: number; changedChapters: string[]; settingsChanged: boolean; epochReset: boolean }> {
  let cursor = Number((await getLocalMeta('cursor')) || '0');
  let localEpoch = await getLocalMeta('epoch');
  let total = 0;
  const changed = new Set<string>();
  let settingsChanged = false;
  let epochReset = false;
  const limit = 500;
  for (let guard = 0; guard < 500; guard++) {
    const query = `sync/pull?since=${cursor}&limit=${limit}&deviceId=${encodeURIComponent(device.deviceId)}&deviceName=${encodeURIComponent(device.deviceName)}`;
    const res = await fetchJson<any>(query, { method: 'GET' });
    const serverEpoch = String(res.epoch || '');
    if (serverEpoch && serverEpoch !== localEpoch) {
      // 服务端备份导入 / 整库恢复换了 epoch：清空本地非 dirty 数据，从 0 全量重拉。
      await clearLocalEntities();
      cursor = 0;
      localEpoch = serverEpoch;
      await setLocalMeta('epoch', serverEpoch);
      await setLocalMeta('cursor', '0');
      epochReset = true;
      continue;
    }
    if (!localEpoch && serverEpoch) {
      localEpoch = serverEpoch;
      await setLocalMeta('epoch', serverEpoch);
    }
    const changes = Array.isArray(res.changes) ? res.changes : [];
    if (changes.length) {
      const applied = await applyPullChanges(changes);
      total += applied.count;
      applied.changedChapters.forEach((id) => changed.add(id));
      if (applied.settingsChanged) settingsChanged = true;
    }
    const next = Number(res.nextSeq);
    if (Number.isFinite(next)) {
      cursor = next;
      await setLocalMeta('cursor', String(cursor));
    }
    if (!res.hasMore) break;
  }
  return { count: total, changedChapters: [...changed], settingsChanged, epochReset };
}

async function pushOutbox(device: DeviceInfo): Promise<{ count: number; settingsChanged: boolean }> {
  const all = (await db.outbox.toArray()).sort((a, b) => a.createdAt.localeCompare(b.createdAt));
  let pushed = 0;
  let settingsChanged = false;
  for (let i = 0; i < all.length; i += 200) {
    const batch = all.slice(i, i + 200);
    const mutations = batch.map((e) => ({
      clientMutationId: e.clientMutationId,
      entityType: e.entityType,
      entityId: e.entityId,
      action: e.action,
      baseRevision: e.baseRevision,
      payload: e.payload,
    }));
    const res = await fetchJson<any>('sync/push', {
      method: 'POST',
      body: JSON.stringify({ deviceId: device.deviceId, deviceName: device.deviceName, platform: device.platform, mutations }),
    });
    const results = Array.isArray(res.results) ? res.results : [];
    const sc = await handlePushResults(batch, results);
    pushed += sc.applied;
    if (sc.settingsChanged) settingsChanged = true;
  }
  return { count: pushed, settingsChanged };
}

async function removeOutboxIfUnchanged(entry: OutboxEntry): Promise<boolean> {
  const current = await db.outbox.get(entry.clientMutationId);
  if (!current) return true;
  if (JSON.stringify(current.payload) !== JSON.stringify(entry.payload) || current.action !== entry.action) {
    return false; // 推送期间本地又改了：保留队列，下次再推（可能再产生一次冲突副本，不丢字）
  }
  await db.outbox.delete(entry.clientMutationId);
  return true;
}

async function handlePushResults(batch: OutboxEntry[], results: any[]): Promise<{ applied: number; settingsChanged: boolean }> {
  let applied = 0;
  let settingsChanged = false;
  const byId = new Map(batch.map((e) => [e.clientMutationId, e]));
  for (const r of results) {
    const sent = byId.get(r.clientMutationId);
    if (!sent) continue;
    if (r.status === 'rejected') {
      // 校验失败无法靠重试恢复；移除队列避免阻塞后续保存（正文草稿仍在本机，可修正后再次保存）
      await db.outbox.delete(sent.clientMutationId);
      continue;
    }
    const isConflict = Boolean(r.conflict) || Boolean(r.reason);
    if (!isConflict) {
      // applied / duplicate（普通）
      const removed = await removeOutboxIfUnchanged(sent);
      if (!removed) continue;
      if (typeof r.revision === 'number' && r.entityType !== 'snapshot') {
        const baseRev = r.revision;
        if (sent.entityType === 'book') {
          const row = await db.books.get(sent.entityId); if (row) await db.books.put({ ...row, revision: r.revision, baseRevision: baseRev, updatedAt: r.updatedAt || row.updatedAt, dirty: 0 });
        } else if (sent.entityType === 'volume') {
          const row = await db.volumes.get(sent.entityId); if (row) await db.volumes.put({ ...row, revision: r.revision, baseRevision: baseRev, updatedAt: r.updatedAt || row.updatedAt, dirty: 0 });
        } else if (sent.entityType === 'chapter') {
          const row = await db.chapters.get(sent.entityId); if (row) await db.chapters.put({ ...row, revision: r.revision, baseRevision: baseRev, updatedAt: r.updatedAt || row.updatedAt, dirty: 0 });
        } else if (sent.entityType === 'setting') {
          const row = await db.settings.get(sent.entityId); if (row) await db.settings.put({ ...row, revision: r.revision, baseRevision: baseRev, updatedAt: r.updatedAt || row.updatedAt, dirty: 0 });
          settingsChanged = true;
        }
      } else if (sent.entityType === 'snapshot') {
        const row = await db.snapshots.get(sent.entityId); if (row) await db.snapshots.put({ ...row, dirty: 0 });
      }
      applied++;
      continue;
    }
    // conflict：不覆盖本地未确认的更新；按服务端返回保留当前主记录与冲突副本。
    if (r.conflict && r.conflict.id) {
      const removed = await removeOutboxIfUnchanged(sent);
      if (removed) {
        if (r.current) {
          if (sent.entityType === 'chapter') {
            const cur = r.current as Chapter;
            await db.chapters.put({ ...cur, dirty: 0, baseRevision: Number(cur.revision) || 0 });
          } else if (sent.entityType === 'book') {
            const cur = r.current as Book;
            await db.books.put({ ...cur, dirty: 0, baseRevision: Number(cur.revision) || 0 });
          } else if (sent.entityType === 'volume') {
            const cur = r.current as Volume;
            await db.volumes.put({ ...cur, dirty: 0, baseRevision: Number(cur.revision) || 0 });
          }
        }
        if (r.copy) {
          const copy = r.copy as Chapter;
          await db.chapters.put({ ...copy, dirty: 0, baseRevision: Number(copy.revision) || 0 });
        }
        if (r.conflict) await db.conflicts.put(r.conflict as Conflict);
      }
      applied++;
      continue;
    }
    // 非章节实体 / setting 的冲突：更新本地为服务端最新，移除 outbox
    const removed = await removeOutboxIfUnchanged(sent);
    if (!removed) continue;
    if (r.current) {
      if (sent.entityType === 'setting') {
        const cur = r.current as SettingRow;
        await db.settings.put({ ...cur, dirty: 0, baseRevision: Number(cur.revision) || 0 });
        settingsChanged = true;
      } else if (sent.entityType === 'book') {
        const cur = r.current as Book;
        await db.books.put({ ...cur, dirty: 0, baseRevision: Number(cur.revision) || 0 });
      } else if (sent.entityType === 'volume') {
        const cur = r.current as Volume;
        await db.volumes.put({ ...cur, dirty: 0, baseRevision: Number(cur.revision) || 0 });
      }
    }
    applied++;
  }
  return { applied, settingsChanged };
}

export async function resolveConflictRemote(conflictId: string, resolution: 'keep_both' | 'use_copy' | 'keep_server'): Promise<void> {
  const device = getDeviceInfo();
  await fetchJson(`conflicts/${encodeURIComponent(conflictId)}/resolve`, {
    method: 'POST',
    body: JSON.stringify({ resolution, deviceId: device.deviceId, deviceName: device.deviceName }),
  });
}

export async function fetchServerExport(bookId: string, format: 'txt' | 'docx' | 'pdf' | 'md' | 'epub' | 'html', options: Record<string, unknown>): Promise<{ blob: Blob; filename: string; sha256: string | null }> {
  let res: Response;
  try {
    res = await apiFetch('export', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ bookId, format, options }),
    });
  } catch { throw new ApiError('无法连接服务器（导出需要联网）', 'network', 0); }
  if (!res.ok) throw await readError(res);
  const blob = await res.blob();
  const cd = res.headers.get('Content-Disposition') || '';
  let filename = `export.${format}`;
  const m = /filename\*=UTF-8''([^;]+)/i.exec(cd);
  if (m) { try { filename = decodeURIComponent(m[1]); } catch { /* ignore */ } }
  return { blob, filename, sha256: res.headers.get('X-Content-SHA256') };
}

export async function fetchBackupExport(): Promise<{ blob: Blob; filename: string }> {
  let res: Response;
  try {
    res = await apiFetch('backup/export', { method: 'GET' });
  } catch { throw new ApiError('无法连接服务器（备份导出需要联网）', 'network', 0); }
  if (!res.ok) throw await readError(res);
  const blob = await res.blob();
  const cd = res.headers.get('Content-Disposition') || '';
  let filename = '写作台备份.zip';
  const m = /filename\*=UTF-8''([^;]+)/i.exec(cd);
  if (m) { try { filename = decodeURIComponent(m[1]); } catch { /* ignore */ } }
  return { blob, filename };
}

export async function uploadBackupImport(file: File): Promise<any> {
  const form = new FormData();
  form.append('file', file);
  let res: Response;
  try {
    res = await apiFetch('backup/import', { method: 'POST', body: form });
  } catch { throw new ApiError('无法连接服务器（备份导入需要联网）', 'network', 0); }
  if (!res.ok) throw await readError(res);
  return res.json();
}

export async function listRecentConflictCount(): Promise<number> {
  return db.conflicts.filter((c) => !c.resolvedAt).count();
}

// ───────────── P1：搜索/替换、TXT 拆章、统计、WebDAV ─────────────

export interface SearchSnippet { index: number; length: number; before: string; match: string; after: string }
export interface SearchMatch {
  chapterId: string; title: string; kind: string; volumeId: string | null;
  count: number; snippets: SearchSnippet[];
}
export interface SearchResponse { ok: boolean; total: number; matches: SearchMatch[]; query: string; caseSensitive: boolean }
export interface ReplaceResponse {
  ok: boolean; totalReplaced: number;
  chapters: { chapterId: string; title: string; replaced: number; snapshotId: string; revision: number; wordCount: number }[];
  snapshots: unknown[];
}
export interface DailyStatsResponse {
  ok: boolean; goal: number; today: number; weekTotal: number;
  days: { date: string; words: number; devices: number; goal: number }[];
}
export interface TxtPreviewResponse {
  ok: boolean; volumes: { title: string }[];
  chapters: { title: string; content: string; volumeTitle: string; wordCount: number }[];
  counts: { volumes: number; chapters: number };
}

export async function searchBookApi(bookId: string, q: string, caseSensitive: boolean): Promise<SearchResponse> {
  return fetchJson<SearchResponse>(`search?bookId=${encodeURIComponent(bookId)}&q=${encodeURIComponent(q)}&caseSensitive=${caseSensitive ? '1' : '0'}`);
}

export async function replaceBookApi(payload: {
  bookId: string; query: string; replacement: string; caseSensitive: boolean; deviceId: string;
}): Promise<ReplaceResponse> {
  return fetchJson<ReplaceResponse>('replace', { method: 'POST', body: JSON.stringify(payload) });
}

export async function previewTxtImportApi(text: string, title = ''): Promise<TxtPreviewResponse> {
  return fetchJson<TxtPreviewResponse>('import/txt/preview', { method: 'POST', body: JSON.stringify({ text, title }) });
}

export async function importTxtBookApi(payload: {
  title: string; author: string; intro: string; text: string; volumeTitle?: string; deviceId: string;
}): Promise<{ ok: boolean; book: Book; counts: { volumes: number; chapters: number } }> {
  return fetchJson('import/txt', { method: 'POST', body: JSON.stringify(payload) });
}

export async function pushDailyStats(payload: { deviceId: string; deviceName: string; date: string; words: number }): Promise<{ ok: boolean }> {
  return fetchJson('stats/daily', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchDailyStats(days = 84): Promise<DailyStatsResponse> {
  return fetchJson<DailyStatsResponse>(`stats/daily?days=${days}`);
}

export async function fetchRemoteBackupStatus(): Promise<{ ok: boolean; configured: boolean; dir: string; host: string | null }> {
  return fetchJson('backup/remote/status');
}

export async function uploadRemoteBackup(): Promise<any> {
  return fetchJson('backup/remote/upload', { method: 'POST', body: '{}' });
}

export async function drillRemoteBackup(): Promise<any> {
  return fetchJson('backup/remote/drill', { method: 'POST', body: '{}' });
}

// ───────────── P2：图文、AI 辅助、插件/主题 ─────────────

export interface RichBlock {
  type: 'paragraph' | 'quote' | 'heading' | 'image';
  text?: string; level?: number; assetId?: string; alt?: string; caption?: string;
}
export interface RichDoc { version: number; blocks: RichBlock[] }
export interface AssetInfo { id: string; filename: string; mime: string; size: number; sha256: string }

export async function fetchRichDoc(chapterId: string): Promise<{ doc: RichDoc | null; revision: number; plainText: string | null }> {
  return fetchJson(`rich/${encodeURIComponent(chapterId)}`);
}

export async function saveRichDoc(chapterId: string, doc: RichDoc): Promise<{ doc: RichDoc; revision: number }> {
  const device = getDeviceInfo();
  return fetchJson(`rich/${encodeURIComponent(chapterId)}`, { method: 'PUT', body: JSON.stringify({ doc, deviceId: device.deviceId }) });
}

export async function deleteRichDocApi(chapterId: string): Promise<void> {
  const device = getDeviceInfo();
  await fetchJson(`rich/${encodeURIComponent(chapterId)}?deviceId=${encodeURIComponent(device.deviceId)}`, { method: 'DELETE' });
}

export function assetUrl(id: string): string {
  return apiUrl(`assets/${encodeURIComponent(id)}`);
}

export async function uploadAsset(file: File): Promise<AssetInfo> {
  const form = new FormData();
  form.append('file', file);
  let res: Response;
  try { res = await apiFetch('assets', { method: 'POST', body: form }); } catch { throw new ApiError('无法连接服务器（上传图片需要联网）', 'network', 0); }
  if (!res.ok) throw await readError(res);
  const data = await res.json() as { asset: AssetInfo };
  return data.asset;
}

export interface AiStatus { configured: boolean; endpoint: string; endpointHost?: string; model: string; hasKey: boolean; updatedAt: string | null }
export interface AiAssistResult { ok: boolean; action: string; text: string; model: string; usage: { promptTokens: number | null; completionTokens: number | null } | null }

export async function fetchAiStatus(): Promise<AiStatus> {
  return fetchJson<AiStatus>('ai/status');
}

export async function saveAiConfigApi(payload: { endpoint?: string; model?: string; apiKey?: string; clearKey?: boolean }): Promise<AiStatus> {
  return fetchJson<AiStatus>('ai/config', { method: 'POST', body: JSON.stringify(payload) });
}

export async function clearAiConfigApi(): Promise<AiStatus> {
  return fetchJson<AiStatus>('ai/config', { method: 'DELETE' });
}

export async function aiAssistApi(payload: { action: 'generate' | 'continue' | 'polish'; text?: string; instruction?: string; context?: string }): Promise<AiAssistResult> {
  return fetchJson<AiAssistResult>('ai/assist', { method: 'POST', body: JSON.stringify(payload) });
}

export interface PluginManifest {
  id: string; name: string; version: string; type: 'theme' | 'export'; description: string;
  theme?: { tokens: Record<string, string> };
  export?: { format: 'txt' | 'md' | 'html'; template: string };
}
export interface PluginListResponse { ok: boolean; plugins: PluginManifest[]; errors: { dir: string; error: string }[] }

export async function fetchPlugins(): Promise<PluginListResponse> {
  return fetchJson<PluginListResponse>('plugins');
}

export async function fetchPluginExport(bookId: string, pluginId: string, options: Record<string, unknown>): Promise<{ blob: Blob; filename: string; sha256: string | null }> {
  let res: Response;
  try {
    res = await apiFetch('export/plugin', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ bookId, pluginId, options }),
    });
  } catch { throw new ApiError('无法连接服务器（导出需要联网）', 'network', 0); }
  if (!res.ok) throw await readError(res);
  const blob = await res.blob();
  const cd = res.headers.get('Content-Disposition') || '';
  let filename = `export-${pluginId}`;
  const m = /filename\*=UTF-8''([^;]+)/i.exec(cd);
  if (m) { try { filename = decodeURIComponent(m[1]); } catch { /* ignore */ } }
  return { blob, filename, sha256: res.headers.get('X-Content-SHA256') };
}
