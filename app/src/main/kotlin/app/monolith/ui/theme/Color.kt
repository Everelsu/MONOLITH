package app.monolith.ui.theme

import androidx.compose.ui.graphics.Color
import app.monolith.domain.model.RiskLevel

/**
 * Палитра MONOLITH.
 *
 * Правило дизайн-системы: цвет появляется **только** как индикатор риска.
 * Всё остальное — монохром на чистом чёрном; глубина задаётся границами
 * в 1 px, теней нет вообще. Поэтому экран проверки читается с одного
 * взгляда: где цветное, там и проблема.
 *
 * Серые подобраны по контрасту: основной текст и вторичный читаются
 * на любой поверхности, третичный — для подписей и служебных строк.
 */
object MonoColors {

    // ── Поверхности ─────────────────────────────────────────────────────────
    /** Фон приложения. */
    val Background = Color(0xFF000000)

    /** Панели. */
    val Surface = Color(0xFF0A0A0B)

    /** Поля ввода, нажатая строка. */
    val SurfaceRaised = Color(0xFF121214)

    /** Выбранная ячейка: вкладка, сегмент. */
    val SurfacePressed = Color(0xFF18181B)

    // ── Границы 1 px ────────────────────────────────────────────────────────
    /** Рамка панели, разделитель между блоками. */
    val Outline = Color(0xFF232326)

    /** Разделитель строк внутри панели. */
    val OutlineSoft = Color(0xFF17171A)

    /** Рамка в фокусе. */
    val OutlineStrong = Color(0xFF4A4A50)

    // ── Текст ───────────────────────────────────────────────────────────────
    val TextPrimary = Color(0xFFF5F5F5)
    val TextSecondary = Color(0xFF9A9AA1)
    val TextTertiary = Color(0xFF6E6E75)
    val TextDisabled = Color(0xFF3A3A40)

    // ── Главное действие ────────────────────────────────────────────────────
    /** Белая заливка главной кнопки: отдельного «брендового» цвета нет. */
    val Accent = TextPrimary
    val OnAccent = Background

    // ── Уровни риска ────────────────────────────────────────────────────────
    val Critical = Color(0xFFE5484D)
    val High = Color(0xFFF5A524)
    val Medium = Color(0xFF3E9BFF)
    val Low = Color(0xFF46A758)

    // ── Подложки и рамки предупреждений ─────────────────────────────────────
    val CriticalContainer = Color(0xFF120C0D)
    val CriticalBorder = Color(0xFF2C1C1E)
    val HighContainer = Color(0xFF151007)
    val HighBorder = Color(0xFF3A2A12)
    val LowContainer = Color(0xFF0A110C)
    val LowBorder = Color(0xFF173020)

    fun forLevel(level: RiskLevel): Color = when (level) {
        RiskLevel.CRITICAL -> Critical
        RiskLevel.HIGH -> High
        RiskLevel.MEDIUM -> Medium
        RiskLevel.LOW -> Low
    }

    fun forScore(score: Int): Color = forLevel(RiskLevel.forScore(score))
}
