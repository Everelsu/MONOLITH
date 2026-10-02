package app.monolith.data.account

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.monolith.core.crypto.KdfParams
import app.monolith.data.local.SqlCipherFactory
import app.monolith.domain.model.VaultType
import java.util.Base64
import java.util.UUID

/** Аккаунт на устройстве: свой email, своя база, свои ключи. */
data class Account(val id: String, val email: String)

/**
 * Ключевой материал аккаунтов — то, что нужно прочитать **до** расшифровки базы.
 *
 * Чтобы понять, открывает ли введённый мастер-пароль аккаунт, нужны соль KDF,
 * параметры Argon2 и verifier. Внутри зашифрованной базы их держать нельзя:
 * чтобы их прочитать, база уже должна быть открыта тем самым паролем.
 *
 * ## Мультиаккаунт
 *
 * У каждого аккаунта свой файл базы (`vault_<id>.db`) и свой ключ SQLCipher.
 * Раньше база была одна на устройство, и повторная регистрация открывала
 * старый файл новым ключом — SQLCipher отвечал «file is not a database».
 *
 * Внутри аккаунта живут два профиля — основной и тревожный («второе дно»).
 * Они делят файл базы, а разделяют их запросы по `vault_id`.
 *
 * Хранится в `EncryptedSharedPreferences` под ключом из Android Keystore.
 */
