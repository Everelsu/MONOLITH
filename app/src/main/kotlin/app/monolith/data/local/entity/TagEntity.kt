package app.monolith.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tag",
    foreignKeys = [
        ForeignKey(
            entity = VaultProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["vault_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["vault_id", "name"], unique = true)],
)
data class TagEntity(
    @PrimaryKey
    val id: String,

    @ColumnInfo(name = "vault_id")
    val vaultId: Long,

    val name: String,

    /** Имя в нижнем регистре — по нему ищет SQL, см. `item.search_blob`. */
    @ColumnInfo(name = "name_lower", defaultValue = "")
    val nameLower: String = "",
)

/**
 * Связующая таблица «запись ↔ тег»: связь многие-ко-многим.
 *
 * Составной первичный ключ не даёт продублировать одну и ту же пару,
 * каскады с обеих сторон снимают связи вместе с записью или тегом.
 */
@Entity(
    tableName = "item_tag",
    primaryKeys = ["item_id", "tag_id"],
    foreignKeys = [
        ForeignKey(
            entity = ItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["item_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tag_id")],
)
data class ItemTagCrossRef(
    @ColumnInfo(name = "item_id")
    val itemId: String,

    @ColumnInfo(name = "tag_id")
    val tagId: String,
)
