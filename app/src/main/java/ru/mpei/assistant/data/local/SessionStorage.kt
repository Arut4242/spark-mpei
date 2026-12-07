package ru.mpei.assistant.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Stable
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.mpei.assistant.data.model.schedule.SearchEntity

@Stable
open class SessionStorage internal constructor(
    private val sharedPreferences: SharedPreferences
) {

    private val _barsAccountRevision = MutableStateFlow(0L)
    val barsAccountRevision: StateFlow<Long> = _barsAccountRevision.asStateFlow()

    fun notifyBarsLogin() { _barsAccountRevision.value++ }

    constructor(context: Context) : this(initSecurePrefs(context))

    var barsCookies: String?
        get() = sharedPreferences.getString(KEY_BARS_COOKIES, null)
        set(value) = sharedPreferences.edit().putString(KEY_BARS_COOKIES, value).apply()

    var barsStudentUrl: String?
        get() = sharedPreferences.getString(KEY_BARS_STUDENT_URL, null)
        set(value) = sharedPreferences.edit().putString(KEY_BARS_STUDENT_URL, value).apply()

    var barsStudentId: String?
        get() = sharedPreferences.getString(KEY_BARS_STUDENT_ID, null)
            ?: barsStudentUrl?.let { url ->
                Regex("""studentID=([a-fA-F0-9\-]{36})""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
            }
        set(value) = sharedPreferences.edit().putString(KEY_BARS_STUDENT_ID, value).apply()

    var selectedGroupId: Long
        get() = sharedPreferences.getLong(KEY_SELECTED_GROUP_ID, -1L)
        set(value) = sharedPreferences.edit().putLong(KEY_SELECTED_GROUP_ID, value).apply()

    var selectedGroupName: String?
        get() = sharedPreferences.getString(KEY_SELECTED_GROUP_NAME, null)
        set(value) = sharedPreferences.edit().putString(KEY_SELECTED_GROUP_NAME, value).apply()

    var selectedScheduleType: String
        get() = sharedPreferences.getString(KEY_SELECTED_SCHEDULE_TYPE, "group") ?: "group"
        set(value) = sharedPreferences.edit().putString(KEY_SELECTED_SCHEDULE_TYPE, value).apply()

    var isNotificationsEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
        set(value) = sharedPreferences.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, value).apply()

    var isAbsenceNotificationsEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_ABSENCE_NOTIFICATIONS_ENABLED, true)
        set(value) = sharedPreferences.edit().putBoolean(KEY_ABSENCE_NOTIFICATIONS_ENABLED, value).apply()

    var hasShownAutostartPrompt: Boolean
        get() = sharedPreferences.getBoolean(KEY_AUTOSTART_PROMPTED, false)
        set(value) = sharedPreferences.edit().putBoolean(KEY_AUTOSTART_PROMPTED, value).apply()

    var reminderMinutesBefore: Int
        get() = sharedPreferences.getInt(KEY_REMINDER_MINUTES, 15)
        set(value) = sharedPreferences.edit().putInt(KEY_REMINDER_MINUTES, value).apply()

    var lastScheduleSyncTime: Long
        get() = sharedPreferences.getLong(KEY_LAST_SCHEDULE_SYNC, 0L)
        set(value) = sharedPreferences.edit().putLong(KEY_LAST_SCHEDULE_SYNC, value).apply()

    var syncIntervalMinutes: Long
        get() = sharedPreferences.getLong(KEY_SYNC_INTERVAL_MINUTES, 60L)
        set(value) = sharedPreferences.edit().putLong(KEY_SYNC_INTERVAL_MINUTES, value).apply()

    var appThemeMode: String
        get() = sharedPreferences.getString(KEY_APP_THEME_MODE, THEME_SYSTEM) ?: THEME_SYSTEM
        set(value) = sharedPreferences.edit().putString(KEY_APP_THEME_MODE, value).apply()

    var isSnowAnimationEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_SNOW_ANIMATION_ENABLED, true)
        set(value) = sharedPreferences.edit().putBoolean(KEY_SNOW_ANIMATION_ENABLED, value).apply()

    var osepLogin: String?
        get() = sharedPreferences.getString(KEY_OSEP_LOGIN, null)
        set(value) = sharedPreferences.edit().putString(KEY_OSEP_LOGIN, value).apply()

    var osepPassword: String?
        get() = sharedPreferences.getString(KEY_OSEP_PASSWORD, null)
        set(value) = sharedPreferences.edit().putString(KEY_OSEP_PASSWORD, value).apply()

    var isEmailNotificationsEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_EMAIL_NOTIFICATIONS_ENABLED, true)
        set(value) = sharedPreferences.edit().putBoolean(KEY_EMAIL_NOTIFICATIONS_ENABLED, value).apply()

    var isAutoUpdateCheckEnabled: Boolean
        get() = sharedPreferences.getBoolean(KEY_AUTO_UPDATE_CHECK_ENABLED, true)
        set(value) = sharedPreferences.edit().putBoolean(KEY_AUTO_UPDATE_CHECK_ENABLED, value).apply()

    var hasAcceptedPrivacyPolicy: Boolean
        get() = sharedPreferences.getBoolean(KEY_PRIVACY_POLICY_ACCEPTED, false)
        set(value) = sharedPreferences.edit().putBoolean(KEY_PRIVACY_POLICY_ACCEPTED, value).apply()

    var githubRepo: String
        get() = sharedPreferences.getString(KEY_GITHUB_REPO, null)?.takeIf { it == DEFAULT_GITHUB_REPO } ?: DEFAULT_GITHUB_REPO
        set(value) = sharedPreferences.edit().putString(KEY_GITHUB_REPO, value).apply()

    var lastUpdateCheckTime: Long
        get() = sharedPreferences.getLong(KEY_LAST_UPDATE_CHECK_TIME, 0L)
        set(value) = sharedPreferences.edit().putLong(KEY_LAST_UPDATE_CHECK_TIME, value).apply()

    var lastAppOpenTime: Long
        get() = sharedPreferences.getLong(KEY_LAST_APP_OPEN_TIME, 0L)
        set(value) = sharedPreferences.edit().putLong(KEY_LAST_APP_OPEN_TIME, value).apply()

    var lastBarsSyncTime: Long
        get() = sharedPreferences.getLong(KEY_LAST_BARS_SYNC_TIME, 0L)
        set(value) = sharedPreferences.edit().putLong(KEY_LAST_BARS_SYNC_TIME, value).apply()

    var lastBarsErrorTime: Long
        get() = sharedPreferences.getLong(KEY_LAST_BARS_ERROR_TIME, 0L)
        set(value) = sharedPreferences.edit().putLong(KEY_LAST_BARS_ERROR_TIME, value).apply()

    var lastEmailSyncTime: Long
        get() = sharedPreferences.getLong(KEY_LAST_EMAIL_SYNC_TIME, 0L)
        set(value) = sharedPreferences.edit().putLong(KEY_LAST_EMAIL_SYNC_TIME, value).apply()

    var lastEmailNewestUid: Long
        get() = sharedPreferences.getLong(KEY_LAST_EMAIL_NEWEST_UID, 0L)
        set(value) = sharedPreferences.edit().putLong(KEY_LAST_EMAIL_NEWEST_UID, value).apply()

    var lastEmailUnreadCount: Int
        get() = sharedPreferences.getInt(KEY_LAST_EMAIL_UNREAD_COUNT, 0)
        set(value) = sharedPreferences.edit().putInt(KEY_LAST_EMAIL_UNREAD_COUNT, value).apply()

    private val jsonHelper = Json { ignoreUnknownKeys = true }

    private val _favoriteSchedulesFlow = MutableStateFlow<List<SearchEntity>>(loadFavoriteSchedules())
    val favoriteSchedulesFlow: StateFlow<List<SearchEntity>> = _favoriteSchedulesFlow.asStateFlow()

    private fun loadFavoriteSchedules(): List<SearchEntity> {
        val json = sharedPreferences.getString(KEY_FAVORITE_SCHEDULES, null)
        if (json != null) {
            try {
                return jsonHelper.decodeFromString<List<SearchEntity>>(json)
            } catch (e: Exception) {
                // fall through
            }
        }
        val currentId = selectedGroupId
        val currentName = selectedGroupName
        if (currentId != -1L && !currentName.isNullOrBlank()) {
            val initial = listOf(SearchEntity(id = currentId, label = currentName, type = selectedScheduleType))
            try {
                val initJson = jsonHelper.encodeToString(initial)
                sharedPreferences.edit().putString(KEY_FAVORITE_SCHEDULES, initJson).apply()
            } catch (e: Exception) {}
            return initial
        }
        return emptyList()
    }

    var favoriteSchedules: List<SearchEntity>
        get() = _favoriteSchedulesFlow.value
        set(value) {
            try {
                val json = jsonHelper.encodeToString(value)
                sharedPreferences.edit().putString(KEY_FAVORITE_SCHEDULES, json).apply()
            } catch (e: Exception) {
                // Ignore serialization error
            }
            _favoriteSchedulesFlow.value = value
        }

    fun isScheduleFavorite(id: Long, type: String? = null): Boolean {
        return _favoriteSchedulesFlow.value.any { it.id == id && (type == null || it.type == type) }
    }

    fun toggleFavoriteSchedule(entity: SearchEntity): Boolean {
        val current = _favoriteSchedulesFlow.value.toMutableList()
        val effectiveType = entity.type ?: "group"
        val normalized = entity.copy(type = effectiveType)
        val index = current.indexOfFirst { it.id == normalized.id && (it.type ?: "group") == effectiveType }
        val isAdded: Boolean
        if (index >= 0) {
            current.removeAt(index)
            isAdded = false
        } else {
            current.add(0, normalized)
            isAdded = true
        }
        favoriteSchedules = current
        return isAdded
    }

    fun addFavoriteSchedule(entity: SearchEntity) {
        val current = _favoriteSchedulesFlow.value.toMutableList()
        val effectiveType = entity.type ?: "group"
        val normalized = entity.copy(type = effectiveType)
        current.removeAll { it.id == normalized.id && (it.type ?: "group") == effectiveType }
        current.add(0, normalized)
        favoriteSchedules = current
    }

    fun removeFavoriteSchedule(id: Long, type: String? = null) {
        val current = _favoriteSchedulesFlow.value.filterNot {
            it.id == id && (type == null || (it.type ?: "group") == type)
        }
        favoriteSchedules = current
    }

    var isFavoritesBarExpanded: Boolean
        get() = sharedPreferences.getBoolean(KEY_FAVORITES_BAR_EXPANDED, false)
        set(value) = sharedPreferences.edit().putBoolean(KEY_FAVORITES_BAR_EXPANDED, value).apply()

    val isOsepAuthorized: Boolean
        get() = !osepLogin.isNullOrBlank() && !osepPassword.isNullOrBlank()

    fun clearSession() {
        sharedPreferences.edit()
            .remove(KEY_BARS_COOKIES)
            .remove(KEY_BARS_STUDENT_URL)
            .remove(KEY_BARS_STUDENT_ID)
            .apply()
        _barsAccountRevision.value++
    }

    fun clearOsepSession() {
        sharedPreferences.edit()
            .remove(KEY_OSEP_LOGIN)
            .remove(KEY_OSEP_PASSWORD)
            .apply()
    }

    fun hasDatabasePassphrase(): Boolean =
        !sharedPreferences.getString(KEY_DATABASE_PASSPHRASE, null).isNullOrBlank()

    /**
     * Возвращает или безопасно генерирует криптографический ключ для шифрования SQLite базы данных (SQLCipher).
     * Сам 32-байтный ключ хранится в защищённом аппаратном хранилище EncryptedSharedPreferences (Android Keystore AES-256).
     */
    fun getOrCreateDatabasePassphrase(): ByteArray {
        val existingHex = sharedPreferences.getString(KEY_DATABASE_PASSPHRASE, null)
        if (!existingHex.isNullOrBlank()) {
            return hexToBytes(existingHex)
        }
        val randomBytes = ByteArray(32)
        java.security.SecureRandom().nextBytes(randomBytes)
        val hex = bytesToHex(randomBytes)
        sharedPreferences.edit().putString(KEY_DATABASE_PASSPHRASE, hex).commit()
        return randomBytes
    }

    companion object {
        private const val PREFS_FILENAME = "bars_secure_prefs"
        private const val LEGACY_FALLBACK_FILENAME = "bars_secure_prefs_fallback"

        private fun initSecurePrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            val prefs = try {
                createEncryptedPrefs(context, masterKey)
            } catch (e: Exception) {
                ru.mpei.assistant.util.AppLogger.e("SessionStorage", "Ошибка инициализации EncryptedSharedPreferences, сброс повреждённого хранилища", e)
                deleteEncryptedDatabaseFiles(context)
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                        context.deleteSharedPreferences(PREFS_FILENAME)
                    } else {
                        context.getSharedPreferences(PREFS_FILENAME, Context.MODE_PRIVATE).edit().clear().commit()
                    }
                    createEncryptedPrefs(context, masterKey)
                } catch (fatal: Exception) {
                    ru.mpei.assistant.util.AppLogger.e("SessionStorage", "Критическая ошибка: Android KeyStore недоступен. Открытый fallback запрещён из соображений безопасности.", fatal)
                    throw IllegalStateException("Аппаратное защищённое хранилище Android Keystore недоступно. Сохранение учётных данных в открытом виде запрещено.", fatal)
                }
            }

            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    context.deleteSharedPreferences(LEGACY_FALLBACK_FILENAME)
                } else {
                    context.getSharedPreferences(LEGACY_FALLBACK_FILENAME, Context.MODE_PRIVATE).edit().clear().commit()
                }
            } catch (_: Exception) {}

            return prefs
        }

        private fun deleteEncryptedDatabaseFiles(context: Context) {
            try {
                val dbFile = context.getDatabasePath("mpei_assistant.db")
                listOf(
                    dbFile,
                    java.io.File(dbFile.path + "-wal"),
                    java.io.File(dbFile.path + "-shm"),
                    java.io.File(dbFile.path + "-journal")
                ).forEach { file ->
                    try {
                        if (file.exists()) file.delete()
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {}
        }

        private fun createEncryptedPrefs(context: Context, masterKey: MasterKey): SharedPreferences {
            return EncryptedSharedPreferences.create(
                context,
                PREFS_FILENAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        private const val KEY_DATABASE_PASSPHRASE = "key_database_passphrase"
        private const val KEY_BARS_COOKIES = "key_bars_cookies"
        private const val KEY_BARS_STUDENT_URL = "key_bars_student_url"
        private const val KEY_BARS_STUDENT_ID = "key_bars_student_id"
        private const val KEY_SELECTED_GROUP_ID = "key_selected_group_id"
        private const val KEY_SELECTED_GROUP_NAME = "key_selected_group_name"
        private const val KEY_SELECTED_SCHEDULE_TYPE = "key_selected_schedule_type"
        private const val KEY_FAVORITE_SCHEDULES = "key_favorite_schedules"
        private const val KEY_FAVORITES_BAR_EXPANDED = "key_favorites_bar_expanded"
        private const val KEY_NOTIFICATIONS_ENABLED = "key_notifications_enabled"
        private const val KEY_ABSENCE_NOTIFICATIONS_ENABLED = "key_absence_notifications_enabled"
        private const val KEY_AUTOSTART_PROMPTED = "key_autostart_prompted"
        private const val KEY_REMINDER_MINUTES = "key_reminder_minutes"
        private const val KEY_LAST_SCHEDULE_SYNC = "key_last_schedule_sync"
        private const val KEY_SYNC_INTERVAL_MINUTES = "key_sync_interval_minutes"
        private const val KEY_OSEP_LOGIN = "key_osep_login"
        private const val KEY_OSEP_PASSWORD = "key_osep_password"
        private const val KEY_EMAIL_NOTIFICATIONS_ENABLED = "key_email_notifications_enabled"
        private const val KEY_AUTO_UPDATE_CHECK_ENABLED = "key_auto_update_check_enabled"
        private const val KEY_PRIVACY_POLICY_ACCEPTED = "key_privacy_policy_accepted"
        private const val KEY_GITHUB_REPO = "key_github_repo"
        private const val KEY_LAST_UPDATE_CHECK_TIME = "key_last_update_check_time"
        private const val KEY_LAST_APP_OPEN_TIME = "key_last_app_open_time"
        private const val KEY_LAST_BARS_SYNC_TIME = "key_last_bars_sync_time"
        private const val KEY_LAST_BARS_ERROR_TIME = "key_last_bars_error_time"
        private const val KEY_LAST_EMAIL_SYNC_TIME = "key_last_email_sync_time"
        private const val KEY_LAST_EMAIL_NEWEST_UID = "key_last_email_newest_uid"
        private const val KEY_LAST_EMAIL_UNREAD_COUNT = "key_last_email_unread_count"
        private const val KEY_APP_THEME_MODE = "key_app_theme_mode"
        private const val KEY_SNOW_ANIMATION_ENABLED = "key_snow_animation_enabled"
        const val THEME_SYSTEM = "SYSTEM"
        const val THEME_LIGHT = "LIGHT"
        const val THEME_DARK = "DARK"
        const val DEFAULT_GITHUB_REPO = "Arut4242/spark-mpei"

        fun bytesToHex(bytes: ByteArray): String =
            bytes.joinToString("") { "%02x".format(it) }

        fun hexToBytes(hex: String): ByteArray {
            val result = ByteArray(hex.length / 2)
            for (i in result.indices) {
                val index = i * 2
                result[i] = hex.substring(index, index + 2).toInt(16).toByte()
            }
            return result
        }
    }
}
