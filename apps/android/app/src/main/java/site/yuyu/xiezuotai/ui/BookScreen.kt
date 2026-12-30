@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.SyncUiState
import site.yuyu.xiezuotai.data.BookEntity
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.data.VolumeEntity
import site.yuyu.xiezuotai.data.parseAllChapterMeta
import site.yuyu.xiezuotai.data.parseBookCharacters
import site.yuyu.xiezuotai.domain.ChapterMeta

private sealed interface BookDialog {
    data class RenameChapter(val chapter: ChapterEntity) : BookDialog
    data class RenameVolume(val volume: VolumeEntity) : BookDialog
    data class DeleteChapter(val chapter: ChapterEntity) : BookDialog
    data class DeleteVolume(val volume: VolumeEntity) : BookDialog
    data class AddChapter(val volume: VolumeEntity) : BookDialog
    data class MoveChapter(val chapter: ChapterEntity) : BookDialog
    data class EditBook(val book: BookEntity) : BookDialog
    data class EditChapterMeta(val chapter: ChapterEntity) : BookDialog
    data object AddVolume : BookDialog
    data object AddOutline : BookDialog
    data object Trash : BookDialog
}

/**
 * 书籍详情页回调集合：界面只依赖这些回调，便于截图测试用假数据渲染。
 */
data class BookCallbacks(
    val onOpenChapter: (String) -> Unit = {},
    val onBack: () -> Unit = {},
    val onOpenExport: () -> Unit = {},
    val onOpenConflicts: () -> Unit = {},
    val onSync: () -> Unit = {},
    val onEditBook: () -> Unit = {},
    val onShowTrash: () -> Unit = {},
    val onAddOutline: () -> Unit = {},
    val onAddVolume: () -> Unit = {},
    val onAddChapter: (VolumeEntity) -> Unit = {},
    val onRenameChapter: (ChapterEntity) -> Unit = {},
    val onRenameVolume: (VolumeEntity) -> Unit = {},
    val onDeleteChapter: (ChapterEntity) -> Unit = {},
    val onDeleteVolume: (VolumeEntity) -> Unit = {},
    val onMoveChapter: (ChapterEntity, Int) -> Unit = { _, _ -> },
    val onMoveChapterToVolume: (ChapterEntity) -> Unit = {},
    val onMoveVolume: (VolumeEntity, Int) -> Unit = { _, _ -> },
    val onOpenSearch: () -> Unit = {},
    val onOpenCharacters: () -> Unit = {},
    val onEditChapterMeta: (ChapterEntity) -> Unit = {},
)

