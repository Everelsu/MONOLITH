package app.monolith.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Шапка экрана.
 *
 * Одна высота и одна структура на всё приложение: надстрочная метка-путь
 * (`MONOLITH / ХРАНИЛИЩЕ`) и название капсом под ней, справа — действия.
 */
@Composable
fun MonoTopBar(
    title: String,
    modifier: Modifier = Modifier,
    overline: String? = null,
    onBack: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MonoColors.Background)
            // Отступ после фона: чёрная полоса уходит под статус-бар.
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Dimens.TopBarHeight)
                .padding(start = if (onBack != null) 2.dp else Dimens.Gutter + 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                MonoIconButton(icon = MonoIcons.Back, contentDescription = "Назад", onClick = onBack, tint = MonoColors.TextSecondary)
            }
            Column(
                modifier = Modifier.weight(1f).padding(start = if (onBack != null) 2.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (overline != null) {
                    Text(
                        text = overline.uppercase(),
                        style = MonoType.Overline,
                        color = MonoColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = title.uppercase(),
                    style = MonoType.Title,
                    color = MonoColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            actions?.let { Row(verticalAlignment = Alignment.CenterVertically, content = it) }
        }
        MonoDivider()
    }
}

/** Пункт нижней навигации. */
data class BottomBarItem<T>(
    val key: T,
    val label: String,
    val icon: ImageVector,
    val badge: Boolean = false,
)

/**
 * Нижняя навигация.
 *
 * Сетка из равных ячеек через хайрлайн. Выбранная помечена белой полосой
 * в 2 px по верхнему краю и подложкой — не цветом: цвет в этой системе
 * зарезервирован за риском. Единственное исключение — красная метка
 * на вкладке проверки, когда есть что чинить.
 *
 * От прежней версии осталась сетка, ушли глифы `▤ ⌗ ◔ ≡`, которые
 * на разных прошивках рисовались по-разному, и подписи в 8 sp.
 */
@Composable
fun <T> MonoBottomBar(
    items: List<BottomBarItem<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MonoColors.Background)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        MonoDivider()
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            items.forEachIndexed { index, item ->
                if (index > 0) MonoVerticalDivider(modifier = Modifier.fillMaxHeight(), color = MonoColors.OutlineSoft)
                BottomBarCell(
                    item = item,
                    selected = item.key == selected,
                    onClick = { onSelect(item.key) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun <T> BottomBarCell(
    item: BottomBarItem<T>,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content by animateColorAsState(
        if (selected) MonoColors.TextPrimary else MonoColors.TextTertiary,
        Dimens.animation(),
        label = "tab",
    )
    Column(
        modifier = modifier
            .background(if (selected) MonoColors.Surface else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (selected) MonoColors.TextPrimary else Color.Transparent),
        )
        Box(modifier = Modifier.padding(top = 10.dp)) {
            Icon(imageVector = item.icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
            if (item.badge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = (-2).dp)
                        .size(6.dp)
                        .background(MonoColors.Critical, Dimens.ShapePill),
                )
            }
        }
        Text(
            text = item.label.uppercase(),
            style = MonoType.Overline,
            color = content,
            maxLines = 1,
            modifier = Modifier.padding(top = 7.dp, bottom = 11.dp),
        )
    }
}

/**
 * Плавающая кнопка добавления.
 *
 * Квадрат с углом в 2 px вместо круглой FAB: круг был бы единственной
 * окружностью на весь интерфейс.
 */
@Composable
fun MonoFab(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(54.dp)
            .background(MonoColors.Accent, Dimens.Shape)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = MonoIcons.Plus, contentDescription = contentDescription, tint = MonoColors.OnAccent, modifier = Modifier.size(24.dp))
    }
}
