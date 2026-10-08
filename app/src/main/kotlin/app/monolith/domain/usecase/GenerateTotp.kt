package app.monolith.domain.usecase

import java.net.URI
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

/** Код 2FA вместе с остатком времени — то, что показывает кольцевой индикатор. */
data class TotpCode(
    val code: String,
    /** Секунд до смены. */
    val secondsRemaining: Int,
    /** Длина окна, обычно 30 с. */
    val periodSeconds: Int,
) {
    /** Доля прожитого окна 0..1 — угол заливки кольца. */
    val progress: Float
        get() = 1f - secondsRemaining.toFloat() / periodSeconds

    /** `123 456` — так шестизначный код читается заметно быстрее. */
    val formatted: String
        get() = if (code.length == 6) "${code.take(3)} ${code.drop(3)}" else code
}

/**
 * Генератор кодов TOTP (RFC 6238).
 *
 * Именно это отличает менеджер паролей от «блокнота с шифрованием»: код
 * второго фактора не нужно доставать из другого телефона.
 *
 * Алгоритм — HMAC от номера временного окна с динамической усечкой из RFC 4226.
 * Своей криптографии тут нет: HMAC берётся из платформенного [Mac],
 * руками написана только обвязка по спецификации.
 */
class GenerateTotp {

    /**
     * @param secret поле «Код 2FA» записи: секрет в Base32, целая ссылка
     * `otpauth://` или `steam://секрет`. Параметры из ссылки важнее
     * переданных: сервис, выдавший 8 цифр и SHA256, ждёт именно их.
     * @param timeMillis момент, для которого считается код.
     */
    operator fun invoke(
        secret: String,
        timeMillis: Long = System.currentTimeMillis(),
        digits: Int = DEFAULT_DIGITS,
        periodSeconds: Int = DEFAULT_PERIOD,
        algorithm: TotpAlgorithm = TotpAlgorithm.SHA1,
    ): TotpCode {
        val trimmed = secret.trim()
        steamSecret(trimmed)?.let { return generate(it, timeMillis, STEAM_DIGITS, DEFAULT_PERIOD, TotpAlgorithm.SHA1, steam = true) }
        OtpAuthUri.parse(trimmed)?.let { return generate(it.secret, timeMillis, it.digits, it.periodSeconds, it.algorithm) }
        return generate(trimmed, timeMillis, digits, periodSeconds, algorithm)
    }

    private fun generate(
        secret: String,
        timeMillis: Long,
        digits: Int,
        periodSeconds: Int,
        algorithm: TotpAlgorithm,
        steam: Boolean = false,
    ): TotpCode {
        val key = Base32.decode(secret)
        val seconds = timeMillis / 1000
        val counter = seconds / periodSeconds
        val code = hotp(key, counter, digits, algorithm, steam)
        val remaining = (periodSeconds - seconds % periodSeconds).toInt()
        return TotpCode(code, remaining, periodSeconds)
    }

    /**
     * HOTP по RFC 4226.
     *
     * Steam Guard берёт то же усечённое число, но записывает его не
     * десятичными цифрами, а пятью знаками своего алфавита.
     */
    private fun hotp(
        key: ByteArray,
        counter: Long,
        digits: Int,
        algorithm: TotpAlgorithm,
        steam: Boolean,
    ): String {
        val message = ByteArray(8)
        var value = counter
        for (i in 7 downTo 0) {
            message[i] = (value and 0xFF).toByte()
            value = value shr 8
        }

        val mac = Mac.getInstance(algorithm.jceName).apply {
            init(SecretKeySpec(key, algorithm.jceName))
        }
        val hash = mac.doFinal(message)

        // Динамическая усечка: младшие 4 бита последнего байта указывают,
        // с какого места брать четыре байта результата.
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)

        if (steam) {
            var rest = binary
            return buildString {
                repeat(digits) {
                    append(STEAM_ALPHABET[rest % STEAM_ALPHABET.length])
                    rest /= STEAM_ALPHABET.length
                }
            }
        }
        val modulo = 10.0.pow(digits).toInt()
        return (binary % modulo).toString().padStart(digits, '0')
    }

    companion object {
        const val DEFAULT_DIGITS = 6
        const val DEFAULT_PERIOD = 30

        private const val STEAM_DIGITS = 5
        private const val STEAM_ALPHABET = "23456789BCDFGHJKMNPQRTVWXY"

        /** Секрет из `steam://секрет` или `null`, если это не Steam. */
        private fun steamSecret(value: String): String? =
            value.takeIf { it.startsWith("steam://", ignoreCase = true) }?.substring("steam://".length)

        /** Проверка, что поле «Код 2FA» вообще пригодно, — для валидации. */
        fun isValidSecret(secret: String): Boolean {
            val trimmed = secret.trim()
            val base32 = steamSecret(trimmed)
                ?: OtpAuthUri.parse(trimmed)?.secret
                ?: trimmed.takeUnless { it.startsWith("otpauth://", ignoreCase = true) }
                ?: return false
            return runCatching { Base32.decode(base32) }.getOrNull()?.isNotEmpty() == true
        }
    }
}

