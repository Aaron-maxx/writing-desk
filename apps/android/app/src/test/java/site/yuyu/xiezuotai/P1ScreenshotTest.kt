package site.yuyu.xiezuotai

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import site.yuyu.xiezuotai.data.BookEntity
import site.yuyu.xiezuotai.data.SnapshotEntity
import site.yuyu.xiezuotai.domain.CharacterCard
import site.yuyu.xiezuotai.domain.DailyStatDay
import site.yuyu.xiezuotai.domain.DailyStats
import site.yuyu.xiezuotai.domain.RemoteBackupStatus
import site.yuyu.xiezuotai.domain.SearchMatch
import site.yuyu.xiezuotai.domain.SearchResponse
import site.yuyu.xiezuotai.domain.SearchSnippet
import site.yuyu.xiezuotai.domain.TxtPreview
import site.yuyu.xiezuotai.domain.TxtPreviewChapter
import site.yuyu.xiezuotai.ui.CharactersContent
import site.yuyu.xiezuotai.ui.ExportCallbacks
import site.yuyu.xiezuotai.ui.ExportContent
import site.yuyu.xiezuotai.ui.SearchReplaceContent
import site.yuyu.xiezuotai.ui.StatsContent
import site.yuyu.xiezuotai.ui.TxtImportContent
import site.yuyu.xiezuotai.ui.VersionCompareContent
import site.yuyu.xiezuotai.ui.WritingTheme
import java.io.File
import java.time.LocalDate

