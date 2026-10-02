package app.monolith.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Строка таблицы `items` на сервере.
 *
 * Главный тезис проекта виден именно здесь: сервер хранит `payload` и
 * `wrapped_key`, и ни одно из этих полей он расшифровать не может. Ни типа
 * записи, ни названия, ни папки, ни тегов — вся структура внутри шифроблоба.
 *
 * Что сервер всё-таки видит, и это стоит проговаривать честно: сколько у вас
 * записей, когда каждая менялась и примерный её размер. Размер закрыт
 * паддингом до 256 байт, остальное — неизбежная плата за синхронизацию.
 */
@Serializable
data class RemoteItem(
    val id: String,
    @SerialName("user_id") val userId: String,
    /** `item` | `folder` | `tag` | `link` — вид объекта, но не его содержимое. */
    val type: String,
    /** `v1.<nonce>.<ciphertext>`. */
    val payload: String,
    /** Item Key, завёрнутый User Key. */
    @SerialName("wrapped_key") val wrappedKey: String,
    val revision: Long,
    @SerialName("updated_at") val updatedAt: String,
    /** Надгробие: физически строка не удаляется. */
    @SerialName("deleted_at") val deletedAt: String? = null,
)

/**
 * Расшифрованное содержимое записи.
 *
 * Ровно это и лежит внутри `payload`. Поля повторяют локальную таблицу,
 * но на сервер уезжают одной зашифрованной строкой.
 */
@Serializable
data class ItemPayload(
    val type: String,
    val title: String,
    val username: String? = null,
    val password: String? = null,
    val url: String? = null,
    val note: String? = null,
    @SerialName("totp_secret") val totpSecret: String? = null,
    @SerialName("custom_fields") val customFields: String? = null,
    @SerialName("folder_name") val folderName: String? = null,
    val tags: List<String> = emptyList(),
    @SerialName("is_favorite") val isFavorite: Boolean = false,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("password_updated_at") val passwordUpdatedAt: Long,
)
