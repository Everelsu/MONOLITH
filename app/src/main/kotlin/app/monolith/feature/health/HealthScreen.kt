package app.monolith.feature.health

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.domain.model.HealthIssue
import app.monolith.domain.model.HealthIssueKind
import app.monolith.domain.model.Item
import app.monolith.domain.model.StrengthBucket
import app.monolith.domain.model.VaultHealth
import app.monolith.ui.components.AsciiArt
import app.monolith.ui.components.BannerTone
import app.monolith.ui.components.EmptyState
import app.monolith.ui.components.InfoBanner
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoDivider
import app.monolith.ui.components.MonoTextButton
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.MonoVerticalDivider
import app.monolith.ui.components.Monogram
import app.monolith.ui.components.SectionHeader
import app.monolith.ui.components.icon
import app.monolith.ui.formatDateTime
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Проверка паролей.
 *
 * Единственный экран, где цвета много, — и это не украшение: по красной
 * полосе слева от проблемы видно, что чинить, ещё до чтения текста. Каждая
 * проблема раскрывается в список конкретных записей с кнопкой «Сменить».
 */
@Composable
fun HealthScreen(
    onFixItem: (String) -> Unit,
    onOpenItem: (String) -> Unit,
    viewModel: HealthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val health = state.health

    Column(modifier = Modifier.fillMaxSize().background(MonoColors.Background)) {
        MonoTopBar(title = "Проверка паролей", overline = "MONOLITH / Проверка")
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            health.duressAt?.let { timestamp ->
                InfoBanner(
                    tone = BannerTone.Danger,
                    title = "Тревожный вход",
                    text = "Вход по тревожному паролю: ${formatDateTime(timestamp)}. " +
                        "Если это были не вы, смените оба пароля в настройках.",
                    action = {
                        MonoTextButton(text = "Понятно", onClick = viewModel::acknowledgeDuress, outlined = true)
                    },
                    modifier = Modifier.padding(Dimens.Gutter),
                )
            }

            if (health.totalItems == 0) {
                EmptyState(
                    title = "Считать пока нечего",
                    subtitle = "Когда в хранилище появятся пароли, здесь будет видно, какие из них слабые, повторяются или утекли.",
                    art = AsciiArt.SHIELD,
                )
                return@Column
            }

            ScoreHeader(health)
            StatCells(health)

            Column(
                modifier = Modifier.padding(horizontal = Dimens.Gutter, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionHeader(
                    title = "Что исправить",
                    index = 1,
                    trailingText = health.issues.sumOf { it.count }.toString(),
                    trailingColor = if (health.issues.isEmpty()) MonoColors.TextTertiary else MonoColors.forLevel(health.issues.first().kind.level),
                )
                if (health.issues.isEmpty()) {
                    InfoBanner(tone = BannerTone.Success, title = "Замечаний нет", text = "Пароли уникальны, стойки и не попадались в утечках.")
                } else {
                    MonoCard {
                        health.issues.forEachIndexed { index, issue ->
                            IssueRow(
                                issue = issue,
                                items = issue.itemIds.mapNotNull(state.items::get),
                                onFix = onFixItem,
                                onOpen = onOpenItem,
                            )
                            if (index != health.issues.lastIndex) MonoDivider()
                        }
                    }
                }

                SectionHeader(title = "Распределение стойкости", index = 2)
                Distribution(buckets = health.buckets)
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

/** Счёт: кольцо, крупная цифра цвета риска и вердикт. */
@Composable
private fun ScoreHeader(health: VaultHealth) {
    val color = MonoColors.forScore(health.score)
    val progress by animateFloatAsState(health.score / 100f, Dimens.animation(), label = "score")
    Row(
        modifier = Modifier.padding(horizontal = Dimens.Gutter, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Canvas(modifier = Modifier.size(84.dp)) {
            val stroke = 3.dp.toPx()
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(stroke / 2, stroke / 2)
            drawArc(MonoColors.Outline, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            drawArc(color, -90f, 360f * progress, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "ОЦЕНКА ХРАНИЛИЩА", style = MonoType.Overline, color = MonoColors.TextTertiary)
            Text(text = health.score.toString(), style = MonoType.Display, color = color)
            Text(text = "из 100 · ${health.verdict}", style = MonoType.BodySmall, color = MonoColors.TextSecondary)
        }
    }
    MonoDivider()
}

/** Ячейки статистики через хайрлайн: ноль — серым, остальное — цветом риска. */
@Composable
private fun StatCells(health: VaultHealth) {
    val cells = listOf(
        Triple("Записей", health.totalItems, MonoColors.TextPrimary),
        Triple("Утечки", health.count(HealthIssueKind.LEAKED), MonoColors.Critical),
        Triple("Повторы", health.count(HealthIssueKind.REUSED), MonoColors.Critical),
        Triple("Старые", health.count(HealthIssueKind.STALE), MonoColors.Medium),
    )
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        cells.forEachIndexed { index, (label, value, color) ->
            if (index > 0) MonoVerticalDivider(modifier = Modifier.fillMaxHeight())
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = label.uppercase(), style = MonoType.Overline, color = MonoColors.TextTertiary, maxLines = 1)
                Text(
                    text = value.toString(),
                    style = MonoType.Code,
                    color = if (index > 0 && value == 0) MonoColors.TextTertiary else color,
                )
            }
        }
    }
    MonoDivider()
}

private fun VaultHealth.count(kind: HealthIssueKind): Int = issue(kind)?.count ?: 0

@Composable
private fun IssueRow(
    issue: HealthIssue,
    items: List<Item>,
    onFix: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    var expanded by rememberSaveable(issue.kind) { mutableStateOf(false) }
    val color = MonoColors.forLevel(issue.kind.level)

    Column(modifier = Modifier.animateContentSize(Dimens.animation())) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clickable(onClickLabel = if (expanded) "Свернуть" else "Показать записи") { expanded = !expanded },
        ) {
            Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(color))
            Row(
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = issue.kind.title, style = MonoType.TitleSmall, color = MonoColors.TextPrimary)
                    Text(text = issue.kind.subtitle, style = MonoType.Caption, color = MonoColors.TextTertiary)
                }
                Text(text = issue.count.toString(), style = MonoType.Code, color = color)
                Icon(
                    imageVector = if (expanded) MonoIcons.ChevronDown else MonoIcons.ChevronRight,
                    contentDescription = null,
                    tint = MonoColors.TextTertiary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (expanded) {
            items.forEach { item ->
                MonoDivider(color = MonoColors.OutlineSoft)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MonoColors.Background)
                        .clickable { onOpen(item.id) }
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Monogram(text = item.title, icon = item.type.icon, size = 30.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = item.title, style = MonoType.Body, color = MonoColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(text = item.subtitle, style = MonoType.CodeSmall, color = MonoColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MonoTextButton(text = "Сменить", onClick = { onFix(item.id) }, outlined = true)
                }
            }
        }
    }
}

/** Распределение по уровням стойкости: полоса на уровень, цвет — уровень. */
@Composable
private fun Distribution(buckets: List<StrengthBucket>) {
    val max = (buckets.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
    MonoCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            buckets.sortedByDescending { it.level.ordinal }.forEach { bucket ->
                val fraction by animateFloatAsState(bucket.count / max.toFloat(), Dimens.animation(), label = "bucket")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = bucket.level.label.uppercase(),
                        style = MonoType.Overline,
                        color = MonoColors.TextTertiary,
                        modifier = Modifier.width(80.dp),
                    )
                    Box(modifier = Modifier.weight(1f).height(6.dp).background(MonoColors.Outline)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(6.dp)
                                .background(if (bucket.count == 0) Color.Transparent else MonoColors.forLevel(bucket.level)),
                        )
                    }
                    Text(text = bucket.count.toString(), style = MonoType.CodeSmall, color = MonoColors.TextPrimary, modifier = Modifier.width(24.dp))
                }
            }
        }
    }
}
