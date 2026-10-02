package app.monolith.data.sync

import app.monolith.core.crypto.CryptoService
import app.monolith.core.crypto.VaultSession
import app.monolith.data.account.AccountRegistry
import app.monolith.data.local.DatabaseProvider
import app.monolith.data.local.entity.PasswordHistoryEntity
import app.monolith.data.local.entity.SyncStateEntity
import app.monolith.data.remote.ItemPayload
import app.monolith.data.remote.ItemsApi
import app.monolith.data.remote.RemoteItem
import app.monolith.data.repository.ItemRepository
import app.monolith.data.repository.toDomain
import app.monolith.data.repository.toEntity
import app.monolith.data.settings.SettingsStore
import app.monolith.domain.model.AuditEventType
import app.monolith.domain.model.CustomField
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.PasswordChangeReason
import app.monolith.domain.model.VaultType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Движок синхронизации.
 *
 * Принцип — offline-first: источник истины это локальная база, сеть
 * опциональна. Пользователь не должен замечать её отсутствия: запись
 * сохраняется мгновенно, помечается `is_dirty`, а отправка происходит,
 * когда получится.
 *
 * ```
 * СОХРАНЕНИЕ  запись в базу → is_dirty = 1 → интерфейс обновился сразу
 * PUSH        payload = AES-GCM(item_key, json(item)) → upsert с условием revision
 * PULL        всё, что изменилось после курсора → слить → сдвинуть курсор
 * ```
 */