/** P1-01/02/03/05/06/09/10 新增 Android 界面的 Roborazzi 截图证据。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class P1ScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(name: String, content: @Composable () -> Unit) {
        File("build/screenshots").mkdirs()
        composeRule.setContent {
            WritingTheme(theme = "day", dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    content()
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test
    fun searchReplaceLight() {
        capture("12_search_replace_light") {
            SearchReplaceContent(
                bookTitle = "长夜将明",
                query = "潮声",
                onQueryChange = {},
                replacement = "海浪声",
                onReplacementChange = {},
                caseSensitive = false,
                onToggleCaseSensitive = {},
                result = SearchResponse(
                    bookId = "b-1",
                    query = "潮声",
                    caseSensitive = false,
                    total = 3,
                    matches = listOf(
                        SearchMatch(
                            chapterId = "c-1",
                            title = "第一章 潮声",
                            kind = "body",
                            volumeId = "v-1",
                            count = 2,
                            snippets = listOf(
                                SearchSnippet(0, 2, "夜里，", "潮声", "从窗缝里漫进来，像旧信。"),
                                SearchSnippet(12, 2, "她忽然想起，那年冬天，", "潮声", "也是这样落在码头上。"),
                            ),
                        ),
                        SearchMatch(
                            chapterId = "o-1",
                            title = "故事大纲",
                            kind = "outline",
                            volumeId = null,
                            count = 1,
                            snippets = listOf(SearchSnippet(3, 2, "第一幕：", "潮声", "与旧信；第二幕：旧友重逢。")),
                        ),
                    ),
                ),
                busy = false,
                error = null,
                snackbarHostState = SnackbarHostState(),
                onSearch = {},
                onReplace = {},
                onOpenChapter = {},
                onBack = {},
            )
        }
    }

    @Test
    fun charactersLight() {
        capture("13_characters_light") {
            CharactersContent(
                bookTitle = "长夜将明",
                cards = listOf(
                    CharacterCard("p1", "沈知", "主角", "沈青的父亲；与林雾是旧识", "旧书修复师，沉默寡言"),
                    CharacterCard("p2", "林雾", "海港邮差", "沈知的旧友", "每周三送信"),
                    CharacterCard("p3", "老船长", "反派", "与沈家有旧怨", ""),
                ),
                snackbarHostState = SnackbarHostState(),
                onBack = {},
                onAdd = {},
                onEdit = {},
                onDelete = {},
            )
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h1900dp-xhdpi")
    fun statsLight() {
        capture("14_stats_light") {
            StatsContent(
                stats = fakeStats(),
                localToday = 320,
                goal = 2000,
                loading = false,
                error = null,
                snackbarHostState = SnackbarHostState(),
                onSetGoal = {},
                onRetry = {},
                onBack = {},
            )
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h1500dp-xhdpi")
    fun txtImportLight() {
        capture("15_txt_import_light") {
            TxtImportContent(
                fileName = "雨夜归人.txt",
                title = "雨夜归人",
                onTitleChange = {},
                author = "鱼鱼",
                onAuthorChange = {},
                intro = "一个雨夜归乡的故事。",
                onIntroChange = {},
                text = "第一章 雨夜\n雨下得很大。",
                onTextChange = {},
                preview = TxtPreview(
                    volumes = listOf("第一卷 归来"),
                    chapters = listOf(
                        TxtPreviewChapter("前言", "主角在雨夜回到小镇。", "第一卷 归来", 24),
                        TxtPreviewChapter("第一章 雨夜", "　　雨下得很大。\n　　他推开了门。", "第一卷 归来", 24),
                        TxtPreviewChapter("第二章 旧信", "　　信里只有一句话：别回来。", "第一卷 归来", 14),
                    ),
                ),
                busy = false,
                importing = false,
                error = null,
                snackbarHostState = SnackbarHostState(),
                onPickFile = {},
                onPreview = {},
                onImport = {},
                onBack = {},
            )
        }
    }

    @Test
    fun versionCompareLight() {
        val baseline = fakeSnapshot(
            id = "s-1",
            content = "潮声从窗缝里漫进来，像一封迟到了许多年的信。\n\n沈知把灯拨亮了一些。\n\n她没有立刻回答。",
            reason = "manual",
        )
        val other = fakeSnapshot(
            id = "s-2",
            content = "潮声从窗缝里漫进来，像一封迟到了许多年的信。\n\n沈知把灯拨亮了一些。",
            reason = "auto",
        )
        val current = "潮声从窗缝里漫进来，像一封迟到了许多年的信。\n\n林雾把灯拨亮了一些。\n\n她没有立刻回答。\n\n门外传来脚步声。"
        capture("16_version_compare_light") {
            Surface(
                modifier = Modifier.fillMaxSize().padding(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                VersionCompareContent(
                    baseline = baseline,
                    snapshots = listOf(baseline, other),
                    currentContent = current,
                    onDismiss = {},
                    onMerge = {},
                )
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h1500dp-xhdpi")
    fun exportP1Light() {
        capture("17_export_light_p1") {
            ExportContent(
                book = fakeBook(),
                busy = false,
                sync = SyncUiState(lastResult = "推送 2 / 拉取 2", hasCredentials = true),
                pending = 0,
                hasCredentials = true,
                snackbarHostState = SnackbarHostState(),
                callbacks = ExportCallbacks(),
                exportTemplate = "qimao",
                remoteStatus = RemoteBackupStatus(configured = false, dir = "", host = null),
                remoteBusy = false,
                remoteMessage = null,
            )
        }
    }

    private fun fakeBook() = BookEntity(
        id = "b-1", title = "长夜将明", author = "林雾", intro = "一个关于海港与旧信的故事。",
        sortOrder = 100, revision = 4, createdAt = "2026-12-20T09:00:00Z",
        updatedAt = "2026-12-29T21:40:00Z", updatedByDeviceId = "android-test",
    )

    private fun fakeSnapshot(id: String, content: String, reason: String) = SnapshotEntity(
        id = id, chapterId = "c-1", bookId = "b-1", title = "第一章 潮声",
        content = content, wordCount = content.length, reason = reason,
        chapterRevision = 2, note = "示例快照", createdAt = "2026-12-29T21:30:00Z",
        createdByDeviceId = "android-test",
    )

    private fun fakeStats(): DailyStats {
        val days = ArrayList<DailyStatDay>()
        val start = LocalDate.of(2026, 12, 30).minusDays(83)
        for (i in 0 until 84) {
            val d = start.plusDays(i.toLong())
            val words = when {
                i % 7 == 0 -> 0
                i % 5 == 0 -> 2200
                i % 3 == 0 -> 1500
                i == 83 -> 1600
                else -> 900
            }
            days.add(DailyStatDay(d.toString(), words, if (i % 4 == 0) 2 else 1, 2000))
        }
        return DailyStats(goal = 2000, today = 1600, weekTotal = 8850, days = days)
    }
}
