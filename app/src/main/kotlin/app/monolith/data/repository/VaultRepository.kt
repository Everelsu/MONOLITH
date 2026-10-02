package app.monolith.data.repository

import app.monolith.core.crypto.CryptoService
import app.monolith.core.crypto.KdfParams
import app.monolith.core.crypto.KeyDerivation
import app.monolith.core.crypto.RecoveryKey
import app.monolith.core.crypto.VaultKeys
import app.monolith.core.crypto.VaultSession
import app.monolith.core.crypto.wipe
import app.monolith.core.security.ClipboardGuard
import app.monolith.data.account.Account
import app.monolith.data.account.AccountRegistry
import app.monolith.data.local.DatabaseProvider
import app.monolith.data.local.entity.AuditEventEntity
import app.monolith.data.local.entity.VaultProfileEntity
import app.monolith.data.sync.SyncEngine
import app.monolith.domain.model.AuditEventType
import app.monolith.domain.model.VaultType
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/** Чем закончилась попытка разблокировки. */
sealed interface UnlockResult {
    /** Пароль подошёл. [vaultType] говорит, какое хранилище открылось. */
    data class Success(val vaultType: VaultType) : UnlockResult

    /** Пароль не подошёл ни к одному профилю. */
    data class WrongPassword(val attemptsLeft: Int) : UnlockResult

    /** Слишком много неудач — ввод заблокирован до [until]. */
    data class Throttled(val until: Long) : UnlockResult

    /** Такого аккаунта на устройстве нет. */
    data object NoAccount : UnlockResult
}

/** Результат регистрации: ключ восстановления показывается ровно один раз. */
data class RegistrationResult(val recoveryKey: String)

/** Аккаунт с таким email уже заведён на этом устройстве. */
class AccountExistsException(val account: Account) :
    IllegalStateException("Аккаунт ${account.email} уже есть на этом устройстве")

/** Чем закончилось восстановление по ключу. */
enum class RecoveryResult {
    /** Доступ восстановлен, записи на месте. */
    RESTORED,

    /**
     * Доступ восстановлен, но база создана заново.
     *
     * Так бывает только у аккаунтов, созданных до того, как ключ базы стал
     * заворачиваться ключом восстановления: развернуть старую базу нечем.
     */
    RESTORED_EMPTY,

    /** Ключ не подошёл или введён с ошибкой. */
    INVALID_KEY,
}

/**
 * Аккаунты устройства: создание, разблокировка, обслуживание.
 *
 * Здесь сходятся все уровни иерархии ключей: Argon2id над мастер-паролем,
 * User Key под ним и ключ базы, завёрнутый под каждый профиль аккаунта.
 */
