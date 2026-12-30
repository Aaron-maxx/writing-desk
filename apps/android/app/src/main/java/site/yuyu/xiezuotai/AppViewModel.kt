package site.yuyu.xiezuotai

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import site.yuyu.xiezuotai.data.AppDatabase
import site.yuyu.xiezuotai.data.AppSettings
import site.yuyu.xiezuotai.data.BookEntity
import site.yuyu.xiezuotai.data.ChapterEntity
import site.yuyu.xiezuotai.data.ConflictEntity
import site.yuyu.xiezuotai.data.DailyStatEntity
import site.yuyu.xiezuotai.data.SettingEntity
import site.yuyu.xiezuotai.data.SnapshotEntity
import site.yuyu.xiezuotai.data.VolumeEntity
import site.yuyu.xiezuotai.data.WritingRepository
import site.yuyu.xiezuotai.data.parseSettings
import site.yuyu.xiezuotai.domain.ExportOptions
import site.yuyu.xiezuotai.domain.DailyStats
import site.yuyu.xiezuotai.domain.RemoteBackupStatus
import site.yuyu.xiezuotai.domain.ReplaceResponse
import site.yuyu.xiezuotai.domain.SearchResponse
import site.yuyu.xiezuotai.domain.TxtImportResult
import site.yuyu.xiezuotai.domain.TxtPreview
import site.yuyu.xiezuotai.domain.countWords
import site.yuyu.xiezuotai.domain.formatDateTime
import site.yuyu.xiezuotai.domain.localDateKey
import site.yuyu.xiezuotai.domain.normalizeNewlines
import site.yuyu.xiezuotai.domain.nowIso
import site.yuyu.xiezuotai.net.DownloadResult
import kotlin.math.max

data class SyncUiState(
    val busy: Boolean = false,
    val error: String? = null,
    val lastSyncAt: String? = null,
    val lastResult: String? = null,
    val hasCredentials: Boolean = false,
)

