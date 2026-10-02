package app.monolith.data.repository

import app.monolith.data.local.dao.FolderWithCount
import app.monolith.data.local.dao.ItemWithTags
import app.monolith.data.local.entity.AuditEventEntity
import app.monolith.data.local.entity.FolderEntity
import app.monolith.data.local.entity.ItemEntity
import app.monolith.data.local.entity.PasswordHistoryEntity
import app.monolith.data.local.entity.TagEntity
import app.monolith.domain.model.AuditEvent
import app.monolith.domain.model.AuditEventType
import app.monolith.domain.model.CustomField
import app.monolith.domain.model.Folder
import app.monolith.domain.model.FolderNode
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.PasswordChangeReason
import app.monolith.domain.model.PasswordHistoryEntry
import app.monolith.domain.model.Tag
import app.monolith.domain.model.VaultType
import kotlinx.serialization.json.Json

/**
 * Перевод между таблицами и моделями предметной области.
 *
 * Слой существует, чтобы экраны не знали ни про Room, ни про то, что тип
 * записи в базе лежит строкой: интерфейс работает с [ItemType], а не с `"LOGIN"`.
 */
internal val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun ItemWithTags.toDomain(): Item = item.toDomain(tags.map(TagEntity::toDomain))

fun ItemEntity.toDomain(tags: List<Tag> = emptyList()): Item = Item(
    id = id,
    vaultId = vaultId,
    folderId = folderId,
    type = ItemType.fromName(type),
    title = title,
    username = username,
    password = password,
    url = url,
    note = note,
    totpSecret = totpSecret,
    customFields = decodeCustomFields(customFields),
    strengthScore = strengthScore,
    isFavorite = isFavorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
    passwordUpdatedAt = passwordUpdatedAt,
    deletedAt = deletedAt,
    revision = revision,
    isDirty = isDirty,
    tags = tags,
)

fun Item.toEntity(): ItemEntity = ItemEntity(
    id = id,
    vaultId = vaultId,
    folderId = folderId,
    type = type.name,
    title = title,
    username = username,
    password = password,
    url = url,
    note = note,
    totpSecret = totpSecret,
    customFields = encodeCustomFields(customFields),
    searchBlob = buildSearchBlob(),
    titleLower = title.lowercase(),
    strengthScore = strengthScore,
    isFavorite = isFavorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
    passwordUpdatedAt = passwordUpdatedAt,
    deletedAt = deletedAt,
    revision = revision,
    isDirty = isDirty,
)

/**
 * Строка, по которой идёт поиск.
 *
 * Регистр снимается здесь, в Kotlin, а не в SQL: `lower()` и `LIKE` в SQLite
 * приводят регистр только для латиницы, поэтому «Яндекс» по запросу «яндекс»
 * иначе не нашёлся бы.
 */
private fun Item.buildSearchBlob(): String =
    listOfNotNull(title, username, url, note)
        .filter(String::isNotBlank)
        .joinToString(separator = " ")
        .lowercase()

fun TagEntity.toDomain(): Tag = Tag(id = id, vaultId = vaultId, name = name)

fun Tag.toEntity(): TagEntity =
    TagEntity(id = id, vaultId = vaultId, name = name, nameLower = name.lowercase())

fun FolderEntity.toDomain(): Folder = Folder(
    id = id,
    vaultId = vaultId,
    parentId = parentId,
    name = name,
    sortOrder = sortOrder,
)

fun Folder.toEntity(): FolderEntity = FolderEntity(
    id = id,
    vaultId = vaultId,
    parentId = parentId,
    name = name,
    sortOrder = sortOrder,
)

fun FolderWithCount.toFolder(): Folder = Folder(
    id = id,
    vaultId = vaultId,
    parentId = parentId,
    name = name,
    sortOrder = sortOrder,
)

/**
 * Раскладывает плоский список папок в дерево с уровнями вложенности.
 *
 * Обход в глубину: корневые по порядку сортировки, под каждой — её дети.
 * Так дерево на экране «Папки» рисуется одним `LazyColumn`, без вложенных
 * прокруток.
 */
fun List<FolderWithCount>.toTree(): List<FolderNode> {
    val byParent = groupBy(FolderWithCount::parentId)
    val result = mutableListOf<FolderNode>()

    fun walk(parentId: String?, depth: Int) {
        byParent[parentId].orEmpty()
            .sortedWith(compareBy(FolderWithCount::sortOrder, FolderWithCount::name))
            .forEach { folder ->
                result += FolderNode(folder.toFolder(), depth, folder.itemCount)
                walk(folder.id, depth + 1)
            }
    }

    walk(null, 0)
    return result
}

fun PasswordHistoryEntity.toDomain(): PasswordHistoryEntry = PasswordHistoryEntry(
    id = id,
    itemId = itemId,
    password = password,
    strengthScore = strengthScore,
    changedAt = changedAt,
    reason = PasswordChangeReason.fromName(reason),
)

fun AuditEventEntity.toDomain(): AuditEvent = AuditEvent(
    id = id,
    vaultId = vaultId,
    itemId = itemId,
    type = AuditEventType.fromName(type),
    createdAt = createdAt,
)

/**
 * Произвольные поля лежат в базе одной JSON-строкой.
 *
 * Отдельная таблица под них была бы честнее нормализацией, но их никогда
 * не ищут и не сортируют по ним — только показывают вместе с записью,
 * поэтому лишний JOIN на каждый просмотр не окупается.
 */
private fun decodeCustomFields(raw: String?): List<CustomField> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { json.decodeFromString<List<CustomField>>(raw) }
        .getOrDefault(emptyList())
}

private fun encodeCustomFields(fields: List<CustomField>): String? =
    if (fields.isEmpty()) null else json.encodeToString(fields)
