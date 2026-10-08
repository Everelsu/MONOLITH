package app.monolith.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Junction
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import app.monolith.data.local.entity.ItemEntity
import app.monolith.data.local.entity.ItemTagCrossRef
import app.monolith.data.local.entity.TagEntity
import kotlinx.coroutines.flow.Flow

/** Запись вместе с тегами — связь многие-ко-многим, собранная Room. */
data class ItemWithTags(
    @Embedded val item: ItemEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = ItemTagCrossRef::class,
            parentColumn = "item_id",
            entityColumn = "tag_id",
        ),
    )
    val tags: List<TagEntity>,
)

/** Порядок сортировки списка. Значение уходит в SQL как строка. */
enum class ItemSort {
    TITLE_ASC,
    TITLE_DESC,
    CREATED_DESC,
    PASSWORD_AGE,
    STRENGTH_ASC,
    USAGE_DESC,
}

@Dao
interface ItemDao {

    /**
     * Список записей с поиском, фильтрами и сортировкой — одним SQL-запросом.
     *
     * Всё считается в базе, а не в памяти: при вводе каждой буквы поднимать
     * тысячу записей и фильтровать их в Kotlin было бы и медленнее,
     * и бессмысленно — SQLite для этого и нужен.
     *
     * Соглашения по параметрам:
     * * пустая строка в [query] — фильтр выключен;
     * * пустой список в [types] / [tagIds] — фильтр выключен
     *   (в SQLite `IN ()` не пишется, поэтому размер списка передаётся
     *   отдельным параметром);
     * * флаги состояний независимы и складываются по «И».
     *
     * @param staleBefore момент, раньше которого пароль считается устаревшим.
     */
    @Transaction
    @Query(
        """
        SELECT * FROM item
        WHERE vault_id = :vaultId
          AND deleted_at IS NULL
          AND (
            :query = ''
            OR search_blob LIKE '%' || :query || '%'
            OR EXISTS (
              SELECT 1 FROM item_tag it
              JOIN tag t ON t.id = it.tag_id
              WHERE it.item_id = item.id AND t.name_lower LIKE '%' || :query || '%'
            )
          )
          AND (:typeCount = 0 OR type IN (:types))
          AND (:tagCount = 0 OR EXISTS (
            SELECT 1 FROM item_tag it
            WHERE it.item_id = item.id AND it.tag_id IN (:tagIds)
          ))
          AND (:folderFilter = 0 OR folder_id IS :folderId)
          AND (:onlyWeak = 0 OR strength_score < 40)
          AND (:onlyFavorite = 0 OR is_favorite = 1)
          AND (:onlyTotp = 0 OR (totp_secret IS NOT NULL AND totp_secret != ''))
          AND (:onlyStale = 0 OR password_updated_at < :staleBefore)
          AND (:onlyReused = 0 OR password IN (
            SELECT password FROM item
            WHERE vault_id = :vaultId AND deleted_at IS NULL
              AND password IS NOT NULL AND password != ''
            GROUP BY password HAVING COUNT(*) > 1
          ))
        ORDER BY
          CASE WHEN :sort = 'TITLE_ASC'     THEN title_lower END ASC,
          CASE WHEN :sort = 'TITLE_DESC'    THEN title_lower END DESC,
          CASE WHEN :sort = 'CREATED_DESC'  THEN created_at END DESC,
          CASE WHEN :sort = 'PASSWORD_AGE'  THEN password_updated_at END ASC,
          CASE WHEN :sort = 'STRENGTH_ASC'  THEN strength_score END ASC,
          CASE WHEN :sort = 'USAGE_DESC'    THEN (
            SELECT COUNT(*) FROM audit_event a
            WHERE a.item_id = item.id AND a.type IN ('VIEW', 'COPY', 'AUTOFILL')
          ) END DESC,
          title_lower ASC
        """,
    )
    fun observeFiltered(
        vaultId: Long,
        query: String,
        types: List<String>,
        typeCount: Int,
        tagIds: List<String>,
        tagCount: Int,
        folderFilter: Int,
        folderId: String?,
        onlyWeak: Int,
        onlyReused: Int,
        onlyStale: Int,
        onlyFavorite: Int,
        onlyTotp: Int,
        staleBefore: Long,
        sort: String,
    ): Flow<List<ItemWithTags>>

    @Transaction
    @Query("SELECT * FROM item WHERE id = :id")
    fun observeById(id: String): Flow<ItemWithTags?>

    @Transaction
    @Query("SELECT * FROM item WHERE id = :id")
    suspend fun findById(id: String): ItemWithTags?

