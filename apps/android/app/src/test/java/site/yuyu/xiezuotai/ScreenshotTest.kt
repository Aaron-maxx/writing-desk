package site.yuyu.xiezuotai

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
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
import site.yuyu.xiezuotai.data.AppSettings
import site.yuyu.xiezuotai.data.BookEntity
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.data.ConflictEntity
import site.yuyu.xiezuotai.data.DailyStatEntity
import site.yuyu.xiezuotai.data.DEFAULT_PUNCTUATION
import site.yuyu.xiezuotai.data.SnapshotEntity
import site.yuyu.xiezuotai.data.VolumeEntity
import site.yuyu.xiezuotai.ui.BookCallbacks
import site.yuyu.xiezuotai.ui.BookContent
import site.yuyu.xiezuotai.ui.BookshelfContent
import site.yuyu.xiezuotai.ui.ConflictCallbacks
import site.yuyu.xiezuotai.ui.ConflictsContent
import site.yuyu.xiezuotai.ui.EditorActions
import site.yuyu.xiezuotai.ui.EditorContent
import site.yuyu.xiezuotai.ui.ExportCallbacks
import site.yuyu.xiezuotai.ui.ExportContent
import site.yuyu.xiezuotai.ui.HistorySheetContent
import site.yuyu.xiezuotai.ui.SettingsCallbacks
import site.yuyu.xiezuotai.ui.SettingsContent
import site.yuyu.xiezuotai.ui.SyncStatusBar
import site.yuyu.xiezuotai.ui.WritingTheme
import java.io.File

