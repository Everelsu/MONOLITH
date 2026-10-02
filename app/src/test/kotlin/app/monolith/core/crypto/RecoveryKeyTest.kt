package app.monolith.core.crypto

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Ключ восстановления.
 *
 * Его переписывают руками с бумажки, поэтому разбор обязан прощать регистр,
 * пропущенные дефисы и путаницу `I`/`1`, `O`/`0` — и при этом отвергать
 * настоящую опечатку.
 */
class RecoveryKeyTest {

    private val crypto = CryptoService()

    @Test
    fun `сгенерированный ключ разбирается обратно`() {
        repeat(SAMPLE_SIZE) {
            val key = RecoveryKey.generate(crypto)
            val parsed = RecoveryKey.parse(key)

            assertThat(parsed).hasLength(RecoveryKey.ENTROPY_BYTES)
            assertThat(RecoveryKey.format(parsed)).isEqualTo(key)
        }
    }

    @Test
    fun `формат — префикс MNLT и семь групп по четыре символа`() {
        val key = RecoveryKey.generate(crypto)
        val groups = key.split('-')

        assertThat(groups.first()).isEqualTo("MNLT")
        assertThat(groups).hasSize(8)
        groups.drop(1).forEach { group -> assertThat(group).hasLength(4) }
    }

    @Test
    fun `в ключе нет символов, которые путаются при переписывании`() {
        repeat(SAMPLE_SIZE) {
            val body = RecoveryKey.generate(crypto).removePrefix("MNLT-").replace("-", "")

            // Crockford Base32: без I, L, O, U.
            assertThat(body.any { it in "ILOU" }).isFalse()
        }
    }

    @Test
    fun `разбор терпим к тому, как ключ реально переписывают`() {
        val key = RecoveryKey.generate(crypto)
        val expected = RecoveryKey.parse(key)

        val variants = listOf(
            key.lowercase(),
            key.replace("-", ""),
            "  $key  ",
            key.replace("0", "O").replace("1", "I"),
        )

        variants.forEach { variant ->
            assertThat(RecoveryKey.parse(variant)).isEqualTo(expected)
        }
    }

    @Test
    fun `испорченный ключ отвергается`() {
        listOf(
            "",
            "MNLT-1234",
            "MNLT-1234-5678-9ABC-DEFG-HJKM-NPQR-STVW-EXTRA",
            "MNLT-!!!!-????-####-$$$$-%%%%-&&&&",
        ).forEach { broken ->
            assertThat(RecoveryKey.isWellFormed(broken)).isFalse()
        }
    }

    @Test
    fun `два ключа подряд не совпадают`() {
        val keys = List(SAMPLE_SIZE) { RecoveryKey.generate(crypto) }

        assertThat(keys.toSet()).hasSize(SAMPLE_SIZE)
    }

    @Test
    fun `ключ восстановления разворачивает тот же User Key`() {
        val userKey = crypto.newKey()
        val recoveryKey = RecoveryKey.generate(crypto)

        // Регистрация: заворачиваем User Key ключом восстановления.
        val wrapping = RecoveryKey.wrappingKey(crypto, RecoveryKey.parse(recoveryKey))
        val wrapped = crypto.wrapKey(wrapping, userKey)

        // Восстановление: пользователь ввёл ключ с бумажки, возможно в нижнем
        // регистре и без дефисов.
        val typed = recoveryKey.lowercase().replace("-", "")
        val recovered = crypto.unwrapKey(
            RecoveryKey.wrappingKey(crypto, RecoveryKey.parse(typed)),
            wrapped,
        )

        assertThat(recovered).isEqualTo(userKey)
    }

    @Test
    fun `чужой ключ восстановления не разворачивает User Key`() {
        val userKey = crypto.newKey()
        val wrapped = crypto.wrapKey(
            RecoveryKey.wrappingKey(crypto, RecoveryKey.parse(RecoveryKey.generate(crypto))),
            userKey,
        )

        val other = RecoveryKey.wrappingKey(crypto, RecoveryKey.parse(RecoveryKey.generate(crypto)))

        assertThat(runCatching { crypto.unwrapKey(other, wrapped) }.isFailure).isTrue()
    }

    private companion object {
        const val SAMPLE_SIZE = 50
    }
}
