package app.monolith.feature.item.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.data.repository.ItemRepository
import app.monolith.domain.model.AuditEventType
import app.monolith.domain.model.Item
import app.monolith.domain.model.PasswordHistoryEntry
import app.monolith.domain.usecase.EvaluatePasswordStrength
import app.monolith.domain.usecase.GenerateTotp
import app.monolith.domain.usecase.PasswordStrength
import app.monolith.domain.usecase.TotpCode
import app.monolith.ui.SecretCopier
import app.monolith.ui.UserMessages
import app.monolith.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ItemDetailUiState(
    val loading: Boolean = true,
    val item: Item? = null,
    val history: List<PasswordHistoryEntry> = emptyList(),
    val strength: PasswordStrength? = null,
    /** Сколько других записей используют тот же пароль. */
    val reuseCount: Int = 0,
    val totp: TotpCode? = null,
    val confirmDelete: Boolean = false,
) {
    /** Запись пропала — удалили в другом месте или пришло надгробие синхронизации. */
    val gone: Boolean get() = !loading && (item == null || item.isDeleted)
}

/**
 * Карточка записи.
 *
 * Пароль скрыт по умолчанию и показывается только по явному нажатию:
 * открытый пароль на экране — это плечо соседа в метро, а не удобство.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ItemDetailViewModel @Inject constructor(
    private val items: ItemRepository,
    private val copier: SecretCopier,
    private val messages: UserMessages,
    private val totpGenerator: GenerateTotp,
    private val evaluateStrength: EvaluatePasswordStrength,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val itemId: String = checkNotNull(savedStateHandle[Routes.ARG_ITEM_ID])

    private val confirmDelete = MutableStateFlow(false)

    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed.asStateFlow()

    private val item = items.observeItem(itemId)

    private val reuse: Flow<Int> = item
        .map { it?.password.orEmpty() }
        .distinctUntilChanged()
        .mapLatest { password -> items.countReuse(password, itemId) }

    /**
     * Код 2FA пересчитывается раз в секунду из уже загруженной записи.
     *
     * Раньше таймер каждую секунду читал запись из базы — и ронял приложение,
     * если в этот момент срабатывала автоблокировка и база закрывалась.
     */
    private val totp: Flow<TotpCode?> = combine(item.map { it?.totpSecret }.distinctUntilChanged(), ticker()) { secret, now ->
        secret?.takeIf(String::isNotBlank)?.let { runCatching { totpGenerator(it, now) }.getOrNull() }
    }

    val state: StateFlow<ItemDetailUiState> = combine(
        item,
        items.observeHistory(itemId),
        reuse,
        totp,
        confirmDelete,
    ) { current, history, reuseCount, code, confirming ->
        ItemDetailUiState(
            loading = false,
            item = current,
            history = history,
            strength = current?.takeIf { !it.password.isNullOrEmpty() }?.let { evaluateStrength(it.password.orEmpty(), it.strengthContext) },
            reuseCount = reuseCount,
            totp = code,
            confirmDelete = confirming,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ItemDetailUiState())

    init {
        viewModelScope.launch { runCatching { items.record(AuditEventType.VIEW, itemId) } }
    }

    fun copy(value: String, what: String) {
        viewModelScope.launch {
            copier.copy(value, what)
            runCatching { items.record(AuditEventType.COPY, itemId) }
        }
    }

    fun toggleFavorite() {
        val current = state.value.item ?: return
        viewModelScope.launch {
            items.toggleFavorite(current)
            messages.show(if (current.isFavorite) "Убрано из избранного" else "Добавлено в избранное")
        }
    }

    fun askDelete() {
        confirmDelete.value = true
    }

    fun dismissDelete() {
        confirmDelete.value = false
    }

    fun confirmDeletion() {
        viewModelScope.launch {
            items.moveToTrash(itemId)
            confirmDelete.value = false
            messages.show("Запись перемещена в корзину")
            _closed.value = true
        }
    }

    fun restorePassword(entry: PasswordHistoryEntry) {
        viewModelScope.launch {
            items.restorePassword(itemId, entry)
            messages.show("Пароль восстановлен из истории. Текущий сохранён в истории.")
        }
    }

    private fun ticker(): Flow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(TICK_MILLIS - System.currentTimeMillis() % TICK_MILLIS)
        }
    }

    private companion object {
        const val TICK_MILLIS = 1_000L
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
