import { nowIso, APP_VERSION, sha256Hex, sanitizeFilename, formatLocalStamp, errorResponse } from './util.js';
import { pullChanges, pushMutations, resolveConflict } from './sync.js';
import { ensureDevice, getEpoch, maxSeq, rowToDevice, setMeta } from './db.js';
import { getBooksList, getBookDetail, getBookExportData, getChapter, getSnapshots, getConflicts, getDevices } from './repo.js';
import { buildTxt, normalizeExportOptions } from './export/txt.js';
import { buildDocx } from './export/docx.js';
import { buildPdf } from './export/pdf.js';
import { buildMarkdown } from './export/md.js';
import { buildEpub } from './export/epub.js';
import { exportBackupZip, importBackupZip, runDailyBackup } from './backup.js';
import {
  searchBook, replaceInBook, parseTxtChapters, importTxtAsBook, recordDailyStat, getDailyStats,
} from './features.js';
import {
  webdavConfig, uploadBackupToWebdav, runWebdavRestoreDrill,
} from './remote-backup.js';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { getRichDoc, saveRichDoc, deleteRichDoc, getBookRichDocs, richToPlainText } from './rich.js';
import { saveImageAsset, readImageAsset } from './assets.js';
import { aiStatus, saveAiConfig, clearAiConfig, aiAssist, defaultAiConfigPath } from './ai.js';
import { loadPlugins, findPlugin, renderExportPlugin, pluginExportMime, defaultPluginDirs } from './plugins.js';
import { buildRichHtml } from './export/html.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const HTTP_STATUS = {
  'bad-request': 400,
  'unauthorized': 401,
  'not-found': 404,
  'conflict': 409,
  'payload-too-large': 413,
  'validation-failed': 422,
  'rate-limited': 429,
  'service-unavailable': 503,
};

export function sendError(reply, err) {
  const code = err?.code && HTTP_STATUS[err.code] ? err.code : 'internal';
  const status = HTTP_STATUS[code] || 500;
  const message = status === 500 ? '服务器内部错误' : (err?.message || '请求失败');
  if (status === 500) console.error('[write-server] error:', err?.stack || err);
  return reply.code(status).send({ ok: false, error: { code, message } });
}

