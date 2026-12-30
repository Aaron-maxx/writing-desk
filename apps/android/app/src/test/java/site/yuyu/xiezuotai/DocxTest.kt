package site.yuyu.xiezuotai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import site.yuyu.xiezuotai.domain.ExportOptions
import site.yuyu.xiezuotai.domain.TxtBook
import site.yuyu.xiezuotai.domain.TxtChapter
import site.yuyu.xiezuotai.domain.TxtVolume
import site.yuyu.xiezuotai.domain.buildDocxBytes
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class DocxTest {
    private fun fixture() = Triple(
        TxtBook("b", "雨夜归人", "鱼鱼", "测试 & <简介>"),
        listOf(TxtVolume("v", "b", "第一卷 归来", 100, "2026-01-01T00:00:00.000Z")),
        listOf(
            TxtChapter("o", "b", null, "大纲", "主角在雨夜回到小镇。", "outline", 100, "2026-01-01T00:00:00.000Z"),
            TxtChapter("c1", "b", "v", "第一章 雨夜", "　　雨下得很大。\n　　他推开了门。", "body", 100, "2026-01-01T00:00:00.000Z"),
            TxtChapter("c2", "b", "v", "第二章 旧信", "　　信里只有 A & <B> \"C\"。", "body", 200, "2026-01-01T00:00:00.000Z"),
        ),
    )

    @Test
    fun offline_docx_has_required_parts_and_text() {
        val (book, volumes, chapters) = fixture()
        val bytes = buildDocxBytes(book, volumes, chapters, ExportOptions())
        assertTrue(bytes.size > 800)
        val entries = LinkedHashMap<String, String>()
        val order = ArrayList<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                order.add(e.name)
                entries[e.name] = zip.readBytes().toString(Charsets.UTF_8)
                e = zip.nextEntry
            }
        }
        assertEquals("[Content_Types].xml", order.first())
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("_rels/.rels"))
        assertTrue(entries.containsKey("word/document.xml"))
        assertTrue(entries.containsKey("word/styles.xml"))
        val doc = entries["word/document.xml"]!!
        assertTrue(doc.contains("雨夜归人"))
        assertTrue(doc.contains("雨下得很大"))
        assertTrue(doc.contains("信里只有 A &amp; &lt;B&gt; &quot;C&quot;"))
        assertTrue(doc.contains("【大纲】"))
        assertTrue(doc.contains("【正文】"))
    }

    @Test
    fun offline_docx_respects_options() {
        val (book, volumes, chapters) = fixture()
        val opts = ExportOptions(includeOutline = false, includeBookHeader = false, includeVolumeTitles = false, includeChapterTitles = false)
        val bytes = buildDocxBytes(book, volumes, chapters, opts)
        var doc = ""
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (e.name == "word/document.xml") doc = zip.readBytes().toString(Charsets.UTF_8)
                e = zip.nextEntry
            }
        }
        assertTrue(doc.contains("雨下得很大"))
        assertTrue(!doc.contains("【大纲】"))
        assertTrue(!doc.contains("【正文】"))
    }
}
