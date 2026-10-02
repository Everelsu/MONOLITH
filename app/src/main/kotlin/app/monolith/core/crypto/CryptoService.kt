package app.monolith.core.crypto

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Склейка криптографических примитивов по схеме из ТЗ.
 *
 * Собственных алгоритмов здесь нет: AES-256-GCM берётся из платформенного
 * JCE (на Android он аппаратно ускорен), HKDF-SHA256 и X25519 — из
 * BouncyCastle. Единственное, что написано руками, — порядок их применения.
 */
class CryptoService(
    private val random: SecureRandom = SecureRandom(),
) {

    /**
     * Криптостойкие случайные байты.
     *
     * Только [SecureRandom]. Обычный `Random` — предсказуемый PRNG; для nonce
     * и ключей это дыра, а не мелочь.
     */
    fun randomBytes(length: Int): ByteArray =
        ByteArray(length).also(random::nextBytes)

    /** Новый случайный симметричный ключ (User Key, Item Key). */
    fun newKey(): ByteArray = randomBytes(KEY_LENGTH)

    /**
     * Расширение ключевого материала по HKDF-SHA256 (RFC 5869).
     *
     * Разный [info] на одном и том же входе даёт независимые ключи: из
     * Auth Hash нельзя вычислить ключ шифрования, и наоборот.
     */
    fun hkdf(
        ikm: ByteArray,
        info: String,
        salt: ByteArray = ByteArray(0),
        length: Int = KEY_LENGTH,
    ): ByteArray {
        val generator = HKDFBytesGenerator(SHA256Digest())
        generator.init(HKDFParameters(ikm, salt, info.toByteArray(Charsets.UTF_8)))
        return ByteArray(length).also { generator.generateBytes(it, 0, length) }
    }

    // ── AES-256-GCM ─────────────────────────────────────────────────────────

    /**
     * Шифрует произвольные байты в конверт `v1.<nonce>.<ct>`.
     *
     * Nonce генерируется заново на **каждую** операцию: повтор nonce при том же
     * ключе ломает GCM полностью — восстанавливается и открытый текст, и ключ
     * аутентификации.
     */
    fun encrypt(key: ByteArray, plaintext: ByteArray): String {
        require(key.size == KEY_LENGTH) { "Ключ AES-256 должен быть $KEY_LENGTH байт" }
        val nonce = randomBytes(Envelope.NONCE_LENGTH)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, nonce),
            )
        }
        // JCE дописывает тег в хвост шифротекста — ровно то, что ждёт конверт.
        val ciphertext = cipher.doFinal(plaintext)
        return Envelope(Envelope.CURRENT_VERSION, nonce, ciphertext).toString()
    }

    /**
     * Расшифровывает конверт.
     *
     * Тег GCM проверяется автоматически: подмена хотя бы одного байта
     * шифротекста приведёт к [javax.crypto.AEADBadTagException].
     */
    fun decrypt(key: ByteArray, envelope: String): ByteArray {
        require(key.size == KEY_LENGTH) { "Ключ AES-256 должен быть $KEY_LENGTH байт" }
        val parsed = Envelope.parse(envelope)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, parsed.nonce),
            )
        }
        return cipher.doFinal(parsed.ciphertext)
    }

    /** Шифрует ключ ключом. От [encrypt] отличается только смыслом. */
    fun wrapKey(wrappingKey: ByteArray, keyToWrap: ByteArray): String =
        encrypt(wrappingKey, keyToWrap)

    fun unwrapKey(wrappingKey: ByteArray, wrapped: String): ByteArray =
        decrypt(wrappingKey, wrapped)

    /** Шифрует полезную нагрузку с предварительным паддингом до 256 байт. */
    fun encryptPayload(key: ByteArray, json: String): String =
        encrypt(key, PayloadPadding.pad(json.toByteArray(Charsets.UTF_8)))

    fun decryptPayload(key: ByteArray, envelope: String): String =
        PayloadPadding.unpad(decrypt(key, envelope)).toString(Charsets.UTF_8)

    // ── X25519: шаринг записей ──────────────────────────────────────────────

    /** Новая пара ключей для обмена записями между пользователями. */
    fun newSharingKeyPair(): SharingKeyPair {
        val privateKey = X25519PrivateKeyParameters(random)
        return SharingKeyPair(
            publicKey = privateKey.generatePublicKey().encoded,
            privateKey = privateKey.encoded,
        )
    }

    /**
     * Ключ обёртки для конкретного получателя.
     *
     * X25519(мой приватный, его публичный) даёт общий секрет, HKDF превращает
     * его в ключ AES. Сервер за всю операцию не видит ни Item Key, ни данных.
     */
    fun sharedWrappingKey(myPrivateKey: ByteArray, theirPublicKey: ByteArray): ByteArray {
        val agreement = X25519Agreement()
        agreement.init(X25519PrivateKeyParameters(myPrivateKey, 0))
        val shared = ByteArray(agreement.agreementSize)
        agreement.calculateAgreement(
            X25519PublicKeyParameters(theirPublicKey, 0),
            shared,
            0,
        )
        return hkdf(ikm = shared, info = SHARE_INFO).also { shared.wipe() }
    }

    data class SharingKeyPair(val publicKey: ByteArray, val privateKey: ByteArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is SharingKeyPair) return false
            return publicKey.contentEquals(other.publicKey) &&
                privateKey.contentEquals(other.privateKey)
        }

        override fun hashCode(): Int =
            31 * publicKey.contentHashCode() + privateKey.contentHashCode()
    }

    companion object {
        const val KEY_LENGTH = 32

        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val SHARE_INFO = "monolith:share:v1"

        /**
         * Сравнение за постоянное время — для проверки verifier'ов.
         *
         * Обычное сравнение выходит на первом различии, и по времени ответа
         * значение подбирается побайтово.
         */
        fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean =
            MessageDigest.isEqual(a, b)
    }
}

/**
 * Затирает массив нулями.
 *
 * Честная оговорка: гарантий это не даёт — сборщик мусора JVM копирует
 * объекты, и промежуточные копии могут остаться в куче. Митигация —
 * короткая сессия и агрессивная автоблокировка, а не вера в затирание.
 */
fun ByteArray.wipe() {
    fill(0)
}
