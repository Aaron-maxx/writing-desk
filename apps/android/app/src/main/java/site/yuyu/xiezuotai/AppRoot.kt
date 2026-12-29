package site.yuyu.xiezuotai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import site.yuyu.xiezuotai.ui.BookScreen
import site.yuyu.xiezuotai.ui.BookshelfScreen
import site.yuyu.xiezuotai.ui.ConflictsScreen
import site.yuyu.xiezuotai.ui.EditorScreen
import site.yuyu.xiezuotai.ui.ExportBackupScreen
import site.yuyu.xiezuotai.ui.SettingsScreen
import site.yuyu.xiezuotai.ui.WritingTheme

sealed interface Screen {
    data object Shelf : Screen
    data class Book(val bookId: String) : Screen
    data class Editor(val chapterId: String) : Screen
    data object Settings : Screen
    data object Conflicts : Screen
    data class Export(val bookId: String) : Screen
}

@Composable
fun AppRoot(vm: AppViewModel) {
    val settings by vm.settings.collectAsState()
    val ready by vm.ready.collectAsState()
    val stack = remember { mutableStateListOf<Screen>(Screen.Shelf) }
    var initialDone by remember { mutableStateOf(false) }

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

    WritingTheme(settings.theme) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (!ready || !initialDone) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("加载中…") }
                return@Surface
            }
            BackHandler(enabled = stack.size > 1) {
                vm.flushEditorAsync()
                stack.removeAt(stack.lastIndex)
            }
            when (val screen = stack.last()) {
                Screen.Shelf -> BookshelfScreen(
                    vm = vm,
                    onOpenBook = { stack.add(Screen.Book(it)) },
                    onOpenSettings = { stack.add(Screen.Settings) },
                    onOpenConflicts = { stack.add(Screen.Conflicts) },
                )
                is Screen.Book -> BookScreen(
                    vm = vm, bookId = screen.bookId,
                    onOpenChapter = { stack.add(Screen.Editor(it)) },
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                    onOpenExport = { stack.add(Screen.Export(screen.bookId)) },
                    onOpenConflicts = { stack.add(Screen.Conflicts) },
                )
                is Screen.Editor -> EditorScreen(
                    vm = vm, chapterId = screen.chapterId,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                    onOpenSettings = { stack.add(Screen.Settings) },
                )
                Screen.Settings -> SettingsScreen(
                    vm = vm,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )
                Screen.Conflicts -> ConflictsScreen(
                    vm = vm,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )
                is Screen.Export -> ExportBackupScreen(
                    vm = vm, bookId = screen.bookId,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )
            }
        }
    }
}