enum class TotpAlgorithm(val jceName: String) {
    SHA1("HmacSHA1"),
    SHA256("HmacSHA256"),
    SHA512("HmacSHA512"),
    ;

    companion object {
        fun fromName(value: String?): TotpAlgorithm =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SHA1
    }
}

/**
 * Разобранная ссылка `otpauth://totp/...` — то, что зашито в QR-код.
 *
 * Сканирование избавляет от переписывания base32-секрета руками, где опечатка
 * обнаруживается только тем, что коды не подходят.
 */
data class OtpAuthUri(
    val secret: String,
    val issuer: String?,
    val account: String?,
    val digits: Int,
    val periodSeconds: Int,
    val algorithm: TotpAlgorithm,
) {
    /** Стандартные 6 цифр, 30 с и SHA1 — тогда достаточно хранить один секрет. */
    val isDefault: Boolean
        get() = digits == GenerateTotp.DEFAULT_DIGITS &&
            periodSeconds == GenerateTotp.DEFAULT_PERIOD &&
            algorithm == TotpAlgorithm.SHA1

    companion object {
        /** Возвращает `null`, если это не ссылка TOTP. */
        fun parse(raw: String): OtpAuthUri? {
            val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
            if (!uri.scheme.equals("otpauth", ignoreCase = true)) return null
            if (!uri.host.equals("totp", ignoreCase = true)) return null

            val params = uri.rawQuery.orEmpty()
                .split('&')
                .mapNotNull { part ->
                    val index = part.indexOf('=')
                    if (index <= 0) return@mapNotNull null
                    val key = part.substring(0, index).lowercase()
                    val value = decode(part.substring(index + 1))
                    key to value
                }
                .toMap()

            val secret = params["secret"]?.takeIf(String::isNotBlank) ?: return null
            if (!GenerateTotp.isValidSecret(secret)) return null

            // Метка вида `Issuer:account` — issuer из query имеет приоритет.
            val label = decode(uri.path.orEmpty().removePrefix("/"))
            val labelIssuer = label.substringBefore(':', missingDelimiterValue = "")
                .takeIf(String::isNotBlank)
            val account = label.substringAfter(':', missingDelimiterValue = label)
                .takeIf(String::isNotBlank)

            return OtpAuthUri(
                secret = secret,
                issuer = params["issuer"]?.takeIf(String::isNotBlank) ?: labelIssuer,
                account = account,
                // Ссылка из чужого QR-кода: ноль в period — деление на ноль,
                // а больше 10 цифр не умещается в усечённые 31 бит.
                digits = params["digits"]?.toIntOrNull()?.takeIf { it in 1..10 } ?: GenerateTotp.DEFAULT_DIGITS,
                periodSeconds = params["period"]?.toIntOrNull()?.takeIf { it > 0 } ?: GenerateTotp.DEFAULT_PERIOD,
                algorithm = TotpAlgorithm.fromName(params["algorithm"]),
            )
        }

        private fun decode(value: String): String =
            runCatching {
                java.net.URLDecoder.decode(value, Charsets.UTF_8.name())
            }.getOrDefault(value)
    }
}

/**
 * Base32 (RFC 4648) без внешних зависимостей.
 *
 * Именно в нём записываются секреты TOTP: алфавит без цифр 0/1 и букв,
 * которые с ними путаются, поэтому секрет можно продиктовать вслух.
 */
object Base32 {

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun decode(encoded: String): ByteArray {
        val cleaned = encoded
            .uppercase()
            .filterNot { it == '=' || it == ' ' || it == '-' }
        require(cleaned.isNotEmpty()) { "Пустой секрет" }

        var buffer = 0
        var bitsLeft = 0
        val out = ArrayList<Byte>(cleaned.length * 5 / 8)

        for (char in cleaned) {
            val index = ALPHABET.indexOf(char)
            require(index >= 0) { "Недопустимый символ Base32: «$char»" }
            buffer = (buffer shl 5) or index
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out += ((buffer shr bitsLeft) and 0xFF).toByte()
            }
        }
        return out.toByteArray()
    }

    fun encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val out = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (byte in data) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                out.append(ALPHABET[(buffer shr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) {
            out.append(ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        }
        return out.toString()
    }
}
