package app.monolith.data.repository

import app.monolith.data.local.dao.ItemSort
import app.monolith.domain.model.ItemType

/** Фильтр по состоянию записи. Чипы в шапке списка. */
enum class ItemState(val label: String) {
    WEAK("Слабые"),
    REUSED("Повторы"),
    STALE("Старые"),
    FAVORITE("Избранные"),
    TOTP("С 2FA"),
}

/**
 * Условия отбора записей.
 *
 * Фильтры складываются по «И»: выбранные «Логины» + «Слабые» дают слабые
 * логины, а не объединение того и другого. Так чипы ведут себя предсказуемо —
 * каждый следующий сужает выборку.
 */
data class ItemFilter(
    val query: String = "",
    val types: Set<ItemType> = emptySet(),
    val states: Set<ItemState> = emptySet(),
    val tagIds: Set<String> = emptySet(),
    /** `null` — по всем папкам; иначе конкретная папка (или «Без папки»). */
    val folderSelection: FolderSelection? = null,
    val sort: ItemSort = ItemSort.TITLE_ASC,
) {
    val isEmpty: Boolean
        get() = query.isBlank() &&
            types.isEmpty() &&
            states.isEmpty() &&
            tagIds.isEmpty() &&
            folderSelection == null

    fun toggleType(type: ItemType): ItemFilter =
        copy(types = types.toggle(type))

    fun toggleState(state: ItemState): ItemFilter =
        copy(states = states.toggle(state))

    fun toggleTag(tagId: String): ItemFilter =
        copy(tagIds = tagIds.toggle(tagId))

    private fun <T> Set<T>.toggle(value: T): Set<T> =
        if (contains(value)) this - value else this + value
}

/** Какая папка выбрана. «Без папки» — это `folderId == null`, а не отсутствие фильтра. */
data class FolderSelection(val folderId: String?)
