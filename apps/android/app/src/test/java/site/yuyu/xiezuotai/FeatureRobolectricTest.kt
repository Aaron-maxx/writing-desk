package site.yuyu.xiezuotai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import site.yuyu.xiezuotai.domain.ChapterMeta
import site.yuyu.xiezuotai.domain.CharacterCard
import site.yuyu.xiezuotai.data.DEFAULT_SETTING_KEYS
import site.yuyu.xiezuotai.data.SettingEntity
import site.yuyu.xiezuotai.data.chapterMetaToJson
import site.yuyu.xiezuotai.data.characterCardsToJson
import site.yuyu.xiezuotai.data.defaultSettingJson
import site.yuyu.xiezuotai.data.parseAllChapterMeta
import site.yuyu.xiezuotai.data.parseBookCharacters
import site.yuyu.xiezuotai.data.parseChapterMeta
import site.yuyu.xiezuotai.data.parseDailyStats
import site.yuyu.xiezuotai.data.parseReplaceResponse
import site.yuyu.xiezuotai.data.parseSearchResponse
import site.yuyu.xiezuotai.data.parseTxtImportResult
import site.yuyu.xiezuotai.data.parseTxtPreview
import site.yuyu.xiezuotai.data.parseRemoteBackupStatus
import site.yuyu.xiezuotai.data.parseSettings
import site.yuyu.xiezuotai.domain.ShortcutKeymap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeatureRobolectricTest {
    private fun row(key: String, valueJson: String) = SettingEntity(key, valueJson, 0, "2026-12-30T00:00:00Z")

    @Test
    fun settings_parse_p1_keys_and_defaults() {
        assertTrue(DEFAULT_SETTING_KEYS.contains("shortcut.keymap"))
        assertTrue(DEFAULT_SETTING_KEYS.contains("stats.dailyGoal"))
        assertTrue(DEFAULT_SETTING_KEYS.contains("export.template"))
        val rows = listOf(
            row("editor.theme", "\"night\""),
            row("stats.dailyGoal", "3500"),
            row("export.template", "\"qimao\""),
            row("shortcut.keymap", JSONObject().put("save", "Ctrl+Alt+S").put("find", "Ctrl+F").toString()),
            row("export.options", JSONObject().put("includeOutline", false).toString()),
            row("shortcut.names", JSONArray(listOf("沈知", "林雾")).toString()),
        )
        val s = parseSettings(rows)
        assertEquals("night", s.theme)
        assertEquals(3500, s.dailyGoal)
        assertEquals("qimao", s.exportTemplate)
        assertEquals("Ctrl+Alt+S", s.keymap.save)
        assertEquals("Ctrl+F", s.keymap.find)
        assertEquals("Ctrl+Shift+L", s.keymap.format)
        assertFalse(s.exportOptions.includeOutline)
        assertEquals(listOf("沈知", "林雾"), s.names)
        val defaults = parseSettings(DEFAULT_SETTING_KEYS.map { row(it, defaultSettingJson(it)) })
        assertEquals(2000, defaults.dailyGoal)
        assertEquals("default", defaults.exportTemplate)
        assertEquals(ShortcutKeymap(), defaults.keymap)
    }

    @Test
    fun chapter_meta_and_character_cards_roundtrip() {
        val meta = ChapterMeta(note = "伏笔", tags = listOf("伏笔", "战斗"))
        val metaJson = chapterMetaToJson(meta).toString()
        assertEquals(meta, parseChapterMeta(metaJson))
        val rows = listOf(row("chapter.meta.c-1", metaJson), row("chapter.meta.c-2", "{\"note\":\"\",\"tags\":[]}"))
        val map = parseAllChapterMeta(rows)
        assertEquals(meta, map["c-1"])
        assertTrue(map.containsKey("c-2"))

        val cards = listOf(
            CharacterCard("p1", "沈知", "主角", "沈青的父亲", "旧书修复师"),
            CharacterCard("p2", "林雾", "邮差", "与沈知是旧识", ""),
        )
        val arr = characterCardsToJson(cards)
        val parsed = parseBookCharacters(listOf(row("book.characters.b-1", arr.toString())), "b-1")
        assertEquals(cards, parsed)
        assertTrue(parseBookCharacters(emptyList(), "b-1").isEmpty())
    }

    @Test
    fun p1_api_json_parsers() {
        val search = JSONObject(
            """
            {"ok":true,"bookId":"b-1","query":"潮声","caseSensitive":false,"total":2,
             "matches":[{"chapterId":"c-1","title":"第一章","kind":"body","volumeId":"v-1","count":2,
               "snippets":[{"index":0,"length":2,"before":"…","match":"潮声","after":"…"}]}]}
            """.trimIndent(),
        )
        val s = parseSearchResponse(search)
        assertEquals(2, s.total)
        assertEquals("c-1", s.matches[0].chapterId)
        assertEquals("潮声", s.matches[0].snippets[0].match)

        val replace = parseReplaceResponse(
            JSONObject(
                """{"ok":true,"totalReplaced":3,"chapters":[{"chapterId":"c-1","title":"第一章","kind":"body","replaced":3,"snapshotId":"s-1","revision":2,"wordCount":100}],"snapshots":[]}""",
            ),
        )
        assertEquals(3, replace.totalReplaced)
        assertEquals("s-1", replace.chapters[0].snapshotId)

        val preview = parseTxtPreview(
            JSONObject(
                """{"ok":true,"volumes":[{"title":"第一卷 正文"}],"chapters":[{"title":"第一章","content":"正文","volumeTitle":"第一卷 正文","wordCount":2}],"counts":{"volumes":1,"chapters":1}}""",
            ),
        )
        assertEquals(1, preview.chapters.size)
        assertEquals("第一卷 正文", preview.chapters[0].volumeTitle)

        val imported = parseTxtImportResult(
            JSONObject(
                """{"ok":true,"book":{"id":"b-new","title":"导入书"},"volumes":[],"chapters":[],"counts":{"volumes":2,"chapters":5}}""",
            ),
        )
        assertEquals("b-new", imported.bookId)
        assertEquals(5, imported.chapterCount)

        val stats = parseDailyStats(
            JSONObject(
                """{"ok":true,"goal":2000,"today":1200,"weekTotal":8000,"days":[{"date":"2026-12-30","words":1200,"devices":2,"goal":2000}]}""",
            ),
        )
        assertEquals(1200, stats.today)
        assertEquals(2, stats.days[0].devices)
        assertEquals(2000, stats.goal)

        val remote = parseRemoteBackupStatus(JSONObject("""{"ok":true,"configured":false,"dir":"","host":null}"""))
        assertFalse(remote.configured)
        assertEquals(null, remote.host)
    }

    @Test
    fun parse_p2_ai_status_and_rich_doc() {
        val off = site.yuyu.xiezuotai.data.parseAiStatus(JSONObject("""{"ok":true,"configured":false,"endpoint":"","model":"","hasKey":false}"""))
        assertFalse(off.configured)
        assertEquals("", off.endpoint)
        val on = site.yuyu.xiezuotai.data.parseAiStatus(
            JSONObject("""{"ok":true,"configured":true,"endpoint":"https://api.example.com/v1","model":"mock-1","hasKey":true}"""),
        )
        assertTrue(on.configured)
        assertEquals("mock-1", on.model)
        assertTrue(on.hasKey)

        val doc = site.yuyu.xiezuotai.data.parseRichDoc(
            JSONObject(
                """{"ok":true,"doc":{"version":1,"blocks":[{"type":"heading","text":"雨夜","level":2},{"type":"paragraph","text":"　　雨下得很大。"},{"type":"image","assetId":"abc.png","alt":"插图","caption":"图 1"}]}}""",
            ),
        )
        assertEquals(3, doc?.blocks?.size)
        val lines = site.yuyu.xiezuotai.domain.richDocPreviewLines(doc!!)
        assertEquals("【2级标题】雨夜", lines[0])
        assertEquals("　　雨下得很大。", lines[1])
        assertEquals("[图片：插图] 图注：图 1", lines[2])
        assertEquals(null, site.yuyu.xiezuotai.data.parseRichDoc(JSONObject("""{"ok":true,"doc":null}""")))
    }
}
