@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.domain.SearchMatch
import site.yuyu.xiezuotai.domain.SearchResponse
import site.yuyu.xiezuotai.domain.SearchSnippet

/** P1-01：全书搜索与跨章替换（服务端 /search、/replace，替换前每章生成快照）。 */
@Composable
fun SearchReplaceScreen(
    vm: AppViewModel,
    messenger: Messenger,
    bookId: String,
    onBack: () -> Unit,
    onOpenChapter: (String) -> Unit,
) {
    val books by vm.books.collectAsState()
    val book = books.firstOrNull { it.id == bookId && it.deletedAt == null }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var caseSensitive by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SearchResponse?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun doSearch() {
        val q = query.trim()
        if (q.isEmpty()) {
            error = "请输入要搜索的文本"
            return
        }
        scope.launch {
            busy = true
            error = null
            try {
                result = vm.searchBook(bookId, q, caseSensitive)
            } catch (e: Exception) {
                error = e.message ?: "搜索失败"
                result = null
            } finally {
                busy = false
            }
        }
    }

    fun doReplace() {
        val q = query.trim()
        if (q.isEmpty()) return
        scope.launch {
            busy = true
            error = null
            try {
                val res = vm.replaceInBook(bookId, q, replacement, caseSensitive)
                result = null
                messenger.show("替换完成：共 ${res.totalReplaced} 处，涉及 ${res.chapters.size} 章；已生成 ${res.chapters.size} 个替换前快照。")
            } catch (e: Exception) {
                error = e.message ?: "替换失败"
            } finally {
                busy = false
            }
        }
    }

    SearchReplaceContent(
        bookTitle = book?.title ?: "未命名作品",
        query = query,
        onQueryChange = { query = it },
        replacement = replacement,
        onReplacementChange = { replacement = it },
        caseSensitive = caseSensitive,
        onToggleCaseSensitive = { caseSensitive = !caseSensitive },
        result = result,
        busy = busy,
        error = error,
        snackbarHostState = messenger.hostState,
        onSearch = { doSearch() },
        onReplace = { doReplace() },
        onOpenChapter = onOpenChapter,
        onBack = { vm.flushEditorAsync(); onBack() },
    )
}

/** 纯展示的书内搜索替换页（截图测试直接渲染）。 */
@Composable
fun SearchReplaceContent(
    bookTitle: String,
    query: String,
    onQueryChange: (String) -> Unit,
    replacement: String,
    onReplacementChange: (String) -> Unit,
    caseSensitive: Boolean,
    onToggleCaseSensitive: () -> Unit,
    result: SearchResponse?,
    busy: Boolean,
    error: String?,
    snackbarHostState: SnackbarHostState,
    onSearch: () -> Unit,
    onReplace: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onBack: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("全书搜索与替换", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        snackbarHost = { WritingSnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp),
        ) {
            Text(
                "作品：$bookTitle。搜索所有章节与大纲正文；跨章替换前会为每个命中章节自动保存快照，可在历史版本恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("查找") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.size(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = caseSensitive,
                    onClick = onToggleCaseSensitive,
                    label = { Text("区分大小写") },
                )
                Spacer(Modifier.weight(1f))
                Button(onClick = onSearch, enabled = !busy) {
                    Text(if (busy) "搜索中…" else "搜索")
                }
            }
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(
                value = replacement,
                onValueChange = onReplacementChange,
                label = { Text("替换为（留空表示删除）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.size(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (error != null) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        if (result == null) "" else "找到 ${result.total} 处，涉及 ${result.matches.size} 章",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
                Button(
                    onClick = { confirming = true },
                    enabled = !busy && result != null && result.total > 0,
                ) { Text("跨章替换") }
            }
            Spacer(Modifier.size(8.dp))
            if (result != null) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (result.matches.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                "没有找到匹配内容。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    }
                    items(result.matches, key = { it.chapterId }) { m ->
                        SearchMatchCard(meta = m, onOpenChapter = onOpenChapter)
                    }
                    item(key = "bottom") { Spacer(Modifier.size(24.dp)) }
                }
            } else {
                Text(
                    "输入关键词后点「搜索」。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }
    }
    if (confirming && result != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("确认跨章替换") },
            text = {
                Text("共 ${result.total} 处，涉及 ${result.matches.size} 章。替换前会自动为每个命中章节创建快照（可在历史版本里恢复）。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onReplace()
                }, enabled = !busy) { Text(if (busy) "替换中…" else "确认替换") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SearchMatchCard(meta: SearchMatch, onOpenChapter: (String) -> Unit) {
    val highlight = MaterialTheme.colorScheme.primaryContainer
    val highlightText = MaterialTheme.colorScheme.onPrimaryContainer
    ElevatedCard(
        modifier = Modifier.fillMaxWidth().clickable { onOpenChapter(meta.chapterId) },
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    meta.title.ifBlank { "未命名章节" },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${if (meta.kind == "outline") "大纲" else "正文"} · ${meta.count} 处",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.size(6.dp))
            meta.snippets.take(5).forEach { s ->
                HighlightedSnippet(snippet = s, highlight = highlight, highlightText = highlightText)
                Spacer(Modifier.size(4.dp))
            }
            if (meta.count > 5) {
                Text(
                    "还有 ${meta.count - 5} 处未展示",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HighlightedSnippet(
    snippet: SearchSnippet,
    highlight: androidx.compose.ui.graphics.Color,
    highlightText: androidx.compose.ui.graphics.Color,
) {
    val annotated = buildAnnotatedString {
        append("…")
        append(snippet.before)
        withStyle(SpanStyle(background = highlight, color = highlightText, fontWeight = FontWeight.Bold)) {
            append(snippet.match.ifEmpty { "（空）" })
        }
        append(snippet.after)
        append("…")
    }
    Text(annotated, style = MaterialTheme.typography.bodySmall)
}
