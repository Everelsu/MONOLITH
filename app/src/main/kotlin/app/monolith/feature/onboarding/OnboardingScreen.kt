package app.monolith.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.ui.components.AsciiArt
import app.monolith.ui.components.AsciiGlyph
import app.monolith.ui.components.BannerTone
import app.monolith.ui.components.ButtonVariant
import app.monolith.ui.components.FieldKind
import app.monolith.ui.components.InfoBanner
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoDivider
import app.monolith.ui.components.MonoIconButton
import app.monolith.ui.components.MonoTextField
import app.monolith.ui.components.MonoVerticalDivider
import app.monolith.ui.components.StrengthMeter
import app.monolith.ui.components.rememberAutoFocus
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Регистрация нового аккаунта: email, мастер-пароль, ключ восстановления,
 * вход по отпечатку.
 *
 * Четыре шага отмечены полосой ячеек сверху. Кнопка шага всегда внизу
 * и поднимается вместе с клавиатурой — не нужно прятать клавиатуру,
 * чтобы до неё дотянуться.
 *
 * @param onExit куда уйти с первого шага. `null` — некуда: это первый аккаунт.
 */
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    onExit: (() -> Unit)?,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val finished by viewModel.finished.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? FragmentActivity

    LaunchedEffect(finished) {
        if (finished) onFinished()
    }

    val goBack: (() -> Unit)? = when {
        state.canGoBack -> { { viewModel.back() } }
        state.step == OnboardingStep.EMAIL -> onExit
        else -> null
    }
    // После создания аккаунта системное «назад» не должно ни возвращать
    // к паролю, ни выкидывать из регистрации, пока ключ не сохранён.
    BackHandler(enabled = goBack != null || state.step >= OnboardingStep.RECOVERY) {
        goBack?.invoke()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MonoColors.Background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Header(step = state.step, onBack = goBack)
        StepBar(current = state.step)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            when (state.step) {
                OnboardingStep.EMAIL -> EmailStep(state, viewModel)
                OnboardingStep.PASSWORD -> PasswordStep(state, viewModel)
                OnboardingStep.RECOVERY -> RecoveryStep(state, viewModel)
                OnboardingStep.BIOMETRICS -> BiometricsStep()
            }
        }

        MonoDivider()
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (state.step) {
                OnboardingStep.EMAIL -> MonoButton(
                    text = "Далее",
                    onClick = viewModel::next,
                    enabled = state.email.isNotBlank(),
                )

                OnboardingStep.PASSWORD -> MonoButton(
                    text = if (state.creating) "Создаём хранилище…" else "Создать хранилище",
                    onClick = viewModel::next,
                    enabled = state.passwordValid,
                    loading = state.creating,
                )

                OnboardingStep.RECOVERY -> MonoButton(
                    text = "Продолжить",
                    onClick = viewModel::next,
                    enabled = state.recoverySaved,
                )

                OnboardingStep.BIOMETRICS -> {
                    MonoButton(
                        text = "Включить и войти",
                        onClick = { activity?.let(viewModel::enableBiometrics) ?: viewModel.finish() },
                    )
                    MonoButton(text = "Пропустить", onClick = viewModel::finish, variant = ButtonVariant.Ghost)
                }
            }
        }
    }
}

@Composable
private fun Header(step: OnboardingStep, onBack: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(Dimens.TopBarHeight)
            .padding(start = if (onBack != null) 2.dp else 20.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (onBack != null) {
            MonoIconButton(icon = MonoIcons.Back, contentDescription = "Назад", onClick = onBack)
        }
        Text(
            text = "MONOLITH / РЕГИСТРАЦИЯ",
            style = MonoType.Overline,
            color = MonoColors.TextTertiary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "0${step.ordinal + 1} / 0${OnboardingStep.entries.size}",
            style = MonoType.CodeSmall,
            color = MonoColors.TextPrimary,
        )
    }
    MonoDivider()
}

/** Полоса шагов: ячейки через хайрлайн, пройденные светлые, текущая на подложке. */
@Composable
private fun StepBar(current: OnboardingStep) {
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        OnboardingStep.entries.forEachIndexed { index, step ->
            if (index > 0) MonoVerticalDivider(modifier = Modifier.fillMaxHeight())
            Text(
                text = step.title.uppercase(),
                style = MonoType.Overline,
                color = if (step <= current) MonoColors.TextPrimary else MonoColors.TextTertiary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .background(if (step == current) MonoColors.Surface else MonoColors.Background)
                    .padding(vertical = 12.dp),
            )
        }
    }
    MonoDivider()
}

/** Заголовок шага капсом и пояснение, отделённые от формы хайрлайном. */
@Composable
private fun StepTitle(title: String, description: String, badge: (@Composable () -> Unit)? = null) {
    Column(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        badge?.invoke()
        Text(text = title.uppercase(), style = MonoType.Headline, color = MonoColors.TextPrimary)
        Text(text = description, style = MonoType.BodySmall, color = MonoColors.TextSecondary)
    }
    MonoDivider()
}

@Composable
private fun StepBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun EmailStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val focus = rememberAutoFocus()
    StepTitle(
        title = "Ваш email",
        description = "Имя аккаунта на этом устройстве. Из него и мастер-пароля выводится ключ " +
            "шифрования, поэтому вход на другом телефоне не требует сервера.",
    )
    StepBody {
        MonoTextField(
            value = state.email,
            onValueChange = viewModel::setEmail,
            label = "Email",
            placeholder = "you@example.com",
            kind = FieldKind.Email,
            imeAction = ImeAction.Next,
            onImeAction = viewModel::next,
            focusRequester = focus,
            isError = state.error != null,
            supportingText = state.error,
        )
    }
}

