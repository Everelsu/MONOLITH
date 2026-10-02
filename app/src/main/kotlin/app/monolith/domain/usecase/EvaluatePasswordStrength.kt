package app.monolith.domain.usecase

import app.monolith.domain.model.RiskLevel
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/** Результат оценки пароля. */
data class PasswordStrength(
    /** Итог 0–100 — то, что попадает в `item.strength_score`. */
    val score: Int,
    /** Десятичный логарифм числа попыток, за которое пароль подберут. */
    val guessesLog10: Double,
    /** Почему оценка именно такая — по-человечески и без самого пароля. */
    val notes: List<String>,
) {
    val level: RiskLevel get() = RiskLevel.forScore(score)

    /** Сколько займёт подбор — см. [crackTimeLabel]. */
    val crackTime: String get() = crackTimeLabel(guessesLog10)
}

/**
 * Оценка стойкости в духе zxcvbn: сколько попыток понадобится атакующему,
 * который перебирает не все строки подряд, а сначала самые вероятные.
 *
 * Пароль раскладывается на куски, которые атакующий угадывает дёшево:
 * слова из утечек и словаря (в том числе с `p@ssw0rd`-заменами и заглавной
 * в начале), логин и название сайта, раскладочные дорожки (`qwerty`,
 * `йцукен`, `1q2w3e`), последовательности (`abcd`, `4321`), повторы,
 * годы и даты. Остальное считается честным перебором по классу символа.
 * Из всех разбиений берётся самое дешёвое для атакующего — динамическим
 * программированием, как в zxcvbn.
 *
 * Поэтому `Qwerty123!` с «полным набором символов» получает мгновенный
 * подбор, а четыре случайных слова строчными — хорошую оценку.
 *
 * Всё считается на устройстве: список утечек — это хеш-префиксы в ассетах,
 * в сеть ничего не уходит.
 */
