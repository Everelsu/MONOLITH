package app.monolith.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Запись хранилища.
 *
 * Ключевое архитектурное решение: **локально поля лежат расшифрованными,
 * но сама база зашифрована SQLCipher**. Иначе поиск, фильтры и сортировка
 * перестали бы быть SQL-запросами — по зашифрованным полям `WHERE title LIKE ?`
 * не работает, и пришлось бы поднимать всю таблицу в память и расшифровывать
 * на каждую введённую букву.
 *
 * Компромисс задокументирован: ключ SQLCipher выводится из мастер-пароля,
 * нигде не хранится, база закрывается при блокировке. На сервер уходят
 * шифроблобы — там расшифрованного нет.
 *
 * Внешний ключ на папку — `SET NULL`, а не каскад: удалили папку, записи
 * уехали в «Без папки», а не исчезли.
 */
@Entity(
    tableName = "item",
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
            childColumns = ["folder_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["vault_id", "deleted_at"]),
        Index("folder_id"),
        Index("is_dirty"),
    ],
)
data class ItemEntity(
    @PrimaryKey
    val id: String,

    @ColumnInfo(name = "vault_id")
    val vaultId: Long,

    @ColumnInfo(name = "folder_id")
    val folderId: String?,

    /** LOGIN | CARD | NOTE | IDENTITY. */
    val type: String,

    val title: String,
    val username: String?,
    val password: String?,
    val url: String?,
    val note: String?,

    /** Base32-секрет для TOTP. */
    @ColumnInfo(name = "totp_secret")
    val totpSecret: String?,

    /** JSON-массив произвольных полей. */
    @ColumnInfo(name = "custom_fields")
    val customFields: String?,

    /**
     * Название, логин, сайт и заметка одной строкой в нижнем регистре.
     *
     * Нужно ради поиска по-русски. `LIKE` и `lower()` в SQLite приводят
     * регистр только для латиницы, поэтому «GITHUB» найдётся, а «Яндекс»
     * по запросу «яндекс» — нет. Регистр снимается в Kotlin, который знает
     * Unicode, и поиск остаётся обычным SQL-запросом.
     */
    @ColumnInfo(name = "search_blob", defaultValue = "")
    val searchBlob: String = "",

    /** Название в нижнем регистре — по нему идёт сортировка А→Я. */
    @ColumnInfo(name = "title_lower", defaultValue = "")
    val titleLower: String = "",

    @ColumnInfo(name = "strength_score", defaultValue = "0")
    val strengthScore: Int = 0,

    @ColumnInfo(name = "is_favorite", defaultValue = "0")
    val isFavorite: Boolean = false,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,

    /** Отдельно от [updatedAt] — «пароль не менялся 180 дней» считается по нему. */
    @ColumnInfo(name = "password_updated_at")
    val passwordUpdatedAt: Long,

    /** Мягкое удаление: запись в корзине, но физически на месте. */
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long?,

    @ColumnInfo(defaultValue = "0")
    val revision: Long = 0,

    /** Ждёт отправки на сервер. */
    @ColumnInfo(name = "is_dirty", defaultValue = "1")
    val isDirty: Boolean = true,
)
