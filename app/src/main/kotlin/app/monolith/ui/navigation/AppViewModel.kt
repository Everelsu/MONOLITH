package app.monolith.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.core.crypto.VaultSession
import app.monolith.data.repository.ItemRepository
import app.monolith.data.repository.StatsRepository
import app.monolith.data.repository.VaultRepository
import app.monolith.data.settings.SettingsStore
import app.monolith.domain.model.RiskLevel
import app.monolith.ui.UserMessages
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Состояние каркаса: открыто ли хранилище и есть ли что чинить.
 *
 * Экраны про это не знают — каркас сам уводит на блокировку, когда сессия
 * гаснет, и ставит точку на вкладке «Проверка», когда есть проблемы.
 */
@HiltViewModel
class AppViewModel @Inject constructor(
    session: VaultSession,
    stats: StatsRepository,
    items: ItemRepository,
    settings: SettingsStore,
    private val vaults: VaultRepository,
    val messages: UserMessages,
) : ViewModel() {

    val isUnlocked: StateFlow<Boolean> = session.keys
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, session.isUnlocked)

    val healthNeedsAttention: StateFlow<Boolean> = stats.observeHealth()
        .map { health -> health.issues.any { it.kind.level in URGENT } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        // После каждой разблокировки: если алгоритм оценки паролей обновился,
        // сохранённые оценки пересчитываются, иначе фильтр «Слабые» и экран
        // «Проверка» показывали бы старые числа.
        viewModelScope.launch {
            session.keys.filterNotNull().collect {
                runCatching { items.rescoreIfOutdated(settings) }
            }
        }
    }

    fun hasAccounts(): Boolean = vaults.hasAccounts()

    private companion object {
        val URGENT = setOf(RiskLevel.CRITICAL, RiskLevel.HIGH)
    }
}