data class InitialPosition(val bookId: String? = null, val chapterId: String? = null)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = WritingRepository(application)
    private val dao = AppDatabase.get(application).dao()

    val books: StateFlow<List<BookEntity>> = dao.books().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val volumes: StateFlow<List<VolumeEntity>> = dao.volumes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val chapters: StateFlow<List<ChapterEntity>> = dao.chapters().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val snapshots: StateFlow<List<SnapshotEntity>> = dao.snapshots().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val conflicts: StateFlow<List<ConflictEntity>> = dao.conflicts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pendingCount: StateFlow<Int> = dao.pendingCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    /** P1-02：原始设置行（含 chapter.meta.* / book.characters.* 等动态键），供界面读取。 */
    val settingRows: StateFlow<List<SettingEntity>> = dao.settingRows().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _sync = MutableStateFlow(SyncUiState())
    val syncState: StateFlow<SyncUiState> = _sync.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _daily = MutableStateFlow(DailyStatEntity(localDateKey(), 0, 0, 0))
    val daily: StateFlow<DailyStatEntity> = _daily.asStateFlow()

    private val _editorSaved = MutableStateFlow(true)
    val editorSaved: StateFlow<Boolean> = _editorSaved.asStateFlow()

    private val _editorReloadTick = MutableStateFlow(0)
    val editorReloadTick: StateFlow<Int> = _editorReloadTick.asStateFlow()

    private val _serverUrl = MutableStateFlow("https://deepseek-harness-yuyu.site/write/")
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _deviceName = MutableStateFlow("")
    val deviceName: StateFlow<String> = _deviceName.asStateFlow()

    private val _hasCredentials = MutableStateFlow(false)
    val hasCredentials: StateFlow<Boolean> = _hasCredentials.asStateFlow()

    private var deviceId: String = ""
    private var currentDeviceName: String = ""
    private var activeChapterId: String? = null
    private var activeText: String = ""
    private var lastEditorWordCount: Int = 0
    private var editorDirty: Boolean = false
    private var saveJob: Job? = null
    private var syncJob: Job? = null
    private var syncSoonJob: Job? = null

    init {
        viewModelScope.launch {
            repo.ensureDefaults()
            _settings.value = parseSettings(dao.settingRows().first())
            deviceId = repo.prefs.ensureDeviceId()
            _serverUrl.value = repo.prefs.getServerUrl()
            _deviceName.value = repo.prefs.getDeviceName()
            currentDeviceName = _deviceName.value
            _hasCredentials.value = repo.credentials.hasCredentials()
            _daily.value = dao.daily(localDateKey()) ?: DailyStatEntity(localDateKey(), 0, 0, 0)
            val lastSync = dao.meta("lastSyncAt")
            _sync.value = SyncUiState(lastSyncAt = lastSync, hasCredentials = _hasCredentials.value)
            _ready.value = true

            launch { dao.settingRows().collect { _settings.value = parseSettings(it) } }
            launch { repo.prefs.serverUrl.collect { _serverUrl.value = it } }
            launch {
                repo.prefs.deviceName.collect {
                    _deviceName.value = it
                    currentDeviceName = it
                }
            }
            launch {
                while (isActive) {
                    delay(20_000)
                    if (_hasCredentials.value) syncNow(false)
                }
            }
        }
    }

    suspend fun initialPosition(): InitialPosition {
        val lastChapter = repo.prefs.lastChapterId()
        if (!lastChapter.isNullOrBlank()) {
            val ch = dao.chapter(lastChapter)
            if (ch != null && ch.deletedAt == null) return InitialPosition(ch.bookId, ch.id)
        }
        val lastBook = repo.prefs.lastBookId()
        if (!lastBook.isNullOrBlank()) {
            val b = dao.book(lastBook)
            if (b != null && b.deletedAt == null) return InitialPosition(b.id, null)
        }
        return InitialPosition()
    }

    suspend fun rememberPosition(bookId: String, chapterId: String? = null) {
        repo.prefs.setLastPosition(bookId, chapterId)
    }

    // ───────────── 编辑器保存 / 今日统计 ─────────────

    fun beginEditor(chapterId: String, initialText: String) {
        if (activeChapterId == chapterId) return
        saveJob?.cancel()
        activeChapterId = chapterId
        activeText = normalizeNewlines(initialText)
        lastEditorWordCount = countWords(activeText)
        editorDirty = false
        _editorSaved.value = true
    }

    fun onEditorTextChanged(chapterId: String, inputText: String) {
        if (activeChapterId != chapterId) beginEditor(chapterId, inputText)
        val text = normalizeNewlines(inputText)
        if (activeText == text) return
        activeText = text
        editorDirty = true
        _editorSaved.value = false
        updateDailyOnWordChange(countWords(text))
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(800)
            flushEditorInternal()
        }
    }

    private fun updateDailyOnWordChange(wc: Int) {
        val now = System.currentTimeMillis()
        val date = localDateKey()
        val base = _daily.value.takeIf { it.date == date } ?: DailyStatEntity(date, 0, 0, 0)
        val delta = max(0, wc - lastEditorWordCount)
        var activeMs = base.activeMs
        if (base.lastInputAt > 0 && now - base.lastInputAt <= 60_000) activeMs += now - base.lastInputAt
        lastEditorWordCount = wc
        val next = DailyStatEntity(date, base.added + delta, activeMs, now)
        _daily.value = next
        if (delta > 0 || activeMs != base.activeMs) {
            viewModelScope.launch { dao.putDaily(next) }
        }
    }

    private suspend fun flushEditorInternal() {
        saveJob?.cancel()
        saveJob = null
        val id = activeChapterId ?: return
        val text = activeText
        repo.saveChapterContent(id, text)
        if (activeText == text) {
            editorDirty = false
            _editorSaved.value = true
        }
        scheduleSyncSoon()
    }

    suspend fun flushEditor() = flushEditorInternal()

    fun flushEditorAsync() {
        viewModelScope.launch { flushEditorInternal() }
    }

    fun reloadEditorFromServerOnlyIfClean() {
        val id = activeChapterId ?: return
        viewModelScope.launch {
            val pending = dao.outboxFor("chapter", id) != null
            if (!pending && !editorDirty && _editorSaved.value) {
                _editorReloadTick.value++
            }
        }
    }

    suspend fun manualSnapshot(chapterId: String, text: String, note: String): Boolean {
        flushEditorInternal()
        val ok = repo.manualSnapshot(chapterId, text, note)
        scheduleSyncSoon()
        return ok
    }

    suspend fun snapshotBeforeFormat(chapterId: String, text: String) {
        flushEditorInternal()
        repo.snapshotBeforeFormat(chapterId, text)
        scheduleSyncSoon()
    }

    suspend fun restoreSnapshot(snapshotId: String, liveText: String): String? {
        saveJob?.cancel()
        saveJob = null
        val restored = repo.restoreSnapshot(snapshotId, liveText)
        if (restored != null) {
            activeText = restored
            lastEditorWordCount = countWords(restored)
            editorDirty = false
            _editorSaved.value = true
            scheduleSyncSoon()
        }
        return restored
    }

    /** P1-10：局部合并到当前章节。 */
    suspend fun mergeChapterText(chapterId: String, liveText: String, mergedText: String): String? {
        saveJob?.cancel()
        saveJob = null
        val merged = repo.mergeIntoChapter(chapterId, liveText, mergedText)
        if (merged != null) {
            if (activeChapterId == chapterId) {
                activeText = merged
                lastEditorWordCount = countWords(merged)
                editorDirty = false
                _editorSaved.value = true
            }
            scheduleSyncSoon()
        }
        return merged
    }

    suspend fun markEditorTextApplied(chapterId: String, text: String) {
        if (activeChapterId != chapterId) beginEditor(chapterId, text)
        activeText = normalizeNewlines(text)
        editorDirty = true
        _editorSaved.value = false
        saveJob?.cancel()
        flushEditorInternal()
    }

    // ───────────── 作品 / 卷 / 章 ─────────────

    suspend fun createBook(title: String, author: String): String {
        val id = repo.createBook(title, author)
        scheduleSyncSoon()
        return id
    }

    suspend fun updateBookInfo(id: String, title: String, author: String, intro: String) {
        repo.updateBook(id, title, author, intro)
        scheduleSyncSoon()
    }

    suspend fun deleteBook(id: String) {
        repo.deleteBook(id)
        scheduleSyncSoon()
    }

    suspend fun restoreBook(id: String) {
        repo.restoreBook(id)
        scheduleSyncSoon()
    }

    suspend fun createVolume(bookId: String, title: String): String {
        val id = repo.createVolume(bookId, title)
        scheduleSyncSoon()
        return id
    }

    suspend fun renameVolume(id: String, title: String) {
        repo.renameVolume(id, title)
        scheduleSyncSoon()
    }

    suspend fun deleteVolume(id: String) {
        repo.deleteVolume(id)
        scheduleSyncSoon()
    }

    suspend fun restoreVolume(id: String) {
        repo.restoreVolume(id)
        scheduleSyncSoon()
    }

    suspend fun moveVolume(id: String, dir: Int) {
        repo.moveVolume(id, dir)
        scheduleSyncSoon()
    }

    suspend fun createChapter(bookId: String, volumeId: String?, kind: String, title: String): String {
        val id = repo.createChapter(bookId, volumeId, kind, title)
        scheduleSyncSoon()
        return id
    }

    suspend fun renameChapter(id: String, title: String) {
        if (activeChapterId == id) flushEditorInternal()
        repo.renameChapter(id, title)
        scheduleSyncSoon()
    }

    suspend fun deleteChapter(id: String) {
        if (activeChapterId == id) flushEditorInternal()
        repo.deleteChapter(id)
        scheduleSyncSoon()
    }

    suspend fun restoreChapter(id: String): Boolean {
        val ok = repo.restoreChapter(id)
        scheduleSyncSoon()
        return ok
    }

    suspend fun moveChapter(id: String, dir: Int) {
        repo.moveChapter(id, dir)
        scheduleSyncSoon()
    }

    suspend fun moveChapterToVolume(id: String, targetVolumeId: String) {
        repo.moveChapterToVolume(id, targetVolumeId)
        scheduleSyncSoon()
    }

    // ───────────── 设置 ─────────────

    private fun valueJson(value: Any?): String = when (value) {
        null -> "null"
        is String -> JSONObject.quote(value)
        is Boolean -> value.toString()
        is Number -> value.toString()
        is JSONArray -> value.toString()
        is JSONObject -> value.toString()
        is List<*> -> JSONArray(value).toString()
        else -> JSONObject.quote(value.toString())
    }

    suspend fun updateSetting(key: String, value: Any?) {
        repo.setSetting(key, valueJson(value))
        scheduleSyncSoon()
    }

    // ───────────── 凭据 / 设备 ─────────────

    suspend fun saveCredentials(url: String, user: String, pass: String) {
        val trimmedUrl = url.trim()
        require(trimmedUrl.startsWith("https://") || trimmedUrl.startsWith("http://")) { "服务器地址需以 https:// 或 http:// 开头" }
        require(user.isNotBlank() && pass.isNotBlank()) { "站点账号和密码不能为空" }
        val normalized = if (trimmedUrl.endsWith("/")) trimmedUrl else "$trimmedUrl/"
        repo.prefs.setServerUrl(normalized)
        repo.credentials.save(user.trim(), pass)
        _hasCredentials.value = true
    }

    suspend fun clearCredentials() {
        repo.credentials.clear()
        _hasCredentials.value = false
    }

    suspend fun saveDeviceName(name: String) {
        val n = name.trim().take(80)
        repo.prefs.setDeviceName(n)
        currentDeviceName = n
    }

    // ───────────── 同步 ─────────────

    private fun scheduleSyncSoon() {
        syncSoonJob?.cancel()
        syncSoonJob = viewModelScope.launch {
            delay(1800)
            if (_hasCredentials.value) syncNow(false)
        }
    }

    fun syncNow(manual: Boolean = false) {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch { performSync(manual) }
    }

    private suspend fun performSync(manual: Boolean) {
        if (!_hasCredentials.value && !repo.credentials.hasCredentials()) {
            _sync.value = _sync.value.copy(
                busy = false,
                error = if (manual) "尚未设置站点账号密码，请到设置里填写" else _sync.value.error,
                hasCredentials = false,
            )
            return
        }
        _sync.value = _sync.value.copy(busy = true, error = null, hasCredentials = true)
        try {
            flushEditorInternal()
            val outcome = withContext(Dispatchers.IO) {
                repo.syncNow(deviceId, currentDeviceName.ifBlank { "Android 设备" })
            }
            val lastSync = dao.meta("lastSyncAt")
            if (outcome.ok) {
                val detail = "推送 ${outcome.pushed} / 拉取 ${outcome.pulled}" +
                    (if (outcome.epochReset) "（云端已重置，已重新拉取）" else "")
                _sync.value = SyncUiState(
                    busy = false, error = outcome.error, lastSyncAt = lastSync ?: nowIso(),
                    lastResult = detail, hasCredentials = true,
                )
                val id = activeChapterId
                if (id != null && id in outcome.changedChapters) reloadEditorFromServerOnlyIfClean()
            } else {
                _sync.value = _sync.value.copy(busy = false, error = outcome.error ?: "同步失败", hasCredentials = true)
            }
        } catch (e: Exception) {
            _sync.value = _sync.value.copy(busy = false, error = e.message ?: "同步失败", hasCredentials = true)
        }
    }

    suspend fun resolveConflict(id: String, resolution: String) {
        repo.resolveConflict(id, resolution, deviceId, currentDeviceName.ifBlank { "Android 设备" })
        scheduleSyncSoon()
    }

    // ───────────── 导出 / 备份 ─────────────

    suspend fun buildLocalTxt(bookId: String): String? {
        val opts = _settings.value.exportOptions.copy(template = _settings.value.exportTemplate)
        return repo.buildLocalTxt(bookId, opts)
    }

    suspend fun buildLocalDocx(bookId: String): ByteArray? {
        return repo.buildLocalDocx(bookId, _settings.value.exportOptions)
    }

    suspend fun fetchServerExport(bookId: String, format: String): DownloadResult {
        val opts: ExportOptions = _settings.value.exportOptions.copy(template = _settings.value.exportTemplate)
        return withContext(Dispatchers.IO) { repo.fetchServerExport(bookId, format, opts) }
    }

    suspend fun fetchBackupExport(): DownloadResult = withContext(Dispatchers.IO) { repo.fetchBackupExport() }

    suspend fun importBackup(bytes: ByteArray, filename: String): String {
        val summary = withContext(Dispatchers.IO) { repo.importBackup(bytes, filename) }
        syncNow(false)
        return summary
    }

    // ───────────── P1：搜索/替换、TXT 导入、统计、异地备份 ─────────────

    suspend fun searchBook(bookId: String, query: String, caseSensitive: Boolean): SearchResponse =
        withContext(Dispatchers.IO) { repo.searchBook(bookId, query, caseSensitive) }

    suspend fun replaceInBook(bookId: String, query: String, replacement: String, caseSensitive: Boolean): ReplaceResponse {
        val res = withContext(Dispatchers.IO) {
            repo.replaceInBook(bookId, query, replacement, caseSensitive, deviceId)
        }
        performSync(false)
        return res
    }

    suspend fun previewTxtImport(text: String, title: String): TxtPreview =
        withContext(Dispatchers.IO) { repo.previewTxtImport(text, title) }

    suspend fun importTxtBook(title: String, author: String, intro: String, text: String): TxtImportResult {
        val res = withContext(Dispatchers.IO) { repo.importTxtBook(title, author, intro, text, deviceId) }
        performSync(false)
        return res
    }

    suspend fun pushTodayStats() {
        val today = localDateKey()
        val d = _daily.value
        val words = if (d.date == today) d.added else 0
        withContext(Dispatchers.IO) {
            repo.pushDailyStat(deviceId, currentDeviceName.ifBlank { "Android 设备" }, today, words)
        }
    }

    suspend fun fetchDailyStats(days: Int): DailyStats =
        withContext(Dispatchers.IO) { repo.fetchDailyStats(days) }

    suspend fun remoteBackupStatus(): RemoteBackupStatus =
        withContext(Dispatchers.IO) { repo.remoteBackupStatus() }

    suspend fun remoteBackupUpload(): String = withContext(Dispatchers.IO) { repo.remoteBackupUpload() }

    suspend fun remoteBackupDrill(): String = withContext(Dispatchers.IO) { repo.remoteBackupDrill() }

    // ───────────── P2：图文预览、AI 辅助 ─────────────

    suspend fun fetchRichDoc(chapterId: String) = withContext(Dispatchers.IO) { repo.fetchRichDoc(chapterId) }

    suspend fun aiStatus() = withContext(Dispatchers.IO) { repo.aiStatus() }

    suspend fun saveAiConfig(endpoint: String, model: String, apiKey: String) =
        withContext(Dispatchers.IO) { repo.saveAiConfig(endpoint, model, apiKey) }

    suspend fun clearAiConfig() = withContext(Dispatchers.IO) { repo.clearAiConfig() }

    suspend fun aiAssist(action: String, text: String, instruction: String, context: String): String =
        withContext(Dispatchers.IO) { repo.aiAssist(action, text, instruction, context) }
}
