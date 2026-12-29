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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.BuildConfig
import site.yuyu.xiezuotai.domain.ExportOptions
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val settings by vm.settings.collectAsState()
    val serverUrl by vm.serverUrl.collectAsState()
    val deviceNameSaved by vm.deviceName.collectAsState()
    val hasCreds by vm.hasCredentials.collectAsState()
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf(serverUrl) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf(deviceNameSaved) }
    var message by remember { mutableStateOf<String?>(null) }
    var fontSize by remember { mutableStateOf(settings.fontSize.toFloat()) }
    var lineHeight by remember { mutableStateOf(settings.lineHeight) }
    var paragraphSpacing by remember { mutableStateOf(settings.paragraphSpacing) }
    var punctText by remember { mutableStateOf(settings.punctuation.joinToString("\n")) }
    var namesText by remember { mutableStateOf(settings.names.joinToString("\n")) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("站点账号（仅 basic auth 一层）", fontWeight = FontWeight.SemiBold)
                        Text(
                            "地址填站点 /write/ 的完整前缀；账号密码与浏览器打开 /dsh 用的是同一套。账号密码用 Android Keystore 加密存本机，不写日志、不上传到别处。",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("服务器地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = user, onValueChange = { user = it }, label = { Text(if (hasCreds) "站点账号（已保存，重填可替换）" else "站点账号") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pass, onValueChange = { pass = it },
                            label = { Text(if (hasCreds) "站点密码（已保存，重填可替换）" else "站点密码") },
                            singleLine = true, visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row {
                            Button(onClick = {
                                scope.launch {
                                    try {
                                        vm.saveCredentials(url, user, pass)
                                        user = ""
                                        pass = ""
                                        message = "账号密码已加密保存。点「同步」把云端数据拉下来。"
                                    } catch (e: Exception) {
                                        message = e.message ?: "保存失败"
                                    }
                                }
                            }) { Text("保存账号密码") }
                            Spacer(Modifier.height(0.dp))
                            TextButton(onClick = {
                                scope.launch {
                                    vm.clearCredentials()
                                    message = "已清除本机保存的账号密码。"
                                }
                            }) { Text("清除凭据") }
                        }
                        Text(if (hasCreds) "当前状态：已保存凭据" else "当前状态：未保存凭据", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = deviceName, onValueChange = { deviceName = it }, label = { Text("设备名（冲突副本会显示）") },
                                singleLine = true, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { scope.launch { vm.saveDeviceName(deviceName); message = "设备名已保存。" } }) { Text("保存") }
                        }
                    }
                }
            }

            item { SyncBar(vm) }

            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("编辑器外观", fontWeight = FontWeight.SemiBold)
                        Text("主题", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            ThemeOption("日间", settings.theme == "day", Modifier.weight(1f)) {
                                scope.launch { vm.updateSetting("editor.theme", "day") }
                            }
                            ThemeOption("夜间", settings.theme == "night", Modifier.weight(1f)) {
                                scope.launch { vm.updateSetting("editor.theme", "night") }
                            }
                            ThemeOption("护眼", settings.theme == "eye", Modifier.weight(1f)) {
                                scope.launch { vm.updateSetting("editor.theme", "eye") }
                            }
                        }
                        Text("字体", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            ThemeOption("无衬线", settings.fontFamily == "sans", Modifier.weight(1f)) {
                                scope.launch { vm.updateSetting("editor.fontFamily", "sans") }
                            }
                            ThemeOption("衬线", settings.fontFamily == "serif", Modifier.weight(1f)) {
                                scope.launch { vm.updateSetting("editor.fontFamily", "serif") }
                            }
                            ThemeOption("等宽", settings.fontFamily == "mono", Modifier.weight(1f)) {
                                scope.launch { vm.updateSetting("editor.fontFamily", "mono") }
                            }
                        }
                        Text("字号：${fontSize.roundToInt()}", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        Slider(
                            value = fontSize, onValueChange = { fontSize = it }, valueRange = 16f..28f, steps = 11,
                            onValueChangeFinished = { scope.launch { vm.updateSetting("editor.fontSize", fontSize.roundToInt()) } },
                        )
                        Text("行距：${lineHeight}", fontSize = 13.sp)
                        Slider(
                            value = lineHeight, onValueChange = { lineHeight = it }, valueRange = 1.4f..2.2f, steps = 7,
                            onValueChangeFinished = { scope.launch { vm.updateSetting("editor.lineHeight", (lineHeight * 10).roundToInt() / 10f) } },
                        )
                        Text("段间距：${paragraphSpacing}", fontSize = 13.sp)
                        Slider(
                            value = paragraphSpacing, onValueChange = { paragraphSpacing = it }, valueRange = 0f..1f, steps = 9,
                            onValueChangeFinished = { scope.launch { vm.updateSetting("editor.paragraphSpacing", (paragraphSpacing * 10).roundToInt() / 10f) } },
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("首行缩进（编辑器内以两个全角空格显示）", modifier = Modifier.weight(1f), fontSize = 14.sp)
                            Switch(checked = settings.firstLineIndent, onCheckedChange = {
                                scope.launch { vm.updateSetting("editor.firstLineIndent", it) }
                            })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("显示快捷键栏", modifier = Modifier.weight(1f), fontSize = 14.sp)
                            Switch(checked = settings.shortcutVisible, onCheckedChange = {
                                scope.launch { vm.updateSetting("shortcut.visible", it) }
                            })
                        }
                        Text(
                            "说明：段间距在移动端为近似显示；排版与导出严格按行处理。",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("快捷键栏内容", fontWeight = FontWeight.SemiBold)
                        Text("常用标点（每行一个，最多 30 项）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                        OutlinedTextField(value = punctText, onValueChange = { punctText = it }, modifier = Modifier.fillMaxWidth(), maxLines = 6)
                        Spacer(Modifier.height(8.dp))
                        Text("角色名 / 常用名（每行一个，最多 100 项）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(value = namesText, onValueChange = { namesText = it }, modifier = Modifier.fillMaxWidth(), maxLines = 6)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            scope.launch {
                                val punct = punctText.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(30).map { it.take(8) }
                                val names = namesText.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(100).map { it.take(40) }
                                vm.updateSetting("shortcut.punctuation", punct)
                                vm.updateSetting("shortcut.names", names)
                                message = "快捷键栏已保存。"
                            }
                        }) { Text("保存快捷键栏") }
                    }
                }
            }

            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("导出默认选项", fontWeight = FontWeight.SemiBold)
                        val eo = settings.exportOptions
                        fun update(neo: ExportOptions) {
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
                        }
                        CheckRow("包含大纲", eo.includeOutline) { update(eo.copy(includeOutline = it)) }
                        CheckRow("包含书名/作者/简介", eo.includeBookHeader) { update(eo.copy(includeBookHeader = it)) }
                        CheckRow("包含卷名", eo.includeVolumeTitles) { update(eo.copy(includeVolumeTitles = it)) }
                        CheckRow("包含章节标题", eo.includeChapterTitles) { update(eo.copy(includeChapterTitles = it)) }
                        Text("TXT 离线导出与 DOCX/PDF 服务端导出共用这套选项。整本导出/备份在作品页「导出」。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            item {
                Text(
                    "写作台 Android ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                        "原生 Kotlin + Jetpack Compose，非 WebView；本地 Room + DataStore；离线可写，联网自动同步。",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    message?.let { MessageDialog(title = "提示", message = it, onDismiss = { message = null }) }
}

@Composable
private fun ThemeOption(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier = modifier.clickable { onClick() }, verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 14.sp)
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, fontSize = 14.sp)
    }
}
