import { normalizeNewlines, trimBlankEdges } from '../util.js';
import { normalizeExportOptions } from './txt.js';

/** P1-06：Markdown 导出（默认模板 / 七猫模板共用同一数据结构）。 */
export function buildMarkdown(data, rawOptions = {}) {
  const options = normalizeExportOptions(rawOptions);
  const { book, volumes = [], chapters = [] } = data;
  const lines = [];
  const title = normalizeNewlines(book.title ?? '').trim();
  if (options.includeBookHeader) {
    if (title) lines.push(`# ${title}`, '');
    const author = normalizeNewlines(book.author ?? '').trim();
    if (author) lines.push(`作者：${author}`, '');
    const intro = trimBlankEdges(book.intro ?? '');
    if (intro) lines.push('## 简介', '', intro, '');
  }
  if (options.includeOutline) {
    const outlines = chapters
      .filter((c) => c.kind === 'outline' && !c.deletedAt)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    const withContent = outlines.filter((c) => trimBlankEdges(c.content ?? '') !== '');
    if (withContent.length) {
      lines.push('## 大纲', '');
      for (const c of withContent) {
        const t = trimBlankEdges(c.title ?? '');
        if (options.includeChapterTitles && t) lines.push(`### ${t}`, '');
        lines.push(trimBlankEdges(c.content ?? ''), '');
      }
    }
  }
  const vols = volumes
    .filter((v) => !v.deletedAt)
    .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
  let chapterNo = 0;
  for (const vol of vols) {
    const chs = chapters
      .filter((c) => c.kind === 'body' && !c.deletedAt && c.volumeId === vol.id)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    const has = chs.some((c) => trimBlankEdges(c.content ?? '') !== '');
    if (!has) continue;
    if (options.includeVolumeTitles) {
      const vt = trimBlankEdges(vol.title ?? '');
      if (vt) lines.push(`## ${vt}`, '');
    }
    for (const ch of chs) {
      const content = trimBlankEdges(ch.content ?? '');
      if (!content) continue;
      chapterNo++;
      const rawTitle = trimBlankEdges(ch.title ?? '');
      if (options.includeChapterTitles && rawTitle) {
        let heading = rawTitle;
        if (options.template === 'qimao' && !/^第[0-9０-９零一二三四五六七八九十百千万两〇]+(?:章|回|节)/.test(heading)) {
          heading = `第${chapterNo}章 ${heading}`;
        }
        lines.push(`### ${heading}`, '');
      }
      lines.push(content, '');
    }
  }
  while (lines.length && lines[lines.length - 1] === '') lines.pop();
  return `${lines.join('\n')}\n`;
}
