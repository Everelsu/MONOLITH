package app.monolith.feature.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.data.local.dao.ItemSort
import app.monolith.data.repository.ItemFilter
import app.monolith.data.repository.ItemRepository
import app.monolith.data.repository.ItemState
import app.monolith.data.repository.VaultRepository
import app.monolith.data.settings.SettingsStore
import app.monolith.data.sync.SyncEngine
import app.monolith.data.sync.SyncStatus
import app.monolith.domain.model.AuditEventType
import app.monolith.domain.model.Folder
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.UnfiledFolder
import app.monolith.ui.SecretCopier
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Записи одной папки: у каждой группы свой заголовок и счётчик. */
data class ItemGroup(val name: String, val items: List<Item>)

data class VaultUiState(
    val loading: Boolean = true,
    val groups: List<ItemGroup> = emptyList(),
    val shownCount: Int = 0,
    val filter: ItemFilter = ItemFilter(),
    val conflictedIds: Set<String> = emptySet(),
    val syncAvailable: Boolean = false,
    val syncStatus: SyncStatus = SyncStatus.Disabled,
    val accountEmail: String = "",
) {
    val isEmpty: Boolean get() = !loading && groups.isEmpty()

    /** Пустой список и пустой фильтр — разные состояния с разными подсказками. */
    val emptyBecauseOfFilter: Boolean get() = isEmpty && !filter.isEmpty
}

/**
 * Список записей.
 *
 * Поиск, фильтры и сортировка уходят в один SQL-запрос: их комбинация меняет
 * параметры запроса, а не фильтрует уже полученный список в памяти.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class VaultViewModel @Inject constructor(
    private val items: ItemRepository,
    private val settings: SettingsStore,
    private val sync: SyncEngine,
    private val copier: SecretCopier,
    vaults: VaultRepository,
) : ViewModel() {

    private val filter = MutableStateFlow(ItemFilter())
    private val loaded = MutableStateFlow(false)
    private val email = vaults.currentAccount()?.email.orEmpty()

    /**
     * Задержка в 200 мс стоит только на поиске: без неё каждая буква
     * запускала бы отдельный запрос. Фильтры применяются сразу.
     */
    private val itemsFlow = filter
        .debounce { if (it.query.isBlank()) 0L else SEARCH_DEBOUNCE_MILLIS }
        .distinctUntilChanged()
        .flatMapLatest(items::observeItems)
        .onEach { loaded.value = true }

    val state: StateFlow<VaultUiState> = combine(
        combine(itemsFlow, items.observeFolders(), ::Pair),
        items.observeConflictedIds(),
        sync.status,
        filter,
        loaded,
    ) { (list, folders), conflicts, syncStatus, currentFilter, isLoaded ->
        VaultUiState(
            loading = !isLoaded,
            groups = list.groupByFolder(folders),
            shownCount = list.size,
            filter = currentFilter,
            conflictedIds = conflicts,
            syncAvailable = sync.isAvailable,
            syncStatus = syncStatus,
            accountEmail = email,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), VaultUiState(accountEmail = email))

    init {
        viewModelScope.launch {
            // Порядок по умолчанию берётся из настроек при открытии. Дальше
            // выбор в меню — разовый, а не изменение настройки.
            val defaultSort = settings.settings.first().defaultSort
            filter.update { it.copy(sort = defaultSort) }
        }
    }

    fun onQueryChange(value: String) = filter.update { it.copy(query = value) }

    fun toggleType(type: ItemType) = filter.update { it.toggleType(type) }

    fun toggleState(state: ItemState) = filter.update { it.toggleState(state) }

    fun setSort(sort: ItemSort) = filter.update { it.copy(sort = sort) }

    fun resetFilters() = filter.update { ItemFilter(sort = it.sort) }

    fun copyPassword(item: Item) {
        val password = item.password ?: return
        viewModelScope.launch {
            copier.copy(password, item.type.secretLabel)
            items.record(AuditEventType.COPY, item.id)
        }
    }

    fun syncNow() {
        viewModelScope.launch { sync.syncNow() }
    }

    /**
     * Группировка по папкам. Избранное — отдельной группой сверху.
     *
     * Порядок внутри групп задан SQL-сортировкой и здесь не трогается.
     */
    private fun List<Item>.groupByFolder(folders: List<Folder>): List<ItemGroup> {
        if (isEmpty()) return emptyList()
        val names = folders.associate { it.id to it.name }
        val favorites = filter(Item::isFavorite)
        val byFolder = LinkedHashMap<String?, MutableList<Item>>()
        filterNot(Item::isFavorite).forEach { item -> byFolder.getOrPut(item.folderId) { mutableListOf() } += item }

        return buildList {
            if (favorites.isNotEmpty()) add(ItemGroup(FAVORITES, favorites))
            byFolder.entries
                .sortedWith(compareBy({ it.key == null }, { names[it.key].orEmpty().lowercase() }))
                .forEach { (folderId, list) ->
                    add(ItemGroup(folderId?.let(names::get) ?: UnfiledFolder.NAME, list))
                }
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MILLIS = 200L
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val FAVORITES = "Избранное"
    }
}
