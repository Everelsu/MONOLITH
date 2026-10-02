package app.monolith.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType
import kotlinx.coroutines.delay

/**
 * Диалог: панель в рамке — полоса с заголовком, пояснение, одно решение.
 *
 * Своя разметка вместо `AlertDialog`: у того скругления в 28 dp и тень,
 * которые в этой сетке смотрелись бы чужеродно. Подтверждающее действие
 * подписано тем, что произойдёт («УДАЛИТЬ», «СМЕНИТЬ»), а не безликим «ОК».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonoDialog(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
    danger: Boolean = false,
    confirmEnabled: Boolean = true,
    /** `null` — одна кнопка: диалог выбора, где выбор применяется сразу. */
    dismissLabel: String? = "Отмена",
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Dimens.Shape)
                .background(MonoColors.Surface)
                .border(Dimens.Border, if (danger) MonoColors.CriticalBorder else MonoColors.Outline, Dimens.Shape),
        ) {
            Text(
                text = title.uppercase(),
                style = MonoType.Title,
                color = MonoColors.TextPrimary,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 20.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (text != null) {
                    Text(text = text, style = MonoType.BodySmall, color = MonoColors.TextSecondary)
                }
                content?.invoke(this)
            }
            MonoDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                if (dismissLabel != null) MonoTextButton(text = dismissLabel, onClick = onDismiss, color = MonoColors.TextTertiary)
                MonoTextButton(
                    text = confirmLabel,
                    onClick = { if (confirmEnabled) onConfirm() },
                    color = when {
                        !confirmEnabled -> MonoColors.TextDisabled
                        danger -> MonoColors.Critical
                        else -> MonoColors.TextPrimary
                    },
                )
            }
        }
    }
}

/**
 * Фокус на поле сразу после появления.
 *
 * Диалог с полем ввода, в котором надо сначала попасть пальцем в поле, —
 * лишнее касание каждый раз. Небольшая задержка нужна окну диалога, чтобы
 * успеть получить фокус, иначе клавиатура не поднимется.
 */
@Composable
fun rememberAutoFocus(enabled: Boolean = true): FocusRequester {
    val requester = remember { FocusRequester() }
    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        delay(AUTO_FOCUS_DELAY_MILLIS)
        runCatching { requester.requestFocus() }
    }
    return requester
}

private const val AUTO_FOCUS_DELAY_MILLIS = 120L
