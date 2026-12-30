package site.yuyu.xiezuotai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import site.yuyu.xiezuotai.domain.DailyStatDay
import site.yuyu.xiezuotai.domain.ExportOptions
import site.yuyu.xiezuotai.domain.TxtBook
import site.yuyu.xiezuotai.domain.TxtChapter
import site.yuyu.xiezuotai.domain.TxtVolume
import site.yuyu.xiezuotai.domain.applySelectedHunks
import site.yuyu.xiezuotai.domain.buildLineHunks
import site.yuyu.xiezuotai.domain.buildTxtLocal
import site.yuyu.xiezuotai.domain.diffChars
import site.yuyu.xiezuotai.domain.diffLines
import site.yuyu.xiezuotai.domain.heatLevel
import site.yuyu.xiezuotai.domain.last14Days
import site.yuyu.xiezuotai.domain.mergeLocalToday
import site.yuyu.xiezuotai.domain.parseShortcut
import site.yuyu.xiezuotai.domain.sha256Hex
import site.yuyu.xiezuotai.domain.weekBuckets

class FeatureLogicTest {
    @Test
    fun p1_10_diff_chars_marks_same_del_add() {
        val d = diffChars("abc", "axc")
        assertEquals(listOf("same", "del", "add", "same"), d.map { it.type })
        assertEquals(listOf("a", "b", "x", "c"), d.map { it.text })
        assertEquals("ac", d.filter { it.type == "same" }.joinToString("") { it.text })
    }

    @Test
    fun p1_10_diff_lines_marks_same_del_add() {
        val d = diffLines("a\nb", "a\nc")
        assertEquals(listOf("same", "del", "add"), d.map { it.type })
    }

    @Test
    fun p1_10_hunks_apply_selected_or_baseline() {
        val oldText = "a\nb\nc\nd"
        val newText = "a\nX\nc\nY"
        val hunks = buildLineHunks(oldText, newText)
        val changes = hunks.filter { it.type == "change" }
        assertEquals(2, changes.size)
        assertEquals(oldText, applySelectedHunks(oldText, hunks, emptySet()))
        assertEquals(newText, applySelectedHunks(oldText, hunks, changes.map { it.id }.toSet()))
        assertEquals("a\nX\nc\nd", applySelectedHunks(oldText, hunks, setOf(changes[0].id)))
    }

    @Test
    fun p1_04_parse_keymap_combos() {
        val p = parseShortcut("Ctrl+Shift+L")
        assertNotNull(p)
        assertEquals("L", p!!.key)
        assertTrue(p.ctrl)
        assertTrue(p.shift)
        assertFalse(p.alt)
        val q = parseShortcut("ctrl+Z")
        assertEquals("Z", q!!.key)
        assertTrue(q.ctrl)
        assertFalse(q.shift)
        assertEquals("F", parseShortcut("Cmd+F")!!.key)
        assertEquals(null, parseShortcut("Ctrl"))
        assertEquals(null, parseShortcut(""))
    }

    @Test
    fun p1_06_qimao_template_and_default_hash_unchanged() {
        val book = TxtBook("b", "雨夜归人", "鱼鱼", "测试简介。")
        val volumes = listOf(TxtVolume("v1", "b", "第一卷 归来", 100, "2026-01-01T00:00:00.000Z"))
        val chapters = listOf(
            TxtChapter("o1", "b", null, "大纲", "主角在雨夜回到小镇。", "outline", 100, "2026-01-01T00:00:00.000Z"),
            TxtChapter("c1", "b", "v1", "第一章 雨夜", "　　雨下得很大。\n　　他推开了门。", "body", 100, "2026-01-01T00:00:00.000Z"),
            TxtChapter("c2", "b", "v1", "第二章 旧信", "　　信里只有一句话：别回来。", "body", 200, "2026-01-01T00:00:00.000Z"),
        )
        val defaultTxt = buildTxtLocal(book, volumes, chapters, ExportOptions())
        assertEquals("1ef463df3971998c71c02c036704d47713ec52aae83a7030f5aad588c16fb259", sha256Hex(defaultTxt))
        val qimao = buildTxtLocal(book, volumes, chapters, ExportOptions(template = "qimao"))
        assertTrue(qimao.contains("书名：雨夜归人"))
        assertTrue(qimao.contains("作者：鱼鱼"))
        assertTrue(qimao.contains("【正文】"))
        assertTrue(qimao.contains("第一章 雨夜"))
        assertFalse(qimao == defaultTxt)
    }

    @Test
    fun p1_06_qimao_numbers_untitled_chapters() {
        val book = TxtBook("b", "书", "", "")
        val volumes = listOf(TxtVolume("v1", "b", "第一卷", 100, "2026-01-01T00:00:00.000Z"))
        val chapters = listOf(
            TxtChapter("c1", "b", "v1", "雨夜", "正文一。", "body", 100, "2026-01-01T00:00:00.000Z"),
            TxtChapter("c2", "b", "v1", "第二回 旧信", "正文二。", "body", 200, "2026-01-01T00:00:00.000Z"),
        )
        val qimao = buildTxtLocal(book, volumes, chapters, ExportOptions(template = "qimao"))
        assertTrue(qimao.contains("第1章 雨夜"))
        assertTrue(qimao.contains("第二回 旧信"))
    }

    @Test
    fun p1_03_heat_levels_week_buckets_and_local_today() {
        assertEquals(0, heatLevel(0, 2000))
        assertEquals(1, heatLevel(400, 2000))
        assertEquals(2, heatLevel(900, 2000))
        assertEquals(3, heatLevel(1500, 2000))
        assertEquals(4, heatLevel(2000, 2000))
        val days = (1..10).map { DailyStatDay("2026-12-%02d".format(it), it * 100, 1, 2000) }
        val weeks = weekBuckets(days)
        assertEquals(2, weeks.size)
        assertEquals("2026-12-10".substring(5), weeks.last().label)
        assertEquals(4900, weeks.last().words)
        assertEquals(600, weeks.first().words)
        assertEquals(10, last14Days(days).size)
        val merged = mergeLocalToday(days, "2026-12-10", 5000)
        assertEquals(5000, merged.last().words)
        assertEquals(900, merged[8].words)
    }
}
