package app.monolith.feature.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.ui.components.AsciiArt
import app.monolith.ui.components.EmptyState
import app.monolith.ui.components.ListRow
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoDialog
import app.monolith.ui.components.MonoIconButton
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.Monogram
import app.monolith.ui.components.icon
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.plural
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/** Корзина: вернуть запись или удалить навсегда. */
@Composable
fun TrashScreen(
    onBack: () -> Unit,
    viewModel: TrashViewModel = hiltViewModel(),
) {
    val trash by viewModel.trash.collectAsStateWithLifecycle()
    val pending by viewModel.pendingPurge.collectAsStateWithLifecycle()

    pending?.let { item ->
        MonoDialog(
            title = "Удалить навсегда?",
            text = "«${item.title}» исчезнет без возможности восстановления.",
            confirmLabel = "Удалить",
            danger = true,
            onConfirm = viewModel::confirmPurge,
            onDismiss = viewModel::dismissPurge,
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(MonoColors.Background)) {
        MonoTopBar(title = "Корзина", overline = "Настройки / Корзина", onBack = onBack)
        val list = trash ?: return@Column
        if (list.isEmpty()) {
            EmptyState(
                title = "Корзина пуста",
                subtitle = "Удалённые записи хранятся здесь 30 дней, потом исчезают сами.",
                art = AsciiArt.TRASH,
            )
            return@Column
        }

        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.Gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MonoCard(title = "Удалённые записи", trailing = list.size.toString()) {
                list.forEachIndexed { index, item ->
                    val days = viewModel.daysLeft(item)
                    ListRow(
                        headline = item.title,
                        supporting = "Удалится через $days ${plural(days, "день", "дня", "дней")}",
                        supportingColor = if (days <= 3) MonoColors.High else MonoColors.TextTertiary,
                        leading = { Monogram(text = item.title, icon = item.type.icon, size = 32.dp) },
                        showDivider = index != list.lastIndex,
                        trailing = {
                            MonoIconButton(
                                icon = MonoIcons.Restore,
                                contentDescription = "Восстановить",
                                onClick = { viewModel.restore(item) },
                                tint = MonoColors.TextPrimary,
                            )
                            MonoIconButton(
                                icon = MonoIcons.Trash,
                                contentDescription = "Удалить навсегда",
                                onClick = { viewModel.askPurge(item) },
                                tint = MonoColors.Critical,
                            )
                        },
                    )
                }
            }
            Text(
                text = "Записи удаляются окончательно через 30 дней после перемещения в корзину.",
                style = MonoType.Caption,
                color = MonoColors.TextTertiary,
            )
        }
    }
}
