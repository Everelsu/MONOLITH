package app.monolith.domain.model

/**
 * Тип записи.
 *
 * Все типы живут в одной таблице `item` и различаются этим полем плюс набором
 * отображаемых полей. Так хранилище выглядит как настоящий менеджер паролей,
 * а не «список логинов», и даёт материал для статистики.
 */
enum class ItemType(
    /** Подпись в интерфейсе. */
    val label: String,
    /**
     * Подпись во множественном числе — для чипов фильтра.
     *
     * Отдельным полем, а не приписыванием окончания: «Карта» + «ы» даёт
     * «Картаы», и так же ломаются «Заметка» и «Личность».
     */
    val pluralLabel: String,
    /** Глиф в списке — вместо иконок, в духе монохромной сетки. */
    val glyph: String,
) {
    LOGIN("Логин", "Логины", "•"),
    CARD("Карта", "Карты", "#"),
    NOTE("Заметка", "Заметки", "□"),
    IDENTITY("Личность", "Личности", "@"),
    ;

    /** Подпись главного секретного поля — она разная у разных типов. */
    val secretLabel: String
        get() = when (this) {
            LOGIN -> "Пароль"
            CARD -> "PIN"
            NOTE -> "Текст"
            IDENTITY -> "Номер"
        }

    /** Подпись поля логина. */
    val principalLabel: String
        get() = when (this) {
            LOGIN -> "Логин"
            CARD -> "Номер"
            NOTE -> "Подпись"
            IDENTITY -> "ФИО"
        }

    companion object {
        fun fromName(value: String): ItemType =
            entries.firstOrNull { it.name == value } ?: LOGIN
    }
}