class EvaluatePasswordStrength(
    private val breachIndex: BreachIndex? = null,
    /** Частые слова (словарь парольных фраз): их перебирают целиком. */
    private val commonWords: Set<String> = emptySet(),
) {

    /**
     * @param context то, что атакующий знает о записи: название, логин, адрес
     * сайта. Пароль `ivanov2024` для логина `ivanov` почти ничего не стоит.
     */
    operator fun invoke(password: String, context: List<String> = emptyList()): PasswordStrength {
        if (password.isEmpty()) return PasswordStrength(0, 0.0, listOf("Пароль не задан"))

        val analyzed = password.take(MAX_ANALYZED)
        val tail = password.drop(MAX_ANALYZED)
        val contextWords = contextTokens(context)
        val leaked = breachIndex?.contains(password) == true

        val decomposition = cheapestDecomposition(analyzed, contextWords)
        var guessesLog10 = decomposition.guessesLog10 + tail.sumOf { log10(cardinality(it).toDouble()) }
        if (leaked) guessesLog10 = min(guessesLog10, log10(BREACH_GUESSES))

        var score = scoreForGuesses(guessesLog10)
        if (leaked) score = min(score, LEAKED_CAP)

        val notes = buildList {
            // Найденный в утечке пароль не «слабоват», он уже скомпрометирован.
            if (leaked) add("Найден в списке утечек")
            decomposition.patterns.mapNotNullTo(this) { it.note }
            if (decomposition.leet) add("Замены вроде p@ssw0rd не помогают — их пробуют сразу")
            if (decomposition.capitalStart) add("Заглавная только в начале — её пробуют первой")
            if (password.length < MIN_REASONABLE_LENGTH && score < LOW_RISK_SCORE) {
                add("Короче $MIN_REASONABLE_LENGTH символов")
            }
            if (isEmpty() && score < LOW_RISK_SCORE) add("Добавьте длины: 16+ символов или 4 случайных слова")
        }.distinct()

        return PasswordStrength(score = score, guessesLog10 = guessesLog10, notes = notes)
    }

    // ── Разбиение ───────────────────────────────────────────────────────────

    private enum class Pattern(val note: String?) {
        DICTIONARY("Содержит распространённое слово или пароль"),
        CONTEXT("Содержит логин, название или адрес сайта"),
        KEYBOARD("Соседние клавиши: qwerty, йцукен, 1q2w"),
        SEQUENCE("Последовательность вроде abcd или 4321"),
        REPEAT("Повторы символов или фрагментов"),
        DATE("Год или дата"),
        BRUTEFORCE(null),
    }

    /** Кусок пароля `[start, end]`, который атакующий угадает за `10^guessesLog10` попыток. */
    private class Match(
        val start: Int,
        val end: Int,
        val guessesLog10: Double,
        val pattern: Pattern,
        val leet: Boolean = false,
        val capitalStart: Boolean = false,
    )

    private class Decomposition(
        val guessesLog10: Double,
        val patterns: List<Pattern>,
        val leet: Boolean,
        val capitalStart: Boolean,
    )

    /**
     * Самое дешёвое для атакующего разбиение на куски.
     *
     * Как в zxcvbn: стоимость разбиения из `k` кусков — `k! × Π попыток`.
     * Факториал — плата за то, что атакующий не знает порядок шаблонов.
     * `best[j][k]` — минимум для префикса до `j` из `k` кусков.
     */
    private fun cheapestDecomposition(password: String, contextWords: Set<String>): Decomposition {
        val n = password.length
        val matches = findMatches(password, contextWords).groupBy { it.end }
        val bruteforce = DoubleArray(n + 1).also { prefix ->
            for (i in 0 until n) prefix[i + 1] = prefix[i] + log10(cardinality(password[i]).toDouble())
        }

        val best = Array(n) { DoubleArray(n + 1) { Double.POSITIVE_INFINITY } }
        val choice = Array(n) { arrayOfNulls<Match>(n + 1) }

        for (end in 0 until n) {
            val candidates = matches[end].orEmpty() + (0..end).map { start ->
                Match(start, end, max(bruteforce[end + 1] - bruteforce[start], MIN_SEGMENT_LOG10), Pattern.BRUTEFORCE)
            }
            for (match in candidates) {
                if (match.start == 0) {
                    if (match.guessesLog10 < best[end][1]) {
                        best[end][1] = match.guessesLog10
                        choice[end][1] = match
                    }
                    continue
                }
                val before = best[match.start - 1]
                for (k in 1 until n) {
                    if (before[k].isInfinite()) continue
                    val total = before[k] + match.guessesLog10
                    if (total < best[end][k + 1]) {
                        best[end][k + 1] = total
                        choice[end][k + 1] = match
                    }
                }
            }
        }

        var bestK = 1
        var bestTotal = Double.POSITIVE_INFINITY
        for (k in 1..n) {
            val total = best[n - 1][k] + log10Factorial(k)
            if (total < bestTotal) {
                bestTotal = total
                bestK = k
            }
        }

        val chosen = mutableListOf<Match>()
        var end = n - 1
        var k = bestK
        while (end >= 0 && k > 0) {
            val match = choice[end][k] ?: break
            chosen += match
            end = match.start - 1
            k--
        }

        return Decomposition(
            guessesLog10 = bestTotal,
            patterns = chosen.reversed().map { it.pattern },
            leet = chosen.any { it.leet },
            capitalStart = chosen.any { it.capitalStart },
        )
    }

    private fun findMatches(password: String, contextWords: Set<String>): List<Match> =
        dictionaryMatches(password, contextWords) +
            keyboardMatches(password) +
            sequenceMatches(password) +
            repeatMatches(password, contextWords) +
            dateMatches(password)

    // ── Словари: утечки, частые слова, контекст ─────────────────────────────

    private fun dictionaryMatches(password: String, contextWords: Set<String>): List<Match> {
        val result = mutableListOf<Match>()
        for (start in password.indices) {
            // Короткие куски — только логин и название: трёхбуквенных слов
            // в словаре столько, что они нашлись бы в любой случайной строке.
            for (length in MIN_CONTEXT_LENGTH..min(MAX_WORD_LENGTH, password.length - start)) {
                val end = start + length - 1
                val word = password.substring(start, start + length)
                val lower = word.lowercase()
                val caseLog10 = upperVariationsLog10(word)
                val capitalStart = word.first().isUpperCase() && word.drop(1).none(Char::isUpperCase)
                val dictionaries = length >= MIN_WORD_LENGTH

                rankLog10(lower, contextWords, dictionaries)?.let { (rank, pattern) ->
                    result += Match(start, end, rank + caseLog10, pattern, capitalStart = capitalStart)
                }
                for (unleeted in unleet(lower)) {
                    val substitutions = lower.indices.count { lower[it] != unleeted[it] }
                    rankLog10(unleeted, contextWords, dictionaries)?.let { (rank, pattern) ->
                        result += Match(
                            start, end, rank + caseLog10 + substitutions * log10(2.0), pattern,
                            leet = true, capitalStart = capitalStart,
                        )
                    }
                }
            }
        }
        return result
    }

    /** Сколько попыток стоит угадать слово целиком и откуда оно. */
    private fun rankLog10(word: String, contextWords: Set<String>, dictionaries: Boolean): Pair<Double, Pattern>? = when {
        word in contextWords -> log10(CONTEXT_GUESSES) to Pattern.CONTEXT
        !dictionaries -> null
        word in commonWords -> log10(max(commonWords.size, 2).toDouble()) to Pattern.DICTIONARY
        breachIndex?.contains(word) == true -> log10(BREACH_GUESSES) to Pattern.DICTIONARY
        else -> null
    }

    /** Варианты слова без «хакерских» замен. `1` бывает и `i`, и `l`. */
    private fun unleet(word: String): List<String> {
        if (word.none { it in LEET }) return emptyList()
        val variants = mutableListOf(word.map { LEET[it] ?: it }.joinToString(""))
        if ('1' in word) variants += word.map { if (it == '1') 'l' else LEET[it] ?: it }.joinToString("")
        return variants.filter { it != word && it.any(Char::isLetter) }
    }

    /** Сколько вариантов регистра перебрать для слова — формула zxcvbn. */
    private fun upperVariationsLog10(word: String): Double {
        val upper = word.count(Char::isUpperCase)
        val lower = word.count(Char::isLowerCase)
        if (upper == 0) return 0.0
        val simple = lower == 0 ||
            (upper == 1 && (word.first().isUpperCase() || word.last().isUpperCase()))
        if (simple) return log10(2.0)
        var variations = 0.0
        for (i in 1..min(upper, lower)) variations += binomial(upper + lower, i)
        return log10(variations)
    }

    private fun contextTokens(context: List<String>): Set<String> =
        context.asSequence()
            .flatMap { it.lowercase().split(TOKEN_SEPARATOR) }
            .filter { it.length >= MIN_CONTEXT_LENGTH && it !in CONTEXT_STOP_WORDS }
            .toSet()

    // ── Клавиатура, последовательности, повторы, даты ───────────────────────

    private fun keyboardMatches(password: String): List<Match> {
        val lower = password.lowercase()
        val result = mutableListOf<Match>()
        var start = 0
        while (start < lower.length) {
            var length = 0
            for (candidate in lower.length - start downTo MIN_KEYBOARD_RUN) {
                val chunk = lower.substring(start, start + candidate)
                if (KEYBOARD_PATHS.any { chunk in it || chunk.reversed() in it }) {
                    length = candidate
                    break
                }
            }
            if (length == 0) {
                start++
                continue
            }
            val word = password.substring(start, start + length)
            result += Match(
                start, start + length - 1,
                log10(KEYBOARD_STARTS * length * 2.0) + upperVariationsLog10(word),
                Pattern.KEYBOARD,
            )
            start += length
        }
        return result
    }

    private fun sequenceMatches(password: String): List<Match> {
        val result = mutableListOf<Match>()
        var start = 0
        while (start < password.length - 1) {
            val delta = password[start + 1].code - password[start].code
            var end = start + 1
            if (delta == 1 || delta == -1) {
                while (end + 1 < password.length && password[end + 1].code - password[end].code == delta) end++
            }
            val length = end - start + 1
            if ((delta == 1 || delta == -1) && length >= MIN_SEQUENCE_LENGTH) {
                val first = password[start]
                val base = when {
                    first in OBVIOUS_STARTS -> 4.0
                    first.isDigit() -> 10.0
                    first.isLetter() -> 26.0
                    else -> 33.0
                }
                val direction = if (delta == -1) 2.0 else 1.0
                result += Match(start, end, log10(base * length * direction), Pattern.SEQUENCE)
                start = end + 1
            } else {
                start++
            }
        }
        return result
    }

    private fun repeatMatches(password: String, contextWords: Set<String>): List<Match> {
        val result = mutableListOf<Match>()
        for (start in password.indices) {
            for (unit in 1..min(MAX_REPEAT_UNIT, (password.length - start) / 2)) {
                var count = 1
                while (password.regionMatches(start, password, start + count * unit, unit)) count++
                if (count < 2 || unit * count < MIN_REPEAT_LENGTH) continue
                val chunk = password.substring(start, start + unit)
                val chunkLog10 = if (unit == 1) {
                    log10(cardinality(chunk[0]).toDouble())
                } else {
                    cheapestDecomposition(chunk, contextWords).guessesLog10
                }
                result += Match(start, start + unit * count - 1, chunkLog10 + log10(count.toDouble()), Pattern.REPEAT)
            }
        }
        return result
    }

    private fun dateMatches(password: String): List<Match> {
        val result = mutableListOf<Match>()
        for (start in password.indices) {
            for (length in 4..min(10, password.length - start)) {
                val chunk = password.substring(start, start + length)
                val guesses = dateGuesses(chunk) ?: continue
                result += Match(start, start + length - 1, log10(guesses), Pattern.DATE)
            }
        }
        return result
    }

    /** Число вариантов, если [chunk] — год или дата; иначе `null`. */
    private fun dateGuesses(chunk: String): Double? {
        if (chunk.length == 4 && chunk.all(Char::isDigit) && chunk.toInt() in YEARS) return YEAR_SPACE
        // Группы обоих шаблонов: 1 — день или год, 2 — разделитель, 3 и 4 — остальное.
        val dmy = DATE_DMY.matchEntire(chunk)
        val match = dmy ?: DATE_YMD.matchEntire(chunk) ?: return null
        val (a, separator, b, c) = match.destructured
        val year = if (dmy != null) c else a
        val first = (if (dmy != null) a else b).toInt()
        val second = (if (dmy != null) b else c).toInt()
        val validDayMonth = (first in 1..31 && second in 1..12) || (first in 1..12 && second in 1..31)
        if (!validDayMonth) return null
        if (year.length == 4 && year.toInt() !in YEARS) return null
        return DAYS_IN_YEAR * (if (year.length == 4) YEAR_SPACE else 100.0) * (if (separator.isEmpty()) 1.0 else 4.0)
    }

    companion object {
        /**
         * Версия алгоритма. Поднимается при любом изменении оценки: сохранённые
         * в базе числа после этого пересчитываются, см. `ItemRepository.rescoreIfOutdated`.
         */
        const val VERSION = 2

        /** Длиннее разбирать нет смысла: хвост считается перебором. */
        private const val MAX_ANALYZED = 64

        private const val MIN_REASONABLE_LENGTH = 12
        private const val LEAKED_CAP = 15
        private const val LOW_RISK_SCORE = 80

        private const val MIN_CONTEXT_LENGTH = 3
        private const val MIN_WORD_LENGTH = 4
        private const val MAX_WORD_LENGTH = 16
        private const val MIN_KEYBOARD_RUN = 4
        private const val MIN_SEQUENCE_LENGTH = 3
        private const val MIN_REPEAT_LENGTH = 3
        private const val MAX_REPEAT_UNIT = 16

        /** Пароль из утечки: индекс — 100 000 самых частых, их пробуют первыми. */
        private const val BREACH_GUESSES = 100_000.0

        /** Логин или название сайта атакующий знает заранее. */
        private const val CONTEXT_GUESSES = 10.0

        /** Сколько стартовых клавиш у раскладочной дорожки. */
        private const val KEYBOARD_STARTS = 48

        /** Один символ перебором — не дешевле десяти попыток. */
        private val MIN_SEGMENT_LOG10 = log10(10.0)

        private val YEARS = 1900..2039
        private const val YEAR_SPACE = 140.0
        private const val DAYS_IN_YEAR = 366.0

        private val DATE_DMY = Regex("""(\d{1,2})([./\-_ ]?)(\d{1,2})\2(\d{4}|\d{2})""")
        private val DATE_YMD = Regex("""(\d{4})([./\-_ ]?)(\d{1,2})\2(\d{1,2})""")

        private val TOKEN_SEPARATOR = Regex("""[^\p{L}\p{Nd}]+""")
        private val CONTEXT_STOP_WORDS = setOf("www", "com", "net", "org", "http", "https", "mail", "gmail", "yandex")

        private const val OBVIOUS_STARTS = "aAzZ019аАяЯ"

        private val LEET = mapOf(
            '4' to 'a', '@' to 'a', '3' to 'e', '1' to 'i', '!' to 'i', '|' to 'i',
            '0' to 'o', '$' to 's', '5' to 's', '7' to 't', '+' to 't', '9' to 'g', '8' to 'b',
        )

        /** Дорожки по клавиатуре: ряды, столбцы и «зигзаги», которые любят в рунете. */
        private val KEYBOARD_PATHS = listOf(
            "qwertyuiop[]", "asdfghjkl;'", "zxcvbnm,./",
            "йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю.",
            "`1234567890-=", "~!@#$%^&*()_+",
            "1qaz2wsx3edc4rfv5tgb6yhn7ujm8ik,9ol.0p;/",
            "1q2w3e4r5t6y7u8i9o0p", "q1w2e3r4t5y6u7i8o9p0",
            "zaq1xsw2cde3vfr4bgt5nhy6mju7", "qazwsxedcrfvtgbyhnujmikolp",
            "1й2ц3у4к5е6н7г8ш9щ0з",
        )

        /**
         * Сколько попыток стоит перебор одного символа.
         *
         * По классу самого символа, а не по алфавиту всего пароля: случайная
         * строчная буква — 26 вариантов, где бы она ни стояла.
         */
        private fun cardinality(char: Char): Int = when {
            char in 'a'..'z' || char in 'A'..'Z' -> 26
            char.isDigit() -> 10
            char.isLetter() -> 33
            char.code < 128 -> 33
            else -> 100
        }

        private fun log10Factorial(k: Int): Double = (2..k).sumOf { log10(it.toDouble()) }

        private fun binomial(n: Int, k: Int): Double {
            var result = 1.0
            for (i in 1..k) result = result * (n - k + i) / i
            return result
        }
    }
}

