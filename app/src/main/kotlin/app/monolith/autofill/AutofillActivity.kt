package app.monolith.autofill

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.monolith.core.crypto.VaultSession
import app.monolith.core.security.ClipboardGuard
import app.monolith.core.security.IncognitoKeyboard
import app.monolith.core.security.ScreenGuard
import app.monolith.data.repository.ItemRepository
import app.monolith.data.settings.SettingsStore
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.PasswordChangeReason
import app.monolith.domain.model.Tag
import app.monolith.domain.usecase.GenerateTotp
import app.monolith.feature.lock.LockScreen
import app.monolith.ui.components.ButtonVariant
import app.monolith.ui.components.EmptyState
import app.monolith.ui.components.FieldKind
import app.monolith.ui.components.ListRow
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoTextField
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.Monogram
import app.monolith.ui.components.SectionHeader
import app.monolith.ui.components.SwitchRow
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonolithTheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Окно автозаполнения: то, что открывается из чужого приложения.
 *
 * * хранилище заперто — сначала обычный экран входа (с отпечатком);
 * * одна подходящая запись — подставляется сразу, без списка;
 * * несколько или ни одной — список с поиском, подходящие сверху.
 *   Выбор для нового сайта или приложения запоминается в записи,
 *   и в следующий раз она предложится сама;
 * * у записи есть 2FA — код сразу копируется, вставить его следующим шагом;
 * * после входа в чужом приложении — предложение сохранить пароль:
 *   новой записью или обновлением существующей.
 *
 * Окно не попадает в «недавние» и защищено так же, как основное.
 */
@AndroidEntryPoint
class AutofillActivity : FragmentActivity() {

    @Inject lateinit var settings: SettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        ScreenGuard.protect(this, settings)

        val info = FillRequestInfo.from(intent.extras)
        val mode = intent.getStringExtra(EXTRA_MODE)
            ?.let { runCatching { AutofillResponses.Mode.valueOf(it) }.getOrNull() }
        if (info == null || mode == null) {
            cancel()
            return
        }

        setContent {
            MonolithTheme {
                IncognitoKeyboard {
                    AutofillRoot(
                        mode = mode,
                        info = info,
                        itemId = intent.getStringExtra(EXTRA_ITEM_ID),
                        onFill = ::finishWith,
                        onDone = ::finishDone,
                        onCancel = ::cancel,
                    )
                }
            }
        }
    }

    private fun finishWith(dataset: android.service.autofill.Dataset) {
        setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset))
        finish()
    }

    private fun finishDone(message: String?) {
        message?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun cancel() {
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    companion object {
        const val EXTRA_MODE = "autofill.mode"
        const val EXTRA_ITEM_ID = "autofill.item"
    }
}

/** Записи окна выбора: подходящие к форме и остальные, уже отфильтрованные поиском. */
data class PickerLists(val matches: List<Item>, val others: List<Item>)

@HiltViewModel
class AutofillViewModel @Inject constructor(
    private val items: ItemRepository,
    session: VaultSession,
    private val clipboard: ClipboardGuard,
    private val settings: SettingsStore,
    private val totp: GenerateTotp,
) : ViewModel() {

    val unlocked: StateFlow<Boolean> = session.keys
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, session.isUnlocked)

    private val logins = MutableStateFlow<List<Item>?>(null)
    val loaded: StateFlow<List<Item>?> = logins

    suspend fun load(): List<Item> =
        items.listAll().filter { it.type == ItemType.LOGIN }.also { logins.value = it }

    fun lists(all: List<Item>, target: FillTarget, query: String): PickerLists {
        val needle = query.trim().lowercase()
        val found = all.filter { item ->
            needle.isEmpty() || listOfNotNull(item.title, item.username, item.url).any { it.lowercase().contains(needle) }
        }
        val matches = CredentialMatcher.rank(found, target)
        return PickerLists(matches, found - matches.toSet())
    }

    suspend fun find(id: String): Item? = items.find(id)

    /** Привязывает запись к сайту или приложению, если она ещё не привязана. */
    suspend fun link(item: Item, target: FillTarget): Item {
        val linked = CredentialMatcher.withLink(item, target)
        if (linked != item) items.save(linked, linked.tags.map(Tag::name))
        return linked
    }

    /** Копирует код 2FA записи. `true` — было что копировать. */
    suspend fun copyTotp(item: Item): Boolean {
        val secret = item.totpSecret?.takeIf(String::isNotBlank) ?: return false
        val code = runCatching { totp(secret).code }.getOrNull() ?: return false
        clipboard.copySecret(code, settings.settings.first().clipboardAutoClear)
        return true
    }

    /** Сохраняет введённое: обновляет пароль в [existing] или создаёт новую запись. */
    suspend fun save(credentials: PendingCredentials, existing: Item?, title: String) {
        val base = existing?.copy(
            password = credentials.password,
            username = existing.username ?: credentials.username,
        ) ?: items.draft(ItemType.LOGIN).copy(
            title = title.trim().ifEmpty { credentials.target.displayName },
            username = credentials.username,
            password = credentials.password,
        )
        val linked = CredentialMatcher.withLink(base, credentials.target)
        items.save(linked, linked.tags.map(Tag::name), PasswordChangeReason.MANUAL)
    }
}

