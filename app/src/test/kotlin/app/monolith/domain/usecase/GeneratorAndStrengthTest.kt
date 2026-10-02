package app.monolith.domain.usecase

import app.monolith.domain.model.RiskLevel
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.security.SecureRandom

/**
 * Генератор паролей.
 *
 * Главное требование — не «пароль выглядит случайным», а что заданные наборы
 * символов действительно соблюдаются: «обязательно с цифрой» должно означать
 * именно обязательно, иначе часть паролей не пройдёт валидацию на сайте.
 */
class GeneratePasswordTest {

    private val wordlist = listOf(
        "acid", "acorn", "acre", "acts", "afar", "affix", "aged", "agile",
        "aging", "agony", "ahead", "aide", "aids", "aim", "ajar", "alarm",
    )
    private val generator = GeneratePassword(wordlist, SecureRandom())

    @Test
    fun `длина пароля соблюдается`() {
        listOf(8, 12, 20, 32, 64).forEach { length ->
            val result = generator(GeneratorMode.PASSWORD, length)

            assertThat(result.value).hasLength(length)
        }
    }

    @Test
    fun `длина за границами режима приводится к допустимой`() {
        assertThat(generator(GeneratorMode.PASSWORD, 1).value).hasLength(8)
        assertThat(generator(GeneratorMode.PASSWORD, 500).value).hasLength(64)
    }

    @Test
    fun `каждый включённый набор символов представлен в пароле`() {
        repeat(SAMPLE_SIZE) {
            val value = generator(
                mode = GeneratorMode.PASSWORD,
                length = 12,
                options = CharsetOptions(excludeSimilar = false),
            ).value

            assertThat(value.any(Char::isUpperCase)).isTrue()
            assertThat(value.any(Char::isLowerCase)).isTrue()
            assertThat(value.any(Char::isDigit)).isTrue()
            assertThat(value.any { !it.isLetterOrDigit() }).isTrue()
        }
    }

    @Test
    fun `выключенные наборы не попадают в пароль`() {
        repeat(SAMPLE_SIZE) {
            val value = generator(
                mode = GeneratorMode.PASSWORD,
                length = 20,
                options = CharsetOptions(upper = false, symbols = false),
            ).value

            assertThat(value.any(Char::isUpperCase)).isFalse()
            assertThat(value.any { !it.isLetterOrDigit() }).isFalse()
        }
    }

    @Test
    fun `исключение похожих символов работает`() {
        repeat(SAMPLE_SIZE) {
            val value = generator(
                mode = GeneratorMode.PASSWORD,
                length = 32,
                options = CharsetOptions(excludeSimilar = true),
            ).value

            GeneratePassword.SIMILAR.forEach { similar ->
                assertThat(value).doesNotContain(similar.toString())
            }
        }
    }

    @Test
    fun `выключение всех наборов не даёт пустой пароль`() {
        val value = generator(
            mode = GeneratorMode.PASSWORD,
            length = 16,
            options = CharsetOptions(
                upper = false,
                lower = false,
                digits = false,
                symbols = false,
            ),
        ).value

        assertThat(value).hasLength(16)
    }

    @Test
    fun `парольная фраза состоит из слов словаря`() {
        val result = generator(GeneratorMode.PASSPHRASE, length = 5)
        val words = result.value.split('-')

        assertThat(words).hasSize(5)
        words.forEach { word -> assertThat(wordlist).contains(word) }
    }

    @Test
    fun `PIN состоит только из цифр`() {
        val result = generator(GeneratorMode.PIN, length = 6)

        assertThat(result.value).hasLength(6)
        assertThat(result.value.all(Char::isDigit)).isTrue()
    }

    @Test
    fun `энтропия растёт с длиной и с числом наборов`() {
        val short = generator(GeneratorMode.PASSWORD, 8).entropyBits
        val long = generator(GeneratorMode.PASSWORD, 32).entropyBits
        val narrow = generator(
            GeneratorMode.PASSWORD,
            32,
            CharsetOptions(upper = false, digits = false, symbols = false),
        ).entropyBits

        assertThat(long).isGreaterThan(short)
        assertThat(long).isGreaterThan(narrow)
    }

    @Test
    fun `два пароля подряд не совпадают`() {
        val values = List(SAMPLE_SIZE) { generator(GeneratorMode.PASSWORD, 20).value }

        assertThat(values.toSet()).hasSize(SAMPLE_SIZE)
    }

    private companion object {
        const val SAMPLE_SIZE = 60
    }
}

/**
 * Оценка стойкости: считается не «наборы символов», а сколько попыток
 * понадобится атакующему, который начинает с самого вероятного.
 */
class EvaluatePasswordStrengthTest {

    private val evaluate = EvaluatePasswordStrength()

    @Test
    fun `пустой пароль получает ноль`() {
        assertThat(evaluate("").score).isEqualTo(0)
    }

    @Test
    fun `длинный случайный пароль считается надёжным и без замечаний`() {
        val strength = evaluate("kQ7#mR2\$vT9!xL4w")

        assertThat(strength.score).isAtLeast(80)
        assertThat(strength.notes).isEmpty()
        assertThat(strength.crackTime).isEqualTo("века")
    }

    @Test
    fun `однородные последовательности не спасает длина`() {
        assertThat(evaluate("12309876543214567890").score).isLessThan(40)
        assertThat(evaluate("abcdefghijkmnpqrstuv").score).isLessThan(40)
        assertThat(evaluate("aaaaaaaaaaaaaaaaaaaa").score).isLessThan(40)
    }

