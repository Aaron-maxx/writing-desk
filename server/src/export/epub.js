import AdmZip from 'adm-zip';
import crypto from 'node:crypto';
import { normalizeNewlines, trimBlankEdges } from '../util.js';
import { normalizeExportOptions } from './txt.js';

function esc(s) {
  return String(s ?? '')
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&apos;');
}

function xhtml(title, bodyHtml) {
  return `<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="zh-CN" lang="zh-CN">
<head><meta charset="utf-8"/><title>${esc(title)}</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
<body>${bodyHtml}</body>
</html>
`;
}

function paragraphs(content) {
  const lines = normalizeNewlines(content).split('\n');
  const out = [];
  for (const raw of lines) {
    const line = raw.replace(/^[\t \u3000]+/, '').replace(/[\t \u3000]+$/, '');
    if (!line.trim()) continue;
    out.push(`<p>${esc(line)}</p>`);
  }
  return out.join('\n');
}

/** P1-06：EPUB 3 导出（mimetype 不压缩、nav.xhtml、content.opf、逐章 XHTML）。 */
export function buildEpub(data, rawOptions = {}) {
  const options = normalizeExportOptions(rawOptions);
  const { book, volumes = [], chapters = [] } = data;
  const pages = [];
  let no = 0;
  if (options.includeBookHeader) {
    const title = normalizeNewlines(book.title ?? '').trim();
    if (title) {
      const author = normalizeNewlines(book.author ?? '').trim();
      const intro = trimBlankEdges(book.intro ?? '');
      const body = [
        `<h1>${esc(title)}</h1>`,
        author ? `<p class="author">作者：${esc(author)}</p>` : '',
        intro ? `<h2>简介</h2>\n${paragraphs(intro)}` : '',
      ].filter(Boolean).join('\n');
      no++;
      pages.push({ id: `title-${no}`, href: `text/page-${String(no).padStart(3, '0')}.xhtml`, title, body, toc: false });
    }
  }
  if (options.includeOutline) {
    const outlines = chapters
      .filter((c) => c.kind === 'outline' && !c.deletedAt)
      .sort((a, b) => (a.sortOrder - b.sortOrder) || String(a.createdAt).localeCompare(String(b.createdAt)));
    for (const c of outlines) {
      const content = trimBlankEdges(c.content ?? '');
      if (!content) continue;
      no++;
      const t = trimBlankEdges(c.title ?? '') || '大纲';
      const body = `${options.includeChapterTitles ? `<h1>${esc(t)}</h1>` : ''}\n${paragraphs(content)}`;
      pages.push({ id: `outline-${no}`, href: `text/page-${String(no).padStart(3, '0')}.xhtml`, title: t, body, toc: true });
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
    let firstInVol = true;
    for (const ch of chs) {
      const content = trimBlankEdges(ch.content ?? '');
      if (!content) continue;
      chapterNo++;
      let t = trimBlankEdges(ch.title ?? '');
      if (options.template === 'qimao' && t && !/^第[0-9０-９零一二三四五六七八九十百千万两〇]+(?:章|回|节)/.test(t)) {
        t = `第${chapterNo}章 ${t}`;
      }
      const volHead = firstInVol && options.includeVolumeTitles && trimBlankEdges(vol.title ?? '')
        ? `<p class="volume">${esc(trimBlankEdges(vol.title ?? ''))}</p>\n` : '';
      const body = `${volHead}${options.includeChapterTitles && t ? `<h1>${esc(t)}</h1>\n` : ''}${paragraphs(content)}`;
      no++;
      pages.push({
        id: `chap-${no}`, href: `text/page-${String(no).padStart(3, '0')}.xhtml`,
        title: t || `第${chapterNo}章`, body, toc: true,
      });
      firstInVol = false;
    }
  }
  if (!pages.length) {
    const title = normalizeNewlines(book.title ?? '').trim() || '未命名作品';
    pages.push({ id: 'empty', href: 'text/page-001.xhtml', title, body: `<h1>${esc(title)}</h1><p>（无正文）</p>`, toc: false });
  }
  const bookId = `urn:uuid:${crypto.randomUUID()}`;
  const modified = new Date().toISOString().replace(/\.\d{3}Z$/, 'Z');
  const navItems = pages.filter((p) => p.toc).map((p) => `<li><a href="${esc(p.href)}">${esc(p.title)}</a></li>`).join('\n');
  const nav = xhtml('目录', `<nav epub:type="toc" id="toc"><h1>目录</h1><ol>\n${navItems || '<li><a href="text/page-001.xhtml">正文</a></li>'}\n</ol></nav>`);
  const manifestItems = pages.map((p) => `<item id="${esc(p.id)}" href="${esc(p.href)}" media-type="application/xhtml+xml"/>`).join('\n');
  const spineItems = pages.map((p) => `<itemref idref="${esc(p.id)}"/>`).join('\n');
  const opf = `<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="book-id" xml:lang="zh-CN">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="book-id">${bookId}</dc:identifier>
<dc:title>${esc(book.title ?? '')}</dc:title>
<dc:creator>${esc(book.author ?? '')}</dc:creator>
<dc:language>zh-CN</dc:language>
<meta property="dcterms:modified">${modified}</meta>
</metadata>
<manifest>
<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
<item id="css" href="style.css" media-type="text/css"/>
${manifestItems}
</manifest>
<spine>
${spineItems}
</spine>
</package>
`;
  const container = `<?xml version="1.0" encoding="utf-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>
`;
  const css = `body{font-family:serif;line-height:1.8;margin:1em;} h1{font-size:1.5em;} p{text-indent:2em;margin:0.35em 0;} .author{text-indent:0;text-align:center;} .volume{text-indent:0;font-weight:bold;}`;
  const zip = new AdmZip({ noSort: true });
  const mime = zip.addFile('mimetype', Buffer.from('application/epub+zip', 'utf8'));
  mime.header.method = 0; // stored, per EPUB spec
  zip.addFile('META-INF/container.xml', Buffer.from(container, 'utf8'));
  zip.addFile('OEBPS/content.opf', Buffer.from(opf, 'utf8'));
  zip.addFile('OEBPS/nav.xhtml', Buffer.from(nav, 'utf8'));
  zip.addFile('OEBPS/style.css', Buffer.from(css, 'utf8'));
  for (const p of pages) zip.addFile(`OEBPS/${p.href}`, Buffer.from(xhtml(p.title, p.body), 'utf8'));
  return zip.toBuffer();
}
