package app.monolith.core.crypto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Параметры Argon2id.
 *
 * Значения по умолчанию — те же, что у Bitwarden: 64 МБ памяти делают
 * офлайн-перебор дорогим даже на GPU, а на среднем телефоне один расчёт
 * занимает около 0,7 с — терпимо для разовой разблокировки.
 *
 * Параметры хранятся вместе с профилем и приходят с сервера: если через год
 * поднять память до 128 МБ, старые аккаунты продолжат открываться со своими
 * значениями.
 */
@Serializable
data class KdfParams(
    /** Память в КиБ. 65536 КиБ = 64 МБ. */
    @SerialName("kdf_memory") val memoryKib: Int = DEFAULT_MEMORY_KIB,
    /** Число проходов (t). */
    @SerialName("kdf_iterations") val iterations: Int = DEFAULT_ITERATIONS,
    /** Число потоков (p). */
    @SerialName("kdf_parallelism") val parallelism: Int = DEFAULT_PARALLELISM,
    /** Длина выходного ключа в байтах. */
    @SerialName("kdf_length") val length: Int = DEFAULT_LENGTH,
) {
    override fun toString(): String =
        "Argon2id(m=${memoryKib}KiB, t=$iterations, p=$parallelism)"

    companion object {
        const val DEFAULT_MEMORY_KIB = 65536
        const val DEFAULT_ITERATIONS = 3
        const val DEFAULT_PARALLELISM = 2
        const val DEFAULT_LENGTH = 32

        val STANDARD = KdfParams()

    }
}
