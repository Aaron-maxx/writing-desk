package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.domain.formatLongDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val conflicts by vm.conflicts.collectAsState()
    val chapters by vm.chapters.collectAsState()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    val open = conflicts.filter { it.resolvedAt == null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("同步冲突") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SyncBar(vm)
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (open.isEmpty()) {
                    item { Text("当前没有未解决的冲突。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(open, key = { it.id }) { c ->
                    val current = chapters.firstOrNull { it.id == (c.chapterId ?: c.entityId) }
                    val copy = chapters.firstOrNull { it.id == c.copyChapterId }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("冲突 · ${c.reason}", fontWeight = FontWeight.SemiBold)
                            Text("设备：${c.deviceName.ifBlank { c.deviceId }} · ${formatLongDateTime(c.createdAt)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("云端当前版本（revision ${c.serverRevision}）：${current?.title ?: "（已不存在）"} · ${current?.wordCount ?: 0} 字", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                            current?.content?.let { Text(it.take(200), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            if (copy != null) {
                                Text("本机冲突副本：${copy.title} · ${copy.wordCount} 字", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                                Text(copy.content.take(200), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                "两种文本都已保留；选择处理方式不会删除文字。",
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                            )
                            Row {
                                TextButton(onClick = {
                                    scope.launch {
                                        try {
                                            vm.resolveConflict(c.id, "keep_both")
                                            message = "已选择保留两份。"
                                        } catch (e: Exception) {
                                            message = "处理失败：${e.message ?: "网络错误"}"
                                        }
                                    }
                                }) { Text("保留两份") }
                                TextButton(onClick = {
                                    scope.launch {
                                        try {
                                            vm.resolveConflict(c.id, "use_copy")
                                            message = "已用冲突副本覆盖正文（覆盖前自动快照旧正文）。"
                                        } catch (e: Exception) {
                                            message = "处理失败：${e.message ?: "网络错误"}"
                                        }
                                    }
                                }) { Text("用副本覆盖正文") }
                                TextButton(onClick = {
                                    scope.launch {
                                        try {
                                            vm.resolveConflict(c.id, "keep_server")
                                            message = "已以云端为准，冲突副本移入回收站可恢复。"
                                        } catch (e: Exception) {
                                            message = "处理失败：${e.message ?: "网络错误"}"
                                        }
                                    }
                                }) { Text("以云端为准") }
                            }
                        }
                    }
                }
            }
        }
    }
    message?.let { MessageDialog(title = "冲突处理", message = it, onDismiss = { message = null }) }
}
