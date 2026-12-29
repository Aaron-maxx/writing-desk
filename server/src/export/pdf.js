import PDFDocument from 'pdfkit';
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { normalizeNewlines, trimBlankEdges } from '../util.js';
import { normalizeExportOptions } from './txt.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const DEFAULT_FONT = path.resolve(__dirname, '../../assets/fonts/NotoSerifCJKsc-Regular.otf');

function wrapCjk(doc, text, fontSize, maxWidth, cache) {
  const lines = [];
  doc.font('Noto').fontSize(fontSize);
  let line = '';
  let width = 0;
  for (const ch of text) {
    const key = `${fontSize}:${ch}`;
    let w = cache.get(key);
    if (w === undefined) { w = doc.widthOfString(ch); cache.set(key, w); }
    if (width + w > maxWidth && line !== '') {
      lines.push(line);
      line = ch;
      width = w;
    } else {
      line += ch;
      width += w;
    }
  }
  if (line !== '') lines.push(line);
  return lines;
}

export function buildPdf(data, rawOptions = {}, { fontPath = process.env.WRITE_FONT_PATH || DEFAULT_FONT } = {}) {
  if (!fs.existsSync(fontPath)) return Promise.reject(new Error(`PDF 字体不存在：${fontPath}`));
  const options = normalizeExportOptions(rawOptions);
  const { book, volumes = [], chapters = [] } = data;
  return new Promise((resolve, reject) => {
    try {
      const doc = new PDFDocument({
        size: 'A4', margins: { top: 57, bottom: 57, left: 57, right: 57 },
        bufferPages: true, info: { Title: book.title ?? '', Author: book.author ?? '', Creator: '写作台' },
      });
      const chunks = [];
      doc.on('data', (c) => chunks.push(c));
      doc.on('end', () => resolve(Buffer.concat(chunks)));
      doc.on('error', reject);
      doc.registerFont('Noto', fontPath);

      const marginLeft = 57;
      const contentWidth = doc.page.width - 114;
      const maxY = doc.page.height - 57 - 28;
      let y = 57;
      const widthCache = new Map();

      function newPageIfNeeded(height) {
        if (y + height > maxY) {
          doc.addPage();
          y = 57;
        }
      }
      function writeLine(text, { size = 11, color = '#1c1c19', x = marginLeft, width = contentWidth, align = 'left', lineHeight = 1.65 } = {}) {
        const h = size * lineHeight;
        newPageIfNeeded(h);
        doc.font('Noto').fontSize(size).fillColor(color);
        doc.text(text, x, y, { width, align, lineBreak: false });
        y += h;
      }
      function writeSpacer(h) {
        y += h;
        if (y > maxY) { doc.addPage(); y = 57; }
      }
      function writeParagraphs(content, { size = 11, indent = true, color = '#1c1c19', lineHeight = 1.65, spacingAfter = 3 } = {}) {
        const lines = normalizeNewlines(content).split('\n');
        let firstLine = true;
        for (const raw of lines) {
          if (raw.trim() === '') {
            if (firstLine) continue;
            writeSpacer(size * 0.55);
            continue;
          }
          const text = raw.replace(/^[\t \u3000]+/, '').replace(/[\t \u3000]+$/, '');
          const firstIndent = indent && firstLine ? size * 2 : 0;
          const wrapped = wrapCjk(doc, text, size, contentWidth - firstIndent, widthCache);
          let firstWrapped = true;
          for (const line of wrapped) {
            const lh = size * lineHeight;
            newPageIfNeeded(lh);
            doc.font('Noto').fontSize(size).fillColor(color);
            doc.text(line, marginLeft + (firstWrapped ? firstIndent : 0), y, { width: contentWidth - firstIndent, lineBreak: false });
            y += lh;
            firstWrapped = false;
          }
          y += spacingAfter;
          firstLine = false;
        }
        y += size * 0.4;
      }
      function writeHeading(text, { size = 15, color = '#1f3d33', after = 8, align = 'left' } = {}) {
        const wrapped = wrapCjk(doc, text, size, contentWidth, widthCache);
        for (const line of wrapped) writeLine(line, { size, color, align });
        writeSpacer(after);
      }

      if (options.includeBookHeader) {
        const title = normalizeNewlines(book.title ?? '').trim();
        if (title) {
          doc.font('Noto');
          writeHeading(title, { size: 22, after: 12, align: 'center' });
          const author = normalizeNewlines(book.author ?? '').trim();
          if (author) writeLine(`作者：${author}`, { size: 12, align: 'center', color: '#4a4a44' });
          writeSpacer(12);
          const intro = trimBlankEdges(book.intro ?? '');
          if (intro) {
            writeLine('简介：', { size: 12, color: '#1f3d33' });
            writeParagraphs(intro, { indent: false });
          }
          writeSpacer(14);
        }
      }

      if (options.includeOutline) {
        const outlines = chapters
          .filter((c) => c.kind === 'outline' && !c.deletedAt)
          .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)))
          .filter((c) => trimBlankEdges(c.content ?? '') !== '');
        if (outlines.length) {
          writeHeading('【大纲】', { size: 15, after: 10 });
          for (const c of outlines) {
            const t = trimBlankEdges(c.title ?? '');
            if (options.includeChapterTitles && t) writeHeading(t, { size: 13, color: '#22221e', after: 6 });
            writeParagraphs(c.content, { indent: true });
            writeSpacer(8);
          }
        }
      }

      const vols = volumes
        .filter((v) => !v.deletedAt)
        .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
      const bodyGroups = [];
      for (const vol of vols) {
        const chs = chapters
          .filter((c) => c.kind === 'body' && !c.deletedAt && c.volumeId === vol.id)
          .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)))
          .filter((c) => trimBlankEdges(c.content ?? '') !== '');
        bodyGroups.push({ vol, chs });
      }
      const hasBody = bodyGroups.some((g) => g.chs.length > 0);
      if (hasBody) {
        const showBodyHeading = options.includeBookHeader || options.includeOutline || options.includeVolumeTitles || options.includeChapterTitles;
        if (showBodyHeading) writeHeading('【正文】', { size: 15, after: 10 });
        let chapterIndex = 0;
        for (const { vol, chs } of bodyGroups) {
          if (options.includeVolumeTitles) {
            const vt = trimBlankEdges(vol.title ?? '');
            if (vt) writeHeading(vt, { size: 14, after: 8 });
          }
          for (const ch of chs) {
            if (chapterIndex > 0) {
              doc.addPage();
              y = 57;
            }
            chapterIndex++;
            const title = trimBlankEdges(ch.title ?? '');
            if (options.includeChapterTitles && title) writeHeading(title, { size: 14, after: 10 });
            writeParagraphs(ch.content, { indent: true });
          }
        }
      }

      // 页脚页码
      const range = doc.bufferedPageRange();
      const total = range.count;
      for (let i = 0; i < total; i++) {
        doc.switchToPage(range.start + i);
        // 页码贴近页底，临时取消底部页边距，避免 PDFKit 把页脚文本挤到新页
        doc.page.margins.bottom = 0;
        doc.font('Noto').fontSize(9).fillColor('#6b6b62');
        doc.text(`第 ${i + 1} / ${total} 页`, marginLeft, doc.page.height - 42, { width: contentWidth, align: 'center', lineBreak: false });
      }
      doc.end();
    } catch (err) {
      reject(err);
    }
  });
}