@Singleton
class VaultRepository @Inject constructor(
    private val registry: AccountRegistry,
    private val databases: DatabaseProvider,
    private val crypto: CryptoService,
    private val keyDerivation: KeyDerivation,
    private val session: VaultSession,
    private val throttle: UnlockThrottle,
    private val clipboard: ClipboardGuard,
    private val sync: SyncEngine,
) {

    // ── Аккаунты ────────────────────────────────────────────────────────────

    fun accounts(): List<Account> = registry.accounts()

    fun hasAccounts(): Boolean = registry.hasAccounts()

    /** Аккаунт, который предлагает экран блокировки. */
    fun activeAccount(): Account? = registry.activeAccountId()?.let(registry::account)

    fun selectAccount(accountId: String) = registry.setActive(accountId)

    /** Аккаунт открытой сессии. */
    fun currentAccount(): Account? = session.current?.accountId?.let(registry::account)

    /** Занят ли email другим аккаунтом этого устройства. */
    fun isEmailTaken(email: String): Boolean =
        registry.findByEmail(KeyDerivation.normalizeEmail(email)) != null

    fun hasDecoy(): Boolean = session.current?.accountId?.let(registry::hasDecoy) ?: false

    /**
     * Создаёт новый аккаунт.
     *
     * У аккаунта свой файл базы и свой случайный ключ к нему. Раньше файл был
     * один на устройство: повторная регистрация открывала старый файл новым
     * ключом, и SQLCipher падал с «file is not a database».
     *
     * @throws AccountExistsException если email уже занят на этом устройстве.
     */
    suspend fun register(
        email: String,
        masterPassword: String,
        params: KdfParams = KdfParams.STANDARD,
    ): RegistrationResult {
        val normalizedEmail = KeyDerivation.normalizeEmail(email)
        registry.findByEmail(normalizedEmail)?.let { throw AccountExistsException(it) }

        val accountId = registry.newAccountId()
        val salt = KeyDerivation.saltForEmail(normalizedEmail)
        val masterKey = keyDerivation.deriveMasterKey(masterPassword, salt, params)
        val stretchedKey = keyDerivation.stretchedKey(masterKey)

        val userKey = crypto.newKey()
        val databaseKey = crypto.randomBytes(AccountRegistry.DB_KEY_LENGTH)
        val recoveryKey = RecoveryKey.generate(crypto)
        val recoveryWrappingKey = RecoveryKey.wrappingKey(crypto, RecoveryKey.parse(recoveryKey))

        // На случай, если от прошлой неудачной попытки остался файл.
        databases.destroy(accountId)

        registry.save(
            accountId,
            AccountRegistry.Entry(
                vaultId = AccountRegistry.VAULT_MAIN,
                type = VaultType.MAIN,
                kdfSalt = salt,
                kdfParams = params,
                verifier = keyDerivation.verifier(masterKey),
                wrappedDatabaseKey = crypto.wrapKey(stretchedKey, databaseKey),
                wrappedUserKey = crypto.wrapKey(stretchedKey, userKey),
                recoveryWrappedUserKey = crypto.wrapKey(recoveryWrappingKey, userKey),
                recoveryWrappedDatabaseKey = crypto.wrapKey(recoveryWrappingKey, databaseKey),
            ),
        )
        registry.addAccount(Account(accountId, normalizedEmail))
        registry.setActive(accountId)

        openSession(accountId, AccountRegistry.VAULT_MAIN, VaultType.MAIN, masterKey, userKey, databaseKey)
        ensureProfileRow(AccountRegistry.VAULT_MAIN, VaultType.MAIN, normalizedEmail)
        recordEvent(AuditEventType.UNLOCK)
        sync.onUnlocked(normalizedEmail, authHash(masterKey))

        stretchedKey.wipe()
        recoveryWrappingKey.wipe()
        return RegistrationResult(recoveryKey)
    }

    /**
     * Разблокировка аккаунта.
     *
     * Пароль проверяется против **каждого** профиля, и цикл не прерывается на
     * первом совпадении. Иначе по времени ответа можно было бы понять, что
     * тревожный профиль вообще заведён.
     */
    suspend fun unlock(accountId: String, masterPassword: String): UnlockResult {
        val account = registry.account(accountId) ?: return UnlockResult.NoAccount
        throttle.blockedUntil()?.let { return UnlockResult.Throttled(it) }

        val (entry, masterKey) = match(accountId, masterPassword)
            ?: return UnlockResult.WrongPassword(throttle.registerFailure())

        val stretchedKey = keyDerivation.stretchedKey(masterKey)
        val databaseKey = crypto.unwrapKey(stretchedKey, entry.wrappedDatabaseKey)
        val userKey = crypto.unwrapKey(stretchedKey, entry.wrappedUserKey)
        stretchedKey.wipe()

        openSession(accountId, entry.vaultId, entry.type, masterKey, userKey, databaseKey)
        registry.setActive(accountId)
        throttle.reset()

        // Тихая метка: вход по тревожному паролю виден только из основного
        // профиля, на экране «Здоровье».
        recordEvent(if (entry.type == VaultType.DECOY) AuditEventType.DURESS else AuditEventType.UNLOCK)
        if (entry.type == VaultType.MAIN) sync.onUnlocked(account.email, authHash(masterKey))
        return UnlockResult.Success(entry.type)
    }

    /**
     * Разблокировка ключами, развёрнутыми биометрией.
     *
     * Master Key при таком входе не восстанавливается: он выводится только из
     * мастер-пароля. Для работы он и не нужен — записи шифруются User Key.
     */
    fun unlockWithKeys(accountId: String, vaultId: Long, databaseKey: ByteArray, userKey: ByteArray): Boolean {
        val entry = registry.entry(accountId, vaultId) ?: return false
        return runCatching {
            openSession(accountId, entry.vaultId, entry.type, ByteArray(0), userKey, databaseKey)
            registry.setActive(accountId)
            throttle.reset()
            if (entry.type == VaultType.MAIN) sync.onUnlockedWithoutPassword()
            true
        }.getOrElse {
            lock()
            false
        }
    }

    /** Проверка мастер-пароля открытого профиля — перед опасными действиями. */
    suspend fun verifyMasterPassword(password: String): Boolean {
        val keys = session.current ?: return false
        val entry = registry.entry(keys.accountId, keys.vaultId) ?: return false
        val candidate = keyDerivation.deriveMasterKey(password, entry.kdfSalt, entry.kdfParams)
        val matches = CryptoService.constantTimeEquals(keyDerivation.verifier(candidate), entry.verifier)
        candidate.wipe()
        return matches
    }

    /**
     * Заводит тревожный профиль в открытом аккаунте.
     *
     * Ключ базы у него тот же — оба пароля открывают один файл, а разделяют
     * профили запросы по `vault_id`.
     *
     * @return `false`, если тревожный пароль совпадает с основным: тогда
     * разблокировка всегда открывала бы основной профиль, и второе дно
     * молча не работало бы.
     */
    suspend fun createDecoy(decoyPassword: String): Boolean {
        val keys = session.requireKeys()
        require(keys.vaultType == VaultType.MAIN) { "Второе дно настраивается только из основного профиля" }

        val mainEntry = requireNotNull(registry.entry(keys.accountId, AccountRegistry.VAULT_MAIN))
        if (verifies(mainEntry, decoyPassword)) return false

        // Своя случайная соль: совпадение солей выдало бы, что профилей два.
        val salt = crypto.randomBytes(SALT_LENGTH)
        val masterKey = keyDerivation.deriveMasterKey(decoyPassword, salt, mainEntry.kdfParams)
        val stretchedKey = keyDerivation.stretchedKey(masterKey)
        val decoyUserKey = crypto.newKey()

        registry.save(
            keys.accountId,
            AccountRegistry.Entry(
                vaultId = AccountRegistry.VAULT_DECOY,
                type = VaultType.DECOY,
                kdfSalt = salt,
                kdfParams = mainEntry.kdfParams,
                verifier = keyDerivation.verifier(masterKey),
                wrappedDatabaseKey = crypto.wrapKey(stretchedKey, keys.localDbKey),
                wrappedUserKey = crypto.wrapKey(stretchedKey, decoyUserKey),
                recoveryWrappedUserKey = null,
                recoveryWrappedDatabaseKey = null,
            ),
        )
        ensureProfileRow(AccountRegistry.VAULT_DECOY, VaultType.DECOY, currentAccount()?.email.orEmpty())

        masterKey.wipe()
        stretchedKey.wipe()
        decoyUserKey.wipe()
        return true
    }

    suspend fun removeDecoy() {
        val accountId = session.requireAccountId()
        registry.removeDecoy(accountId)
        runCatching { databases.require().vaultDao().delete(AccountRegistry.VAULT_DECOY) }
    }

    /**
     * Смена мастер-пароля.
     *
     * Перешифровываются ровно два блоба — завёрнутые ключ базы и User Key.
     * Ни одна запись не трогается, поэтому операция мгновенная.
     */
    suspend fun changeMasterPassword(currentPassword: String, newPassword: String): Boolean {
        val keys = session.current ?: return false
        val entry = registry.entry(keys.accountId, keys.vaultId) ?: return false
        if (!verifies(entry, currentPassword)) return false

        val salt = if (entry.type == VaultType.MAIN) {
            KeyDerivation.saltForEmail(currentAccount()?.email.orEmpty())
        } else {
            crypto.randomBytes(SALT_LENGTH)
        }
        val newMasterKey = keyDerivation.deriveMasterKey(newPassword, salt, entry.kdfParams)
        val newStretchedKey = keyDerivation.stretchedKey(newMasterKey)

        registry.save(
            keys.accountId,
            entry.copy(
                kdfSalt = salt,
                verifier = keyDerivation.verifier(newMasterKey),
                wrappedDatabaseKey = crypto.wrapKey(newStretchedKey, keys.localDbKey),
                wrappedUserKey = crypto.wrapKey(newStretchedKey, keys.userKey),
            ),
        )

        newStretchedKey.wipe()
        newMasterKey.wipe()
        return true
    }

    /**
     * Восстановление доступа по ключу восстановления.
     *
     * Ключ восстановления разворачивает и User Key, и ключ базы, поэтому записи
     * остаются на месте — меняется только мастер-пароль. Тревожный профиль
     * при этом удаляется: его пароль мог знать тот, кто принуждал.
     */
    suspend fun restoreWithRecoveryKey(
        accountId: String,
        recoveryKey: String,
        newPassword: String,
    ): RecoveryResult {
        val account = registry.account(accountId) ?: return RecoveryResult.INVALID_KEY
        val entry = registry.entry(accountId, AccountRegistry.VAULT_MAIN) ?: return RecoveryResult.INVALID_KEY
        val wrappedUserKey = entry.recoveryWrappedUserKey ?: return RecoveryResult.INVALID_KEY

        val secret = runCatching { RecoveryKey.parse(recoveryKey) }.getOrNull()
            ?: return RecoveryResult.INVALID_KEY
        val recoveryWrappingKey = RecoveryKey.wrappingKey(crypto, secret)
        secret.wipe()

        val userKey = runCatching { crypto.unwrapKey(recoveryWrappingKey, wrappedUserKey) }.getOrNull()
        if (userKey == null) {
            recoveryWrappingKey.wipe()
            return RecoveryResult.INVALID_KEY
        }

        val existingDatabaseKey = entry.recoveryWrappedDatabaseKey
            ?.let { runCatching { crypto.unwrapKey(recoveryWrappingKey, it) }.getOrNull() }
        val databaseKey = existingDatabaseKey ?: crypto.randomBytes(AccountRegistry.DB_KEY_LENGTH)
        if (existingDatabaseKey == null) databases.destroy(accountId)

        val salt = KeyDerivation.saltForEmail(account.email)
        val masterKey = keyDerivation.deriveMasterKey(newPassword, salt, entry.kdfParams)
        val stretchedKey = keyDerivation.stretchedKey(masterKey)

        registry.removeDecoy(accountId)
        registry.saveBiometricPayload(accountId, null)
        registry.save(
            accountId,
            entry.copy(
                kdfSalt = salt,
                verifier = keyDerivation.verifier(masterKey),
                wrappedDatabaseKey = crypto.wrapKey(stretchedKey, databaseKey),
                wrappedUserKey = crypto.wrapKey(stretchedKey, userKey),
                recoveryWrappedDatabaseKey = crypto.wrapKey(recoveryWrappingKey, databaseKey),
            ),
        )

        openSession(accountId, AccountRegistry.VAULT_MAIN, VaultType.MAIN, masterKey, userKey, databaseKey)
        ensureProfileRow(AccountRegistry.VAULT_MAIN, VaultType.MAIN, account.email)
        runCatching { databases.require().vaultDao().delete(AccountRegistry.VAULT_DECOY) }
        registry.setActive(accountId)
        throttle.reset()

        recoveryWrappingKey.wipe()
        stretchedKey.wipe()
        return if (existingDatabaseKey != null) RecoveryResult.RESTORED else RecoveryResult.RESTORED_EMPTY
    }

    /**
     * Удаляет открытый аккаунт с устройства: базу, ключи, биометрию.
     *
     * Вызывается только после [verifyMasterPassword] — экран это проверяет.
     */
    fun deleteCurrentAccount() {
        val accountId = session.current?.accountId ?: return
        lock()
        databases.destroy(accountId)
        registry.removeAccount(accountId)
    }

    /**
     * Блокировка.
     *
     * Сначала гаснет сессия — подписанные на неё потоки переключаются на пустые
     * и отпускают базу, — и только потом закрывается соединение. В обратном
     * порядке живые запросы успевали обратиться к уже закрытой базе.
     */
    fun lock() {
        session.lock()
        databases.close()
        clipboard.clearOnLock()
        sync.reset()
    }

    // ── Внутреннее ──────────────────────────────────────────────────────────

    /** Находит профиль, который открывает пароль. Перебирает все — см. [unlock]. */
    private suspend fun match(accountId: String, password: String): Pair<AccountRegistry.Entry, ByteArray>? {
        var matched: Pair<AccountRegistry.Entry, ByteArray>? = null
        for (entry in registry.entries(accountId)) {
            val candidateKey = keyDerivation.deriveMasterKey(password, entry.kdfSalt, entry.kdfParams)
            val verifier = keyDerivation.verifier(candidateKey)
            if (CryptoService.constantTimeEquals(verifier, entry.verifier) && matched == null) {
                matched = entry to candidateKey
            } else {
                candidateKey.wipe()
            }
        }
        return matched
    }

    private suspend fun verifies(entry: AccountRegistry.Entry, password: String): Boolean {
        val candidate = keyDerivation.deriveMasterKey(password, entry.kdfSalt, entry.kdfParams)
        val result = CryptoService.constantTimeEquals(keyDerivation.verifier(candidate), entry.verifier)
        candidate.wipe()
        return result
    }

    private fun openSession(
        accountId: String,
        vaultId: Long,
        type: VaultType,
        masterKey: ByteArray,
        userKey: ByteArray,
        databaseKey: ByteArray,
    ) {
        // Прежняя сессия гаснет до открытия новой базы — см. [lock].
        session.lock()
        databases.open(accountId, databaseKey)
        session.unlock(
            VaultKeys(
                accountId = accountId,
                vaultId = vaultId,
                vaultType = type,
                masterKey = masterKey,
                userKey = userKey,
                localDbKey = databaseKey,
            ),
        )
    }

    /** Строка профиля — цель внешних ключей всех записей. */
    private suspend fun ensureProfileRow(vaultId: Long, type: VaultType, email: String) {
        val dao = databases.require().vaultDao()
        if (dao.findById(vaultId) != null) return
        dao.upsert(
            VaultProfileEntity(
                id = vaultId,
                type = type.name,
                remoteUserId = null,
                email = email,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun authHash(masterKey: ByteArray): String =
        Base64.getEncoder().encodeToString(keyDerivation.authHash(masterKey))

    private suspend fun recordEvent(type: AuditEventType) {
        val vaultId = session.current?.vaultId ?: return
        runCatching {
            databases.require().auditDao().insert(
                AuditEventEntity(
                    vaultId = vaultId,
                    itemId = null,
                    type = type.name,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    private companion object {
        const val SALT_LENGTH = 32
    }
}
