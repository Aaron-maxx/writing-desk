@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.domain.TxtPreview
import site.yuyu.xiezuotai.domain.normalizeNewlines

/** P1-05：选择 TXT 文件或粘贴文本 → 服务端预览拆章 → 确认导入（生成书/卷/章并同步）。 */
@Composable
fun TxtImportScreen(
    vm: AppViewModel,
    messenger: Messenger,
    onBack: () -> Unit,
    onImported: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fileName by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var intro by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<TxtPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun runPreview(content: String, ttl: String) {
        if (content.isBlank()) {
            error = "请选择 TXT 文件或粘贴文本"
            return
        }
        scope.launch {
            busy = true
            error = null
            try {
                preview = vm.previewTxtImport(content, ttl.trim())
            } catch (e: Exception) {
                preview = null
                error = e.message ?: "解析失败"
            } finally {
                busy = false
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                error = null
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    }
                    if (bytes.isEmpty()) throw IllegalStateException("所选文件为空")
                    val decoded = normalizeNewlines(String(bytes, Charsets.UTF_8))
                    val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "导入.txt"
                    fileName = name
                    text = decoded
                    val ttl = title.trim().ifEmpty { name.replace(Regex("\\.txt$", RegexOption.IGNORE_CASE), "") }
                    if (title.isBlank()) title = ttl
                    runPreview(decoded, ttl)
                } catch (e: Exception) {
                    error = "读取文件失败：${e.message ?: "未知错误"}"
                } finally {
                    busy = false
                }
            }
        }
    }

    fun doImport() {
        if (preview == null || text.isBlank()) return
        scope.launch {
            importing = true
            error = null
            try {
                val finalTitle = title.trim().ifEmpty { fileName.replace(Regex("\\.txt$", RegexOption.IGNORE_CASE), "") }.ifEmpty { "TXT 导入作品" }
                val res = vm.importTxtBook(finalTitle, author.trim(), intro.trim(), text)
                messenger.show("导入成功：书「${res.title}」${res.volumeCount} 卷 ${res.chapterCount} 章，已开始同步。")
                onImported(res.bookId)
            } catch (e: Exception) {
                error = e.message ?: "导入失败"
            } finally {
                importing = false
            }
        }
    }

    TxtImportContent(
        fileName = fileName,
        title = title,
        onTitleChange = { title = it.take(100) },
        author = author,
        onAuthorChange = { author = it.take(50) },
        intro = intro,
        onIntroChange = { intro = it },
        text = text,
        onTextChange = { text = it; preview = null },
        preview = preview,
        busy = busy,
        importing = importing,
        error = error,
        snackbarHostState = messenger.hostState,
        onPickFile = { openLauncher.launch(arrayOf("text/plain", "text/*")) },
        onPreview = { runPreview(text, title) },
        onImport = { doImport() },
        onBack = { vm.flushEditorAsync(); onBack() },
    )
}

/** 纯展示的 TXT 导入页（截图测试直接渲染）。 */
@Composable
fun TxtImportContent(
    fileName: String,
    title: String,
    onTitleChange: (String) -> Unit,
    author: String,
    onAuthorChange: (String) -> Unit,
    intro: String,
    onIntroChange: (String) -> Unit,
    text: String,
    onTextChange: (String) -> Unit,
    preview: TxtPreview?,
    busy: Boolean,
    importing: Boolean,
    error: String?,
    snackbarHostState: SnackbarHostState,
    onPickFile: () -> Unit,
    onPreview: () -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("导入 TXT 并拆章", style = MaterialTheme.typography.titleLarge) },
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
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Text(
                    "支持按「第X章 / 第X回 / 第X节」拆章与「第X卷」分卷；没有章标题时整篇作为一章。先在服务器解析预览，确认后才导入并同步到所有设备。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item(key = "file") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = onPickFile, enabled = !busy && !importing) {
                        Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("选择 TXT 文件")
                    }
                    if (fileName.isNotBlank()) {
                        Text(fileName, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    }
                }
            }
            item(key = "meta") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title, onValueChange = onTitleChange, label = { Text("书名（默认取文件名）") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = author, onValueChange = onAuthorChange, label = { Text("作者（可选）") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = intro, onValueChange = onIntroChange, label = { Text("简介（可选）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            item(key = "paste") {
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    label = { Text("或直接粘贴 TXT 文本") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 8,
                )
            }
            item(key = "previewButtons") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onPreview, enabled = !busy && !importing && text.isNotBlank()) {
                        Text(if (busy) "解析中…" else "解析预览")
                    }
                    if (error != null) {
                        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    }
                }
            }
            if (preview != null) {
                item(key = "previewSummary") {
                    Text(
                        "将导入 ${preview.volumes.size} 卷、${preview.chapters.size} 章",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(preview.chapters.take(200)) { ch ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(ch.title.ifBlank { "未命名" }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text(
                                    "${ch.volumeTitle} · ${ch.wordCount} 字",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.size(4.dp))
                            Text(
                                ch.content.take(80) + if (ch.content.length > 80) "…" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (preview.chapters.size > 200) {
                    item(key = "more") {
                        Text(
                            "还有 ${preview.chapters.size - 200} 章未展示（仍会全部导入）。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item(key = "importAction") {
                    Button(
                        onClick = onImport,
                        enabled = !importing && !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (importing) "导入中…" else "确认导入") }
                }
            }
            item(key = "cancel") {
                TextButton(onClick = onBack) { Text("取消") }
            }
        }
    }
}
