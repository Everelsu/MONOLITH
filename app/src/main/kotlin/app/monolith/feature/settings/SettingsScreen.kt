package app.monolith.feature.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.BuildConfig
import app.monolith.autofill.BrowserAutofillMode
import app.monolith.core.security.BiometricAvailability
import app.monolith.data.local.dao.ItemSort
import app.monolith.data.settings.AutoLockTimeout
import app.monolith.ui.components.ButtonVariant
import app.monolith.ui.components.FieldKind
import app.monolith.ui.components.ListRow
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoDialog
import app.monolith.ui.components.MonoTextField
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.Monogram
import app.monolith.ui.components.SectionHeader
import app.monolith.ui.components.SwitchRow
import app.monolith.ui.components.label
import app.monolith.ui.components.rememberAutoFocus
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Настройки.
 *
 * У каждой строки — название и пояснение того, **что изменится**, а не
 * технический термин: «Не пускать в скриншоты», а не `FLAG_SECURE`.
 */
@Composable
fun SettingsScreen(
    onOpenTrash: () -> Unit,
    onOpenFolders: () -> Unit,
    onAccountRemoved: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val removed by viewModel.accountRemoved.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? FragmentActivity

    LaunchedEffect(removed) {
        if (removed) onAccountRemoved()
    }

    state.dialog?.let { SettingsDialogHost(it, state, viewModel) }

    Column(modifier = Modifier.fillMaxSize().background(MonoColors.Background)) {
        MonoTopBar(title = "Настройки", overline = "MONOLITH / Настройки")
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.Gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionHeader(title = "Аккаунт", index = 1)
            MonoCard {
                ListRow(
                    headline = state.email,
                    supporting = "хранилище на этом устройстве",
                    leading = { Monogram(text = state.email, size = 38.dp) },
                    showDivider = true,
                )
                ListRow(
                    headline = "Сменить аккаунт",
                    supporting = "Хранилище заблокируется, на экране входа выберите другой аккаунт или добавьте новый",
                    icon = MonoIcons.Users,
                    onClick = viewModel::lockNow,
                    showChevron = true,
                )
            }

            SectionHeader(title = "Безопасность", index = 2)
            MonoCard {
                SwitchRow(
                    headline = "Вход по отпечатку",
                    supporting = when (state.biometricAvailability) {
                        // Честное предупреждение: палец можно приложить силой, а открывает
                        // он основное хранилище. Под принуждением спасает только тревожный пароль.
                        BiometricAvailability.AVAILABLE if state.biometricEnabled && state.hasDecoy ->
                            "Отпечаток открывает основное хранилище. Если заставят войти, вводите тревожный пароль, а не палец"
                        BiometricAvailability.AVAILABLE -> "Отпечаток открывает ключ в защищённом хранилище телефона"
                        BiometricAvailability.NOT_ENROLLED -> "Сначала добавьте отпечаток в настройках телефона"
                        else -> "На этом устройстве датчик недоступен"
                    },
                    icon = MonoIcons.Fingerprint,
                    checked = state.biometricEnabled,
                    enabled = state.biometricAvailability.isUsable,
                    onCheckedChange = { viewModel.setBiometric(it, activity) },
                    showDivider = true,
                )
                ListRow(
                    headline = "Автоблокировка",
                    supporting = "Через сколько после сворачивания приложение закроет хранилище",
                    icon = MonoIcons.Clock,
                    trailing = { ValueText(state.settings.autoLock.label) },
                    onClick = { viewModel.openDialog(SettingsDialog.AutoLock) },
                    showChevron = true,
                    showDivider = true,
                )
                SwitchRow(
                    headline = "Очищать буфер обмена",
                    supporting = "Скопированный пароль исчезнет из буфера через 30 секунд",
                    icon = MonoIcons.Copy,
                    checked = state.settings.clipboardAutoClear,
                    onCheckedChange = viewModel::setClipboardAutoClear,
                    showDivider = true,
                )
                SwitchRow(
                    headline = "Скрывать от скриншотов",
                    supporting = "Экран нельзя снять или записать, а в списке недавних приложений он пустой",
                    icon = MonoIcons.EyeOff,
                    checked = state.settings.screenshotBlocked,
                    onCheckedChange = viewModel::setScreenshotBlocked,
                    showDivider = true,
                )
                ListRow(
                    headline = "Сменить мастер-пароль",
                    supporting = "Записи не перешифровываются — смена мгновенная",
                    icon = MonoIcons.Key,
                    onClick = { viewModel.openDialog(SettingsDialog.ChangeMasterPassword) },
                    showChevron = true,
                    showDivider = state.isMainProfile,
                )
                if (state.isMainProfile) {
                    SwitchRow(
                        headline = "Второе дно",
                        supporting = if (state.hasDecoy) {
                            "Тревожный пароль открывает отдельное хранилище с безобидными записями"
                        } else {
                            "Второй пароль, который открывает другое хранилище — на случай, если вас заставят войти"
                        },
                        icon = MonoIcons.Shield,
                        checked = state.hasDecoy,
                        onCheckedChange = { enable ->
                            viewModel.openDialog(if (enable) SettingsDialog.SetupDecoy else SettingsDialog.ConfirmRemoveDecoy)
                        },
                    )
                }
            }

            SectionHeader(title = "Автозаполнение", index = 3)
            AutofillCard()

            SectionHeader(title = "Список", index = 4)
            MonoCard {
                ListRow(
                    headline = "Порядок по умолчанию",
                    supporting = state.settings.defaultSort.label,
                    icon = MonoIcons.Sort,
                    onClick = { viewModel.openDialog(SettingsDialog.DefaultSort) },
                    showChevron = true,
                    showDivider = true,
                )
                ListRow(
                    headline = "Папки",
                    supporting = "Создать, переименовать, вложить одну в другую",
                    icon = MonoIcons.Folder,
                    onClick = onOpenFolders,
                    showChevron = true,
                    showDivider = true,
                )
                ListRow(
                    headline = "Корзина",
                    supporting = "Удалённые записи хранятся 30 дней",
                    icon = MonoIcons.Trash,
                    trailing = { if (state.trashCount > 0) ValueText(state.trashCount.toString()) },
                    onClick = onOpenTrash,
                    showChevron = true,
                )
            }

            if (state.syncAllowed) {
                SectionHeader(title = "Синхронизация", index = 5)
                MonoCard {
                    SwitchRow(
                        headline = "Синхронизировать",
                        supporting = "На сервер уходят только зашифрованные данные — прочитать их там нельзя",
                        icon = MonoIcons.Sync,
                        checked = state.settings.syncEnabled,
                        onCheckedChange = viewModel::setSyncEnabled,
                        showDivider = true,
                    )
                    ListRow(
                        headline = "Синхронизировать сейчас",
                        supporting = state.syncStatus.label,
                        icon = MonoIcons.Refresh,
                        enabled = state.settings.syncEnabled,
                        onClick = viewModel::syncNow,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            MonoButton(
                text = "Заблокировать сейчас",
                icon = MonoIcons.Lock,
                onClick = viewModel::lockNow,
                variant = ButtonVariant.Secondary,
            )
            if (state.isMainProfile) {
                MonoButton(
                    text = "Удалить аккаунт с устройства",
                    icon = MonoIcons.Trash,
                    onClick = { viewModel.openDialog(SettingsDialog.DeleteAccount) },
                    variant = ButtonVariant.Danger,
                )
            }

            Text(
                text = "MONOLITH ${BuildConfig.VERSION_NAME}\nARGON2ID · AES-256-GCM · SQLCIPHER",
                style = MonoType.Overline.copy(lineHeight = MonoType.Overline.fontSize * 1.8f),
                color = MonoColors.TextTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            )
        }
    }
}

/**
 * Автозаполнение: включено ли и куда идти, чтобы включить.
 *
 * Состояние перечитывается при возврате на экран: включают его в системных
 * настройках и в настройках браузера, и без этого строки показывали бы старое.
 */
@Composable
private fun AutofillCard() {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(AutofillManager::class.java) }
    var enabled by remember { mutableStateOf(false) }
    var browsers by remember { mutableStateOf(emptyList<BrowserAutofillMode.Status>()) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        enabled = runCatching { manager?.hasEnabledAutofillServices() == true }.getOrDefault(false)
        val job = scope.launch {
            browsers = withContext(Dispatchers.IO) { BrowserAutofillMode.statuses(context) }
        }
        onPauseOrDispose { job.cancel() }
    }
    MonoCard {
        ListRow(
            headline = if (enabled) "Включено" else "Подставлять пароли в другие приложения",
            supporting = if (enabled) {
                "MONOLITH предлагает логин и пароль в формах входа. Сменить сервис можно в настройках телефона"
            } else {
                "Логин и пароль появятся под полем входа и над клавиатурой. Нажмите и выберите MONOLITH"
            },
            icon = MonoIcons.Key,
            trailing = { ValueText(if (enabled) "ВКЛ" else "ВЫКЛ") },
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:" + context.packageName)),
                    )
                }
            },
            showChevron = true,
            showDivider = browsers.isNotEmpty(),
        )
        // Chrome, Brave, Vivaldi: свой переключатель внутри браузера.
        browsers.forEachIndexed { index, browser ->
            ListRow(
                headline = browser.name,
                supporting = if (browser.enabled) {
                    "Пускает MONOLITH к формам входа"
                } else {
                    "Пароли подставляет сам браузер. Нажмите и выберите «С помощью другого сервиса»"
                },
                icon = MonoIcons.Search,
                trailing = { ValueText(if (browser.enabled) "ВКЛ" else "ВЫКЛ") },
                onClick = {
                    runCatching { context.startActivity(BrowserAutofillMode.settingsIntent(browser.packageName)) }
                        .recoverCatching {
                            context.packageManager.getLaunchIntentForPackage(browser.packageName)?.let(context::startActivity)
                        }
                },
                showChevron = true,
                showDivider = index < browsers.lastIndex,
            )
        }
    }
}

