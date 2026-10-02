package app.monolith.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.monolith.domain.model.RiskLevel
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Переключатель: прямоугольный, с прямоугольным ползунком.
 *
 * Скруглённый Switch из Material выбивался бы из сетки. При `onCheckedChange
 * = null` переключатель только показывает состояние — нажатие обрабатывает
 * строка целиком.
 */
@Composable
fun MonoSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val knobOffset by animateDpAsState(if (checked) 19.dp else 3.dp, Dimens.animation(), label = "knob")
    val shape = RoundedCornerShape(1.dp)
    Box(
        modifier = modifier
            .size(width = 36.dp, height = 19.dp)
            .clip(shape)
            .background(if (checked && enabled) MonoColors.TextPrimary else Color.Transparent)
            .border(
                Dimens.Border,
                when {
                    !enabled -> MonoColors.OutlineSoft
                    checked -> MonoColors.TextPrimary
                    else -> MonoColors.OutlineStrong
                },
                shape,
            )
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                } else {
                    Modifier
                },
            ),
    ) {
        Box(
            modifier = Modifier
                .offset(x = knobOffset, y = 3.dp)
                .size(13.dp)
                .clip(shape)
                .background(
                    when {
                        !enabled -> MonoColors.TextDisabled
                        checked -> MonoColors.Background
                        else -> MonoColors.TextTertiary
                    },
                ),
        )
    }
}

/** Строка с переключателем: нажатие по всей строке переключает. */
@Composable
fun SwitchRow(
    headline: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    showDivider: Boolean = false,
) {
    ListRow(
        headline = headline,
        supporting = supporting,
        icon = icon,
        enabled = enabled,
        showDivider = showDivider,
        modifier = modifier,
        onClick = { onCheckedChange(!checked) },
        trailing = { MonoSwitch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/**
 * Чип: прямоугольный, в хайрлайне, капсом.
 *
 * Выбранный инвертируется — белая заливка, чёрный текст. Набор активных
 * фильтров считывается одним взглядом, без галочек.
 *
 * @param mono теги пишутся моноширинным и как есть: `#работа`, а не `#РАБОТА`.
 */
@Composable
fun MonoChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    mono: Boolean = false,
) {
    val content = if (selected) MonoColors.OnAccent else MonoColors.TextSecondary
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(Dimens.Shape)
            .background(if (selected) MonoColors.Accent else Color.Transparent)
            .border(Dimens.Border, if (selected) MonoColors.Accent else MonoColors.Outline, Dimens.Shape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leadingIcon != null) {
            Icon(imageVector = leadingIcon, contentDescription = null, tint = content, modifier = Modifier.size(14.dp))
        }
        Text(
            text = if (mono) label else label.uppercase(),
            style = if (mono) MonoType.CodeSmall else MonoType.Label,
            color = content,
            maxLines = 1,
        )
    }
}

/** Сегмент-контрол: одна рамка с внутренними разделителями, выбранный инвертирован. */
@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(Dimens.Shape)
            .border(Dimens.Border, MonoColors.Outline, Dimens.Shape),
    ) {
        options.forEachIndexed { index, option ->
            if (index > 0) MonoVerticalDivider(modifier = Modifier.fillMaxHeight())
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .background(if (isSelected) MonoColors.Accent else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(option).uppercase(),
                    style = MonoType.Label,
                    color = if (isSelected) MonoColors.OnAccent else MonoColors.TextTertiary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Полоса стойкости из четырёх сегментов и словесная оценка.
 *
 * Именно четыре, а не плавная шкала: пароль либо слабый, либо средний,
 * либо хороший, либо надёжный — промежуточные оттенки ничего не сообщают.
 */
@Composable
fun StrengthMeter(
    score: Int,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val level = RiskLevel.forScore(score)
    val color = MonoColors.forLevel(level)
    val filled = when (level) {
        RiskLevel.CRITICAL -> 1
        RiskLevel.HIGH -> 2
        RiskLevel.MEDIUM -> 3
        RiskLevel.LOW -> 4
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(4) { index ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .background(if (index < filled && score > 0) color else MonoColors.Outline),
                )
            }
        }
        if (showLabel) {
            Text(
                text = if (score > 0) level.label.uppercase() else "—",
                style = MonoType.Overline,
                color = if (score > 0) color else MonoColors.TextTertiary,
            )
        }
    }
}
