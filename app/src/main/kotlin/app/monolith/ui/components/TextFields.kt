package app.monolith.ui.components

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Что вводится в поле.
 *
 * От этого зависят тип клавиатуры, автоисправление и заглавная буква.
 * Раньше у всех полей была обычная текстовая клавиатура: она запоминала
 * пароли в подсказках, исправляла логины и ставила заглавную в email.
 */
enum class FieldKind {
    /** Обычный текст: название, заметка. Автоисправление и заглавная буква. */
    Text,

    /** Логин, номер, всё, что сверяется посимвольно. Без автоисправления. */
    Plain,

    Email,
    Url,
    Number,

    /** Мастер-пароль: скрыт, клавиатура не учится и не подсказывает. */
    Password,

    /** Пароль внутри записи: тот же режим клавиатуры, моноширинный шрифт. */
    Secret,

    Search,
}

/**
 * Поле ввода — маленькая панель.
 *
 * Сверху полоса заголовка с подписью капсом (и, если нужно, припиской справа:
 * счётчиком попыток, битами), под ней само поле, снизу — строка ошибки
 * на красной подложке или подсказка. Рамка светлеет при фокусе и краснеет
 * при ошибке. Ровно так выглядела панель мастер-пароля на экране блокировки,
 * теперь так выглядят все поля.
 *
 * @param onImeAction что делать по кнопке действия клавиатуры. Если не задано,
 * «Далее» переводит фокус на следующее поле, «Готово» прячет клавиатуру.
 */
@Composable
fun MonoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    supportingText: String? = null,
    isError: Boolean = false,
    kind: FieldKind = FieldKind.Text,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    labelTrailing: String? = null,
    labelTrailingColor: Color = MonoColors.TextTertiary,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hidable = kind == FieldKind.Password || kind == FieldKind.Secret
    var revealed by rememberSaveable { mutableStateOf(false) }
    // Свернули приложение — значение снова за точками.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { revealed = false }

    val borderColor = when {
        isError -> MonoColors.CriticalBorder
        focused -> MonoColors.OutlineStrong
        else -> MonoColors.Outline
    }
    val textStyle = when (kind) {
        FieldKind.Password, FieldKind.Secret, FieldKind.Plain, FieldKind.Number, FieldKind.Email, FieldKind.Url ->
            MonoType.Code.copy(color = MonoColors.TextPrimary)
        else -> MonoType.Body.copy(color = MonoColors.TextPrimary)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Dimens.Shape)
            .background(MonoColors.Surface)
            .border(Dimens.Border, borderColor, Dimens.Shape),
    ) {
        if (label != null) {
            PanelHeader(title = label, trailing = labelTrailing, trailingColor = labelTrailingColor)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            minLines = minLines,
            textStyle = textStyle,
            cursorBrush = SolidColor(MonoColors.TextPrimary),
            interactionSource = interaction,
            visualTransformation = if (hidable && !revealed) {
                PasswordVisualTransformation('•')
            } else {
                VisualTransformation.None
            },
            keyboardOptions = keyboardOptionsFor(kind, imeAction),
            keyboardActions = KeyboardActions(
                onAny = { onImeAction?.invoke() ?: defaultKeyboardAction(imeAction) },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            decorationBox = { innerField ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = Dimens.ControlHeight)
                        .padding(start = 14.dp, end = if (hidable || trailing != null) 2.dp else 14.dp),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (leadingIcon != null) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = MonoColors.TextTertiary,
                            modifier = Modifier
                                .padding(top = if (singleLine) 0.dp else 15.dp)
                                .size(18.dp),
                        )
                    }
                    Box(modifier = Modifier.weight(1f).padding(vertical = 14.dp)) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(
                                text = placeholder,
                                style = textStyle.copy(color = MonoColors.TextDisabled),
                                maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                            )
                        }
                        innerField()
                    }
                    if (hidable) {
                        MonoIconButton(
                            icon = if (revealed) MonoIcons.EyeOff else MonoIcons.Eye,
                            contentDescription = if (revealed) "Скрыть пароль" else "Показать пароль",
                            onClick = { revealed = !revealed },
                            size = 44.dp,
                            iconSize = 18.dp,
                        )
                    }
                    trailing?.invoke()
                }
            },
        )
        if (supportingText != null) {
            MonoDivider(color = if (isError) MonoColors.CriticalBorder else MonoColors.OutlineSoft)
            Text(
                text = supportingText,
                style = MonoType.Caption,
                color = if (isError) MonoColors.Critical else MonoColors.TextTertiary,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isError) MonoColors.CriticalContainer else MonoColors.Background)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
    }
}

private fun keyboardOptionsFor(kind: FieldKind, imeAction: ImeAction): KeyboardOptions = when (kind) {
    FieldKind.Text -> KeyboardOptions(
        capitalization = KeyboardCapitalization.Sentences,
        keyboardType = KeyboardType.Text,
        imeAction = imeAction,
    )

    FieldKind.Plain -> KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Text,
        imeAction = imeAction,
    )

    FieldKind.Email -> KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Email,
        imeAction = imeAction,
    )

    FieldKind.Url -> KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Uri,
        imeAction = imeAction,
    )

    FieldKind.Number -> KeyboardOptions(
        keyboardType = KeyboardType.Number,
        imeAction = imeAction,
    )

    // Тип Password — это не только точки вместо символов: клавиатура
    // перестаёт запоминать введённое и подсказывать его в других приложениях.
    FieldKind.Password, FieldKind.Secret -> KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Password,
        imeAction = imeAction,
    )

    FieldKind.Search -> KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Text,
        imeAction = ImeAction.Search,
    )
}
