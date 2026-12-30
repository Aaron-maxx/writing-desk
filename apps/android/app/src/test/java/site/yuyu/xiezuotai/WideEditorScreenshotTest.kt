package site.yuyu.xiezuotai

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import site.yuyu.xiezuotai.data.AppSettings
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.data.DailyStatEntity
import site.yuyu.xiezuotai.data.DEFAULT_PUNCTUATION
import site.yuyu.xiezuotai.ui.EditorActions
import site.yuyu.xiezuotai.ui.EditorContent
import site.yuyu.xiezuotai.ui.WritingTheme
import java.io.File

/** P1-07：平板/折叠屏展开态（900dp 宽）编辑器分栏截图证据。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h800dp-xhdpi")
class WideEditorScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun wide_editor_shows_chapter_pane() {
        File("build/screenshots").mkdirs()
        val now = "2026-12-30T00:00:00.000Z"
        fun ch(id: String, title: String, content: String, order: Int) = ChapterEntity(
            id = id, bookId = "b-1", volumeId = "v-1", title = title, content = content,
            kind = "body", sortOrder = order, wordCount = content.length, revision = 1,
            createdAt = now, updatedAt = now,
        )
        val current = ch("c-1", "第一章 潮声", "潮声从窗缝里漫进来，像一封迟到了许多年的信。\n\n沈知把灯拨亮了一些。", 100)
        val chapters = listOf(
            current,
            ch("c-2", "第二章 旧信", "信里只有一句话：别回来。", 200),
            ch("c-3", "第三章 归人", "他推开了门。", 300),
        )
        composeRule.setContent {
            WritingTheme(theme = "day", dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    EditorContent(
                        chapter = current,
                        chapters = chapters,
                        settings = AppSettings(
                            dynamicColor = false,
                            punctuation = DEFAULT_PUNCTUATION,
                            names = listOf("沈知"),
                            shortcutVisible = true,
                        ),
                        daily = DailyStatEntity("2026-12-30", 320, 15 * 60_000L, 0L),
                        pending = 0, saved = true, reloadTick = 0, snapshots = emptyList(),
                        sync = SyncUiState(lastResult = "推送 2 / 拉取 2", hasCredentials = true),
                        hasCredentials = true,
                        snackbarHostState = SnackbarHostState(),
                        actions = object : EditorActions {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/screenshots/04_editor_wide_split.png")
    }
}
