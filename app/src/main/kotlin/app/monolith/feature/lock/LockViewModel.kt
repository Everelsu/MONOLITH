package app.monolith.feature.lock

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.core.security.BiometricGate
import app.monolith.data.account.Account
import app.monolith.data.repository.RecoveryResult
import app.monolith.data.repository.UnlockResult
import app.monolith.data.repository.UnlockThrottle
import app.monolith.data.repository.VaultRepository
import app.monolith.ui.UserMessages
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Форма восстановления доступа по ключу. */
data class RecoveryForm(
    val recoveryKey: String = "",
    val password: String = "",
    val repeat: String = "",
    val error: String? = null,
    val working: Boolean = false,
) {
    val canSubmit: Boolean
        get() = recoveryKey.isNotBlank() &&
            password.length >= MIN_PASSWORD_LENGTH &&
            password == repeat &&
            !working

    companion object {
        const val MIN_PASSWORD_LENGTH = 12
    }
}

data class LockUiState(
    val accounts: List<Account> = emptyList(),
    val account: Account? = null,
    val password: String = "",
    val error: String? = null,
    val isUnlocking: Boolean = false,
    val biometricAvailable: Boolean = false,
    val attemptsLeft: Int = UnlockThrottle.SOFT_LIMIT,
    /** Неудач подряд. Пока их не было, счётчик попыток на экране не нужен. */
    val failures: Int = 0,
    val throttledSeconds: Int = 0,
    val accountPickerOpen: Boolean = false,
    val recovery: RecoveryForm? = null,
) {
    val canSubmit: Boolean
        get() = account != null && password.isNotEmpty() && !isUnlocking &&
            throttledSeconds == 0
}

/**
 * Экран блокировки.
 *
 * Показывает аккаунт, в который входили последним, и даёт переключиться
 * на другой. Про профили внутри аккаунта (второе дно) экран не знает
 * ничего — иначе оно теряло бы смысл ещё до ввода пароля.
 */
