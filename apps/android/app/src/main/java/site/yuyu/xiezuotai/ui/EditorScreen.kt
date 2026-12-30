@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.SyncUiState
import site.yuyu.xiezuotai.data.AppSettings
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.data.DailyStatEntity
import site.yuyu.xiezuotai.data.SnapshotEntity
import site.yuyu.xiezuotai.domain.countWords
import site.yuyu.xiezuotai.domain.AiStatusInfo
import site.yuyu.xiezuotai.domain.RichDocInfo
import site.yuyu.xiezuotai.domain.richDocPreviewLines
import site.yuyu.xiezuotai.domain.formatDateTime
import site.yuyu.xiezuotai.domain.formatLongDateTime
import site.yuyu.xiezuotai.domain.formatText
import site.yuyu.xiezuotai.domain.normalizeNewlines
import site.yuyu.xiezuotai.domain.parseShortcut
import site.yuyu.xiezuotai.domain.snapshotReasonLabel
import kotlin.math.roundToInt

/**
 * 编辑器的外部动作集合。界面本身不直接持有 ViewModel，便于用假数据做截图测试。
 */
interface EditorActions {
    fun beginEditor(chapterId: String, initialText: String) {}
    suspend fun rememberPosition(bookId: String, chapterId: String) {}
    fun onEditorTextChanged(chapterId: String, text: String) {}
    fun flushEditorAsync() {}
    suspend fun flushEditor() {}
    suspend fun manualSnapshot(chapterId: String, text: String, note: String): Boolean = true
    suspend fun restoreSnapshot(snapshotId: String, liveText: String): String? = null
    suspend fun mergeText(chapterId: String, liveText: String, mergedText: String): String? = null
    suspend fun snapshotBeforeFormat(chapterId: String, text: String) {}
    suspend fun renameChapter(id: String, title: String) {}
    fun onSync() {}
    fun onBack() {}
    fun onOpenSettings() {}
    fun openChapter(chapterId: String) {}
    fun showMessage(message: String) {}
    suspend fun aiStatus(): AiStatusInfo = AiStatusInfo()
    suspend fun aiAssist(action: String, text: String, instruction: String, context: String): String = ""
    suspend fun fetchRichDoc(chapterId: String): RichDocInfo? = null
}

@Composable
fun EditorScreen(
    vm: AppViewModel,
    messenger: Messenger,
    chapterId: String,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenChapter: (String) -> Unit = {},
) {
    val chapters by vm.chapters.collectAsState()
    val chapter = chapters.firstOrNull { it.id == chapterId && it.deletedAt == null }
    if (chapter == null) {
        MissingChapterScreen(onBack = onBack)
        return
    }
    val settings by vm.settings.collectAsState()
    val daily by vm.daily.collectAsState()
    val pending by vm.pendingCount.collectAsState()
    val saved by vm.editorSaved.collectAsState()
    val reloadTick by vm.editorReloadTick.collectAsState()
    val snapshots by vm.snapshots.collectAsState()
    val sync by vm.syncState.collectAsState()
    val hasCreds by vm.hasCredentials.collectAsState()
    val scope = rememberCoroutineScope()

    val actions = remember(vm, messenger, onBack, onOpenSettings, onOpenChapter, scope) {
        object : EditorActions {
            override fun beginEditor(chapterId: String, initialText: String) = vm.beginEditor(chapterId, initialText)
            override suspend fun rememberPosition(bookId: String, chapterId: String) = vm.rememberPosition(bookId, chapterId)
            override fun onEditorTextChanged(chapterId: String, text: String) = vm.onEditorTextChanged(chapterId, text)
            override fun flushEditorAsync() = vm.flushEditorAsync()
            override suspend fun flushEditor() = vm.flushEditor()
            override suspend fun manualSnapshot(chapterId: String, text: String, note: String): Boolean =
                vm.manualSnapshot(chapterId, text, note)
            override suspend fun restoreSnapshot(snapshotId: String, liveText: String): String? =
                vm.restoreSnapshot(snapshotId, liveText)
            override suspend fun mergeText(chapterId: String, liveText: String, mergedText: String): String? =
                vm.mergeChapterText(chapterId, liveText, mergedText)
            override suspend fun snapshotBeforeFormat(chapterId: String, text: String) =
                vm.snapshotBeforeFormat(chapterId, text)
            override suspend fun renameChapter(id: String, title: String) = vm.renameChapter(id, title)
            override fun onSync() = vm.syncNow(manual = true)
            override fun onBack() {
                vm.flushEditorAsync()
                onBack()
            }
            override fun onOpenSettings() {
                vm.flushEditorAsync()
                onOpenSettings()
            }
            override fun openChapter(chapterId: String) = onOpenChapter(chapterId)
            override fun showMessage(message: String) = messenger.show(message)
            override suspend fun aiStatus(): AiStatusInfo = vm.aiStatus()
            override suspend fun aiAssist(action: String, text: String, instruction: String, context: String): String =
                vm.aiAssist(action, text, instruction, context)
            override suspend fun fetchRichDoc(chapterId: String): RichDocInfo? = vm.fetchRichDoc(chapterId)
        }
    }

    EditorContent(
        chapter = chapter,
        chapters = chapters,
        settings = settings,
        daily = daily,
        pending = pending,
        saved = saved,
        reloadTick = reloadTick,
        snapshots = snapshots,
        sync = sync,
        hasCredentials = hasCreds,
        snackbarHostState = messenger.hostState,
        actions = actions,
    )
}

