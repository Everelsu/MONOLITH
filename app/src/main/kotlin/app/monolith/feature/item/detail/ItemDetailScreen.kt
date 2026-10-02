package app.monolith.feature.item.detail

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.PasswordHistoryEntry
import app.monolith.domain.usecase.TotpCode
import app.monolith.ui.components.BannerTone
import app.monolith.ui.components.ButtonVariant
import app.monolith.ui.components.InfoBanner
import app.monolith.ui.components.MonoBadge
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoDialog
import app.monolith.ui.components.MonoDivider
import app.monolith.ui.components.MonoIconButton
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.Monogram
import app.monolith.ui.components.SectionHeader
import app.monolith.ui.components.StrengthMeter
import app.monolith.ui.components.icon
import app.monolith.ui.formatAge
import app.monolith.ui.formatDate
import app.monolith.ui.formatDateTime
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.plural
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType
import app.monolith.domain.usecase.CalculateVaultHealth

/** Карточка записи: все поля, код 2FA, оценка пароля и его история. */
@Composable
fun ItemDetailScreen(
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    viewModel: ItemDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val closed by viewModel.closed.collectAsStateWithLifecycle()
    var revealed by rememberSaveable { mutableStateOf(false) }
    // Свернули приложение — пароль снова за точками. Иначе после возврата
    // (или в руках того, кто взял телефон) он оставался бы открытым.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { revealed = false }
    val uriHandler = LocalUriHandler.current

    // Одно условие на оба повода закрыться: иначе удаление (запись стала
    // надгробием и экран сам её закрыл) срабатывало дважды и выбивало из стека
    // ещё и список.
    val shouldClose = closed || state.gone
    LaunchedEffect(shouldClose) {
        if (shouldClose) onBack()
    }

    val item = state.item

    if (state.confirmDelete) {
        MonoDialog(
            title = "Удалить запись?",
            text = "Запись переместится в корзину. Там её можно восстановить в течение 30 дней.",
            confirmLabel = "В корзину",
            danger = true,
            onConfirm = viewModel::confirmDeletion,
            onDismiss = viewModel::dismissDelete,
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(MonoColors.Background)) {
        MonoTopBar(
            title = "Запись",
            overline = "Хранилище / ${item?.type?.label.orEmpty()}",
            onBack = onBack,
            actions = {
                if (item != null) {
                    MonoIconButton(
                        icon = MonoIcons.Star,
                        contentDescription = if (item.isFavorite) "Убрать из избранного" else "В избранное",
                        onClick = viewModel::toggleFavorite,
                        tint = if (item.isFavorite) MonoColors.TextPrimary else MonoColors.TextTertiary,
                    )
                    MonoIconButton(
                        icon = MonoIcons.Edit,
                        contentDescription = "Изменить",
                        onClick = { onEdit(item.id) },
                        tint = MonoColors.TextPrimary,
                    )
                }
            },
        )
        if (item == null) return@Column

        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ItemHeader(item)

        state.totp?.let { code ->
            TotpCard(code = code, onCopy = { viewModel.copy(code.code, "Код 2FA") })
        }

        Column(
            modifier = Modifier.padding(horizontal = Dimens.Gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Номера секций считаются на месте: у записи без пароля нет
            // секции стойкости, без тегов — тегов, и жёсткие номера давали бы дыры.
            var section = 0

            SectionHeader(title = "Поля", index = ++section)
            FieldsCard(
                item = item,
                revealed = revealed,
                onToggleReveal = { revealed = !revealed },
                onCopy = viewModel::copy,
                onOpenUrl = { url -> runCatching { uriHandler.openUri(url.withScheme()) } },
            )

            state.strength?.let { strength ->
                SectionHeader(
                    title = "Стойкость",
                    index = ++section,
                    trailingText = "${strength.score}/100",
                    trailingColor = MonoColors.forScore(strength.score),
                )
                MonoCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StrengthMeter(score = strength.score)
                        Text(
                            text = "Подбор займёт: ${strength.crackTime}",
                            style = MonoType.CodeSmall,
                            color = MonoColors.TextTertiary,
                        )
                        strength.notes.forEach { note ->
                            Text(text = "— $note", style = MonoType.BodySmall, color = MonoColors.TextSecondary)
                        }
                    }
                }
                if (state.reuseCount > 0) {
                    InfoBanner(
                        tone = BannerTone.Danger,
                        title = "Пароль повторяется",
                        text = "Этот же пароль стоит ещё в ${state.reuseCount} " +
                            plural(state.reuseCount, "записи", "записях", "записях") +
                            ". Если утечёт один сервис, откроются все.",
                        action = { ChangePasswordLink { onEdit(item.id) } },
                    )
                }
                val age = item.passwordAgeDays()
                if (age >= CalculateVaultHealth.STALE_DAYS) {
                    InfoBanner(
                        tone = BannerTone.Warning,
                        title = "Пароль давно не менялся",
                        text = "Последняя смена — ${formatAge(age)} назад.",
                        action = { ChangePasswordLink { onEdit(item.id) } },
                    )
                }
            }

            if (item.tags.isNotEmpty()) {
                SectionHeader(title = "Теги", index = ++section)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.tags.forEach { tag ->
                        MonoBadge(text = "#${tag.name}", color = MonoColors.TextPrimary, uppercase = false)
                    }
                }
            }

            if (state.history.isNotEmpty()) {
                SectionHeader(title = "История паролей", index = ++section, trailingText = state.history.size.toString())
                MonoCard {
                    state.history.forEachIndexed { index, entry ->
                        HistoryRow(
                            entry = entry,
                            onCopy = { viewModel.copy(entry.password, "Прежний пароль") },
                            onRestore = { viewModel.restorePassword(entry) },
                        )
                        if (index != state.history.lastIndex) MonoDivider(color = MonoColors.OutlineSoft)
                    }
                }
            }

            Text(
                text = "СОЗДАНА ${formatDate(item.createdAt).uppercase()} · ИЗМЕНЕНА ${formatDateTime(item.updatedAt).uppercase()}",
                style = MonoType.Overline,
                color = MonoColors.TextTertiary,
                modifier = Modifier.padding(vertical = 8.dp),
            )

            MonoButton(text = "Изменить запись", onClick = { onEdit(item.id) })
            MonoButton(text = "В корзину", onClick = viewModel::askDelete, variant = ButtonVariant.Danger)
            Spacer(modifier = Modifier.height(24.dp))
        }
        }
    }
}

