package app.monolith.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Размеры дизайн-системы.
 *
 * Значения не «примерно из макета», а ровно те: скругление 2 px, границы
 * 1 px, шапка 52 dp, никаких теней. Собраны в одном месте, чтобы экран
 * не начал жить своей жизнью. Зона нажатия при этом — честные 48 dp:
 * строгость сетки не повод промахиваться пальцем.
 */
object Dimens {
    /** Поля контента по горизонтали. */
    val Gutter = 14.dp

    /** Минимальная зона нажатия. */
    val TouchTarget = 48.dp

    /** Высота кнопок и полей ввода. */
    val ControlHeight = 50.dp

    /** Высота шапки — одинаковая на всех экранах. */
    val TopBarHeight = 52.dp

    /** Толщина всех границ. */
    val Border = 1.dp

    /** Скругление. Одно на всё приложение, включая кнопки и поля. */
    val Radius = 2.dp

    val Shape = RoundedCornerShape(Radius)

    /** Синонимы на случай, если где-то нужен «маленький» или «большой» — он тот же. */
    val ShapeSmall = Shape
    val ShapeLarge = Shape

    /** Полосы-индикаторы и точки: скругление в 1 px, чтобы край не рябил. */
    val ShapePill = RoundedCornerShape(1.dp)

    /** Длительность анимаций. */
    const val DurationMillis = 180

    /** `easeOutCubic`: затухание без пружин. */
    val Easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

    fun <T> animation() = tween<T>(durationMillis = DurationMillis, easing = Easing)
}

private val ColorScheme = darkColorScheme(
    primary = MonoColors.Accent,
    onPrimary = MonoColors.OnAccent,
    primaryContainer = MonoColors.SurfaceRaised,
    onPrimaryContainer = MonoColors.TextPrimary,
    secondary = MonoColors.TextSecondary,
    onSecondary = MonoColors.Background,
    secondaryContainer = MonoColors.SurfacePressed,
    onSecondaryContainer = MonoColors.TextPrimary,
    background = MonoColors.Background,
    onBackground = MonoColors.TextPrimary,
    surface = MonoColors.Background,
    onSurface = MonoColors.TextPrimary,
    surfaceVariant = MonoColors.SurfaceRaised,
    onSurfaceVariant = MonoColors.TextSecondary,
    surfaceContainerLowest = MonoColors.Background,
    surfaceContainerLow = MonoColors.Surface,
    surfaceContainer = MonoColors.Surface,
    surfaceContainerHigh = MonoColors.SurfaceRaised,
    surfaceContainerHighest = MonoColors.SurfacePressed,
    inverseSurface = MonoColors.TextPrimary,
    inverseOnSurface = MonoColors.Background,
    error = MonoColors.Critical,
    onError = MonoColors.Background,
    errorContainer = MonoColors.CriticalContainer,
    onErrorContainer = MonoColors.Critical,
    outline = MonoColors.Outline,
    outlineVariant = MonoColors.OutlineSoft,
    scrim = Color(0xCC000000),
)

private val Typography = Typography(
    headlineMedium = MonoType.Headline,
    titleLarge = MonoType.Title,
    titleMedium = MonoType.TitleSmall,
    bodyLarge = MonoType.Body,
    bodyMedium = MonoType.BodySmall,
    bodySmall = MonoType.Caption,
    labelLarge = MonoType.Button,
    labelMedium = MonoType.Label,
    labelSmall = MonoType.Overline,
)

private val Shapes = Shapes(
    extraSmall = Dimens.ShapeSmall,
    small = Dimens.ShapeSmall,
    medium = Dimens.Shape,
    large = Dimens.ShapeLarge,
    extraLarge = Dimens.ShapeLarge,
)

/**
 * Тема приложения. Она одна — тёмная.
 *
 * Это не «не успели сделать светлую»: контрастная монохромная сетка
 * на чёрном и есть дизайн-система. Стандартные компоненты Material, которые
 * здесь остались (меню, нижний лист, ползунок), берут цвета и 2-пиксельные
 * углы отсюда и не выбиваются из неё.
 */
@Composable
fun MonolithTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ColorScheme, typography = Typography, shapes = Shapes) {
        CompositionLocalProvider(
            LocalTextSelectionColors provides TextSelectionColors(
                handleColor = MonoColors.TextPrimary,
                backgroundColor = MonoColors.TextPrimary.copy(alpha = 0.25f),
            ),
            content = content,
        )
    }
}
