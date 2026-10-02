package app.monolith.feature.vault

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.data.local.dao.ItemSort
import app.monolith.data.repository.ItemState
import app.monolith.data.sync.SyncStatus
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.ui.components.AsciiArt
import app.monolith.ui.components.ButtonVariant
import app.monolith.ui.components.EmptyState
import app.monolith.ui.components.MonoBadge
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoDivider
import app.monolith.ui.components.MonoFab
import app.monolith.ui.components.MonoIconButton
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.MonoVerticalDivider
import app.monolith.ui.components.Monogram
import app.monolith.ui.components.icon
import app.monolith.ui.components.label
import app.monolith.ui.formatAge
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Хранилище.
 *
 * Сверху сводка (число записей и синхронизация), под ней поиск с сортировкой
 * и лента фильтров. Записи сгруппированы по папкам; правая колонка
 * фиксированной ширины держит шкалу стойкости и возраст пароля на одной
 * вертикали, а кнопка копирования отдаёт пароль, не открывая карточку.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VaultScreen(
    onOpenItem: (String) -> Unit,
    onCreateItem: () -> Unit,
    viewModel: VaultViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MonoColors.Background)
            // Каркас уже вычел нижнюю навигацию, здесь — только клавиатура.
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            MonoTopBar(title = "Хранилище", overline = "MONOLITH / ${state.accountEmail}")

            Summary(
                count = state.shownCount,
                syncAvailable = state.syncAvailable,
                syncStatus = state.syncStatus,
                onSync = viewModel::syncNow,
            )

            SearchRow(
                query = state.filter.query,
                onQueryChange = viewModel::onQueryChange,
                sort = state.filter.sort,
                onSort = viewModel::setSort,
            )

            FilterStrip(
                selectedTypes = state.filter.types,
                selectedStates = state.filter.states,
                onToggleType = viewModel::toggleType,
                onToggleState = viewModel::toggleState,
            )

            when {
                state.emptyBecauseOfFilter -> EmptyState(
                    title = "Ничего не найдено",
                    subtitle = if (state.filter.query.isNotBlank()) {
                        "По запросу «${state.filter.query.trim()}» записей нет"
                    } else {
                        "Под выбранные фильтры не попала ни одна запись"
                    },
                    action = {
                        MonoButton(
                            text = "Сбросить фильтры",
                            onClick = viewModel::resetFilters,
                            variant = ButtonVariant.Secondary,
                            fillWidth = false,
                        )
                    },
                )

                state.isEmpty -> EmptyState(
                    title = "Хранилище пусто",
                    subtitle = "Добавьте первую запись: логин от сайта, карту или защищённую заметку.",
                    art = AsciiArt.MONOLITH,
                    action = { MonoButton(text = "Добавить запись", onClick = onCreateItem, fillWidth = false) },
                )

                else -> LazyColumn(
                    modifier = Modifier.weight(1f),
                    // Запас снизу, чтобы последнюю строку не закрывала кнопка «+».
                    contentPadding = PaddingValues(bottom = 88.dp),
                ) {
                    state.groups.forEach { group ->
                        item(key = "header-${group.name}") {
                            GroupHeader(name = group.name, count = group.items.size)
                        }
                        items(items = group.items, key = { "${group.name}-${it.id}" }) { entry ->
                            ItemRow(
                                item = entry,
                                hasConflict = entry.id in state.conflictedIds,
                                onClick = { onOpenItem(entry.id) },
                                onCopy = { viewModel.copyPassword(entry) },
                            )
                        }
                    }
                    item(key = "end-of-list") {
                        Text(
                            text = "— КОНЕЦ СПИСКА —",
                            style = MonoType.Overline,
                            color = MonoColors.TextDisabled,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !WindowInsets.isImeVisible && !state.isEmpty,
            enter = fadeIn(Dimens.animation()),
            exit = fadeOut(Dimens.animation()),
            modifier = Modifier.align(Alignment.BottomEnd).padding(Dimens.Gutter),
        ) {
            MonoFab(onClick = onCreateItem, contentDescription = "Добавить запись")
        }
    }
}

/** Сводка: число записей и статус синхронизации — две ячейки через хайрлайн. */
@Composable
private fun Summary(count: Int, syncAvailable: Boolean, syncStatus: SyncStatus, onSync: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        SummaryCell(label = "Записей", modifier = Modifier.weight(1f)) {
            Text(text = count.toString(), style = MonoType.Code, color = MonoColors.TextPrimary)
        }
        MonoVerticalDivider(modifier = Modifier.fillMaxHeight())
        SummaryCell(
            label = "Синхронизация",
            modifier = Modifier
                .weight(1.6f)
                .then(if (syncAvailable) Modifier.clickable(onClickLabel = "Синхронизировать", onClick = onSync) else Modifier),
        ) {
            val color = if (syncAvailable) syncStatus.tint() else MonoColors.TextTertiary
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.size(5.dp).background(color, Dimens.ShapePill))
                Text(
                    text = if (syncAvailable) syncStatus.label else "Только на этом устройстве",
                    style = MonoType.CodeSmall,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    MonoDivider()
}

@Composable
private fun SummaryCell(label: String, modifier: Modifier = Modifier, value: @Composable () -> Unit) {
    Column(
        modifier = modifier.padding(horizontal = Dimens.Gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = label.uppercase(), style = MonoType.Overline, color = MonoColors.TextTertiary)
        value()
    }
}

private fun SyncStatus.tint(): Color = when (severity) {
    SyncStatus.Severity.OK -> MonoColors.Low
    SyncStatus.Severity.WARNING -> MonoColors.High
    SyncStatus.Severity.ALERT -> MonoColors.Critical
    SyncStatus.Severity.NEUTRAL -> MonoColors.TextTertiary
}

/**
 * Поиск во всю ширину и ячейка сортировки справа.
 *
 * Поле без собственной рамки: рамку здесь даёт сама полоса, как в первой
 * версии. Клавиатура — без автоисправления, «Поиск» прячет её.
 */
@Composable
private fun SearchRow(query: String, onQueryChange: (String) -> Unit, sort: ItemSort, onSort: (ItemSort) -> Unit) {
    val focusManager = LocalFocusManager.current
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = MonoIcons.Search,
            contentDescription = null,
            tint = MonoColors.TextTertiary,
            modifier = Modifier.padding(start = Dimens.Gutter).size(16.dp),
        )
        Box(modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 15.dp)) {
            if (query.isEmpty()) {
                Text(text = "Поиск: название, логин, сайт, тег", style = MonoType.Body, color = MonoColors.TextDisabled, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MonoType.Body.copy(color = MonoColors.TextPrimary),
                cursorBrush = SolidColor(MonoColors.TextPrimary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            MonoIconButton(icon = MonoIcons.Close, contentDescription = "Очистить поиск", onClick = { onQueryChange("") }, iconSize = 16.dp)
        }
        MonoVerticalDivider(modifier = Modifier.fillMaxHeight(), color = MonoColors.OutlineSoft)
        SortMenu(current = sort, onSelect = onSort)
    }
    MonoDivider(color = MonoColors.OutlineSoft)
}

@Composable
private fun SortMenu(current: ItemSort, onSelect: (ItemSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        MonoIconButton(
            icon = MonoIcons.Sort,
            contentDescription = "Сортировка: ${current.label}",
            onClick = { expanded = true },
            tint = MonoColors.TextPrimary,
            size = 52.dp,
            iconSize = 18.dp,
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MonoColors.Surface,
            shape = Dimens.Shape,
            modifier = Modifier.border(Dimens.Border, MonoColors.Outline, Dimens.Shape),
        ) {
            Text(
                text = "СОРТИРОВКА",
                style = MonoType.Overline,
                color = MonoColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
            ItemSort.entries.forEach { sort ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = sort.label,
                            style = MonoType.BodySmall,
                            color = if (sort == current) MonoColors.TextPrimary else MonoColors.TextSecondary,
                        )
                    },
                    trailingIcon = if (sort == current) {
                        { Text(text = "●", style = MonoType.CodeSmall, color = MonoColors.TextPrimary) }
                    } else {
                        null
                    },
                    onClick = {
                        onSelect(sort)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** Лента фильтров: метка «ФИЛЬТР», дальше ячейки через хайрлайн, выбранные инвертированы. */
@Composable
private fun FilterStrip(
    selectedTypes: Set<ItemType>,
    selectedStates: Set<ItemState>,
    onToggleType: (ItemType) -> Unit,
    onToggleState: (ItemState) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "ФИЛЬТР",
            style = MonoType.Overline,
            color = MonoColors.TextTertiary,
            modifier = Modifier.padding(horizontal = Dimens.Gutter),
        )
        MonoVerticalDivider(modifier = Modifier.fillMaxHeight(), color = MonoColors.OutlineSoft)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()).height(IntrinsicSize.Min)) {
            ItemType.entries.forEach { type ->
                FilterCell(label = type.pluralLabel, selected = type in selectedTypes, onClick = { onToggleType(type) })
            }
            ItemState.entries.forEach { state ->
                FilterCell(label = state.label, selected = state in selectedStates, onClick = { onToggleState(state) })
            }
        }
    }
    MonoDivider()
}

@Composable
private fun FilterCell(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label.uppercase(),
        style = MonoType.Label,
        color = if (selected) MonoColors.OnAccent else MonoColors.TextTertiary,
        modifier = Modifier
            .background(if (selected) MonoColors.Accent else Color.Transparent)
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 15.dp),
    )
    MonoVerticalDivider(modifier = Modifier.fillMaxHeight(), color = MonoColors.OutlineSoft)
}

