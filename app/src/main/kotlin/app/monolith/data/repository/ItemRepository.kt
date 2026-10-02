package app.monolith.data.repository

import app.monolith.core.crypto.VaultSession
import app.monolith.data.local.DatabaseProvider
import app.monolith.data.local.entity.AuditEventEntity
import app.monolith.data.local.entity.PasswordHistoryEntity
import app.monolith.data.settings.SettingsStore
import app.monolith.domain.model.AuditEventType
import app.monolith.domain.model.Folder
import app.monolith.domain.model.FolderNode
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.PasswordChangeReason
import app.monolith.domain.model.PasswordHistoryEntry
import app.monolith.domain.model.Tag
import app.monolith.domain.usecase.CalculateVaultHealth
import app.monolith.domain.usecase.EvaluatePasswordStrength
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Записи хранилища.
 *
 * Все запросы фильтруются по `vaultId` из открытой сессии. Именно это, а не
 * условие в интерфейсе, разделяет основной и тревожный профили: экран
 * физически не может запросить чужие записи.
 */
@Singleton
class ItemRepository @Inject constructor(
    private val databases: DatabaseProvider,
    private val session: VaultSession,
    private val evaluateStrength: EvaluatePasswordStrength,
) {

    private val itemDao get() = databases.require().itemDao()
    private val tagDao get() = databases.require().tagDao()
    private val folderDao get() = databases.require().folderDao()
    private val historyDao get() = databases.require().passwordHistoryDao()
    private val auditDao get() = databases.require().auditDao()

    // ── Чтение ──────────────────────────────────────────────────────────────

    /**
     * Отфильтрованный список.
     *
     * Пересобирается на каждое изменение сессии: после блокировки поток
     * пустеет, и на экране не остаётся ничего из прошлой сессии.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeItems(filter: ItemFilter): Flow<List<Item>> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) return@flatMapLatest emptyFlow()
            itemDao.observeFiltered(
                vaultId = keys.vaultId,
                query = filter.query.trim().lowercase(),
                types = filter.types.map(ItemType::name),
                typeCount = filter.types.size,
                tagIds = filter.tagIds.toList(),
                tagCount = filter.tagIds.size,
                folderFilter = if (filter.folderSelection != null) 1 else 0,
                folderId = filter.folderSelection?.folderId,
                onlyWeak = filter.states.flag(ItemState.WEAK),
                onlyReused = filter.states.flag(ItemState.REUSED),
                onlyStale = filter.states.flag(ItemState.STALE),
                onlyFavorite = filter.states.flag(ItemState.FAVORITE),
                onlyTotp = filter.states.flag(ItemState.TOTP),
                staleBefore = staleBefore(),
                sort = filter.sort.name,
            ).map { rows -> rows.map { it.toDomain() } }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeItem(id: String): Flow<Item?> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) emptyFlow() else itemDao.observeById(id).map { it?.toDomain() }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeCount(): Flow<Int> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) emptyFlow() else itemDao.observeCount(keys.vaultId)
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observePendingCount(): Flow<Int> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) emptyFlow() else itemDao.observePendingCount(keys.vaultId)
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeTrash(): Flow<List<Item>> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) {
                emptyFlow()
            } else {
                itemDao.observeTrash(keys.vaultId).map { rows -> rows.map { it.toDomain() } }
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeTags(): Flow<List<Tag>> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) {
                emptyFlow()
            } else {
                tagDao.observeAll(keys.vaultId).map { rows -> rows.map { it.toDomain() } }
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeFolderTree(): Flow<List<FolderNode>> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) {
                emptyFlow()
            } else {
                folderDao.observeWithCounts(keys.vaultId).map { it.toTree() }
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeFolders(): Flow<List<Folder>> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) {
                emptyFlow()
            } else {
                folderDao.observeAll(keys.vaultId).map { rows -> rows.map { it.toDomain() } }
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeHistory(itemId: String): Flow<List<PasswordHistoryEntry>> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) {
                emptyFlow()
            } else {
                historyDao.observeForItem(itemId).map { rows -> rows.map { it.toDomain() } }
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeConflictedIds(): Flow<Set<String>> =
        session.keys.flatMapLatest { keys ->
            if (keys == null) {
                emptyFlow()
            } else {
                historyDao.observeConflictedItemIds(keys.vaultId).map(List<String>::toSet)
            }
        }

    suspend fun find(id: String): Item? = itemDao.findById(id)?.toDomain()

    suspend fun listAll(): List<Item> =
        itemDao.listAll(session.requireVaultId()).map { it.toDomain() }

    suspend fun reusedPasswords(): Set<String> =
        itemDao.listReusedPasswords(session.requireVaultId()).toSet()

    /** Сколько **других** записей используют этот пароль. */
    suspend fun countReuse(password: String, excludeId: String): Int {
        if (password.isEmpty()) return 0
        val vaultId = session.current?.vaultId ?: return 0
        return itemDao.countWithPassword(vaultId, password, excludeId)
    }

    // ── Запись ──────────────────────────────────────────────────────────────

    /**
     * Создаёт или обновляет запись.
     *
     * Оценка стойкости и `password_updated_at` считаются здесь, а не в
     * интерфейсе: экран может забыть, а вся аналитика на экране «Здоровье»
     * держится на этих двух полях.
     *
     * Прежний пароль уходит в историю. Молча затирать пароль в менеджере
     * паролей — самый быстрый способ потерять доступ к аккаунту.
     */
    suspend fun save(
        draft: Item,
        tagNames: List<String> = emptyList(),
        reason: PasswordChangeReason = PasswordChangeReason.MANUAL,
    ): String {
        val vaultId = session.requireVaultId()
        val now = System.currentTimeMillis()
        val existing = itemDao.findById(draft.id)?.item

        val passwordChanged = existing == null ||
            existing.password.orEmpty() != draft.password.orEmpty()

        if (existing != null && passwordChanged && !existing.password.isNullOrEmpty()) {
            historyDao.insert(
                PasswordHistoryEntity(
                    itemId = existing.id,
                    password = existing.password,
                    strengthScore = existing.strengthScore,
                    changedAt = now,
                    reason = reason.name,
                ),
            )
            historyDao.trim(existing.id, HISTORY_LIMIT)
        }

        val strength = evaluateStrength(draft.password.orEmpty(), draft.strengthContext)
        val entity = draft.copy(
            vaultId = vaultId,
            strengthScore = strength.score,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            passwordUpdatedAt = when {
                existing == null -> now
                passwordChanged -> now
                else -> existing.passwordUpdatedAt
            },
            revision = existing?.revision ?: 0,
            isDirty = true,
        ).toEntity()

        itemDao.upsert(entity)
        itemDao.replaceTags(entity.id, resolveTags(vaultId, tagNames))
        // Снятый со всех записей тег иначе навсегда оставался в списке тегов.
        tagDao.deleteOrphans(vaultId)
        record(if (existing == null) AuditEventType.CREATE else AuditEventType.UPDATE, entity.id)
        return entity.id
    }

    /**
     * Сохраняет запись, пришедшую с сервера.
     *
     * В отличие от [save] не трогает временные метки и не помечает запись
     * грязной: она уже совпадает с серверной, и отправлять её обратно
     * означало бы бесконечный обмен одним и тем же.
     */
    suspend fun saveFromSync(item: Item) {
        val strength = evaluateStrength(item.password.orEmpty(), item.strengthContext)
        itemDao.upsert(
            item.copy(
                vaultId = session.requireVaultId(),
                strengthScore = strength.score,
                isDirty = false,
            ).toEntity(),
        )
    }

    /**
     * Пересчитывает сохранённые оценки стойкости.
     *
     * Оценка хранится в базе ради фильтра «Слабые» и экрана «Проверка».
     * Когда меняется сам алгоритм, старые числа врут, поэтому после
     * разблокировки они пересчитываются — один раз на версию алгоритма.
     */
    suspend fun rescoreIfOutdated(settings: SettingsStore) {
        val keys = session.current ?: return
        val profile = "${keys.accountId}_${keys.vaultId}"
        if (settings.strengthVersion(profile) == EvaluatePasswordStrength.VERSION) return
        for (item in itemDao.listAll(keys.vaultId)) {
            // Разбор пароля — чистый CPU, главному потоку он ни к чему.
            val score = withContext(Dispatchers.Default) {
                evaluateStrength(item.password.orEmpty(), listOfNotNull(item.title, item.username, item.url)).score
            }
            if (score != item.strengthScore) itemDao.updateStrength(item.id, score)
        }
        settings.setStrengthVersion(profile, EvaluatePasswordStrength.VERSION)
    }

    /** Новая пустая запись — заготовка для редактора. */
    fun draft(type: ItemType = ItemType.LOGIN): Item {
        val now = System.currentTimeMillis()
        return Item(
            // UUID генерируется на клиенте: два устройства офлайн создают
            // записи одновременно, и автоинкремент дал бы им один и тот же id.
            id = UUID.randomUUID().toString(),
            vaultId = session.current?.vaultId ?: 0,
            folderId = null,
            type = type,
            title = "",
            username = null,
            password = null,
            url = null,
            note = null,
            totpSecret = null,
            customFields = emptyList(),
            strengthScore = 0,
            isFavorite = false,
            createdAt = now,
            updatedAt = now,
            passwordUpdatedAt = now,
            deletedAt = null,
            revision = 0,
            isDirty = true,
        )
    }

    suspend fun toggleFavorite(item: Item) {
        itemDao.upsert(
            item.copy(
                isFavorite = !item.isFavorite,
                updatedAt = System.currentTimeMillis(),
                isDirty = true,
            ).toEntity(),
        )
    }

    /** Мягкое удаление: запись уезжает в корзину и живёт там 30 дней. */
    suspend fun moveToTrash(id: String) {
        itemDao.moveToTrash(id, System.currentTimeMillis())
        record(AuditEventType.DELETE, id)
    }

    suspend fun restoreFromTrash(id: String) {
        itemDao.restoreFromTrash(id, System.currentTimeMillis())
    }

    /** Удаление навсегда. Обратного пути нет — интерфейс спрашивает дважды. */
    suspend fun purge(id: String) {
        itemDao.purge(id)
        session.current?.vaultId?.let { tagDao.deleteOrphans(it) }
    }

    /**
     * Вычищает корзину от записей старше 30 дней.
     *
     * До этого момента запись остаётся надгробием: без него удалённая
     * на телефоне запись воскресла бы при синхронизации с планшета.
     */
    suspend fun purgeExpiredTrash(): Int {
        val vaultId = session.current?.vaultId ?: return 0
        val threshold = System.currentTimeMillis() - TRASH_RETENTION_DAYS * Item.MILLIS_PER_DAY
        return itemDao.purgeExpired(vaultId, threshold)
    }

    /** Возвращает пароль из истории обратно в запись. */
    suspend fun restorePassword(itemId: String, entry: PasswordHistoryEntry) {
        val item = find(itemId) ?: return
        save(item.copy(password = entry.password), item.tags.map(Tag::name), PasswordChangeReason.RESTORED)
    }

    // ── Папки и теги ────────────────────────────────────────────────────────

    suspend fun createFolder(name: String, parentId: String? = null): String {
        val folder = Folder(
            id = UUID.randomUUID().toString(),
            vaultId = session.requireVaultId(),
            parentId = parentId,
            name = name.trim(),
            sortOrder = 0,
        )
        folderDao.upsert(folder.toEntity())
        return folder.id
    }

    suspend fun renameFolder(folder: Folder, name: String) {
        folderDao.upsert(folder.copy(name = name.trim()).toEntity())
    }

    /**
     * Удаляет папку.
     *
     * Записи не исчезают: внешний ключ объявлен `ON DELETE SET NULL`,
     * и они уезжают в «Без папки». Каскад оставлен там, где потеря дочерних
     * данных ожидаема, а пароль ценнее группировки.
     */
    suspend fun deleteFolder(id: String) {
        folderDao.delete(id)
    }

    /** Находит теги по именам, недостающие создаёт. */
    private suspend fun resolveTags(vaultId: Long, names: List<String>): List<String> =
        names.map(String::trim)
            .filter(String::isNotEmpty)
            .distinctBy(String::lowercase)
            .map { name ->
                val existing = tagDao.findByName(vaultId, name.lowercase())
                existing?.id ?: Tag(
                    id = UUID.randomUUID().toString(),
                    vaultId = vaultId,
                    name = name,
                ).also { tagDao.upsert(it.toEntity()) }.id
            }

    // ── Журнал ──────────────────────────────────────────────────────────────

    /** Просмотр и копирование — то, из чего складывается «частота использования». */
    suspend fun record(type: AuditEventType, itemId: String? = null) {
        val vaultId = session.current?.vaultId ?: return
        auditDao.insert(
            AuditEventEntity(
                vaultId = vaultId,
                itemId = itemId,
                type = type.name,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun Set<ItemState>.flag(state: ItemState): Int = if (contains(state)) 1 else 0

    private fun staleBefore(): Long =
        System.currentTimeMillis() - CalculateVaultHealth.STALE_DAYS * Item.MILLIS_PER_DAY

    private companion object {
        /** Сколько прежних паролей хранить на запись. */
        const val HISTORY_LIMIT = 20

        /** Сколько дней запись лежит в корзине до физической очистки. */
        const val TRASH_RETENTION_DAYS = 30L
    }
}