    @Transaction
    @Query(
        "SELECT * FROM item WHERE vault_id = :vaultId AND deleted_at IS NULL " +
            "ORDER BY title_lower ASC",
    )
    fun observeAll(vaultId: Long): Flow<List<ItemWithTags>>

    @Query(
        "SELECT * FROM item WHERE vault_id = :vaultId AND deleted_at IS NULL " +
            "ORDER BY title_lower ASC",
    )
    suspend fun listAll(vaultId: Long): List<ItemEntity>

    /** Корзина: удалённое, свежее сверху. */
    @Transaction
    @Query(
        "SELECT * FROM item WHERE vault_id = :vaultId AND deleted_at IS NOT NULL " +
            "ORDER BY deleted_at DESC",
    )
    fun observeTrash(vaultId: Long): Flow<List<ItemWithTags>>

    @Query("SELECT COUNT(*) FROM item WHERE vault_id = :vaultId AND deleted_at IS NULL")
    fun observeCount(vaultId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM item WHERE vault_id = :vaultId AND is_dirty = 1")
    fun observePendingCount(vaultId: Long): Flow<Int>

    /** Очередь на отправку. */
    @Query("SELECT * FROM item WHERE vault_id = :vaultId AND is_dirty = 1")
    suspend fun listDirty(vaultId: Long): List<ItemEntity>

    /**
     * Пароли, встречающиеся больше одного раза.
     *
     * Группировка делается в SQL: поднимать все записи, чтобы посчитать
     * повторы в Kotlin, незачем.
     */
    @Query(
        """
        SELECT password FROM item
        WHERE vault_id = :vaultId AND deleted_at IS NULL
          AND password IS NOT NULL AND password != ''
        GROUP BY password HAVING COUNT(*) > 1
        """,
    )
    suspend fun listReusedPasswords(vaultId: Long): List<String>

    /** Сколько других записей профиля используют тот же пароль — подсказка в редакторе. */
    @Query(
        "SELECT COUNT(*) FROM item WHERE vault_id = :vaultId AND deleted_at IS NULL " +
            "AND password = :password AND id != :excludeId",
    )
    suspend fun countWithPassword(vaultId: Long, password: String, excludeId: String): Int

    /**
     * Вставка или обновление **без удаления строки**.
     *
     * `INSERT OR REPLACE` в SQLite при конфликте сначала удаляет строку, а это
     * запускает каскады: у записи пропадали история паролей и связи с тегами,
     * а у папки — все её записи. `@Upsert` обновляет строку на месте.
     */
    @Upsert
    suspend fun upsert(item: ItemEntity)

    @Upsert
    suspend fun upsertAll(items: List<ItemEntity>)

    @Update
    suspend fun update(item: ItemEntity)

    @Delete
    suspend fun delete(item: ItemEntity)

    /** Мягкое удаление: запись уезжает в корзину. */
    @Query(
        "UPDATE item SET deleted_at = :deletedAt, updated_at = :deletedAt, is_dirty = 1 " +
            "WHERE id = :id",
    )
    suspend fun moveToTrash(id: String, deletedAt: Long)

    @Query(
        "UPDATE item SET deleted_at = NULL, updated_at = :now, is_dirty = 1 WHERE id = :id",
    )
    suspend fun restoreFromTrash(id: String, now: Long)

    @Query("DELETE FROM item WHERE id = :id")
    suspend fun purge(id: String)

    /**
     * Физическая очистка корзины.
     *
     * Пока запись не вычищена, она остаётся надгробием: без этого удалённая
     * на телефоне запись воскресла бы при синхронизации с другого устройства.
     */
    @Query("DELETE FROM item WHERE vault_id = :vaultId AND deleted_at < :before")
    suspend fun purgeExpired(vaultId: Long, before: Long): Int

    @Query("UPDATE item SET is_dirty = 0, revision = :revision WHERE id = :id")
    suspend fun markSynced(id: String, revision: Long)

    /** Оценка стойкости — локальное поле: на сервер не уходит, грязной запись не делает. */
    @Query("UPDATE item SET strength_score = :score WHERE id = :id")
    suspend fun updateStrength(id: String, score: Int)

    // ── Связи с тегами ──────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun linkTags(links: List<ItemTagCrossRef>)

    @Query("DELETE FROM item_tag WHERE item_id = :itemId")
    suspend fun unlinkAllTags(itemId: String)

    @Transaction
    suspend fun replaceTags(itemId: String, tagIds: List<String>) {
        unlinkAllTags(itemId)
        if (tagIds.isNotEmpty()) {
            linkTags(tagIds.map { ItemTagCrossRef(itemId = itemId, tagId = it) })
        }
    }
}