@HiltViewModel
class LockViewModel @Inject constructor(
    private val vaults: VaultRepository,
    private val biometrics: BiometricGate,
    private val throttle: UnlockThrottle,
    private val messages: UserMessages,
) : ViewModel() {

    private val _state = MutableStateFlow(LockUiState())
    val state: StateFlow<LockUiState> = _state.asStateFlow()

    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    init {
        refreshAccounts()
    }

    /** Список аккаунтов перечитывается при каждом показе экрана: могли добавить новый. */
    fun refreshAccounts() {
        val accounts = vaults.accounts()
        val selected = _state.value.account?.takeIf { it in accounts } ?: vaults.activeAccount()
        _state.update {
            it.copy(
                accounts = accounts,
                account = selected,
                attemptsLeft = throttle.attemptsLeft,
                failures = throttle.failures,
                throttledSeconds = remainingSeconds(),
                biometricAvailable = selected != null && canUseBiometrics(selected),
            )
        }
    }

    fun selectAccount(account: Account) {
        vaults.selectAccount(account.id)
        _state.update {
            it.copy(
                account = account,
                password = "",
                error = null,
                accountPickerOpen = false,
                biometricAvailable = canUseBiometrics(account),
            )
        }
    }

    fun setAccountPickerOpen(open: Boolean) = _state.update { it.copy(accountPickerOpen = open) }

    fun onPasswordChange(value: String) = _state.update { it.copy(password = value, error = null) }

    fun unlock() {
        val current = _state.value
        val account = current.account ?: return
        if (!current.canSubmit) return

        viewModelScope.launch {
            _state.update { it.copy(isUnlocking = true, error = null) }
            when (val result = vaults.unlock(account.id, current.password)) {
                is UnlockResult.Success -> {
                    _state.update { it.copy(isUnlocking = false, password = "") }
                    _unlocked.value = true
                }

                is UnlockResult.WrongPassword -> _state.update {
                    val seconds = remainingSeconds()
                    it.copy(
                        isUnlocking = false,
                        password = "",
                        attemptsLeft = result.attemptsLeft,
                        failures = throttle.failures,
                        throttledSeconds = seconds,
                        error = when {
                            seconds > 0 -> "Неверный пароль. Следующая попытка через ${formatPause(seconds)}."
                            else -> "Неверный пароль. До паузы осталось попыток: ${result.attemptsLeft}"
                        },
                    )
                }

                is UnlockResult.Throttled -> _state.update {
                    it.copy(
                        isUnlocking = false,
                        throttledSeconds = remainingSeconds(),
                        error = "Слишком много неудачных попыток подряд.",
                    )
                }

                UnlockResult.NoAccount -> {
                    _state.update { it.copy(isUnlocking = false) }
                    refreshAccounts()
                }
            }
        }
    }

    /** Тик отсчёта паузы после серии неудач. */
    fun tickThrottle() {
        val seconds = remainingSeconds()
        _state.update {
            it.copy(
                throttledSeconds = seconds,
                error = if (seconds == 0 && it.throttledSeconds > 0) null else it.error,
            )
        }
    }

    fun unlockWithBiometrics(activity: FragmentActivity) {
        val account = _state.value.account ?: return
        if (_state.value.isUnlocking) return
        viewModelScope.launch {
            _state.update { it.copy(isUnlocking = true, error = null) }
            val keys = biometrics.unlock(activity, account.id)
            if (keys == null) {
                // Отмена диалога — не ошибка: человек просто решил ввести пароль.
                _state.update {
                    it.copy(isUnlocking = false, biometricAvailable = canUseBiometrics(account))
                }
                return@launch
            }

            val opened = vaults.unlockWithKeys(account.id, keys.vaultId, keys.databaseKey, keys.userKey)
            // Сохранённые ключи больше не подходят — например, профиль, из которого
            // включали отпечаток, удалён. Такая биометрия не нужна: вход по паролю.
            if (!opened) biometrics.disable(account.id)
            _state.update {
                it.copy(
                    isUnlocking = false,
                    biometricAvailable = opened && it.biometricAvailable,
                    error = if (opened) null else "Вход по отпечатку больше не работает. Войдите по паролю.",
                )
            }
            if (opened) _unlocked.value = true
        }
    }

    // ── Восстановление по ключу ─────────────────────────────────────────────

    fun openRecovery() = _state.update { it.copy(recovery = RecoveryForm()) }

    fun closeRecovery() = _state.update { it.copy(recovery = null) }

    fun updateRecovery(transform: (RecoveryForm) -> RecoveryForm) = _state.update { state ->
        state.copy(recovery = state.recovery?.let(transform)?.copy(error = null))
    }

    fun submitRecovery() {
        val account = _state.value.account ?: return
        val form = _state.value.recovery ?: return
        if (!form.canSubmit) return

        viewModelScope.launch {
            _state.update { it.copy(recovery = form.copy(working = true)) }
            when (vaults.restoreWithRecoveryKey(account.id, form.recoveryKey, form.password)) {
                RecoveryResult.RESTORED -> {
                    messages.show("Доступ восстановлен. Новый мастер-пароль сохранён.")
                    _state.update { it.copy(recovery = null) }
                    _unlocked.value = true
                }

                RecoveryResult.RESTORED_EMPTY -> {
                    messages.show("Доступ восстановлен, но старые записи открыть нечем — хранилище создано заново.")
                    _state.update { it.copy(recovery = null) }
                    _unlocked.value = true
                }

                RecoveryResult.INVALID_KEY -> _state.update {
                    it.copy(recovery = form.copy(working = false, error = "Ключ не подходит к этому аккаунту"))
                }
            }
        }
    }

    private fun canUseBiometrics(account: Account): Boolean =
        biometrics.availability().isUsable && biometrics.isEnabled(account.id)

    private fun remainingSeconds(): Int {
        val until = throttle.blockedUntil() ?: return 0
        return ((until - System.currentTimeMillis() + 999) / 1000).toInt().coerceAtLeast(0)
    }
}

/** «30 с», «4:59» — сколько ждать до следующей попытки. */
internal fun formatPause(seconds: Int): String =
    if (seconds < 60) "$seconds с" else "%d:%02d".format(seconds / 60, seconds % 60)
