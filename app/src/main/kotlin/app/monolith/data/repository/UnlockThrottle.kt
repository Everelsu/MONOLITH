package app.monolith.data.repository

import app.monolith.data.account.AccountRegistry
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * Ограничитель попыток ввода мастер-пароля.
 *
 * Argon2id и сам делает перебор дорогим, но только офлайн — на украденном
 * файле базы. На живом устройстве перебор идёт через экран блокировки,
 * и там нужен счётчик с нарастающими паузами, как у экрана блокировки
 * самого телефона:
 *
 * * первые 4 ошибки — без пауз, опечатки бывают;
 * * 5-я — пауза 30 секунд, дальше 1, 5, 15 минут и по часу на каждую.
 *
 * Состояние хранится в реестре аккаунтов и переживает перезапуск. Раньше
 * оно жило в памяти, и после десятой ошибки приложение просило
 * «перезапустить» — перезапуск обнулял защиту целиком, то есть мешал
 * только хозяину. Следа на диске это не добавляет: реестр с солями
 * и verifier'ами лежит там в любом случае.
 */
@Singleton
class UnlockThrottle internal constructor(
    private val load: () -> State,
    private val save: (State) -> Unit,
) {

    @Inject
    constructor(registry: AccountRegistry) : this(
        load = { registry.throttleState().let { (failures, until) -> State(failures, until) } },
        save = { registry.saveThrottleState(it.failures, it.blockedUntil) },
    )

    data class State(val failures: Int = 0, val blockedUntil: Long = 0L)

    /** Источник времени. Тесты подменяют его, чтобы не ждать паузу вживую. */
    internal var now: () -> Long = System::currentTimeMillis

    private var state: State? = null

    private fun current(): State = state ?: load().also { state = it }

    /** Сколько неудач подряд уже было. */
    val failures: Int get() = current().failures

    /** Сколько ошибок осталось до первой паузы; после неё — ноль: пауза на каждую. */
    val attemptsLeft: Int get() = (SOFT_LIMIT - failures).coerceAtLeast(0)

    /**
     * Момент, до которого ввод заперт, или `null`, если он открыт.
     *
     * Остаток не больше положенной паузы: перевели часы назад — пауза
     * не растягивается на годы, перевели вперёд — не сокращается сверх неё.
     */
    fun blockedUntil(): Long? {
        val current = current()
        val time = now()
        if (current.blockedUntil <= time) return null
        return time + min(current.blockedUntil - time, pauseFor(current.failures))
    }

    /** Регистрирует неудачу и возвращает число попыток до паузы. */
    fun registerFailure(): Int {
        val failures = current().failures + 1
        val pause = pauseFor(failures)
        update(State(failures, if (pause > 0) now() + pause else 0L))
        return attemptsLeft
    }

    fun reset() {
        if (current() != State()) update(State())
    }

    private fun update(next: State) {
        state = next
        save(next)
    }

    companion object {
        const val SOFT_LIMIT = 5

        private val PAUSES = longArrayOf(30_000L, 60_000L, 5 * 60_000L, 15 * 60_000L, 60 * 60_000L)

        /** Пауза после [failures]-й неудачи подряд. */
        fun pauseFor(failures: Int): Long =
            if (failures < SOFT_LIMIT) 0L else PAUSES[min(failures - SOFT_LIMIT, PAUSES.lastIndex)]
    }
}
