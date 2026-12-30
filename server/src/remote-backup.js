import fs from 'node:fs';
import path from 'node:path';
import { errorResponse, formatLocalStamp } from './util.js';

export function webdavConfig(env = process.env) {
  const raw = String(env.WRITE_WEBDAV_URL || '').trim();
  if (!raw) return null;
  return {
    url: raw.replace(/\/+$/, ''),
    user: String(env.WRITE_WEBDAV_USER || ''),
    password: String(env.WRITE_WEBDAV_PASSWORD || ''),
    dir: String(env.WRITE_WEBDAV_DIR || 'writing-desk').replace(/^\/+|\/+$/g, ''),
  };
}

function authHeaders(cfg, extra = {}) {
  const h = { ...extra };
  if (cfg.user || cfg.password) {
    h.Authorization = `Basic ${Buffer.from(`${cfg.user}:${cfg.password}`).toString('base64')}`;
  }
  return h;
}

function dirUrl(cfg) {
  const segs = cfg.dir.split('/').filter(Boolean).map(encodeURIComponent).join('/');
  return segs ? `${cfg.url}/${segs}/` : `${cfg.url}/`;
}

function fileUrl(cfg, filename) {
  return `${dirUrl(cfg)}${encodeURIComponent(filename)}`;
}

async function fetchWithTimeout(url, init = {}, ms = 120000) {
  return fetch(url, { ...init, signal: AbortSignal.timeout(ms) });
}

async function ensureDir(cfg) {
  const res = await fetchWithTimeout(dirUrl(cfg), {
    method: 'MKCOL', headers: authHeaders(cfg), signal: AbortSignal.timeout(30000),
  });
  // 201 created, 405 already exists, 200/204 okay; ignore others and let PUT show the real error
  return res.status;
}

/** P1-09：上传本地备份文件到 WebDAV。 */
export async function uploadBackupToWebdav(localPath, { env = process.env, config = null } = {}) {
  const cfg = config || webdavConfig(env);
  if (!cfg) throw errorResponse('validation-failed', '未配置 WebDAV（WRITE_WEBDAV_URL）');
  const buf = fs.readFileSync(localPath);
  const filename = path.basename(localPath);
  const target = fileUrl(cfg, filename);
  const put = () => fetchWithTimeout(target, {
    method: 'PUT',
    headers: authHeaders(cfg, { 'Content-Type': 'application/octet-stream', 'Content-Length': String(buf.length) }),
    body: buf,
  });
  let res = await put();
  if (res.status === 404 || res.status === 409) {
    await ensureDir(cfg).catch(() => {});
    res = await put();
  }
  if (!res.ok) throw errorResponse('service-unavailable', `WebDAV 上传失败 HTTP ${res.status}`);
  return { ok: true, filename, remoteUrl: target, status: res.status, bytes: buf.length };
}

/** 列出远端 latest write-*.db。 */
export async function listRemoteBackups(cfg) {
  const body = `<?xml version="1.0" encoding="utf-8"?><propfind xmlns="DAV:"><prop><getcontentlength/><getlastmodified/><resourcetype/></prop></propfind>`;
  const res = await fetchWithTimeout(dirUrl(cfg), {
    method: 'PROPFIND',
    headers: authHeaders(cfg, { Depth: '1', 'Content-Type': 'application/xml; charset=utf-8' }),
    body,
    signal: AbortSignal.timeout(30000),
  });
  if (![207, 200].includes(res.status)) throw errorResponse('service-unavailable', `WebDAV PROPFIND 失败 HTTP ${res.status}`);
  const xml = await res.text();
  const files = [];
  const re = /<[^>]*href[^>]*>([^<]+)<\/[^>]*href>/gi;
  let m;
  while ((m = re.exec(xml)) !== null) {
    let href = m[1].trim();
    try { href = decodeURIComponent(href); } catch { /* keep raw */ }
    const base = href.split('/').filter(Boolean).pop() || '';
    if (/^write-\d{4}-\d{2}-\d{2}\.db$/.test(base) && !files.includes(base)) files.push(base);
  }
  files.sort();
  return files;
}

export async function latestRemoteBackup(cfg) {
  const files = await listRemoteBackups(cfg);
  if (!files.length) throw errorResponse('not-found', 'WebDAV 上没有 write-YYYY-MM-DD.db 备份');
  const filename = files[files.length - 1];
  return { filename, url: fileUrl(cfg, filename), count: files.length };
}

/** P1-09：下载最新远端备份并做 SQLite integrity_check + 表结构恢复演练。 */
export async function runWebdavRestoreDrill({ backupDir, env = process.env, config = null } = {}) {
  const cfg = config || webdavConfig(env);
  if (!cfg) throw errorResponse('validation-failed', '未配置 WebDAV（WRITE_WEBDAV_URL）');
  const latest = await latestRemoteBackup(cfg);
  const res = await fetchWithTimeout(latest.url, { headers: authHeaders(cfg), method: 'GET' });
  if (!res.ok) throw errorResponse('service-unavailable', `WebDAV 下载失败 HTTP ${res.status}`);
  const buf = Buffer.from(await res.arrayBuffer());
  if (!buf.length) throw errorResponse('validation-failed', '远端备份为空');
  const dir = backupDir || process.env.WRITE_BACKUP_DIR || '/root/backups/写作台';
  fs.mkdirSync(dir, { recursive: true });
  const local = path.join(dir, `webdav-drill-${formatLocalStamp(new Date())}.db`);
  fs.writeFileSync(local, buf, { mode: 0o600 });
  const Database = (await import('better-sqlite3')).default;
  const checkDb = new Database(local, { readonly: true });
  let integrity = 'unknown';
  let tables = [];
  try {
    integrity = checkDb.pragma('integrity_check', { simple: true });
    tables = checkDb.prepare("SELECT name FROM sqlite_master WHERE type='table'").all().map((r) => r.name);
  } finally { checkDb.close(); }
  const required = ['books', 'volumes', 'chapters', 'snapshots', 'settings', 'change_log'];
  const missing = required.filter((t) => !tables.includes(t));
  if (integrity !== 'ok' || missing.length) {
    throw errorResponse('service-unavailable', `异地备份恢复演练失败：integrity=${integrity} missing=${missing.join(',')}`);
  }
  return {
    ok: true, remoteFile: latest.filename, remoteCount: latest.count,
    downloadedPath: local, bytes: buf.length, integrity,
    tables, missing,
  };
}