@Composable
private fun MissingChapterScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("章节") },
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
                icon = Icons.Filled.Description,
                title = "章节不存在或已删除",
                message = "若它是刚从云端删除的，冲突副本可在「冲突」里查看。",
                actionLabel = "返回",
                onAction = onBack,
            )
        }
    }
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
    private val currentMatchColor: Color,
    private val matchColor: Color,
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
                        SpanStyle(background = if (idx == currentMatch) currentMatchColor else matchColor),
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

@Composable
fun EditorContent(
    chapter: ChapterEntity,
    chapters: List<ChapterEntity>,
    settings: AppSettings,
    daily: DailyStatEntity,
    pending: Int,
    saved: Boolean,
    reloadTick: Int,
    snapshots: List<SnapshotEntity>,
    sync: SyncUiState,
    hasCredentials: Boolean,
    snackbarHostState: SnackbarHostState,
    actions: EditorActions,
) {
    val chapterId = chapter.id
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var textFieldValue by remember(chapterId) { mutableStateOf(TextFieldValue(chapter.content)) }
    val history = remember(chapterId) { EditorHistory() }
    var historyVersion by remember(chapterId) { mutableStateOf(0) }
    var lastTick by remember(chapterId) { mutableStateOf(reloadTick) }
    var editorHasFocus by remember { mutableStateOf(false) }
    var restoreEditorFocus by remember { mutableStateOf(false) }

    var menuOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var currentMatch by remember { mutableStateOf(0) }
    var historyOpen by remember { mutableStateOf(false) }
    var previewSnapshot by remember { mutableStateOf<SnapshotEntity?>(null) }
    var compareSnapshot by remember { mutableStateOf<SnapshotEntity?>(null) }
    var manualOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var formatPreview by remember { mutableStateOf<String?>(null) }
    var confirmReplaceAll by remember { mutableStateOf(false) }
    var aiOpen by remember { mutableStateOf(false) }
    var aiAction by remember { mutableStateOf("continue") }
    var aiInstruction by remember { mutableStateOf("") }
    var aiResult by remember { mutableStateOf("") }
    var aiBusy by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf("") }
    var aiStatus by remember { mutableStateOf<AiStatusInfo?>(null) }
    var richPreviewLines by remember { mutableStateOf<List<String>?>(null) }
    var richPreviewTitle by remember { mutableStateOf("") }
    var richLoading by remember { mutableStateOf(false) }
    var shortcutsExpanded by rememberSaveable { mutableStateOf(true) }
    fun notify(text: String) {
        actions.showMessage(text)
    }

    LaunchedEffect(chapterId) {
        actions.beginEditor(chapterId, chapter.content)
        actions.rememberPosition(chapter.bookId, chapterId)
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
        actions.onEditorTextChanged(chapterId, normalized.text)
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

    fun undo() {
        val v = history.undo(textFieldValue)
        if (v != null) {
            historyVersion++
            textFieldValue = v
            actions.onEditorTextChanged(chapterId, v.text)
        }
    }

    fun redo() {
        val v = history.redo(textFieldValue)
        if (v != null) {
            historyVersion++
            textFieldValue = v
            actions.onEditorTextChanged(chapterId, v.text)
        }
    }

    val currentMatchColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    val matchColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
    val transformation = remember(settings.firstLineIndent, matches, activeIndex, currentMatchColor, matchColor) {
        EditorVisualTransformation(settings.firstLineIndent, matches, activeIndex, currentMatchColor, matchColor)
    }
    val fontFamily = when (settings.fontFamily) {
        "serif" -> FontFamily.Serif
        "mono" -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }
    val lineHeightSp = settings.fontSize * (settings.lineHeight + settings.paragraphSpacing * 0.5f)
    val editorTextStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = settings.fontSize.sp,
        lineHeight = lineHeightSp.sp,
        fontFamily = fontFamily,
        color = MaterialTheme.colorScheme.onSurface,
    )

    val liveWc = countWords(textFieldValue.text)
    val otherBody = chapters.filter {
        it.bookId == chapter.bookId && it.kind == "body" && it.deletedAt == null && it.id != chapterId
    }.sumOf { it.wordCount }
    val bookWords = otherBody + liveWc
    val speed = if (daily.activeMs > 0) (daily.added / (daily.activeMs / 60000.0)).roundToInt() else 0

    val motionScheme = MaterialTheme.motionScheme

    // 保留 historyVersion 读取，保证撤销/重做按钮的 enabled 状态随历史栈更新
    val canUndo = historyVersion >= 0 && history.canUndo()
    val canRedo = historyVersion >= 0 && history.canRedo()

    val anySheetOpen = searchOpen || historyOpen || formatPreview != null || manualOpen || renameOpen || confirmReplaceAll ||
        previewSnapshot != null || compareSnapshot != null
    LaunchedEffect(anySheetOpen) {
        if (!anySheetOpen && restoreEditorFocus) {
            restoreEditorFocus = false
            delay(80)
            focusRequester.requestFocus()
        }
    }

    fun openSearch() {
        restoreEditorFocus = editorHasFocus
        searchOpen = true
    }

    fun openHistory() {
        restoreEditorFocus = editorHasFocus
        scope.launch {
            actions.flushEditor()
            historyOpen = true
        }
    }

    fun openFormatPreview() {
        restoreEditorFocus = editorHasFocus
        val formatted = formatText(textFieldValue.text)
        if (formatted == normalizeNewlines(textFieldValue.text)) {
            notify("已是规范格式，无需调整。")
        } else {
            formatPreview = formatted
        }
    }

    // P1-04：外接/桌面键盘快捷键（与 Web 的 shortcut.keymap 同步）。触屏设备仍用底部工具栏与快捷栏。
    fun handleHardwareKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        if (!event.isCtrlPressed && !event.isMetaPressed) return false
        val pressed = when (event.key) {
            Key.S -> "S"
            Key.F -> "F"
            Key.L -> "L"
            Key.Z -> "Z"
            Key.Y -> "Y"
            else -> return false
        }
        fun matches(combo: String): Boolean {
            val p = parseShortcut(combo) ?: return false
            return p.key == pressed && p.shift == event.isShiftPressed && p.alt == event.isAltPressed && (p.ctrl || p.meta)
        }
        val keymap = settings.keymap
        return when {
            matches(keymap.save) -> {
                actions.flushEditorAsync()
                notify("已保存到本机（外接键盘快捷键），联网后自动同步。")
                true
            }
            matches(keymap.find) -> { openSearch(); true }
            matches(keymap.format) -> { openFormatPreview(); true }
            matches(keymap.undo) -> { undo(); true }
            matches(keymap.redo) || (pressed == "Z" && event.isShiftPressed) -> { redo(); true }
            else -> false
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        chapter.title.ifBlank { "未命名" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { actions.onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    AnimatedContent(
                        targetState = saved,
                        transitionSpec = { fadeOnlyTransition(motionScheme) },
                        label = "saveState",
                    ) { isSaved ->
                        IconButton(onClick = {
                            actions.flushEditorAsync()
                            notify(if (isSaved) "正文已保存到本机，联网后自动同步。" else "正在保存，切后台也会自动落盘。")
                        }) {
                            Icon(
                                imageVector = if (isSaved) Icons.Filled.CloudDone else Icons.Filled.Save,
                                contentDescription = if (isSaved) "已保存到本机" else "待保存",
                                tint = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "编辑菜单")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("历史版本") },
                                leadingIcon = { Icon(Icons.Filled.History, contentDescription = null) },
                                onClick = { menuOpen = false; openHistory() },
                            )
                            DropdownMenuItem(
                                text = { Text("保存手动快照") },
                                leadingIcon = { Icon(Icons.Filled.Save, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    restoreEditorFocus = editorHasFocus
                                    manualOpen = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("查找替换") },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                onClick = { menuOpen = false; openSearch() },
                            )
                            DropdownMenuItem(
                                text = { Text("一键排版") },
                                leadingIcon = { Icon(Icons.Filled.AutoFixHigh, contentDescription = null) },
                                onClick = { menuOpen = false; openFormatPreview() },
                            )
                            DropdownMenuItem(
                                text = { Text("重命名章节") },
                                leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    restoreEditorFocus = editorHasFocus
                                    renameOpen = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("AI 辅助（生成/续写/润色）") },
                                leadingIcon = { Icon(Icons.Filled.AutoFixHigh, contentDescription = null) },
                                onClick = { menuOpen = false; aiOpen = true; aiError = ""; aiResult = "" },
                            )
                            DropdownMenuItem(
                                text = { Text("图文排版预览（只读）") },
                                leadingIcon = { Icon(Icons.Filled.Description, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    richLoading = true
                                    richPreviewTitle = chapter.title
                                    scope.launch {
                                        try {
                                            val doc = actions.fetchRichDoc(chapterId)
                                            richPreviewLines = if (doc == null) emptyList() else richDocPreviewLines(doc)
                                        } catch (e: Exception) {
                                            richPreviewLines = emptyList()
                                            notify("读取图文排版失败：${e.message ?: "网络错误"}")
                                        } finally {
                                            richLoading = false
                                        }
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("设置") },
                                leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                                onClick = { menuOpen = false; actions.onOpenSettings() },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        bottomBar = {
            EditorBottomBar(
                settings = settings,
                shortcutsExpanded = shortcutsExpanded,
                onToggleShortcuts = { shortcutsExpanded = !shortcutsExpanded },
                canUndo = canUndo,
                canRedo = canRedo,
                onUndo = { undo() },
                onRedo = { redo() },
                onOpenSearch = { openSearch() },
                onOpenHistory = { openHistory() },
                onInsert = { insertAtCursor(it) },
            )
        },
        snackbarHost = { WritingSnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            SyncStatusBar(
                sync = sync,
                pending = pending,
                hasCredentials = hasCredentials,
                onSync = { actions.onSync() },
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "本章 $liveWc 字 · 全书 $bookWords 字 · 今日 +${daily.added} · $speed 字/分",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    maxLines = 1,
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wideLayout = maxWidth >= 700.dp
                val field: @Composable (Modifier) -> Unit = { modifier ->
                    BasicTextField(
                        value = textFieldValue,
                        onValueChange = { newValue -> applyTextChange(newValue) },
                        modifier = modifier
                            .fillMaxSize()
                            .focusRequester(focusRequester)
                            .onPreviewKeyEvent { event -> handleHardwareKey(event) }
                            .onFocusChanged { editorHasFocus = it.isFocused }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        textStyle = editorTextStyle,
                        visualTransformation = transformation,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { innerTextField ->
                            Box(Modifier.fillMaxSize()) {
                                if (textFieldValue.text.isEmpty()) {
                                    Text(
                                        "开始写作…",
                                        style = editorTextStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }
                if (wideLayout) {
                    Row(Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .weight(0.34f)
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .verticalScroll(rememberScrollState())
                                .padding(8.dp),
                        ) {
                            Text(
                                "目录",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                            chapters.filter { it.bookId == chapter.bookId && it.deletedAt == null }
                                .sortedWith(
                                    compareBy<ChapterEntity> { if (it.kind == "outline") 0 else 1 }
                                        .thenBy { it.sortOrder }.thenBy { it.createdAt },
                                )
                                .forEach { ch ->
                                    val selected = ch.id == chapterId
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { if (!selected) actions.openChapter(ch.id) }
                                            .background(
                                                if (selected) MaterialTheme.colorScheme.secondaryContainer
                                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                                MaterialTheme.shapes.small,
                                            )
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = (if (ch.kind == "outline") "纲 · " else "") + ch.title.ifBlank { "未命名" },
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            "${ch.wordCount}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                        }
                        field(Modifier.weight(0.66f).fillMaxSize())
                    }
                } else {
                    field(Modifier.fillMaxSize())
                }
            }
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
        }
    }

    if (searchOpen) {
        SearchSheet(
            query = query,
            onQueryChange = { query = it },
            replacement = replacement,
            onReplacementChange = { replacement = it },
            matchCase = matchCase,
            onToggleMatchCase = { matchCase = !matchCase },
            activeIndex = activeIndex,
            matchCount = matches.size,
            onPrev = { findPrev() },
            onNext = { findNext() },
            onReplace = { replaceCurrent() },
            onReplaceAll = { confirmReplaceAll = true },
            onDismiss = { searchOpen = false },
        )
    }

    if (historyOpen) {
        val chapterSnaps = snapshots.filter { it.chapterId == chapterId && it.deletedAt == null }
        HistorySheet(
            snapshots = chapterSnaps,
            onPreview = { previewSnapshot = it },
            onDismiss = { historyOpen = false },
        )
    }

    previewSnapshot?.let { snap ->
        AlertDialog(
            onDismissRequest = { previewSnapshot = null },
            title = {
                Text(
                    "${snapshotReasonLabel(snap.reason)} · ${formatDateTime(snap.createdAt)} · ${snap.wordCount} 字",
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    snap.content,
                    modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        previewSnapshot = null
                        compareSnapshot = snap
                    }) { Text("对比/合并") }
                    TextButton(onClick = {
                        scope.launch {
                            val restored = actions.restoreSnapshot(snap.id, textFieldValue.text)
                            if (restored != null) {
                                history.clear()
                                historyVersion++
                                textFieldValue = TextFieldValue(restored, selection = TextRange(restored.length))
                                previewSnapshot = null
                                historyOpen = false
                                notify("已恢复到所选版本；恢复前正文已自动保存为快照。")
                            } else {
                                notify("恢复失败：章节或快照不存在。")
                            }
                        }
                    }) { Text("恢复此版本") }
                }
            },
            dismissButton = { TextButton(onClick = { previewSnapshot = null }) { Text("取消") } },
        )
    }

    compareSnapshot?.let { snap ->
        val chapterSnaps = snapshots.filter { it.chapterId == chapterId && it.deletedAt == null }
        VersionCompareDialog(
            baseline = snap,
            snapshots = chapterSnaps,
            currentContent = textFieldValue.text,
            onDismiss = { compareSnapshot = null },
            onMerge = { merged ->
                scope.launch {
                    val applied = actions.mergeText(chapterId, textFieldValue.text, merged)
                    if (applied != null) {
                        history.clear()
                        historyVersion++
                        textFieldValue = TextFieldValue(applied, selection = TextRange(applied.length))
                        compareSnapshot = null
                        notify("已局部合并到当前章节；合并前正文已保存为快照。")
                    } else {
                        notify("合并失败：章节不存在。")
                    }
                }
            },
        )
    }

    if (manualOpen) {
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { manualOpen = false },
            title = { Text("保存手动快照") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    manualOpen = false
                    scope.launch {
                        actions.manualSnapshot(chapterId, textFieldValue.text, note)
                        notify("已保存手动历史版本。")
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
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("章节标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    renameOpen = false
                    scope.launch { actions.renameChapter(chapterId, title) }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("取消") } },
        )
    }

    formatPreview?.let { preview ->
        FormatPreviewSheet(
            previewText = preview,
            changedWords = countWords(preview) - countWords(textFieldValue.text),
            onDismiss = { formatPreview = null },
            onApply = {
                val formatted = preview
                formatPreview = null
                scope.launch {
                    actions.snapshotBeforeFormat(chapterId, textFieldValue.text)
                    history.record(textFieldValue)
                    historyVersion++
                    textFieldValue = TextFieldValue(formatted, selection = TextRange(formatted.length))
                    actions.onEditorTextChanged(chapterId, formatted)
                    actions.flushEditor()
                    notify("已应用排版。")
                }
            },
        )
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

    if (aiOpen) {
        LaunchedEffect(Unit) {
            try { aiStatus = actions.aiStatus() } catch (e: Exception) { aiError = "读取 AI 状态失败：${e.message ?: "网络错误"}" }
        }
        val configured = aiStatus?.configured == true
        AlertDialog(
            onDismissRequest = { if (!aiBusy) aiOpen = false },
            title = { Text("AI 辅助") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when {
                            aiStatus == null -> "检查 AI 配置中…"
                            configured -> "已配置：${aiStatus?.model}（${aiStatus?.endpoint}）"
                            else -> "未配置：请先到「设置 → AI 辅助」填写模型端点、模型名与密钥；未配置时不会发送任何内容。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (configured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("continue" to "续写", "polish" to "润色", "generate" to "生成").forEach { (key, label) ->
                            FilterChip(selected = aiAction == key, onClick = { aiAction = key; aiResult = ""; aiError = "" }, label = { Text(label) })
                        }
                    }
                    Text(
                        when (aiAction) {
                            "continue" -> "续写：把当前正文发给模型，紧接其后继续写。"
                            "polish" -> if (textFieldValue.selection.collapsed) "润色：未选中文字，将处理整章正文。" else "润色：处理当前选中的文字。"
                            else -> "生成：根据要求与当前正文上下文生成片段。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = aiInstruction,
                        onValueChange = { aiInstruction = it },
                        label = { Text(if (aiAction == "generate") "生成要求（必填）" else "额外要求（可选）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                aiBusy = true
                                aiError = ""
                                try {
                                    val sel = textFieldValue.selection
                                    val selected = if (!sel.collapsed) textFieldValue.text.substring(sel.min.coerceIn(0, textFieldValue.text.length), sel.max.coerceIn(0, textFieldValue.text.length)) else ""
                                    val payloadText = when (aiAction) {
                                        "polish" -> selected.ifBlank { textFieldValue.text }
                                        "continue" -> textFieldValue.text
                                        else -> ""
                                    }
                                    val payloadContext = if (aiAction == "generate") textFieldValue.text.takeLast(8000) else ""
                                    aiResult = actions.aiAssist(aiAction, payloadText, aiInstruction, payloadContext)
                                } catch (e: Exception) {
                                    aiError = "调用失败：${e.message ?: "网络错误"}"
                                } finally {
                                    aiBusy = false
                                }
                            }
                        },
                        enabled = configured && !aiBusy && (aiAction != "generate" || aiInstruction.isNotBlank()),
                    ) { Text(if (aiBusy) "生成中…" else "开始") }
                    if (aiError.isNotBlank()) {
                        Text(aiError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (aiResult.isNotBlank()) {
                        OutlinedTextField(
                            value = aiResult,
                            onValueChange = { aiResult = it },
                            label = { Text("结果（可修改后插入）") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                aiOpen = false
                                insertAtCursor(aiResult)
                            }) { Text("插入到光标处") }
                            TextButton(
                                onClick = {
                                    val start = textFieldValue.selection.min.coerceIn(0, textFieldValue.text.length)
                                    val end = textFieldValue.selection.max.coerceIn(0, textFieldValue.text.length)
                                    val newText = textFieldValue.text.substring(0, start) + aiResult + textFieldValue.text.substring(end)
                                    applyTextChange(TextFieldValue(newText, selection = TextRange(start + aiResult.length)))
                                    aiOpen = false
                                },
                                enabled = !textFieldValue.selection.collapsed,
                            ) { Text("替换选中内容") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { aiOpen = false }, enabled = !aiBusy) { Text("关闭") } },
        )
    }

    if (richPreviewLines != null) {
        val lines = richPreviewLines ?: emptyList()
        AlertDialog(
            onDismissRequest = { richPreviewLines = null },
            title = { Text("图文排版预览（只读）") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(richPreviewTitle, style = MaterialTheme.typography.titleSmall)
                    if (lines.isEmpty()) {
                        Text("本章还没有图文排版；可在 Web / 桌面端用「图文排版」编辑，保存后会同步到这里。", style = MaterialTheme.typography.bodySmall)
                    } else {
                        lines.forEach { line ->
                            Text(line.ifBlank { " " }, style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.size(8.dp))
                        Text("Android 端为只读文本预览（图片以占位说明显示），完整图文编辑在 Web / 桌面端。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { richPreviewLines = null }) { Text("关闭") } },
        )
    }

}

@Composable
private fun EditorBottomBar(
    settings: AppSettings,
    shortcutsExpanded: Boolean,
    onToggleShortcuts: () -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenHistory: () -> Unit,
    onInsert: (String) -> Unit,
) {
    val showShortcuts = settings.shortcutVisible && shortcutsExpanded
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.IntSize>()
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(
            visible = showShortcuts,
            enter = expandVertically(animationSpec = spatial) + fadeIn(animationSpec = effects),
            exit = shrinkVertically(animationSpec = spatial) + fadeOut(animationSpec = effects),
        ) {
            if (settings.punctuation.isEmpty() && settings.names.isEmpty()) {
                Text(
                    "快捷栏为空，去设置里添加标点或角色名。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            } else {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    items(settings.punctuation) { p ->
                        AssistChip(
                            onClick = { onInsert(p) },
                            label = { Text(p, style = MaterialTheme.typography.labelLarge) },
                        )
                    }
                    items(settings.names) { n ->
                        AssistChip(
                            onClick = { onInsert(n) },
                            label = {
                                Text(
                                    n,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.82f),
                        ),
                    ),
                    shape = MaterialTheme.shapes.large,
                )
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.large,
                )
                .padding(1.dp),
        ) {
            HorizontalFloatingToolbar(
                expanded = true,
                colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                    toolbarContainerColor = Color.Transparent,
                    toolbarContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shape = MaterialTheme.shapes.large,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
            ) {
                IconButton(onClick = onUndo, enabled = canUndo) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "撤销")
                }
                IconButton(onClick = onRedo, enabled = canRedo) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "重做")
                }
                IconButton(onClick = onOpenSearch) {
                    Icon(Icons.Filled.Search, contentDescription = "查找替换")
                }
                IconButton(onClick = onOpenHistory) {
                    Icon(Icons.Filled.History, contentDescription = "历史版本")
                }
                IconButton(onClick = onToggleShortcuts, enabled = settings.shortcutVisible) {
                    Icon(
                        imageVector = if (shortcutsExpanded) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                        contentDescription = if (shortcutsExpanded) "收起快捷栏" else "展开快捷栏",
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchSheet(
    query: String,
    onQueryChange: (String) -> Unit,
    replacement: String,
    onReplacementChange: (String) -> Unit,
    matchCase: Boolean,
    onToggleMatchCase: () -> Unit,
    activeIndex: Int,
    matchCount: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onReplace: () -> Unit,
    onReplaceAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 20.dp)
                .imePadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("查找替换", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭查找替换")
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("查找") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.size(12.dp))
            OutlinedTextField(
                value = replacement,
                onValueChange = onReplacementChange,
                label = { Text("替换为") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.size(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (matchCount == 0) "0 / 0" else "${activeIndex + 1} / $matchCount",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = matchCase,
                    onClick = onToggleMatchCase,
                    label = { Text("区分大小写") },
                    leadingIcon = if (matchCase) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else null,
                )
            }
            Spacer(Modifier.size(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPrev, enabled = matchCount > 0) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = "上一处")
                }
                IconButton(onClick = onNext, enabled = matchCount > 0) {
                    Icon(Icons.Filled.ArrowDownward, contentDescription = "下一处")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onReplace, enabled = matchCount > 0) { Text("替换") }
                Button(onClick = onReplaceAll, enabled = matchCount > 0) { Text("全部替换") }
            }
        }
    }
}

@Composable
private fun HistorySheet(
    snapshots: List<SnapshotEntity>,
    onPreview: (SnapshotEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        HistorySheetContent(snapshots = snapshots, onPreview = onPreview, onDismiss = onDismiss)
    }
}

/** 历史版本列表内容（也供截图测试直接渲染）。 */
@Composable
fun HistorySheetContent(
    snapshots: List<SnapshotEntity>,
    onPreview: (SnapshotEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("历史版本", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "最近 ${snapshots.size} 条（最多保留 100 条）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "关闭历史版本")
            }
        }
        Spacer(Modifier.size(12.dp))
        if (snapshots.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.History,
                title = "还没有历史版本",
                message = "在编辑页菜单里点「保存手动快照」，或等待自动快照。",
            )
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(snapshots, key = { it.id }) { s ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        leadingContent = {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Icon(
                                    Icons.Filled.History,
                                    contentDescription = null,
                                    modifier = Modifier.padding(8.dp).size(20.dp),
                                )
                            }
                        },
                        headlineContent = {
                            Text(
                                "${snapshotReasonLabel(s.reason)} · ${s.wordCount} 字",
                                style = MaterialTheme.typography.titleSmall,
                            )
                        },
                        supportingContent = {
                            Column {
                                Text(formatLongDateTime(s.createdAt), style = MaterialTheme.typography.labelSmall)
                                if (s.note.isNotBlank()) Text("备注：${s.note}", style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        trailingContent = {
                            TextButton(onClick = { onPreview(s) }) { Text("预览") }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FormatPreviewSheet(
    previewText: String,
    changedWords: Int,
    onDismiss: () -> Unit,
    onApply: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("一键排版预览", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭排版预览")
                }
            }
            Text(
                "应用前会自动保存一条「排版前快照」，可用撤销恢复。字数变化：$changedWords",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(12.dp))
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
            ) {
                Text(
                    previewText.take(4000),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                )
            }
            Spacer(Modifier.size(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.size(8.dp))
                Button(onClick = onApply) { Text("应用排版") }
            }
        }
    }
}
