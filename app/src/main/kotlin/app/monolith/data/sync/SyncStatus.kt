package app.monolith.data.sync

/**
 * Состояние синхронизации — строка в шапке списка.
 *
 * Пользователю важно
 * не «идёт ли обмен», а «мои изменения уже не только на этом телефоне».
 * Отсутствие сети — не ошибка и не блокировка: приложение offline-first,
 * очередь просто ждёт.
 */
sealed interface SyncStatus {

    /** Синхронизация выключена в настройках. */
    data object Disabled : SyncStatus

    /**
     * Профиль локальный и не синхронизируется в принципе.
     *
     * Так помечен тревожный профиль: уходи он на сервер, само его
     * существование вычислялось бы по трафику.
     */
    data object LocalOnly : SyncStatus

    /** Идёт обмен. */
    data object Syncing : SyncStatus

    /** Всё отправлено и получено. */
    data class Synced(val at: Long) : SyncStatus

    /** Сети нет; [pending] записей ждут отправки. */
    data class Offline(val pending: Int) : SyncStatus

    /** Есть записи с конфликтующими версиями — нужно внимание. */
    data class Conflict(val count: Int) : SyncStatus

    /** Обмен не удался: сервер ответил ошибкой или конфигурация неполна. */
    data class Failed(val reason: String) : SyncStatus

    /** Строка статуса — обычным языком, без служебных слов. */
    val label: String
        get() = when (this) {
            Disabled -> "Выключена"
            LocalOnly -> "Только на этом устройстве"
            Syncing -> "Синхронизация…"
            is Synced -> "Синхронизировано · ${relativeTime(at)}"
            is Offline -> "Нет сети · в очереди $pending"
            is Conflict -> "Конфликт версий · $count"
            is Failed -> "Не удалось синхронизировать"
        }

    val severity: Severity
        get() = when (this) {
            is Synced -> Severity.OK
            Syncing -> Severity.NEUTRAL
            is Offline -> Severity.WARNING
            is Conflict, is Failed -> Severity.ALERT
            Disabled, LocalOnly -> Severity.NEUTRAL
        }

    enum class Severity { OK, NEUTRAL, WARNING, ALERT }

    companion object {
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val DAY = 24 * HOUR

        fun relativeTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
            val delta = (now - timestamp).coerceAtLeast(0)
            return when {
                delta < MINUTE -> "только что"
                delta < HOUR -> "${delta / MINUTE} мин назад"
                delta < DAY -> "${delta / HOUR} ч назад"
                else -> "${delta / DAY} дн назад"
            }
        }
    }
}
