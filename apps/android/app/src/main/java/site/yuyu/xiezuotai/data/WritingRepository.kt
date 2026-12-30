package site.yuyu.xiezuotai.data

import android.content.Context
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import site.yuyu.xiezuotai.domain.ExportOptions
import site.yuyu.xiezuotai.domain.TxtBook
import site.yuyu.xiezuotai.domain.TxtChapter
import site.yuyu.xiezuotai.domain.TxtVolume
import site.yuyu.xiezuotai.domain.DailyStats
import site.yuyu.xiezuotai.domain.RemoteBackupStatus
import site.yuyu.xiezuotai.domain.RichDocInfo
import site.yuyu.xiezuotai.domain.AiStatusInfo
import site.yuyu.xiezuotai.domain.ReplaceResponse
import site.yuyu.xiezuotai.domain.SearchResponse
import site.yuyu.xiezuotai.domain.TxtImportResult
import site.yuyu.xiezuotai.domain.TxtPreview
import site.yuyu.xiezuotai.domain.buildDocxBytes
import site.yuyu.xiezuotai.domain.buildTxtLocal
import site.yuyu.xiezuotai.domain.countWords
import site.yuyu.xiezuotai.domain.normalizeNewlines
import site.yuyu.xiezuotai.domain.nowIso
import site.yuyu.xiezuotai.net.ApiClient
import site.yuyu.xiezuotai.net.ApiException
import site.yuyu.xiezuotai.net.DownloadResult
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.UUID

data class SyncOutcome(
    val ok: Boolean = false,
    val error: String? = null,
    val pushed: Int = 0,
    val pulled: Int = 0,
    val conflicts: Int = 0,
    val epochReset: Boolean = false,
    val rejected: Int = 0,
    val changedChapters: Set<String> = emptySet(),
)

class WritingRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = AppDatabase.get(appContext)
    private val dao = db.dao()
    val prefs = LocalPrefs(appContext)
    val credentials = CredentialStore(appContext)
    val api = ApiClient({ prefs.getServerUrl() }, { credentials.load() })

    suspend fun ensureDefaults() {
        if (dao.settingRows().first().isEmpty()) {
            val now = nowIso()
            for (key in DEFAULT_SETTING_KEYS) {
                dao.putSetting(SettingEntity(key, defaultSettingJson(key), 0, now, null, 0))
            }
        }
    }

    // ───────────────────────── 设置 ─────────────────────────

    suspend fun setSetting(key: String, valueJson: String) {
        val existing = dao.setting(key)
        val base = existing?.baseRevision ?: existing?.revision ?: 0
        val now = nowIso()
        dao.putSetting(
            SettingEntity(
                key = key, valueJson = valueJson, revision = existing?.revision ?: 0,
                updatedAt = now, updatedByDeviceId = existing?.updatedByDeviceId, baseRevision = base,
            ),
        )
        queueMutation("setting", key, "upsert", JSONObject().put("key", key).put("valueJson", valueJson), base)
    }

    // ───────────────────────── outbox ─────────────────────────

    private suspend fun queueMutation(entityType: String, entityId: String, action: String, payload: JSONObject, baseRevision: Int) {
        val existing = dao.outboxFor(entityType, entityId)
        val now = nowIso()
        if (existing != null) {
            dao.putOutbox(existing.copy(action = action, payloadJson = payload.toString(), createdAt = now))
        } else {
            dao.putOutbox(
                OutboxEntity(
                    clientMutationId = UUID.randomUUID().toString(), entityType = entityType, entityId = entityId,
                    action = action, payloadJson = payload.toString(), baseRevision = baseRevision, createdAt = now,
                ),
            )
        }
    }

    private suspend fun removeOutboxIfUnchanged(entry: OutboxEntity): Boolean {
        val current = dao.outboxById(entry.clientMutationId) ?: return true
        if (current.payloadJson != entry.payloadJson || current.action != entry.action) return false
        dao.deleteOutbox(entry.clientMutationId)
        return true
    }

    private fun chapterPayload(ch: ChapterEntity): JSONObject = JSONObject()
        .put("bookId", ch.bookId)
        .put("volumeId", ch.volumeId ?: JSONObject.NULL)
        .put("title", ch.title)
        .put("content", ch.content)
        .put("kind", ch.kind)
        .put("sortOrder", ch.sortOrder)

    private fun bookPayload(b: BookEntity): JSONObject = JSONObject()
        .put("title", b.title).put("author", b.author).put("intro", b.intro).put("sortOrder", b.sortOrder)

    private fun volumePayload(v: VolumeEntity): JSONObject = JSONObject()
        .put("bookId", v.bookId).put("title", v.title).put("sortOrder", v.sortOrder)

    // ───────────────────────── 作品 ─────────────────────────

    suspend fun createBook(title: String, author: String): String {
        val id = UUID.randomUUID().toString()
        val now = nowIso()
        val sortOrder = (dao.allBooksOnce().maxOfOrNull { it.sortOrder } ?: 0) + 100
        val b = BookEntity(
            id = id, title = title.trim().ifEmpty { "未命名作品" }, author = author.trim(), intro = "",
            sortOrder = sortOrder, revision = 0, createdAt = now, updatedAt = now, baseRevision = 0,
        )
        dao.putBook(b)
        queueMutation("book", id, "upsert", bookPayload(b), 0)
        return id
    }

    suspend fun updateBook(id: String, title: String, author: String, intro: String) {
        val b = dao.book(id) ?: return
        val updated = b.copy(
            title = title.trim().ifEmpty { b.title }, author = author.trim(), intro = intro,
            updatedAt = nowIso(),
        )
        dao.putBook(updated)
        queueMutation("book", id, "upsert", bookPayload(updated), b.baseRevision)
    }

    suspend fun deleteBook(id: String) {
        val b = dao.book(id) ?: return
        if (b.baseRevision == 0) {
            val chapters = dao.allChaptersOnce().filter { it.bookId == id }
            for (c in chapters) {
                dao.deleteChapterRow(c.id)
                dao.deleteOutboxFor("chapter", c.id)
            }
            val volumes = dao.allVolumesOnce().filter { it.bookId == id }
            for (v in volumes) {
                dao.deleteVolumeRow(v.id)
                dao.deleteOutboxFor("volume", v.id)
            }
            dao.deleteBookRow(id)
            dao.deleteOutboxFor("book", id)
            return
        }
        val now = nowIso()
        val chapters = dao.allChaptersOnce().filter { it.bookId == id && it.deletedAt == null }
        for (c in chapters) dao.putChapter(c.copy(deletedAt = now, updatedAt = now))
        val volumes = dao.allVolumesOnce().filter { it.bookId == id && it.deletedAt == null }
        for (v in volumes) dao.putVolume(v.copy(deletedAt = now, updatedAt = now))
        dao.putBook(b.copy(deletedAt = now, updatedAt = now))
        queueMutation("book", id, "delete", JSONObject(), b.baseRevision)
    }

    suspend fun restoreBook(id: String) {
        val b = dao.book(id) ?: return
        val marker = b.deletedAt ?: return
        val now = nowIso()
        dao.putBook(b.copy(deletedAt = null, updatedAt = now))
        queueMutation("book", id, "upsert", bookPayload(b), b.baseRevision)
        val volumes = dao.allVolumesOnce().filter { it.bookId == id && it.deletedAt == marker }
        for (v in volumes) {
            dao.putVolume(v.copy(deletedAt = null, updatedAt = now))
            queueMutation("volume", v.id, "upsert", volumePayload(v), v.baseRevision)
        }
        val chapters = dao.allChaptersOnce().filter { it.bookId == id && it.deletedAt == marker }
        for (c in chapters) {
            dao.putChapter(c.copy(deletedAt = null, updatedAt = now))
            queueMutation("chapter", c.id, "upsert", chapterPayload(c), c.baseRevision)
        }
    }

    // ───────────────────────── 卷 ─────────────────────────

    suspend fun createVolume(bookId: String, title: String): String {
        val id = UUID.randomUUID().toString()
        val now = nowIso()
        val sortOrder = (dao.allVolumesOnce().filter { it.bookId == bookId }.maxOfOrNull { it.sortOrder } ?: 0) + 100
        val v = VolumeEntity(
            id = id, bookId = bookId, title = title.trim().ifEmpty { "新卷" }, sortOrder = sortOrder,
            revision = 0, createdAt = now, updatedAt = now, baseRevision = 0,
        )
        dao.putVolume(v)
        queueMutation("volume", id, "upsert", volumePayload(v), 0)
        return id
    }

    suspend fun renameVolume(id: String, title: String) {
        val v = dao.volume(id) ?: return
        val updated = v.copy(title = title.trim().ifEmpty { v.title }, updatedAt = nowIso())
        dao.putVolume(updated)
        queueMutation("volume", id, "upsert", volumePayload(updated), v.baseRevision)
    }

    suspend fun deleteVolume(id: String) {
        val v = dao.volume(id) ?: return
        val children = dao.allChaptersOnce().filter { it.volumeId == id && it.deletedAt == null }
        if (v.baseRevision == 0) {
            for (c in children) {
                dao.deleteChapterRow(c.id)
                dao.deleteOutboxFor("chapter", c.id)
            }
            dao.deleteVolumeRow(id)
            dao.deleteOutboxFor("volume", id)
            return
        }
        val now = nowIso()
        for (c in children) dao.putChapter(c.copy(deletedAt = now, updatedAt = now))
        dao.putVolume(v.copy(deletedAt = now, updatedAt = now))
        queueMutation("volume", id, "delete", JSONObject(), v.baseRevision)
    }

    suspend fun restoreVolume(id: String) {
        val v = dao.volume(id) ?: return
        val marker = v.deletedAt ?: return
        val now = nowIso()
        dao.putVolume(v.copy(deletedAt = null, updatedAt = now))
        queueMutation("volume", id, "upsert", volumePayload(v), v.baseRevision)
        val children = dao.allChaptersOnce().filter { it.volumeId == id && it.deletedAt == marker }
        for (c in children) {
            dao.putChapter(c.copy(deletedAt = null, updatedAt = now))
            queueMutation("chapter", c.id, "upsert", chapterPayload(c), c.baseRevision)
        }
    }

    suspend fun moveVolume(id: String, dir: Int) {
        val vol = dao.volume(id) ?: return
        val siblings = dao.allVolumesOnce().filter { it.bookId == vol.bookId && it.deletedAt == null }
            .sortedWith(compareBy<VolumeEntity> { it.sortOrder }.thenBy { it.createdAt }).toMutableList()
        val idx = siblings.indexOfFirst { it.id == id }
        val j = idx + dir
        if (idx < 0 || j < 0 || j >= siblings.size) return
        val tmp = siblings[idx]
        siblings[idx] = siblings[j]
        siblings[j] = tmp
        val now = nowIso()
        for (i in siblings.indices) {
            val item = siblings[i]
            val newSort = (i + 1) * 100
            if (item.sortOrder == newSort) continue
            val updated = item.copy(sortOrder = newSort, updatedAt = now)
            dao.putVolume(updated)
            queueMutation("volume", item.id, "upsert", volumePayload(updated), item.baseRevision)
        }
    }

    // ───────────────────────── 章节 / 大纲 ─────────────────────────

    suspend fun createChapter(bookId: String, volumeId: String?, kind: String, title: String): String {
        val id = UUID.randomUUID().toString()
        val now = nowIso()
        val existing = dao.allChaptersOnce().filter {
            it.bookId == bookId && it.kind == kind && (kind == "outline" || it.volumeId == volumeId)
        }
        val sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 100
        val ch = ChapterEntity(
            id = id, bookId = bookId, volumeId = if (kind == "outline") null else volumeId,
            title = title.trim(), content = "", kind = kind, sortOrder = sortOrder, wordCount = 0,
            revision = 0, createdAt = now, updatedAt = now, baseRevision = 0,
        )
        dao.putChapter(ch)
        queueMutation("chapter", id, "upsert", chapterPayload(ch), 0)
        return id
    }

    suspend fun renameChapter(id: String, title: String) {
        val ch = dao.chapter(id) ?: return
        val newTitle = title.trim().ifEmpty { ch.title }
        if (newTitle == ch.title) return
        val updated = ch.copy(title = newTitle, updatedAt = nowIso())
        dao.putChapter(updated)
        queueMutation("chapter", id, "upsert", chapterPayload(updated), ch.baseRevision)
    }

    suspend fun deleteChapter(id: String) {
        val ch = dao.chapter(id) ?: return
        if (ch.baseRevision == 0) {
            dao.deleteChapterRow(id)
            dao.deleteOutboxFor("chapter", id)
            return
        }
        val now = nowIso()
        dao.putChapter(ch.copy(deletedAt = now, updatedAt = now))
        queueMutation("chapter", id, "delete", JSONObject(), ch.baseRevision)
    }

    suspend fun restoreChapter(id: String): Boolean {
        val ch = dao.chapter(id) ?: return false
        if (ch.deletedAt == null) return true
        if (ch.kind == "body" && ch.volumeId != null) {
            val vol = dao.volume(ch.volumeId)
            if (vol == null || vol.deletedAt != null) return false
        }
        val now = nowIso()
        dao.putChapter(ch.copy(deletedAt = null, updatedAt = now))
        queueMutation("chapter", id, "upsert", chapterPayload(ch), ch.baseRevision)
        return true
    }

    suspend fun moveChapter(id: String, dir: Int) {
        val ch = dao.chapter(id) ?: return
        val siblings = dao.allChaptersOnce().filter {
            it.bookId == ch.bookId && it.kind == ch.kind && it.deletedAt == null &&
                (ch.kind == "outline" || it.volumeId == ch.volumeId)
        }.sortedWith(compareBy<ChapterEntity> { it.sortOrder }.thenBy { it.createdAt }).toMutableList()
        val idx = siblings.indexOfFirst { it.id == id }
        val j = idx + dir
        if (idx < 0 || j < 0 || j >= siblings.size) return
        val tmp = siblings[idx]
        siblings[idx] = siblings[j]
        siblings[j] = tmp
        val now = nowIso()
        for (i in siblings.indices) {
            val item = siblings[i]
            val newSort = (i + 1) * 100
            if (item.sortOrder == newSort) continue
            val updated = item.copy(sortOrder = newSort, updatedAt = now)
            dao.putChapter(updated)
            queueMutation("chapter", item.id, "upsert", chapterPayload(updated), item.baseRevision)
        }
    }

    suspend fun moveChapterToVolume(id: String, targetVolumeId: String) {
        val ch = dao.chapter(id) ?: return
        if (ch.kind != "body" || ch.volumeId == targetVolumeId) return
        val target = dao.volume(targetVolumeId) ?: return
        if (target.deletedAt != null) return
        val siblings = dao.allChaptersOnce().filter { it.volumeId == targetVolumeId && it.kind == "body" && it.deletedAt == null }
        val sortOrder = (siblings.maxOfOrNull { it.sortOrder } ?: 0) + 100
        val updated = ch.copy(volumeId = targetVolumeId, sortOrder = sortOrder, updatedAt = nowIso())
        dao.putChapter(updated)
        queueMutation("chapter", id, "upsert", chapterPayload(updated), ch.baseRevision)
    }

    suspend fun saveChapterContent(chapterId: String, inputText: String) {
        val ch = dao.chapter(chapterId) ?: return
        val text = normalizeNewlines(inputText)
        if (ch.content == text) return
        val now = nowIso()
        val updated = ch.copy(content = text, wordCount = countWords(text), updatedAt = now)
        dao.putChapter(updated)
        queueMutation("chapter", chapterId, "upsert", chapterPayload(updated), ch.baseRevision)
        maybeAutoSnapshot(updated)
    }

    // ───────────────────────── 快照 ─────────────────────────

    private fun parseIsoMillis(iso: String): Long = try {
        Instant.parse(iso).toEpochMilli()
    } catch (_: Exception) {
        0L
    }

    private suspend fun maybeAutoSnapshot(ch: ChapterEntity) {
        val autos = dao.snapshotsFor(ch.id).filter { it.reason == "auto" && it.deletedAt == null }
            .sortedByDescending { it.createdAt }
        val last = autos.firstOrNull()
        if (last != null) {
            if (System.currentTimeMillis() - parseIsoMillis(last.createdAt) < 5 * 60 * 1000L) return
            if (last.content == ch.content) return
        }
        createSnapshotRow(ch, "auto", ch.content, "", ch.revision)
        val allAutos = dao.snapshotsFor(ch.id).filter { it.reason == "auto" }.sortedByDescending { it.createdAt }
        for (s in allAutos.drop(100)) {
            if (s.deletedAt == null) {
                dao.putSnapshot(s.copy(deletedAt = nowIso()))
                queueMutation("snapshot", s.id, "delete", JSONObject(), 0)
            }
        }
    }

    suspend fun createSnapshotRow(ch: ChapterEntity, reason: String, content: String, note: String, chapterRevision: Int): SnapshotEntity {
        val now = nowIso()
        val text = normalizeNewlines(content)
        val snap = SnapshotEntity(
            id = UUID.randomUUID().toString(), chapterId = ch.id, bookId = ch.bookId, title = ch.title,
            content = text, wordCount = countWords(text), reason = reason, chapterRevision = chapterRevision,
            note = note.take(1000), createdAt = now, createdByDeviceId = null, deletedAt = null, baseRevision = 0,
        )
        dao.putSnapshot(snap)
        queueMutation(
            "snapshot", snap.id, "upsert",
            JSONObject()
                .put("chapterId", snap.chapterId).put("bookId", snap.bookId).put("title", snap.title)
                .put("content", snap.content).put("reason", snap.reason)
                .put("chapterRevision", snap.chapterRevision).put("note", snap.note),
            0,
        )
        return snap
    }

    suspend fun manualSnapshot(chapterId: String, liveText: String, note: String): Boolean {
        saveChapterContent(chapterId, liveText)
        val ch = dao.chapter(chapterId) ?: return false
        createSnapshotRow(ch, "manual", ch.content, note.trim(), ch.revision)
        return true
    }

    suspend fun snapshotBeforeFormat(chapterId: String, liveText: String) {
        saveChapterContent(chapterId, liveText)
        val ch = dao.chapter(chapterId) ?: return
        createSnapshotRow(ch, "beforeFormat", ch.content, "", ch.revision)
    }

    suspend fun restoreSnapshot(snapshotId: String, liveText: String): String? {
        val snapshot = dao.snapshot(snapshotId) ?: return null
        val chapterId = snapshot.chapterId
        saveChapterContent(chapterId, liveText)
        val ch = dao.chapter(chapterId) ?: return null
        createSnapshotRow(ch, "beforeRestore", ch.content, "", ch.revision)
        val now = nowIso()
        val updated = ch.copy(
            content = normalizeNewlines(snapshot.content), wordCount = countWords(snapshot.content), updatedAt = now,
        )
        dao.putChapter(updated)
        queueMutation("chapter", chapterId, "upsert", chapterPayload(updated), ch.baseRevision)
        return updated.content
    }

    /** P1-10：把所选 hunk 合并结果写入当前章节；合并前自动保存 beforeRestore 快照。 */
    suspend fun mergeIntoChapter(chapterId: String, liveText: String, mergedText: String): String? {
        saveChapterContent(chapterId, liveText)
        val ch = dao.chapter(chapterId) ?: return null
        createSnapshotRow(ch, "beforeRestore", ch.content, "局部合并前快照", ch.revision)
        val text = normalizeNewlines(mergedText)
        val updated = ch.copy(
            content = text, wordCount = countWords(text), updatedAt = nowIso(),
        )
        dao.putChapter(updated)
        queueMutation("chapter", chapterId, "upsert", chapterPayload(updated), ch.baseRevision)
        return updated.content
    }

    // ───────────────────────── 冲突解决 ─────────────────────────

    suspend fun resolveConflict(conflictId: String, resolution: String, deviceId: String, deviceName: String) {
        api.resolveConflict(conflictId, resolution, deviceId, deviceName)
    }

    // ───────────────────────── 同步 ─────────────────────────

    suspend fun syncNow(deviceId: String, deviceName: String): SyncOutcome {
        return try {
            val push = pushOutbox(deviceId, deviceName)
            val pull = pullAll(deviceId, deviceName)
            val open = dao.openConflicts().size
            SyncOutcome(
                ok = true,
                error = push.error,
                pushed = push.pushed, pulled = pull.count, conflicts = open,
                epochReset = pull.epochReset, rejected = push.rejected,
                changedChapters = push.changedChapters + pull.changedChapters,
            )
        } catch (e: ApiException) {
            SyncOutcome(ok = false, error = e.message)
        } catch (e: Exception) {
            SyncOutcome(ok = false, error = "同步失败：${e.message ?: "网络错误"}")
        }
    }

    private data class PushInfo(val pushed: Int, val error: String?, val rejected: Int, val changedChapters: Set<String>)
    private data class PullInfo(val count: Int, val changedChapters: Set<String>, val epochReset: Boolean)

    private suspend fun pushOutbox(deviceId: String, deviceName: String): PushInfo {
        var pushed = 0
        var rejected = 0
        var firstError: String? = null
        val changed = mutableSetOf<String>()
        var loops = 0
        while (loops < 300) {
            loops++
            val batch = dao.outboxBatch(200)
            if (batch.isEmpty()) break
            val mutations = JSONArray()
            for (e in batch) {
                val m = JSONObject()
                    .put("clientMutationId", e.clientMutationId)
                    .put("entityType", e.entityType)
                    .put("entityId", e.entityId)
                    .put("action", e.action)
                    .put("baseRevision", e.baseRevision)
                val payload = try { JSONObject(e.payloadJson.ifEmpty { "{}" }) } catch (_: Exception) { JSONObject() }
                m.put("payload", payload)
                mutations.put(m)
            }
            val res = api.push(deviceId, deviceName, mutations)
            val results = res.optJSONArray("results") ?: JSONArray()
            val byId = batch.associateBy { it.clientMutationId }
            var processed = 0
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val sent = byId[r.optString("clientMutationId")] ?: continue
                processed++
                val status = r.optString("status")
                if (status == "rejected") {
                    rejected++
                    firstError = r.optJSONObject("error")?.optString("message", "同步被拒绝") ?: "同步被拒绝"
                    dao.deleteOutbox(sent.clientMutationId)
                    continue
                }
                val conflictObj = if (r.isNull("conflict")) null else r.optJSONObject("conflict")
                val hasConflict = status == "conflict" || conflictObj != null || r.has("reason")
                if (hasConflict) {
                    if (removeOutboxIfUnchanged(sent)) {
                        r.optJSONObject("current")?.let {
                            applyEntity(sent.entityType, it)
                            if (sent.entityType == "chapter") changed.add(sent.entityId)
                        }
                        r.optJSONObject("copy")?.let {
                            applyEntity("chapter", it)
                            changed.add(it.optString("id"))
                        }
                        conflictObj?.let { applyEntity("conflict", it) }
                    }
                    pushed++
                    continue
                }
                if (removeOutboxIfUnchanged(sent)) {
                    if (sent.entityType == "snapshot") {
                        // 快照没有 revision
                    } else {
                        val rev = r.optInt("revision", sent.baseRevision)
                        val updatedAt = str(r, "updatedAt", nowIso())
                        when (sent.entityType) {
                            "chapter" -> dao.chapter(sent.entityId)?.let {
                                dao.putChapter(it.copy(revision = rev, baseRevision = rev, updatedAt = updatedAt))
                            }
                            "book" -> dao.book(sent.entityId)?.let {
                                dao.putBook(it.copy(revision = rev, baseRevision = rev, updatedAt = updatedAt))
                            }
                            "volume" -> dao.volume(sent.entityId)?.let {
                                dao.putVolume(it.copy(revision = rev, baseRevision = rev, updatedAt = updatedAt))
                            }
                            "setting" -> dao.setting(sent.entityId)?.let {
                                dao.putSetting(it.copy(revision = rev, baseRevision = rev, updatedAt = updatedAt))
                            }
                        }
                    }
                }
                pushed++
            }
            if (processed == 0) break
            if (processed < 200) {
                val remaining = dao.outboxBatch(1)
                if (remaining.isEmpty()) break
            }
        }
        return PushInfo(pushed, firstError, rejected, changed)
    }

    private suspend fun pullAll(deviceId: String, deviceName: String): PullInfo {
        var cursor = dao.meta("cursor")?.toLongOrNull() ?: 0L
        var epoch = dao.meta("epoch")
        var count = 0
        var epochReset = false
        val changed = mutableSetOf<String>()
        var guard = 0
        while (guard < 1000) {
            guard++
            val res = api.pull(cursor, 500, deviceId, deviceName)
            val serverEpoch = str(res, "epoch", "")
            if (serverEpoch.isNotEmpty()) {
                if (epoch == null) {
                    epoch = serverEpoch
                    dao.putMeta(MetaEntity("epoch", serverEpoch))
                } else if (epoch != serverEpoch) {
                    db.withTransaction {
                        dao.clearBooksExceptPending()
                        dao.clearVolumesExceptPending()
                        dao.clearChaptersExceptPending()
                        dao.clearSnapshotsExceptPending()
                        dao.clearSettingsExceptPending()
                        dao.clearConflicts()
                    }
                    cursor = 0L
                    epoch = serverEpoch
                    dao.putMeta(MetaEntity("epoch", epoch))
                    dao.putMeta(MetaEntity("cursor", "0"))
                    epochReset = true
                    continue
                }
            }
            val changes = res.optJSONArray("changes") ?: JSONArray()
            for (i in 0 until changes.length()) {
                val change = changes.getJSONObject(i)
                val type = str(change, "entityType", "")
                val id = str(change, "entityId", "")
                val data = change.optJSONObject("data")
                if (type.isEmpty() || id.isEmpty() || data == null) continue
                if (dao.outboxFor(type, id) != null) continue
                applyEntity(type, data)
                count++
                if (type == "chapter") changed.add(id)
            }
            val next = res.optLong("nextSeq", cursor)
            cursor = next
            dao.putMeta(MetaEntity("cursor", cursor.toString()))
            if (!res.optBoolean("hasMore", false)) break
        }
        dao.putMeta(MetaEntity("lastSyncAt", nowIso()))
        return PullInfo(count, changed, epochReset)
    }

    private suspend fun applyEntity(type: String, data: JSONObject) {
        when (type) {
            "book" -> dao.putBook(parseBook(data))
            "volume" -> dao.putVolume(parseVolume(data))
            "chapter" -> dao.putChapter(parseChapter(data))
            "snapshot" -> dao.putSnapshot(parseSnapshot(data))
            "setting" -> {
                val key = str(data, "key", "")
                if (key.isNotEmpty()) dao.putSetting(parseSetting(data))
            }
            "conflict" -> {
                val id = str(data, "id", "")
                if (id.isNotEmpty()) dao.putConflict(parseConflict(data))
            }
        }
    }

    private fun str(obj: JSONObject, key: String, def: String = ""): String =
        if (obj.isNull(key)) def else obj.optString(key, def)

    private fun strOrNull(obj: JSONObject, key: String): String? =
        if (obj.isNull(key)) null else obj.optString(key, "")

    private fun parseBook(d: JSONObject) = BookEntity(
        id = str(d, "id"), title = str(d, "title", "未命名作品"), author = str(d, "author"),
        intro = str(d, "intro"), sortOrder = d.optInt("sortOrder", 0),
        revision = d.optInt("revision", 0), createdAt = str(d, "createdAt"), updatedAt = str(d, "updatedAt"),
        updatedByDeviceId = strOrNull(d, "updatedByDeviceId"), deletedAt = strOrNull(d, "deletedAt"),
        baseRevision = d.optInt("revision", 0),
    )

    private fun parseVolume(d: JSONObject) = VolumeEntity(
        id = str(d, "id"), bookId = str(d, "bookId"), title = str(d, "title", "新卷"),
        sortOrder = d.optInt("sortOrder", 0), revision = d.optInt("revision", 0),
        createdAt = str(d, "createdAt"), updatedAt = str(d, "updatedAt"),
        updatedByDeviceId = strOrNull(d, "updatedByDeviceId"), deletedAt = strOrNull(d, "deletedAt"),
        baseRevision = d.optInt("revision", 0),
    )

    private fun parseChapter(d: JSONObject) = ChapterEntity(
        id = str(d, "id"), bookId = str(d, "bookId"), volumeId = strOrNull(d, "volumeId"),
        title = str(d, "title"), content = str(d, "content"), kind = str(d, "kind", "body"),
        sortOrder = d.optInt("sortOrder", 0), wordCount = d.optInt("wordCount", 0),
        revision = d.optInt("revision", 0), createdAt = str(d, "createdAt"), updatedAt = str(d, "updatedAt"),
        updatedByDeviceId = strOrNull(d, "updatedByDeviceId"), deletedAt = strOrNull(d, "deletedAt"),
        baseRevision = d.optInt("revision", 0),
    )

    private fun parseSnapshot(d: JSONObject) = SnapshotEntity(
        id = str(d, "id"), chapterId = str(d, "chapterId"), bookId = str(d, "bookId"),
        title = str(d, "title"), content = str(d, "content"), wordCount = d.optInt("wordCount", 0),
        reason = str(d, "reason", "manual"), chapterRevision = d.optInt("chapterRevision", 0),
        note = str(d, "note"), createdAt = str(d, "createdAt"),
        createdByDeviceId = strOrNull(d, "createdByDeviceId"), deletedAt = strOrNull(d, "deletedAt"),
        baseRevision = 0,
    )

    private fun parseSetting(d: JSONObject) = SettingEntity(
        key = str(d, "key"), valueJson = str(d, "valueJson", "null"),
        revision = d.optInt("revision", 0), updatedAt = str(d, "updatedAt"),
        updatedByDeviceId = strOrNull(d, "updatedByDeviceId"), baseRevision = d.optInt("revision", 0),
    )

    private fun parseConflict(d: JSONObject) = ConflictEntity(
        id = str(d, "id"), entityType = str(d, "entityType"), entityId = str(d, "entityId"),
        bookId = str(d, "bookId"), chapterId = strOrNull(d, "chapterId"),
        copyChapterId = strOrNull(d, "copyChapterId"), reason = str(d, "reason"),
        deviceId = str(d, "deviceId"), deviceName = str(d, "deviceName"),
        baseRevision = d.optInt("baseRevision", 0), serverRevision = d.optInt("serverRevision", 0),
        createdAt = str(d, "createdAt"), resolvedAt = strOrNull(d, "resolvedAt"),
        resolution = strOrNull(d, "resolution"), resolvedByDeviceId = strOrNull(d, "resolvedByDeviceId"),
    )

    // ───────────────────────── 导出 / 备份 ─────────────────────────

    suspend fun buildLocalTxt(bookId: String, options: ExportOptions): String? {
        val b = dao.book(bookId) ?: return null
        val volumes = dao.allVolumesOnce().map {
            TxtVolume(it.id, it.bookId, it.title, it.sortOrder, it.createdAt, it.deletedAt)
        }
        val chapters = dao.allChaptersOnce().map {
            TxtChapter(it.id, it.bookId, it.volumeId, it.title, it.content, it.kind, it.sortOrder, it.createdAt, it.deletedAt)
        }
        return buildTxtLocal(
            TxtBook(b.id, b.title, b.author, b.intro), volumes, chapters, options,
        )
    }

    /** P1-08：离线生成 DOCX（不依赖网络）。 */
    suspend fun buildLocalDocx(bookId: String, options: ExportOptions): ByteArray? {
        val b = dao.book(bookId) ?: return null
        val volumes = dao.allVolumesOnce().map {
            TxtVolume(it.id, it.bookId, it.title, it.sortOrder, it.createdAt, it.deletedAt)
        }
        val chapters = dao.allChaptersOnce().map {
            TxtChapter(it.id, it.bookId, it.volumeId, it.title, it.content, it.kind, it.sortOrder, it.createdAt, it.deletedAt)
        }
        return buildDocxBytes(TxtBook(b.id, b.title, b.author, b.intro), volumes, chapters, options)
    }

    suspend fun fetchServerExport(bookId: String, format: String, options: ExportOptions): DownloadResult {
        val json = JSONObject()
            .put("includeOutline", options.includeOutline)
            .put("includeBookHeader", options.includeBookHeader)
            .put("includeVolumeTitles", options.includeVolumeTitles)
            .put("includeChapterTitles", options.includeChapterTitles)
            .put("template", options.template)
        return api.exportBook(bookId, format, json)
    }

    suspend fun fetchBackupExport(): DownloadResult = api.exportBackup()

    suspend fun importBackup(bytes: ByteArray, filename: String): String {
        val res = api.importBackup(bytes, filename)
        val counts = res.optJSONObject("counts")
        val summary = if (counts != null) {
            "导入成功：书 ${counts.optInt("books")}、卷 ${counts.optInt("volumes")}、章 ${counts.optInt("chapters")}、快照 ${counts.optInt("snapshots")}"
        } else "导入成功"
        return summary
    }

    // ───────────────────────── P1：搜索/替换、TXT 拆章、统计、异地备份 ─────────────────────────

    suspend fun searchBook(bookId: String, query: String, caseSensitive: Boolean): SearchResponse =
        parseSearchResponse(api.searchBook(bookId, query, caseSensitive))

    suspend fun replaceInBook(
        bookId: String,
        query: String,
        replacement: String,
        caseSensitive: Boolean,
        deviceId: String,
    ): ReplaceResponse = parseReplaceResponse(api.replaceInBook(bookId, query, replacement, caseSensitive, deviceId))

    suspend fun previewTxtImport(text: String, title: String): TxtPreview =
        parseTxtPreview(api.previewTxtImport(text, title))

    suspend fun importTxtBook(
        title: String,
        author: String,
        intro: String,
        text: String,
        deviceId: String,
    ): TxtImportResult {
        val payload = JSONObject()
            .put("title", title)
            .put("author", author)
            .put("intro", intro)
            .put("text", text)
            .put("deviceId", deviceId)
        return parseTxtImportResult(api.importTxtBook(payload))
    }

    suspend fun pushDailyStat(deviceId: String, deviceName: String, date: String, words: Int) {
        api.pushDailyStat(deviceId, deviceName, date, words)
    }

    suspend fun fetchDailyStats(days: Int): DailyStats = parseDailyStats(api.fetchDailyStats(days))

    suspend fun remoteBackupStatus(): RemoteBackupStatus = parseRemoteBackupStatus(api.remoteBackupStatus())

    suspend fun remoteBackupUpload(): String {
        val res = api.remoteBackupUpload()
        val upload = res.optJSONObject("upload")
        val filename = upload?.optString("filename", "") ?: ""
        val bytes = upload?.optInt("bytes", 0) ?: 0
        return "已上传 $filename（$bytes 字节）"
    }

    suspend fun remoteBackupDrill(): String {
        val res = api.remoteBackupDrill()
        val remoteFile = res.optString("remoteFile", "")
        val integrity = res.optString("integrity", "")
        val bytes = res.optInt("bytes", 0)
        return "恢复演练通过：$remoteFile，integrity=$integrity，$bytes 字节"
    }

    // ───────────── P2：图文预览、AI 辅助 ─────────────

    suspend fun fetchRichDoc(chapterId: String): RichDocInfo? = parseRichDoc(api.fetchRichDoc(chapterId))

    suspend fun aiStatus(): AiStatusInfo = parseAiStatus(api.aiStatus())

    suspend fun saveAiConfig(endpoint: String, model: String, apiKey: String): AiStatusInfo =
        parseAiStatus(api.saveAiConfig(endpoint, model, apiKey))

    suspend fun clearAiConfig(): AiStatusInfo = parseAiStatus(api.clearAiConfig())

    suspend fun aiAssist(action: String, text: String, instruction: String, context: String): String {
        val res = api.aiAssist(action, text, instruction, context)
        return res.optString("text", "")
    }
}
