package site.yuyu.xiezuotai.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.domain.safeFilename
import site.yuyu.xiezuotai.domain.stampNow
import java.io.File

private data class PendingSave(val filename: String, val mime: String, val bytes: ByteArray)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBackupScreen(vm: AppViewModel, bookId: String, onBack: () -> Unit) {
    val books by vm.books.collectAsState()
    val book = books.firstOrNull { it.id == bookId }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<PendingSave?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val payload = pendingSave
        pendingSave = null
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null && payload != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(payload.bytes) }
                            ?: throw IllegalStateException("无法写入所选文件")
                    }
                    message = "已保存到本机：${payload.filename}"
                } catch (e: Exception) {
                    message = "保存失败：${e.message ?: "未知错误"}"
                }
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    }
                    if (bytes.isEmpty()) throw IllegalStateException("所选文件为空")
                    val summary = vm.importBackup(bytes, uri.lastPathSegment ?: "backup.zip")
                    message = summary + "。正在同步云端数据…"
                } catch (e: Exception) {
                    message = "导入失败：${e.message ?: "未知错误"}"
                } finally {
                    busy = false
                }
            }
        }
    }

    fun launchSave(filename: String, mime: String, bytes: ByteArray) {
        pendingSave = PendingSave(filename, mime, bytes)
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            putExtra(Intent.EXTRA_TITLE, filename)
        }
        saveLauncher.launch(intent)
    }

    fun shareBytes(filename: String, mime: String, bytes: ByteArray) {
        try {
            val dir = File(context.cacheDir, "shared")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, safeFilename(filename, "export.bin"))
            file.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "分享 ${file.name}"))
        } catch (e: Exception) {
            message = "分享失败：${e.message ?: "未知错误"}"
        }
    }

    fun exportServer(format: String, saveToLocal: Boolean) {
        scope.launch {
            busy = true
            try {
                val res = vm.fetchServerExport(bookId, format)
                val mime = when (format) {
                    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    "pdf" -> "application/pdf"
                    else -> "text/plain"
                }
                val filename = if (res.filename == "download.bin") "export.$format" else res.filename
                if (saveToLocal) launchSave(filename, mime, res.bytes) else shareBytes(filename, mime, res.bytes)
            } catch (e: Exception) {
                message = "导出失败：${e.message ?: "未知错误"}"
            } finally {
                busy = false
            }
        }
    }

    if (book == null) {
        Column(Modifier.padding(24.dp)) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("作品不存在或已删除。")
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("导出与备份") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text("作品：${book.title}", fontWeight = FontWeight.SemiBold) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("TXT（离线可导出）", fontWeight = FontWeight.SemiBold)
                        Text("用当前「导出默认选项」，在手机本地生成 txt-v1 文本，逐字节与网页/服务端一致；可保存到本机或分享出去。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                        Column {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        val txt = vm.buildLocalTxt(bookId) ?: throw IllegalStateException("作品不存在")
                                        val name = safeFilename(book.title) + "_TXT_" + stampNow() + ".txt"
                                        launchSave(name, "text/plain", txt.toByteArray(Charsets.UTF_8))
                                    } catch (e: Exception) {
                                        message = "导出失败：${e.message ?: "未知错误"}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }) { Text("保存 TXT 到本机") }
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        val txt = vm.buildLocalTxt(bookId) ?: throw IllegalStateException("作品不存在")
                                        val name = safeFilename(book.title) + "_TXT_" + stampNow() + ".txt"
                                        shareBytes(name, "text/plain", txt.toByteArray(Charsets.UTF_8))
                                    } catch (e: Exception) {
                                        message = "导出失败：${e.message ?: "未知错误"}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }) { Text("分享 TXT") }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("DOCX / PDF（需联网，由服务端生成）", fontWeight = FontWeight.SemiBold)
                        Text("服务端用同一套导出选项生成，保留原排版；下载后可保存到本机或用其他 App 打开。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                        Row {
                            TextButton(enabled = !busy, onClick = { exportServer("docx", true) }) { Text("保存 DOCX") }
                            TextButton(enabled = !busy, onClick = { exportServer("docx", false) }) { Text("分享 DOCX") }
                        }
                        Row {
                            TextButton(enabled = !busy, onClick = { exportServer("pdf", true) }) { Text("保存 PDF") }
                            TextButton(enabled = !busy, onClick = { exportServer("pdf", false) }) { Text("分享 PDF") }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("全量备份（服务端）", fontWeight = FontWeight.SemiBold)
                        Text("导出包含书/卷/章/快照/设置的全量 ZIP；导入前服务端会自动备份当前库，导入后换 epoch 并全量重拉。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                        TextButton(enabled = !busy, onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    val res = vm.fetchBackupExport()
                                    launchSave(res.filename, "application/zip", res.bytes)
                                } catch (e: Exception) {
                                    message = "备份导出失败：${e.message ?: "未知错误"}"
                                } finally {
                                    busy = false
                                }
                            }
                        }) { Text("导出全量备份 ZIP") }
                        TextButton(enabled = !busy, onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    val res = vm.fetchBackupExport()
                                    shareBytes(res.filename, "application/zip", res.bytes)
                                } catch (e: Exception) {
                                    message = "备份导出失败：${e.message ?: "未知错误"}"
                                } finally {
                                    busy = false
                                }
                            }
                        }) { Text("分享全量备份 ZIP") }
                        TextButton(enabled = !busy, onClick = { openLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                            Text("选择 ZIP 导入备份")
                        }
                        if (busy) Text("处理中…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Text(
                    "提示：离线时只能导出 TXT；DOCX/PDF 与备份需要联网并已在设置里填好站点账号密码。密码不会出现在导出文件或日志里。",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    message?.let { MessageDialog(title = "导出与备份", message = it, onDismiss = { message = null }) }
}
