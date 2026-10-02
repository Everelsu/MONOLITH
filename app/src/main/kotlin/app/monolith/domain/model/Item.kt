package app.monolith.domain.model

import kotlinx.serialization.Serializable

/** Произвольное поле записи — то, что не укладывается в фиксированный набор. */
@Serializable
data class CustomField(
    val label: String,
    val value: String,
    /** Прятать ли значение за точками, как пароль. */
    val secret: Boolean = false,
)

/**
 * Запись хранилища — главная сущность приложения.
 *
 * Идентификатор — UUID, а не автоинкремент. Это обязательное условие
 * синхронизации: два устройства офлайн создают записи одновременно,
 * и автоинкремент выдал бы им одинаковые id, а значит коллизию при слиянии.
 * UUID генерируется на клиенте и глобально уникален.
 */
data class Item(
    val id: String,
    val vaultId: Long,
    val folderId: String?,
    val type: ItemType,
    val title: String,
    val username: String?,
    val password: String?,
    val url: String?,
    val note: String?,
    /** Base32-секрет для генерации кодов 2FA. */
    val totpSecret: String?,
    val customFields: List<CustomField>,
    val strengthScore: Int,
    val isFavorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    /** Отдельно от [updatedAt]: «не менялся 180 дней» — про пароль, не про заметку. */
    val passwordUpdatedAt: Long,
    /** Мягкое удаление: запись уезжает в корзину, но остаётся. */
    val deletedAt: Long?,
    val revision: Long,
    /** Ждёт отправки на сервер. */
    val isDirty: Boolean,
    val tags: List<Tag> = emptyList(),
) {
    val isDeleted: Boolean get() = deletedAt != null
    val hasTotp: Boolean get() = !totpSecret.isNullOrBlank()

    /** Дней с последней смены пароля. */
    fun passwordAgeDays(now: Long = System.currentTimeMillis()): Int =
        ((now - passwordUpdatedAt) / MILLIS_PER_DAY).toInt().coerceAtLeast(0)

    /**
     * Подпись под названием в списке.
     *
     * Только логин или тип записи — пароль в списке не показывается никогда.
     * Раньше это решала настройка, и при выключенной пароли всех записей
     * лежали на экране открытым текстом.
     */
    val subtitle: String
        get() = username?.takeIf(String::isNotBlank) ?: url?.takeIf(String::isNotBlank) ?: type.label

    /** Что атакующий знает о записи и попробует в пароле первым. */
    val strengthContext: List<String> get() = listOfNotNull(title, username, url)

    companion object {
        const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000
    }
}
