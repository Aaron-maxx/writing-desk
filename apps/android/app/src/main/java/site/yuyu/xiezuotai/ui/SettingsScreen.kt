@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.BuildConfig
import site.yuyu.xiezuotai.SyncUiState
import site.yuyu.xiezuotai.data.AppSettings
import site.yuyu.xiezuotai.domain.AiStatusInfo
import site.yuyu.xiezuotai.domain.ExportOptions
import site.yuyu.xiezuotai.domain.ShortcutKeymap
import site.yuyu.xiezuotai.data.keymapToJson
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 设置页回调集合。
 */
data class SettingsCallbacks(
    val onBack: () -> Unit = {},
    val onSync: () -> Unit = {},
    val onUpdateSetting: (String, Any?) -> Unit = { _, _ -> },
    val onUpdateExportOptions: (ExportOptions) -> Unit = {},
    val onSaveShortcuts: (List<String>, List<String>) -> Unit = { _, _ -> },
    val onSaveKeymap: (ShortcutKeymap) -> Unit = {},
    val onSaveCredentials: (String, String, String) -> Unit = { _, _, _ -> },
    val onClearCredentials: () -> Unit = {},
    val onSaveDeviceName: (String) -> Unit = {},
    val onLoadAiStatus: suspend () -> AiStatusInfo = { AiStatusInfo() },
    val onSaveAiConfig: suspend (String, String, String) -> AiStatusInfo = { _, _, _ -> AiStatusInfo() },
    val onClearAiConfig: suspend () -> AiStatusInfo = { AiStatusInfo() },
)

@Composable
fun SettingsScreen(
    vm: AppViewModel,
    messenger: Messenger,
    onBack: () -> Unit,
) {
    val settings by vm.settings.collectAsState()
    val serverUrl by vm.serverUrl.collectAsState()
    val deviceNameSaved by vm.deviceName.collectAsState()
    val hasCreds by vm.hasCredentials.collectAsState()
    val sync by vm.syncState.collectAsState()
    val pending by vm.pendingCount.collectAsState()
    val scope = rememberCoroutineScope()

    SettingsContent(
        settings = settings,
        serverUrl = serverUrl,
        deviceNameSaved = deviceNameSaved,
        hasCredentials = hasCreds,
        sync = sync,
        pending = pending,
        snackbarHostState = messenger.hostState,
        callbacks = SettingsCallbacks(
            onBack = { vm.flushEditorAsync(); onBack() },
            onSync = { vm.syncNow(manual = true) },
            onUpdateSetting = { key, value -> scope.launch { vm.updateSetting(key, value) } },
            onUpdateExportOptions = { neo ->
                scope.launch {
                    vm.updateSetting(
                        "export.options",
                        JSONObject()
                            .put("includeOutline", neo.includeOutline)
                            .put("includeBookHeader", neo.includeBookHeader)
                            .put("includeVolumeTitles", neo.includeVolumeTitles)
                            .put("includeChapterTitles", neo.includeChapterTitles),
                    )
                }
            },
            onSaveShortcuts = { punct, names ->
                scope.launch {
                    vm.updateSetting("shortcut.punctuation", punct)
                    vm.updateSetting("shortcut.names", names)
                    messenger.show("快捷键栏已保存。")
                }
            },
            onLoadAiStatus = { vm.aiStatus() },
            onSaveAiConfig = { endpoint, model, apiKey -> vm.saveAiConfig(endpoint, model, apiKey) },
            onClearAiConfig = { vm.clearAiConfig() },
            onSaveKeymap = { km ->
                scope.launch {
                    vm.updateSetting("shortcut.keymap", keymapToJson(km))
                    messenger.show("快捷键配置已保存并同步。")
                }
            },
            onSaveCredentials = { url, user, pass ->
                scope.launch {
                    try {
                        vm.saveCredentials(url, user, pass)
                        messenger.show("账号密码已加密保存。点「同步」把云端数据拉下来。")
                    } catch (e: Exception) {
                        messenger.show(e.message ?: "保存失败")
                    }
                }
            },
            onClearCredentials = {
                scope.launch {
                    vm.clearCredentials()
                    messenger.show("已清除本机保存的账号密码。")
                }
            },
            onSaveDeviceName = { name ->
                scope.launch {
                    vm.saveDeviceName(name)
                    messenger.show("设备名已保存。")
                }
            },
        ),
    )
}

/**
 * 纯展示设置页（截图测试直接渲染）。
 */
