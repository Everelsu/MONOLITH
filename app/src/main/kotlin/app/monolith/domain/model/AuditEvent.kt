package app.monolith.domain.model

/**
 * Тип события журнала.
 *
 * Журнал питает экран статистики (частота использования записей) и делает
 * заметным то, что иначе прошло бы бесследно, — прежде всего [DURESS].
 */
enum class AuditEventType {
    VIEW,
    COPY,
    CREATE,
    UPDATE,
    DELETE,
    UNLOCK,
    UNLOCK_FAIL,

    /**
     * Вход по тревожному паролю.
     *
     * Тихая метка: в тревожном профиле она никак не проявляется, а в основном
     * на экране «Здоровье» появляется предупреждение с датой и временем.
     */
    DURESS,
    SYNC,

    /** Запись подставлена автозаполнением в чужое приложение или сайт. */
    AUTOFILL,
    ;

    companion object {
        fun fromName(value: String): AuditEventType =
            entries.firstOrNull { it.name == value } ?: VIEW
    }
}

data class AuditEvent(
    val id: Long,
    val vaultId: Long,
    val itemId: String?,
    val type: AuditEventType,
    val createdAt: Long,
)
