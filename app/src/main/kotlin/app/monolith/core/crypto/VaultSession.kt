package app.monolith.core.crypto

import app.monolith.domain.model.VaultType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ключи открытого хранилища. Существуют только в оперативной памяти.
 *
 * Честная оговорка, которую лучше сказать самому, чем услышать в вопросе:
 * гарантированно затереть ключ в памяти JVM нельзя — сборщик мусора копирует
 * объекты, и промежуточные копии остаются в куче до следующей сборки.
 * [wipe] закрывает основной путь утечки (дамп памяти живого процесса),
 * а настоящая митигация — короткая сессия и агрессивная автоблокировка.
 */
class VaultKeys(
    /** Аккаунт, которому принадлежит открытая база. */
    val accountId: String,
    val vaultId: Long,
    val vaultType: VaultType,
    /** Из мастер-пароля. Не покидает устройство. */
    val masterKey: ByteArray,
    /** Развёрнутый User Key: им шифруются Item Key записей. */
    val userKey: ByteArray,
    /** Ключ SQLCipher. */
    val localDbKey: ByteArray,
) {
    fun wipe() {
        masterKey.wipe()
        userKey.wipe()
        localDbKey.wipe()
    }
}

/**
 * Держатель текущей сессии.
 *
 * Единственная точка, где приложение знает, открыто ли хранилище и какое
 * именно. Все запросы к базе фильтруются по [VaultKeys.vaultId] отсюда —
 * благодаря этому тревожный профиль физически не может показать записи
 * основного.
 */
class VaultSession {

    private val _keys = MutableStateFlow<VaultKeys?>(null)

    /** `null` — хранилище заблокировано. */
    val keys: StateFlow<VaultKeys?> = _keys.asStateFlow()

    val current: VaultKeys? get() = _keys.value

    val isUnlocked: Boolean get() = _keys.value != null

    /**
     * Идентификатор открытого профиля.
     *
     * @throws IllegalStateException если хранилище заблокировано — обращение
     * к данным при закрытой сессии это ошибка в коде, а не штатный случай.
     */
    fun requireVaultId(): Long =
        current?.vaultId ?: error("Хранилище заблокировано")

    fun requireAccountId(): String =
        current?.accountId ?: error("Хранилище заблокировано")

    fun requireKeys(): VaultKeys =
        current ?: error("Хранилище заблокировано")

    fun unlock(keys: VaultKeys) {
        _keys.value?.wipe()
        _keys.value = keys
    }

    fun lock() {
        _keys.value?.wipe()
        _keys.value = null
    }
}