@Composable
fun SettingsContent(
    settings: AppSettings,
    serverUrl: String,
    deviceNameSaved: String,
    hasCredentials: Boolean,
    sync: SyncUiState,
    pending: Int,
    snackbarHostState: SnackbarHostState,
    callbacks: SettingsCallbacks,
) {
    var url by remember { mutableStateOf(serverUrl) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var deviceName by remember { mutableStateOf(deviceNameSaved) }
    var fontSize by remember { mutableStateOf(settings.fontSize.toFloat()) }
    var lineHeight by remember { mutableStateOf(settings.lineHeight) }
    var paragraphSpacing by remember { mutableStateOf(settings.paragraphSpacing) }
    var saveKey by remember(settings.keymap) { mutableStateOf(settings.keymap.save) }
    var findKey by remember(settings.keymap) { mutableStateOf(settings.keymap.find) }
    var formatKey by remember(settings.keymap) { mutableStateOf(settings.keymap.format) }
    var undoKey by remember(settings.keymap) { mutableStateOf(settings.keymap.undo) }
    var redoKey by remember(settings.keymap) { mutableStateOf(settings.keymap.redo) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置", style = MaterialTheme.typography.titleLarge) },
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "account") {
                    SettingsCard(title = "站点账号与同步", icon = Icons.Filled.Lock) {
                        Text(
                            "只使用站点原有 basic auth 一层，与浏览器打开 /dsh 的账号密码相同。账号密码用 Android Keystore 加密存本机，不写日志、不上传到别处。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.size(12.dp))
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            label = { Text("服务器地址") },
                            leadingIcon = { Icon(Icons.Filled.Cloud, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.size(10.dp))
                        OutlinedTextField(
                            value = user,
                            onValueChange = { user = it },
                            label = { Text(if (hasCredentials) "站点账号（已保存，重填可替换）" else "站点账号") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.size(10.dp))
                        OutlinedTextField(
                            value = pass,
                            onValueChange = { pass = it },
                            label = { Text(if (hasCredentials) "站点密码（已保存，重填可替换）" else "站点密码") },
                            singleLine = true,
                            visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPass = !showPass }) {
                                    Icon(
                                        imageVector = if (showPass) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (showPass) "隐藏密码" else "显示密码",
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.size(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { callbacks.onSaveCredentials(url, user, pass); user = ""; pass = "" },
                                modifier = Modifier.weight(1f),
                            ) { Text("保存账号") }
                            OutlinedButton(
                                onClick = callbacks.onClearCredentials,
                                modifier = Modifier.weight(1f),
                            ) { Text("清除凭据") }
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            if (hasCredentials) "当前状态：已保存凭据" else "当前状态：未保存凭据",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (hasCredentials) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.size(12.dp))
                        OutlinedTextField(
                            value = deviceName,
                            onValueChange = { deviceName = it },
                            label = { Text("设备名（冲突副本会显示）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                IconButton(onClick = { callbacks.onSaveDeviceName(deviceName) }) {
                                    Icon(Icons.Filled.Save, contentDescription = "保存设备名")
                                }
                            },
                        )
                    }
                }

                item(key = "appearance") {
                    SettingsCard(title = "编辑器外观", icon = Icons.Filled.Tune) {
                        Text("主题", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.size(8.dp))
                        OptionSegment(
                            options = listOf("日间" to "day", "夜间" to "night", "护眼" to "eye"),
                            selected = settings.theme,
                            onSelect = { callbacks.onUpdateSetting("editor.theme", it) },
                        )
                        Spacer(Modifier.size(12.dp))
                        SettingSwitchRow(
                            title = "跟随系统配色",
                            supporting = "Android 12+ 使用壁纸动态取色（Material You）；关闭或旧系统时使用应用内 fallback 配色。护眼模式始终保留绿色纸面。",
                            checked = settings.dynamicColor,
                            onCheckedChange = { callbacks.onUpdateSetting("theme.dynamicColor", it) },
                        )
                        Spacer(Modifier.size(12.dp))
                        Text("字体", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.size(8.dp))
                        OptionSegment(
                            options = listOf("无衬线" to "sans", "衬线" to "serif", "等宽" to "mono"),
                            selected = settings.fontFamily,
                            onSelect = { callbacks.onUpdateSetting("editor.fontFamily", it) },
                        )
                        Spacer(Modifier.size(16.dp))
                        SliderField(
                            label = "字号",
                            valueText = fontSize.roundToInt().toString(),
                            value = fontSize,
                            valueRange = 16f..28f,
                            steps = 11,
                            onValueChange = { fontSize = it },
                            onValueChangeFinished = { callbacks.onUpdateSetting("editor.fontSize", fontSize.roundToInt()) },
                        )
                        SliderField(
                            label = "行距",
                            valueText = String.format(Locale.ROOT, "%.1f", lineHeight),
                            value = lineHeight,
                            valueRange = 1.4f..2.2f,
                            steps = 7,
                            onValueChange = { lineHeight = it },
                            onValueChangeFinished = {
                                callbacks.onUpdateSetting("editor.lineHeight", (lineHeight * 10).roundToInt() / 10f)
                            },
                        )
                        SliderField(
                            label = "段间距",
                            valueText = String.format(Locale.ROOT, "%.1f", paragraphSpacing),
                            value = paragraphSpacing,
                            valueRange = 0f..1f,
                            steps = 9,
                            onValueChange = { paragraphSpacing = it },
                            onValueChangeFinished = {
                                callbacks.onUpdateSetting("editor.paragraphSpacing", (paragraphSpacing * 10).roundToInt() / 10f)
                            },
                        )
                        SettingSwitchRow(
                            title = "首行缩进",
                            supporting = "编辑器内以两个全角空格显示",
                            checked = settings.firstLineIndent,
                            onCheckedChange = { callbacks.onUpdateSetting("editor.firstLineIndent", it) },
                        )
                        SettingSwitchRow(
                            title = "显示快捷键栏",
                            supporting = "编辑页底部的标点与角色名快捷插入栏",
                            checked = settings.shortcutVisible,
                            onCheckedChange = { callbacks.onUpdateSetting("shortcut.visible", it) },
                        )
                        Text(
                            "段间距在移动端为近似显示；排版与导出严格按行处理。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item(key = "shortcuts") {
                    SettingsCard(title = "快捷键栏内容", icon = Icons.Filled.TextFields) {
                        Text(
                            "编辑页底部快捷栏的标点与角色名；可添加、删除、上移/下移调整顺序，修改后立即同步到所有设备。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.size(12.dp))
                        ShortcutListEditor(
                            title = "常用标点",
                            items = settings.punctuation,
                            maxItems = 30,
                            maxLen = 8,
                            placeholder = "添加标点（如：，）",
                            onChange = { callbacks.onUpdateSetting("shortcut.punctuation", it) },
                        )
                        Spacer(Modifier.size(12.dp))
                        ShortcutListEditor(
                            title = "角色名 / 常用名",
                            items = settings.names,
                            maxItems = 100,
                            maxLen = 40,
                            placeholder = "添加角色名",
                            onChange = { callbacks.onUpdateSetting("shortcut.names", it) },
                        )
                    }
                }

                item(key = "keymap") {
                    SettingsCard(title = "键盘快捷键（外接/桌面键盘）", icon = Icons.Filled.Keyboard) {
                        Text(
                            "仅在连接实体键盘时生效（Ctrl 或 Cmd）；手机触屏使用底部工具栏与快捷栏。与网页端 shortcut.keymap 同步。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.size(10.dp))
                        OutlinedTextField(value = saveKey, onValueChange = { saveKey = it }, label = { Text("保存") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.size(8.dp))
                        OutlinedTextField(value = findKey, onValueChange = { findKey = it }, label = { Text("查找") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.size(8.dp))
                        OutlinedTextField(value = formatKey, onValueChange = { formatKey = it }, label = { Text("一键排版") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.size(8.dp))
                        OutlinedTextField(value = undoKey, onValueChange = { undoKey = it }, label = { Text("撤销") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.size(8.dp))
                        OutlinedTextField(value = redoKey, onValueChange = { redoKey = it }, label = { Text("重做") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.size(12.dp))
                        FilledTonalButton(onClick = {
                            callbacks.onSaveKeymap(
                                ShortcutKeymap(
                                    save = saveKey.trim().ifEmpty { "Ctrl+S" },
                                    find = findKey.trim().ifEmpty { "Ctrl+F" },
                                    format = formatKey.trim().ifEmpty { "Ctrl+Shift+L" },
                                    undo = undoKey.trim().ifEmpty { "Ctrl+Z" },
                                    redo = redoKey.trim().ifEmpty { "Ctrl+Y" },
                                ),
                            )
                        }) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("保存键盘快捷键")
                        }
                    }
                }

                item(key = "export") {
                    SettingsCard(title = "导出默认选项", icon = Icons.Filled.FileUpload) {
                        val eo = settings.exportOptions
                        fun update(neo: ExportOptions) = callbacks.onUpdateExportOptions(neo)
                        Text("导出模板（TXT / Markdown / EPUB 共用）", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.size(8.dp))
                        OptionSegment(
                            options = listOf("默认" to "default", "七猫" to "qimao"),
                            selected = settings.exportTemplate,
                            onSelect = { callbacks.onUpdateSetting("export.template", it) },
                        )
                        Spacer(Modifier.size(12.dp))
                        OptionSwitchRow("包含大纲", eo.includeOutline) { update(eo.copy(includeOutline = it)) }
                        OptionSwitchRow("包含书名/作者/简介", eo.includeBookHeader) { update(eo.copy(includeBookHeader = it)) }
                        OptionSwitchRow("包含卷名", eo.includeVolumeTitles) { update(eo.copy(includeVolumeTitles = it)) }
                        OptionSwitchRow("包含章节标题", eo.includeChapterTitles) { update(eo.copy(includeChapterTitles = it)) }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            "TXT 离线导出与 DOCX/PDF 服务端导出共用这套选项。整本导出/备份在作品页「导出」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item(key = "ai") {
                    AiSettingsCard(callbacks)
                }

                item(key = "about") {
                    Text(
                        "写作台 Android ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                            "原生 Kotlin + Jetpack Compose · Material 3 Expressive · 非 WebView\n" +
                            "本地 Room + DataStore；离线可写，联网自动同步。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AiSettingsCard(callbacks: SettingsCallbacks) {
    var status by remember { mutableStateOf<AiStatusInfo?>(null) }
    var endpoint by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try {
            val s = callbacks.onLoadAiStatus()
            status = s
            endpoint = s.endpoint
            model = s.model
        } catch (e: Exception) {
            notice = "读取 AI 配置失败：${e.message ?: "网络错误"}"
        }
    }

    SettingsCard(title = "AI 辅助（生成 / 续写 / 润色）", icon = Icons.Filled.AutoFixHigh) {
        val s = status
        Text(
            when {
                s == null -> "读取中…"
                s.configured -> "已配置：${s.model}（${s.endpoint}）${if (s.hasKey) " · 已保存密钥" else " · 未设置密钥"}"
                else -> "未配置：AI 辅助不可用，不会发送任何内容"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (s?.configured == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.size(8.dp))
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it },
            label = { Text("模型端点（OpenAI 兼容，如 https://api.example.com/v1）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("模型名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text(if (s?.hasKey == true) "API 密钥（已保存，留空不修改）" else "API 密钥") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "密钥只提交给服务端保存（0600 文件），不回显、不入日志、不进备份；本应用不读取或复用 dsh 的模型凭据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        notice = ""
                        try {
                            val updated = callbacks.onSaveAiConfig(endpoint.trim(), model.trim(), apiKey.trim())
                            status = updated
                            apiKey = ""
                            notice = "AI 配置已保存到服务端（密钥不回显）。"
                        } catch (e: Exception) {
                            notice = "保存失败：${e.message ?: "网络错误"}"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && endpoint.isNotBlank() && model.isNotBlank(),
            ) { Text(if (busy) "处理中…" else "保存 AI 配置") }
            if (s?.configured == true) {
                Spacer(Modifier.size(8.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            try {
                                status = callbacks.onClearAiConfig()
                                endpoint = ""
                                model = ""
                                apiKey = ""
                                notice = "已清除 AI 配置。"
                            } catch (e: Exception) {
                                notice = "清除失败：${e.message ?: "网络错误"}"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                ) { Text("清除配置") }
            }
        }
        if (notice.isNotBlank()) {
            Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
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
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.size(14.dp))
            content()
        }
    }
}

@Composable
private fun OptionSegment(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (label, value) ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                label = { Text(label, maxLines = 1) },
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    supporting: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun OptionSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                modifier = Modifier.padding(start = 8.dp),
            )
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.padding(vertical = 1.dp),
    )
}

@Composable
private fun SliderField(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(Modifier.padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
        )
    }
}

/** P1-04：快捷栏条目编辑器（添加、删除、上移/下移），改动即时保存并同步。 */
@Composable
private fun ShortcutListEditor(
    title: String,
    items: List<String>,
    maxItems: Int,
    maxLen: Int,
    placeholder: String,
    onChange: (List<String>) -> Unit,
) {
    var local by remember(items) { mutableStateOf(items) }
    var draft by remember { mutableStateOf("") }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text("${local.size}/$maxItems", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        local.forEachIndexed { index, item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    item,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        if (index > 0) {
                            val next = local.toMutableList()
                            val tmp = next[index]
                            next[index] = next[index - 1]
                            next[index - 1] = tmp
                            local = next
                            onChange(next)
                        }
                    },
                    enabled = index > 0,
                ) { Icon(Icons.Filled.ArrowUpward, contentDescription = "上移") }
                IconButton(
                    onClick = {
                        if (index < local.lastIndex) {
                            val next = local.toMutableList()
                            val tmp = next[index]
                            next[index] = next[index + 1]
                            next[index + 1] = tmp
                            local = next
                            onChange(next)
                        }
                    },
                    enabled = index < local.lastIndex,
                ) { Icon(Icons.Filled.ArrowDownward, contentDescription = "下移") }
                IconButton(
                    onClick = {
                        val next = local.filterIndexed { i, _ -> i != index }
                        local = next
                        onChange(next)
                    },
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        Spacer(Modifier.size(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(maxLen) },
                label = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(
                onClick = {
                    val v = draft.trim()
                    if (v.isNotEmpty() && local.size < maxItems && v !in local) {
                        val next = local + v
                        local = next
                        draft = ""
                        onChange(next)
                    }
                },
                enabled = draft.isNotBlank() && local.size < maxItems,
            ) { Text("添加") }
        }
    }
}
