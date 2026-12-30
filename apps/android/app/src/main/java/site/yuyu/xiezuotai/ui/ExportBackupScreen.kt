@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.SyncUiState
import site.yuyu.xiezuotai.data.BookEntity
import site.yuyu.xiezuotai.domain.RemoteBackupStatus
import site.yuyu.xiezuotai.domain.safeFilename
import site.yuyu.xiezuotai.domain.stampNow
import java.io.File

private data class PendingSave(val filename: String, val mime: String, val bytes: ByteArray)

data class ExportCallbacks(
    val onBack: () -> Unit = {},
    val onSync: () -> Unit = {},
    val onSaveTxt: () -> Unit = {},
    val onShareTxt: () -> Unit = {},
    val onSaveDocxLocal: () -> Unit = {},
    val onShareDocxLocal: () -> Unit = {},
    val onSaveDocx: () -> Unit = {},
    val onShareDocx: () -> Unit = {},
    val onSavePdf: () -> Unit = {},
    val onSharePdf: () -> Unit = {},
    val onSaveMd: () -> Unit = {},
    val onShareMd: () -> Unit = {},
    val onSaveEpub: () -> Unit = {},
    val onShareEpub: () -> Unit = {},
    val onSelectTemplate: (String) -> Unit = {},
    val onRefreshRemote: () -> Unit = {},
    val onUploadRemote: () -> Unit = {},
    val onDrillRemote: () -> Unit = {},
    val onSaveBackup: () -> Unit = {},
    val onShareBackup: () -> Unit = {},
    val onImportBackup: () -> Unit = {},
)

@Composable
fun ExportBackupScreen(
    vm: AppViewModel,
    messenger: Messenger,
    bookId: String,
    onBack: () -> Unit,
) {
    val books by vm.books.collectAsState()
    val book = books.firstOrNull { it.id == bookId }
    val sync by vm.syncState.collectAsState()
    val pending by vm.pendingCount.collectAsState()
    val hasCreds by vm.hasCredentials.collectAsState()
    val settings by vm.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<PendingSave?>(null) }
    var remoteStatus by remember { mutableStateOf<RemoteBackupStatus?>(null) }
    var remoteBusy by remember { mutableStateOf(false) }
    var remoteMessage by remember { mutableStateOf<String?>(null) }
    var remoteTick by remember { mutableStateOf(0) }

    if (book == null) {
        MissingExportScreen(onBack = onBack)
        return
    }

    fun notify(text: String) = messenger.show(text)

    LaunchedEffect(hasCreds, remoteTick) {
        if (!hasCreds) {
            remoteStatus = null
            remoteMessage = "未设置站点账号密码，无法读取异地备份状态"
            return@LaunchedEffect
        }
        try {
            remoteStatus = vm.remoteBackupStatus()
        } catch (e: Exception) {
            remoteStatus = null
            remoteMessage = "读取异地备份状态失败：${e.message ?: "未知错误"}"
        }
    }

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
                    notify("已保存到本机：${payload.filename}")
                } catch (e: Exception) {
                    notify("保存失败：${e.message ?: "未知错误"}")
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
                    notify("$summary。正在同步云端数据…")
                } catch (e: Exception) {
                    notify("导入失败：${e.message ?: "未知错误"}")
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
            notify("分享失败：${e.message ?: "未知错误"}")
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
                    "md" -> "text/markdown"
                    "epub" -> "application/epub+zip"
                    else -> "text/plain"
                }
                val filename = if (res.filename == "download.bin") "export.$format" else res.filename
                if (saveToLocal) launchSave(filename, mime, res.bytes) else shareBytes(filename, mime, res.bytes)
            } catch (e: Exception) {
                notify("导出失败：${e.message ?: "未知错误"}")
            } finally {
                busy = false
            }
        }
    }

    fun exportTxt(share: Boolean) {
        scope.launch {
            busy = true
            try {
                val txt = vm.buildLocalTxt(bookId) ?: throw IllegalStateException("作品不存在")
                val name = safeFilename(book.title) + "_TXT_" + stampNow() + ".txt"
                val bytes = txt.toByteArray(Charsets.UTF_8)
                if (share) shareBytes(name, "text/plain", bytes) else launchSave(name, "text/plain", bytes)
            } catch (e: Exception) {
                notify("导出失败：${e.message ?: "未知错误"}")
            } finally {
                busy = false
            }
        }
    }

    fun exportDocxLocal(share: Boolean) {
        scope.launch {
            busy = true
            try {
                val bytes = vm.buildLocalDocx(bookId) ?: throw IllegalStateException("作品不存在")
                val name = safeFilename(book.title) + "_DOCX_" + stampNow() + ".docx"
                val mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                if (share) shareBytes(name, mime, bytes) else launchSave(name, mime, bytes)
            } catch (e: Exception) {
                notify("离线导出 DOCX 失败：${e.message ?: "未知错误"}")
            } finally {
                busy = false
            }
        }
    }

    fun exportBackup(share: Boolean) {
        scope.launch {
            busy = true
            try {
                val res = vm.fetchBackupExport()
                if (share) shareBytes(res.filename, "application/zip", res.bytes) else launchSave(res.filename, "application/zip", res.bytes)
            } catch (e: Exception) {
                notify("备份导出失败：${e.message ?: "未知错误"}")
            } finally {
                busy = false
            }
        }
    }

    ExportContent(
        book = book,
        busy = busy,
        sync = sync,
        pending = pending,
        hasCredentials = hasCreds,
        snackbarHostState = messenger.hostState,
        callbacks = ExportCallbacks(
            onBack = { vm.flushEditorAsync(); onBack() },
            onSync = { vm.syncNow(manual = true) },
            onSaveTxt = { exportTxt(false) },
            onShareTxt = { exportTxt(true) },
            onSaveDocxLocal = { exportDocxLocal(false) },
            onShareDocxLocal = { exportDocxLocal(true) },
            onSaveDocx = { exportServer("docx", true) },
            onShareDocx = { exportServer("docx", false) },
            onSavePdf = { exportServer("pdf", true) },
            onSharePdf = { exportServer("pdf", false) },
            onSaveMd = { exportServer("md", true) },
            onShareMd = { exportServer("md", false) },
            onSaveEpub = { exportServer("epub", true) },
            onShareEpub = { exportServer("epub", false) },
            onSelectTemplate = { t ->
                scope.launch { vm.updateSetting("export.template", t) }
            },
            onRefreshRemote = { remoteMessage = null; remoteTick++ },
            onUploadRemote = {
                scope.launch {
                    remoteBusy = true
                    try {
                        val msg = vm.remoteBackupUpload()
                        remoteMessage = msg
                        notify(msg)
                    } catch (e: Exception) {
                        remoteMessage = "异地备份上传失败：${e.message ?: "未知错误"}"
                        notify(remoteMessage!!)
                    } finally {
                        remoteBusy = false
                    }
                }
            },
            onDrillRemote = {
                scope.launch {
                    remoteBusy = true
                    try {
                        val msg = vm.remoteBackupDrill()
                        remoteMessage = msg
                        notify(msg)
                    } catch (e: Exception) {
                        remoteMessage = "恢复演练失败：${e.message ?: "未知错误"}"
                        notify(remoteMessage!!)
                    } finally {
                        remoteBusy = false
                    }
                }
            },
            onSaveBackup = { exportBackup(false) },
            onShareBackup = { exportBackup(true) },
            onImportBackup = { openLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
        ),
        exportTemplate = settings.exportTemplate,
        remoteStatus = remoteStatus,
        remoteBusy = remoteBusy,
        remoteMessage = remoteMessage,
    )
}

