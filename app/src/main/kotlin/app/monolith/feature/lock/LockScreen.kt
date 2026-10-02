package app.monolith.feature.lock

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.BuildConfig
import app.monolith.data.account.Account
import app.monolith.ui.components.CipherBackdrop
import app.monolith.ui.components.MonoDivider
import app.monolith.ui.components.MonoTextButton
import app.monolith.ui.components.MonolithMark
import app.monolith.ui.components.MonolithWordmark
import app.monolith.ui.components.ButtonVariant
import app.monolith.ui.components.FieldKind
import app.monolith.ui.components.ListRow
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoDialog
import app.monolith.ui.components.MonoIconButton
import app.monolith.ui.components.MonoTextField
import app.monolith.ui.components.Monogram
import app.monolith.ui.components.rememberAutoFocus
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType
import kotlinx.coroutines.delay

/**
 * Экран блокировки.
 *
 * Аккаунт, поле пароля, кнопка входа и отпечаток. Если включена биометрия,
 * системный диалог появляется сам — пароль остаётся запасным путём.
 */
@Composable
fun LockScreen(
    onUnlocked: () -> Unit,
    onAddAccount: () -> Unit,
    viewModel: LockViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val unlocked by viewModel.unlocked.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? FragmentActivity
    val keyboard = LocalSoftwareKeyboardController.current
    val passwordFocus = remember { FocusRequester() }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshAccounts()
        onPauseOrDispose { }
    }

    LaunchedEffect(unlocked) {
        if (unlocked) {
            // Клавиатура убирается до перехода: иначе её анимация закрытия
            // накладывается на смену экрана.
            keyboard?.hide()
            onUnlocked()
        }
    }

    // Отпечаток предлагается сам, если включён. Иначе — фокус в поле пароля,
    // чтобы клавиатура была готова без лишнего касания.
    LaunchedEffect(state.account?.id) {
        if (state.account == null) return@LaunchedEffect
        delay(250)
        if (state.biometricAvailable && activity != null) {
            viewModel.unlockWithBiometrics(activity)
        } else if (state.throttledSeconds == 0) {
            runCatching { passwordFocus.requestFocus() }
        }
    }

    LaunchedEffect(state.throttledSeconds) {
        if (state.throttledSeconds > 0) {
            delay(1_000)
            viewModel.tickThrottle()
        }
    }

    // Короткая тряска поля при неверном пароле.
    val shake = remember { Animatable(0f) }
    LaunchedEffect(state.error) {
        if (state.error == null) return@LaunchedEffect
        for (offset in listOf(-10f, 8f, -5f, 3f, 0f)) shake.animateTo(offset, Dimens.animation())
    }

    if (state.accountPickerOpen) {
        AccountPicker(
            accounts = state.accounts,
            selected = state.account,
            onSelect = viewModel::selectAccount,
            onAdd = {
                viewModel.setAccountPickerOpen(false)
                onAddAccount()
            },
            onDismiss = { viewModel.setAccountPickerOpen(false) },
        )
    }

    state.recovery?.let { form ->
        RecoveryDialog(
            form = form,
            email = state.account?.email.orEmpty(),
            onChange = viewModel::updateRecovery,
            onSubmit = viewModel::submitRecovery,
            onDismiss = viewModel::closeRecovery,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MonoColors.Background),
    ) {
        // Фон из шестнадцатеричных пар — буквально то, что лежит в столбце
        // payload на сервере. Пока пароль не введён, приложению доступно
        // ровно столько же, сколько постороннему.
        CipherBackdrop(modifier = Modifier.fillMaxSize())

        Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Dimens.TopBarHeight)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "MONOLITH / БЛОКИРОВКА", style = MonoType.Overline, color = MonoColors.TextTertiary)
                Text(text = "v" + BuildConfig.VERSION_NAME, style = MonoType.CodeSmall, color = MonoColors.TextTertiary)
            }
            MonoDivider()

            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                // Прокрутка с нижней границей в высоту экрана: блок по центру,
                // пока помещается, и прокручивается, когда клавиатура забирает место.
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    state.account?.let { account ->
                        AccountMark(account = account, onSwitch = { viewModel.setAccountPickerOpen(true) })
                    }

                    Spacer(modifier = Modifier.height(28.dp))

                    MonoTextField(
                        value = state.password,
                        onValueChange = viewModel::onPasswordChange,
                        label = "Мастер-пароль",
                        // Счётчик появляется только после ошибки: «ПОПЫТОК: 5» на чистом
                        // экране читалось как угроза ещё до первого ввода.
                        labelTrailing = when {
                            state.throttledSeconds > 0 -> "ПАУЗА"
                            state.failures > 0 -> "ОСТАЛОСЬ ПОПЫТОК: ${state.attemptsLeft}"
                            else -> null
                        },
                        labelTrailingColor = MonoColors.Critical,
                        placeholder = "••••••••••••",
                        kind = FieldKind.Password,
                        imeAction = ImeAction.Done,
                        onImeAction = viewModel::unlock,
                        focusRequester = passwordFocus,
                        enabled = state.throttledSeconds == 0,
                        isError = state.error != null,
                        supportingText = state.error,
                        modifier = Modifier.graphicsLayer { translationX = shake.value },
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MonoButton(
                            text = when {
                                state.throttledSeconds > 0 -> "Подождите ${formatPause(state.throttledSeconds)}"
                                else -> "Разблокировать"
                            },
                            onClick = viewModel::unlock,
                            enabled = state.canSubmit,
                            loading = state.isUnlocking,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.biometricAvailable && activity != null) {
                            MonoIconButton(
                                icon = MonoIcons.Fingerprint,
                                contentDescription = "Войти по отпечатку",
                                onClick = { viewModel.unlockWithBiometrics(activity) },
                                tint = MonoColors.TextPrimary,
                                size = Dimens.ControlHeight,
                                iconSize = 24.dp,
                                filled = true,
                            )
                        }
                    }

                    MonoButton(
                        text = "Забыли пароль?",
                        onClick = viewModel::openRecovery,
                        variant = ButtonVariant.Ghost,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            MonoDivider()
            Text(
                text = "ARGON2ID · AES-256-GCM · ПАРОЛЬ НЕ ПОКИДАЕТ УСТРОЙСТВО",
                style = MonoType.Overline,
                color = MonoColors.TextTertiary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    }
}

