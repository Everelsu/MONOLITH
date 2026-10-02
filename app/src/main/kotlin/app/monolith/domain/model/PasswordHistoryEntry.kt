package app.monolith.domain.model

/** Причина, по которой пароль попал в историю. */
enum class PasswordChangeReason(val label: String) {
    /** Пользователь изменил пароль руками. */
    MANUAL("Вручную"),

    /** Пароль пришёл из генератора. */
    GENERATED("Генератор"),

    /** Пароль вернули из истории. */
    RESTORED("Из истории"),

    /**
     * Версия проиграла при слиянии.
     *
     * Молча затирать чужой пароль в менеджере паролей — самый быстрый способ
     * потерять доступ к аккаунту. Проигравшая версия всегда сохраняется здесь,
     * и в интерфейсе появляется бейдж «есть конфликтующая версия».
     */
    SYNC_CONFLICT("Конфликт"),
    ;

    companion object {
        fun fromName(value: String): PasswordChangeReason =
            entries.firstOrNull { it.name == value } ?: MANUAL
    }
}

/** Прежний пароль записи. Связь один-ко-многим: `item → password_history`. */
data class PasswordHistoryEntry(
    val id: Long,
    val itemId: String,
    val password: String,
    val strengthScore: Int,
    val changedAt: Long,
    val reason: PasswordChangeReason,
)