/**
 * JVM 级 Compose 截图测试：Roborazzi + Robolectric（NATIVE 图形），不需要真机。
 * 运行 testDebugUnitTest 时按 build.gradle.kts 的 roborazzi.test.record=true 直接录制 PNG 到 build/screenshots。
 * 全部使用假数据，不接真实账号。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(name: String, theme: String = "day", content: @Composable () -> Unit) {
        File("build/screenshots").mkdirs()
        composeRule.setContent {
            WritingTheme(theme = theme, dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    content()
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test
    fun bookshelfLight() {
        capture("01_bookshelf_light") { ShelfSample() }
    }

    @Test
    fun bookshelfDark() {
        capture("02_bookshelf_dark", theme = "night") { ShelfSample() }
    }

    @Test
    fun bookshelfEmpty() {
        capture("03_bookshelf_empty") {
            BookshelfContent(
                books = emptyList(),
                chapters = emptyList(),
                openConflicts = 0,
                deletedCount = 0,
                sync = SyncUiState(hasCredentials = false),
                pending = 0,
                hasCredentials = false,
                snackbarHostState = SnackbarHostState(),
                onOpenBook = {},
                onOpenSettings = {},
                onOpenConflicts = {},
                onSync = {},
                onNewBook = {},
                onEditBook = {},
                onDeleteBook = {},
                onShowTrash = {},
            )
        }
    }

    @Test
    fun bookDetailLight() {
        capture("04_book_detail_light") {
            BookContent(
                book = sampleBook(),
                volumes = sampleVolumes(),
                chapters = sampleChapters(),
                deletedCount = 2,
                openConflicts = 1,
                sync = sampleSync(pending = 1),
                pending = 1,
                hasCredentials = true,
                snackbarHostState = SnackbarHostState(),
                callbacks = BookCallbacks(),
            )
        }
    }

    @Test
    fun editorLight() {
        capture("05_editor_light_shortcuts") { EditorSample(theme = "day") }
    }

    @Test
    fun editorDark() {
        capture("11_editor_dark_shortcuts", theme = "night") { EditorSample(theme = "night") }
    }

    @Test
    fun historyLight() {
        capture("06_history_light") {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                HistorySheetContent(
                    snapshots = sampleSnapshots(),
                    onPreview = {},
                    onDismiss = {},
                )
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h1500dp-xhdpi")
    fun settingsLight() {
        capture("07_settings_light") {
            SettingsContent(
                settings = AppSettings(
                    theme = "day",
                    dynamicColor = true,
                    fontSize = 19,
                    shortcutVisible = true,
                ),
                serverUrl = "https://example.invalid/write/",
                deviceNameSaved = "测试机 Pixel",
                hasCredentials = true,
                sync = sampleSync(pending = 0),
                pending = 0,
                snackbarHostState = SnackbarHostState(),
                callbacks = SettingsCallbacks(),
            )
        }
    }

    @Test
    fun conflictsLight() {
        capture("08_conflicts_light") {
            val current = chapter(
                id = "c-1",
                title = "第一章 潮声",
                content = "潮声从窗缝里漫进来，像一封迟到了许多年的信。沈知把灯拨亮了一些，桌子上的稿纸被风翻开。",
                wordCount = 1280,
            )
            val copy = chapter(
                id = "c-1-copy",
                title = "第一章 潮声（冲突副本）",
                content = "潮声从窗缝里漫进来，像一封迟到了许多年的信。林雾在稿纸背面补了一句：这一夜，海港没有睡。",
                wordCount = 1324,
            )
            ConflictsContent(
                open = listOf(
                    ConflictEntity(
                        id = "conf-1",
                        entityType = "chapter",
                        entityId = "c-1",
                        bookId = "b-1",
                        chapterId = "c-1",
                        copyChapterId = "c-1-copy",
                        reason = "both_modified",
                        deviceId = "android-test",
                        deviceName = "测试机 Pixel",
                        baseRevision = 3,
                        serverRevision = 4,
                        createdAt = "2026-12-29T21:20:00Z",
                        resolvedAt = null,
                        resolution = null,
                        resolvedByDeviceId = null,
                    ),
                ),
                chapters = listOf(current, copy),
                sync = sampleSync(pending = 0),
                pending = 0,
                hasCredentials = true,
                snackbarHostState = SnackbarHostState(),
                callbacks = ConflictCallbacks(),
            )
        }
    }

    @Test
    fun exportLight() {
        capture("09_export_light") {
            ExportContent(
                book = sampleBook(),
                busy = false,
                sync = sampleSync(pending = 0),
                pending = 0,
                hasCredentials = true,
                snackbarHostState = SnackbarHostState(),
                callbacks = ExportCallbacks(),
            )
        }
    }

    @Test
    fun syncStates() {
        capture("10_sync_states") {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                SyncStatusBar(
                    sync = SyncUiState(busy = true, hasCredentials = true),
                    pending = 0,
                    hasCredentials = true,
                    onSync = {},
                )
                HorizontalDivider()
                SyncStatusBar(
                    sync = SyncUiState(error = "连接超时，请检查网络或服务器地址", hasCredentials = true),
                    pending = 0,
                    hasCredentials = true,
                    onSync = {},
                )
                HorizontalDivider()
                SyncStatusBar(
                    sync = SyncUiState(
                        lastSyncAt = "2026-12-29T21:55:00Z",
                        lastResult = "推送 3 / 拉取 2",
                        hasCredentials = true,
                    ),
                    pending = 0,
                    hasCredentials = true,
                    onSync = {},
                )
                HorizontalDivider()
                SyncStatusBar(
                    sync = SyncUiState(lastSyncAt = "2026-12-29T21:55:00Z", hasCredentials = true),
                    pending = 3,
                    hasCredentials = true,
                    onSync = {},
                )
                HorizontalDivider()
                SyncStatusBar(
                    sync = SyncUiState(hasCredentials = false),
                    pending = 0,
                    hasCredentials = false,
                    onSync = {},
                )
            }
        }
    }
}

@Composable
private fun ShelfSample() {
    BookshelfContent(
        books = listOf(sampleBook(), sampleSecondBook()),
        chapters = sampleChapters() + sampleSecondBookChapters(),
        openConflicts = 1,
        deletedCount = 1,
        sync = sampleSync(pending = 0),
        pending = 0,
        hasCredentials = true,
        snackbarHostState = SnackbarHostState(),
        onOpenBook = {},
        onOpenSettings = {},
        onOpenConflicts = {},
        onSync = {},
        onNewBook = {},
        onEditBook = {},
        onDeleteBook = {},
        onShowTrash = {},
    )
}

@Composable
private fun EditorSample(theme: String) {
    val ch = chapter(
        id = "c-1",
        title = "第一章 潮声",
        content = "潮声从窗缝里漫进来，像一封迟到了许多年的信。\n\n沈知把灯拨亮了一些，桌子上的稿纸被风翻开。她忽然想起，那年冬天，海港也是这样的颜色。\n\n“你回来了？”门外有人问。\n\n她没有立刻回答。",
        wordCount = 96,
    )
    val list = listOf(ch) + sampleChapters().filter { it.id != "c-1" }
    EditorContent(
        chapter = ch,
        chapters = list,
        settings = AppSettings(
            theme = theme,
            dynamicColor = false,
            fontSize = 19,
            lineHeight = 1.8f,
            paragraphSpacing = 0.4f,
            firstLineIndent = true,
            punctuation = DEFAULT_PUNCTUATION,
            names = listOf("林雾", "沈知", "老船长"),
            shortcutVisible = true,
        ),
        daily = DailyStatEntity("2026-12-29", 320, 15 * 60_000L, 0L),
        pending = 0,
        saved = true,
        reloadTick = 0,
        snapshots = emptyList(),
        sync = sampleSync(pending = 0),
        hasCredentials = true,
        snackbarHostState = SnackbarHostState(),
        actions = object : EditorActions {},
    )
}

private fun sampleSync(pending: Int): SyncUiState = SyncUiState(
    busy = false,
    error = null,
    lastSyncAt = "2026-12-29T21:55:00Z",
    lastResult = if (pending > 0) null else "推送 3 / 拉取 2",
    hasCredentials = true,
)

private fun sampleBook(): BookEntity = BookEntity(
    id = "b-1",
    title = "长夜将明",
    author = "林雾",
    intro = "一个关于海港与旧信的故事。",
    sortOrder = 100,
    revision = 4,
    createdAt = "2026-12-20T09:00:00Z",
    updatedAt = "2026-12-29T21:40:00Z",
    updatedByDeviceId = "android-test",
    deletedAt = null,
    baseRevision = 4,
)

private fun sampleSecondBook(): BookEntity = sampleBook().copy(
    id = "b-2",
    title = "海港来信",
    author = "沈知",
    intro = "",
    sortOrder = 200,
    revision = 2,
    updatedAt = "2026-12-28T18:10:00Z",
)

private fun sampleVolumes(): List<VolumeEntity> = listOf(
    VolumeEntity(
        id = "v-1",
        bookId = "b-1",
        title = "第一卷 潮声",
        sortOrder = 100,
        revision = 2,
        createdAt = "2026-12-20T09:10:00Z",
        updatedAt = "2026-12-28T20:00:00Z",
        updatedByDeviceId = "android-test",
        deletedAt = null,
        baseRevision = 2,
    ),
    VolumeEntity(
        id = "v-2",
        bookId = "b-1",
        title = "第二卷 归港",
        sortOrder = 200,
        revision = 1,
        createdAt = "2026-12-22T10:00:00Z",
        updatedAt = "2026-12-27T11:00:00Z",
        updatedByDeviceId = "android-test",
        deletedAt = null,
        baseRevision = 1,
    ),
)

private fun chapter(
    id: String,
    title: String,
    content: String = "",
    wordCount: Int = 0,
    bookId: String = "b-1",
    volumeId: String? = "v-1",
    kind: String = "body",
    sortOrder: Int = 100,
): ChapterEntity = ChapterEntity(
    id = id,
    bookId = bookId,
    volumeId = volumeId,
    title = title,
    content = content,
    kind = kind,
    sortOrder = sortOrder,
    wordCount = wordCount,
    revision = 2,
    createdAt = "2026-12-20T09:20:00Z",
    updatedAt = "2026-12-29T21:30:00Z",
    updatedByDeviceId = "android-test",
    deletedAt = null,
    baseRevision = 2,
)

private fun sampleChapters(): List<ChapterEntity> = listOf(
    chapter(
        id = "o-1",
        title = "故事大纲",
        content = "第一幕：海港来信。第二幕：旧友重逢。第三幕：潮声散去。",
        wordCount = 320,
        volumeId = null,
        kind = "outline",
        sortOrder = 100,
    ),
    chapter(
        id = "o-2",
        title = "人物小传",
        content = "沈知：旧书修复师。林雾：海港邮差。",
        wordCount = 180,
        volumeId = null,
        kind = "outline",
        sortOrder = 200,
    ),
    chapter(
        id = "c-1",
        title = "第一章 潮声",
        content = "潮声从窗缝里漫进来，像一封迟到了许多年的信。",
        wordCount = 1280,
        volumeId = "v-1",
        sortOrder = 100,
    ),
    chapter(
        id = "c-2",
        title = "第二章 旧信",
        content = "信封上有盐的味道。",
        wordCount = 1640,
        volumeId = "v-1",
        sortOrder = 200,
    ),
    chapter(
        id = "c-3",
        title = "第三章 归港",
        content = "船笛响了三声。",
        wordCount = 980,
        volumeId = "v-2",
        sortOrder = 100,
    ),
)

private fun sampleSecondBookChapters(): List<ChapterEntity> = listOf(
    chapter(
        id = "b2-c-1",
        title = "第一章 灯塔",
        content = "灯塔亮起。",
        wordCount = 860,
        bookId = "b-2",
        volumeId = "b2-v-1",
        sortOrder = 100,
    ),
)

private fun sampleSnapshots(): List<SnapshotEntity> = listOf(
    SnapshotEntity(
        id = "s-1",
        chapterId = "c-1",
        bookId = "b-1",
        title = "第一章 潮声",
        content = "潮声从窗缝里漫进来……",
        wordCount = 96,
        reason = "manual",
        chapterRevision = 3,
        note = "写完开头三段",
        createdAt = "2026-12-29T21:30:00Z",
        createdByDeviceId = "android-test",
        deletedAt = null,
        baseRevision = 1,
    ),
    SnapshotEntity(
        id = "s-2",
        chapterId = "c-1",
        bookId = "b-1",
        title = "第一章 潮声",
        content = "潮声从窗缝里漫进来……",
        wordCount = 88,
        reason = "auto",
        chapterRevision = 2,
        note = "",
        createdAt = "2026-12-29T21:20:00Z",
        createdByDeviceId = "android-test",
        deletedAt = null,
        baseRevision = 1,
    ),
    SnapshotEntity(
        id = "s-3",
        chapterId = "c-1",
        bookId = "b-1",
        title = "第一章 潮声",
        content = "潮声从窗缝里漫进来……",
        wordCount = 84,
        reason = "beforeFormat",
        chapterRevision = 2,
        note = "",
        createdAt = "2026-12-29T21:10:00Z",
        createdByDeviceId = "android-test",
        deletedAt = null,
        baseRevision = 1,
    ),
    SnapshotEntity(
        id = "s-4",
        chapterId = "c-1",
        bookId = "b-1",
        title = "第一章 潮声",
        content = "潮声从窗缝里漫进来……",
        wordCount = 80,
        reason = "beforeRestore",
        chapterRevision = 1,
        note = "恢复前自动保存",
        createdAt = "2026-12-29T21:00:00Z",
        createdByDeviceId = "android-test",
        deletedAt = null,
        baseRevision = 1,
    ),
)
