package site.yuyu.xiezuotai

import org.junit.Assert.assertEquals
import org.junit.Test
import site.yuyu.xiezuotai.domain.ExportOptions
import site.yuyu.xiezuotai.domain.TxtBook
import site.yuyu.xiezuotai.domain.TxtChapter
import site.yuyu.xiezuotai.domain.TxtVolume
import site.yuyu.xiezuotai.domain.buildTxtLocal
import site.yuyu.xiezuotai.domain.countWords
import site.yuyu.xiezuotai.domain.formatText
import site.yuyu.xiezuotai.domain.normalizeNewlines
import site.yuyu.xiezuotai.domain.sha256Hex

class TextLogicTest {
    @Test
    fun f2_word_count_vector() {
        assertEquals(12, countWords("你好，world!\n　　A\tB 😀\n"))
        assertEquals(12, countWords("　　雨下得很大。\n　　他推开了门。"))
        assertEquals(12, countWords("　　信里只有一句话：别回来。"))
        assertEquals(0, countWords(" \n\t　"))
        assertEquals(1, countWords("😀"))
    }

    @Test
    fun crlf_and_bom_normalized() {
        assertEquals("a\nb\nc", normalizeNewlines("\uFEFFa\r\nb\rc"))
    }

    @Test
    fun f3_format_fixture_and_idempotent() {
        val input = "  第一章  雨夜   \n\n雨下得很大。  \n　　他推开了门。\n\n\n\"别回来。\"\n"
        val expected = "　　第一章  雨夜\n\n　　雨下得很大。\n　　他推开了门。\n\n　　\"别回来。\"\n"
        assertEquals(expected, formatText(input))
        assertEquals(expected, formatText(expected))
    }

    @Test
    fun f4_txt_golden_hash() {
        val book = TxtBook("b-f4", "雨夜归人", "鱼鱼", "测试简介。")
        val volumes = listOf(TxtVolume("v-f4", "b-f4", "第一卷 归来", 100, "2026-01-01T00:00:00.000Z"))
        val chapters = listOf(
            TxtChapter("o-f4", "b-f4", null, "大纲", "主角在雨夜回到小镇。", "outline", 100, "2026-01-01T00:00:00.000Z"),
            TxtChapter("c1", "b-f4", "v-f4", "第一章 雨夜", "　　雨下得很大。\n　　他推开了门。", "body", 100, "2026-01-01T00:00:00.000Z"),
            TxtChapter("c2", "b-f4", "v-f4", "第二章 旧信", "　　信里只有一句话：别回来。", "body", 200, "2026-01-01T00:00:00.000Z"),
        )
        val txt = buildTxtLocal(book, volumes, chapters, ExportOptions())
        assertEquals("1ef463df3971998c71c02c036704d47713ec52aae83a7030f5aad588c16fb259", sha256Hex(txt))
        assertEquals(24, countWords(chapters[1].content) + countWords(chapters[2].content))
    }

    @Test
    fun pure_body_export_has_no_body_heading() {
        val book = TxtBook("b", "书", "作者", "简介")
        val volumes = listOf(TxtVolume("v", "b", "第一卷", 100, "2026-01-01T00:00:00.000Z"))
        val chapters = listOf(TxtChapter("c", "b", "v", "第一章", "正文。", "body", 100, "2026-01-01T00:00:00.000Z"))
        val opts = ExportOptions(includeOutline = false, includeBookHeader = false, includeVolumeTitles = false, includeChapterTitles = false)
        assertEquals("正文。\n", buildTxtLocal(book, volumes, chapters, opts))
    }
}
