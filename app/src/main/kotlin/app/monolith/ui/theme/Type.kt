package app.monolith.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.monolith.R

/**
 * Типографика MONOLITH.
 *
 * Три семейства, у каждого своя роль:
 * * **Trispace** — заголовки, подписи, кнопки: прописными и с разрядкой;
 * * **Inter** — читаемый текст: пояснения, названия записей;
 * * **JetBrains Mono** — пароли, коды, числа, всё, что сверяют посимвольно.
 *
 * Стили с прописными ([Overline], [Label], [Button], [Title], [Headline])
 * рассчитаны на текст в верхнем регистре — компоненты переводят его сами.
 *
 * Кегли подняты относительно первой версии: подписи в 7–9 sp на телефоне
 * не читались. Теперь минимум — 10 sp у надстрочных меток с разрядкой,
 * 12 sp у текста.
 *
 * Шрифты переменные, вес задаётся осью `wght` через [FontVariation].
 */
object MonoType {

    private fun weight(value: Int) = FontVariation.Settings(FontVariation.weight(value))

    private val trispace = FontFamily(
        Font(R.font.trispace, FontWeight.Medium, variationSettings = weight(500)),
        Font(R.font.trispace, FontWeight.SemiBold, variationSettings = weight(600)),
        Font(R.font.trispace, FontWeight.Bold, variationSettings = weight(700)),
    )

    private val inter = FontFamily(
        Font(R.font.inter, FontWeight.Normal, variationSettings = weight(400)),
        Font(R.font.inter, FontWeight.Medium, variationSettings = weight(500)),
        Font(R.font.inter, FontWeight.SemiBold, variationSettings = weight(600)),
    )

    private val mono = FontFamily(
        Font(R.font.jetbrains_mono, FontWeight.Normal, variationSettings = weight(400)),
        Font(R.font.jetbrains_mono, FontWeight.Medium, variationSettings = weight(500)),
        Font(R.font.jetbrains_mono, FontWeight.Bold, variationSettings = weight(700)),
    )

    // ── Trispace ────────────────────────────────────────────────────────────

    /** Логотип. */
    val Brand = TextStyle(fontFamily = trispace, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 20.sp, letterSpacing = 0.14.em)

    /** Крупный заголовок шага: «КЛЮЧ ВОССТАНОВЛЕНИЯ». */
    val Headline = TextStyle(fontFamily = trispace, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = 0.04.em)

    /** Заголовок в шапке, на панели, в диалоге. */
    val Title = TextStyle(fontFamily = trispace, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 17.sp, letterSpacing = 0.1.em)

    /** Подпись поля, чип, маленькая кнопка. */
    val Label = TextStyle(fontFamily = trispace, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.12.em)

    /** Надстрочная метка: `[ 01 ] БЕЗОПАСНОСТЬ`, полоса заголовка панели. */
    val Overline = TextStyle(fontFamily = trispace, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.16.em)

    val Button = TextStyle(fontFamily = trispace, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 14.sp, letterSpacing = 0.14.em)

    // ── Inter ───────────────────────────────────────────────────────────────

    /** Название записи в списке. */
    val TitleSmall = TextStyle(fontFamily = inter, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)

    val Body = TextStyle(fontFamily = inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)

    val BodySmall = TextStyle(fontFamily = inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)

    /** Пояснение под строкой, служебная приписка. */
    val Caption = TextStyle(fontFamily = inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp)

    // ── JetBrains Mono ──────────────────────────────────────────────────────

    /**
     * Секреты, коды, счётчики.
     *
     * Моноширинный шрифт различает `0/O` и `1/l/I` и держит одинаковую ширину
     * цифр — код 2FA не дёргается при каждой смене.
     */
    val Code = TextStyle(fontFamily = mono, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)

    val CodeSmall = TextStyle(fontFamily = mono, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)

    val CodeLarge = TextStyle(fontFamily = mono, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = 2.sp)

    /** Крупная цифра: счёт проверки. */
    val Display = TextStyle(fontFamily = mono, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 44.sp)
}