class AccountRegistry(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        appContext,
        FILE_NAME,
        MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    init {
        migrateSingleVault()
    }

    /** Запись реестра для одного профиля аккаунта. */
    data class Entry(
        val vaultId: Long,
        val type: VaultType,
        val kdfSalt: ByteArray,
        val kdfParams: KdfParams,
        /** HKDF(Master Key, "verify") — проверка пароля без расшифровки базы. */
        val verifier: ByteArray,
        /** Ключ SQLCipher под Stretched Key этого профиля. */
        val wrappedDatabaseKey: String,
        /** User Key под Stretched Key этого профиля. */
        val wrappedUserKey: String,
        /** User Key под ключом восстановления. Только у основного профиля. */
        val recoveryWrappedUserKey: String?,
        /**
         * Ключ базы под ключом восстановления.
         *
         * Без него восстановление по ключу могло вернуть только User Key,
         * а базу приходилось создавать заново — то есть «восстановление»
         * стирало все записи. У аккаунтов, созданных до этого поля, его нет.
         */
        val recoveryWrappedDatabaseKey: String?,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Entry) return false
            return vaultId == other.vaultId &&
                type == other.type &&
                kdfSalt.contentEquals(other.kdfSalt) &&
                kdfParams == other.kdfParams &&
                verifier.contentEquals(other.verifier) &&
                wrappedDatabaseKey == other.wrappedDatabaseKey &&
                wrappedUserKey == other.wrappedUserKey &&
                recoveryWrappedUserKey == other.recoveryWrappedUserKey &&
                recoveryWrappedDatabaseKey == other.recoveryWrappedDatabaseKey
        }

        override fun hashCode(): Int {
            var result = vaultId.hashCode()
            result = 31 * result + kdfSalt.contentHashCode()
            result = 31 * result + verifier.contentHashCode()
            result = 31 * result + wrappedDatabaseKey.hashCode()
            return result
        }
    }

    // ── Аккаунты ────────────────────────────────────────────────────────────

    fun accounts(): List<Account> = accountIds().mapNotNull(::account)

    fun hasAccounts(): Boolean = accountIds().isNotEmpty()

    fun account(id: String): Account? =
        prefs.getString(accountKey(id, FIELD_EMAIL), null)?.let { Account(id, it) }

    fun findByEmail(normalizedEmail: String): Account? =
        accounts().firstOrNull { it.email == normalizedEmail }

    /** Последний аккаунт, в который входили, — его и предлагает экран блокировки. */
    fun activeAccountId(): String? {
        val ids = accountIds()
        return prefs.getString(KEY_ACTIVE, null)?.takeIf { it in ids } ?: ids.firstOrNull()
    }

    fun setActive(accountId: String) {
        prefs.edit().putString(KEY_ACTIVE, accountId).apply()
    }

    fun newAccountId(): String = UUID.randomUUID().toString()

    fun addAccount(account: Account) {
        prefs.edit()
            .putString(accountKey(account.id, FIELD_EMAIL), account.email)
            .putString(KEY_ACCOUNTS, (accountIds() + account.id).distinct().joinToString(SEPARATOR))
            .commit()
    }

    /** Стирает всё, что реестр знает об аккаунте. База удаляется отдельно. */
    fun removeAccount(accountId: String) {
        val prefix = accountKey(accountId, "")
        prefs.edit().apply {
            prefs.all.keys.filter { it.startsWith(prefix) }.forEach(::remove)
            putString(KEY_ACCOUNTS, (accountIds() - accountId).joinToString(SEPARATOR))
            if (prefs.getString(KEY_ACTIVE, null) == accountId) remove(KEY_ACTIVE)
        }.commit()
    }

    // ── Профили аккаунта ────────────────────────────────────────────────────

    fun hasDecoy(accountId: String): Boolean =
        prefs.contains(vaultKey(accountId, VAULT_DECOY, FIELD_VERIFIER))

    /**
     * Все профили аккаунта сразу.
     *
     * Разблокировка проверяет пароль против каждого, и время ответа не зависит
     * от того, какой совпал: иначе по задержке было бы видно, что тревожный
     * профиль вообще заведён.
     */
    fun entries(accountId: String): List<Entry> =
        listOfNotNull(entry(accountId, VAULT_MAIN), entry(accountId, VAULT_DECOY))

    fun entry(accountId: String, vaultId: Long): Entry? {
        fun string(field: String) = prefs.getString(vaultKey(accountId, vaultId, field), null)
        fun int(field: String, default: Int) = prefs.getInt(vaultKey(accountId, vaultId, field), default)

        return Entry(
            vaultId = vaultId,
            type = if (vaultId == VAULT_MAIN) VaultType.MAIN else VaultType.DECOY,
            kdfSalt = string(FIELD_SALT)?.let(::decode) ?: return null,
            kdfParams = KdfParams(
                memoryKib = int(FIELD_KDF_MEMORY, KdfParams.DEFAULT_MEMORY_KIB),
                iterations = int(FIELD_KDF_ITERATIONS, KdfParams.DEFAULT_ITERATIONS),
                parallelism = int(FIELD_KDF_PARALLELISM, KdfParams.DEFAULT_PARALLELISM),
            ),
            verifier = string(FIELD_VERIFIER)?.let(::decode) ?: return null,
            wrappedDatabaseKey = string(FIELD_WRAPPED_DB_KEY) ?: return null,
            wrappedUserKey = string(FIELD_WRAPPED_USER_KEY) ?: return null,
            recoveryWrappedUserKey = string(FIELD_RECOVERY_WRAPPED),
            recoveryWrappedDatabaseKey = string(FIELD_RECOVERY_WRAPPED_DB),
        )
    }

    fun save(accountId: String, entry: Entry) {
        fun key(field: String) = vaultKey(accountId, entry.vaultId, field)
        prefs.edit().apply {
            putString(key(FIELD_SALT), encode(entry.kdfSalt))
            putInt(key(FIELD_KDF_MEMORY), entry.kdfParams.memoryKib)
            putInt(key(FIELD_KDF_ITERATIONS), entry.kdfParams.iterations)
            putInt(key(FIELD_KDF_PARALLELISM), entry.kdfParams.parallelism)
            putString(key(FIELD_VERIFIER), encode(entry.verifier))
            putString(key(FIELD_WRAPPED_DB_KEY), entry.wrappedDatabaseKey)
            putString(key(FIELD_WRAPPED_USER_KEY), entry.wrappedUserKey)
            putOrRemove(key(FIELD_RECOVERY_WRAPPED), entry.recoveryWrappedUserKey)
            putOrRemove(key(FIELD_RECOVERY_WRAPPED_DB), entry.recoveryWrappedDatabaseKey)
        }.commit()
    }

    /** Удаляет тревожный профиль. Записи из базы вычищаются отдельно. */
    fun removeDecoy(accountId: String) {
        val prefix = vaultKey(accountId, VAULT_DECOY, "")
        prefs.edit().apply {
            prefs.all.keys.filter { it.startsWith(prefix) }.forEach(::remove)
        }.commit()
    }

    // ── Биометрия ───────────────────────────────────────────────────────────

    /**
     * Ключи сессии, завёрнутые ключом Keystore с биометрической защитой.
     *
     * Один на аккаунт: палец открывает тот профиль, из которого биометрию
     * включили, — номер профиля лежит внутри полезной нагрузки.
     */
    fun biometricPayload(accountId: String): String? =
        prefs.getString(accountKey(accountId, FIELD_BIOMETRIC), null)

    fun saveBiometricPayload(accountId: String, payload: String?) {
        prefs.edit().putOrRemove(accountKey(accountId, FIELD_BIOMETRIC), payload).apply()
    }

    // ── Ограничение попыток входа ───────────────────────────────────────────

    /** Неудачи подряд и момент окончания паузы — см. `UnlockThrottle`. */
    fun throttleState(): Pair<Int, Long> =
        prefs.getInt(KEY_UNLOCK_FAILURES, 0) to prefs.getLong(KEY_UNLOCK_BLOCKED_UNTIL, 0L)

    fun saveThrottleState(failures: Int, blockedUntil: Long) {
        // commit, а не apply: убитый сразу после ошибки процесс не должен
        // уносить с собой счётчик.
        prefs.edit()
            .putInt(KEY_UNLOCK_FAILURES, failures)
            .putLong(KEY_UNLOCK_BLOCKED_UNTIL, blockedUntil)
            .commit()
    }

    // ── Служебное ───────────────────────────────────────────────────────────

    private fun accountIds(): List<String> =
        prefs.getString(KEY_ACCOUNTS, null)
            ?.split(SEPARATOR)
            ?.filter(String::isNotBlank)
            .orEmpty()

    /**
     * Переносит хранилище из однопользовательской версии.
     *
     * Ключи вида `vault_1_*` уезжают под новый аккаунт, файл `monolith.db`
     * переименовывается в его базу. Биометрия не переносится: ключ Keystore
     * теперь свой у каждого аккаунта, и её нужно включить заново.
     */
    private fun migrateSingleVault() {
        if (prefs.contains(KEY_ACCOUNTS) || !prefs.contains(LEGACY_MAIN_VERIFIER)) return

        val accountId = newAccountId()
        val editor = prefs.edit()
        prefs.all.forEach { (key, value) ->
            if (!key.startsWith(LEGACY_PREFIX)) return@forEach
            editor.remove(key)
            if (key.endsWith("_$FIELD_BIOMETRIC")) return@forEach
            val moved = accountKey(accountId, key)
            when (value) {
                is String -> editor.putString(moved, value)
                is Int -> editor.putInt(moved, value)
            }
        }
        editor.putString(accountKey(accountId, FIELD_EMAIL), prefs.getString(LEGACY_MAIN_EMAIL, "").orEmpty())
        editor.putString(KEY_ACCOUNTS, accountId)
        editor.putString(KEY_ACTIVE, accountId)
        editor.commit()

        SqlCipherFactory.adoptLegacyDatabase(appContext, accountId)
    }

    private fun accountKey(accountId: String, field: String) = "acc_${accountId}_$field"

    private fun vaultKey(accountId: String, vaultId: Long, field: String) =
        accountKey(accountId, "vault_${vaultId}_$field")

    private fun SharedPreferences.Editor.putOrRemove(key: String, value: String?) =
        if (value == null) remove(key) else putString(key, value)

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decode(value: String): ByteArray = Base64.getDecoder().decode(value)

    companion object {
        private const val FILE_NAME = "monolith_registry"

        /** Идентификаторы профилей внутри аккаунта фиксированы: их ровно два. */
        const val VAULT_MAIN = 1L
        const val VAULT_DECOY = 2L

        /** Длина случайного ключа SQLCipher. */
        const val DB_KEY_LENGTH = 32

        private const val KEY_ACCOUNTS = "accounts"
        private const val KEY_ACTIVE = "active_account"
        private const val KEY_UNLOCK_FAILURES = "unlock_failures"
        private const val KEY_UNLOCK_BLOCKED_UNTIL = "unlock_blocked_until"
        private const val SEPARATOR = ","

        private const val LEGACY_PREFIX = "vault_"
        private const val LEGACY_MAIN_VERIFIER = "vault_1_verifier"
        private const val LEGACY_MAIN_EMAIL = "vault_1_email"

        private const val FIELD_EMAIL = "email"
        private const val FIELD_SALT = "salt"
        private const val FIELD_KDF_MEMORY = "kdf_memory"
        private const val FIELD_KDF_ITERATIONS = "kdf_iterations"
        private const val FIELD_KDF_PARALLELISM = "kdf_parallelism"
        private const val FIELD_VERIFIER = "verifier"
        private const val FIELD_WRAPPED_DB_KEY = "wrapped_db_key"
        private const val FIELD_WRAPPED_USER_KEY = "wrapped_user_key"
        private const val FIELD_RECOVERY_WRAPPED = "recovery_wrapped"
        private const val FIELD_RECOVERY_WRAPPED_DB = "recovery_wrapped_db"
        private const val FIELD_BIOMETRIC = "biometric"
    }
}