    @Test
    fun `полный набор символов не спасает раскладку`() {
        val keyboard = evaluate("Qwerty123!")

        assertThat(keyboard.level).isEqualTo(RiskLevel.CRITICAL)
        assertThat(keyboard.notes).contains("Соседние клавиши: qwerty, йцукен, 1q2w")
        assertThat(evaluate("1q2w3e4r5t").score).isLessThan(40)
        assertThat(evaluate("йцукенгшщз").score).isLessThan(40)
    }

    @Test
    fun `последовательности, повторы и даты замечаются`() {
        assertThat(evaluate("Ab12345678!x").notes).contains("Последовательность вроде abcd или 4321")
        assertThat(evaluate("xyzxyzxyzxyz").notes).contains("Повторы символов или фрагментов")
        assertThat(evaluate("kQ7#mR15.03.1994").notes).contains("Год или дата")
    }

    @Test
    fun `найденный в утечках пароль уходит в ноль независимо от вида`() {
        val leaked = "Sup3rSecret!2024"
        val strength = EvaluatePasswordStrength(indexOf(leaked))(leaked)

        assertThat(strength.score).isAtMost(15)
        assertThat(strength.notes.first()).isEqualTo("Найден в списке утечек")
    }

    @Test
    fun `слово из утечек внутри пароля находится и с заглавной, и с заменами`() {
        val withIndex = EvaluatePasswordStrength(indexOf("monkey", "password"))

        val capitalized = withIndex("Monkey1994!")
        val leet = withIndex("P@ssw0rd")

        assertThat(capitalized.score).isLessThan(60)
        assertThat(capitalized.notes).contains("Содержит распространённое слово или пароль")
        assertThat(capitalized.notes).contains("Заглавная только в начале — её пробуют первой")
        assertThat(leet.level).isEqualTo(RiskLevel.CRITICAL)
        assertThat(leet.notes).contains("Замены вроде p@ssw0rd не помогают — их пробуют сразу")
    }

    @Test
    fun `логин и сайт в пароле делают его дешевле`() {
        val password = "ivanov_Krasnodar7"
        val alone = evaluate(password)
        val withContext = evaluate(password, listOf("ivanov@example.com", "https://krasnodar.example.com"))

        assertThat(withContext.guessesLog10).isLessThan(alone.guessesLog10)
        assertThat(withContext.notes).contains("Содержит логин, название или адрес сайта")
    }

    @Test
    fun `фраза из слов словаря стоит столько, сколько комбинаций слов`() {
        val words = List(1296) { "w%04d".format(it) }.toMutableSet().apply { addAll(listOf("sun", "moon", "tree", "cake", "lamp")) }
        val withWords = EvaluatePasswordStrength(commonWords = words)

        val phrase = withWords("tree-cake-lamp-moon")

        // Четыре слова из ~1300 — порядка 10¹², то есть «хороший» или «надёжный», но не «века».
        assertThat(phrase.score).isAtLeast(60)
        assertThat(phrase.guessesLog10).isLessThan(evaluate("tree-cake-lamp-moon").guessesLog10)
    }

    @Test
    fun `длиннее — дороже`() {
        assertThat(evaluate("kQ7#mR2\$vT9!xL4w").guessesLog10).isGreaterThan(evaluate("kQ7#mR2\$").guessesLog10)
    }

    @Test
    fun `генератор и проверка говорят на одной шкале`() {
        assertThat(scoreForGuesses(7.9)).isLessThan(40)
        assertThat(scoreForGuesses(8.0)).isEqualTo(40)
        assertThat(scoreForGuesses(10.0)).isEqualTo(60)
        assertThat(scoreForGuesses(12.0)).isEqualTo(80)
        assertThat(scoreForGuesses(16.0)).isEqualTo(100)
        assertThat(crackTimeLabel(3.0)).isEqualTo("меньше секунды")
        assertThat(crackTimeLabel(9.0)).isEqualTo("дни")
    }

    private fun indexOf(vararg passwords: String): BreachIndex {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val prefixes = passwords
            .map { digest.digest(it.toByteArray(Charsets.UTF_8)).copyOf(BreachIndex.PREFIX_LENGTH) }
            .sortedWith { a, b ->
                (0 until BreachIndex.PREFIX_LENGTH)
                    .map { (a[it].toInt() and 0xFF) - (b[it].toInt() and 0xFF) }
                    .firstOrNull { it != 0 } ?: 0
            }
        return BreachIndex(prefixes.reduce { acc, bytes -> acc + bytes })
    }
}

/** Двоичный поиск по индексу утечек. */
class BreachIndexTest {

    @Test
    fun `пароль из индекса находится, посторонний — нет`() {
        val leaked = listOf("123456", "password", "qwerty", "admin", "letmein")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val prefixes = leaked
            .map { digest.digest(it.toByteArray(Charsets.UTF_8)).copyOf(BreachIndex.PREFIX_LENGTH) }
            .sortedWith { a, b ->
                (0 until BreachIndex.PREFIX_LENGTH)
                    .map { (a[it].toInt() and 0xFF) - (b[it].toInt() and 0xFF) }
                    .firstOrNull { it != 0 } ?: 0
            }
        val index = BreachIndex(prefixes.reduce { acc, bytes -> acc + bytes })

        assertThat(index.size).isEqualTo(leaked.size)
        leaked.forEach { password -> assertThat(index.contains(password)).isTrue() }
        assertThat(index.contains("kQ7#mR2\$vT9!xL4w")).isFalse()
    }

    @Test
    fun `пустой индекс никого не находит и не падает`() {
        assertThat(BreachIndex.EMPTY.contains("123456")).isFalse()
        assertThat(BreachIndex.EMPTY.size).isEqualTo(0)
    }

    @Test
    fun `повреждённый индекс отвергается сразу`() {
        val error = runCatching { BreachIndex(ByteArray(9)) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
    }
}