@Composable
fun BookScreen(
    vm: AppViewModel,
    messenger: Messenger,
    bookId: String,
    onOpenChapter: (String) -> Unit,
    onBack: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenConflicts: () -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenCharacters: () -> Unit = {},
) {
    val books by vm.books.collectAsState()
    val volumes by vm.volumes.collectAsState()
    val chapters by vm.chapters.collectAsState()
    val conflicts by vm.conflicts.collectAsState()
    val sync by vm.syncState.collectAsState()
    val pending by vm.pendingCount.collectAsState()
    val hasCreds by vm.hasCredentials.collectAsState()
    val settingRows by vm.settingRows.collectAsState()
    val scope = rememberCoroutineScope()
    val book = books.firstOrNull { it.id == bookId && it.deletedAt == null }
    var dialog by remember { mutableStateOf<BookDialog?>(null) }

    if (book == null) {
        MissingBookScreen(onBack = onBack)
        return
    }

    val aliveVolumes = volumes.filter { it.bookId == bookId && it.deletedAt == null }
        .sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))
    val aliveChapters = chapters.filter { it.bookId == bookId && it.deletedAt == null }
        .sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))
    val deletedVolumes = volumes.filter { it.bookId == bookId && it.deletedAt != null }
    val deletedChapters = chapters.filter { it.bookId == bookId && it.deletedAt != null }
    val chapterMeta = remember(settingRows) { parseAllChapterMeta(settingRows) }
    val characters = remember(settingRows, bookId) { parseBookCharacters(settingRows, bookId) }

    BookContent(
        book = book,
        volumes = aliveVolumes,
        chapters = aliveChapters,
        deletedCount = deletedVolumes.size + deletedChapters.size,
        openConflicts = conflicts.count { it.resolvedAt == null },
        sync = sync,
        pending = pending,
        hasCredentials = hasCreds,
        snackbarHostState = messenger.hostState,
        callbacks = BookCallbacks(
            onOpenChapter = onOpenChapter,
            onBack = { vm.flushEditorAsync(); onBack() },
            onOpenExport = onOpenExport,
            onOpenConflicts = onOpenConflicts,
            onSync = { vm.syncNow(manual = true) },
            onEditBook = { dialog = BookDialog.EditBook(book) },
            onShowTrash = { dialog = BookDialog.Trash },
            onAddOutline = { dialog = BookDialog.AddOutline },
            onAddVolume = { dialog = BookDialog.AddVolume },
            onAddChapter = { dialog = BookDialog.AddChapter(it) },
            onRenameChapter = { dialog = BookDialog.RenameChapter(it) },
            onRenameVolume = { dialog = BookDialog.RenameVolume(it) },
            onDeleteChapter = { dialog = BookDialog.DeleteChapter(it) },
            onDeleteVolume = { dialog = BookDialog.DeleteVolume(it) },
            onMoveChapter = { ch, dir -> scope.launch { vm.moveChapter(ch.id, dir) } },
            onMoveChapterToVolume = { dialog = BookDialog.MoveChapter(it) },
            onMoveVolume = { v, dir -> scope.launch { vm.moveVolume(v.id, dir) } },
            onOpenSearch = onOpenSearch,
            onOpenCharacters = onOpenCharacters,
            onEditChapterMeta = { dialog = BookDialog.EditChapterMeta(it) },
        ),
        chapterMeta = chapterMeta,
        characterCount = characters.size,
    )

    when (val d = dialog) {
        null -> Unit
        is BookDialog.EditBook -> BookEditSheet(
            title = "编辑作品信息",
            initialTitle = d.book.title,
            initialAuthor = d.book.author,
            initialIntro = d.book.intro,
            showIntro = true,
            onDismiss = { dialog = null },
            onConfirm = { t, a, i ->
                dialog = null
                scope.launch { vm.updateBookInfo(d.book.id, t, a, i) }
            },
        )
        is BookDialog.EditChapterMeta -> ChapterMetaDialog(
            chapterTitle = d.chapter.title.ifBlank { "未命名" },
            initial = chapterMeta[d.chapter.id] ?: ChapterMeta(),
            onDismiss = { dialog = null },
            onSave = { meta ->
                dialog = null
                scope.launch {
                    vm.updateSetting(
                        "chapter.meta.${d.chapter.id}",
                        JSONObject().put("note", meta.note).put("tags", JSONArray(meta.tags)),
                    )
                    messenger.show("章节备注与标签已保存并同步。")
                }
            },
        )
        BookDialog.AddVolume -> TextInputDialog(
            title = "新建卷",
            label = "卷名",
            initial = "第${aliveVolumes.size + 1}卷",
            onDismiss = { dialog = null },
            onConfirm = { name ->
                dialog = null
                scope.launch { vm.createVolume(bookId, name) }
            },
        )
        BookDialog.AddOutline -> TextInputDialog(
            title = "新建大纲",
            label = "标题",
            initial = if (aliveChapters.none { it.kind == "outline" }) "故事大纲" else "大纲 ${aliveChapters.count { it.kind == "outline" } + 1}",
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
                title = "新建章节",
                label = "章节标题",
                initial = "第${chs.size + 1}章 未命名",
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
            title = "重命名",
            label = "标题",
            initial = d.chapter.title,
            onDismiss = { dialog = null },
            onConfirm = { title ->
                dialog = null
                scope.launch { vm.renameChapter(d.chapter.id, title) }
            },
        )
        is BookDialog.RenameVolume -> TextInputDialog(
            title = "改卷名",
            label = "卷名",
            initial = d.volume.title,
            onDismiss = { dialog = null },
            onConfirm = { title ->
                dialog = null
                scope.launch { vm.renameVolume(d.volume.id, title) }
            },
        )
        is BookDialog.DeleteChapter -> ConfirmDialog(
            title = "删除章节",
            message = "删除「${d.chapter.title.ifBlank { "未命名" }}」？将进入回收站，可恢复。",
            confirmLabel = "删除",
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                scope.launch {
                    vm.deleteChapter(d.chapter.id)
                    if (d.chapter.baseRevision > 0) {
                        messenger.show("已移入回收站", actionLabel = "撤销") {
                            scope.launch {
                                val ok = vm.restoreChapter(d.chapter.id)
                                if (!ok) messenger.show("请先恢复所属卷，再恢复章节。")
                            }
                        }
                    }
                }
            },
        )
        is BookDialog.DeleteVolume -> ConfirmDialog(
            title = "删除卷",
            message = "删除「${d.volume.title}」及其中章节？都会进入回收站，可恢复。",
            confirmLabel = "删除",
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                scope.launch {
                    vm.deleteVolume(d.volume.id)
                    if (d.volume.baseRevision > 0) {
                        messenger.show("卷和其中章节已移入回收站", actionLabel = "撤销") {
                            scope.launch { vm.restoreVolume(d.volume.id) }
                        }
                    }
                }
            },
        )
        is BookDialog.MoveChapter -> MoveChapterSheet(
            volumes = aliveVolumes,
            onDismiss = { dialog = null },
            onSelect = { vol ->
                dialog = null
                scope.launch { vm.moveChapterToVolume(d.chapter.id, vol.id) }
            },
        )
        BookDialog.Trash -> TrashBookSheet(
            deletedVolumes = deletedVolumes,
            deletedChapters = deletedChapters,
            onDismiss = { dialog = null },
            onRestoreVolume = { v ->
                scope.launch {
                    vm.restoreVolume(v.id)
                    messenger.show("已恢复卷「${v.title}」")
                }
            },
            onRestoreChapter = { c ->
                scope.launch {
                    val ok = vm.restoreChapter(c.id)
                    if (ok) messenger.show("已恢复「${c.title.ifBlank { "未命名" }}」")
                    else messenger.show("请先恢复所属卷，再恢复章节。")
                }
            },
        )
    }
}

