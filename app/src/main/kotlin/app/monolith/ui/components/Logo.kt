package app.monolith.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.monolith.R
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/** Знак приложения: рассечённая плита с осколками — тот же файл, что на иконке. */
@Composable
fun MonolithMark(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Image(
        painter = painterResource(R.drawable.ic_monolith_mark),
        contentDescription = null,
        modifier = modifier.size(size),
    )
}

/** Наклон среза на ic_monolith_mark: разрез поднимается на 12 при ширине 32. */
private const val SliceSlope = 12f / 32f

/**
 * Надпись MONOLITH с тем же срезом, что на знаке: тот же угол, разрез
 * поднимается вправо, верхняя часть сдвинута влево, между частями зазор.
 * При таком угле разрез проходит через середину слова наискось: буквы
 * слева целиком сверху от него, справа — снизу.
 */
@Composable
fun MonolithWordmark(modifier: Modifier = Modifier) {
    Text(
        text = "MONOLITH",
        style = MonoType.Brand,
        color = MonoColors.TextPrimary,
        modifier = modifier.drawWithContent {
            val w = size.width
            val h = size.height
            val shift = h * 0.1f
            val gap = h * 0.1f
            // Прямая разреза через центр строки; концы далеко за краями, чтобы клип накрыл всё.
            val far = w + h
            fun cutY(x: Float) = h / 2 - SliceSlope * (x - w / 2)
            val top = Path().apply {
                moveTo(-far, cutY(-far) - gap / 2); lineTo(far, cutY(far) - gap / 2)
                lineTo(far, -far); lineTo(-far, -far); close()
            }
            val bottom = Path().apply {
                moveTo(-far, cutY(-far) + gap / 2); lineTo(far, cutY(far) + gap / 2)
                lineTo(far, far * 2); lineTo(-far, far * 2); close()
            }
            clipPath(top) { translate(left = -shift) { this@drawWithContent.drawContent() } }
            clipPath(bottom) { this@drawWithContent.drawContent() }
        },
    )
}
