import { normalizeNewlines, trimBlankEdges } from '../util.js';

export function normalizeExportOptions(options = {}) {
  const o = options || {};
  return {
    includeOutline: o.includeOutline !== false,
    includeBookHeader: o.includeBookHeader !== false,
    includeVolumeTitles: o.includeVolumeTitles !== false,
    includeChapterTitles: o.includeChapterTitles !== false,
    template: o.template === 'qimao' ? 'qimao' : 'default',
  };
}

function chapterBlock(chapter, options) {
  const content = trimBlankEdges(chapter.content ?? '');
  if (!content) return null;
  const title = trimBlankEdges(chapter.title ?? '');
  if (options.includeChapterTitles && title) return `${title}\n\n${content}`;
  return content;
}

/** txt-v1：与 00-验收清单-P0.md 的黄金夹具逐字节一致，确定性。 */
export function buildTxt(data, rawOptions = {}) {
  const options = normalizeExportOptions(rawOptions);
  if (options.template === 'qimao') return buildQimaoTxt(data, options);
  const { book, volumes = [], chapters = [] } = data;
  const blocks = [];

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
      .filter((c) => c.kind === 'outline' && !c.deletedAt)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    const outBlocks = outlines.map((c) => chapterBlock(c, options)).filter(Boolean);
    if (outBlocks.length) {
      blocks.push('【大纲】', ...outBlocks);
    }
  }

  const vols = volumes
    .filter((v) => !v.deletedAt)
    .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
  const bodyBlocks = [];
  for (const vol of vols) {
    if (options.includeVolumeTitles) {
      const vtitle = trimBlankEdges(vol.title ?? '');
      if (vtitle) bodyBlocks.push(vtitle);
    }
    const chs = chapters
      .filter((c) => c.kind === 'body' && !c.deletedAt && c.volumeId === vol.id)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    for (const ch of chs) {
      const b = chapterBlock(ch, options);
      if (b) bodyBlocks.push(b);
    }
  }
  // 只有存在可导出的正文内容时才输出【正文】段；没有正文不输出卷标题等。
  const hasBodyContent = bodyBlocks.some((b) => trimBlankEdges(b) !== '');
  if (hasBodyContent) {
    // 所有结构选项都关闭时为“纯正文”导出：不输出【正文】标题，便于字数与正文一致。
    const showBodyHeading = options.includeBookHeader || options.includeOutline || options.includeVolumeTitles || options.includeChapterTitles;
    if (showBodyHeading) blocks.push('【正文】');
    blocks.push(...bodyBlocks);
  }

  const finalBlocks = blocks.map((b) => trimBlankEdges(b)).filter((b) => b !== '');
  return finalBlocks.join('\n\n') + '\n';
}

/** 七猫专用模板：书名/作者/简介带标签、章节统一编号、保留大纲与正文分区。 */
function buildQimaoTxt(data, options) {
  const { book, volumes = [], chapters = [] } = data;
  const blocks = [];
  if (options.includeBookHeader) {
    const lines = [];
    const title = normalizeNewlines(book.title ?? '').trim();
    if (title) lines.push(`书名：${title}`);
    const author = normalizeNewlines(book.author ?? '').trim();
    if (author) lines.push(`作者：${author}`);
    const intro = trimBlankEdges(book.intro ?? '');
    if (intro) lines.push('简介：', intro);
    if (lines.length) blocks.push(lines.join('\n'));
  }
  if (options.includeOutline) {
    const outlines = chapters
      .filter((c) => c.kind === 'outline' && !c.deletedAt)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    const outBlocks = outlines.map((c) => chapterBlock(c, options)).filter(Boolean);
    if (outBlocks.length) blocks.push('【大纲】', ...outBlocks);
  }
  const vols = volumes
    .filter((v) => !v.deletedAt)
    .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
  const bodyBlocks = [];
  let chapterNo = 0;
  for (const vol of vols) {
    if (options.includeVolumeTitles) {
      const vt = trimBlankEdges(vol.title ?? '');
      if (vt) bodyBlocks.push(vt);
    }
    const chs = chapters
      .filter((c) => c.kind === 'body' && !c.deletedAt && c.volumeId === vol.id)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    for (const ch of chs) {
      const content = trimBlankEdges(ch.content ?? '');
      if (!content) continue;
      chapterNo++;
      const rawTitle = trimBlankEdges(ch.title ?? '');
      let title = rawTitle;
      if (options.includeChapterTitles && title) {
        if (!new RegExp(`^第[0-9０-９零一二三四五六七八九十百千万两〇]+(?:章|回|节)`).test(title)) {
          title = `第${chapterNo}章 ${title}`;
        }
        bodyBlocks.push(`${title}\n\n${content}`);
      } else {
        bodyBlocks.push(content);
      }
    }
  }
  const hasBodyContent = bodyBlocks.some((b) => trimBlankEdges(b) !== '');
  if (hasBodyContent) {
    const showBodyHeading = options.includeBookHeader || options.includeOutline || options.includeVolumeTitles || options.includeChapterTitles;
    if (showBodyHeading) blocks.push('【正文】');
    blocks.push(...bodyBlocks);
  }
  const finalBlocks = blocks.map((b) => trimBlankEdges(b)).filter((b) => b !== '');
  return finalBlocks.join('\n\n') + '\n';
}
