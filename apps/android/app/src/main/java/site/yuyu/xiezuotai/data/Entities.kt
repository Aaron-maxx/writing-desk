package site.yuyu.xiezuotai.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String,
    val intro: String,
    val sortOrder: Int,
    val revision: Int,
    val createdAt: String,
    val updatedAt: String,
    val updatedByDeviceId: String? = null,
    val deletedAt: String? = null,
    val baseRevision: Int = 0,
)

@Entity(tableName = "volumes")
data class VolumeEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val title: String,
    val sortOrder: Int,
    val revision: Int,
    val createdAt: String,
    val updatedAt: String,
    val updatedByDeviceId: String? = null,
    val deletedAt: String? = null,
    val baseRevision: Int = 0,
)

@Entity(tableName = "chapters")
data class ChapterEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val volumeId: String?,
    val title: String,
    val content: String,
    val kind: String,
    val sortOrder: Int,
    val wordCount: Int,
    val revision: Int,
    val createdAt: String,
    val updatedAt: String,
    val updatedByDeviceId: String? = null,
    val deletedAt: String? = null,
    val baseRevision: Int = 0,
)

@Entity(tableName = "snapshots")
data class SnapshotEntity(
    @PrimaryKey val id: String,
    val chapterId: String,
    val bookId: String,
    val title: String,
    val content: String,
    val wordCount: Int,
    val reason: String,
    val chapterRevision: Int,
    val note: String,
    val createdAt: String,
    val createdByDeviceId: String? = null,
    val deletedAt: String? = null,
    val baseRevision: Int = 0,
)

@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey @ColumnInfo(name = "setting_key") val key: String,
    val valueJson: String,
    val revision: Int,
    val updatedAt: String,
    val updatedByDeviceId: String? = null,
    val baseRevision: Int = 0,
)

@Entity(tableName = "conflicts")
data class ConflictEntity(
    @PrimaryKey val id: String,
    val entityType: String,
    val entityId: String,
    val bookId: String,
    val chapterId: String? = null,
    val copyChapterId: String? = null,
    val reason: String,
    val deviceId: String,
    val deviceName: String,
    val baseRevision: Int,
    val serverRevision: Int,
    val createdAt: String,
    val resolvedAt: String? = null,
    val resolution: String? = null,
    val resolvedByDeviceId: String? = null,
)

@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val clientMutationId: String,
    val entityType: String,
    val entityId: String,
    val action: String,
    val payloadJson: String,
    val baseRevision: Int,
    val createdAt: String,
)

@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey @ColumnInfo(name = "k") val key: String,
    val value: String,
)

@Entity(tableName = "daily_stats")
data class DailyStatEntity(
    @PrimaryKey val date: String,
    val added: Int,
    val activeMs: Long,
    val lastInputAt: Long,
)
