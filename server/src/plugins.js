import fs from 'node:fs';
import path from 'node:path';
import { errorResponse, trimBlankEdges, normalizeNewlines } from './util.js';

/**
 * P2-04 插件/主题扩展（声明式、仅本机受信任来源）。
 * - 插件是放在本机插件目录里的 plugin.json，不含可执行代码；不联网拉取、不执行远程代码。
 * - type=theme：只允许一组白名单 CSS 变量（颜色/阴影等），由客户端作为 CSS 变量应用。
 * - type=export：只允许纯文本模板与有限占位符，服务端渲染，不执行脚本。
 */

export const PLUGIN_SCHEMA_VERSION = 1;
export const PLUGIN_ID_RE = /^[a-z0-9][a-z0-9-]{1,40}$/;
export const MAX_TEMPLATE_LENGTH = 10000;
export const MAX_THEME_TOKENS = 32;

export const THEME_TOKEN_WHITELIST = [
  'bg', 'surface', 'surface2', 'ink', 'ink2', 'ink3', 'line', 'line2',
  'accent', 'accent-ink', 'accent-soft', 'warn', 'warn-soft', 'danger', 'danger-soft', 'shadow',
];

const TEMPLATE_PLACEHOLDERS = ['title', 'author', 'intro', 'toc', 'body'];

