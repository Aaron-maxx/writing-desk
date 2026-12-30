package site.yuyu.xiezuotai

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CancellationException
import site.yuyu.xiezuotai.ui.BookScreen
import site.yuyu.xiezuotai.ui.BookshelfScreen
import site.yuyu.xiezuotai.ui.CharactersScreen
import site.yuyu.xiezuotai.ui.ConflictsScreen
import site.yuyu.xiezuotai.ui.EditorScreen
import site.yuyu.xiezuotai.ui.ExportBackupScreen
import site.yuyu.xiezuotai.ui.SearchReplaceScreen
import site.yuyu.xiezuotai.ui.SettingsScreen
import site.yuyu.xiezuotai.ui.StatsScreen
import site.yuyu.xiezuotai.ui.TxtImportScreen
import site.yuyu.xiezuotai.ui.WritingLoadingScreen
import site.yuyu.xiezuotai.ui.WritingTheme
import site.yuyu.xiezuotai.ui.rememberMessenger
import site.yuyu.xiezuotai.ui.sharedAxisTransition

sealed interface Screen {
    data object Shelf : Screen
    data class Book(val bookId: String) : Screen
    data class Editor(val chapterId: String) : Screen
    data object Settings : Screen
    data object Conflicts : Screen
    data class Export(val bookId: String) : Screen
    data object Stats : Screen
    data object TxtImport : Screen
    data class Search(val bookId: String) : Screen
    data class Characters(val bookId: String) : Screen
}

@Composable
fun AppRoot(vm: AppViewModel) {
    val settings by vm.settings.collectAsState()
    val ready by vm.ready.collectAsState()
    val stack = remember { mutableStateListOf<Screen>(Screen.Shelf) }
    var initialDone by remember { mutableStateOf(false) }
    var direction by remember { mutableIntStateOf(1) }
    var backProgress by remember { mutableFloatStateOf(0f) }
    val messenger = rememberMessenger()
    val view = LocalView.current
    val activity = LocalActivity.current
    val dark = settings.theme == "night"
    SideEffect {
        if (activity != null) {
            val controller = WindowCompat.getInsetsController(activity.window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    LaunchedEffect(Unit) {
        val pos = vm.initialPosition()
        stack.clear()
        stack.add(Screen.Shelf)
        if (pos.bookId != null) {
            stack.add(Screen.Book(pos.bookId))
            if (pos.chapterId != null) stack.add(Screen.Editor(pos.chapterId))
        }
        initialDone = true
    }

    WritingTheme(theme = settings.theme, dynamicColor = settings.dynamicColor) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (!ready || !initialDone) {
                WritingLoadingScreen()
                return@Surface
            }

            fun push(screen: Screen) {
                direction = 1
                stack.add(screen)
            }

            fun pop() {
                if (stack.size > 1) {
                    direction = -1
                    vm.flushEditorAsync()
                    stack.removeAt(stack.lastIndex)
                }
            }

            PredictiveBackHandler(enabled = stack.size > 1) { events ->
                try {
                    events.collect { event ->
                        backProgress = event.progress
                    }
                    backProgress = 0f
                    pop()
                } catch (e: CancellationException) {
                    backProgress = 0f
                    throw e
                }
            }

            val motionScheme = MaterialTheme.motionScheme
            AnimatedContent(
                targetState = stack.last(),
                transitionSpec = { sharedAxisTransition(forward = direction >= 0, motionScheme = motionScheme) },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val p = backProgress
                    scaleX = 1f - 0.05f * p
                    scaleY = 1f - 0.05f * p
                    alpha = 1f - 0.2f * p
                },
                label = "screen",
            ) { screen ->
                when (screen) {
                    Screen.Shelf -> BookshelfScreen(
                        vm = vm,
                        messenger = messenger,
                        onOpenBook = { push(Screen.Book(it)) },
                        onOpenSettings = { push(Screen.Settings) },
                        onOpenConflicts = { push(Screen.Conflicts) },
                        onOpenStats = { push(Screen.Stats) },
                        onOpenTxtImport = { push(Screen.TxtImport) },
                    )
                    is Screen.Book -> BookScreen(
                        vm = vm,
                        messenger = messenger,
                        bookId = screen.bookId,
                        onOpenChapter = { push(Screen.Editor(it)) },
                        onBack = { pop() },
                        onOpenExport = { push(Screen.Export(screen.bookId)) },
                        onOpenConflicts = { push(Screen.Conflicts) },
                        onOpenSearch = { push(Screen.Search(screen.bookId)) },
                        onOpenCharacters = { push(Screen.Characters(screen.bookId)) },
                    )
                    is Screen.Editor -> EditorScreen(
                        vm = vm,
                        messenger = messenger,
                        chapterId = screen.chapterId,
                        onBack = { pop() },
                        onOpenSettings = { push(Screen.Settings) },
                        onOpenChapter = { push(Screen.Editor(it)) },
                    )
                    Screen.Settings -> SettingsScreen(
                        vm = vm,
                        messenger = messenger,
                        onBack = { pop() },
                    )
                    Screen.Conflicts -> ConflictsScreen(
                        vm = vm,
                        messenger = messenger,
                        onBack = { pop() },
                        onOpenSettings = { push(Screen.Settings) },
                    )
                    is Screen.Export -> ExportBackupScreen(
                        vm = vm,
                        messenger = messenger,
                        bookId = screen.bookId,
                        onBack = { pop() },
                    )
                    Screen.Stats -> StatsScreen(
                        vm = vm,
                        messenger = messenger,
                        onBack = { pop() },
                    )
                    Screen.TxtImport -> TxtImportScreen(
                        vm = vm,
                        messenger = messenger,
                        onBack = { pop() },
                        onImported = { bookId ->
                            stack.removeAt(stack.lastIndex)
                            push(Screen.Book(bookId))
                        },
                    )
                    is Screen.Search -> SearchReplaceScreen(
                        vm = vm,
                        messenger = messenger,
                        bookId = screen.bookId,
                        onBack = { pop() },
                        onOpenChapter = { push(Screen.Editor(it)) },
                    )
                    is Screen.Characters -> CharactersScreen(
                        vm = vm,
                        messenger = messenger,
                        bookId = screen.bookId,
                        onBack = { pop() },
                    )
                }
            }
        }
    }
}
