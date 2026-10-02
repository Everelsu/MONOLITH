package app.monolith.core.security

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.monolith.core.crypto.VaultSession
import app.monolith.data.repository.VaultRepository
import app.monolith.data.settings.AutoLockTimeout
import app.monolith.data.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Автоблокировка хранилища.
 *
 * Единственное, что реально защищает от кражи разблокированного телефона:
 * приложение само закрывает сессию, если им перестали пользоваться.
 * Отсчёт идёт с момента ухода в фон — держать таймер на переднем плане
 * значило бы блокировать хранилище посреди работы.
 *
 * При таймауте «Сразу» сессия закрывается в тот же момент, когда приложение
 * скрылось: это самый строгий режим, и он же самый неудобный — переключение
 * в браузер, чтобы вставить пароль, потребует нового входа.
 */
@Singleton
class AutoLockController @Inject constructor(
    private val session: VaultSession,
    private val vaults: VaultRepository,
    private val settings: SettingsStore,
) : DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob())
    private var pendingLock: Job? = null

    fun start() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    override fun onStop(owner: LifecycleOwner) {
        if (!session.isUnlocked) return
        pendingLock?.cancel()
        pendingLock = scope.launch {
            val timeout = settings.settings.first().autoLock
            if (timeout != AutoLockTimeout.IMMEDIATELY) {
                delay(timeout.millis)
            }
            vaults.lock()
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        // Вернулись вовремя — отложенная блокировка отменяется.
        pendingLock?.cancel()
        pendingLock = null
    }

    /** Немедленная блокировка — пункт «Заблокировать хранилище» в настройках. */
    fun lockNow() {
        pendingLock?.cancel()
        pendingLock = null
        vaults.lock()
    }

}