@Composable
private fun MissingExportScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("导出与备份") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            EmptyState(
                icon = Icons.Filled.Description,
                title = "作品不存在或已删除",
                message = "无法为已删除的作品导出文件。",
                actionLabel = "返回",
                onAction = onBack,
            )
        }
    }
}

/**
 * 纯展示的导出与备份页（截图测试直接渲染）。
 */
@Composable
fun ExportContent(
    book: BookEntity,
    busy: Boolean,
    sync: SyncUiState,
    pending: Int,
    hasCredentials: Boolean,
    snackbarHostState: SnackbarHostState,
    callbacks: ExportCallbacks,
    exportTemplate: String = "default",
    remoteStatus: RemoteBackupStatus? = null,
    remoteBusy: Boolean = false,
    remoteMessage: String? = null,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("导出与备份", style = MaterialTheme.typography.titleLarge) },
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
            AnimatedVisibility(visible = busy) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "title") {
                    Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                        Text("作品", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            book.title.ifBlank { "未命名作品" },
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 2,
                        )
                    }
                }
                item(key = "txt") {
                    ExportSectionCard(
                        icon = Icons.Filled.Description,
                        title = "TXT / DOCX（离线可导出）",
                        description = "TXT 用当前「导出选项」在手机本地生成 txt-v1 文本，逐字节与网页/服务端一致；DOCX 也由本机离线生成（基础排版，Word/WPS 可打开）。均可保存到本机或分享。",
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            FilledTonalButton(
                                onClick = callbacks.onSaveTxt,
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("保存", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = callbacks.onShareTxt,
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("分享", maxLines = 1)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            FilledTonalButton(
                                onClick = callbacks.onSaveDocxLocal,
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Article, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("DOCX 保存", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = callbacks.onShareDocxLocal,
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("DOCX 分享", maxLines = 1)
                            }
                        }
                        }
                    }
                }
                item(key = "server") {
                    ExportSectionCard(
                        icon = Icons.Filled.PictureAsPdf,
                        title = "DOCX / PDF / Markdown / EPUB（需联网，由服务端生成）",
                        description = "服务端用同一套导出选项与模板生成，保留原排版；下载后可保存到本机或用其他 App 打开。Markdown / EPUB 与网页端一致，七猫模板对章节统一编号。",
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("导出模板", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                FilterChip(
                                    selected = exportTemplate == "default",
                                    onClick = { callbacks.onSelectTemplate("default") },
                                    label = { Text("默认") },
                                )
                                FilterChip(
                                    selected = exportTemplate == "qimao",
                                    onClick = { callbacks.onSelectTemplate("qimao") },
                                    label = { Text("七猫") },
                                )
                            }
                            ExportButtonRow(
                                title = "DOCX",
                                icon = Icons.Filled.Article,
                                onSave = callbacks.onSaveDocx,
                                onShare = callbacks.onShareDocx,
                                enabled = !busy,
                            )
                            ExportButtonRow(
                                title = "PDF",
                                icon = Icons.Filled.PictureAsPdf,
                                onSave = callbacks.onSavePdf,
                                onShare = callbacks.onSharePdf,
                                enabled = !busy,
                            )
                            ExportButtonRow(
                                title = "Markdown",
                                icon = Icons.Filled.Description,
                                onSave = callbacks.onSaveMd,
                                onShare = callbacks.onShareMd,
                                enabled = !busy,
                            )
                            ExportButtonRow(
                                title = "EPUB",
                                icon = Icons.Filled.Article,
                                onSave = callbacks.onSaveEpub,
                                onShare = callbacks.onShareEpub,
                                enabled = !busy,
                            )
                        }
                    }
                }
                item(key = "remote") {
                    ExportSectionCard(
                        icon = Icons.Filled.Cloud,
                        title = "异地备份（WebDAV）",
                        description = "只展示线上 WRITE_WEBDAV_* 的配置状态并手动触发上传/恢复演练；未配置时不可用，不会假装已开启。",
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val status = remoteStatus
                            if (status == null) {
                                Text(
                                    remoteMessage ?: "尚未读取异地备份状态（需要联网与站点账号）。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (remoteMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else if (!status.configured) {
                                Text(
                                    "未配置：线上尚未设置 WRITE_WEBDAV_URL，异地备份不可用。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                remoteMessage?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            } else {
                                Text(
                                    "已配置：${status.host ?: "(未知主机)"} · 目录 ${status.dir.ifBlank { "(默认)" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                remoteMessage?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(onClick = callbacks.onRefreshRemote, enabled = !remoteBusy && !busy) { Text("刷新状态") }
                                Button(
                                    onClick = callbacks.onUploadRemote,
                                    enabled = status?.configured == true && !remoteBusy && !busy,
                                ) { Text("立即上传备份") }
                                OutlinedButton(
                                    onClick = callbacks.onDrillRemote,
                                    enabled = status?.configured == true && !remoteBusy && !busy,
                                ) { Text("恢复演练") }
                            }
                            if (remoteBusy) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                item(key = "backup") {
                    ExportSectionCard(
                        icon = Icons.Filled.FileUpload,
                        title = "全量备份（服务端）",
                        description = "导出包含书/卷/章/快照/设置的全量 ZIP；导入前服务端会自动备份当前库，导入后换 epoch 并全量重拉。",
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = callbacks.onSaveBackup,
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(8.dp))
                                    Text("导出备份", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = callbacks.onShareBackup,
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(8.dp))
                                    Text("分享备份", maxLines = 1)
                                }
                            }
                            Button(
                                onClick = callbacks.onImportBackup,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("选择 ZIP 导入备份")
                            }
                        }
                    }
                }
                item(key = "note") {
                    Text(
                        "提示：离线时可导出 TXT 与基础 DOCX；服务端 DOCX / PDF（保留排版）与备份需要联网并已在设置里填好站点账号密码。密码不会出现在导出文件或日志里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportSectionCard(
    icon: ImageVector,
    title: String,
    description: String,
    content: @Composable () -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.padding(8.dp).size(20.dp))
                }
                Spacer(Modifier.size(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.size(10.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(14.dp))
            content()
        }
    }
}

@Composable
private fun ExportButtonRow(
    title: String,
    icon: ImageVector,
    onSave: () -> Unit,
    onShare: () -> Unit,
    enabled: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(8.dp))
            Text(title, style = MaterialTheme.typography.labelLarge)
        }
        FilledTonalButton(onClick = onSave, enabled = enabled) {
            Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("保存")
        }
        OutlinedButton(onClick = onShare, enabled = enabled) {
            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("分享")
        }
    }
}
