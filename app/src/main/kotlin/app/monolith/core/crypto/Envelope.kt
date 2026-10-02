package app.monolith.core.crypto

import java.util.Base64

/**
 * Версионированный конверт шифротекста: `v1.<nonce_b64>.<ciphertext_b64>`.
 *
 * Версия читается **до** расшифровки, поэтому смена алгоритма через год не
 * ломает уже сохранённые данные: разбор увидит `v2` и уйдёт в другую ветку
 * кода, а `v1`-записи продолжат открываться прежним путём.
 *
 * [ciphertext] хранит шифротекст вместе с 16-байтовым тегом GCM — разделять
 * их на уровне формата незачем, AEAD проверяет тег сам.
 */
data class Envelope(
    val version: Int,
    val nonce: ByteArray,
    val ciphertext: ByteArray,
) {
    override fun toString(): String =
        "v$version.${nonce.toB64()}.${ciphertext.toB64()}"

    // ByteArray в data-классе сравнивается по ссылке — переопределяем на
    // содержимое, иначе тесты на равенство конвертов врут.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Envelope) return false
        return version == other.version &&
            nonce.contentEquals(other.nonce) &&
            ciphertext.contentEquals(other.ciphertext)
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + nonce.contentHashCode()
        result = 31 * result + ciphertext.contentHashCode()
        return result
    }

    companion object {
        /** Версия формата, которую пишут новые записи. */
        const val CURRENT_VERSION = 1

        /**
         * Длина nonce для AES-GCM. 12 байт — размер, при котором GCM работает
         * без дополнительного хеширования счётчика.
         */
        const val NONCE_LENGTH = 12

        /**
         * Разбирает строку конверта.
         *
         * Бросает [EnvelopeFormatException]; вызывающий код обязан это поймать
         * и показать «не удалось расшифровать» вместо падения приложения.
         */
        fun parse(value: String): Envelope {
            val parts = value.split('.')
            if (parts.size != 3) {
                throw EnvelopeFormatException("Ожидалось три части, разделённые точкой")
            }

            val versionPart = parts[0]
            if (!versionPart.startsWith('v')) {
                throw EnvelopeFormatException("Первая часть должна начинаться с «v»")
            }
            val version = versionPart.drop(1).toIntOrNull()
                ?: throw EnvelopeFormatException("Не разобрана версия: $versionPart")
            if (version != CURRENT_VERSION) {
                throw EnvelopeFormatException(
                    "Формат версии $version не поддерживается этой сборкой",
                )
            }

            val nonce: ByteArray
            val ciphertext: ByteArray
            try {
                nonce = parts[1].fromB64()
                ciphertext = parts[2].fromB64()
            } catch (e: IllegalArgumentException) {
                throw EnvelopeFormatException("Повреждён base64: ${e.message}")
            }

            if (nonce.size != NONCE_LENGTH) {
                throw EnvelopeFormatException(
                    "Nonce должен быть $NONCE_LENGTH байт, получено ${nonce.size}",
                )
            }

            return Envelope(version, nonce, ciphertext)
        }

        // java.util.Base64 (а не android.util.Base64) — доступен с API 26
        // и, в отличие от андроидного, работает в обычных JVM-тестах.
        private fun ByteArray.toB64(): String =
            Base64.getEncoder().encodeToString(this)

        private fun String.fromB64(): ByteArray =
            Base64.getDecoder().decode(this)
    }
}

class EnvelopeFormatException(message: String) : IllegalArgumentException(message)
