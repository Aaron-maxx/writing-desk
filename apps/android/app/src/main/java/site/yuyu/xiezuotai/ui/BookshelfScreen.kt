package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import site.yuyu.xiezuotai.domain.formatDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    vm: AppViewModel,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenConflicts: () -> Unit,
) {
    val books by vm.books.collectAsState()
    val chapters by vm.chapters.collectAsState()
    val conflicts by vm.conflicts.collectAsState()
    val scope = rememberCoroutineScope()
    val alive = books.filter { it.deletedAt == null }
    val deletedBooks = books.filter { it.deletedAt != null }
    val openConflicts = conflicts.count { it.resolvedAt == null }
    var showNew by remember { mutableStateOf(false) }
    var editingBook by remember { mutableStateOf<BookEntity?>(null) }
    var confirmDelete by remember { mutableStateOf<BookEntity?>(null) }
    var showTrash by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("写作台") },
                actions = {
                    TextButton(onClick = onOpenConflicts) {
                        Text(if (openConflicts > 0) "冲突 ($openConflicts)" else "冲突")
                    }
                    TextButton(onClick = { vm.flushEditorAsync(); onOpenSettings() }) { Text("设置") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showNew = true }) { Text("＋") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SyncBar(vm)
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (alive.isEmpty()) {
                    item {
                        Text(
                            "还没有作品。点右下角「＋」新建；要同步网页版，先到设置里填写站点账号密码后同步。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(alive, key = { it.id }) { b ->
                    val words = chapters.filter { it.bookId == b.id && it.kind == "body" && it.deletedAt == null }.sumOf { it.wordCount }
                    Card(modifier = Modifier.fillMaxWidth().clickable { onOpenBook(b.id) }) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(b.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                                Text("$words 字", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            }
                            if (b.author.isNotBlank()) Text("笔名：${b.author}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("更新：${formatDateTime(b.updatedAt)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { editingBook = b }) { Text("编辑") }
                                TextButton(onClick = { confirmDelete = b }) { Text("删除") }
                            }
                        }
                    }
                }
                if (deletedBooks.isNotEmpty()) {
                    item {
                        TextButton(onClick = { showTrash = true }) { Text("回收站（${deletedBooks.size} 本书）") }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    if (showNew) {
        BookEditDialog(
            title = "新建作品", initialTitle = "", initialAuthor = "", initialIntro = "", showIntro = false,
            onDismiss = { showNew = false },
            onConfirm = { title, author, _ ->
                showNew = false
                scope.launch { onOpenBook(vm.createBook(title, author)) }
            },
        )
    }
    editingBook?.let { b ->
        BookEditDialog(
            title = "编辑作品信息", initialTitle = b.title, initialAuthor = b.author, initialIntro = b.intro, showIntro = true,
            onDismiss = { editingBook = null },
            onConfirm = { title, author, intro ->
                editingBook = null
                scope.launch { vm.updateBookInfo(b.id, title, author, intro) }
            },
        )
    }
    confirmDelete?.let { b ->
        ConfirmDialog(
            title = "删除作品",
            message = "删除「${b.title}」？作品、卷、章节会进入回收站，可恢复；不会立刻丢字。",
            confirmLabel = "删除",
            onDismiss = { confirmDelete = null },
            onConfirm = {
                confirmDelete = null
                scope.launch { vm.deleteBook(b.id) }
            },
        )
    }
    if (showTrash) {
        AlertDialog(
            onDismissRequest = { showTrash = false },
            title = { Text("回收站 · 作品") },
            text = {
                Column {
                    if (deletedBooks.isEmpty()) Text("回收站是空的。")
                    deletedBooks.forEach { b ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(b.title, modifier = Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { vm.restoreBook(b.id) } }) { Text("恢复") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTrash = false }) { Text("关闭") } },
        )
    }
}

@Composable
fun BookEditDialog(
    title: String,
    initialTitle: String,
    initialAuthor: String,
    initialIntro: String,
    showIntro: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String) -> Unit,
) {
    var t by remember { mutableStateOf(initialTitle) }
    var a by remember { mutableStateOf(initialAuthor) }
    var intro by remember { mutableStateOf(initialIntro) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(value = t, onValueChange = { t = it }, label = { Text("书名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = a, onValueChange = { a = it }, label = { Text("笔名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (showIntro) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = intro, onValueChange = { intro = it }, label = { Text("简介") }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(t, a, intro) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
