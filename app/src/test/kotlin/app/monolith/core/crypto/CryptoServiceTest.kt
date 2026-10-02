package app.monolith.core.crypto

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Base64
import javax.crypto.AEADBadTagException

/**
 * Проверки криптографического ядра.
 *
 * Главное здесь — не «шифрование работает», а что оно **ломается там, где
 * должно**: чужим ключом не открывается, подмену шифротекста ловит тег GCM,
 * а nonce не повторяется.
 */
class CryptoServiceTest {

    private val crypto = CryptoService()

    @Test
    fun `зашифрованное расшифровывается обратно`() {
        val key = crypto.newKey()
        val plaintext = "kQ7#mR2\$vT9!xL4w — пароль с кириллицей и юникодом ✓"
            .toByteArray(Charsets.UTF_8)

        val envelope = crypto.encrypt(key, plaintext)
        val decrypted = crypto.decrypt(key, envelope)

        assertThat(decrypted).isEqualTo(plaintext)
    }

    @Test
    fun `чужой ключ не открывает конверт`() {
        val envelope = crypto.encrypt(crypto.newKey(), "секрет".toByteArray())

        val error = runCatching { crypto.decrypt(crypto.newKey(), envelope) }.exceptionOrNull()

        assertThat(error).isInstanceOf(AEADBadTagException::class.java)
    }

    @Test
    fun `изменённый шифротекст ловится тегом GCM`() {
        val key = crypto.newKey()
        val envelope = Envelope.parse(crypto.encrypt(key, "секрет".toByteArray()))

        // Портим один бит в середине шифротекста.
        val tampered = envelope.ciphertext.copyOf()
        tampered[tampered.size / 2] = (tampered[tampered.size / 2].toInt() xor 0x01).toByte()
        val broken = Envelope(envelope.version, envelope.nonce, tampered).toString()

        val error = runCatching { crypto.decrypt(key, broken) }.exceptionOrNull()

        assertThat(error).isInstanceOf(AEADBadTagException::class.java)
    }

    @Test
    fun `nonce не повторяется между операциями`() {
        val key = crypto.newKey()
        val plaintext = "одно и то же".toByteArray()

        val nonces = List(NONCE_SAMPLE_SIZE) {
            Base64.getEncoder().encodeToString(
                Envelope.parse(crypto.encrypt(key, plaintext)).nonce,
            )
        }

        // Повтор nonce при одном ключе ломает GCM полностью: восстанавливается
        // и открытый текст, и ключ аутентификации.
        assertThat(nonces.toSet()).hasSize(NONCE_SAMPLE_SIZE)
    }

    @Test
    fun `один и тот же текст даёт разные шифротексты`() {
        val key = crypto.newKey()
        val plaintext = "GitHub".toByteArray()

        val first = crypto.encrypt(key, plaintext)
        val second = crypto.encrypt(key, plaintext)

        assertThat(first).isNotEqualTo(second)
    }

    @Test
    fun `HKDF детерминирован и разделяет ветки по info`() {
        val ikm = crypto.newKey()

        val auth = crypto.hkdf(ikm, "monolith:auth:v1")
        val authAgain = crypto.hkdf(ikm, "monolith:auth:v1")
        val wrap = crypto.hkdf(ikm, "monolith:wrap:v1")

        assertThat(auth).isEqualTo(authAgain)
        // Из Auth Hash нельзя получить ключ шифрования — в этом весь смысл
        // разделения по info.
        assertThat(auth).isNotEqualTo(wrap)
    }

    @Test
    fun `завёрнутый ключ разворачивается тем же ключом обёртки`() {
        val wrappingKey = crypto.newKey()
        val userKey = crypto.newKey()

        val wrapped = crypto.wrapKey(wrappingKey, userKey)

        assertThat(crypto.unwrapKey(wrappingKey, wrapped)).isEqualTo(userKey)
    }

    @Test
    fun `полезная нагрузка выравнивается до 256 байт`() {
        val key = crypto.newKey()
        val json = """{"title":"GitHub","password":"kQ7#mR2"}"""

        val envelope = Envelope.parse(crypto.encryptPayload(key, json))

        // Шифротекст = выровненный блок + 16 байт тега GCM.
        val payloadLength = envelope.ciphertext.size - GCM_TAG_BYTES
        assertThat(payloadLength % PayloadPadding.BLOCK_SIZE).isEqualTo(0)
        assertThat(crypto.decryptPayload(key, envelope.toString())).isEqualTo(json)
    }

    @Test
    fun `общий секрет X25519 совпадает у обеих сторон`() {
        val alice = crypto.newSharingKeyPair()
        val bob = crypto.newSharingKeyPair()

        val aliceView = crypto.sharedWrappingKey(alice.privateKey, bob.publicKey)
        val bobView = crypto.sharedWrappingKey(bob.privateKey, alice.publicKey)

        assertThat(aliceView).isEqualTo(bobView)
    }

    @Test
    fun `сравнение за постоянное время различает значения`() {
        val a = byteArrayOf(1, 2, 3, 4)

        assertThat(CryptoService.constantTimeEquals(a, byteArrayOf(1, 2, 3, 4))).isTrue()
        assertThat(CryptoService.constantTimeEquals(a, byteArrayOf(1, 2, 3, 5))).isFalse()
        assertThat(CryptoService.constantTimeEquals(a, byteArrayOf(1, 2, 3))).isFalse()
    }

    private companion object {
        const val NONCE_SAMPLE_SIZE = 200
        const val GCM_TAG_BYTES = 16
    }
}
