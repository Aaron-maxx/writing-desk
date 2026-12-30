@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.SyncUiState
import site.yuyu.xiezuotai.data.BookEntity
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.domain.formatDateTime

@Composable
fun BookshelfScreen(
    vm: AppViewModel,
    messenger: Messenger,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenConflicts: () -> Unit,
    onOpenStats: () -> Unit = {},
    onOpenTxtImport: () -> Unit = {},
) {
    val books by vm.books.collectAsState()
    val chapters by vm.chapters.collectAsState()
    val conflicts by vm.conflicts.collectAsState()
    val sync by vm.syncState.collectAsState()
    val pending by vm.pendingCount.collectAsState()
    val hasCreds by vm.hasCredentials.collectAsState()
    val scope = rememberCoroutineScope()
    val alive = books.filter { it.deletedAt == null }
    val deleted = books.filter { it.deletedAt != null }
    var showNew by remember { mutableStateOf(false) }
    var editingBook by remember { mutableStateOf<BookEntity?>(null) }
    var confirmDelete by remember { mutableStateOf<BookEntity?>(null) }
    var showTrash by remember { mutableStateOf(false) }

    BookshelfContent(
        books = alive,
        chapters = chapters,
        openConflicts = conflicts.count { it.resolvedAt == null },
        deletedCount = deleted.size,
        sync = sync,
        pending = pending,
        hasCredentials = hasCreds,
        snackbarHostState = messenger.hostState,
        onOpenBook = onOpenBook,
        onOpenSettings = { vm.flushEditorAsync(); onOpenSettings() },
        onOpenConflicts = onOpenConflicts,
        onOpenStats = onOpenStats,
        onOpenTxtImport = onOpenTxtImport,
        onSync = { vm.syncNow(manual = true) },
        onNewBook = { showNew = true },
        onEditBook = { editingBook = it },
        onDeleteBook = { confirmDelete = it },
        onShowTrash = { showTrash = true },
    )

    if (showNew) {
        BookEditSheet(
            title = "新建作品",
            initialTitle = "",
            initialAuthor = "",
            initialIntro = "",
            showIntro = false,
            onDismiss = { showNew = false },
            onConfirm = { title, author, _ ->
                showNew = false
                scope.launch { onOpenBook(vm.createBook(title, author)) }
            },
        )
    }
    editingBook?.let { b ->
        BookEditSheet(
            title = "编辑作品信息",
            initialTitle = b.title,
            initialAuthor = b.author,
            initialIntro = b.intro,
            showIntro = true,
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
                scope.launch {
                    vm.deleteBook(b.id)
                    messenger.show("「${b.title}」已移入回收站", actionLabel = "撤销") {
                        scope.launch { vm.restoreBook(b.id) }
                    }
                }
            },
        )
    }
    if (showTrash) {
        TrashBooksSheet(
            books = deleted,
            onDismiss = { showTrash = false },
            onRestore = { b ->
                scope.launch {
                    vm.restoreBook(b.id)
                    messenger.show("已恢复「${b.title}」")
                }
            },
        )
    }
}

/**
 * 纯展示书架（测试/截图使用）：不依赖 ViewModel、Room 或网络。
 */
