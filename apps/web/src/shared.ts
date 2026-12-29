import type { AppSettings, Book, Chapter, Snapshot, Volume } from './types';

export const DEFAULT_PUNCTUATION = ['，', '。', '！', '？', '；', '：', '“', '”', '‘', '’', '（', '）', '——', '……', '《', '》'];

export const DEFAULT_SETTINGS: AppSettings = {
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
  'export.options': { includeOutline: true, includeBookHeader: true, includeVolumeTitles: true, includeChapterTitles: true },
};

export function normalizeNewlines(s: string): string {
  return String(s ?? '').replace(/\r\n?/g, '\n').replace(/\uFEFF/g, '');
}

/** 字数口径：Unicode 码点计数，去除所有 Unicode White_Space 字符。 */
export function countWords(text: string): number {
  if (!text) return 0;
  let n = 0;
  for (const ch of String(text)) {
    if (!/\p{White_Space}/u.test(ch)) n++;
  }
  return n;
}

export function trimBlankEdges(s: string): string {
  const lines = normalizeNewlines(s).split('\n');
  while (lines.length && /^\s*$/u.test(lines[0])) lines.shift();
  while (lines.length && /^\s*$/u.test(lines[lines.length - 1])) lines.pop();
  return lines.join('\n');
}

/** 一键排版（formatVersion=1）：确定性、幂等。 */
export function formatText(input: string): string {
  const lines = normalizeNewlines(input).split('\n').map((line) => line.replace(/^[ \t\u3000]+|[ \t\u3000]+$/g, ''));
  const out: string[] = [];
  for (const line of lines) {
    if (line === '') {
      if (out.length > 0 && out[out.length - 1] !== '') out.push('');
    } else {
      out.push(`\u3000\u3000${line}`);
    }
  }
  while (out.length && out[0] === '') out.shift();
  while (out.length && out[out.length - 1] === '') out.pop();
  return out.length ? `${out.join('\n')}\n` : '';
}

export interface ExportOptions {
  includeOutline: boolean;
  includeBookHeader: boolean;
  includeVolumeTitles: boolean;
  includeChapterTitles: boolean;
}

export function normalizeExportOptions(options?: Partial<ExportOptions> | null): ExportOptions {
  const o = options || {};
  return {
    includeOutline: o.includeOutline !== false,
    includeBookHeader: o.includeBookHeader !== false,
    includeVolumeTitles: o.includeVolumeTitles !== false,
    includeChapterTitles: o.includeChapterTitles !== false,
  };
}

function chapterBlock(chapter: Chapter, options: ExportOptions): string | null {
  const content = trimBlankEdges(chapter.content ?? '');
  if (!content) return null;
  const title = trimBlankEdges(chapter.title ?? '');
  if (options.includeChapterTitles && title) return `${title}\n\n${content}`;
  return content;
}

/** 与 server/src/export/txt.js 相同算法，离线导出逐字节一致。 */
export function buildTxtLocal(
  book: Book,
  volumesInput: Volume[],
  chaptersInput: Chapter[],
  rawOptions?: Partial<ExportOptions>,
): string {
  const options = normalizeExportOptions(rawOptions);
  const volumes = volumesInput.filter((v) => v.bookId === book.id && !v.deletedAt);
  const chapters = chaptersInput.filter((c) => c.bookId === book.id && !c.deletedAt);
  const blocks: string[] = [];
  if (options.includeBookHeader) {
    const title = normalizeNewlines(book.title ?? '').trim();
    if (title) {
      const lines = [title];
      const author = normalizeNewlines(book.author ?? '').trim();
      if (author) lines.push(`作者：${author}`);
      const intro = trimBlankEdges(book.intro ?? '');
      if (intro) lines.push('简介：', intro);
      blocks.push(lines.join('\n'));
    }
  }
  if (options.includeOutline) {
    const outlines = chapters
      .filter((c) => c.kind === 'outline')
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    const outBlocks = outlines.map((c) => chapterBlock(c, options)).filter((x): x is string => Boolean(x));
    if (outBlocks.length) blocks.push('【大纲】', ...outBlocks);
  }
  const vols = volumes.sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
  const bodyBlocks: string[] = [];
  for (const vol of vols) {
    if (options.includeVolumeTitles) {
      const vt = trimBlankEdges(vol.title ?? '');
      if (vt) bodyBlocks.push(vt);
    }
    const chs = chapters
      .filter((c) => c.kind === 'body' && c.volumeId === vol.id)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    for (const ch of chs) {
      const b = chapterBlock(ch, options);
      if (b) bodyBlocks.push(b);
    }
  }
  const hasBodyContent = bodyBlocks.some((b) => trimBlankEdges(b) !== '');
  if (hasBodyContent) {
    const showBodyHeading = options.includeBookHeader || options.includeOutline || options.includeVolumeTitles || options.includeChapterTitles;
    if (showBodyHeading) blocks.push('【正文】');
    blocks.push(...bodyBlocks);
  }
  const finalBlocks = blocks.map((b) => trimBlankEdges(b)).filter((b) => b !== '');
  return `${finalBlocks.join('\n\n')}\n`;
}

