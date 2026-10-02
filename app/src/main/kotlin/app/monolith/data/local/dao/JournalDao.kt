package app.monolith.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import app.monolith.data.local.entity.AuditEventEntity
import app.monolith.data.local.entity.PasswordHistoryEntity
import app.monolith.data.local.entity.SyncStateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PasswordHistoryDao {

    @Query("SELECT * FROM password_history WHERE item_id = :itemId ORDER BY changed_at DESC")
    fun observeForItem(itemId: String): Flow<List<PasswordHistoryEntity>>

    /** Есть ли у записи непросмотренная конфликтующая версия — для бейджа в списке. */
    @Query(
        """
        SELECT item_id FROM password_history
        WHERE reason = 'SYNC_CONFLICT'
          AND item_id IN (SELECT id FROM item WHERE vault_id = :vaultId AND deleted_at IS NULL)
        GROUP BY item_id
        """,
    )
    fun observeConflictedItemIds(vaultId: Long): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: PasswordHistoryEntity)

    /** История не должна расти бесконечно: держим последние [keep] записей. */
    @Query(
        """
        DELETE FROM password_history
        WHERE item_id = :itemId
          AND id NOT IN (
            SELECT id FROM password_history
            WHERE item_id = :itemId
            ORDER BY changed_at DESC
            LIMIT :keep
          )
        """,
    )
    suspend fun trim(itemId: String, keep: Int)
}

@Dao
interface AuditDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: AuditEventEntity)

    /**
     * Момент последнего входа по тревожному паролю.
     *
     * Тихая метка второго дна: в тревожном профиле она никак не видна,
     * а в основном превращается в предупреждение на экране «Здоровье».
     */
    @Query(
        "SELECT created_at FROM audit_event WHERE type = 'DURESS' " +
            "ORDER BY created_at DESC LIMIT 1",
    )
    fun observeLastDuressAt(): Flow<Long?>

    @Query(
        "SELECT COUNT(*) FROM audit_event WHERE vault_id = :vaultId AND type = :type " +
            "AND created_at > :since",
    )
    suspend fun countSince(vaultId: Long, type: String, since: Long): Int

    /** Пользователь увидел предупреждение о тревожном входе и закрыл его. */
    @Query("DELETE FROM audit_event WHERE type = 'DURESS'")
    suspend fun clearDuress()

}

@Dao
interface SyncStateDao {

    @Query("SELECT * FROM sync_state WHERE vault_id = :vaultId")
    fun observe(vaultId: Long): Flow<SyncStateEntity?>

    @Query("SELECT * FROM sync_state WHERE vault_id = :vaultId")
    suspend fun find(vaultId: Long): SyncStateEntity?

    @Upsert
    suspend fun upsert(state: SyncStateEntity)
}