@Singleton
class SyncEngine @Inject constructor(
    private val api: ItemsApi,
    private val databases: DatabaseProvider,
    private val items: ItemRepository,
    private val session: VaultSession,
    private val crypto: CryptoService,
    private val settings: SettingsStore,
    private val resolver: ConflictResolver,
    private val registry: AccountRegistry,
) {

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Disabled)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /**
     * Подключён ли сервер в этой сборке.
     *
     * Без адреса Supabase в `local.properties` синхронизации нет совсем,
     * и интерфейс её не показывает — вместо вечной ошибки «не настроено».
     */
    val isAvailable: Boolean get() = api.isConfigured

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob())
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * Полный цикл обмена.
     *
     * Сначала pull, потом push: так локальные правки накладываются на уже
     * актуальную картину, и конфликтов получается меньше.
     */
    suspend fun syncNow(): SyncStatus = mutex.withLock {
        val keys = session.current ?: return SyncStatus.Disabled.also { _status.value = it }

        // Тревожный профиль не синхронизируется вообще: иначе его
        // существование вычислялось бы по серверному трафику.
        if (keys.vaultType == VaultType.DECOY) {
            return SyncStatus.LocalOnly.also { _status.value = it }
        }

        if (!settings.settings.first().syncEnabled) {
            return SyncStatus.Disabled.also { _status.value = it }
        }

        if (!api.isConfigured) {
            return SyncStatus.Disabled.also { _status.value = it }
        }

        // Серверная сессия одна на устройство и переживает блокировку. Если
        // последним по паролю входили в другой аккаунт, а этот открыли
        // отпечатком, обмен пошёл бы под чужим пользователем: записи этого
        // аккаунта уехали бы в чужое серверное хранилище.
        val email = registry.account(keys.accountId)?.email
        if (email == null || !api.sessionEmail().equals(email, ignoreCase = true)) {
            return SyncStatus.Failed("Войдите мастер-паролем, чтобы синхронизировать").also { _status.value = it }
        }
        val userId = api.currentUserId()
            ?: return SyncStatus.Failed("Нет сессии на сервере").also { _status.value = it }

        _status.value = SyncStatus.Syncing

        val syncStateDao = databases.require().syncStateDao()
        val cursor = syncStateDao.find(keys.vaultId)?.lastCursor

        val pulled = pull(cursor)
        if (pulled.isFailure) {
            val pending = items.observePendingCount().first()
            return SyncStatus.Offline(pending).also { _status.value = it }
        }

        val pushed = push(userId)
        if (pushed.isFailure) {
            val pending = items.observePendingCount().first()
            return SyncStatus.Offline(pending).also { _status.value = it }
        }

        val now = System.currentTimeMillis()
        syncStateDao.upsert(
            SyncStateEntity(
                vaultId = keys.vaultId,
                // Курсор — серверное время последней полученной записи, а не часы
                // телефона: если они спешат, правки с других устройств, сделанные
                // в этом зазоре, не пришли бы никогда. Свои только что отправленные
                // записи вернутся следующим pull и совпадут с локальными.
                lastCursor = pulled.getOrNull() ?: cursor,
                lastSyncAt = now,
            ),
        )
        items.record(AuditEventType.SYNC)

        val conflicts = items.observeConflictedIds().first()
        val result = if (conflicts.isEmpty()) {
            SyncStatus.Synced(now)
        } else {
            SyncStatus.Conflict(conflicts.size)
        }
        _status.value = result
        return result
    }

    /** Забирает изменения с сервера и сливает их в локальную базу. */
    private suspend fun pull(cursor: String?): Result<String?> = runCatching {
        val keys = session.requireKeys()
        val remoteItems = api.pull(cursor).getOrThrow()
        var latest: String? = null

        for (remote in remoteItems) {
            // Записи идут по возрастанию updated_at, последняя — самая свежая.
            latest = remote.updatedAt
            val decoded = decode(remote, keys.userKey) ?: continue
            val local = items.find(remote.id)

            when {
                local == null -> {
                    items.saveFromSync(decoded)
                }

                else -> when (val resolution = resolver.resolve(local, decoded)) {
                    ConflictResolver.Resolution.Identical -> Unit

                    is ConflictResolver.Resolution.TakeRemote -> {
                        rememberLoser(resolution.loser)
                        // Папка на сервер не уходит: без этого каждая серверная
                        // победа выкидывала запись в «Без папки».
                        items.saveFromSync(resolution.winner.copy(folderId = local.folderId))
                    }

                    is ConflictResolver.Resolution.KeepLocal -> {
                        // Локальная версия свежее — серверная не пропадает,
                        // а остаётся в истории как конфликтующая.
                        rememberLoser(resolution.loser)
                    }
                }
            }
        }
        latest
    }

    /** Отправляет всё, что помечено `is_dirty`. */
    private suspend fun push(userId: String): Result<Int> = runCatching {
        val keys = session.requireKeys()
        val dao = databases.require().itemDao()
        val dirty = dao.listDirty(keys.vaultId)
        var sent = 0

        for (entity in dirty) {
            val item = entity.toDomain()
            // Свой Item Key на запись: без него шаринг невозможен — отдать
            // получателю User Key значит отдать всё хранилище.
            val itemKey = crypto.newKey()
            val payload = crypto.encryptPayload(itemKey, json.encodeToString(item.toPayload()))
            val wrappedKey = crypto.wrapKey(keys.userKey, itemKey)

            val remote = RemoteItem(
                id = item.id,
                userId = userId,
                type = "item",
                payload = payload,
                wrappedKey = wrappedKey,
                revision = item.revision + 1,
                updatedAt = Instant.ofEpochMilli(item.updatedAt).toString(),
                deletedAt = item.deletedAt?.let { Instant.ofEpochMilli(it).toString() },
            )

            when (val outcome = api.push(remote).getOrThrow()) {
                is ItemsApi.PushOutcome.Applied -> {
                    dao.markSynced(item.id, outcome.item.revision)
                    sent++
                }

                ItemsApi.PushOutcome.Conflict -> {
                    // На сервере уже более свежая версия: следующий pull
                    // принесёт её и разложит по правилам разрешения конфликтов.
                }
            }
            itemKey.fill(0)
        }
        sent
    }

    /** Кладёт проигравшую версию в историю паролей. */
    private suspend fun rememberLoser(loser: Item) {
        val password = loser.password
        if (password.isNullOrEmpty()) return
        databases.require().passwordHistoryDao().insert(
            PasswordHistoryEntity(
                itemId = loser.id,
                password = password,
                strengthScore = loser.strengthScore,
                changedAt = System.currentTimeMillis(),
                reason = PasswordChangeReason.SYNC_CONFLICT.name,
            ),
        )
    }

    /**
     * Расшифровывает серверную запись.
     *
     * Возвращает `null`, если конверт не открылся: одна испорченная строка
     * не должна ронять весь обмен — остальные записи синхронизируются.
     */
    private fun decode(remote: RemoteItem, userKey: ByteArray): Item? = runCatching {
        val itemKey = crypto.unwrapKey(userKey, remote.wrappedKey)
        val decrypted = crypto.decryptPayload(itemKey, remote.payload)
        itemKey.fill(0)
        val payload = json.decodeFromString<ItemPayload>(decrypted)

        Item(
            id = remote.id,
            vaultId = session.requireVaultId(),
            folderId = null,
            type = ItemType.fromName(payload.type),
            title = payload.title,
            username = payload.username,
            password = payload.password,
            url = payload.url,
            note = payload.note,
            totpSecret = payload.totpSecret,
            customFields = payload.customFields
                ?.let { runCatching { json.decodeFromString<List<CustomField>>(it) }.getOrNull() }
                .orEmpty(),
            strengthScore = 0,
            isFavorite = payload.isFavorite,
            createdAt = payload.createdAt,
            updatedAt = Instant.parse(remote.updatedAt).toEpochMilli(),
            passwordUpdatedAt = payload.passwordUpdatedAt,
            deletedAt = remote.deletedAt?.let { Instant.parse(it).toEpochMilli() },
            revision = remote.revision,
            isDirty = false,
        )
    }.getOrNull()

    private fun Item.toPayload() = ItemPayload(
        type = type.name,
        title = title,
        username = username,
        password = password,
        url = url,
        note = note,
        totpSecret = totpSecret,
        // Раньше здесь стоял null, и дополнительные поля терялись при первом же обмене.
        customFields = customFields.takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) },
        folderName = null,
        tags = tags.map { it.name },
        isFavorite = isFavorite,
        createdAt = createdAt,
        passwordUpdatedAt = passwordUpdatedAt,
    )

    /**
     * Вход на сервер после разблокировки мастер-паролем и первый обмен.
     *
     * На сервер уходит Auth Hash, а не пароль. Раньше вход не вызывался
     * нигде, и синхронизация навсегда застревала на «нет сессии».
     */
    fun onUnlocked(email: String, authHash: String) {
        if (!api.isConfigured) return
        scope.launch {
            if (api.ensureSession(email, authHash).isSuccess) {
                runCatching { syncNow() }
            }
        }
    }

    /**
     * Обмен после входа по отпечатку.
     *
     * Мастер-пароля нет, значит нет и Auth Hash для входа на сервер. Но
     * сохранённая сессия обычно жива, и раньше обмен после отпечатка просто
     * не начинался до ручного нажатия. Чужую сессию [syncNow] отвергнет сам.
     */
    fun onUnlockedWithoutPassword() {
        if (!api.isConfigured) return
        scope.launch { runCatching { syncNow() } }
    }

    /** Сбрасывает статус при блокировке хранилища. */
    fun reset() {
        _status.value = SyncStatus.Disabled
    }
}
