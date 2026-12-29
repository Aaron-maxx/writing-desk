package site.yuyu.xiezuotai.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.writePrefs by preferencesDataStore(name = "write_prefs")

class LocalPrefs(private val context: Context) {
    private object Keys {
        val DEVICE_ID = stringPreferencesKey("device_id")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val SERVER_URL = stringPreferencesKey("server_url")
        val LAST_BOOK = stringPreferencesKey("last_book")
        val LAST_CHAPTER = stringPreferencesKey("last_chapter")
    }

    val serverUrl: Flow<String> = context.writePrefs.data.map { it[Keys.SERVER_URL] ?: DEFAULT_SERVER_URL }
    val deviceName: Flow<String> = context.writePrefs.data.map { it[Keys.DEVICE_NAME] ?: "" }

    suspend fun ensureDeviceId(): String {
        val current = context.writePrefs.data.first()[Keys.DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val id = UUID.randomUUID().toString()
        context.writePrefs.edit { it[Keys.DEVICE_ID] = id }
        return id
    }

    suspend fun getServerUrl(): String = context.writePrefs.data.first()[Keys.SERVER_URL] ?: DEFAULT_SERVER_URL

    suspend fun setServerUrl(url: String) {
        context.writePrefs.edit { it[Keys.SERVER_URL] = url.trim() }
    }

    suspend fun getDeviceName(): String = context.writePrefs.data.first()[Keys.DEVICE_NAME] ?: ""

    suspend fun setDeviceName(name: String) {
        context.writePrefs.edit { it[Keys.DEVICE_NAME] = name.trim().take(80) }
    }

    suspend fun setLastPosition(bookId: String?, chapterId: String?) {
        context.writePrefs.edit {
            if (bookId == null) it.remove(Keys.LAST_BOOK) else it[Keys.LAST_BOOK] = bookId
            if (chapterId == null) it.remove(Keys.LAST_CHAPTER) else it[Keys.LAST_CHAPTER] = chapterId
        }
    }

    suspend fun lastBookId(): String? = context.writePrefs.data.first()[Keys.LAST_BOOK]
    suspend fun lastChapterId(): String? = context.writePrefs.data.first()[Keys.LAST_CHAPTER]

    companion object {
        const val DEFAULT_SERVER_URL = "https://deepseek-harness-yuyu.site/write/"
    }
}