@Composable
private fun ValueText(text: String) {
    Text(text = text, style = MonoType.CodeSmall, color = MonoColors.TextSecondary)
}

@Composable
private fun SettingsDialogHost(dialog: SettingsDialog, state: SettingsUiState, viewModel: SettingsViewModel) {
    when (dialog) {
        SettingsDialog.AutoLock -> ChoiceDialog(
            title = "Автоблокировка",
            options = AutoLockTimeout.entries,
            selected = state.settings.autoLock,
            label = { if (it == AutoLockTimeout.IMMEDIATELY) "Сразу после сворачивания" else "Через ${it.label}" },
            onSelect = viewModel::setAutoLock,
            onDismiss = viewModel::dismissDialog,
        )

        SettingsDialog.DefaultSort -> ChoiceDialog(
            title = "Порядок по умолчанию",
            options = ItemSort.entries,
            selected = state.settings.defaultSort,
            label = { it.label },
            onSelect = viewModel::setDefaultSort,
            onDismiss = viewModel::dismissDialog,
        )

        SettingsDialog.ChangeMasterPassword -> PasswordDialog(
            title = "Новый мастер-пароль",
            description = "Записи не перешифровываются, поэтому смена мгновенная. Вход по отпечатку продолжит работать.",
            confirmLabel = "Сменить",
            requireCurrent = true,
            state = state,
            onConfirm = viewModel::changeMasterPassword,
            onDismiss = viewModel::dismissDialog,
            onEdit = viewModel::clearDialogError,
        )

        SettingsDialog.SetupDecoy -> PasswordDialog(
            title = "Тревожный пароль",
            description = "Этот пароль откроет второе, полностью рабочее хранилище. Внешне оно не отличается " +
                "от настоящего. Заполните его правдоподобными записями. Пароль должен отличаться от основного.",
            confirmLabel = "Настроить",
            requireCurrent = false,
            state = state,
            onConfirm = { _, password -> viewModel.createDecoy(password) },
            onDismiss = viewModel::dismissDialog,
            onEdit = viewModel::clearDialogError,
        )

        SettingsDialog.ConfirmRemoveDecoy -> MonoDialog(
            title = "Удалить второе дно?",
            text = "Тревожный пароль перестанет работать, а записи тревожного хранилища будут удалены.",
            confirmLabel = "Удалить",
            danger = true,
            confirmEnabled = !state.working,
            onConfirm = viewModel::removeDecoy,
            onDismiss = viewModel::dismissDialog,
        )

        SettingsDialog.DeleteAccount -> DeleteAccountDialog(state = state, viewModel = viewModel)
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    MonoDialog(
        title = title,
        // Выбор применяется сразу по нажатию, поэтому кнопка одна. Раньше рядом
        // стояла «Отмена», которая ничего не отменяла.
        confirmLabel = "Закрыть",
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        dismissLabel = null,
    ) {
        Column {
            options.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(option) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label(option),
                        style = MonoType.Body,
                        color = if (option == selected) MonoColors.TextPrimary else MonoColors.TextSecondary,
                        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                    )
                    if (option == selected) Text(text = "●", style = MonoType.CodeSmall, color = MonoColors.TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    description: String,
    confirmLabel: String,
    requireCurrent: Boolean,
    state: SettingsUiState,
    onConfirm: (current: String, next: String) -> Unit,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val focus = rememberAutoFocus()
    val mismatch = repeat.isNotEmpty() && next != repeat
    val valid = next.isNotEmpty() && next == repeat && (!requireCurrent || current.isNotEmpty()) && !state.working
    val submit = { if (valid) onConfirm(current, next) }

    MonoDialog(
        title = title,
        text = description,
        confirmLabel = if (state.working) "Проверяем…" else confirmLabel,
        confirmEnabled = valid,
        onConfirm = submit,
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier.imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (requireCurrent) {
                MonoTextField(
                    value = current,
                    onValueChange = { current = it; onEdit() },
                    label = "Текущий пароль",
                    kind = FieldKind.Password,
                    imeAction = ImeAction.Next,
                    focusRequester = focus,
                )
            }
            MonoTextField(
                value = next,
                onValueChange = { next = it; onEdit() },
                label = "Новый пароль",
                kind = FieldKind.Password,
                imeAction = ImeAction.Next,
                focusRequester = if (requireCurrent) null else focus,
                supportingText = "Не короче 12 символов",
            )
            MonoTextField(
                value = repeat,
                onValueChange = { repeat = it; onEdit() },
                label = "Повторите",
                kind = FieldKind.Password,
                imeAction = ImeAction.Done,
                onImeAction = submit,
                isError = mismatch || state.dialogError != null,
                supportingText = when {
                    state.dialogError != null -> state.dialogError
                    mismatch -> "Пароли не совпадают"
                    else -> null
                },
            )
        }
    }
}

@Composable
private fun DeleteAccountDialog(state: SettingsUiState, viewModel: SettingsViewModel) {
    var password by remember { mutableStateOf("") }
    val focus = rememberAutoFocus()
    val submit = { if (password.isNotEmpty() && !state.working) viewModel.deleteAccount(password) }

    MonoDialog(
        title = "Удалить аккаунт?",
        text = "С устройства будут стёрты все записи аккаунта ${state.email}, его ключи и настройки входа. " +
            "Если синхронизация не включена, восстановить данные будет нельзя.",
        confirmLabel = if (state.working) "Удаляем…" else "Удалить навсегда",
        danger = true,
        confirmEnabled = password.isNotEmpty() && !state.working,
        onConfirm = submit,
        onDismiss = viewModel::dismissDialog,
    ) {
        MonoTextField(
            value = password,
            onValueChange = {
                password = it
                viewModel.clearDialogError()
            },
            label = "Мастер-пароль для подтверждения",
            kind = FieldKind.Password,
            imeAction = ImeAction.Done,
            onImeAction = submit,
            focusRequester = focus,
            isError = state.dialogError != null,
            supportingText = state.dialogError,
        )
    }
}
