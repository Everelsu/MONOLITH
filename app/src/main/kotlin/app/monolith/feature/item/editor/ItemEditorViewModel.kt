package app.monolith.feature.item.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.data.repository.ItemRepository
import app.monolith.domain.model.CustomField
import app.monolith.domain.model.Folder
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.PasswordChangeReason
import app.monolith.domain.model.Tag
import app.monolith.domain.usecase.CharsetOptions
import app.monolith.domain.usecase.EvaluatePasswordStrength
import app.monolith.domain.usecase.GeneratePassword
import app.monolith.domain.usecase.GenerateTotp
import app.monolith.domain.usecase.GeneratorMode
import app.monolith.domain.usecase.OtpAuthUri
import app.monolith.domain.usecase.PasswordStrength
import app.monolith.ui.UserMessages
import app.monolith.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Черновик записи. Живёт в памяти до нажатия «Сохранить». */
data class EditorDraft(
    val id: String = "",
    val type: ItemType = ItemType.LOGIN,
    val title: String = "",
    val username: String = "",
    val password: String = "",
    val url: String = "",
    val note: String = "",
    val totpSecret: String = "",
    val folderId: String? = null,
    val tagNames: List<String> = emptyList(),
    val customFields: List<CustomField> = emptyList(),
    val isFavorite: Boolean = false,
)

data class EditorUiState(
    val loaded: Boolean = false,
    val isNew: Boolean = true,
    val draft: EditorDraft = EditorDraft(),
    val folders: List<Folder> = emptyList(),
    val availableTags: List<Tag> = emptyList(),
    val strength: PasswordStrength? = null,
    /** Сколько других записей используют введённый пароль. */
    val reuseCount: Int = 0,
    val titleError: Boolean = false,
    val generatorLength: Int = EditorDefaults.GENERATOR_LENGTH,
    val generatorSymbols: Boolean = true,
    /** Пароль только что подставлен генератором — подсказать сменить его и на сайте. */
    val generatedNotice: Boolean = false,
    val dirty: Boolean = false,
    val saving: Boolean = false,
) {
    val totpError: Boolean
        get() = draft.totpSecret.isNotBlank() && !GenerateTotp.isValidSecret(draft.totpSecret)

    val canSave: Boolean get() = loaded && draft.title.isNotBlank() && !totpError && !saving
}

object EditorDefaults {
    const val GENERATOR_LENGTH = 20
}

