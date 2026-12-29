import {
  Document, Packer, Paragraph, TextRun, HeadingLevel, AlignmentType, PageBreak,
} from 'docx';
import { normalizeNewlines, trimBlankEdges } from '../util.js';
import { normalizeExportOptions } from './txt.js';

const BODY_FONT = { ascii: 'Times New Roman', hAnsi: 'Times New Roman', eastAsia: 'SimSun', cs: 'SimSun' };
const TITLE_FONT = { ascii: 'Arial', hAnsi: 'Arial', eastAsia: 'Microsoft YaHei', cs: 'Microsoft YaHei' };

function textRun(text, { size = 24, bold = false, heading = false } = {}) {
  return new TextRun({
    text,
    bold,
    size,
    font: heading ? TITLE_FONT : BODY_FONT,
    color: heading ? '1F3D33' : '1F1F1B',
  });
}

function p(text, opts = {}) {
  const {
    heading = null, size = 24, bold = false, headingFont = false,
    firstLineIndent = false, pageBreakBefore = false, spacingAfter = 120,
    alignment = AlignmentType.LEFT,
  } = opts;
  const children = text === '' ? [] : [textRun(text, { size, bold, heading: headingFont })];
  const paragraph = {
    alignment,
    spacing: { line: 360, after: spacingAfter },
    pageBreakBefore,
    children,
  };
  if (heading) paragraph.heading = heading;
  if (firstLineIndent) paragraph.indent = { firstLine: 480 };
  return new Paragraph(paragraph);
}

function contentParagraphs(content, { firstParagraphPageBreak = false, firstLineIndent = true } = {}) {
  const lines = normalizeNewlines(content).split('\n');
  const out = [];
  let first = true;
  for (const raw of lines) {
    const line = raw.replace(/^[\t \u3000]+/, '').replace(/[\t \u3000]+$/, '');
    if (!line.trim()) continue;
    out.push(p(line, {
      size: 24,
      firstLineIndent,
      pageBreakBefore: first && firstParagraphPageBreak,
    }));
    first = false;
  }
  return out;
}

export async function buildDocx(data, rawOptions = {}) {
  const options = normalizeExportOptions(rawOptions);
  const { book, volumes = [], chapters = [] } = data;
  const children = [];

  if (options.includeBookHeader) {
    const title = normalizeNewlines(book.title ?? '').trim();
    if (title) children.push(p(title, { heading: HeadingLevel.TITLE, size: 44, bold: true, headingFont: true, spacingAfter: 200, alignment: AlignmentType.CENTER }));
    const author = normalizeNewlines(book.author ?? '').trim();
    if (author) children.push(p(`作者：${author}`, { size: 24, alignment: AlignmentType.CENTER, spacingAfter: 160 }));
    const intro = trimBlankEdges(book.intro ?? '');
    if (intro) {
      children.push(p('简介：', { size: 24, bold: true, spacingAfter: 60 }));
      children.push(...contentParagraphs(intro, { firstLineIndent: false }));
    }
  }

  if (options.includeOutline) {
    const outlines = chapters
      .filter((c) => c.kind === 'outline' && !c.deletedAt)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    const blocks = outlines.map((c) => ({ c, content: trimBlankEdges(c.content ?? '') })).filter((x) => x.content);
    if (blocks.length) {
      children.push(p('【大纲】', { heading: HeadingLevel.HEADING_1, size: 30, bold: true, headingFont: true, spacingAfter: 180 }));
      for (const { c, content } of blocks) {
        const t = trimBlankEdges(c.title ?? '');
        if (options.includeChapterTitles && t) children.push(p(t, { heading: HeadingLevel.HEADING_2, size: 26, bold: true, headingFont: true, spacingAfter: 100 }));
        children.push(...contentParagraphs(content));
      }
    }
  }

  const vols = volumes
    .filter((v) => !v.deletedAt)
    .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
  const bodyChapters = [];
  for (const vol of vols) {
    const chs = chapters
      .filter((c) => c.kind === 'body' && !c.deletedAt && c.volumeId === vol.id)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)))
      .filter((c) => trimBlankEdges(c.content ?? '') !== '');
    bodyChapters.push({ vol, chs });
  }
  const hasBody = bodyChapters.some(({ chs }) => chs.length > 0);
  if (hasBody) {
    const showBodyHeading = options.includeBookHeader || options.includeOutline || options.includeVolumeTitles || options.includeChapterTitles;
    if (showBodyHeading) children.push(p('【正文】', { heading: HeadingLevel.HEADING_1, size: 30, bold: true, headingFont: true, spacingAfter: 180 }));
    let chapterIndex = 0;
    for (const { vol, chs } of bodyChapters) {
      if (options.includeVolumeTitles) {
        const vt = trimBlankEdges(vol.title ?? '');
        if (vt) children.push(p(vt, { heading: HeadingLevel.HEADING_1, size: 28, bold: true, headingFont: true, spacingAfter: 140 }));
      }
      for (const ch of chs) {
        const pageBreakBefore = chapterIndex > 0;
        chapterIndex++;
        const title = trimBlankEdges(ch.title ?? '');
        if (options.includeChapterTitles && title) {
          children.push(p(title, {
            heading: HeadingLevel.HEADING_2, size: 26, bold: true, headingFont: true,
            spacingAfter: 120, pageBreakBefore,
          }));
          children.push(...contentParagraphs(ch.content));
        } else {
          children.push(...contentParagraphs(ch.content, { firstParagraphPageBreak: pageBreakBefore }));
        }
      }
    }
  }

  if (!children.length) {
    children.push(p(''));
  }

  const doc = new Document({
    creator: '写作台',
    title: book.title ?? '',
    description: '写作台导出',
    sections: [{
      properties: {
        page: {
          size: { width: 11906, height: 16838 }, // A4 twips
          margin: { top: 1440, right: 1440, bottom: 1440, left: 1440 },
        },
      },
      children,
    }],
  });
  return await Packer.toBuffer(doc);
}
