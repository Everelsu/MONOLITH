package app.monolith.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Папка. Вложенность — рекурсивной ссылкой [parentId] на эту же таблицу.
 *
 * Идентификатор — UUID, сгенерированный на клиенте: папки тоже уезжают
 * в синхронизацию, и автоинкремент дал бы коллизии между устройствами.
 */
@Entity(
    tableName = "folder",
    foreignKeys = [
        ForeignKey(
            entity = VaultProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["vault_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["parent_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("vault_id"),
        Index("parent_id"),
    ],
)
data class FolderEntity(
    @PrimaryKey
    val id: String,

    @ColumnInfo(name = "vault_id")
    val vaultId: Long,

    @ColumnInfo(name = "parent_id")
    val parentId: String?,

    val name: String,

    @ColumnInfo(name = "icon_key", defaultValue = "folder")
    val iconKey: String = "folder",

    @ColumnInfo(name = "sort_order", defaultValue = "0")
    val sortOrder: Int = 0,
)