@Composable
private fun ChangePasswordLink(onClick: () -> Unit) {
    Text(
        text = "СМЕНИТЬ ПАРОЛЬ →",
        style = MonoType.Label,
        color = MonoColors.TextPrimary,
        modifier = Modifier.padding(top = 4.dp).clickable(onClick = onClick).padding(vertical = 6.dp),
    )
}

/** Шапка записи: знак, название капсом, сайт и тип в рамке. */
@Composable
private fun ItemHeader(item: Item) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Gutter, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Monogram(text = item.title, icon = item.type.icon, size = 44.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(
                text = item.title.uppercase(),
                style = MonoType.Headline.copy(fontSize = MonoType.Title.fontSize * 1.25f),
                color = MonoColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            item.url?.takeIf(String::isNotBlank)?.let {
                Text(text = it, style = MonoType.CodeSmall, color = MonoColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        MonoBadge(text = item.type.label)
    }
    MonoDivider()
}

/**
 * Живой код 2FA с кольцом остатка.
 *
 * Кольцо — единственная окружность в приложении, и она заслужена: секунды
 * до смены кода лучше всего читаются убывающей дугой. В последние пять
 * секунд дуга краснеет.
 */
@Composable
private fun TotpCard(code: TotpCode, onCopy: () -> Unit) {
    val urgent = code.secondsRemaining <= 5
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MonoColors.Surface)
            .clickable(onClickLabel = "Скопировать код", onClick = onCopy)
            .padding(start = Dimens.Gutter, end = 4.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .drawBehind {
                    val stroke = 2.dp.toPx()
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    val topLeft = Offset(stroke / 2, stroke / 2)
                    drawArc(MonoColors.Outline, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                    drawArc(
                        color = if (urgent) MonoColors.Critical else MonoColors.TextPrimary,
                        startAngle = -90f,
                        sweepAngle = 360f * (1f - code.progress),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Butt),
                    )
                },
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "КОД 2FA · TOTP", style = MonoType.Overline, color = MonoColors.TextTertiary)
            Text(text = code.formatted, style = MonoType.CodeLarge, color = MonoColors.TextPrimary)
        }
        Text(
            text = "${code.secondsRemaining}с",
            style = MonoType.CodeSmall,
            color = if (urgent) MonoColors.Critical else MonoColors.TextTertiary,
        )
        MonoIconButton(icon = MonoIcons.Copy, contentDescription = "Скопировать код", onClick = onCopy, iconSize = 18.dp)
    }
    MonoDivider()
}