/**
 * Оценка 0–100 по числу попыток.
 *
 * Пороги совпадают с [RiskLevel]: меньше 10⁸ попыток — слабый, 10⁸–10¹⁰ —
 * средний, 10¹⁰–10¹² — хороший, дальше — надёжный, 100 баллов от 10¹⁶.
 */
fun scoreForGuesses(log10Guesses: Double): Int {
    val score = when {
        log10Guesses < 8 -> log10Guesses / 8 * 40
        log10Guesses < 10 -> 40 + (log10Guesses - 8) / 2 * 20
        log10Guesses < 12 -> 60 + (log10Guesses - 10) / 2 * 20
        else -> 80 + (log10Guesses - 12) / 4 * 20
    }
    return score.toInt().coerceIn(0, 100)
}

/**
 * Сколько займёт подбор, словами.
 *
 * Скорость — 10 000 попыток в секунду: так перебирают утёкшую базу сайта,
 * который хранит пароли медленным хешем. Если сайт хранит их плохо, будет
 * быстрее, поэтому «надёжный» начинается с лет, а не с дней.
 */
fun crackTimeLabel(log10Guesses: Double): String {
    val seconds = log10Guesses - GUESSES_PER_SECOND_LOG10
    return when {
        seconds < 0 -> "меньше секунды"
        seconds < log10(60.0) -> "секунды"
        seconds < log10(3_600.0) -> "минуты"
        seconds < log10(86_400.0) -> "часы"
        seconds < log10(86_400.0 * 30) -> "дни"
        seconds < log10(86_400.0 * 365) -> "месяцы"
        seconds < log10(86_400.0 * 365 * 100) -> "годы"
        else -> "века"
    }
}

private const val GUESSES_PER_SECOND_LOG10 = 4.0