/**
 * Редактор записи.
 *
 * Черновик живёт в памяти: пока пользователь правит поля, ни база, ни
 * очередь синхронизации не трогаются. Выйти с несохранёнными изменениями
 * без вопроса нельзя.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class ItemEditorViewModel @Inject constructor(
    private val items: ItemRepository,
    private val generator: GeneratePassword,
    private val evaluateStrength: EvaluatePasswordStrength,
    private val messages: UserMessages,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val itemId: String? = savedStateHandle.get<String>(Routes.ARG_ITEM_ID)?.takeIf { it != Routes.NEW_ITEM }
    private val fixMode: Boolean = savedStateHandle.get<Boolean>(Routes.ARG_FIX) ?: false

    private val draft = MutableStateFlow(EditorDraft())
    private var original = EditorDraft()
    private var lastGenerated: String? = null

    private val ui = MutableStateFlow(EditorUiState(isNew = itemId == null))

    private val reuse = draft
        .map { it.password }
        .distinctUntilChanged()
        .debounce(REUSE_DEBOUNCE_MILLIS)
        .mapLatest { password -> items.countReuse(password, draft.value.id) }
        .onStart { emit(0) }

    val state: StateFlow<EditorUiState> = combine(
        ui,
        draft,
        items.observeFolders(),
        items.observeTags(),
        reuse,
    ) { base, currentDraft, folders, tags, reuseCount ->
        base.copy(
            draft = currentDraft,
            folders = folders,
            availableTags = tags,
            strength = currentDraft.password.takeIf(String::isNotEmpty)
                ?.let { evaluateStrength(it, listOf(currentDraft.title, currentDraft.username, currentDraft.url)) },
            reuseCount = reuseCount,
            dirty = currentDraft != original,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ui.value)

    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed.asStateFlow()

    init {
        viewModelScope.launch {
            val existing = itemId?.let { items.find(it) }
            original = existing?.toDraft() ?: EditorDraft(id = items.draft().id)
            draft.value = original
            ui.update { it.copy(loaded = true) }
            // «Исправить» на экране проверки: новый пароль подставляется сразу.
            if (fixMode) generate()
        }
    }

    fun setType(type: ItemType) = draft.update { it.copy(type = type) }

    fun setTitle(value: String) {
        draft.update { it.copy(title = value) }
        if (value.isNotBlank()) ui.update { it.copy(titleError = false) }
    }

    fun setUsername(value: String) = draft.update { it.copy(username = value) }

    fun setPassword(value: String) {
        draft.update { it.copy(password = value) }
        if (value != lastGenerated) ui.update { it.copy(generatedNotice = false) }
    }

    fun setUrl(value: String) = draft.update { it.copy(url = value) }

    fun setNote(value: String) = draft.update { it.copy(note = value) }

    fun setTotpSecret(value: String) {
        // Вставили целую ссылку otpauth:// — разбираем её, а не храним как секрет.
        if (value.trim().startsWith("otpauth://", ignoreCase = true) && applyScannedOtpAuth(value)) return
        draft.update { it.copy(totpSecret = value.trim().replace(" ", "")) }
    }

    /**
     * Разбирает `otpauth://`-ссылку из QR-кода.
     *
     * Переписывать base32-секрет руками — верный способ получить опечатку,
     * которая обнаружится только тем, что коды не подходят.
     */
    fun applyScannedOtpAuth(raw: String): Boolean {
        val parsed = OtpAuthUri.parse(raw)
        if (parsed == null) {
            messages.show("Это не QR-код двухфакторной защиты")
            return false
        }
        draft.update { current ->
            current.copy(
                // Нестандартные цифры, период или алгоритм живут только в
                // ссылке: от одного секрета коды получились бы неверными.
                totpSecret = if (parsed.isDefault) parsed.secret else raw.trim(),
                title = current.title.ifBlank { parsed.issuer.orEmpty() },
                username = current.username.ifBlank { parsed.account.orEmpty() },
            )
        }
        messages.show("Код 2FA добавлен")
        return true
    }

    fun selectFolder(folderId: String?) = draft.update {
        it.copy(folderId = if (it.folderId == folderId) null else folderId)
    }

    fun toggleTag(name: String) = draft.update { current ->
        current.copy(tagNames = if (name in current.tagNames) current.tagNames - name else current.tagNames + name)
    }

    /** Новый тег создаётся при сохранении записи, здесь он только в черновике. */
    fun addTag(raw: String) {
        val name = raw.trim().removePrefix("#").trim()
        if (name.isEmpty()) return
        draft.update { current ->
            if (current.tagNames.any { it.equals(name, ignoreCase = true) }) current
            else current.copy(tagNames = current.tagNames + name)
        }
    }

    fun addCustomField() = draft.update {
        it.copy(customFields = it.customFields + CustomField(label = "", value = "", secret = false))
    }

    fun updateCustomField(index: Int, field: CustomField) = draft.update {
        it.copy(customFields = it.customFields.mapIndexed { i, old -> if (i == index) field else old })
    }

    fun removeCustomField(index: Int) = draft.update {
        it.copy(customFields = it.customFields.filterIndexed { i, _ -> i != index })
    }

    fun toggleFavorite() = draft.update { it.copy(isFavorite = !it.isFavorite) }

    fun setGeneratorLength(length: Int) {
        ui.update { it.copy(generatorLength = length) }
        if (draft.value.password == lastGenerated) generate()
    }

    fun setGeneratorSymbols(enabled: Boolean) {
        ui.update { it.copy(generatorSymbols = enabled) }
        if (draft.value.password == lastGenerated) generate()
    }

    /** Генерирует пароль и подставляет его прямо в поле. */
    fun generate() {
        val generated = generator(
            mode = GeneratorMode.PASSWORD,
            length = ui.value.generatorLength,
            options = CharsetOptions(symbols = ui.value.generatorSymbols),
        ).value
        lastGenerated = generated
        draft.update { it.copy(password = generated) }
        ui.update { it.copy(generatedNotice = !it.isNew) }
    }

    fun save() {
        val current = draft.value
        if (current.title.isBlank()) {
            ui.update { it.copy(titleError = true) }
            return
        }
        if (!state.value.canSave) return

        viewModelScope.launch {
            ui.update { it.copy(saving = true) }
            val base = itemId?.let { items.find(it) } ?: items.draft(current.type)
            items.save(
                draft = base.copy(
                    id = current.id.ifEmpty { base.id },
                    type = current.type,
                    title = current.title.trim(),
                    username = current.username.trim().takeIf(String::isNotEmpty),
                    password = current.password.takeIf(String::isNotEmpty),
                    url = current.url.trim().takeIf(String::isNotEmpty),
                    note = current.note.trim().takeIf(String::isNotEmpty),
                    totpSecret = current.totpSecret.takeIf(String::isNotEmpty),
                    folderId = current.folderId,
                    customFields = current.customFields.filter { it.label.isNotBlank() || it.value.isNotBlank() },
                    isFavorite = current.isFavorite,
                ),
                tagNames = current.tagNames,
                reason = if (current.password == lastGenerated) {
                    PasswordChangeReason.GENERATED
                } else {
                    PasswordChangeReason.MANUAL
                },
            )
            original = current
            ui.update { it.copy(saving = false) }
            messages.show(if (itemId == null) "Запись создана" else "Изменения сохранены")
            _closed.value = true
        }
    }

    private fun Item.toDraft() = EditorDraft(
        id = id,
        type = type,
        title = title,
        username = username.orEmpty(),
        password = password.orEmpty(),
        url = url.orEmpty(),
        note = note.orEmpty(),
        totpSecret = totpSecret.orEmpty(),
        folderId = folderId,
        tagNames = tags.map(Tag::name),
        customFields = customFields,
        isFavorite = isFavorite,
    )

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val REUSE_DEBOUNCE_MILLIS = 300L
    }
}
