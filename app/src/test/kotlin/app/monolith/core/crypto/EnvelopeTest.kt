package app.monolith.core.crypto

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Формат конверта.
 *
 * Версия читается до расшифровки — ради этого формат и придуман. Разбор
 * обязан отвергать мусор понятной ошибкой, а не падать: одна испорченная
 * запись не должна ронять приложение.
 */
class EnvelopeTest {

    @Test
    fun `конверт разбирается обратно в те же байты`() {
        val original = Envelope(
            version = Envelope.CURRENT_VERSION,
            nonce = ByteArray(Envelope.NONCE_LENGTH) { it.toByte() },
            ciphertext = byteArrayOf(10, 20, 30, 40),
        )

        assertThat(Envelope.parse(original.toString())).isEqualTo(original)
    }

    @Test
    fun `строка конверта начинается с версии`() {
        val envelope = Envelope(
            version = 1,
            nonce = ByteArray(Envelope.NONCE_LENGTH),
            ciphertext = byteArrayOf(1),
        )

        assertThat(envelope.toString()).startsWith("v1.")
        assertThat(envelope.toString().split('.')).hasSize(3)
    }

    @Test
    fun `неизвестная версия отвергается до расшифровки`() {
        val v1 = Envelope(1, ByteArray(Envelope.NONCE_LENGTH), byteArrayOf(1)).toString()
        val v2 = v1.replaceFirst("v1.", "v2.")

        val error = runCatching { Envelope.parse(v2) }.exceptionOrNull()

        assertThat(error).isInstanceOf(EnvelopeFormatException::class.java)
        assertThat(error).hasMessageThat().contains("версии 2")
    }

    @Test
    fun `мусор вместо конверта даёт понятную ошибку`() {
        listOf(
            "",
            "просто строка",
            "v1.только-две-части",
            "1.abc.def",
            "v1.!!!.###",
        ).forEach { broken ->
            val error = runCatching { Envelope.parse(broken) }.exceptionOrNull()
            assertThat(error).isInstanceOf(EnvelopeFormatException::class.java)
        }
    }

    @Test
    fun `nonce неверной длины отвергается`() {
        val shortNonce = Envelope(1, ByteArray(4), byteArrayOf(1)).toString()

        val error = runCatching { Envelope.parse(shortNonce) }.exceptionOrNull()

        assertThat(error).hasMessageThat().contains("Nonce")
    }
}

/** Паддинг обязан быть обратимым при любой длине входа. */
class PayloadPaddingTest {

    @Test
    fun `паддинг обратим на любой длине`() {
        listOf(0, 1, 100, 251, 252, 253, 256, 500, 1000).forEach { length ->
            val data = ByteArray(length) { (it % 256).toByte() }

            val padded = PayloadPadding.pad(data)

            assertThat(padded.size % PayloadPadding.BLOCK_SIZE).isEqualTo(0)
            assertThat(padded.size).isAtLeast(length)
            assertThat(PayloadPadding.unpad(padded)).isEqualTo(data)
        }
    }

    @Test
    fun `разные по длине записи дают одинаковый размер блока`() {
        // Ради этого паддинг и нужен: по размеру payload сервер не должен
        // отличать короткую заметку от записи с длинным паролем.
        val short = PayloadPadding.pad(ByteArray(10))
        val longer = PayloadPadding.pad(ByteArray(200))

        assertThat(short.size).isEqualTo(longer.size)
        assertThat(short.size).isEqualTo(PayloadPadding.BLOCK_SIZE)
    }

    @Test
    fun `битый блок не проходит проверку длины`() {
        val error = runCatching { PayloadPadding.unpad(byteArrayOf(1, 2)) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
    }
}