@Composable
fun BookshelfContent(
    books: List<BookEntity>,
    chapters: List<ChapterEntity>,
    openConflicts: Int,
    deletedCount: Int,
    sync: SyncUiState,
    pending: Int,
    hasCredentials: Boolean,
    snackbarHostState: SnackbarHostState,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenConflicts: () -> Unit,
    onOpenStats: () -> Unit = {},
    onOpenTxtImport: () -> Unit = {},
    onSync: () -> Unit,
    onNewBook: () -> Unit,
    onEditBook: (BookEntity) -> Unit,
    onDeleteBook: (BookEntity) -> Unit,
    onShowTrash: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("写作台", style = MaterialTheme.typography.headlineMedium) },
                actions = {
                    IconButton(onClick = onOpenStats) {
                        Icon(Icons.Filled.BarChart, contentDescription = "写作统计")
                    }
                    IconButton(onClick = onOpenTxtImport) {
                        Icon(Icons.Filled.UploadFile, contentDescription = "导入 TXT")
                    }
                    IconButton(onClick = onOpenConflicts) {
                        BadgedBox(
                            badge = {
                                if (openConflicts > 0) Badge { Text(openConflicts.toString()) }
                            },
                        ) {
                            Icon(Icons.Filled.SyncProblem, contentDescription = "同步冲突")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "设置")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewBook,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("新建作品") },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.large,
            )
        },
        snackbarHost = { WritingSnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SyncStatusBar(sync = sync, pending = pending, hasCredentials = hasCredentials, onSync = onSync)
            PullToRefreshBox(
                isRefreshing = sync.busy,
                onRefresh = onSync,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Top),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (books.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.AutoMirrored.Filled.MenuBook,
                                title = "书架还是空的",
                                message = "点右下角「新建作品」开始写。要同步网页版，先在设置里填站点账号密码。",
                                actionLabel = "打开设置",
                                actionIcon = Icons.Filled.Settings,
                                onAction = onOpenSettings,
                            )
                        }
                    }
                    items(books, key = { it.id }) { b ->
                        val words = chapters
                            .filter { it.bookId == b.id && it.kind == "body" && it.deletedAt == null }
                            .sumOf { it.wordCount }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = entered,
                            enter = fadeIn(animationSpec = effects) + scaleIn(animationSpec = spatial, initialScale = 0.96f),
                        ) {
                            BookCard(
                                book = b,
                                words = words,
                                onClick = { onOpenBook(b.id) },
                                onEdit = { onEditBook(b) },
                                onDelete = { onDeleteBook(b) },
                            )
                        }
                    }
                    if (deletedCount > 0) {
                        item(key = "trash") {
                            TextButton(onClick = onShowTrash, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("回收站（$deletedCount 部作品）")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookCard(
    book: BookEntity,
    words: Int,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale by rememberPressScale(interactionSource)
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Icon(
                    Icons.Filled.AutoStories,
                    contentDescription = null,
                    modifier = Modifier.padding(10.dp).size(24.dp),
                )
            }
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = book.title.ifBlank { "未命名作品" },
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "$words 字",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (book.author.isNotBlank()) {
                    Spacer(Modifier.size(2.dp))
                    Text(
                        text = "笔名 ${book.author}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.size(4.dp))
                Text(
                    text = "更新 ${formatDateTime(book.updatedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = onEdit) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "编辑作品信息",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = "删除作品",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BookEditSheet(
    title: String,
    initialTitle: String,
    initialAuthor: String,
    initialIntro: String,
    showIntro: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var t by remember { mutableStateOf(initialTitle) }
    var a by remember { mutableStateOf(initialAuthor) }
    var intro by remember { mutableStateOf(initialIntro) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .imePadding(),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.size(16.dp))
            OutlinedTextField(
                value = t,
                onValueChange = { t = it },
                label = { Text("书名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.size(12.dp))
            OutlinedTextField(
                value = a,
                onValueChange = { a = it },
                label = { Text("笔名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (showIntro) {
                Spacer(Modifier.size(12.dp))
                OutlinedTextField(
                    value = intro,
                    onValueChange = { intro = it },
                    label = { Text("简介") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.size(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.size(8.dp))
                Button(onClick = { onConfirm(t, a, intro) }) { Text("保存") }
            }
        }
    }
}

@Composable
private fun TrashBooksSheet(
    books: List<BookEntity>,
    onDismiss: () -> Unit,
    onRestore: (BookEntity) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("回收站 · 作品", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.size(12.dp))
            if (books.isEmpty()) {
                Text(
                    "回收站是空的。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(books, key = { it.id }) { b ->
                        ListItem(
                            headlineContent = { Text(b.title.ifBlank { "未命名作品" }) },
                            supportingContent = { Text("更新 ${formatDateTime(b.updatedAt)}") },
                            trailingContent = {
                                TextButton(onClick = { onRestore(b) }) { Text("恢复") }
                            },
                            colors = androidx.compose.material3.ListItemDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        )
                    }
                }
            }
            Spacer(Modifier.size(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    }
}
