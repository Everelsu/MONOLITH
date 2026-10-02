package app.monolith.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * История паролей записи. Связь один-ко-многим: `item → password_history`.
 *
 * Каскад здесь уместен: без записи её прежние пароли не нужны никому.
 */
@Entity(
    tableName = "password_history",
    foreignKeys = [
        ForeignKey(
            entity = ItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["item_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("item_id")],
)
data class PasswordHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    @ColumnInfo(name = "item_id")
    val itemId: String,

    val password: String,

    @ColumnInfo(name = "strength_score")
    val strengthScore: Int,

    @ColumnInfo(name = "changed_at")
    val changedAt: Long,

    /** MANUAL | GENERATED | SYNC_CONFLICT. */
    val reason: String,
)

/**
 * Журнал событий. Питает экран статистики и хранит отметку о тревожном входе.
 *
 * Внешний ключ на запись — `SET NULL`: удалённая запись не должна уносить
 * с собой историю действий, иначе счётчик «частота использования» врёт.
 */
@Entity(
    tableName = "audit_event",
    foreignKeys = [
        ForeignKey(
            entity = VaultProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["vault_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["item_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["vault_id", "type"]),
        Index("item_id"),
    ],
)
data class AuditEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    @ColumnInfo(name = "vault_id")
    val vaultId: Long,

    @ColumnInfo(name = "item_id")
    val itemId: String?,

    /** VIEW|COPY|CREATE|UPDATE|DELETE|UNLOCK|UNLOCK_FAIL|DURESS|SYNC. */
    val type: String,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

/** Состояние синхронизации профиля: курсор и момент последнего обмена. */
@Entity(
    tableName = "sync_state",
    foreignKeys = [
        ForeignKey(
            entity = VaultProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["vault_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SyncStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "vault_id")
    val vaultId: Long,

    /** Максимальный `updated_at`, который уже забран с сервера. */
    @ColumnInfo(name = "last_cursor")
    val lastCursor: String?,

    @ColumnInfo(name = "last_sync_at")
    val lastSyncAt: Long?,
)
