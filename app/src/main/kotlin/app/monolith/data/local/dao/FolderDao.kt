package app.monolith.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.Update
import app.monolith.data.local.entity.FolderEntity
import kotlinx.coroutines.flow.Flow

/** Папка со счётчиком записей — для дерева на экране «Папки». */
data class FolderWithCount(
    val id: String,
    val vaultId: Long,
    val parentId: String?,
    val name: String,
    val sortOrder: Int,
    val itemCount: Int,
)

@Dao
interface FolderDao {

    @Query("SELECT * FROM folder WHERE vault_id = :vaultId ORDER BY sort_order ASC, name ASC")
    fun observeAll(vaultId: Long): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folder WHERE vault_id = :vaultId ORDER BY sort_order ASC, name ASC")
    suspend fun listAll(vaultId: Long): List<FolderEntity>

    /**
     * Папки со счётчиком записей.
     *
     * `LEFT JOIN` — чтобы пустые папки не пропали из дерева, а показали ноль.
     */
    @Query(
        """
        SELECT f.id           AS id,
               f.vault_id     AS vaultId,
               f.parent_id    AS parentId,
               f.name         AS name,
               f.sort_order   AS sortOrder,
               COUNT(i.id)    AS itemCount
        FROM folder f
        LEFT JOIN item i ON i.folder_id = f.id AND i.deleted_at IS NULL
        WHERE f.vault_id = :vaultId
        GROUP BY f.id
        ORDER BY f.sort_order ASC, f.name ASC
        """,
    )
    fun observeWithCounts(vaultId: Long): Flow<List<FolderWithCount>>

    @Query("SELECT * FROM folder WHERE id = :id")
    suspend fun findById(id: String): FolderEntity?

    @Upsert
    suspend fun upsert(folder: FolderEntity)

    @Upsert
    suspend fun upsertAll(folders: List<FolderEntity>)

    @Update
    suspend fun update(folder: FolderEntity)

    /**
     * Удаление папки.
     *
     * Записи не исчезают: внешний ключ объявлен как `ON DELETE SET NULL`,
     * и они уезжают в «Без папки». Дочерние папки, наоборот, удаляются
     * каскадом — вложенная папка без родителя смысла не имеет.
     */
    @Query("DELETE FROM folder WHERE id = :id")
    suspend fun delete(id: String)
}