export function registerApi(fastify, {
  db,
  backupDir = process.env.WRITE_BACKUP_DIR || '/root/backups/写作台',
  dataDir = process.env.WRITE_DATA_DIR || path.resolve(__dirname, '../data'),
  assetsDir = process.env.WRITE_ASSETS_DIR || path.join(dataDir, 'assets'),
  pluginsDirs = null,
  aiConfigPath = process.env.WRITE_AI_CONFIG || defaultAiConfigPath(dataDir),
} = {}) {
  const builtinPluginsDir = path.resolve(__dirname, '../plugins');
  const getPluginsDirs = () => pluginsDirs || defaultPluginDirs({ builtinDir: builtinPluginsDir, dataDir });

  fastify.get('/health', async () => ({ ok: true, version: APP_VERSION, time: nowIso() }));

  // P2-01 富文本/图文混排：图文文档独立存储（setting 键 chapter.rich.<chapterId>），正文纯文本不变
  fastify.get('/rich/:chapterId', async (req, reply) => {
    try {
      const chapter = getChapter(db, req.params.chapterId);
      if (!chapter) return sendError(reply, errorResponse('not-found', '章节不存在'));
      const got = getRichDoc(db, req.params.chapterId);
      return { ok: true, doc: got?.doc || null, revision: got?.revision || 0, plainText: got ? richToPlainText(got.doc) : null };
    } catch (err) { return sendError(reply, err); }
  });

  fastify.put('/rich/:chapterId', async (req, reply) => {
    try {
      const { doc, deviceId = 'server' } = req.body || {};
      return { ok: true, ...saveRichDoc(db, req.params.chapterId, doc, String(deviceId)) };
    } catch (err) { return sendError(reply, err); }
  });

  fastify.delete('/rich/:chapterId', async (req, reply) => {
    try {
      return { ok: true, ...deleteRichDoc(db, req.params.chapterId, String(req.query?.deviceId || 'server')) };
    } catch (err) { return sendError(reply, err); }
  });

  // P2-01 图片资源上传/读取（仅本机存储的位图，不抓取远程 URL）
  fastify.post('/assets', async (req, reply) => {
    try {
      if (!req.isMultipart || !req.isMultipart()) throw errorResponse('bad-request', '需要 multipart/form-data 文件上传');
      const file = await req.file();
      if (!file) throw errorResponse('bad-request', '缺少 file 字段');
      const buffer = await file.toBuffer();
      return { ok: true, asset: saveImageAsset(buffer, file.mimetype, assetsDir) };
    } catch (err) {
      if (err?.code === 'FST_REQ_FILE_TOO_LARGE' || err?.code === 'FST_FILES_LIMIT') return sendError(reply, errorResponse('payload-too-large', '图片超过 10MB'));
      return sendError(reply, err);
    }
  });

  fastify.get('/assets/:id', async (req, reply) => {
    const asset = readImageAsset(req.params.id, assetsDir);
    if (!asset) return sendError(reply, errorResponse('not-found', '图片不存在'));
    reply.header('Content-Type', asset.mime);
    reply.header('Cache-Control', 'public, max-age=31536000, immutable');
    return reply.send(asset.buffer);
  });

  // P2-02 AI 辅助：配置与密钥只存服务端本机（0600），状态接口不回显密钥
  fastify.get('/ai/status', async () => ({ ok: true, ...aiStatus(aiConfigPath) }));

  fastify.post('/ai/config', async (req, reply) => {
    try {
      const { endpoint, model, apiKey, clearKey = false } = req.body || {};
      saveAiConfig(aiConfigPath, { endpoint, model, apiKey }, { clearKey: Boolean(clearKey) });
      return { ok: true, ...aiStatus(aiConfigPath) };
    } catch (err) { return sendError(reply, err); }
  });

  fastify.delete('/ai/config', async () => {
    clearAiConfig(aiConfigPath);
    return { ok: true, ...aiStatus(aiConfigPath) };
  });

  fastify.post('/ai/assist', async (req, reply) => {
    try {
      const { action, text = '', instruction = '', context = '' } = req.body || {};
      return await aiAssist(aiConfigPath, { action, text, instruction, context });
    } catch (err) { return sendError(reply, err); }
  });

  // P2-04 插件/主题扩展（声明式、本机受信任来源）
  fastify.get('/plugins', async () => {
    const result = loadPlugins(getPluginsDirs());
    return { ok: true, plugins: result.plugins, errors: result.errors };
  });

  fastify.post('/export/plugin', async (req, reply) => {
    try {
      const { bookId, pluginId, options = {} } = req.body || {};
      if (!bookId || !pluginId) throw errorResponse('bad-request', '缺少 bookId 或 pluginId');
      const plugin = findPlugin(getPluginsDirs(), String(pluginId));
      if (!plugin || plugin.type !== 'export') throw errorResponse('not-found', '导出插件不存在');
      const data = getBookExportData(db, String(bookId));
      if (!data) throw errorResponse('not-found', '作品不存在或已删除');
      const text = renderExportPlugin(plugin, data, options || {});
      const ext = plugin.export.format;
      const stamp = formatLocalStamp(new Date());
      const filename = `${sanitizeFilename(data.book.title)}_${plugin.id}_${stamp}.${ext}`;
      const buffer = Buffer.from(text, 'utf8');
      reply.header('Content-Type', pluginExportMime(ext));
      reply.header('Content-Disposition', `attachment; filename="export.${ext}"; filename*=UTF-8''${encodeURIComponent(filename)}`);
      reply.header('X-Content-SHA256', sha256Hex(buffer));
      reply.header('Cache-Control', 'no-store');
      return reply.send(buffer);
    } catch (err) { return sendError(reply, err); }
  });

  fastify.get('/sync/pull', async (req) => {
    const { since = '0', limit = '200', deviceId = '', deviceName = '' } = req.query || {};
    if (deviceId) ensureDevice(db, String(deviceId), String(deviceName || ''), 'web');
    return pullChanges(db, { since: Number(since), limit: Number(limit) });
  });

  fastify.post('/sync/push', async (req, reply) => {
    try {
      return pushMutations(db, req.body || {});
    } catch (err) {
      return sendError(reply, err);
    }
  });

  fastify.get('/books', async () => ({ ok: true, books: getBooksList(db) }));

  fastify.get('/books/:bookId', async (req, reply) => {
    const withContent = ['1', 'true', 'yes'].includes(String(req.query?.withContent || '').toLowerCase());
    const book = getBookDetail(db, req.params.bookId, withContent);
    if (!book) return sendError(reply, errorResponse('not-found', '作品不存在'));
    return { ok: true, book };
  });

  fastify.get('/chapters/:chapterId', async (req, reply) => {
    const includeDeleted = ['1', 'true', 'yes'].includes(String(req.query?.includeDeleted || '').toLowerCase());
    const chapter = getChapter(db, req.params.chapterId, includeDeleted);
    if (!chapter) return sendError(reply, errorResponse('not-found', '章节不存在'));
    return { ok: true, chapter };
  });

  fastify.get('/chapters/:chapterId/snapshots', async (req) => {
    const limitRaw = Number(req.query?.limit || 50);
    const limit = Math.min(200, Math.max(1, Number.isFinite(limitRaw) ? Math.trunc(limitRaw) : 50));
    const withContent = ['1', 'true', 'yes'].includes(String(req.query?.withContent || '').toLowerCase());
    return { ok: true, snapshots: getSnapshots(db, req.params.chapterId, limit, withContent) };
  });

  // P1-01：全书搜索 / 跨章替换（替换前每章创建快照）
  fastify.get('/search', async (req, reply) => {
    try {
      const caseSensitive = ['1', 'true', 'yes'].includes(String(req.query?.caseSensitive || '').toLowerCase());
      return searchBook(db, { bookId: req.query?.bookId, query: req.query?.q ?? req.query?.query, caseSensitive });
    } catch (err) { return sendError(reply, err); }
  });

  fastify.post('/replace', async (req, reply) => {
    try {
      const { bookId, query, replacement = '', caseSensitive = false, deviceId = 'server' } = req.body || {};
      return replaceInBook(db, { bookId, query, replacement, caseSensitive: Boolean(caseSensitive), deviceId });
    } catch (err) { return sendError(reply, err); }
  });

  // P1-05：TXT 导入拆章（预览 + 确认导入）
  fastify.post('/import/txt/preview', async (req, reply) => {
    try {
      const { text, title = '' } = req.body || {};
      if (typeof text !== 'string' || !text.trim()) throw errorResponse('validation-failed', '缺少 TXT 文本');
      if (text.length > 2_000_000) throw errorResponse('payload-too-large', 'TXT 文本过大（上限 200 万字符）');
      const parsed = parseTxtChapters(text, { title: String(title || '') });
      return {
        ok: true, ...parsed,
        counts: { volumes: parsed.volumes.length, chapters: parsed.chapters.length },
      };
    } catch (err) { return sendError(reply, err); }
  });

  fastify.post('/import/txt', async (req, reply) => {
    try {
      const { title, author = '', intro = '', text, volumeTitle = '', deviceId = 'txt-import' } = req.body || {};
      return importTxtAsBook(db, { title, author, intro, text, volumeTitle, deviceId });
    } catch (err) { return sendError(reply, err); }
  });

  // P1-03：每日字数统计（按设备累计，服务端跨设备聚合）
  fastify.post('/stats/daily', async (req, reply) => {
    try {
      const { deviceId, deviceName = '', date, words } = req.body || {};
      return recordDailyStat(db, { deviceId, deviceName, date, words });
    } catch (err) { return sendError(reply, err); }
  });

  fastify.get('/stats/daily', async (req, reply) => {
    try {
      return getDailyStats(db, { days: req.query?.days });
    } catch (err) { return sendError(reply, err); }
  });

  fastify.get('/conflicts', async (req) => {
    const status = req.query?.status === 'all' ? 'all' : 'open';
    return { ok: true, conflicts: getConflicts(db, status) };
  });

  fastify.post('/conflicts/:id/resolve', async (req, reply) => {
    try {
      const { resolution, deviceId = 'server', deviceName = '' } = req.body || {};
      return resolveConflict(db, req.params.id, resolution, String(deviceId), String(deviceName));
    } catch (err) {
      return sendError(reply, err);
    }
  });

  fastify.post('/export', async (req, reply) => {
    try {
      const { bookId, format = 'txt', options = {} } = req.body || {};
      if (!bookId) throw errorResponse('bad-request', '缺少 bookId');
      if (!['txt', 'docx', 'pdf', 'md', 'epub', 'html'].includes(format)) throw errorResponse('bad-request', 'format 只能是 txt/docx/pdf/md/epub/html');
      const data = getBookExportData(db, String(bookId));
      if (!data) throw errorResponse('not-found', '作品不存在或已删除');
      const opts = normalizeExportOptions(options);
      let buffer;
      let mime;
      let ext;
      if (format === 'txt') {
        buffer = Buffer.from(buildTxt(data, opts), 'utf8');
        mime = 'text/plain; charset=utf-8';
        ext = 'txt';
      } else if (format === 'docx') {
        buffer = await buildDocx(data, opts);
        mime = 'application/vnd.openxmlformats-officedocument.wordprocessingml.document';
        ext = 'docx';
      } else if (format === 'pdf') {
        buffer = await buildPdf(data, opts);
        mime = 'application/pdf';
        ext = 'pdf';
      } else if (format === 'md') {
        buffer = Buffer.from(buildMarkdown(data, opts), 'utf8');
        mime = 'text/markdown; charset=utf-8';
        ext = 'md';
      } else if (format === 'epub') {
        buffer = buildEpub(data, opts);
        mime = 'application/epub+zip';
        ext = 'epub';
      } else {
        const richDocs = getBookRichDocs(db, String(bookId));
        buffer = Buffer.from(buildRichHtml(data, { richDocs, assetsDir, options: opts }), 'utf8');
        mime = 'text/html; charset=utf-8';
        ext = 'html';
      }
      const stamp = formatLocalStamp(new Date());
      const filename = `${sanitizeFilename(data.book.title)}_${ext.toUpperCase()}_${stamp}.${ext}`;
      reply.header('Content-Type', mime);
      reply.header('Content-Disposition', `attachment; filename="export.${ext}"; filename*=UTF-8''${encodeURIComponent(filename)}`);
      reply.header('X-Content-SHA256', sha256Hex(buffer));
      reply.header('Cache-Control', 'no-store');
      return reply.send(buffer);
    } catch (err) {
      return sendError(reply, err);
    }
  });

  fastify.get('/backup/export', async (req, reply) => {
    const { buffer } = exportBackupZip(db);
    const stamp = formatLocalStamp(new Date());
    const filename = `写作台备份_${stamp}.zip`;
    reply.header('Content-Type', 'application/zip');
    reply.header('Content-Disposition', `attachment; filename="backup.zip"; filename*=UTF-8''${encodeURIComponent(filename)}`);
    reply.header('X-Content-SHA256', sha256Hex(buffer));
    reply.header('Cache-Control', 'no-store');
    return reply.send(buffer);
  });

  fastify.post('/backup/import', async (req, reply) => {
    try {
      if (!req.isMultipart || !req.isMultipart()) throw errorResponse('bad-request', '需要 multipart/form-data 文件上传');
      const file = await req.file();
      if (!file) throw errorResponse('bad-request', '缺少 file 字段');
      const buffer = await file.toBuffer();
      const result = await importBackupZip(db, buffer, { backupDir });
      return result;
    } catch (err) {
      if (err?.code === 'FST_REQ_FILE_TOO_LARGE' || err?.code === 'FST_FILES_LIMIT') return sendError(reply, errorResponse('payload-too-large', '备份 ZIP 超过 100MB'));
      return sendError(reply, err);
    }
  });

  // P1-09：WebDAV 异地备份与恢复演练
  fastify.get('/backup/remote/status', async () => {
    const cfg = webdavConfig();
    let host = null;
    if (cfg) { try { host = new URL(cfg.url).host; } catch { host = '(invalid-url)'; } }
    return { ok: true, configured: Boolean(cfg), dir: cfg?.dir || '', host };
  });

  fastify.post('/backup/remote/upload', async (req, reply) => {
    try {
      const local = await runDailyBackup(db, backupDir);
      const upload = await uploadBackupToWebdav(local.path);
      return { ok: true, local, upload };
    } catch (err) { return sendError(reply, err); }
  });

  fastify.post('/backup/remote/drill', async (req, reply) => {
    try {
      return await runWebdavRestoreDrill({ backupDir });
    } catch (err) { return sendError(reply, err); }
  });

  fastify.get('/devices', async () => ({ ok: true, devices: getDevices(db) }));

  fastify.patch('/devices/:id', async (req, reply) => {
    const name = String(req.body?.name || '').trim().slice(0, 40);
    if (!name) return sendError(reply, errorResponse('validation-failed', '设备名不能为空'));
    const existing = db.prepare('SELECT * FROM devices WHERE id = ?').get(req.params.id);
    if (!existing) return sendError(reply, errorResponse('not-found', '设备不存在'));
    db.prepare('UPDATE devices SET name = ? WHERE id = ?').run(name, req.params.id);
    return { ok: true, device: rowToDevice(db.prepare('SELECT * FROM devices WHERE id = ?').get(req.params.id)) };
  });

  // 额外只读状态端点（本地运维用，经 nginx 时仍受站点 basic auth 保护）
  fastify.get('/sync/meta', async () => ({ ok: true, epoch: getEpoch(db), nextSeq: maxSeq(db) }));
}
