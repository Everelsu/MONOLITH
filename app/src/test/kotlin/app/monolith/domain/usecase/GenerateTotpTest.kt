package app.monolith.domain.usecase

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * TOTP по RFC 6238.
 *
 * Проверяется тест-векторами из самого стандарта: если код совпадает с ними,
 * он совпадёт и с тем, что показывает Google Authenticator.
 */
class GenerateTotpTest {

    private val totp = GenerateTotp()

    /** Ключ из приложения B RFC 6238: ASCII «12345678901234567890». */
    private val rfcSecret = Base32.encode("12345678901234567890".toByteArray(Charsets.US_ASCII))

    @Test
    fun `коды совпадают с тест-векторами RFC 6238`() {
        val vectors = mapOf(
            59L to "94287082",
            1_111_111_109L to "07081804",
            1_111_111_111L to "14050471",
            1_234_567_890L to "89005924",
            2_000_000_000L to "69279037",
            20_000_000_000L to "65353130",
        )

        vectors.forEach { (seconds, expected) ->
            val code = totp(
                secret = rfcSecret,
                timeMillis = seconds * 1000,
                digits = 8,
                algorithm = TotpAlgorithm.SHA1,
            )

            assertThat(code.code).isEqualTo(expected)
        }
    }

    @Test
    fun `код держится 30 секунд и меняется на границе окна`() {
        val windowStart = 1_111_111_080L * 1000

        val atStart = totp(rfcSecret, windowStart).code
        val atEnd = totp(rfcSecret, windowStart + 29_000).code
        val afterEnd = totp(rfcSecret, windowStart + 30_000).code

        assertThat(atStart).isEqualTo(atEnd)
        assertThat(afterEnd).isNotEqualTo(atStart)
    }

    @Test
    fun `остаток времени убывает внутри окна`() {
        val windowStart = 1_111_111_080L * 1000

        assertThat(totp(rfcSecret, windowStart).secondsRemaining).isEqualTo(30)
        assertThat(totp(rfcSecret, windowStart + 10_000).secondsRemaining).isEqualTo(20)
        assertThat(totp(rfcSecret, windowStart + 29_000).secondsRemaining).isEqualTo(1)
    }

    @Test
    fun `код шестизначный по умолчанию и делится для чтения`() {
        val code = totp(rfcSecret)

        assertThat(code.code).hasLength(6)
        assertThat(code.formatted).matches("""\d{3} \d{3}""")
    }

    @Test
    fun `битый секрет отвергается, а не превращается в код`() {
        assertThat(GenerateTotp.isValidSecret("НЕ BASE32 ВОВСЕ")).isFalse()
        assertThat(GenerateTotp.isValidSecret("")).isFalse()
        assertThat(GenerateTotp.isValidSecret(rfcSecret)).isTrue()
    }

    @Test
    fun `параметры из сохранённой ссылки otpauth важнее значений по умолчанию`() {
        val field = "otpauth://totp/Example?secret=$rfcSecret&digits=8"

        assertThat(GenerateTotp.isValidSecret(field)).isTrue()
        assertThat(totp(field, 59_000).code).isEqualTo("94287082")
    }

    @Test
    fun `код Steam — пять знаков своего алфавита`() {
        val field = "steam://$rfcSecret"

        val code = totp(field, 59_000).code

        assertThat(GenerateTotp.isValidSecret(field)).isTrue()
        assertThat(code).matches("[23456789BCDFGHJKMNPQRTVWXY]{5}")
        assertThat(totp(field, 59_000).code).isEqualTo(code)
        assertThat(GenerateTotp.isValidSecret("steam://")).isFalse()
    }

    @Test
    fun `нулевой период из чужой ссылки не роняет генератор`() {
        val uri = OtpAuthUri.parse("otpauth://totp/X?secret=$rfcSecret&period=0&digits=99")

        assertThat(uri!!.periodSeconds).isEqualTo(GenerateTotp.DEFAULT_PERIOD)
        assertThat(uri.digits).isEqualTo(GenerateTotp.DEFAULT_DIGITS)
    }
}

/** Base32 — тем же алфавитом, что используют все генераторы 2FA. */
class Base32Test {

    @Test
    fun `кодирование обратимо`() {
        listOf("", "a", "ab", "abc", "abcd", "abcde", "12345678901234567890").forEach { text ->
            val bytes = text.toByteArray(Charsets.US_ASCII)
            if (bytes.isEmpty()) return@forEach

            assertThat(Base32.decode(Base32.encode(bytes))).isEqualTo(bytes)
        }
    }

    @Test
    fun `разбор терпим к регистру, пробелам и дефисам`() {
        val secret = Base32.encode("12345678901234567890".toByteArray(Charsets.US_ASCII))
        val expected = Base32.decode(secret)

        assertThat(Base32.decode(secret.lowercase())).isEqualTo(expected)
        assertThat(Base32.decode(secret.chunked(4).joinToString(" "))).isEqualTo(expected)
        assertThat(Base32.decode(secret.chunked(4).joinToString("-"))).isEqualTo(expected)
    }
}

/** Разбор `otpauth://`-ссылок из QR-кодов. */
class OtpAuthUriTest {

    @Test
    fun `ссылка разбирается со всеми параметрами`() {
        val uri = OtpAuthUri.parse(
            "otpauth://totp/GitHub:relsev?secret=JBSWY3DPEHPK3PXP&issuer=GitHub" +
                "&algorithm=SHA256&digits=8&period=60",
        )

        assertThat(uri).isNotNull()
        assertThat(uri!!.secret).isEqualTo("JBSWY3DPEHPK3PXP")
        assertThat(uri.issuer).isEqualTo("GitHub")
        assertThat(uri.account).isEqualTo("relsev")
        assertThat(uri.algorithm).isEqualTo(TotpAlgorithm.SHA256)
        assertThat(uri.digits).isEqualTo(8)
        assertThat(uri.periodSeconds).isEqualTo(60)
    }

    @Test
    fun `без явных параметров берутся значения по умолчанию`() {
        val uri = OtpAuthUri.parse("otpauth://totp/Example?secret=JBSWY3DPEHPK3PXP")

        assertThat(uri).isNotNull()
        assertThat(uri!!.digits).isEqualTo(GenerateTotp.DEFAULT_DIGITS)
        assertThat(uri.periodSeconds).isEqualTo(GenerateTotp.DEFAULT_PERIOD)
        assertThat(uri.algorithm).isEqualTo(TotpAlgorithm.SHA1)
    }

    @Test
    fun `посторонний QR-код не превращается в запись`() {
        listOf(
            "https://example.com",
            "otpauth://hotp/Example?secret=JBSWY3DPEHPK3PXP",
            "otpauth://totp/Example",
            "otpauth://totp/Example?secret=НЕВАЛИДНЫЙ",
            "просто текст",
        ).forEach { raw ->
            assertThat(OtpAuthUri.parse(raw)).isNull()
        }
    }
}
