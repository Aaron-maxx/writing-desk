package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.data.AppSettings
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.data.SnapshotEntity
import site.yuyu.xiezuotai.domain.countWords
import site.yuyu.xiezuotai.domain.formatDateTime
import site.yuyu.xiezuotai.domain.formatLongDateTime
import site.yuyu.xiezuotai.domain.formatText
import site.yuyu.xiezuotai.domain.normalizeNewlines
import site.yuyu.xiezuotai.domain.snapshotReasonLabel
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    vm: AppViewModel,
    chapterId: String,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val chapters by vm.chapters.collectAsState()
    val chapter = chapters.firstOrNull { it.id == chapterId && it.deletedAt == null }
    if (chapter == null) {
        Column(Modifier.padding(24.dp)) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("章节不存在或已删除。若它是刚从云端删除的，冲突副本可在「冲突」里查看。")
        }
        return
    }
    EditorContent(vm, chapter, chapters, onBack, onOpenSettings)
}

private class EditorHistory {
    data class Snap(val text: String, val start: Int, val end: Int)
    private val undoStack = ArrayDeque<Snap>()
    private val redoStack = ArrayDeque<Snap>()

    fun record(prev: TextFieldValue) {
        undoStack.addLast(Snap(prev.text, prev.selection.start, prev.selection.end))
        while (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo(current: TextFieldValue): TextFieldValue? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(Snap(current.text, current.selection.start, current.selection.end))
        while (redoStack.size > 100) redoStack.removeFirst()
        return toValue(undoStack.removeLast())
    }

    fun redo(current: TextFieldValue): TextFieldValue? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(Snap(current.text, current.selection.start, current.selection.end))
        while (undoStack.size > 100) undoStack.removeFirst()
        return toValue(redoStack.removeLast())
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()
    fun canRedo(): Boolean = redoStack.isNotEmpty()
    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    private fun toValue(s: Snap): TextFieldValue {
        val len = s.text.length
        return TextFieldValue(
            text = s.text,
            selection = TextRange(s.start.coerceIn(0, len), s.end.coerceIn(0, len)),
        )
    }
}

private fun normalizeTextFieldValue(v: TextFieldValue): TextFieldValue {
    if (!v.text.contains('\r')) return v
    val text = v.text
    val crBefore = IntArray(text.length + 1)
    var c = 0
    for (i in text.indices) {
        if (text[i] == '\r') c++
        crBefore[i + 1] = c
    }
    val newText = text.replace("\r", "")
    fun map(o: Int): Int {
        val off = o.coerceIn(0, text.length)
        return (off - crBefore[off]).coerceIn(0, newText.length)
    }
    val start = map(v.selection.start)
    val end = map(v.selection.end)
    return TextFieldValue(text = newText, selection = TextRange(start, end), composition = null)
}

private fun findMatches(text: String, query: String, matchCase: Boolean): List<IntRange> {
    if (query.isEmpty()) return emptyList()
    val out = ArrayList<IntRange>()
    var from = 0
    while (from <= text.length - query.length) {
        val idx = text.indexOf(query, from, ignoreCase = !matchCase)
        if (idx < 0) break
        out.add(idx..(idx + query.length - 1))
        from = idx + query.length
    }
    return out
}

private class EditorVisualTransformation(
    private val indent: Boolean,
    private val matches: List<IntRange>,
    private val currentMatch: Int,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val original = text.text
        if ((!indent || original.isEmpty()) && matches.isEmpty()) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val sb = StringBuilder(original.length + 8)
        val offsets = IntArray(original.length + 1)
        if (indent && original.isNotEmpty()) {
            sb.append("\u3000\u3000")
            offsets[0] = sb.length
        }
        for (i in original.indices) {
            sb.append(original[i])
            offsets[i + 1] = sb.length
            if (indent && original[i] == '\n' && i < original.length - 1) {
                sb.append("\u3000\u3000")
            }
        }
        val annotated = buildAnnotatedString {
            append(sb.toString())
            matches.forEachIndexed { idx, r ->
                val sOff = offsets[r.first.coerceIn(0, original.length)]
                val eOff = offsets[(r.last + 1).coerceIn(0, original.length)]
                if (eOff > sOff) {
                    addStyle(
                        SpanStyle(background = if (idx == currentMatch) Color(0x99FFB300) else Color(0x55FFC107)),
                        sOff, eOff,
                    )
                }
            }
        }
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = offsets[offset.coerceIn(0, original.length)]
            override fun transformedToOriginal(offset: Int): Int {
                val t = offset.coerceIn(0, sb.length)
                var lo = 0
                var hi = original.length
                while (lo < hi) {
                    val mid = (lo + hi + 1) / 2
                    if (offsets[mid] <= t) lo = mid else hi = mid - 1
                }
                return lo
            }
        }
        return TransformedText(annotated, mapping)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorContent(
    vm: AppViewModel,
    chapter: ChapterEntity,
    chapters: List<ChapterEntity>,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val chapterId = chapter.id
    val settings by vm.settings.collectAsState()
    val daily by vm.daily.collectAsState()
    val pending by vm.pendingCount.collectAsState()
    val saved by vm.editorSaved.collectAsState()
    val reloadTick by vm.editorReloadTick.collectAsState()
    val snapshots by vm.snapshots.collectAsState()
    val scope = rememberCoroutineScope()

    var textFieldValue by remember(chapterId) { mutableStateOf(TextFieldValue(chapter.content)) }
    val history = remember(chapterId) { EditorHistory() }
    var historyVersion by remember(chapterId) { mutableStateOf(0) }
    var lastTick by remember(chapterId) { mutableStateOf(reloadTick) }

    var menuOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var currentMatch by remember { mutableStateOf(0) }
    var historyOpen by remember { mutableStateOf(false) }
    var previewSnapshot by remember { mutableStateOf<SnapshotEntity?>(null) }
    var manualOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var formatPreview by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmReplaceAll by remember { mutableStateOf(false) }

    LaunchedEffect(chapterId) {
        vm.beginEditor(chapterId, chapter.content)
        vm.rememberPosition(chapter.bookId, chapterId)
    }

    LaunchedEffect(reloadTick) {
        if (reloadTick != lastTick) {
            lastTick = reloadTick
            val latest = chapters.firstOrNull { it.id == chapterId }
            if (latest != null && latest.deletedAt == null && saved && latest.content != textFieldValue.text) {
                textFieldValue = TextFieldValue(latest.content)
                history.clear()
                historyVersion++
            }
        }
    }

    val matches = remember(textFieldValue.text, query, matchCase) { findMatches(textFieldValue.text, query, matchCase) }
    LaunchedEffect(query, matchCase) { currentMatch = 0 }
    val activeIndex = if (matches.isEmpty()) -1 else currentMatch.coerceIn(0, matches.lastIndex)

    fun applyTextChange(newValue: TextFieldValue, recordHistory: Boolean = true) {
        val normalized = normalizeTextFieldValue(newValue)
        if (normalized.text == textFieldValue.text) {
            textFieldValue = normalized
            return
        }
        if (recordHistory) history.record(textFieldValue)
        textFieldValue = normalized
        historyVersion++
        vm.onEditorTextChanged(chapterId, normalized.text)
    }

    fun insertAtCursor(s: String) {
        val sel = textFieldValue.selection
        val start = sel.min.coerceIn(0, textFieldValue.text.length)
        val end = sel.max.coerceIn(0, textFieldValue.text.length)
        val newText = textFieldValue.text.replaceRange(start, end, s)
        applyTextChange(TextFieldValue(newText, selection = TextRange(start + s.length)))
    }

    fun selectMatch(index: Int) {
        val r = matches.getOrNull(index) ?: return
        textFieldValue = textFieldValue.copy(selection = TextRange(r.first, r.last + 1))
    }

    fun findNext() {
        if (matches.isEmpty()) return
        val next = if (activeIndex < 0) 0 else (activeIndex + 1) % matches.size
        currentMatch = next
        selectMatch(next)
    }

    fun findPrev() {
        if (matches.isEmpty()) return
        val prev = (activeIndex - 1 + matches.size) % matches.size
        currentMatch = prev
        selectMatch(prev)
    }

    fun replaceCurrent() {
        val r = matches.getOrNull(activeIndex) ?: return
        val text = textFieldValue.text
        val newText = text.replaceRange(r.first, r.last + 1, replacement)
        applyTextChange(TextFieldValue(newText, selection = TextRange(r.first + replacement.length)))
    }

    fun replaceAllMatches() {
        if (matches.isEmpty()) return
        val text = textFieldValue.text
        val sb = StringBuilder(text.length)
        var last = 0
        for (r in matches) {
            sb.append(text, last, r.first)
            sb.append(replacement)
            last = r.last + 1
        }
        sb.append(text, last, text.length)
        applyTextChange(TextFieldValue(sb.toString(), selection = TextRange(sb.length)))
        currentMatch = 0
    }

    val transformation = remember(settings.firstLineIndent, matches, activeIndex) {
        EditorVisualTransformation(settings.firstLineIndent, matches, activeIndex)
    }
    val fontFamily = when (settings.fontFamily) {
        "serif" -> FontFamily.Serif
        "mono" -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }
    val lineHeightSp = settings.fontSize * (settings.lineHeight + settings.paragraphSpacing * 0.5f)

    val liveWc = countWords(textFieldValue.text)
    val otherBody = chapters.filter {
        it.bookId == chapter.bookId && it.kind == "body" && it.deletedAt == null && it.id != chapterId
    }.sumOf { it.wordCount }
    val bookWords = otherBody + liveWc
    val speed = if (daily.activeMs > 0) (daily.added / (daily.activeMs / 60000.0)).roundToInt() else 0

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(chapter.title.ifBlank { "未命名" }, maxLines = 1) },
                navigationIcon = { TextButton(onClick = { vm.flushEditorAsync(); onBack() }) { Text("返回") } },
                actions = {
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("菜单") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("历史版本") }, onClick = {
                                menuOpen = false
                                scope.launch { vm.flushEditor() }
                                historyOpen = true
                            })
                            DropdownMenuItem(text = { Text("保存手动快照") }, onClick = { menuOpen = false; manualOpen = true })
                            DropdownMenuItem(text = { Text("查找替换") }, onClick = { menuOpen = false; searchOpen = true })
                            DropdownMenuItem(text = { Text("一键排版") }, onClick = {
                                menuOpen = false
                                val formatted = formatText(textFieldValue.text)
                                if (formatted == normalizeNewlines(textFieldValue.text)) {
                                    message = "已是规范格式，无需调整。"
                                } else {
                                    formatPreview = formatted
                                }
                            })
                            DropdownMenuItem(text = { Text("重命名章节") }, onClick = {
                                menuOpen = false
                                renameOpen = true
                            })
                            DropdownMenuItem(text = { Text("设置") }, onClick = {
                                menuOpen = false
                                vm.flushEditorAsync()
                                onOpenSettings()
                            })
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SyncBar(vm)
            if (searchOpen) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, label = { Text("查找") },
                            singleLine = true, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { searchOpen = false }) { Text("关闭") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = replacement, onValueChange = { replacement = it }, label = { Text("替换为") },
                            singleLine = true, modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (matches.isEmpty()) "0 / 0" else "${activeIndex + 1} / ${matches.size}", fontSize = 13.sp)
                        TextButton(onClick = { matchCase = !matchCase }) { Text(if (matchCase) "区分大小写：开" else "区分大小写：关") }
                        TextButton(onClick = { findPrev() }) { Text("上一处") }
                        TextButton(onClick = { findNext() }) { Text("下一处") }
                        TextButton(onClick = { replaceCurrent() }) { Text("替换") }
                        TextButton(onClick = { confirmReplaceAll = true }) { Text("全部替换") }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "本章 $liveWc 字 · 全书 $bookWords 字 · 今日 +${daily.added} · $speed 字/分",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                Text(
                    if (saved) "已保存" else "待保存",
                    fontSize = 12.sp,
                    color = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            if (pending > 0) {
                Text("待同步 $pending 条", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
            }
            DividerLine()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                BasicTextField(
                    value = textFieldValue,
                    onValueChange = { newValue -> applyTextChange(newValue) },
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                    textStyle = TextStyle(
                        fontSize = settings.fontSize.sp,
                        lineHeight = lineHeightSp.sp,
                        fontFamily = fontFamily,
                        color = MaterialTheme.colorScheme.onBackground,
                    ),
                    visualTransformation = transformation,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { innerTextField ->
                        Box(Modifier.fillMaxSize()) {
                            if (textFieldValue.text.isEmpty()) {
                                Text("开始写作…", fontSize = settings.fontSize.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            innerTextField()
                        }
                    },
                )
            }
            DividerLine()
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    val v = history.undo(textFieldValue)
                    if (v != null) {
                        historyVersion++
                        textFieldValue = v
                        vm.onEditorTextChanged(chapterId, v.text)
                    }
                }) { Text("撤销") }
                TextButton(onClick = {
                    val v = history.redo(textFieldValue)
                    if (v != null) {
                        historyVersion++
                        textFieldValue = v
                        vm.onEditorTextChanged(chapterId, v.text)
                    }
                }) { Text("重做") }
                if (settings.shortcutVisible) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        settings.punctuation.forEach { p ->
                            TextButton(onClick = { insertAtCursor(p) }) { Text(p) }
                        }
                        settings.names.forEach { n ->
                            TextButton(onClick = { insertAtCursor(n) }) { Text(n, maxLines = 1) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }

    if (confirmReplaceAll) {
        AlertDialog(
            onDismissRequest = { confirmReplaceAll = false },
            title = { Text("全部替换") },
            text = { Text("将替换 ${matches.size} 处「$query」为「$replacement」。可用「撤销」一次恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReplaceAll = false
                    replaceAllMatches()
                }) { Text("替换 ${matches.size} 处") }
            },
            dismissButton = { TextButton(onClick = { confirmReplaceAll = false }) { Text("取消") } },
        )
    }

    if (historyOpen) {
        val chapterSnaps = snapshots.filter { it.chapterId == chapterId && it.deletedAt == null }
        AlertDialog(
            onDismissRequest = { historyOpen = false },
            title = { Text("历史版本（最近 ${chapterSnaps.size} 条）") },
            text = {
                Column(Modifier.height(360.dp).verticalScroll(rememberScrollState())) {
                    if (chapterSnaps.isEmpty()) Text("还没有历史版本。可以点「菜单 → 保存手动快照」。")
                    chapterSnaps.take(100).forEach { s ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text("${formatLongDateTime(s.createdAt)} · ${snapshotReasonLabel(s.reason)} · ${s.wordCount} 字", fontSize = 13.sp)
                            if (s.note.isNotBlank()) Text("备注：${s.note}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row {
                                TextButton(onClick = { previewSnapshot = s }) { Text("预览") }
                            }
                            DividerLine()
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { historyOpen = false }) { Text("关闭") } },
        )
    }

    previewSnapshot?.let { snap ->
        AlertDialog(
            onDismissRequest = { previewSnapshot = null },
            title = { Text("${snapshotReasonLabel(snap.reason)} · ${formatDateTime(snap.createdAt)} · ${snap.wordCount} 字") },
            text = { Text(snap.content, modifier = Modifier.height(320.dp).verticalScroll(rememberScrollState()), fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val restored = vm.restoreSnapshot(snap.id, textFieldValue.text)
                        if (restored != null) {
                            history.clear()
                            historyVersion++
                            textFieldValue = TextFieldValue(restored, selection = TextRange(restored.length))
                            previewSnapshot = null
                            historyOpen = false
                            message = "已恢复到所选版本；恢复前正文已自动保存为快照。"
                        } else {
                            message = "恢复失败：章节或快照不存在。"
                        }
                    }
                }) { Text("恢复此版本") }
            },
            dismissButton = { TextButton(onClick = { previewSnapshot = null }) { Text("关闭") } },
        )
    }

    if (manualOpen) {
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { manualOpen = false },
            title = { Text("保存手动快照") },
            text = {
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("备注（可选）") }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    manualOpen = false
                    scope.launch {
                        vm.manualSnapshot(chapterId, textFieldValue.text, note)
                        message = "已保存手动历史版本。"
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { manualOpen = false }) { Text("取消") } },
        )
    }

    if (renameOpen) {
        var title by remember(chapter.title) { mutableStateOf(chapter.title) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("重命名章节") },
            text = {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("章节标题") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    renameOpen = false
                    scope.launch { vm.renameChapter(chapterId, title) }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("取消") } },
        )
    }

    formatPreview?.let { preview ->
        val changed = countWords(preview) - countWords(textFieldValue.text)
        AlertDialog(
            onDismissRequest = { formatPreview = null },
            title = { Text("一键排版预览") },
            text = {
                Column {
                    Text("应用前会自动保存一条「排版前快照」，可用撤销恢复。字数变化：$changed", fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(preview.take(4000), modifier = Modifier.height(320.dp).verticalScroll(rememberScrollState()), fontSize = 14.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val formatted = preview
                    formatPreview = null
                    scope.launch {
                        vm.snapshotBeforeFormat(chapterId, textFieldValue.text)
                        history.record(textFieldValue)
                        historyVersion++
                        textFieldValue = TextFieldValue(formatted, selection = TextRange(formatted.length))
                        vm.onEditorTextChanged(chapterId, formatted)
                        vm.flushEditor()
                        message = "已应用排版。"
                    }
                }) { Text("应用") }
            },
            dismissButton = { TextButton(onClick = { formatPreview = null }) { Text("取消") } },
        )
    }

    message?.let { MessageDialog(title = "提示", message = it, onDismiss = { message = null }) }
}
