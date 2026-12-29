package site.yuyu.xiezuotai.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookEntity::class,
        VolumeEntity::class,
        ChapterEntity::class,
        SnapshotEntity::class,
        SettingEntity::class,
        ConflictEntity::class,
        OutboxEntity::class,
        MetaEntity::class,
        DailyStatEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): WritingDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "writing-desk.db",
            ).build().also { instance = it }
        }
    }
}
