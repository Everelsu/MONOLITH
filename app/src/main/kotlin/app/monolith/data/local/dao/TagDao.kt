package app.monolith.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.monolith.data.local.entity.TagEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TagDao {

    @Query("SELECT * FROM tag WHERE vault_id = :vaultId ORDER BY name_lower ASC")
    fun observeAll(vaultId: Long): Flow<List<TagEntity>>

    @Query("SELECT * FROM tag WHERE vault_id = :vaultId ORDER BY name_lower ASC")
    suspend fun listAll(vaultId: Long): List<TagEntity>

    @Query("SELECT * FROM tag WHERE vault_id = :vaultId AND name_lower = :nameLower LIMIT 1")
    suspend fun findByName(vaultId: Long, nameLower: String): TagEntity?

    @Query("SELECT * FROM tag WHERE id = :id")
    suspend fun findById(id: String): TagEntity?

    @Upsert
    suspend fun upsert(tag: TagEntity)

    @Upsert
    suspend fun upsertAll(tags: List<TagEntity>)

    @Query("DELETE FROM tag WHERE id = :id")
    suspend fun delete(id: String)

    /** Теги, за которые не держится ни одна запись, — убираются после правки и удаления записей. */
    @Query(
        """
        DELETE FROM tag
        WHERE vault_id = :vaultId
          AND id NOT IN (SELECT DISTINCT tag_id FROM item_tag)
        """,
    )
    suspend fun deleteOrphans(vaultId: Long): Int
}
