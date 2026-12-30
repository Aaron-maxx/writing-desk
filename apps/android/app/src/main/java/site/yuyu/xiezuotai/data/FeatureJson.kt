package site.yuyu.xiezuotai.data

import org.json.JSONArray
import org.json.JSONObject
import site.yuyu.xiezuotai.domain.AiStatusInfo
import site.yuyu.xiezuotai.domain.ChapterMeta
import site.yuyu.xiezuotai.domain.CharacterCard
import site.yuyu.xiezuotai.domain.DailyStatDay
import site.yuyu.xiezuotai.domain.DailyStats
import site.yuyu.xiezuotai.domain.RemoteBackupStatus
import site.yuyu.xiezuotai.domain.RichBlockInfo
import site.yuyu.xiezuotai.domain.RichDocInfo
import site.yuyu.xiezuotai.domain.ReplaceChapterResult
import site.yuyu.xiezuotai.domain.ReplaceResponse
import site.yuyu.xiezuotai.domain.SearchMatch
import site.yuyu.xiezuotai.domain.SearchResponse
import site.yuyu.xiezuotai.domain.SearchSnippet
import site.yuyu.xiezuotai.domain.ShortcutKeymap
import site.yuyu.xiezuotai.domain.TxtImportResult
import site.yuyu.xiezuotai.domain.TxtPreview
import site.yuyu.xiezuotai.domain.TxtPreviewChapter

private fun str(obj: JSONObject, key: String, def: String = ""): String =
    if (obj.isNull(key)) def else obj.optString(key, def)

private fun strOrNull(obj: JSONObject, key: String): String? =
    if (obj.isNull(key)) null else obj.optString(key, "")

/** P1-01：搜索结果 JSON → 模型。 */
fun parseSearchResponse(obj: JSONObject): SearchResponse {
    val matches = ArrayList<SearchMatch>()
    val arr = obj.optJSONArray("matches") ?: JSONArray()
    for (i in 0 until arr.length()) {
        val m = arr.optJSONObject(i) ?: continue
        val snippets = ArrayList<SearchSnippet>()
        val sArr = m.optJSONArray("snippets") ?: JSONArray()
        for (j in 0 until sArr.length()) {
            val s = sArr.optJSONObject(j) ?: continue
            snippets.add(
                SearchSnippet(
                    index = s.optInt("index", 0),
                    length = s.optInt("length", 0),
                    before = str(s, "before"),
                    match = str(s, "match"),
                    after = str(s, "after"),
                ),
            )
        }
        matches.add(
            SearchMatch(
                chapterId = str(m, "chapterId"),
                title = str(m, "title"),
                kind = str(m, "kind", "body"),
                volumeId = strOrNull(m, "volumeId"),
                count = m.optInt("count", 0),
                snippets = snippets,
            ),
        )
    }
    return SearchResponse(
        bookId = str(obj, "bookId"),
        query = str(obj, "query"),
        caseSensitive = obj.optBoolean("caseSensitive", false),
        total = obj.optInt("total", 0),
        matches = matches,
    )
}

fun parseReplaceResponse(obj: JSONObject): ReplaceResponse {
    val chapters = ArrayList<ReplaceChapterResult>()
    val arr = obj.optJSONArray("chapters") ?: JSONArray()
    for (i in 0 until arr.length()) {
        val c = arr.optJSONObject(i) ?: continue
        chapters.add(
            ReplaceChapterResult(
                chapterId = str(c, "chapterId"),
                title = str(c, "title"),
                kind = str(c, "kind", "body"),
                replaced = c.optInt("replaced", 0),
                snapshotId = str(c, "snapshotId"),
                revision = c.optInt("revision", 0),
                wordCount = c.optInt("wordCount", 0),
            ),
        )
    }
    return ReplaceResponse(totalReplaced = obj.optInt("totalReplaced", 0), chapters = chapters)
}

/** P1-05：TXT 预览 JSON → 模型。 */
fun parseTxtPreview(obj: JSONObject): TxtPreview {
    val volumes = ArrayList<String>()
    val vArr = obj.optJSONArray("volumes") ?: JSONArray()
    for (i in 0 until vArr.length()) {
        val v = vArr.optJSONObject(i) ?: continue
        volumes.add(str(v, "title"))
    }
    val chapters = ArrayList<TxtPreviewChapter>()
    val cArr = obj.optJSONArray("chapters") ?: JSONArray()
    for (i in 0 until cArr.length()) {
        val c = cArr.optJSONObject(i) ?: continue
        chapters.add(
            TxtPreviewChapter(
                title = str(c, "title"),
                content = str(c, "content"),
                volumeTitle = str(c, "volumeTitle"),
                wordCount = c.optInt("wordCount", 0),
            ),
        )
    }
    return TxtPreview(volumes = volumes, chapters = chapters)
}

fun parseTxtImportResult(obj: JSONObject): TxtImportResult {
    val book = obj.optJSONObject("book")
    val counts = obj.optJSONObject("counts")
    return TxtImportResult(
        bookId = book?.let { str(it, "id") } ?: "",
        title = book?.let { str(it, "title") } ?: "",
        volumeCount = counts?.optInt("volumes", 0) ?: 0,
        chapterCount = counts?.optInt("chapters", 0) ?: 0,
    )
}