export interface DiffLine { type: 'same' | 'add' | 'del'; text: string }

/** 行级 LCS diff，用于历史版本对比；两侧很大时降级为前缀/后缀摘要。 */
export function diffLines(oldText: string, newText: string): DiffLine[] {
  const a = normalizeNewlines(oldText).split('\n');
  const b = normalizeNewlines(newText).split('\n');
  let prefix = 0;
  while (prefix < a.length && prefix < b.length && a[prefix] === b[prefix]) prefix++;
  let suffix = 0;
  while (suffix < a.length - prefix && suffix < b.length - prefix && a[a.length - 1 - suffix] === b[b.length - 1 - suffix]) suffix++;
  const am = a.slice(prefix, a.length - suffix);
  const bm = b.slice(prefix, b.length - suffix);
  const result: DiffLine[] = [];
  for (let i = 0; i < prefix; i++) result.push({ type: 'same', text: a[i] });
  if (am.length * bm.length <= 600_000) {
    const n = am.length, m = bm.length;
    const dp: Uint16Array[] = Array.from({ length: n + 1 }, () => new Uint16Array(m + 1));
    for (let i = n - 1; i >= 0; i--) {
      for (let j = m - 1; j >= 0; j--) {
        dp[i][j] = am[i] === bm[j] ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1]);
      }
    }
    let i = 0, j = 0;
    while (i < n && j < m) {
      if (am[i] === bm[j]) { result.push({ type: 'same', text: am[i] }); i++; j++; }
      else if (dp[i + 1][j] >= dp[i][j + 1]) { result.push({ type: 'del', text: am[i++] }); }
      else { result.push({ type: 'add', text: bm[j++] }); }
    }
    while (i < n) result.push({ type: 'del', text: am[i++] });
    while (j < m) result.push({ type: 'add', text: bm[j++] });
  } else {
    for (const t of am) result.push({ type: 'del', text: t });
    for (const t of bm) result.push({ type: 'add', text: t });
  }
  for (let i = 0; i < suffix; i++) result.push({ type: 'same', text: a[a.length - suffix + i] });
  return result;
}

export function formatDateTime(iso?: string | null): string {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return String(iso);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
}

export function localDateKey(d = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

export function safeFilename(name: string, fallback = '未命名作品'): string {
  const s = String(name ?? '').replace(/[\/\\:*?"<>|\u0000-\u001f]/g, '_').trim().slice(0, 80);
  return s || fallback;
}

export function stampNow(d = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}`;
}

export function wordCountLabel(n: number): string {
  return n.toLocaleString('zh-CN');
}

export function settingsFromRows(rows: { key: string; valueJson: string }[]): AppSettings {
  const out: AppSettings = { ...DEFAULT_SETTINGS, 'export.options': { ...DEFAULT_SETTINGS['export.options'] } };
  for (const row of rows) {
    if (!(row.key in DEFAULT_SETTINGS)) continue;
    try {
      const value = JSON.parse(row.valueJson);
      (out as unknown as Record<string, unknown>)[row.key] = value;
    } catch { /* 忽略损坏值，保留默认 */ }
  }
  return out;
}

export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}
