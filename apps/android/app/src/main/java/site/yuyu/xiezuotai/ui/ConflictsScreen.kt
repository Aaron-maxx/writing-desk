@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.SyncUiState
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.data.ConflictEntity
import site.yuyu.xiezuotai.domain.formatLongDateTime

data class ConflictCallbacks(
    val onBack: () -> Unit = {},
    val onSync: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onResolve: (ConflictEntity, String) -> Unit = { _, _ -> },
)

@Composable
fun ConflictsScreen(
    vm: AppViewModel,
    messenger: Messenger,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val conflicts by vm.conflicts.collectAsState()
    val chapters by vm.chapters.collectAsState()
    val sync by vm.syncState.collectAsState()
    val pending by vm.pendingCount.collectAsState()
    val hasCreds by vm.hasCredentials.collectAsState()
    val scope = rememberCoroutineScope()
    val open = conflicts.filter { it.resolvedAt == null }

    ConflictsContent(
        open = open,
        chapters = chapters,
        sync = sync,
        pending = pending,
        hasCredentials = hasCreds,
        snackbarHostState = messenger.hostState,
        callbacks = ConflictCallbacks(
            onBack = onBack,
            onSync = { vm.syncNow(manual = true) },
            onOpenSettings = onOpenSettings,
            onResolve = { conflict, resolution ->
                scope.launch {
                    try {
                        vm.resolveConflict(conflict.id, resolution)
                        val msg = when (resolution) {
                            "keep_both" -> "已选择保留两份。"
                            "use_copy" -> "已用冲突副本覆盖正文（覆盖前自动快照旧正文）。"
                            else -> "已以云端为准，冲突副本移入回收站可恢复。"
                        }
                        messenger.show(msg)
                    } catch (e: Exception) {
                        messenger.show("处理失败：${e.message ?: "网络错误"}")
                    }
                }
            },
        ),
    )
}

@Composable
fun ConflictsContent(
    open: List<ConflictEntity>,
    chapters: List<ChapterEntity>,
    sync: SyncUiState,
    pending: Int,
    hasCredentials: Boolean,
    snackbarHostState: SnackbarHostState,
    callbacks: ConflictCallbacks,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("同步冲突", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = callbacks.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        snackbarHost = { WritingSnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SyncStatusBar(sync = sync, pending = pending, hasCredentials = hasCredentials, onSync = callbacks.onSync)
            if (open.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Filled.CheckCircle,
                        title = "没有未解决的冲突",
                        message = "两端同步一致时这里会是空的。出现冲突时，两种文本都会保留，等你选择处理方式。",
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(open, key = { it.id }) { c ->
                        val current = chapters.firstOrNull { it.id == (c.chapterId ?: c.entityId) }
                        val copy = chapters.firstOrNull { it.id == c.copyChapterId }
                        ConflictCard(
                            conflict = c,
                            current = current,
                            copy = copy,
                            onResolve = { callbacks.onResolve(c, it) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConflictCard(
    conflict: ConflictEntity,
    current: ChapterEntity?,
    copy: ChapterEntity?,
    onResolve: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Icon(
                        Icons.Filled.SyncProblem,
                        contentDescription = null,
                        modifier = Modifier.padding(8.dp).size(20.dp),
                    )
                }
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "冲突 · ${conflict.reason}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "设备：${conflict.deviceName.ifBlank { conflict.deviceId }} · ${formatLongDateTime(conflict.createdAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.size(16.dp))
            VersionBlock(
                label = "云端当前版本（revision ${conflict.serverRevision}）",
                title = current?.title ?: "（已不存在）",
                wordCount = current?.wordCount ?: 0,
                excerpt = current?.content?.take(200),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            if (copy != null) {
                Spacer(Modifier.size(10.dp))
                VersionBlock(
                    label = "本机冲突副本",
                    title = copy.title,
                    wordCount = copy.wordCount,
                    excerpt = copy.content.take(200),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                )
            }
            Spacer(Modifier.size(12.dp))
            Text(
                "两种文本都已保留；选择处理方式不会删除文字。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(12.dp))
            ButtonGroup(
                modifier = Modifier.fillMaxWidth(),
                overflowIndicator = { state ->
                    IconButton(onClick = { state.show() }) {
                        Icon(Icons.Filled.MoreHoriz, contentDescription = "更多处理方式")
                    }
                },
            ) {
                clickableItem(
                    onClick = { onResolve("keep_both") },
                    label = "保留两份",
                    icon = { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    weight = 1f,
                )
                clickableItem(
                    onClick = { onResolve("use_copy") },
                    label = "用副本覆盖",
                    icon = { Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    weight = 1f,
                )
                clickableItem(
                    onClick = { onResolve("keep_server") },
                    label = "以云端为准",
                    icon = { Icon(Icons.Filled.Cloud, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    weight = 1f,
                )
            }
        }
    }
}

@Composable
private fun VersionBlock(
    label: String,
    title: String,
    wordCount: Int,
    excerpt: String?,
    containerColor: androidx.compose.ui.graphics.Color,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(4.dp))
            Text(
                "$title · $wordCount 字",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!excerpt.isNullOrBlank()) {
                Spacer(Modifier.size(6.dp))
                Text(
                    excerpt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
