import fs from 'node:fs';
import path from 'node:path';
import { richToHtml } from '../rich.js';
import { ASSET_ID_RE } from '../assets.js';
import { trimBlankEdges, normalizeNewlines } from '../util.js';

/**
 * P2-01 图文 HTML 导出：单文件、图片内嵌为 data URI，不依赖服务端在线。
 * 有图文文档的章节按图文块渲染；没有的章节沿用纯文本（逐段 <p>），旧数据零迁移。
 */

function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]));
}

const EXT_MIME = { png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', webp: 'image/webp', gif: 'image/gif' };

function imageDataUri(assetId, assetsDir) {
  if (!assetsDir || !ASSET_ID_RE.test(String(assetId || ''))) return '';
  const dest = path.join(assetsDir, assetId);
  if (!fs.existsSync(dest)) return '';
  const ext = String(assetId).split('.').pop();
  const buf = fs.readFileSync(dest);
  return `data:${EXT_MIME[ext] || 'application/octet-stream'};base64,${buf.toString('base64')}`;
}

function plainTextHtml(content) {
  const text = normalizeNewlines(content ?? '');
  const lines = text.split('\n');
  const out = [];
  let buf = [];
  const flush = () => {
    if (buf.length) { out.push(`<p>${esc(buf.join('\n')).replace(/\n/g, '<br>')}</p>`); buf = []; }
  };
  for (const line of lines) {
    if (line.trim() === '') flush();
    else buf.push(line);
  }
  flush();
  return out.join('\n');
}

export function buildRichHtml(data, { richDocs = {}, assetsDir = '', options = {} } = {}) {
  const includeOutline = options.includeOutline !== false;
  const includeBookHeader = options.includeBookHeader !== false;
  const includeVolumeTitles = options.includeVolumeTitles !== false;
  const includeChapterTitles = options.includeChapterTitles !== false;
  const { book, volumes = [], chapters = [] } = data;
  const parts = [];
  const title = normalizeNewlines(book.title ?? '').trim() || '未命名作品';

  parts.push('<!DOCTYPE html>');
  parts.push('<html lang="zh-CN"><head><meta charset="utf-8">');
  parts.push('<meta name="viewport" content="width=device-width, initial-scale=1">');
  parts.push(`<title>${esc(title)}</title>`);
  parts.push(`<style>
:root { color-scheme: light; }
body { max-width: 760px; margin: 0 auto; padding: 32px 20px 80px; font-family: "Noto Serif SC", "Songti SC", "SimSun", serif; line-height: 1.9; color: #24221d; background: #fbf8f1; }
h1 { font-size: 1.8em; text-align: center; }
.book-meta { text-align: center; color: #666; margin-bottom: 2em; }
h2.volume { margin-top: 2.2em; padding-bottom: .3em; border-bottom: 1px solid #ddd; }
h2.chapter, h3.chapter { margin-top: 2em; }
p { text-indent: 2em; margin: .6em 0; }
blockquote { margin: 1em 0; padding: .5em 1em; border-left: 3px solid #2f6656; background: #f1ede2; text-indent: 0; }
figure { margin: 1.2em 0; text-align: center; }
figure img { max-width: 100%; height: auto; border-radius: 6px; }
figcaption { font-size: .85em; color: #777; margin-top: .4em; }
</style></head><body>`);
  if (includeBookHeader) {
    parts.push(`<h1>${esc(title)}</h1>`);
    const meta = [];
    if (book.author) meta.push(`作者：${esc(normalizeNewlines(book.author).trim())}`);
    parts.push(`<div class="book-meta">${meta.join('<br>')}</div>`);
    const intro = trimBlankEdges(book.intro ?? '');
    if (intro) parts.push(`<section class="intro">${plainTextHtml(intro)}</section>`);
  }

  const renderChapter = (ch) => {
    const rich = richDocs[ch.id];
    const bodyHtml = rich
      ? richToHtml(rich, { assetSrc: (id) => imageDataUri(id, assetsDir) || `assets/${esc(id)}` })
      : plainTextHtml(ch.content);
    if (!bodyHtml.trim()) return;
    if (includeChapterTitles && ch.title) {
      parts.push(`<h2 class="chapter">${esc(trimBlankEdges(ch.title))}</h2>`);
    }
    parts.push(`<section class="chapter-body">${bodyHtml}</section>`);
  };

  if (includeOutline) {
    const outlines = chapters.filter((c) => c.kind === 'outline');
    if (outlines.some((c) => trimBlankEdges(c.content ?? '') || richDocs[c.id])) {
      parts.push('<h2 class="volume">【大纲】</h2>');
      for (const ch of outlines) renderChapter(ch);
    }
  }
  for (const vol of volumes) {
    if (includeVolumeTitles && vol.title) parts.push(`<h2 class="volume">${esc(trimBlankEdges(vol.title))}</h2>`);
    for (const ch of chapters.filter((c) => c.kind === 'body' && c.volumeId === vol.id)) renderChapter(ch);
  }
  for (const ch of chapters.filter((c) => c.kind === 'body' && !volumes.some((v) => v.id === c.volumeId))) renderChapter(ch);

  parts.push('</body></html>');
  return parts.join('\n');
}
