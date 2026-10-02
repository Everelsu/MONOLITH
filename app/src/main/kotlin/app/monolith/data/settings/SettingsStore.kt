package app.monolith.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.monolith.data.local.dao.ItemSort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "monolith_settings")

/** Через сколько блокировать хранилище без активности. */
enum class AutoLockTimeout(val minutes: Int, val label: String) {
    IMMEDIATELY(0, "Сразу"),
    ONE_MINUTE(1, "1 мин"),
    FIVE_MINUTES(5, "5 мин"),
    FIFTEEN_MINUTES(15, "15 мин"),
    ;

    val millis: Long get() = minutes * 60_000L

    companion object {
        fun fromMinutes(value: Int): AutoLockTimeout =
            entries.firstOrNull { it.minutes == value } ?: ONE_MINUTE
    }
}

/** Пользовательские настройки. */
data class Settings(
    val autoLock: AutoLockTimeout = AutoLockTimeout.ONE_MINUTE,
    val clipboardAutoClear: Boolean = true,
    val screenshotBlocked: Boolean = true,
    val syncEnabled: Boolean = true,
    val defaultSort: ItemSort = ItemSort.TITLE_ASC,
)

/**
 * Настройки приложения.
 *
 * Ничего секретного здесь нет — только предпочтения, — поэтому обычный
 * DataStore, а не зашифрованное хранилище. Ключевой материал лежит в
 * [app.monolith.data.account.AccountRegistry], настройки к нему отношения не имеют.
 *
 * Включена ли биометрия, здесь не хранится: это свойство аккаунта, и флаг
 * в общих настройках расходился с реальностью — например, после смены
 * мастер-пароля переключатель оставался включённым, а вход по отпечатку
 * уже не работал.
 */
@Singleton
class SettingsStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    val settings: Flow<Settings> = context.dataStore.data.map { prefs ->
        Settings(
            autoLock = AutoLockTimeout.fromMinutes(prefs[KEY_AUTO_LOCK] ?: 1),
            clipboardAutoClear = prefs[KEY_CLIPBOARD] ?: true,
            screenshotBlocked = prefs[KEY_SCREENSHOT] ?: true,
            syncEnabled = prefs[KEY_SYNC] ?: true,
            defaultSort = runCatching { ItemSort.valueOf(prefs[KEY_SORT].orEmpty()) }
                .getOrDefault(ItemSort.TITLE_ASC),
        )
    }

    suspend fun setClipboardAutoClear(value: Boolean) = put(KEY_CLIPBOARD, value)

    suspend fun setScreenshotBlocked(value: Boolean) = put(KEY_SCREENSHOT, value)

    suspend fun setSyncEnabled(value: Boolean) = put(KEY_SYNC, value)

    suspend fun setAutoLock(timeout: AutoLockTimeout) {
        context.dataStore.edit { it[KEY_AUTO_LOCK] = timeout.minutes }
    }

    suspend fun setDefaultSort(sort: ItemSort) {
        context.dataStore.edit { it[KEY_SORT] = sort.name }
    }

    /** Версия алгоритма стойкости, которой посчитаны оценки профиля `<аккаунт>_<профиль>`. */
    suspend fun strengthVersion(profile: String): Int =
        context.dataStore.data.first()[intPreferencesKey("strength_version_$profile")] ?: 0

    suspend fun setStrengthVersion(profile: String, version: Int) {
        context.dataStore.edit { it[intPreferencesKey("strength_version_$profile")] = version }
    }

    private suspend fun put(key: Preferences.Key<Boolean>, value: Boolean) {
        context.dataStore.edit { it[key] = value }
    }

    private companion object {
        val KEY_AUTO_LOCK = intPreferencesKey("auto_lock_minutes")
        val KEY_CLIPBOARD = booleanPreferencesKey("clipboard_auto_clear")
        val KEY_SCREENSHOT = booleanPreferencesKey("screenshot_blocked")
        val KEY_SYNC = booleanPreferencesKey("sync_enabled")
        val KEY_SORT = stringPreferencesKey("default_sort")
    }
}
