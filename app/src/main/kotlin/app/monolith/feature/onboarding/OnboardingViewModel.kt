package app.monolith.feature.onboarding

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.core.crypto.VaultSession
import app.monolith.core.security.BiometricGate
import app.monolith.data.repository.AccountExistsException
import app.monolith.data.repository.VaultRepository
import app.monolith.domain.usecase.EvaluatePasswordStrength
import app.monolith.domain.usecase.PasswordStrength
import app.monolith.ui.SecretCopier
import app.monolith.ui.UserMessages
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Шаги регистрации. */
enum class OnboardingStep(val title: String) {
    EMAIL("Email"),
    PASSWORD("Пароль"),
    RECOVERY("Ключ"),
    BIOMETRICS("Вход"),
}

/** Одно требование к мастер-паролю и выполнено ли оно. */
data class PasswordRequirement(val text: String, val satisfied: Boolean)

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.EMAIL,
    val email: String = "",
    val password: String = "",
    val passwordRepeat: String = "",
    val strength: PasswordStrength? = null,
    val recoveryKey: String = "",
    val recoverySaved: Boolean = false,
    val biometricAvailable: Boolean = false,
    val creating: Boolean = false,
    val error: String? = null,
) {
    val requirements: List<PasswordRequirement>
        get() = listOf(
            PasswordRequirement("Не короче $MIN_LENGTH символов", password.length >= MIN_LENGTH),
            PasswordRequirement(
                "Заглавные и строчные буквы",
                password.any(Char::isUpperCase) && password.any(Char::isLowerCase),
            ),
            PasswordRequirement("Хотя бы одна цифра", password.any(Char::isDigit)),
            PasswordRequirement("Хотя бы один символ: ! ? # и т. п.", password.any { !it.isLetterOrDigit() }),
        )

    val emailValid: Boolean
        get() = EMAIL_PATTERN.matches(email.trim())

    val repeatMismatch: Boolean get() = passwordRepeat.isNotEmpty() && password != passwordRepeat

    /**
     * Слабый мастер-пароль не пропускается дальше.
     *
     * Это единственный пароль, который нельзя восстановить без ключа и который
     * защищает все остальные, — здесь строгость оправдана.
     */
    val passwordValid: Boolean
        get() = requirements.all(PasswordRequirement::satisfied) &&
            (strength?.score ?: 0) >= MIN_SCORE &&
            password == passwordRepeat

    /** После создания хранилища назад к паролю пути нет: аккаунт уже заведён. */
    val canGoBack: Boolean
        get() = step == OnboardingStep.PASSWORD && !creating

    companion object {
        const val MIN_LENGTH = 12
        const val MIN_SCORE = 60
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")
    }
}

/**
 * Регистрация нового аккаунта.
 *
 * Четыре шага, и третий — ключ восстановления. Пропустить его нельзя:
 * в zero-knowledge системе забытый мастер-пароль без ключа означает потерю
 * всех данных, и сервер здесь бессилен физически.
 */
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val vaults: VaultRepository,
    private val biometrics: BiometricGate,
    private val evaluateStrength: EvaluatePasswordStrength,
    private val session: VaultSession,
    private val copier: SecretCopier,
    private val messages: UserMessages,
) : ViewModel() {

    private val _state = MutableStateFlow(
        OnboardingUiState(biometricAvailable = biometrics.availability().isUsable),
    )
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    private val _finished = MutableStateFlow(false)
    val finished: StateFlow<Boolean> = _finished.asStateFlow()

    fun setEmail(value: String) = _state.update { it.copy(email = value, error = null) }

    fun setPassword(value: String) = _state.update {
        it.copy(password = value, strength = evaluateStrength(value, listOf(it.email)).takeIf { value.isNotEmpty() }, error = null)
    }

    fun setPasswordRepeat(value: String) = _state.update { it.copy(passwordRepeat = value, error = null) }

    fun toggleRecoverySaved() = _state.update { it.copy(recoverySaved = !it.recoverySaved) }

    fun copyRecoveryKey() {
        viewModelScope.launch { copier.copy(_state.value.recoveryKey, "Ключ восстановления") }
    }

    /** @return `false`, если назад с этого шага нельзя — тогда решает экран. */
    fun back(): Boolean {
        val current = _state.value
        if (!current.canGoBack) return false
        _state.update { it.copy(step = OnboardingStep.EMAIL, error = null) }
        return true
    }

    fun next() {
        val current = _state.value
        when (current.step) {
            OnboardingStep.EMAIL -> when {
                !current.emailValid -> _state.update { it.copy(error = "Похоже, в адресе ошибка") }
                vaults.isEmailTaken(current.email) -> _state.update {
                    it.copy(error = "Этот аккаунт уже есть на устройстве — войдите в него на экране входа")
                }
                else -> _state.update { it.copy(step = OnboardingStep.PASSWORD, error = null) }
            }

            OnboardingStep.PASSWORD -> createVault()

            OnboardingStep.RECOVERY -> {
                if (!current.recoverySaved) return
                if (current.biometricAvailable) {
                    _state.update { it.copy(step = OnboardingStep.BIOMETRICS, recoveryKey = "") }
                } else {
                    finish()
                }
            }

            OnboardingStep.BIOMETRICS -> finish()
        }
    }

    /**
     * Хранилище создаётся на переходе от пароля к ключу восстановления:
     * ключ должен быть настоящим, а не сгенерированным «на показ».
     */
    private fun createVault() {
        val current = _state.value
        if (!current.passwordValid) {
            _state.update {
                it.copy(error = if (it.password != it.passwordRepeat) "Пароли не совпадают" else "Пароль слишком слабый")
            }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(creating = true, error = null) }
            runCatching { vaults.register(current.email, current.password) }
                .onSuccess { result ->
                    _state.update {
                        it.copy(
                            creating = false,
                            recoveryKey = result.recoveryKey,
                            step = OnboardingStep.RECOVERY,
                            // Пароль из памяти экрана убирается сразу после использования.
                            password = "",
                            passwordRepeat = "",
                            strength = null,
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            creating = false,
                            error = if (error is AccountExistsException) {
                                "Этот аккаунт уже есть на устройстве — войдите в него на экране входа"
                            } else {
                                "Не удалось создать хранилище. Попробуйте ещё раз."
                            },
                        )
                    }
                }
        }
    }

    fun enableBiometrics(activity: FragmentActivity) {
        viewModelScope.launch {
            val keys = session.current ?: return@launch finish()
            val enabled = biometrics.enable(
                activity = activity,
                accountId = keys.accountId,
                vaultId = keys.vaultId,
                databaseKey = keys.localDbKey,
                userKey = keys.userKey,
            )
            if (enabled) messages.show("Вход по отпечатку включён")
            finish()
        }
    }

    fun finish() {
        _finished.value = true
    }
}