@Composable
private fun GroupHeader(name: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MonoColors.Surface)
            .padding(horizontal = Dimens.Gutter, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text = name.uppercase(), style = MonoType.Overline, color = MonoColors.TextTertiary)
        Box(modifier = Modifier.weight(1f).height(Dimens.Border).background(MonoColors.OutlineSoft))
        Text(text = count.toString(), style = MonoType.CodeSmall, color = MonoColors.TextTertiary)
    }
    MonoDivider(color = MonoColors.OutlineSoft)
}

/** Строка записи: знак, название с метками, подпись, правая колонка и копирование. */
@Composable
private fun ItemRow(item: Item, hasConflict: Boolean, onClick: () -> Unit, onCopy: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = Dimens.Gutter, end = 2.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Monogram(text = item.title, icon = item.type.icon, size = 34.dp)

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    text = item.title,
                    style = MonoType.TitleSmall,
                    color = MonoColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.isFavorite) Text(text = "★", style = MonoType.CodeSmall, color = MonoColors.TextTertiary)
                if (item.hasTotp) MonoBadge(text = "2FA")
                if (hasConflict) MonoBadge(text = "Конфликт", color = MonoColors.High, borderColor = MonoColors.HighBorder)
            }
            Text(
                text = item.subtitle,
                style = MonoType.CodeSmall,
                color = MonoColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (!item.password.isNullOrEmpty()) {
            Column(
                modifier = Modifier.width(44.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ScoreBar(score = item.strengthScore)
                Text(text = formatAge(item.passwordAgeDays()), style = MonoType.CodeSmall, color = MonoColors.TextTertiary, maxLines = 1)
            }
            MonoIconButton(
                icon = MonoIcons.Copy,
                contentDescription = "Скопировать: ${item.type.secretLabel.lowercase()} ${item.title}",
                onClick = onCopy,
                iconSize = 18.dp,
            )
        }
    }
    MonoDivider(color = MonoColors.OutlineSoft)
}

/** Тонкая шкала доли — стойкость пароля в правой колонке. */
@Composable
private fun ScoreBar(score: Int) {
    Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(MonoColors.Outline)) {
        Box(
            modifier = Modifier
                .fillMaxWidth((score / 100f).coerceIn(0f, 1f))
                .height(2.dp)
                .background(MonoColors.forScore(score)),
        )
    }
}
