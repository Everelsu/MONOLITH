package app.monolith.domain.usecase

import java.security.SecureRandom
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.roundToInt

/** Что именно генерируем. */
enum class GeneratorMode(val label: String, val range: IntRange, val lengthLabel: String) {
    PASSWORD("Пароль", 8..64, "Длина"),
    PASSPHRASE("Фраза", 4..7, "Слов"),
    PIN("PIN", 4..12, "Цифр"),
}

/** Наборы символов для режима [GeneratorMode.PASSWORD]. */
data class CharsetOptions(
    val upper: Boolean = true,
    val lower: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    /** Исключить похожие: `0 O 1 l I`. */
    val excludeSimilar: Boolean = true,
) {
    val anyEnabled: Boolean get() = upper || lower || digits || symbols
}

/** Результат генерации вместе с оценкой стойкости. */
data class GeneratedSecret(
    val value: String,
    val entropyBits: Int,
) {
    /**
     * Для сгенерированного пароля число попыток известно точно — 2^энтропия,
     * поэтому оценка не угадывается, а считается. Шкала та же, что у
     * [EvaluatePasswordStrength]: генератор и карточка записи не расходятся.
     */
    private val guessesLog10: Double get() = entropyBits * log10(2.0)

    val score: Int get() = scoreForGuesses(guessesLog10)

    val crackTime: String get() = crackTimeLabel(guessesLog10)
}

/**
 * Генератор паролей, парольных фраз и PIN-кодов.
 *
 * Источник случайности — [SecureRandom] и только он. Обычный `Random` —
 * линейный конгруэнтный генератор с предсказуемым состоянием: зная пару
 * выданных значений, остальные вычисляются. Для паролей это не «менее
 * качественно», а полностью сломано.
 */
class GeneratePassword(
    private val wordlist: List<String>,
    private val random: SecureRandom = SecureRandom(),
) {

    operator fun invoke(
        mode: GeneratorMode,
        length: Int,
        options: CharsetOptions = CharsetOptions(),
        separator: Char = '-',
    ): GeneratedSecret {
        val bounded = length.coerceIn(mode.range)
        return when (mode) {
            GeneratorMode.PASSWORD -> password(bounded, options)
            GeneratorMode.PASSPHRASE -> passphrase(bounded, separator)
            GeneratorMode.PIN -> pin(bounded)
        }
    }

    private fun password(length: Int, options: CharsetOptions): GeneratedSecret {
        val pools = buildList {
            if (options.upper) add(charset(UPPER, options.excludeSimilar))
            if (options.lower) add(charset(LOWER, options.excludeSimilar))
            if (options.digits) add(charset(DIGITS, options.excludeSimilar))
            if (options.symbols) add(charset(SYMBOLS, options.excludeSimilar))
        }.filter(String::isNotEmpty)
            // Ни одного набора — не молчаливая ошибка и не пустой пароль:
            // откатываемся на строчные буквы.
            .ifEmpty { listOf(charset(LOWER, options.excludeSimilar)) }

        val all = pools.joinToString(separator = "")

        // Сначала по одному символу из каждого набора: иначе «обязательно
        // с цифрой» превращается в «скорее всего с цифрой», и часть паролей
        // не пройдёт валидацию на стороне сайта.
        val chars = ArrayList<Char>(length)
        pools.take(length).forEach { pool -> chars += pool[random.nextInt(pool.length)] }
        while (chars.size < length) {
            chars += all[random.nextInt(all.length)]
        }
        shuffle(chars)

        val entropy = (length * log2(all.length.toDouble())).roundToInt()
        return GeneratedSecret(chars.joinToString(separator = ""), entropy)
    }

    private fun passphrase(words: Int, separator: Char): GeneratedSecret {
        require(wordlist.isNotEmpty()) { "Словарь для парольных фраз пуст" }
        val chosen = List(words) { wordlist[random.nextInt(wordlist.size)] }
        val entropy = (words * log2(wordlist.size.toDouble())).roundToInt()
        return GeneratedSecret(chosen.joinToString(separator.toString()), entropy)
    }

    private fun pin(digits: Int): GeneratedSecret {
        val value = buildString { repeat(digits) { append(random.nextInt(10)) } }
        return GeneratedSecret(value, (digits * log2(10.0)).roundToInt())
    }

    /** Тасование Фишера — Йетса на криптостойком источнике. */
    private fun shuffle(chars: MutableList<Char>) {
        for (i in chars.indices.reversed()) {
            val j = random.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
    }

    private fun charset(source: String, excludeSimilar: Boolean): String =
        if (excludeSimilar) source.filterNot(SIMILAR::contains) else source

    companion object {
        const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        const val LOWER = "abcdefghijklmnopqrstuvwxyz"
        const val DIGITS = "0123456789"
        const val SYMBOLS = "!@#$%^&*-_=+?"

        /** Символы, которые путаются при переписывании от руки. */
        const val SIMILAR = "0O1lI"

        private const val ASSET_PATH = "wordlist/eff_short.txt"

        /**
         * Короткий список EFF: 1296 слов, каждое даёт ровно log2(1296) ≈ 10,3 бита.
         * Слова короткие и различаются с первых трёх букв — фраза набирается
         * на телефоне без мучений.
         */
        fun loadWordlist(context: android.content.Context): List<String> =
            context.assets.open(ASSET_PATH).bufferedReader().useLines { lines ->
                lines.map(String::trim).filter(String::isNotEmpty).toList()
            }

    }
}