@Composable
private fun PasswordStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val focus = rememberAutoFocus()
    StepTitle(
        title = "Мастер-пароль",
        description = "Единственный пароль, который нужно помнить. Он не хранится ни на устройстве, " +
            "ни на сервере — восстановить его можно только ключом восстановления.",
    )
    StepBody {
        MonoTextField(
            value = state.password,
            onValueChange = viewModel::setPassword,
            label = "Пароль",
            labelTrailing = state.strength?.let { "ПОДБОР: " + it.crackTime.uppercase() },
            labelTrailingColor = MonoColors.forScore(state.strength?.score ?: 0),
            kind = FieldKind.Password,
            imeAction = ImeAction.Next,
            focusRequester = focus,
            enabled = !state.creating,
        )
        StrengthMeter(score = state.strength?.score ?: 0)
        MonoTextField(
            value = state.passwordRepeat,
            onValueChange = viewModel::setPasswordRepeat,
            label = "Повторите",
            kind = FieldKind.Password,
            imeAction = ImeAction.Done,
            onImeAction = viewModel::next,
            enabled = !state.creating,
            isError = state.repeatMismatch,
            supportingText = if (state.repeatMismatch) "Пароли не совпадают" else null,
        )

        MonoCard(
            title = "Требования",
            trailing = state.strength?.level?.label?.uppercase(),
            trailingColor = MonoColors.forScore(state.strength?.score ?: 0),
        ) {
            state.requirements.forEachIndexed { index, requirement ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (requirement.satisfied) "✓" else "—",
                        style = MonoType.Code,
                        color = if (requirement.satisfied) MonoColors.TextPrimary else MonoColors.TextTertiary,
                    )
                    Text(
                        text = requirement.text,
                        style = MonoType.BodySmall,
                        color = if (requirement.satisfied) MonoColors.TextPrimary else MonoColors.TextTertiary,
                    )
                }
                if (index != state.requirements.lastIndex) MonoDivider(color = MonoColors.OutlineSoft)
            }
        }

        val notes = state.strength?.notes.orEmpty()
        when {
            state.error != null -> InfoBanner(text = state.error.orEmpty(), tone = BannerTone.Danger)
            notes.isNotEmpty() && state.requirements.all(PasswordRequirement::satisfied) ->
                InfoBanner(title = "Пароль предсказуем", text = notes.joinToString(". ") + ".", tone = BannerTone.Warning)
            else -> InfoBanner(
                text = "Фраза из 4–5 случайных слов запоминается легче и подбирается дольше, " +
                    "чем короткий пароль со спецсимволами.",
            )
        }
    }
}

@Composable
private fun RecoveryStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    StepTitle(
        title = "Ключ восстановления",
        description = "Единственный способ вернуть доступ, если мастер-пароль " +
            "забыт. Запишите его на бумаге или сохраните в надёжном месте.",
        badge = {
            Row(
                modifier = Modifier
                    .border(Dimens.Border, MonoColors.HighBorder, Dimens.Shape)
                    .background(MonoColors.HighContainer)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(modifier = Modifier.size(4.dp).background(MonoColors.High))
                Text(text = "ПОКАЗЫВАЕТСЯ ОДИН РАЗ", style = MonoType.Overline, color = MonoColors.High)
            }
        },
    )
    StepBody {
        MonoCard(title = "Recovery key", trailing = "BASE32 · CROCKFORD") {
            Text(
                text = state.recoveryKey,
                style = MonoType.CodeLarge.copy(fontSize = MonoType.CodeLarge.fontSize * 0.75f, lineHeight = MonoType.CodeLarge.fontSize * 1.3f),
                color = MonoColors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 20.dp),
            )
            MonoDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = viewModel::copyRecoveryKey)
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(MonoIcons.Copy, contentDescription = null, tint = MonoColors.TextPrimary, modifier = Modifier.size(14.dp))
                Text(text = "СКОПИРОВАТЬ", style = MonoType.Label, color = MonoColors.TextPrimary)
            }
        }

        InfoBanner(
            tone = BannerTone.Warning,
            text = "Буфер обмена очистится через 30 секунд. Не храните ключ в заметках на этом же телефоне.",
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Dimens.Shape)
                .border(
                    Dimens.Border,
                    if (state.recoverySaved) MonoColors.TextPrimary else MonoColors.Outline,
                    Dimens.Shape,
                )
                .clickable(role = Role.Checkbox, onClick = viewModel::toggleRecoverySaved)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .background(if (state.recoverySaved) MonoColors.TextPrimary else Color.Transparent, Dimens.ShapePill)
                    .border(
                        Dimens.Border,
                        if (state.recoverySaved) MonoColors.TextPrimary else MonoColors.OutlineStrong,
                        Dimens.ShapePill,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (state.recoverySaved) {
                    Icon(MonoIcons.Check, contentDescription = null, tint = MonoColors.Background, modifier = Modifier.size(12.dp))
                }
            }
            Text(
                text = "Я сохранил ключ в надёжном месте и понимаю, что без него забытый пароль не восстановить",
                style = MonoType.BodySmall,
                color = MonoColors.TextPrimary,
            )
        }
    }
}

@Composable
private fun BiometricsStep() {
    StepTitle(
        title = "Биометрия",
        description = "Разблокировка отпечатком вместо ввода мастер-пароля. Ключ хранилища остаётся " +
            "в защищённом хранилище телефона и отпирается только успешной проверкой.",
    )
    StepBody {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .background(MonoColors.Surface)
                .border(Dimens.Border, MonoColors.Outline, Dimens.Shape),
            contentAlignment = Alignment.Center,
        ) {
            AsciiGlyph(art = AsciiArt.FINGERPRINT, color = MonoColors.TextTertiary, size = 10)
        }
        Spacer(modifier = Modifier.width(1.dp))
    }
}
