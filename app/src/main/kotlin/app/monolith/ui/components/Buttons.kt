package app.monolith.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Вид кнопки. Цвет здесь не про красоту, а про последствия нажатия.
 *
 * * [Primary] — белая заливка и стрелка `↗`: то действие, ради которого
 *   экран открыт. Одна на экран.
 * * [Secondary] — в рамке, рядом с главной.
 * * [Danger] — красный текст в красной рамке: необратимое.
 * * [Ghost] — без рамки: «Пропустить», «Забыли пароль?».
 */
enum class ButtonVariant { Primary, Secondary, Danger, Ghost }

@Composable
fun MonoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    fillWidth: Boolean = true,
) {
    val active = enabled && !loading
    val container = when {
        variant == ButtonVariant.Primary && enabled -> MonoColors.Accent
        variant == ButtonVariant.Primary -> MonoColors.SurfaceRaised
        else -> Color.Transparent
    }
    val content = when {
        !enabled -> MonoColors.TextDisabled
        variant == ButtonVariant.Primary -> MonoColors.OnAccent
        variant == ButtonVariant.Danger -> MonoColors.Critical
        variant == ButtonVariant.Ghost -> MonoColors.TextSecondary
        else -> MonoColors.TextPrimary
    }
    val border = when (variant) {
        ButtonVariant.Secondary -> MonoColors.Outline
        ButtonVariant.Danger -> MonoColors.CriticalBorder
        else -> Color.Transparent
    }

    Row(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .defaultMinSize(minHeight = if (variant == ButtonVariant.Ghost) Dimens.TouchTarget else Dimens.ControlHeight)
            .clip(Dimens.Shape)
            .background(container)
            .border(Dimens.Border, border, Dimens.Shape)
            .clickable(enabled = active, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            loading -> CircularProgressIndicator(modifier = Modifier.size(14.dp), color = content, strokeWidth = 1.5.dp)
            icon != null && variant != ButtonVariant.Primary ->
                Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
        }
        Text(text = text.uppercase(), style = MonoType.Button, color = content, textAlign = TextAlign.Center)
        // Стрелка отмечает главное действие экрана — только его.
        if (variant == ButtonVariant.Primary && !loading) {
            Text(text = "↗", style = MonoType.Code, color = content)
        }
    }
}

/**
 * Квадратная кнопка-иконка в зоне нажатия 48 dp.
 *
 * [filled] рисует ячейку в рамке — так стоят кнопки рядом с полем
 * или главной кнопкой. [contentDescription] обязателен для TalkBack.
 */
@Composable
fun MonoIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MonoColors.TextSecondary,
    enabled: Boolean = true,
    size: Dp = Dimens.TouchTarget,
    iconSize: Dp = 20.dp,
    filled: Boolean = false,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(Dimens.Shape)
            .then(
                if (filled) {
                    Modifier
                        .background(MonoColors.Surface)
                        .border(Dimens.Border, MonoColors.Outline, Dimens.Shape)
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else MonoColors.TextDisabled,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Текстовое действие капсом: «СОХРАНИТЬ», «ИЗМЕНИТЬ ПАРОЛЬ →».
 *
 * [outlined] обводит его рамкой — так выглядят действия внутри строки,
 * которые не должны перетягивать внимание белой заливкой.
 */
@Composable
fun MonoTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MonoColors.TextPrimary,
    icon: ImageVector? = null,
    outlined: Boolean = false,
) {
    Box(
        modifier = modifier.defaultMinSize(minHeight = Dimens.TouchTarget),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(Dimens.Shape)
                .border(Dimens.Border, if (outlined) MonoColors.Outline else Color.Transparent, Dimens.Shape)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            }
            Text(text = text.uppercase(), style = MonoType.Label, color = color)
        }
    }
}
