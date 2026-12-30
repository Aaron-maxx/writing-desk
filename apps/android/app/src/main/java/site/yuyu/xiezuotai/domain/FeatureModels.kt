package site.yuyu.xiezuotai.domain

/** P1-01：全书搜索结果模型。 */
data class SearchSnippet(
    val index: Int,
    val length: Int,
    val before: String,
    val match: String,
    val after: String,
)

data class SearchMatch(
    val chapterId: String,
    val title: String,
    val kind: String,
    val volumeId: String?,
    val count: Int,
    val snippets: List<SearchSnippet>,
)

data class SearchResponse(
    val bookId: String,
    val query: String,
    val caseSensitive: Boolean,
    val total: Int,
    val matches: List<SearchMatch>,
)

data class ReplaceChapterResult(
    val chapterId: String,
    val title: String,
    val kind: String,
    val replaced: Int,
    val snapshotId: String,
    val revision: Int,
    val wordCount: Int,
)

data class ReplaceResponse(
    val totalReplaced: Int,
    val chapters: List<ReplaceChapterResult>,
)

/** P1-05：TXT 拆章预览与导入结果。 */
data class TxtPreviewChapter(
    val title: String,
    val content: String,
    val volumeTitle: String,
    val wordCount: Int,
)

data class TxtPreview(
    val volumes: List<String>,
    val chapters: List<TxtPreviewChapter>,
)

data class TxtImportResult(
    val bookId: String,
    val title: String,
    val volumeCount: Int,
    val chapterCount: Int,
)

/** P1-03：跨设备每日统计。 */
data class DailyStatDay(
    val date: String,
    val words: Int,
    val devices: Int,
    val goal: Int,
)

data class DailyStats(
    val goal: Int,
    val today: Int,
    val weekTotal: Int,
    val days: List<DailyStatDay>,
)

/** P1-09：WebDAV 异地备份状态。 */
data class RemoteBackupStatus(
    val configured: Boolean,
    val dir: String,
    val host: String?,
)

/** P1-02：角色卡与章节备注/标签，均保存在同步 setting 中。 */
data class CharacterCard(
    val id: String,
    val name: String,
    val identity: String = "",
    val relations: String = "",
    val note: String = "",
)

data class ChapterMeta(
    val note: String = "",
    val tags: List<String> = emptyList(),
)

/** P1-04：快捷键配置（与 Web 的 shortcut.keymap 同格式）。 */
data class ShortcutKeymap(
    val save: String = "Ctrl+S",
    val find: String = "Ctrl+F",
    val format: String = "Ctrl+Shift+L",
    val undo: String = "Ctrl+Z",
    val redo: String = "Ctrl+Y",
)

data class ParsedShortcut(
    val ctrl: Boolean,
    val shift: Boolean,
    val alt: Boolean,
    val meta: Boolean,
    val key: String,
)

/** 把 "Ctrl+Shift+L" 这类组合键解析为修饰键 + 主键（主键统一大写）。 */
fun parseShortcut(combo: String): ParsedShortcut? {
    val parts = combo.split("+").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return null
    var ctrl = false
    var shift = false
    var alt = false
    var meta = false
    var key = ""
    for (part in parts) {
        when (part.lowercase()) {
            "ctrl", "control" -> ctrl = true
            "shift" -> shift = true
            "alt", "option" -> alt = true
            "meta", "cmd", "command", "win" -> meta = true
            else -> key = part.uppercase()
        }
    }
    if (key.isEmpty()) return null
    return ParsedShortcut(ctrl = ctrl, shift = shift, alt = alt, meta = meta, key = key)
}

/** P2-02：AI 辅助状态（密钥不在端上保存，也不回显）。 */
data class AiStatusInfo(
    val configured: Boolean = false,
    val endpoint: String = "",
    val model: String = "",
    val hasKey: Boolean = false,
)

/** P2-01：图文排版块（Android 只读预览，完整编辑在 Web/桌面）。 */
data class RichBlockInfo(
    val type: String,
    val text: String = "",
    val level: Int = 2,
    val assetId: String = "",
    val alt: String = "",
    val caption: String = "",
)

data class RichDocInfo(val blocks: List<RichBlockInfo> = emptyList())

/** 把图文块转成纯文本预览行（图片显示占位说明，不联网拉图）。 */
fun richDocPreviewLines(doc: RichDocInfo): List<String> {
    val out = ArrayList<String>()
    for (b in doc.blocks) {
        when (b.type) {
            "heading" -> out.add("【${b.level}级标题】${b.text}")
            "quote" -> out.add("＞ ${b.text}")
            "image" -> out.add("[图片：${b.alt.ifBlank { b.assetId }}]${if (b.caption.isNotBlank()) " 图注：${b.caption}" else ""}")
            else -> out.add(b.text)
        }
    }
    return out
}
