import crypto from 'node:crypto';

export const APP_VERSION = '0.2.0';
export const SCHEMA_VERSION = 1;

export function nowIso() {
  return new Date().toISOString();
}

/** 字数口径：Unicode 码点计数，去除所有 Unicode White_Space 字符。 */
export function countWords(text) {
  if (!text) return 0;
  let n = 0;
  for (const ch of String(text)) {
    if (!/\p{White_Space}/u.test(ch)) n++;
  }
  return n;
}

export function normalizeNewlines(s) {
  return String(s ?? '').replace(/\r\n?/g, '\n').replace(/\uFEFF/g, '');
}

/** 去掉首尾纯空白行，保留中间所有字符（含行尾空白）。 */
export function trimBlankEdges(s) {
  const lines = normalizeNewlines(s).split('\n');
  while (lines.length && /^\s*$/u.test(lines[0])) lines.shift();
  while (lines.length && /^\s*$/u.test(lines[lines.length - 1])) lines.pop();
  return lines.join('\n');
}

export function sha256Hex(input) {
  return crypto.createHash('sha256').update(input).digest('hex');
}

export function uuid() {
  return crypto.randomUUID();
}

/** 用于冲突副本标题与导出文件名的时间，按服务器本地时区显示。 */
export function formatLocalMinute(date = new Date()) {
  const p = (n) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())} ${p(date.getHours())}:${p(date.getMinutes())}`;
}

export function formatLocalStamp(date = new Date()) {
  const p = (n) => String(n).padStart(2, '0');
  return `${date.getFullYear()}${p(date.getMonth() + 1)}${p(date.getDate())}-${p(date.getHours())}${p(date.getMinutes())}`;
}

export function formatLocalDate(date = new Date()) {
  const p = (n) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}`;
}

export function sanitizeFilename(name, fallback = '未命名作品') {
  let s = String(name ?? '').replace(/[\/\\:*?"<>|\u0000-\u001f]/g, '_').trim();
  if (!s) s = fallback;
  s = s.slice(0, 80);
  return s;
}

export const DEFAULT_PUNCTUATION = ['，', '。', '！', '？', '；', '：', '“', '”', '‘', '’', '（', '）', '——', '……', '《', '》'];

export const DEFAULT_SETTINGS = {
  'editor.theme': 'day',
  'editor.fontFamily': 'sans',
  'editor.fontSize': 18,
  'editor.lineHeight': 1.8,
  'editor.paragraphSpacing': 0.4,
  'editor.firstLineIndent': true,
  'editor.pageWidth': 'normal',
  'shortcut.punctuation': DEFAULT_PUNCTUATION,
  'shortcut.names': [],
  'shortcut.visible': true,
  'shortcut.keymap': { save: 'Ctrl+S', find: 'Ctrl+F', format: 'Ctrl+Shift+L', undo: 'Ctrl+Z', redo: 'Ctrl+Y' },
  'stats.dailyGoal': 2000,
  'export.template': 'default',
  'theme.plugin': '',
  'export.options': { includeOutline: true, includeBookHeader: true, includeVolumeTitles: true, includeChapterTitles: true },
};

export function defaultSettingValue(key) {
  return JSON.stringify(DEFAULT_SETTINGS[key] === undefined ? null : DEFAULT_SETTINGS[key]);
}

export function jsonParseSafe(s, fallback = null) {
  try { return JSON.parse(s); } catch { return fallback; }
}

export function errorResponse(code, message) {
  const e = new Error(message);
  e.code = code;
  return e;
}
