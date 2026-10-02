package app.monolith.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType
import kotlin.random.Random

/**
 * Текстовая графика приложения.
 *
 * Единственная «иллюстрация», которая не спорит с дизайн-системой: тот же
 * моноширинный шрифт, те же оттенки серого, никаких растровых картинок.
 * Всё здесь декоративно и скрыто от TalkBack.
 */
object AsciiArt {

    /** Рассечённая плита с осколками — тот же знак, что на иконке. */
    val MONOLITH = """
            ██████████
            ██████████
            ██████████
            ██████████  ▄ ▀  ▘
            ████████▀▀  ▀▖ ▝
            ████▀▀   ▄▄
          ▄ ▀▀   ▄▄████
        ▘    ▄▄████████
             ██████████
             ██████████
             ██████████
    """.trimIndent()

    /** Отпечаток пальца — шаг биометрии в регистрации. */
    val FINGERPRINT = """
             · · · · · · · ·
         · ▒ ▒ ▒ ▒ ▒ ▒ ▒ ▒ ▒ ·
       · ▒ ░ ░ ░ ░ ░ ░ ░ ░ ▒ ·
     · ▒ ░ ░ · · · · · · ░ ░ ▒ ·
     · ▒ ░ ·               · ░ ▒
     · ▒ ░ ·   · · · ·     · ░ ▒
     · ▒ ░ ·   ·           · ░ ▒
       · ▒ ░ ·   · · · · ░ ░ ▒ ·
         · ▒ ░ ░ ░ ░ ░ ░ ▒ ▒ ·
           · · ▒ ▒ ▒ ▒ ▒ · ·
              · · · · · ·
    """.trimIndent()

    /** Пустая корзина. */
    val TRASH = """
        ┌────────────┐
        │  ░  ░  ░   │
        │            │
        │            │
        └────────────┘
    """.trimIndent()

    /** Пустое дерево папок. */
    val FOLDERS = """
        ▸ ─────────
        └ ─────
        ▸ ───────
    """.trimIndent()

    /** Проверке нечего считать. */
    val SHIELD = """
        ┌──────────┐
        │  ░░░░░░  │
        │  ░░░░░░  │
        └─┐      ┌─┘
          └──────┘
    """.trimIndent()
}

/**
 * Многострочный блок текстовой графики.
 *
 * Строки не переносятся: в моноширинном шрифте перенос разрушил бы рисунок.
 */
@Composable
fun AsciiGlyph(
    art: String,
    modifier: Modifier = Modifier,
    color: Color = MonoColors.Outline,
    size: Int = 10,
) {
    Text(
        text = art,
        style = MonoType.CodeSmall.copy(fontSize = size.sp, lineHeight = (size * 1.1f).sp),
        color = color,
        softWrap = false,
        modifier = modifier.semantics { hideFromAccessibility() },
    )
}

/**
 * Фон из шестнадцатеричных пар — «то, что видит сервер».
 *
 * Ровно так выглядит столбец `payload` в серверной базе: пока пароль
 * не введён, приложению доступно не больше, чем постороннему. Сетка
 * генерируется по фиксированному зерну и не мерцает.
 */
@Composable
fun CipherBackdrop(
    modifier: Modifier = Modifier,
    color: Color = MonoColors.OutlineSoft,
) {
    val measurer = rememberTextMeasurer()
    val cellSize = 9.sp
    val style = remember(color) { MonoType.CodeSmall.copy(fontSize = cellSize, color = color) }
    val rows = remember {
        val random = Random(SEED)
        List(ROW_COUNT) {
            buildString {
                repeat(COLUMNS) { column ->
                    // Редкий слэш разбивает сетку: дамп, а не таблица.
                    if (column > 0) append(if (random.nextInt(11) == 0) '/' else ' ')
                    append(HEX[random.nextInt(HEX.length)])
                    append(HEX[random.nextInt(HEX.length)])
                }
            }
        }
    }

    Box(modifier = modifier.clipToBounds().semantics { hideFromAccessibility() }) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val lineHeight = cellSize.toPx() * 1.6f
            val visibleRows = (size.height / lineHeight).toInt() + 1
            for (index in 0 until visibleRows) {
                drawText(
                    textMeasurer = measurer,
                    text = rows[index % rows.size],
                    style = style,
                    // Нечётные строки сдвинуты — иначе колонки выстраиваются в полосы.
                    topLeft = Offset(if (index % 2 == 0) 0f else -cellSize.toPx(), index * lineHeight),
                    softWrap = false,
                )
            }
        }
    }
}

private const val HEX = "0123456789ABCDEF"
private const val COLUMNS = 28
private const val ROW_COUNT = 40
private const val SEED = 0x4D4F4E4F
