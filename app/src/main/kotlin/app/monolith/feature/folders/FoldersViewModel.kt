package app.monolith.feature.folders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.data.repository.ItemRepository
import app.monolith.domain.model.Folder
import app.monolith.domain.model.FolderNode
import app.monolith.ui.UserMessages
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Какой диалог открыт на экране папок. */
sealed interface FolderDialog {
    data class Create(val parent: Folder?) : FolderDialog
    data class Rename(val folder: Folder) : FolderDialog
    data class Delete(val folder: Folder) : FolderDialog
}

/**
 * Папки.
 *
 * Дерево строится обходом в глубину по `parent_id` и рисуется одним списком
 * с отступами: вложенные прокрутки на телефоне неудобны.
 */
@HiltViewModel
class FoldersViewModel @Inject constructor(
    private val items: ItemRepository,
    private val messages: UserMessages,
) : ViewModel() {

    val tree: StateFlow<List<FolderNode>?> = items.observeFolderTree()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _dialog = MutableStateFlow<FolderDialog?>(null)
    val dialog: StateFlow<FolderDialog?> = _dialog.asStateFlow()

    fun open(dialog: FolderDialog) {
        _dialog.value = dialog
    }

    fun dismiss() {
        _dialog.value = null
    }

    fun create(name: String, parent: Folder?) {
        if (name.isBlank()) return
        viewModelScope.launch {
            items.createFolder(name, parent?.id)
            _dialog.value = null
            messages.show("Папка «${name.trim()}» создана")
        }
    }

    fun rename(folder: Folder, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            items.renameFolder(folder, name)
            _dialog.value = null
        }
    }

    fun delete(folder: Folder) {
        viewModelScope.launch {
            items.deleteFolder(folder.id)
            _dialog.value = null
            messages.show("Папка удалена, записи перенесены в «Без папки»")
        }
    }
}
