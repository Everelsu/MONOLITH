package app.monolith.core.crypto

import java.math.BigInteger

/**
 * Ключ восстановления.
 *
 * Забытый мастер-пароль в zero-knowledge системе означает потерю всех данных —
 * сервер помочь не может физически. Поэтому при регистрации выдаётся второй,
 * независимый ключ, которым завёрнут тот же User Key:
 *
 * ```
 * Recovery Key ──► HKDF ──► AES-256-GCM ──► recovery_wrapped_user_key ──► сервер
 * ```
 *
 * Ввёл Recovery Key → развернул User Key → задал новый мастер-пароль →
 * перезавернул. Данные целы.
 *
 * ## Формат
 *
 * `MNLT-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX` — 7 групп по 4 символа.
 *
 * Алфавит — Crockford Base32: без `I`, `L`, `O`, `U`, поэтому «единица или I»
 * и «ноль или O» при переписывании от руки не путаются, а `U` исключён, чтобы
 * случайные комбинации не складывались в грубые слова.
 *
 * 28 символов по 5 бит дают контейнер на 140 бит, из которых значимы младшие
 * 128 — ровно та случайность, что заявлена. Старшие 12 бит всегда нулевые,
 * и разбор это проверяет: опечатка в первой группе отсеивается сразу.
 */
object RecoveryKey {

    /** Crockford Base32: исключены I, L, O, U. */
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    private const val PREFIX = "MNLT"
    private const val GROUP_SIZE = 4
    private const val GROUP_COUNT = 7

    /** Значимая случайность, байт. */
    const val ENTROPY_BYTES = 16

    /** Символов в теле ключа, без префикса и дефисов. */
    const val BODY_LENGTH = GROUP_SIZE * GROUP_COUNT

    /** Генерирует новый ключ восстановления. */
    fun generate(crypto: CryptoService): String =
        format(crypto.randomBytes(ENTROPY_BYTES))

    /** Кодирует 16 байт в отображаемый вид. */
    fun format(secret: ByteArray): String {
        require(secret.size == ENTROPY_BYTES) {
            "Ключ восстановления — это $ENTROPY_BYTES байт, получено ${secret.size}"
        }
        // 1 в старшем разряде не даёт BigInteger потерять ведущие нули.
        var value = BigInteger(1, secret)
        val body = CharArray(BODY_LENGTH)
        val radix = BigInteger.valueOf(ALPHABET.length.toLong())
        for (i in BODY_LENGTH - 1 downTo 0) {
            val (quotient, remainder) = value.divideAndRemainder(radix)
            body[i] = ALPHABET[remainder.toInt()]
            value = quotient
        }
        return body.concatToString()
            .chunked(GROUP_SIZE)
            .joinToString(separator = "-", prefix = "$PREFIX-")
    }

    /**
     * Разбирает введённый пользователем ключ обратно в 16 байт.
     *
     * Терпим к тому, как ключ реально переписывают: регистр, лишние пробелы,
     * пропущенные дефисы, а также `I`/`l` вместо `1` и `O` вместо `0`.
     *
     * @throws IllegalArgumentException если ключ повреждён.
     */
    fun parse(input: String): ByteArray {
        val body = normalize(input)
        require(body.length == BODY_LENGTH) {
            "Ключ восстановления состоит из $BODY_LENGTH символов, получено ${body.length}"
        }

        var value = BigInteger.ZERO
        val radix = BigInteger.valueOf(ALPHABET.length.toLong())
        for (char in body) {
            val digit = ALPHABET.indexOf(char)
            require(digit >= 0) { "Недопустимый символ «$char»" }
            value = value.multiply(radix).add(BigInteger.valueOf(digit.toLong()))
        }

        val bytes = value.toByteArray()
            // BigInteger.toByteArray() добавляет ведущий нулевой байт, если
            // старший бит взведён, и обрезает незначащие нули слева.
            .let { raw ->
                when {
                    raw.size == ENTROPY_BYTES -> raw
                    raw.size < ENTROPY_BYTES ->
                        ByteArray(ENTROPY_BYTES - raw.size) + raw
                    raw.size == ENTROPY_BYTES + 1 && raw[0] == 0.toByte() ->
                        raw.copyOfRange(1, raw.size)
                    else -> throw IllegalArgumentException(
                        "Ключ повреждён: значение выходит за 128 бит",
                    )
                }
            }
        return bytes
    }

    /** Похоже ли введённое на ключ восстановления — для валидации поля. */
    fun isWellFormed(input: String): Boolean = runCatching { parse(input) }.isSuccess

    /**
     * Ключ обёртки из ключа восстановления.
     *
     * Отдельная ветка HKDF: из неё не выводится ни Master Key, ни ключ базы.
     */
    fun wrappingKey(crypto: CryptoService, secret: ByteArray): ByteArray =
        crypto.hkdf(secret, INFO_RECOVERY)

    private const val INFO_RECOVERY = "monolith:recovery:v1"

    private fun normalize(input: String): String {
        // Префикс снимается до подстановки похожих символов: в «MNLT» есть L,
        // которая иначе превратилась бы в единицу и перестала совпадать.
        val body = input.uppercase()
            .filterNot { it == '-' || it.isWhitespace() }
            .removePrefix(PREFIX)

        return body.map { char ->
            when (char) {
                'I', 'L' -> '1'
                'O' -> '0'
                else -> char
            }
        }.joinToString(separator = "")
    }
}
