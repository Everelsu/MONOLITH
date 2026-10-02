package app.monolith.feature.generator

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.domain.model.RiskLevel
import app.monolith.domain.usecase.GeneratorMode
import app.monolith.ui.components.ButtonVariant
import app.monolith.ui.components.InfoBanner
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoDivider
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.MonoVerticalDivider
import app.monolith.ui.components.SectionHeader
import app.monolith.ui.components.SegmentedControl
import app.monolith.ui.components.StrengthMeter
import app.monolith.ui.components.SwitchRow
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Генератор.
 *
 * Результат крупно и сразу — с оценкой и копированием. Параметры ниже меняют
 * пароль на лету: нажимать «Сгенерировать» после каждого изменения не нужно.
 */
@Composable
fun GeneratorScreen(viewModel: GeneratorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val score = state.result.score

    Column(modifier = Modifier.fillMaxSize().background(MonoColors.Background)) {
        MonoTopBar(title = "Генератор", overline = "MONOLITH / Генератор")
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.Gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionHeader(title = "Результат", index = 1)
            MonoCard(title = state.mode.label, trailing = state.result.value.length.toString() + " симв.") {
                AnimatedContent(
                    targetState = state.result.value,
                    transitionSpec = { fadeIn(Dimens.animation()) togetherWith fadeOut(Dimens.animation()) },
                    label = "result",
                ) { value ->
                    Text(
                        text = value,
                        style = if (value.length > 24) MonoType.Code else MonoType.CodeLarge,
                        color = MonoColors.TextPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 26.dp),
                    )
                }
                StrengthMeter(score = score, modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp))
                Spacer(modifier = Modifier.height(12.dp))
                MonoDivider()
                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    MetricCell(label = "Стойкость", value = RiskLevel.forScore(score).label, color = MonoColors.forScore(score), modifier = Modifier.weight(1f))
                    MonoVerticalDivider(modifier = Modifier.fillMaxHeight())
                    MetricCell(label = "Подбор займёт", value = state.result.crackTime, modifier = Modifier.weight(1.4f))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MonoButton(text = "Скопировать", onClick = viewModel::copy, modifier = Modifier.weight(1f))
                MonoButton(
                    text = "Ещё",
                    icon = MonoIcons.Refresh,
                    onClick = viewModel::regenerate,
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.weight(0.6f),
                )
            }

            SectionHeader(title = "Режим", index = 2)
            SegmentedControl(
                options = GeneratorMode.entries,
                selected = state.mode,
                onSelect = viewModel::setMode,
                label = { it.label },
            )

            SectionHeader(title = state.mode.lengthLabel, index = 3, trailingText = state.length.toString(), trailingColor = MonoColors.TextPrimary)
            MonoCard {
                Slider(
                    value = state.length.toFloat(),
                    onValueChange = { viewModel.setLength(it.toInt()) },
                    valueRange = state.mode.range.first.toFloat()..state.mode.range.last.toFloat(),
                    steps = (state.mode.range.last - state.mode.range.first - 1).coerceAtLeast(0),
                    colors = SliderDefaults.colors(
                        thumbColor = MonoColors.TextPrimary,
                        activeTrackColor = MonoColors.TextPrimary,
                        inactiveTrackColor = MonoColors.Outline,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
                Row(modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                    Text(text = state.mode.range.first.toString(), style = MonoType.CodeSmall, color = MonoColors.TextTertiary, modifier = Modifier.weight(1f))
                    Text(text = state.mode.range.last.toString(), style = MonoType.CodeSmall, color = MonoColors.TextTertiary)
                }
            }

            if (state.mode == GeneratorMode.PASSWORD) {
                SectionHeader(title = "Наборы символов", index = 4)
                MonoCard {
                    val options = state.options
                    SwitchRow(
                        headline = "Заглавные  A–Z",
                        checked = options.upper,
                        onCheckedChange = { viewModel.updateOptions { o -> o.copy(upper = it) } },
                        showDivider = true,
                    )
                    SwitchRow(
                        headline = "Строчные  a–z",
                        checked = options.lower,
                        onCheckedChange = { viewModel.updateOptions { o -> o.copy(lower = it) } },
                        showDivider = true,
                    )
                    SwitchRow(
                        headline = "Цифры  0–9",
                        checked = options.digits,
                        onCheckedChange = { viewModel.updateOptions { o -> o.copy(digits = it) } },
                        showDivider = true,
                    )
                    SwitchRow(
                        headline = "Спецсимволы  ! @ # $ %",
                        checked = options.symbols,
                        onCheckedChange = { viewModel.updateOptions { o -> o.copy(symbols = it) } },
                        showDivider = true,
                    )
                    SwitchRow(
                        headline = "Без похожих символов",
                        supporting = "Исключить 0 и O, 1, l и I — если пароль придётся переписывать",
                        checked = options.excludeSimilar,
                        onCheckedChange = { viewModel.updateOptions { o -> o.copy(excludeSimilar = it) } },
                    )
                }
            }

            InfoBanner(
                text = when (state.mode) {
                    GeneratorMode.PASSWORD -> "Для сайтов, где пароль вставляется из буфера. Длина важнее спецсимволов."
                    GeneratorMode.PASSPHRASE -> "Случайные слова легко запомнить и набрать на телефоне — подходит для мастер-пароля."
                    GeneratorMode.PIN -> "Только для мест, где разрешены одни цифры: карты, домофоны, SIM."
                },
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MetricCell(label: String, value: String, modifier: Modifier = Modifier, color: Color = MonoColors.TextPrimary) {
    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = label.uppercase(), style = MonoType.Overline, color = MonoColors.TextTertiary)
        Text(text = value, style = MonoType.Code, color = color, maxLines = 1)
    }
}
