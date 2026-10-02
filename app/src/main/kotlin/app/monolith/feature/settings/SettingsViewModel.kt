package app.monolith.feature.settings

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.core.crypto.VaultSession
import app.monolith.core.security.AutoLockController
import app.monolith.core.security.BiometricAvailability
import app.monolith.core.security.BiometricGate
import app.monolith.data.local.dao.ItemSort
import app.monolith.data.repository.StatsRepository
import app.monolith.data.repository.VaultRepository
import app.monolith.data.settings.AutoLockTimeout
import app.monolith.data.settings.Settings
import app.monolith.data.settings.SettingsStore
import app.monolith.data.sync.SyncEngine
import app.monolith.data.sync.SyncStatus
import app.monolith.domain.model.VaultType
import app.monolith.domain.usecase.EvaluatePasswordStrength
import app.monolith.ui.UserMessages
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Какой диалог открыт. */
sealed interface SettingsDialog {
    data object AutoLock : SettingsDialog
    data object DefaultSort : SettingsDialog
    data object ChangeMasterPassword : SettingsDialog
    data object SetupDecoy : SettingsDialog
    data object ConfirmRemoveDecoy : SettingsDialog
    data object DeleteAccount : SettingsDialog
}

data class SettingsUiState(
    val email: String = "",
    val vaultType: VaultType = VaultType.MAIN,
    val settings: Settings = Settings(),
    val biometricAvailability: BiometricAvailability = BiometricAvailability.UNAVAILABLE,
    val biometricEnabled: Boolean = false,
    val syncAvailable: Boolean = false,
    val syncStatus: SyncStatus = SyncStatus.Disabled,
    val trashCount: Int = 0,
    val hasDecoy: Boolean = false,
    val dialog: SettingsDialog? = null,
    val dialogError: String? = null,
    val working: Boolean = false,
) {
    /**
     * В тревожном профиле нет ни «второго дна», ни удаления аккаунта.
     *
     * Первое выдало бы существование основного профиля. Второе позволило бы
     * тому, кто заставил открыть приложение, стереть настоящие данные.
     */
    val isMainProfile: Boolean get() = vaultType == VaultType.MAIN

    val syncAllowed: Boolean get() = syncAvailable && isMainProfile
}

