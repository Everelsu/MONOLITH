package app.monolith.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Панель с рамкой — основной контейнер интерфейса.
 *
 * Вместо плавающих карточек с тенями: контейнер, полоса заголовка, строки
 * через хайрлайн. Глубина задаётся исключительно границами в 1 px.
 *
 * @param title подпись в полосе заголовка; `null` — панель без полосы.
 */
@Composable
fun MonoCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailing: String? = null,
    trailingColor: Color = MonoColors.TextTertiary,
    borderColor: Color = MonoColors.Outline,
    background: Color = MonoColors.Surface,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Dimens.Shape)
            .background(background)
            .border(Dimens.Border, borderColor, Dimens.Shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        if (title != null) PanelHeader(title = title, trailing = trailing, trailingColor = trailingColor)
        content()
    }
}

/**
 * Полоса заголовка внутри панели: чёрная, подпись капсом слева,
 * необязательная приписка справа — счётчик, единицы, статус.
 */
@Composable
fun PanelHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingColor: Color = MonoColors.TextTertiary,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .background(MonoColors.Background)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title.uppercase(),
            style = MonoType.Overline,
            color = MonoColors.TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (trailing != null) {
            Text(text = trailing, style = MonoType.CodeSmall, color = trailingColor, maxLines = 1)
        }
    }
    MonoDivider()
}

/**
 * Нумерованный заголовок секции: `[ 01 ]  БЕЗОПАСНОСТЬ ─────────`.
 *
 * Одинаковый на всех экранах — по нему экран читается как документ
 * с оглавлением. Номера идут подряд в пределах экрана.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    index: Int? = null,
    trailingText: String? = null,
    trailingColor: Color = MonoColors.TextTertiary,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 36.dp)
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (index != null) {
            Text(
                text = "[ ${index.toString().padStart(2, '0')} ]",
                style = MonoType.Overline,
                color = MonoColors.TextTertiary,
            )
        }
        Text(text = title.uppercase(), style = MonoType.Overline, color = MonoColors.TextPrimary)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(Dimens.Border)
                .background(MonoColors.Outline),
        )
        if (trailingText != null) {
            Text(text = trailingText, style = MonoType.CodeSmall, color = trailingColor)
        }
        trailing?.invoke(this)
    }
}

/** Разделитель в 1 px. Основной — между блоками, [MonoColors.OutlineSoft] — внутри панели. */
@Composable
fun MonoDivider(
    modifier: Modifier = Modifier,
    color: Color = MonoColors.Outline,
    startIndent: Dp = 0.dp,
) {
    Box(
        modifier = modifier
            .padding(start = startIndent)
            .fillMaxWidth()
            .height(Dimens.Border)
            .background(color),
    )
}

/** Вертикальный разделитель — между ячейками в ряд. */
@Composable
fun MonoVerticalDivider(modifier: Modifier = Modifier, color: Color = MonoColors.Outline) {
    Box(modifier = modifier.width(Dimens.Border).background(color))
}

/**
 * Строка внутри панели: иконка, название с пояснением, элемент справа.
 *
 * Вся строка — одна зона нажатия от 52 dp. Последняя строка не рисует
 * разделитель — иначе он удвоился бы с рамкой панели.
 */
@Composable
fun ListRow(
    headline: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    supportingColor: Color = MonoColors.TextTertiary,
    headlineColor: Color = MonoColors.TextPrimary,
    icon: ImageVector? = null,
    iconTint: Color = MonoColors.TextSecondary,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    showChevron: Boolean = false,
    showDivider: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            leading != null -> leading()
            icon != null -> Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) iconTint else MonoColors.TextDisabled,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = headline,
                style = MonoType.Body,
                color = if (enabled) headlineColor else MonoColors.TextDisabled,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MonoType.Caption,
                    color = supportingColor,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke(this)
        if (showChevron) {
            Icon(
                imageVector = MonoIcons.ChevronRight,
                contentDescription = null,
                tint = MonoColors.TextDisabled,
                modifier = Modifier.size(16.dp),
            )
        }
    }
    if (showDivider) MonoDivider(color = MonoColors.OutlineSoft)
}

