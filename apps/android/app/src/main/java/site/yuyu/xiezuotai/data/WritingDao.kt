package site.yuyu.xiezuotai.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WritingDao {
    @Query("SELECT * FROM books ORDER BY sortOrder ASC, createdAt ASC")
    fun books(): Flow<List<BookEntity>>

    @Query("SELECT * FROM volumes ORDER BY sortOrder ASC, createdAt ASC")
    fun volumes(): Flow<List<VolumeEntity>>

    @Query("SELECT * FROM chapters ORDER BY sortOrder ASC, createdAt ASC")
    fun chapters(): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM snapshots WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    fun snapshots(): Flow<List<SnapshotEntity>>

    @Query("SELECT * FROM settings")
    fun settingRows(): Flow<List<SettingEntity>>

    @Query("SELECT * FROM conflicts ORDER BY createdAt DESC")
    fun conflicts(): Flow<List<ConflictEntity>>

    @Query("SELECT COUNT(*) FROM outbox")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM outbox ORDER BY createdAt ASC LIMIT :limit")
    suspend fun outboxBatch(limit: Int): List<OutboxEntity>

    @Query("SELECT * FROM outbox WHERE entityType = :type AND entityId = :id LIMIT 1")
    suspend fun outboxFor(type: String, id: String): OutboxEntity?

    @Query("SELECT * FROM outbox WHERE clientMutationId = :id LIMIT 1")
    suspend fun outboxById(id: String): OutboxEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putOutbox(entry: OutboxEntity)

    @Query("DELETE FROM outbox WHERE clientMutationId = :id")
    suspend fun deleteOutbox(id: String)

    @Query("DELETE FROM outbox WHERE entityType = :type AND entityId = :id")
    suspend fun deleteOutboxFor(type: String, id: String)

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun book(id: String): BookEntity?

    @Query("SELECT * FROM volumes WHERE id = :id")
    suspend fun volume(id: String): VolumeEntity?

    @Query("SELECT * FROM chapters WHERE id = :id")
    suspend fun chapter(id: String): ChapterEntity?

    @Query("SELECT * FROM snapshots WHERE id = :id")
    suspend fun snapshot(id: String): SnapshotEntity?

    @Query("SELECT * FROM snapshots WHERE chapterId = :chapterId AND deletedAt IS NULL ORDER BY createdAt DESC")
    suspend fun snapshotsFor(chapterId: String): List<SnapshotEntity>

    @Query("SELECT * FROM settings WHERE setting_key = :key")
    suspend fun setting(key: String): SettingEntity?

    @Query("SELECT * FROM conflicts WHERE id = :id")
    suspend fun conflict(id: String): ConflictEntity?

    @Query("SELECT * FROM conflicts WHERE resolvedAt IS NULL ORDER BY createdAt DESC")
    suspend fun openConflicts(): List<ConflictEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putBook(row: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putVolume(row: VolumeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putChapter(row: ChapterEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSnapshot(row: SnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSetting(row: SettingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putConflict(row: ConflictEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteBookRow(id: String)

    @Query("DELETE FROM volumes WHERE id = :id")
    suspend fun deleteVolumeRow(id: String)

    @Query("DELETE FROM chapters WHERE id = :id")
    suspend fun deleteChapterRow(id: String)

    @Query("SELECT value FROM meta WHERE k = :key")
    suspend fun meta(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMeta(row: MetaEntity)

    @Query("SELECT * FROM daily_stats WHERE date = :date")
    suspend fun daily(date: String): DailyStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDaily(row: DailyStatEntity)

    @Query("DELETE FROM books WHERE id NOT IN (SELECT entityId FROM outbox WHERE entityType = 'book')")
    suspend fun clearBooksExceptPending()

    @Query("DELETE FROM volumes WHERE id NOT IN (SELECT entityId FROM outbox WHERE entityType = 'volume')")
    suspend fun clearVolumesExceptPending()

    @Query("DELETE FROM chapters WHERE id NOT IN (SELECT entityId FROM outbox WHERE entityType = 'chapter')")
    suspend fun clearChaptersExceptPending()

    @Query("DELETE FROM snapshots WHERE id NOT IN (SELECT entityId FROM outbox WHERE entityType = 'snapshot')")
    suspend fun clearSnapshotsExceptPending()

    @Query("DELETE FROM settings WHERE setting_key NOT IN (SELECT entityId FROM outbox WHERE entityType = 'setting')")
    suspend fun clearSettingsExceptPending()

    @Query("DELETE FROM conflicts")
    suspend fun clearConflicts()

    @Query("SELECT * FROM books")
    suspend fun allBooksOnce(): List<BookEntity>

    @Query("SELECT * FROM volumes")
    suspend fun allVolumesOnce(): List<VolumeEntity>

    @Query("SELECT * FROM chapters")
    suspend fun allChaptersOnce(): List<ChapterEntity>
}