/** Настройки: безопасность, список, синхронизация, данные, аккаунт. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsStore: SettingsStore,
    private val vaults: VaultRepository,
    private val biometrics: BiometricGate,
    private val sync: SyncEngine,
    private val autoLock: AutoLockController,
    private val session: VaultSession,
    private val evaluateStrength: EvaluatePasswordStrength,
    private val messages: UserMessages,
    stats: StatsRepository,
) : ViewModel() {

    private val local = MutableStateFlow(LocalState())

    private val _accountRemoved = MutableStateFlow(false)
    val accountRemoved: StateFlow<Boolean> = _accountRemoved.asStateFlow()

    val state: StateFlow<SettingsUiState> = combine(
        settingsStore.settings,
        stats.observeTrashCount(),
        sync.status,
        local,
    ) { settings, trashCount, syncStatus, localState ->
        val accountId = session.current?.accountId
        SettingsUiState(
            email = vaults.currentAccount()?.email.orEmpty(),
            vaultType = session.current?.vaultType ?: VaultType.MAIN,
            settings = settings,
            biometricAvailability = biometrics.availability(),
            biometricEnabled = accountId != null && biometrics.isEnabled(accountId),
            syncAvailable = sync.isAvailable,
            syncStatus = syncStatus,
            trashCount = trashCount,
            hasDecoy = vaults.hasDecoy(),
            dialog = localState.dialog,
            dialogError = localState.dialogError,
            working = localState.working,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SettingsUiState())

    // ── Безопасность ────────────────────────────────────────────────────────

    /** Биометрия требует активности: системный диалог показывается поверх неё. */
    fun setBiometric(enabled: Boolean, activity: FragmentActivity?) {
        val keys = session.current ?: return
        viewModelScope.launch {
            if (!enabled) {
                biometrics.disable(keys.accountId)
                messages.show("Вход по отпечатку выключен")
            } else if (activity != null) {
                val ok = biometrics.enable(activity, keys.accountId, keys.vaultId, keys.localDbKey, keys.userKey)
                messages.show(if (ok) "Вход по отпечатку включён" else "Отпечаток не подтверждён — биометрия не включена")
            }
            refresh()
        }
    }

    fun setClipboardAutoClear(value: Boolean) {
        viewModelScope.launch { settingsStore.setClipboardAutoClear(value) }
    }

    fun setScreenshotBlocked(value: Boolean) {
        viewModelScope.launch { settingsStore.setScreenshotBlocked(value) }
    }

    fun setAutoLock(timeout: AutoLockTimeout) {
        viewModelScope.launch {
            settingsStore.setAutoLock(timeout)
            dismissDialog()
        }
    }

    fun setDefaultSort(sort: ItemSort) {
        viewModelScope.launch {
            settingsStore.setDefaultSort(sort)
            dismissDialog()
        }
    }

    // ── Синхронизация ───────────────────────────────────────────────────────

    fun setSyncEnabled(value: Boolean) {
        viewModelScope.launch {
            settingsStore.setSyncEnabled(value)
            if (value) sync.syncNow() else sync.reset()
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            val result = sync.syncNow()
            messages.show(result.label)
        }
    }

    // ── Пароли ──────────────────────────────────────────────────────────────

    fun changeMasterPassword(current: String, next: String) = runDialogAction {
        val problem = weakPasswordProblem(next)
        when {
            problem != null -> fail(problem)
            !vaults.changeMasterPassword(current, next) -> fail("Текущий пароль не подошёл")
            else -> {
                dismissDialog()
                messages.show("Мастер-пароль изменён")
            }
        }
    }

    fun createDecoy(password: String) = runDialogAction {
        val problem = weakPasswordProblem(password)
        when {
            problem != null -> fail(problem)
            !vaults.createDecoy(password) -> fail("Тревожный пароль должен отличаться от основного")
            else -> {
                dismissDialog()
                messages.show("Второе дно настроено")
            }
        }
    }

    fun removeDecoy() = runDialogAction {
        vaults.removeDecoy()
        dismissDialog()
        messages.show("Тревожный профиль и его записи удалены")
    }

    /** Удаление аккаунта с устройства — только после проверки мастер-пароля. */
    fun deleteAccount(password: String) = runDialogAction {
        if (!vaults.verifyMasterPassword(password)) {
            fail("Пароль не подошёл")
            return@runDialogAction
        }
        val email = vaults.currentAccount()?.email.orEmpty()
        vaults.deleteCurrentAccount()
        messages.show("Аккаунт $email удалён с устройства")
        _accountRemoved.value = true
    }

    // ── Прочее ──────────────────────────────────────────────────────────────

    /** Блокировка: каркас сам вернёт на экран входа, там же можно сменить аккаунт. */
    fun lockNow() = autoLock.lockNow()

    fun openDialog(target: SettingsDialog) = local.update { it.copy(dialog = target, dialogError = null) }

    fun dismissDialog() = local.update { LocalState(tick = it.tick + 1) }

    fun clearDialogError() = local.update { it.copy(dialogError = null) }

    private fun weakPasswordProblem(password: String): String? = when {
        password.length < MIN_PASSWORD_LENGTH -> "Пароль короче $MIN_PASSWORD_LENGTH символов"
        evaluateStrength(password, listOf(vaults.currentAccount()?.email.orEmpty())).score < MIN_SCORE -> "Пароль слишком предсказуем — добавьте длины или слов"
        else -> null
    }

    private fun fail(message: String) = local.update { it.copy(dialogError = message, working = false) }

    private fun runDialogAction(block: suspend () -> Unit) {
        if (local.value.working) return
        viewModelScope.launch {
            local.update { it.copy(working = true, dialogError = null) }
            runCatching { block() }.onFailure { fail("Не получилось. Попробуйте ещё раз.") }
            local.update { it.copy(working = false) }
        }
    }

    private fun refresh() = local.update { it.copy(tick = it.tick + 1) }

    private data class LocalState(
        val dialog: SettingsDialog? = null,
        val dialogError: String? = null,
        val working: Boolean = false,
        /** Перечитать то, что не приходит потоком: биометрию, наличие второго дна. */
        val tick: Int = 0,
    )

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val MIN_PASSWORD_LENGTH = 12
        const val MIN_SCORE = 60
    }
}