const SAFE_CSS_VALUE_RE = /^[#a-zA-Z0-9(),.%\s-]{1,120}$/;
const UNSAFE_CSS_RE = /(url\s*\(|expression|javascript:|@import|<\/|;|\{|\})/i;

function invalid(file, msg) {
  const e = new Error(msg);
  e.pluginFile = file;
  return e;
}

function validateTheme(theme, file) {
  if (!theme || typeof theme !== 'object' || Array.isArray(theme)) throw invalid(file, 'theme 必须是对象');
  if (!theme.tokens || typeof theme.tokens !== 'object' || Array.isArray(theme.tokens)) throw invalid(file, 'theme.tokens 必须是对象');
  const keys = Object.keys(theme.tokens);
  if (keys.length === 0) throw invalid(file, 'theme.tokens 不能为空');
  if (keys.length > MAX_THEME_TOKENS) throw invalid(file, 'theme.tokens 过多');
  const tokens = {};
  for (const key of keys) {
    if (!THEME_TOKEN_WHITELIST.includes(key)) throw invalid(file, `theme.tokens 含不允许的键：${key}`);
    const value = theme.tokens[key];
    if (typeof value !== 'string' || !SAFE_CSS_VALUE_RE.test(value) || UNSAFE_CSS_RE.test(value)) {
      throw invalid(file, `theme.tokens.${key} 的值不合法`);
    }
    tokens[key] = value.trim();
  }
  return { tokens };
}

function validateExport(exp, file) {
  if (!exp || typeof exp !== 'object' || Array.isArray(exp)) throw invalid(file, 'export 必须是对象');
  const format = String(exp.format || 'txt');
  if (!['txt', 'md', 'html'].includes(format)) throw invalid(file, 'export.format 只支持 txt/md/html');
  const template = String(exp.template ?? '');
  if (!template.trim()) throw invalid(file, 'export.template 不能为空');
  if (template.length > MAX_TEMPLATE_LENGTH) throw invalid(file, 'export.template 过长');
  const names = [...template.matchAll(/\{\{\s*([a-zA-Z0-9_]+)\s*\}\}/g)].map((m) => m[1]);
  const bad = names.filter((n) => !TEMPLATE_PLACEHOLDERS.includes(n));
  if (bad.length) throw invalid(file, `export.template 含未知占位符：${[...new Set(bad)].join(', ')}`);
  return { format, template };
}

export function validatePluginManifest(raw, file = 'plugin.json') {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) throw invalid(file, '插件清单必须是对象');
  if (raw.schemaVersion !== PLUGIN_SCHEMA_VERSION) throw invalid(file, `schemaVersion 必须为 ${PLUGIN_SCHEMA_VERSION}`);
  const id = String(raw.id || '');
  if (!PLUGIN_ID_RE.test(id)) throw invalid(file, 'id 只能是小写字母/数字/连字符（2-41 位）');
  const name = String(raw.name || '').trim();
  if (!name || name.length > 60) throw invalid(file, 'name 必填且不超过 60 字');
  const version = String(raw.version || '').trim();
  if (!/^\d+\.\d+\.\d+([-+][0-9A-Za-z.-]+)?$/.test(version)) throw invalid(file, 'version 必须是 semver（如 1.0.0）');
  const type = String(raw.type || '');
  if (!['theme', 'export'].includes(type)) throw invalid(file, 'type 只能是 theme 或 export');
  const description = String(raw.description || '').slice(0, 300);
  const out = { schemaVersion: PLUGIN_SCHEMA_VERSION, id, name, version, type, description };
  if (type === 'theme') out.theme = validateTheme(raw.theme, file);
  if (type === 'export') out.export = validateExport(raw.export, file);
  return out;
}

/** 读取插件目录（每个子目录一个 plugin.json）。缺目录返回空；单个插件无效只记录错误不中断。 */
export function loadPlugins(pluginDirs = []) {
  const plugins = [];
  const errors = [];
  const seen = new Set();
  const sources = Array.isArray(pluginDirs) ? pluginDirs : [pluginDirs];
  for (const dir of sources) {
    if (!dir || !fs.existsSync(dir)) continue;
    let entries = [];
    try { entries = fs.readdirSync(dir, { withFileTypes: true }); } catch (err) {
      errors.push({ dir: path.basename(String(dir)), error: `无法读取目录：${err?.code || 'error'}` });
      continue;
    }
    for (const entry of entries) {
      if (!entry.isDirectory()) continue;
      const sub = path.join(dir, entry.name);
      const manifestPath = path.join(sub, 'plugin.json');
      if (!fs.existsSync(manifestPath)) continue;
      let raw;
      try {
        const text = fs.readFileSync(manifestPath, 'utf8');
        if (text.length > 64 * 1024) throw invalid(manifestPath, 'plugin.json 过大（上限 64KB）');
        raw = JSON.parse(text);
        const plugin = validatePluginManifest(raw, manifestPath);
        if (seen.has(plugin.id)) { errors.push({ dir: entry.name, error: `插件 id 重复：${plugin.id}` }); continue; }
        seen.add(plugin.id);
        plugins.push({ ...plugin, source: 'local' });
      } catch (err) {
        errors.push({ dir: entry.name, error: err?.pluginFile ? err.message : 'plugin.json 不是有效 JSON' });
      }
    }
  }
  plugins.sort((a, b) => (a.type === b.type ? a.id.localeCompare(b.id) : a.type.localeCompare(b.type)));
  return { plugins, errors };
}

export function findPlugin(pluginDirs, pluginId) {
  const { plugins } = loadPlugins(pluginDirs);
  return plugins.find((p) => p.id === pluginId) || null;
}

function renderChaptersBody(data, options = {}) {
  const includeOutline = options.includeOutline !== false;
  const includeChapterTitles = options.includeChapterTitles !== false;
  const includeVolumeTitles = options.includeVolumeTitles !== false;
  const blocks = [];
  const chapters = data.chapters || [];
  const volumes = data.volumes || [];
  if (includeOutline) {
    const outlines = chapters.filter((c) => c.kind === 'outline');
    const parts = outlines.map((c) => {
      const content = trimBlankEdges(c.content ?? '');
      if (!content) return '';
      return includeChapterTitles && c.title ? `${c.title}\n\n${content}` : content;
    }).filter(Boolean);
    if (parts.length) blocks.push('【大纲】', parts.join('\n\n'));
  }
  for (const vol of volumes) {
    if (includeVolumeTitles && vol.title) blocks.push(trimBlankEdges(vol.title));
    for (const ch of chapters.filter((c) => c.kind === 'body' && c.volumeId === vol.id)) {
      const content = trimBlankEdges(ch.content ?? '');
      if (!content) continue;
      const title = trimBlankEdges(ch.title ?? '');
      blocks.push(includeChapterTitles && title ? `${title}\n\n${content}` : content);
    }
  }
  const orphans = chapters.filter((c) => c.kind === 'body' && (!c.volumeId || !volumes.some((v) => v.id === c.volumeId)));
  for (const ch of orphans) {
    const content = trimBlankEdges(ch.content ?? '');
    if (!content) continue;
    const title = trimBlankEdges(ch.title ?? '');
    blocks.push(includeChapterTitles && title ? `${title}\n\n${content}` : content);
  }
  return blocks.join('\n\n');
}

/** 声明式导出模板渲染：只替换有限占位符，不执行任何表达式。 */
export function renderExportPlugin(plugin, data, options = {}) {
  if (!plugin || plugin.type !== 'export') throw errorResponse('bad-request', '不是导出插件');
  const template = plugin.export.template;
  const book = data.book || {};
  const includeOutline = options.includeOutline !== false;
  const includeChapterTitles = options.includeChapterTitles !== false;
  const tocLines = [];
  if (includeOutline) {
    for (const c of data.chapters || []) {
      if (c.kind === 'outline' && c.title) tocLines.push(c.title);
    }
  }
  for (const c of data.chapters || []) {
    if (c.kind === 'body' && c.title) tocLines.push(includeChapterTitles ? c.title : c.title);
  }
  const values = {
    title: normalizeNewlines(book.title ?? '').trim(),
    author: normalizeNewlines(book.author ?? '').trim(),
    intro: trimBlankEdges(book.intro ?? ''),
    toc: tocLines.join('\n'),
    body: renderChaptersBody(data, options),
  };
  return template.replace(/\{\{\s*([a-zA-Z0-9_]+)\s*\}\}/g, (_, name) => (values[name] ?? ''));
}

export function pluginExportMime(format) {
  if (format === 'html') return 'text/html; charset=utf-8';
  if (format === 'md') return 'text/markdown; charset=utf-8';
  return 'text/plain; charset=utf-8';
}

export function defaultPluginDirs({ builtinDir, dataDir } = {}) {
  const dirs = [];
  if (builtinDir) dirs.push(builtinDir);
  const userDir = process.env.WRITE_PLUGINS_DIR || (dataDir ? path.join(dataDir, 'plugins') : '');
  if (userDir) dirs.push(userDir);
  return dirs;
}
