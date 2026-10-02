package app.monolith.domain.model

/** Тег. Связь с записями — многие-ко-многим через таблицу `item_tag`. */
data class Tag(
    val id: String,
    val vaultId: Long,
    val name: String,
)
