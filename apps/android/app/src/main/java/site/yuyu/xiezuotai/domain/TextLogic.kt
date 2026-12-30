package site.yuyu.xiezuotai.domain

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun normalizeNewlines(s: String?): String =
    (s ?: "").replace("\r\n", "\n").replace("\r", "\n").replace("\uFEFF", "")

/** Unicode White_Space 集合；与 Web 端 / 服务端口径一致。 */
fun isUnicodeWhiteSpace(cp: Int): Boolean =
    cp in 0x09..0x0D || cp == 0x20 || cp == 0x85 || cp == 0xA0 || cp == 0x1680 ||
        cp in 0x2000..0x200A || cp == 0x2028 || cp == 0x2029 || cp == 0x202F || cp == 0x205F || cp == 0x3000

fun countWords(text: String?): Int {
    if (text.isNullOrEmpty()) return 0
    var n = 0
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        if (!isUnicodeWhiteSpace(cp)) n++
    }
    return n
}

fun isBlankUnicode(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        if (!isUnicodeWhiteSpace(cp)) return false
        i += Character.charCount(cp)
    }
    return true
}

/** 去掉首尾纯空白行，保留中间所有字符（含行尾空白）。 */
fun trimBlankEdges(input: String?): String {
    val lines = normalizeNewlines(input).split('\n').toMutableList()
    while (lines.isNotEmpty() && isBlankUnicode(lines.first())) lines.removeAt(0)
    while (lines.isNotEmpty() && isBlankUnicode(lines.last())) lines.removeAt(lines.lastIndex)
    return lines.joinToString("\n")
}

/** 一键排版（formatVersion=1）：确定性、幂等，与 Web 端 formatText 相同算法。 */
fun formatText(input: String?): String {
    val lines = normalizeNewlines(input).split('\n').map { it.trim(' ', '\t', '\u3000') }
    val out = ArrayList<String>()
    for (line in lines) {
        if (line.isEmpty()) {
            if (out.isNotEmpty() && out.last() != "") out.add("")
        } else {
            out.add("\u3000\u3000$line")
        }
    }
    while (out.isNotEmpty() && out.first() == "") out.removeAt(0)
    while (out.isNotEmpty() && out.last() == "") out.removeAt(out.lastIndex)
    return if (out.isEmpty()) "" else out.joinToString("\n") + "\n"
}

data class ExportOptions(
    val includeOutline: Boolean = true,
    val includeBookHeader: Boolean = true,
    val includeVolumeTitles: Boolean = true,
    val includeChapterTitles: Boolean = true,
    // P1-06：default = txt-v1 默认模板；qimao = 七猫模板
    val template: String = "default",
)

data class TxtBook(val id: String, val title: String, val author: String, val intro: String)
data class TxtVolume(
    val id: String, val bookId: String, val title: String, val sortOrder: Int,
    val createdAt: String, val deletedAt: String? = null,
)
data class TxtChapter(
    val id: String, val bookId: String, val volumeId: String?, val title: String, val content: String,
    val kind: String, val sortOrder: Int, val createdAt: String, val deletedAt: String? = null,
)

private fun chapterBlock(chapter: TxtChapter, options: ExportOptions): String? {
    val content = trimBlankEdges(chapter.content)
    if (content.isEmpty()) return null
    val title = trimBlankEdges(chapter.title)
    return if (options.includeChapterTitles && title.isNotEmpty()) "$title\n\n$content" else content
}

/** txt-v1；与 Web 离线导出、服务端 buildTxt 相同算法，F4 黄金哈希一致。 */
fun buildTxtLocal(book: TxtBook, volumesInput: List<TxtVolume>, chaptersInput: List<TxtChapter>, options: ExportOptions = ExportOptions()): String {
    if (options.template == "qimao") return buildQimaoTxtLocal(book, volumesInput, chaptersInput, options)
    val volumes = volumesInput.filter { it.bookId == book.id && it.deletedAt == null }
    val chapters = chaptersInput.filter { it.bookId == book.id && it.deletedAt == null }
    val blocks = ArrayList<String>()
    if (options.includeBookHeader) {
        val title = normalizeNewlines(book.title).trim()
        if (title.isNotEmpty()) {
            val lines = ArrayList<String>()
            lines.add(title)
            val author = normalizeNewlines(book.author).trim()
            if (author.isNotEmpty()) lines.add("作者：$author")
            val intro = trimBlankEdges(book.intro)
            if (intro.isNotEmpty()) {
                lines.add("简介：")
                lines.add(intro)
            }
            blocks.add(lines.joinToString("\n"))
        }
    }
    if (options.includeOutline) {
        val outlines = chapters.filter { it.kind == "outline" }
            .sortedWith(compareBy<TxtChapter> { it.sortOrder }.thenBy { it.createdAt })
        val outBlocks = outlines.mapNotNull { chapterBlock(it, options) }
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
        for (ch in chs) chapterBlock(ch, options)?.let { bodyBlocks.add(it) }
    }
    val hasBodyContent = bodyBlocks.any { trimBlankEdges(it).isNotEmpty() }
    if (hasBodyContent) {
        val showBodyHeading = options.includeBookHeader || options.includeOutline || options.includeVolumeTitles || options.includeChapterTitles
        if (showBodyHeading) blocks.add("【正文】")
        blocks.addAll(bodyBlocks)
    }
    val finalBlocks = blocks.map { trimBlankEdges(it) }.filter { it.isNotEmpty() }
    return finalBlocks.joinToString("\n\n") + "\n"
}

