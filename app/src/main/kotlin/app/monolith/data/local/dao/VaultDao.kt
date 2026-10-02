package app.monolith.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.monolith.data.local.entity.VaultProfileEntity

/**
 * Профили внутри базы.
 *
 * Ключевой материал сюда не входит — он лежит в
 * [app.monolith.data.account.AccountRegistry], потому что нужен до расшифровки.
 * Здесь профиль существует как владелец записей: на него смотрят внешние
 * ключи `item`, `folder`, `tag`, `audit_event` и `sync_state`.
 */
@Dao
interface VaultDao {

    @Query("SELECT * FROM vault_profile ORDER BY id ASC")
    suspend fun listAll(): List<VaultProfileEntity>

    @Query("SELECT * FROM vault_profile WHERE id = :id")
    suspend fun findById(id: Long): VaultProfileEntity?

    @Query("SELECT COUNT(*) FROM vault_profile")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(profile: VaultProfileEntity)

    /**
     * Удаление профиля.
     *
     * Каскад уносит с собой всё, что за ним стоит: записи, папки, теги,
     * журнал, состояние синхронизации. Здесь потеря дочерних данных ровно
     * то, чего и ждут, — профиля больше нет.
     */
    @Query("DELETE FROM vault_profile WHERE id = :id")
    suspend fun delete(id: Long)
}