@Composable
private fun MissingBookScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            MediumTopAppBar(
                title = { Text("作品") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = Icons.Filled.FolderOpen,
                title = "作品不存在或已删除",
                message = "它可能已被删除，或者还没有同步到本机。",
                actionLabel = "返回",
                onAction = onBack,
            )
        }
    }
}

/**
 * 纯展示的书籍详情：卷、章、大纲。用于页面渲染与截图测试。
 */
@Composable
fun BookContent(
    book: BookEntity,
    volumes: List<VolumeEntity>,
    chapters: List<ChapterEntity>,
    deletedCount: Int,
    openConflicts: Int,
    sync: SyncUiState,
    pending: Int,
    hasCredentials: Boolean,
    snackbarHostState: SnackbarHostState,
    callbacks: BookCallbacks,
    chapterMeta: Map<String, ChapterMeta> = emptyMap(),
    characterCount: Int = 0,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val outlines = chapters.filter { it.kind == "outline" }
    val bodyWords = chapters.filter { it.kind == "body" }.sumOf { it.wordCount }
    val outlineWords = outlines.sumOf { it.wordCount }
    var outlineExpanded by rememberSaveable { mutableStateOf(true) }
    var collapsedVolumes by remember { mutableStateOf(setOf<String>()) }

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = { Text(book.title.ifBlank { "未命名作品" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = callbacks.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = callbacks.onOpenExport) {
                        Icon(Icons.Filled.FileDownload, contentDescription = "导出与备份")
                    }
                    IconButton(onClick = callbacks.onOpenConflicts) {
                        BadgedBox(badge = { if (openConflicts > 0) Badge { Text(openConflicts.toString()) } }) {
                            Icon(Icons.Filled.SyncProblem, contentDescription = "同步冲突")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { WritingSnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SyncStatusBar(sync = sync, pending = pending, hasCredentials = hasCredentials, onSync = callbacks.onSync)
            PullToRefreshBox(
                isRefreshing = sync.busy,
                onRefresh = callbacks.onSync,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "header") {
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(20.dp)) {
                                Text(book.title.ifBlank { "未命名作品" }, style = MaterialTheme.typography.headlineSmall)
                                if (book.author.isNotBlank()) {
                                    Spacer(Modifier.size(4.dp))
                                    Text(
                                        "笔名 ${book.author}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (book.intro.isNotBlank()) {
                                    Spacer(Modifier.size(8.dp))
                                    Text(
                                        book.intro,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.size(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    StatChip(label = "正文", value = "$bodyWords 字", modifier = Modifier.weight(1f))
                                    StatChip(label = "大纲", value = "$outlineWords 字", modifier = Modifier.weight(1f))
                                }
                                Spacer(Modifier.size(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = callbacks.onEditBook, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.size(8.dp))
                                        Text("编辑信息")
                                    }
                                    OutlinedButton(onClick = callbacks.onShowTrash, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.size(8.dp))
                                        Text("回收站 $deletedCount")
                                    }
                                }
                                Spacer(Modifier.size(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = callbacks.onOpenCharacters, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.size(8.dp))
                                        Text("角色卡 $characterCount")
                                    }
                                    OutlinedButton(onClick = callbacks.onOpenSearch, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.size(8.dp))
                                        Text("全书搜索")
                                    }
                                }
                            }
                        }
                    }

                    item(key = "outlineHeader") {
                        SectionHeader(
                            text = "大纲",
                            modifier = Modifier.fillMaxWidth(),
                            action = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = callbacks.onAddOutline) {
                                        Icon(Icons.Filled.Add, contentDescription = "新建大纲")
                                    }
                                    IconButton(onClick = { outlineExpanded = !outlineExpanded }) {
                                        val rotation by animateFloatAsState(
                                            targetValue = if (outlineExpanded) 0f else -90f,
                                            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                            label = "outlineChevron",
                                        )
                                        Icon(
                                            Icons.Filled.ExpandMore,
                                            contentDescription = if (outlineExpanded) "折叠大纲" else "展开大纲",
                                            modifier = Modifier.graphicsLayer { rotationZ = rotation },
                                        )
                                    }
                                }
                            },
                        )
                    }
                    item(key = "outlineList") {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = outlineExpanded,
                            enter = expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(
                                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            ),
                            exit = shrinkVertically(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(
                                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            ),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (outlines.isEmpty()) {
                                    Text(
                                        "还没有大纲条目。",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 4.dp),
                                    )
                                }
                                outlines.forEachIndexed { index, ch ->
                                    ChapterRow(
                                        ch = ch,
                                        isOutline = true,
                                        canMoveUp = index > 0,
                                        canMoveDown = index < outlines.lastIndex,
                                        onOpen = { callbacks.onOpenChapter(ch.id) },
                                        onUp = { callbacks.onMoveChapter(ch, -1) },
                                        onDown = { callbacks.onMoveChapter(ch, 1) },
                                        onRename = { callbacks.onRenameChapter(ch) },
                                        onMove = null,
                                        onDelete = { callbacks.onDeleteChapter(ch) },
                                        meta = chapterMeta[ch.id],
                                        onEditMeta = { callbacks.onEditChapterMeta(ch) },
                                    )
                                }
                            }
                        }
                    }

                    if (outlines.isEmpty() && volumes.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Filled.FolderOpen,
                                title = "这本书还没有内容",
                                message = "先新建一卷，再把章节写起来；也可以先写大纲。",
                                actionLabel = "新建卷",
                                actionIcon = Icons.Filled.CreateNewFolder,
                                onAction = callbacks.onAddVolume,
                            )
                        }
                    }

                    for (vol in volumes) {
                        val expanded = vol.id !in collapsedVolumes
                        val chs = chapters.filter { it.kind == "body" && it.volumeId == vol.id }
                        item(key = "vh-${vol.id}") {
                            VolumeHeader(
                                volume = vol,
                                wordCount = chs.sumOf { it.wordCount },
                                expanded = expanded,
                                onToggle = {
                                    collapsedVolumes = if (expanded) collapsedVolumes + vol.id else collapsedVolumes - vol.id
                                },
                                onMoveUp = { callbacks.onMoveVolume(vol, -1) },
                                onMoveDown = { callbacks.onMoveVolume(vol, 1) },
                                onRename = { callbacks.onRenameVolume(vol) },
                                onAddChapter = { callbacks.onAddChapter(vol) },
                                onDelete = { callbacks.onDeleteVolume(vol) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                        if (expanded) {
                            items(chs, key = { "c-${it.id}" }) { ch ->
                                ChapterRow(
                                    ch = ch,
                                    isOutline = false,
                                    canMoveUp = chs.indexOfFirst { it.id == ch.id } > 0,
                                    canMoveDown = chs.indexOfFirst { it.id == ch.id } < chs.lastIndex,
                                    onOpen = { callbacks.onOpenChapter(ch.id) },
                                    onUp = { callbacks.onMoveChapter(ch, -1) },
                                    onDown = { callbacks.onMoveChapter(ch, 1) },
                                    onRename = { callbacks.onRenameChapter(ch) },
                                    onMove = { callbacks.onMoveChapterToVolume(ch) },
                                    onDelete = { callbacks.onDeleteChapter(ch) },
                                    meta = chapterMeta[ch.id],
                                    onEditMeta = { callbacks.onEditChapterMeta(ch) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                            if (chs.isEmpty()) {
                                item(key = "ce-${vol.id}") {
                                    Text(
                                        "本卷还没有章节。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 12.dp, top = 2.dp, bottom = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (outlines.isNotEmpty() || volumes.isNotEmpty()) {
                        item(key = "addVolume") {
                            FilledTonalButton(
                                onClick = callbacks.onAddVolume,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("新建卷")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

@Composable
private fun VolumeHeader(
    volume: VolumeEntity,
    wordCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRename: () -> Unit,
    onAddChapter: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "volumeChevron",
    )
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onToggle) {
            Icon(
                Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "折叠本卷" else "展开本卷",
                modifier = Modifier.graphicsLayer { rotationZ = rotation },
            )
        }
        Column(Modifier.weight(1f).clickable(onClick = onToggle)) {
            Text(volume.title.ifBlank { "未命名卷" }, style = MaterialTheme.typography.titleMedium)
            Text(
                "$wordCount 字",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "本卷操作")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("新建章节") },
                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    onClick = { menuOpen = false; onAddChapter() },
                )
                DropdownMenuItem(
                    text = { Text("卷上移") },
                    leadingIcon = { Icon(Icons.Filled.ArrowUpward, contentDescription = null) },
                    onClick = { menuOpen = false; onMoveUp() },
                )
                DropdownMenuItem(
                    text = { Text("卷下移") },
                    leadingIcon = { Icon(Icons.Filled.ArrowDownward, contentDescription = null) },
                    onClick = { menuOpen = false; onMoveDown() },
                )
                DropdownMenuItem(
                    text = { Text("改卷名") },
                    leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                    onClick = { menuOpen = false; onRename() },
                )
                DropdownMenuItem(
                    text = { Text("删除卷") },
                    leadingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { menuOpen = false; onDelete() },
                )
            }
        }
    }
}

@Composable
private fun ChapterRow(
    ch: ChapterEntity,
    isOutline: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onOpen: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRename: () -> Unit,
    onMove: (() -> Unit)?,
    onDelete: () -> Unit,
    meta: ChapterMeta? = null,
    onEditMeta: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val scale by rememberPressScale(interactionSource)
    ElevatedCard(
        modifier = modifier.fillMaxWidth().graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
    ) {
        ListItem(
            modifier = Modifier.clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onOpen,
            ),
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            leadingContent = {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Icon(
                        imageVector = if (isOutline) Icons.AutoMirrored.Filled.Notes else Icons.Filled.Article,
                        contentDescription = null,
                        modifier = Modifier.padding(8.dp).size(20.dp),
                    )
                }
            },
            headlineContent = {
                Text(
                    text = ch.title.ifBlank { "未命名" },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Column {
                    Text("${ch.wordCount} 字", style = MaterialTheme.typography.labelMedium)
                    if (meta != null && (meta.tags.isNotEmpty() || meta.note.isNotBlank())) {
                        val m = meta
                        Text(
                            buildString {
                                if (m.tags.isNotEmpty()) append("标签：").append(m.tags.joinToString(" #"))
                                if (m.tags.isNotEmpty() && m.note.isNotBlank()) append(" · ")
                                if (m.note.isNotBlank()) append("备注：").append(m.note.take(24)).append(if (m.note.length > 24) "…" else "")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            trailingContent = {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "章节操作")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("上移") },
                            leadingIcon = { Icon(Icons.Filled.ArrowUpward, contentDescription = null) },
                            enabled = canMoveUp,
                            onClick = { menuOpen = false; onUp() },
                        )
                        DropdownMenuItem(
                            text = { Text("下移") },
                            leadingIcon = { Icon(Icons.Filled.ArrowDownward, contentDescription = null) },
                            enabled = canMoveDown,
                            onClick = { menuOpen = false; onDown() },
                        )
                        DropdownMenuItem(
                            text = { Text("改名") },
                            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                            onClick = { menuOpen = false; onRename() },
                        )
                        if (onMove != null) {
                            DropdownMenuItem(
                                text = { Text("换卷") },
                                leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null) },
                                onClick = { menuOpen = false; onMove() },
                            )
                        }
                        if (onEditMeta != null) {
                            DropdownMenuItem(
                                text = { Text("备注/标签") },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = { menuOpen = false; onEditMeta() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("删除") },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun MoveChapterSheet(
    volumes: List<VolumeEntity>,
    onDismiss: () -> Unit,
    onSelect: (VolumeEntity) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("移动到卷", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.size(12.dp))
            if (volumes.isEmpty()) {
                Text(
                    "还没有可选的卷。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(volumes, key = { it.id }) { v ->
                        ListItem(
                            headlineContent = { Text(v.title.ifBlank { "未命名卷" }) },
                            leadingContent = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = Modifier.clickable { onSelect(v) },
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

@Composable
private fun TrashBookSheet(
    deletedVolumes: List<VolumeEntity>,
    deletedChapters: List<ChapterEntity>,
    onDismiss: () -> Unit,
    onRestoreVolume: (VolumeEntity) -> Unit,
    onRestoreChapter: (ChapterEntity) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("回收站", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.size(12.dp))
            if (deletedVolumes.isEmpty() && deletedChapters.isEmpty()) {
                Text(
                    "回收站是空的。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(deletedVolumes, key = { "vd-${it.id}" }) { v ->
                        ListItem(
                            headlineContent = { Text("卷：${v.title.ifBlank { "未命名" }}") },
                            leadingContent = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                            trailingContent = { TextButton(onClick = { onRestoreVolume(v) }) { Text("恢复") } },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        )
                    }
                    items(deletedChapters, key = { "cd-${it.id}" }) { c ->
                        ListItem(
                            headlineContent = {
                                Text("${if (c.kind == "outline") "纲" else "章"}：${c.title.ifBlank { "未命名" }}")
                            },
                            leadingContent = {
                                Icon(
                                    if (c.kind == "outline") Icons.AutoMirrored.Filled.Notes else Icons.Filled.Article,
                                    contentDescription = null,
                                )
                            },
                            trailingContent = { TextButton(onClick = { onRestoreChapter(c) }) { Text("恢复") } },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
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

@Composable
private fun ChapterMetaDialog(
    chapterTitle: String,
    initial: ChapterMeta,
    onDismiss: () -> Unit,
    onSave: (ChapterMeta) -> Unit,
) {
    var note by remember(chapterTitle) { mutableStateOf(initial.note) }
    var tags by remember(chapterTitle) { mutableStateOf(initial.tags.joinToString(", ")) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("备注 / 标签 · $chapterTitle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(2000) },
                    label = { Text("章节备注（本章要点、伏笔、待改）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.material3.OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("标签（用逗号或空格分隔）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val list = tags.split(Regex("[,，\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }.take(30)
                onSave(ChapterMeta(note = note.trim(), tags = list))
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
