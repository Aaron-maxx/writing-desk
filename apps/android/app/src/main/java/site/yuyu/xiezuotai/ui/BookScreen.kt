package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.data.BookEntity
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.data.VolumeEntity

private sealed interface BookDialog {
    data class RenameChapter(val chapter: ChapterEntity) : BookDialog
    data class RenameVolume(val volume: VolumeEntity) : BookDialog
    data class DeleteChapter(val chapter: ChapterEntity) : BookDialog
    data class DeleteVolume(val volume: VolumeEntity) : BookDialog
    data class AddChapter(val volume: VolumeEntity) : BookDialog
    data class MoveChapter(val chapter: ChapterEntity) : BookDialog
    data class EditBook(val book: BookEntity) : BookDialog
    data object AddVolume : BookDialog
    data object AddOutline : BookDialog
    data object Trash : BookDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookScreen(
    vm: AppViewModel,
    bookId: String,
    onOpenChapter: (String) -> Unit,
    onBack: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenConflicts: () -> Unit,
) {
    val books by vm.books.collectAsState()
    val volumes by vm.volumes.collectAsState()
    val chapters by vm.chapters.collectAsState()
    val conflicts by vm.conflicts.collectAsState()
    val scope = rememberCoroutineScope()
    val book = books.firstOrNull { it.id == bookId && it.deletedAt == null }
    var dialog by remember { mutableStateOf<BookDialog?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    if (book == null) {
        Column(Modifier.padding(24.dp)) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("作品不存在或已删除。")
        }
        return
    }

    val aliveVolumes = volumes.filter { it.bookId == bookId && it.deletedAt == null }.sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))
    val aliveChapters = chapters.filter { it.bookId == bookId && it.deletedAt == null }.sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))
    val outlines = aliveChapters.filter { it.kind == "outline" }
    val deletedVolumes = volumes.filter { it.bookId == bookId && it.deletedAt != null }
    val deletedChapters = chapters.filter { it.bookId == bookId && it.deletedAt != null }
    val bodyWords = aliveChapters.filter { it.kind == "body" }.sumOf { it.wordCount }
    val outlineWords = outlines.sumOf { it.wordCount }
    val openConflicts = conflicts.count { it.resolvedAt == null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(book.title, maxLines = 1) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    TextButton(onClick = onOpenExport) { Text("导出") }
                    TextButton(onClick = onOpenConflicts) { Text(if (openConflicts > 0) "冲突($openConflicts)" else "冲突") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SyncBar(vm)
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(book.title, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                            if (book.author.isNotBlank()) Text("笔名：${book.author}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (book.intro.isNotBlank()) Text(book.intro, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                            Text("正文 $bodyWords 字 · 大纲 $outlineWords 字", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                            Row {
                                TextButton(onClick = { dialog = BookDialog.EditBook(book) }) { Text("编辑信息") }
                                TextButton(onClick = { dialog = BookDialog.Trash }) { Text("回收站(${deletedVolumes.size + deletedChapters.size})") }
                            }
                        }
                    }
                }

                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("大纲")
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { dialog = BookDialog.AddOutline }) { Text("＋ 新大纲") }
                    }
                }
                if (outlines.isEmpty()) {
                    item { Text("还没有大纲条目。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(outlines.size, key = { "o-${outlines[it].id}" }) { idx ->
                    ChapterCard(
                        ch = outlines[idx], onOpen = { onOpenChapter(outlines[idx].id) },
                        onUp = { scope.launch { vm.moveChapter(outlines[idx].id, -1) } },
                        onDown = { scope.launch { vm.moveChapter(outlines[idx].id, 1) } },
                        onRename = { dialog = BookDialog.RenameChapter(outlines[idx]) },
                        onMove = null,
                        onDelete = { dialog = BookDialog.DeleteChapter(outlines[idx]) },
                    )
                }

                for (vol in aliveVolumes) {
                    val chs = aliveChapters.filter { it.kind == "body" && it.volumeId == vol.id }
                    item(key = "v-${vol.id}") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(vol.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            Text("${chs.sumOf { it.wordCount }} 字", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(onClick = { scope.launch { vm.moveVolume(vol.id, -1) } }) { Text("卷上移") }
                            TextButton(onClick = { scope.launch { vm.moveVolume(vol.id, 1) } }) { Text("卷下移") }
                            TextButton(onClick = { dialog = BookDialog.RenameVolume(vol) }) { Text("改卷名") }
                            TextButton(onClick = { dialog = BookDialog.DeleteVolume(vol) }) { Text("删卷") }
                            TextButton(onClick = { dialog = BookDialog.AddChapter(vol) }) { Text("＋ 章节") }
                        }
                    }
                    if (chs.isEmpty()) {
                        item { Text("  （本卷还没有章节）", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    items(chs.size, key = { "c-${chs[it].id}" }) { idx ->
                        ChapterCard(
                            ch = chs[idx], onOpen = { onOpenChapter(chs[idx].id) },
                            onUp = { scope.launch { vm.moveChapter(chs[idx].id, -1) } },
                            onDown = { scope.launch { vm.moveChapter(chs[idx].id, 1) } },
                            onRename = { dialog = BookDialog.RenameChapter(chs[idx]) },
                            onMove = { dialog = BookDialog.MoveChapter(chs[idx]) },
                            onDelete = { dialog = BookDialog.DeleteChapter(chs[idx]) },
                        )
                    }
                }

                item {
                    TextButton(onClick = { dialog = BookDialog.AddVolume }) { Text("＋ 新建卷") }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        is BookDialog.EditBook -> BookEditDialog(
            title = "编辑作品信息", initialTitle = d.book.title, initialAuthor = d.book.author, initialIntro = d.book.intro,
            showIntro = true, onDismiss = { dialog = null },
            onConfirm = { t, a, i ->
                dialog = null
                scope.launch { vm.updateBookInfo(d.book.id, t, a, i) }
            },
        )
        BookDialog.AddVolume -> TextInputDialog(
            title = "新建卷", label = "卷名", initial = "第${aliveVolumes.size + 1}卷",
            onDismiss = { dialog = null },
            onConfirm = { name ->
                dialog = null
                scope.launch { vm.createVolume(bookId, name) }
            },
        )
        BookDialog.AddOutline -> TextInputDialog(
            title = "新建大纲", label = "标题", initial = if (outlines.isEmpty()) "故事大纲" else "大纲 ${outlines.size + 1}",
            onDismiss = { dialog = null },
            onConfirm = { title ->
                dialog = null
                scope.launch {
                    val id = vm.createChapter(bookId, null, "outline", title)
                    onOpenChapter(id)
                }
            },
        )
        is BookDialog.AddChapter -> {
            val chs = aliveChapters.filter { it.kind == "body" && it.volumeId == d.volume.id }
            TextInputDialog(
                title = "新建章节", label = "章节标题", initial = "第${chs.size + 1}章 未命名",
                onDismiss = { dialog = null },
                onConfirm = { title ->
                    dialog = null
                    scope.launch {
                        val id = vm.createChapter(bookId, d.volume.id, "body", title)
                        onOpenChapter(id)
                    }
                },
            )
        }
        is BookDialog.RenameChapter -> TextInputDialog(
            title = "重命名", label = "标题", initial = d.chapter.title, onDismiss = { dialog = null },
            onConfirm = { title ->
                dialog = null
                scope.launch { vm.renameChapter(d.chapter.id, title) }
            },
        )
        is BookDialog.RenameVolume -> TextInputDialog(
            title = "改卷名", label = "卷名", initial = d.volume.title, onDismiss = { dialog = null },
            onConfirm = { title ->
                dialog = null
                scope.launch { vm.renameVolume(d.volume.id, title) }
            },
        )
        is BookDialog.DeleteChapter -> ConfirmDialog(
            title = "删除章节", message = "删除「${d.chapter.title.ifBlank { "未命名" }}」？将进入回收站，可恢复。",
            confirmLabel = "删除", onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                scope.launch { vm.deleteChapter(d.chapter.id) }
            },
        )
        is BookDialog.DeleteVolume -> ConfirmDialog(
            title = "删除卷", message = "删除「${d.volume.title}」及其中章节？都会进入回收站，可恢复。",
            confirmLabel = "删除", onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                scope.launch { vm.deleteVolume(d.volume.id) }
            },
        )
        is BookDialog.MoveChapter -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("移动到卷") },
            text = {
                Column {
                    if (aliveVolumes.isEmpty()) Text("还没有其他卷。")
                    aliveVolumes.forEach { v ->
                        TextButton(onClick = {
                            dialog = null
                            scope.launch { vm.moveChapterToVolume(d.chapter.id, v.id) }
                        }) { Text("→ ${v.title}") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("关闭") } },
        )
        BookDialog.Trash -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("回收站 · ${book.title}") },
            text = {
                Column {
                    if (deletedVolumes.isEmpty() && deletedChapters.isEmpty()) Text("回收站是空的。")
                    deletedVolumes.forEach { v ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("卷：${v.title}", modifier = Modifier.weight(1f), fontSize = 14.sp)
                            TextButton(onClick = { scope.launch { vm.restoreVolume(v.id) } }) { Text("恢复") }
                        }
                    }
                    deletedChapters.forEach { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${if (c.kind == "outline") "纲" else "章"}：${c.title.ifBlank { "未命名" }}", modifier = Modifier.weight(1f), fontSize = 14.sp)
                            TextButton(onClick = {
                                scope.launch {
                                    val ok = vm.restoreChapter(c.id)
                                    if (!ok) message = "请先恢复所属卷，再恢复章节。"
                                }
                            }) { Text("恢复") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("关闭") } },
        )
    }

    message?.let { MessageDialog(title = "提示", message = it, onDismiss = { message = null }) }
}

@Composable
private fun ChapterCard(
    ch: ChapterEntity,
    onOpen: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRename: () -> Unit,
    onMove: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().clickable { onOpen() }, verticalAlignment = Alignment.CenterVertically) {
                Text(ch.title.ifBlank { "未命名" }, modifier = Modifier.weight(1f), fontSize = 15.sp)
                Text("${ch.wordCount} 字", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick = onUp) { Text("上移") }
                TextButton(onClick = onDown) { Text("下移") }
                TextButton(onClick = onRename) { Text("改名") }
                if (onMove != null) TextButton(onClick = onMove) { Text("换卷") }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}