/** P1-03：跨设备统计 JSON → 模型。 */
fun parseDailyStats(obj: JSONObject): DailyStats {
    val days = ArrayList<DailyStatDay>()
    val arr = obj.optJSONArray("days") ?: JSONArray()
    for (i in 0 until arr.length()) {
        val d = arr.optJSONObject(i) ?: continue
        days.add(
            DailyStatDay(
                date = str(d, "date"),
                words = d.optInt("words", 0),
                devices = d.optInt("devices", 0),
                goal = d.optInt("goal", 2000),
            ),
        )
    }
    return DailyStats(
        goal = obj.optInt("goal", 2000),
        today = obj.optInt("today", 0),
        weekTotal = obj.optInt("weekTotal", 0),
        days = days,
    )
}

fun parseRemoteBackupStatus(obj: JSONObject): RemoteBackupStatus = RemoteBackupStatus(
    configured = obj.optBoolean("configured", false),
    dir = str(obj, "dir"),
    host = strOrNull(obj, "host"),
)

/** P1-04：shortcut.keymap 默认值。 */
val DEFAULT_KEYMAP = ShortcutKeymap()

fun parseKeymap(obj: JSONObject?): ShortcutKeymap {
    if (obj == null) return DEFAULT_KEYMAP
    return ShortcutKeymap(
        save = obj.optString("save", DEFAULT_KEYMAP.save).ifBlank { DEFAULT_KEYMAP.save },
        find = obj.optString("find", DEFAULT_KEYMAP.find).ifBlank { DEFAULT_KEYMAP.find },
        format = obj.optString("format", DEFAULT_KEYMAP.format).ifBlank { DEFAULT_KEYMAP.format },
        undo = obj.optString("undo", DEFAULT_KEYMAP.undo).ifBlank { DEFAULT_KEYMAP.undo },
        redo = obj.optString("redo", DEFAULT_KEYMAP.redo).ifBlank { DEFAULT_KEYMAP.redo },
    )
}

fun keymapToJson(k: ShortcutKeymap): JSONObject = JSONObject()
    .put("save", k.save)
    .put("find", k.find)
    .put("format", k.format)
    .put("undo", k.undo)
    .put("redo", k.redo)

/** P1-02：章节备注/标签（setting 键 chapter.meta.<chapterId>）。 */
fun parseChapterMeta(valueJson: String): ChapterMeta {
    return try {
        val obj = JSONObject(valueJson)
        val tags = ArrayList<String>()
        val arr = obj.optJSONArray("tags") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val t = arr.optString(i, "")
            if (t.isNotEmpty()) tags.add(t)
        }
        ChapterMeta(note = str(obj, "note"), tags = tags)
    } catch (_: Exception) {
        ChapterMeta()
    }
}

fun chapterMetaToJson(meta: ChapterMeta): JSONObject = JSONObject()
    .put("note", meta.note)
    .put("tags", JSONArray(meta.tags))

fun parseAllChapterMeta(rows: List<SettingEntity>): Map<String, ChapterMeta> {
    val out = HashMap<String, ChapterMeta>()
    for (row in rows) {
        if (!row.key.startsWith("chapter.meta.")) continue
        out[row.key.removePrefix("chapter.meta.")] = parseChapterMeta(row.valueJson)
    }
    return out
}

/** P1-02：角色卡（setting 键 book.characters.<bookId>）。 */
fun parseCharacterCards(valueJson: String): List<CharacterCard> {
    return try {
        val arr = JSONArray(valueJson)
        val out = ArrayList<CharacterCard>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = str(o, "id")
            val name = str(o, "name")
            if (name.isEmpty()) continue
            out.add(
                CharacterCard(
                    id = id,
                    name = name,
                    identity = str(o, "identity"),
                    relations = str(o, "relations"),
                    note = str(o, "note"),
                ),
            )
        }
        out
    } catch (_: Exception) {
        emptyList()
    }
}

fun parseBookCharacters(rows: List<SettingEntity>, bookId: String): List<CharacterCard> {
    val key = "book.characters.$bookId"
    val row = rows.firstOrNull { it.key == key } ?: return emptyList()
    return parseCharacterCards(row.valueJson)
}

fun characterCardsToJson(cards: List<CharacterCard>): JSONArray {
    val arr = JSONArray()
    for (c in cards) {
        arr.put(
            JSONObject()
                .put("id", c.id)
                .put("name", c.name)
                .put("identity", c.identity)
                .put("relations", c.relations)
                .put("note", c.note),
        )
    }
    return arr
}

/** P2-02：AI 状态响应解析。 */
fun parseAiStatus(obj: JSONObject): AiStatusInfo = AiStatusInfo(
    configured = obj.optBoolean("configured", false),
    endpoint = str(obj, "endpoint"),
    model = str(obj, "model"),
    hasKey = obj.optBoolean("hasKey", false),
)

/** P2-01：图文文档响应解析（无图文排版时返回 null）。 */
fun parseRichDoc(obj: JSONObject): RichDocInfo? {
    val doc = obj.optJSONObject("doc") ?: return null
    val arr = doc.optJSONArray("blocks") ?: JSONArray()
    val blocks = ArrayList<RichBlockInfo>()
    for (i in 0 until arr.length()) {
        val b = arr.optJSONObject(i) ?: continue
        blocks.add(
            RichBlockInfo(
                type = str(b, "type", "paragraph"),
                text = str(b, "text"),
                level = b.optInt("level", 2),
                assetId = str(b, "assetId"),
                alt = str(b, "alt"),
                caption = str(b, "caption"),
            ),
        )
    }
    return RichDocInfo(blocks)
}