/**
 * Поля записи таблицей «метка — значение».
 *
 * Метка занимает фиксированную колонку, поэтому значения выстраиваются
 * по вертикали и блок читается как таблица, а не как список подписей.
 */
@Composable
private fun FieldsCard(
    item: Item,
    revealed: Boolean,
    onToggleReveal: () -> Unit,
    onCopy: (String, String) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val fields = buildList {
        item.username?.takeIf(String::isNotBlank)?.let { add(Field(item.type.principalLabel, it)) }
        item.password?.takeIf(String::isNotBlank)?.let { add(Field(item.type.secretLabel, it, secret = item.type != ItemType.NOTE)) }
        item.url?.takeIf(String::isNotBlank)?.let { add(Field("Сайт", it, url = true)) }
        item.customFields.forEach { add(Field(it.label, it.value, secret = it.secret)) }
        item.note?.takeIf(String::isNotBlank)?.let { add(Field("Заметка", it, multiline = true)) }
    }
    if (fields.isEmpty()) return

    MonoCard {
        fields.forEachIndexed { index, field ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = if (field.multiline) Alignment.Top else Alignment.CenterVertically,
            ) {
                Text(
                    text = field.label.uppercase(),
                    style = MonoType.Overline,
                    color = MonoColors.TextTertiary,
                    maxLines = 2,
                    modifier = Modifier.width(84.dp).padding(top = if (field.multiline) 12.dp else 0.dp),
                )
                Text(
                    text = if (field.secret && !revealed) "•".repeat(minOf(field.value.length, 14)) else field.value,
                    style = if (field.multiline) MonoType.BodySmall else MonoType.Code,
                    color = MonoColors.TextPrimary,
                    maxLines = if (field.multiline) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                )
                if (field.secret) {
                    MonoIconButton(
                        icon = if (revealed) MonoIcons.EyeOff else MonoIcons.Eye,
                        contentDescription = if (revealed) "Скрыть" else "Показать",
                        onClick = onToggleReveal,
                        iconSize = 18.dp,
                    )
                }
                if (field.url) {
                    MonoIconButton(icon = MonoIcons.External, contentDescription = "Открыть сайт", onClick = { onOpenUrl(field.value) }, iconSize = 18.dp)
                }
                MonoIconButton(
                    icon = MonoIcons.Copy,
                    contentDescription = "Скопировать: ${field.label.lowercase()}",
                    onClick = { onCopy(field.value, field.label) },
                    iconSize = 18.dp,
                )
            }
            if (index != fields.lastIndex) MonoDivider(color = MonoColors.OutlineSoft)
        }
    }
}

private data class Field(
    val label: String,
    val value: String,
    val secret: Boolean = false,
    val url: Boolean = false,
    val multiline: Boolean = false,
)

@Composable
private fun HistoryRow(entry: PasswordHistoryEntry, onCopy: () -> Unit, onRestore: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = "•".repeat(10), style = MonoType.Code, color = MonoColors.TextSecondary, modifier = Modifier.weight(1f))
        Text(text = formatDate(entry.changedAt), style = MonoType.CodeSmall, color = MonoColors.TextTertiary)
        MonoBadge(text = entry.reason.label)
        MonoIconButton(icon = MonoIcons.Copy, contentDescription = "Скопировать прежний пароль", onClick = onCopy, iconSize = 18.dp)
        MonoIconButton(icon = MonoIcons.Restore, contentDescription = "Вернуть этот пароль", onClick = onRestore, iconSize = 18.dp)
    }
}

/** Ссылка без схемы открывается как https — так её и вводят: «github.com». */
private fun String.withScheme(): String =
    if (contains("://")) this else "https://$this"