private val QIMAO_CHAPTER_HEAD = Regex("^第[0-9０-９零一二三四五六七八九十百千万两〇]+(?:章|回|节)")

/** P1-06：七猫模板（书名/作者/简介带标签、章节统一编号、保留大纲与正文分区）。 */
fun buildQimaoTxtLocal(book: TxtBook, volumesInput: List<TxtVolume>, chaptersInput: List<TxtChapter>, options: ExportOptions = ExportOptions()): String {
    val volumes = volumesInput.filter { it.bookId == book.id && it.deletedAt == null }
        .sortedWith(compareBy<TxtVolume> { it.sortOrder }.thenBy { it.createdAt })
    val chapters = chaptersInput.filter { it.bookId == book.id && it.deletedAt == null }
    val blocks = ArrayList<String>()
    if (options.includeBookHeader) {
        val lines = ArrayList<String>()
        val title = normalizeNewlines(book.title).trim()
        if (title.isNotEmpty()) lines.add("书名：$title")
        val author = normalizeNewlines(book.author).trim()
        if (author.isNotEmpty()) lines.add("作者：$author")
        val intro = trimBlankEdges(book.intro)
        if (intro.isNotEmpty()) {
            lines.add("简介：")
            lines.add(intro)
        }
        if (lines.isNotEmpty()) blocks.add(lines.joinToString("\n"))
    }
    if (options.includeOutline) {
        val outlines = chapters.filter { it.kind == "outline" }
            .sortedWith(compareBy<TxtChapter> { it.sortOrder }.thenBy { it.createdAt })
        val outBlocks = outlines.mapNotNull { chapterBlock(it, options) }
        if (outBlocks.isNotEmpty()) {
            blocks.add("【大纲】")
            blocks.addAll(outBlocks)
        }
    }
    val bodyBlocks = ArrayList<String>()
    var chapterNo = 0
    for (vol in volumes) {
        if (options.includeVolumeTitles) {
            val vt = trimBlankEdges(vol.title)
            if (vt.isNotEmpty()) bodyBlocks.add(vt)
        }
        val chs = chapters.filter { it.kind == "body" && it.volumeId == vol.id }
            .sortedWith(compareBy<TxtChapter> { it.sortOrder }.thenBy { it.createdAt })
        for (ch in chs) {
            val content = trimBlankEdges(ch.content)
            if (content.isEmpty()) continue
            chapterNo++
            val rawTitle = trimBlankEdges(ch.title)
            if (options.includeChapterTitles && rawTitle.isNotEmpty()) {
                var title = rawTitle
                if (!QIMAO_CHAPTER_HEAD.containsMatchIn(title)) title = "第${chapterNo}章 $title"
                bodyBlocks.add("$title\n\n$content")
            } else {
                bodyBlocks.add(content)
            }
        }
    }
    val hasBodyContent = bodyBlocks.any { trimBlankEdges(it).isNotEmpty() }
    if (hasBodyContent) {
        val showBodyHeading = options.includeBookHeader || options.includeOutline || options.includeVolumeTitles || options.includeChapterTitles
        if (showBodyHeading) blocks.add("【正文】")
        blocks.addAll(bodyBlocks)
    }
    val finalBlocks = blocks.map { trimBlankEdges(it) }.filter { it.isNotEmpty() }
    return finalBlocks.joinToString("\n\n") + "\n"
}

fun sha256Hex(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

fun nowIso(): String {
    val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC)
    return fmt.format(Instant.now())
}

fun localDateKey(date: LocalDate = LocalDate.now()): String = date.toString()

fun formatDateTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    } catch (_: Exception) {
        iso
    }
}

fun formatLongDateTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    } catch (_: Exception) {
        iso
    }
}

fun safeFilename(name: String?, fallback: String = "未命名作品"): String {
    val cleaned = (name ?: "").replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().take(80)
    return cleaned.ifEmpty { fallback }
}

fun stampNow(now: LocalDateTime = LocalDateTime.now()): String =
    now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))

fun snapshotReasonLabel(reason: String): String = when (reason) {
    "auto" -> "自动快照"
    "manual" -> "手动快照"
    "beforeFormat" -> "排版前快照"
    "beforeRestore" -> "恢复前快照"
    "beforeConflictResolve" -> "冲突解决前快照"
    else -> reason
}
