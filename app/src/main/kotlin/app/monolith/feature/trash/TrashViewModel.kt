package app.monolith.feature.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.data.repository.ItemRepository
import app.monolith.domain.model.Item
import app.monolith.ui.UserMessages
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Корзина.
 *
 * Удаление мягкое: запись помечается `deleted_at` и физически вычищается
 * через 30 дней. Надгробие нужно и синхронизации — без него удалённая
 * на телефоне запись воскресла бы при обмене с другим устройством.
 */
@HiltViewModel
class TrashViewModel @Inject constructor(
    private val items: ItemRepository,
    private val messages: UserMessages,
) : ViewModel() {

    val trash: StateFlow<List<Item>?> = items.observeTrash()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _pendingPurge = MutableStateFlow<Item?>(null)
    val pendingPurge: StateFlow<Item?> = _pendingPurge.asStateFlow()

    init {
        // Просроченное вычищается при каждом заходе: отдельный планировщик
        // ради одной операции в месяц не нужен.
        viewModelScope.launch { runCatching { items.purgeExpiredTrash() } }
    }

    fun restore(item: Item) {
        viewModelScope.launch {
            items.restoreFromTrash(item.id)
            messages.show("Запись «${item.title}» восстановлена")
        }
    }

    fun askPurge(item: Item) {
        _pendingPurge.value = item
    }

    fun dismissPurge() {
        _pendingPurge.value = null
    }

    fun confirmPurge() {
        val target = _pendingPurge.value ?: return
        viewModelScope.launch {
            items.purge(target.id)
            _pendingPurge.value = null
            messages.show("Запись удалена навсегда")
        }
    }

    /** Сколько дней осталось до физической очистки. */
    fun daysLeft(item: Item): Int {
        val deletedAt = item.deletedAt ?: return RETENTION_DAYS
        val elapsed = (System.currentTimeMillis() - deletedAt) / Item.MILLIS_PER_DAY
        return (RETENTION_DAYS - elapsed).toInt().coerceAtLeast(0)
    }

    private companion object {
        const val RETENTION_DAYS = 30
    }
}
