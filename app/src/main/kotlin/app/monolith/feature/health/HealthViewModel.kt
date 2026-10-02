package app.monolith.feature.health

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.data.repository.ItemFilter
import app.monolith.data.repository.ItemRepository
import app.monolith.data.repository.StatsRepository
import app.monolith.domain.model.Item
import app.monolith.domain.model.VaultHealth
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HealthUiState(
    val health: VaultHealth = VaultHealth.EMPTY,
    /** Записи по id — чтобы показать в проблеме не число, а конкретные названия. */
    val items: Map<String, Item> = emptyMap(),
)

/**
 * Проверка паролей.
 *
 * Счёт пересчитывается на живых данных: после смены пароля он поднимается
 * сам, без ручного обновления.
 */
@HiltViewModel
class HealthViewModel @Inject constructor(
    private val stats: StatsRepository,
    items: ItemRepository,
) : ViewModel() {

    val state: StateFlow<HealthUiState> = combine(
        stats.observeHealth(),
        items.observeItems(ItemFilter()),
    ) { health, list ->
        HealthUiState(health = health, items = list.associateBy(Item::id))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), HealthUiState())

    fun acknowledgeDuress() {
        viewModelScope.launch { stats.acknowledgeDuress() }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