/** Знак монолита, адрес аккаунта и переход к выбору другого. */
@Composable
private fun AccountMark(account: Account, onSwitch: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Dimens.Shape)
            .clickable(onClickLabel = "Сменить аккаунт", onClick = onSwitch)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MonolithMark(size = 48.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MonolithWordmark()
            Text(
                text = account.email,
                style = MonoType.CodeSmall,
                color = MonoColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MonoTextButton(text = "Сменить", onClick = onSwitch, color = MonoColors.TextSecondary, outlined = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountPicker(
    accounts: List<Account>,
    selected: Account?,
    onSelect: (Account) -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MonoColors.Surface,
        shape = Dimens.Shape,
        dragHandle = {
            Box(modifier = Modifier.padding(top = 10.dp).size(width = 32.dp, height = 3.dp).background(MonoColors.Outline))
        },
    ) {
        Column(modifier = Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(
                text = "АККАУНТЫ НА УСТРОЙСТВЕ",
                style = MonoType.Title,
                color = MonoColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
            Text(
                text = "У каждого аккаунта своё хранилище и свой мастер-пароль.",
                style = MonoType.BodySmall,
                color = MonoColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            MonoDivider()
            accounts.forEach { account ->
                ListRow(
                    headline = account.email,
                    showDivider = true,
                    leading = { Monogram(text = account.email, size = 32.dp) },
                    trailing = {
                        if (account.id == selected?.id) {
                            Icon(
                                imageVector = MonoIcons.Check,
                                contentDescription = "Выбран",
                                tint = MonoColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                    onClick = { onSelect(account) },
                )
            }
            ListRow(
                headline = "Добавить аккаунт",
                supporting = "Новое хранилище с отдельным паролем",
                icon = MonoIcons.Plus,
                iconTint = MonoColors.TextPrimary,
                onClick = onAdd,
            )
        }
    }
}

@Composable
private fun RecoveryDialog(
    form: RecoveryForm,
    email: String,
    onChange: ((RecoveryForm) -> RecoveryForm) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val keyFocus = rememberAutoFocus()
    MonoDialog(
        title = "Восстановление доступа",
        text = "Введите ключ восстановления, который вы сохранили при создании аккаунта $email, " +
            "и задайте новый мастер-пароль. Записи останутся на месте.",
        confirmLabel = if (form.working) "Проверяем…" else "Восстановить",
        confirmEnabled = form.canSubmit,
        onConfirm = onSubmit,
        onDismiss = onDismiss,
    ) {
        MonoTextField(
            value = form.recoveryKey,
            onValueChange = { value -> onChange { it.copy(recoveryKey = value) } },
            label = "Ключ восстановления",
            placeholder = "XXXX-XXXX-…",
            kind = FieldKind.Plain,
            imeAction = ImeAction.Next,
            focusRequester = keyFocus,
            isError = form.error != null,
            supportingText = form.error,
        )
        MonoTextField(
            value = form.password,
            onValueChange = { value -> onChange { it.copy(password = value) } },
            label = "Новый мастер-пароль",
            kind = FieldKind.Password,
            imeAction = ImeAction.Next,
            supportingText = "Не короче ${RecoveryForm.MIN_PASSWORD_LENGTH} символов",
        )
        MonoTextField(
            value = form.repeat,
            onValueChange = { value -> onChange { it.copy(repeat = value) } },
            label = "Повторите пароль",
            kind = FieldKind.Password,
            imeAction = ImeAction.Done,
            onImeAction = onSubmit,
            isError = form.repeat.isNotEmpty() && form.repeat != form.password,
            supportingText = if (form.repeat.isNotEmpty() && form.repeat != form.password) "Пароли не совпадают" else null,
        )
    }
}