@Composable
private fun AutofillRoot(
    mode: AutofillResponses.Mode,
    info: FillRequestInfo,
    itemId: String?,
    onFill: (android.service.autofill.Dataset) -> Unit,
    onDone: (String?) -> Unit,
    onCancel: () -> Unit,
    viewModel: AutofillViewModel = hiltViewModel(),
) {
    val unlocked by viewModel.unlocked.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onCancel)

    if (!unlocked) {
        // Тот же экран входа, что в приложении: отпечаток, счётчик попыток,
        // восстановление. Добавлять аккаунт отсюда незачем.
        LockScreen(onUnlocked = {}, onAddAccount = onCancel)
        return
    }

    /** Подставляет запись; заодно копирует код 2FA, если он есть. */
    val fill: (Item) -> Unit = { item ->
        scope.launch {
            if (!AutofillResponses.canFill(info, item)) {
                Toast.makeText(context, "В записи нет логина и пароля для этой формы", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (viewModel.copyTotp(item)) {
                Toast.makeText(context, "Код 2FA скопирован — вставьте его следующим шагом", Toast.LENGTH_LONG).show()
            }
            onFill(AutofillResponses.dataset(context, info, item))
        }
    }

    when (mode) {
        AutofillResponses.Mode.TOTP -> LaunchedEffect(Unit) {
            val item = itemId?.let { viewModel.find(it) }
            if (item == null) onCancel() else fill(item)
        }

        AutofillResponses.Mode.SAVE -> SaveScreen(info.target, viewModel, onDone, onCancel)

        AutofillResponses.Mode.UNLOCK, AutofillResponses.Mode.PICK ->
            PickerScreen(info, autoFillSingle = mode == AutofillResponses.Mode.UNLOCK, viewModel, fill, onCancel)
    }
}

@Composable
private fun PickerScreen(
    info: FillRequestInfo,
    autoFillSingle: Boolean,
    viewModel: AutofillViewModel,
    fill: (Item) -> Unit,
    onCancel: () -> Unit,
) {
    val all by viewModel.loaded.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var rememberChoice by remember { mutableStateOf(true) }
    var showList by remember { mutableStateOf(!autoFillSingle) }
    val scope = rememberCoroutineScope()
    val target = info.target

    LaunchedEffect(Unit) {
        val logins = viewModel.load()
        val matches = CredentialMatcher.rank(logins, target).filter { AutofillResponses.canFill(info, it) }
        // Разблокировали ради одной подходящей записи — список не нужен.
        if (autoFillSingle && matches.size == 1) fill(matches.single()) else showList = true
    }

    val pick: (Item) -> Unit = { item ->
        scope.launch {
            val chosen = if (rememberChoice && !CredentialMatcher.matches(item, target)) viewModel.link(item, target) else item
            fill(chosen)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MonoColors.Background).navigationBarsPadding().imePadding()) {
        MonoTopBar(title = "Выбрать запись", overline = "Автозаполнение / ${target.displayName}", onBack = onCancel)
        val logins = all
        if (!showList || logins == null) return@Column

        val lists = viewModel.lists(logins, target, query)
        Column(modifier = Modifier.padding(horizontal = Dimens.Gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MonoTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Название, логин или сайт",
                kind = FieldKind.Search,
                imeAction = ImeAction.Search,
                leadingIcon = MonoIcons.Search,
            )
            if (lists.matches.isEmpty()) {
                MonoCard {
                    SwitchRow(
                        headline = "Запомнить для ${target.displayName}",
                        supporting = "В следующий раз запись предложится сама",
                        checked = rememberChoice,
                        onCheckedChange = { rememberChoice = it },
                    )
                }
            }
        }

        if (lists.matches.isEmpty() && lists.others.isEmpty()) {
            EmptyState(
                title = if (query.isBlank()) "Логинов пока нет" else "Ничего не найдено",
                subtitle = if (query.isBlank()) "Добавьте логин в MONOLITH — он появится здесь." else "По запросу «${query.trim()}» записей нет",
            )
            return@Column
        }

        LazyColumn(modifier = Modifier.padding(horizontal = Dimens.Gutter)) {
            if (lists.matches.isNotEmpty()) {
                item { SectionHeader(title = "Подходят", trailingText = lists.matches.size.toString()) }
                items(lists.matches, key = { "m-${it.id}" }) { item -> PickRow(item, onClick = { pick(item) }) }
            }
            if (lists.others.isNotEmpty()) {
                item { SectionHeader(title = "Все записи", trailingText = lists.others.size.toString()) }
                items(lists.others, key = { "o-${it.id}" }) { item -> PickRow(item, onClick = { pick(item) }) }
            }
        }
    }
}

@Composable
private fun PickRow(item: Item, onClick: () -> Unit) {
    ListRow(
        headline = item.title,
        supporting = item.username?.takeIf(String::isNotBlank) ?: item.url,
        leading = { Monogram(text = item.title) },
        onClick = onClick,
        showDivider = true,
    )
}

@Composable
private fun SaveScreen(
    target: FillTarget,
    viewModel: AutofillViewModel,
    onDone: (String?) -> Unit,
    onCancel: () -> Unit,
) {
    val credentials = remember { PendingSave.credentials.also { PendingSave.credentials = null } }
    val all by viewModel.loaded.collectAsStateWithLifecycle()
    var title by remember { mutableStateOf(target.displayName) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    if (credentials == null) {
        LaunchedEffect(Unit) { onCancel() }
        return
    }

    LaunchedEffect(Unit) {
        val logins = viewModel.load()
        // Ровно такой логин с таким паролем уже есть — спрашивать нечего.
        val same = CredentialMatcher.rank(logins, credentials.target).any {
            it.password == credentials.password && (credentials.username == null || it.username == credentials.username)
        }
        if (same) onDone(null)
    }

    val save: (Item?) -> Unit = { existing ->
        if (!saving) {
            saving = true
            scope.launch {
                runCatching { viewModel.save(credentials, existing, title) }
                    .onSuccess { onDone(if (existing == null) "Сохранено в MONOLITH" else "Пароль обновлён в «${existing.title}»") }
                    .onFailure {
                        saving = false
                        Toast.makeText(context, "Не получилось сохранить. Попробуйте ещё раз.", Toast.LENGTH_SHORT).show()
                    }
            }
        }
    }

    val matches = all?.let { CredentialMatcher.rank(it, credentials.target) }.orEmpty()
        // Запись с тем же логином — первая: скорее всего, пароль в ней и сменили.
        .sortedByDescending { it.username != null && it.username == credentials.username }

    Column(modifier = Modifier.fillMaxSize().background(MonoColors.Background).navigationBarsPadding().imePadding()) {
        MonoTopBar(title = "Сохранить вход", overline = "Автозаполнение / ${target.displayName}", onBack = onCancel)
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MonoCard {
                ListRow(headline = credentials.username ?: "Без логина", supporting = "Логин", showDivider = true)
                ListRow(headline = "•".repeat(minOf(credentials.password.length, 16)), supporting = "Пароль")
            }

            if (matches.isNotEmpty()) {
                SectionHeader(title = "Обновить пароль в записи")
                MonoCard {
                    matches.forEachIndexed { index, item ->
                        ListRow(
                            headline = item.title,
                            supporting = item.username,
                            leading = { Monogram(text = item.title) },
                            onClick = { save(item) },
                            enabled = !saving,
                            showChevron = true,
                            showDivider = index != matches.lastIndex,
                        )
                    }
                }
                SectionHeader(title = "Или новой записью")
            }

            MonoTextField(value = title, onValueChange = { title = it }, label = "Название", imeAction = ImeAction.Done)
            MonoButton(text = "Сохранить новую запись", onClick = { save(null) }, loading = saving)
            MonoButton(text = "Не сохранять", onClick = onCancel, variant = ButtonVariant.Ghost)
        }
    }
}
