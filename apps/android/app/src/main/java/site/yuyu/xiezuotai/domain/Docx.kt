package site.yuyu.xiezuotai.domain

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun xmlEsc(s: String): String = s
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&apos;")

private fun docxParagraphs(blocks: List<String>): String {
    val out = StringBuilder()
    for (block in blocks) {
        val lines = normalizeNewlines(block).split('\n')
        for (line in lines) {
            if (line.isEmpty()) {
                out.append("<w:p/>")
            } else {
                out.append("<w:p><w:r><w:t xml:space=\"preserve\">")
                    .append(xmlEsc(line))
                    .append("</w:t></w:r></w:p>")
            }
        }
    }
    return out.toString()
}

/**
 * P1-08：Android 本地离线 DOCX 生成（纯 Kotlin + java.util.zip，无需联网）。
 * 与 TXT 导出使用相同的内容块顺序（书头 / 大纲 / 卷 / 正文），仅输出基础 OOXML 段落。
 */
fun buildDocxBytes(
    book: TxtBook,
    volumesInput: List<TxtVolume>,
    chaptersInput: List<TxtChapter>,
    options: ExportOptions = ExportOptions(),
): ByteArray {
    val volumes = volumesInput.filter { it.bookId == book.id && it.deletedAt == null }
    val chapters = chaptersInput.filter { it.bookId == book.id && it.deletedAt == null }
    val blocks = ArrayList<String>()

    if (options.includeBookHeader) {
        val lines = ArrayList<String>()
        val title = normalizeNewlines(book.title).trim()
        if (title.isNotEmpty()) lines.add(title)
        val author = normalizeNewlines(book.author).trim()
        if (author.isNotEmpty()) lines.add("作者：$author")
        val intro = trimBlankEdges(book.intro)
        if (intro.isNotEmpty()) {
            lines.add("简介：")
            lines.addAll(intro.split('\n'))
        }
        if (lines.isNotEmpty()) blocks.add(lines.joinToString("\n"))
    }
    if (options.includeOutline) {
        val outlines = chapters.filter { it.kind == "outline" }
            .sortedWith(compareBy<TxtChapter> { it.sortOrder }.thenBy { it.createdAt })
        val outBlocks = outlines.mapNotNull { chapterBlockForDocx(it, options) }
        if (outBlocks.isNotEmpty()) {
            blocks.add("【大纲】")
            blocks.addAll(outBlocks)
        }
    }
    val vols = volumes.sortedWith(compareBy<TxtVolume> { it.sortOrder }.thenBy { it.createdAt })
    val bodyBlocks = ArrayList<String>()
    for (vol in vols) {
        if (options.includeVolumeTitles) {
            val vt = trimBlankEdges(vol.title)
            if (vt.isNotEmpty()) bodyBlocks.add(vt)
        }
        val chs = chapters.filter { it.kind == "body" && it.volumeId == vol.id }
            .sortedWith(compareBy<TxtChapter> { it.sortOrder }.thenBy { it.createdAt })
        for (ch in chs) chapterBlockForDocx(ch, options)?.let { bodyBlocks.add(it) }
    }
    if (bodyBlocks.any { trimBlankEdges(it).isNotEmpty() }) {
        val showBodyHeading = options.includeBookHeader || options.includeOutline ||
            options.includeVolumeTitles || options.includeChapterTitles
        if (showBodyHeading) blocks.add("【正文】")
        blocks.addAll(bodyBlocks)
    }

    val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" +
        docxParagraphs(blocks) +
        "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/></w:sectPr>" +
        "</w:body></w:document>"

    val contentTypes = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
        "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
        "</Types>"
    val rootRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
        "</Relationships>"
    val docRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
        "</Relationships>"
    val styles = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
        "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:eastAsia=\"Noto Sans CJK SC\" w:hAnsi=\"Calibri\"/>" +
        "<w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/></w:rPr></w:rPrDefault>" +
        "<w:pPrDefault><w:pPr><w:spacing w:line=\"360\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>" +
        "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>" +
        "</w:styles>"

    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        fun put(name: String, text: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(text.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put("[Content_Types].xml", contentTypes)
        put("_rels/.rels", rootRels)
        put("word/document.xml", document)
        put("word/_rels/document.xml.rels", docRels)
        put("word/styles.xml", styles)
    }
    return out.toByteArray()
}

private fun chapterBlockForDocx(chapter: TxtChapter, options: ExportOptions): String? {
    val content = trimBlankEdges(chapter.content)
    if (content.isEmpty()) return null
    val title = trimBlankEdges(chapter.title)
    return if (options.includeChapterTitles && title.isNotEmpty()) "$title\n\n$content" else content
}