/**
 * Опознавательный знак записи: квадрат в хайрлайне с первой буквой
 * моноширинным шрифтом или иконкой типа.
 */
@Composable
fun Monogram(
    text: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    icon: ImageVector? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(Dimens.Shape)
            .border(Dimens.Border, MonoColors.Outline, Dimens.Shape),
        contentAlignment = Alignment.Center,
    ) {
        val letter = text.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()
        if (letter != null) {
            Text(text = letter.toString(), style = MonoType.Code, color = MonoColors.TextSecondary)
        } else if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = MonoColors.TextSecondary, modifier = Modifier.size(size * 0.45f))
        }
    }
}

/** Метка рядом с названием: `2FA`, `КОНФЛИКТ`. */
@Composable
fun MonoBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MonoColors.TextTertiary,
    borderColor: Color = MonoColors.Outline,
    uppercase: Boolean = true,
) {
    Text(
        text = if (uppercase) text.uppercase() else text,
        style = if (uppercase) MonoType.Overline else MonoType.CodeSmall,
        color = color,
        maxLines = 1,
        modifier = modifier
            .border(Dimens.Border, borderColor, Dimens.ShapePill)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

/** Тон баннера — тот же язык риска, что и у остальной палитры. */
enum class BannerTone { Info, Warning, Danger, Success }

/**
 * Предупреждение: подложка, цветная полоса в 2 px слева, метка капсом
 * и пояснение. Объясняет последствие и, если можно, предлагает действие.
 */
@Composable
fun InfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    tone: BannerTone = BannerTone.Info,
    action: (@Composable () -> Unit)? = null,
) {
    val accent = when (tone) {
        BannerTone.Info -> MonoColors.TextTertiary
        BannerTone.Warning -> MonoColors.High
        BannerTone.Danger -> MonoColors.Critical
        BannerTone.Success -> MonoColors.Low
    }
    val container = when (tone) {
        BannerTone.Info -> MonoColors.Surface
        BannerTone.Warning -> MonoColors.HighContainer
        BannerTone.Danger -> MonoColors.CriticalContainer
        BannerTone.Success -> MonoColors.LowContainer
    }
    val border = when (tone) {
        BannerTone.Info -> MonoColors.Outline
        BannerTone.Warning -> MonoColors.HighBorder
        BannerTone.Danger -> MonoColors.CriticalBorder
        BannerTone.Success -> MonoColors.LowBorder
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(Dimens.Shape)
            .background(container)
            .border(Dimens.Border, border, Dimens.Shape),
    ) {
        Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(accent))
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (title != null) {
                Text(text = title.uppercase(), style = MonoType.Overline, color = if (tone == BannerTone.Info) MonoColors.TextSecondary else accent)
            }
            Text(text = text, style = MonoType.BodySmall, color = MonoColors.TextSecondary)
            action?.invoke()
        }
    }
}

/**
 * Пустое состояние.
 *
 * Два разных случая: «записей ещё нет» зовёт создать первую, «ничего
 * не найдено» — сбросить фильтры.
 *
 * @param art текстовая графика над заголовком. `null` оставляет минимальное
 * `[ ]` — оно уместно там, где пустота временная, а рисунок читался бы как итог.
 */
@Composable
fun EmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    art: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 30.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (art != null) {
            AsciiGlyph(art = art, color = MonoColors.OutlineStrong, size = 10)
        } else {
            Text(text = "[ ]", style = MonoType.CodeLarge, color = MonoColors.OutlineStrong)
        }
        Text(
            text = title.uppercase(),
            style = MonoType.Title,
            color = MonoColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 20.dp),
        )
        Text(
            text = subtitle,
            style = MonoType.BodySmall,
            color = MonoColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (action != null) {
            Box(modifier = Modifier.padding(top = 22.dp)) { action() }
        }
    }
}
