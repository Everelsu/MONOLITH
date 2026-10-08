package app.monolith.ui.components

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.monolith.R
import app.monolith.ui.theme.MonoColors
import kotlin.math.ceil

/**
 * Появление экрана «по квадратам».
 *
 * При смене [key] содержимое закрывается сеткой чёрных клеток, и они гаснут
 * в случайном порядке с уклоном по диагонали — экран будто прогружается
 * блоками. На кромке растворения клетки на миг светлеют до цвета хайрлайна:
 * так видно движение, а не просто мерцание. Это та же сетка, из которой
 * собран весь интерфейс, поэтому переход не выглядит заимствованным.
 *
 * @param mark показать знак MONOLITH по центру, пока клетки не разошлись, —
 * для холодного старта: системный сплэш со знаком плавно переходит сюда.
 * @param durationMillis длительность растворения.
 */
@Composable
fun PixelReveal(
    key: Any?,
    modifier: Modifier = Modifier,
    mark: Boolean = false,
    cell: Dp = 18.dp,
    durationMillis: Int = 340,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // «Убрать анимации» в спецвозможностях — переход не играется вовсе.
    val animationsOff = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    var shownKey by remember { mutableStateOf(key) }
    var progress by remember { mutableFloatStateOf(if (animationsOff) 1f else 0f) }

    // Новый экран закрывается в том же кадре, в котором появился: иначе
    // перед растворением на кадр мелькнуло бы его готовое содержимое.
    // Прогресс читается только при отрисовке, поэтому запись здесь не
    // вызывает лишней перекомпоновки.
    if (shownKey != key) {
        shownKey = key
        if (!animationsOff) progress = 0f
    }

    LaunchedEffect(key) {
        if (animationsOff) return@LaunchedEffect
        animate(0f, 1f, animationSpec = tween(durationMillis, easing = LinearEasing)) { value, _ -> progress = value }
    }

    val markPainter = painterResource(R.drawable.ic_monolith_mark)

    Box(
        modifier = modifier.drawWithContent {
            drawContent()
            val p = progress
            if (p >= 1f) return@drawWithContent

            val side = cell.toPx()
            val columns = ceil(size.width / side).toInt()
            val rows = ceil(size.height / side).toInt()
            val diagonal = (columns + rows).coerceAtLeast(1).toFloat()
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    // Порог клетки: наполовину случайный, наполовину — место
                    // на диагонали. Чистый шум выглядел бы как помехи.
                    val threshold = 0.55f * noise(column, row) + 0.45f * (column + row) / diagonal
                    if (threshold < p) continue
                    val edge = threshold - p < EDGE
                    drawRect(
                        color = if (edge) MonoColors.Outline else MonoColors.Background,
                        topLeft = Offset(column * side, row * side),
                        // Перекрытие в полпикселя: без него между клетками
                        // просвечивали бы тонкие линии.
                        size = Size(side + 0.5f, side + 0.5f),
                    )
                }
            }

            if (mark) {
                val markSide = SPLASH_MARK.toPx()
                val alpha = (1f - p * 2.2f).coerceIn(0f, 1f)
                if (alpha > 0f) {
                    translate(left = (size.width - markSide) / 2, top = (size.height - markSide) / 2) {
                        with(markPainter) { draw(Size(markSide, markSide), alpha = alpha) }
                    }
                }
            }
        },
    ) {
        content()
    }
}

/**
 * Детерминированный шум клетки в [0, 1).
 *
 * Не `Random`: порядок клеток должен быть одинаковым от кадра к кадру,
 * а хранить массив порогов для каждого размера экрана незачем.
 */
private fun noise(x: Int, y: Int): Float {
    var h = x * 374761393 + y * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0xFFFFFF) / 16777216f
}

/** Ширина кромки растворения в долях прогресса. */
private const val EDGE = 0.06f

/** Размер знака на заставке — тот же, что у системного сплэша Android 12+. */
private val SPLASH_MARK = 96.dp
