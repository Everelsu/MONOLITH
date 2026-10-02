package app.monolith.core.crypto

import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Абстракция над Argon2id.
 *
 * Интерфейс нужен ровно для одного: в тестах подменить настоящий KDF быстрым
 * детерминированным двойником. Ничего «своего» в криптографии приложение не
 * изобретает — под капотом референсная C-реализация Argon2 через JNI.
 */
interface Argon2Kdf {
    suspend fun derive(
        password: ByteArray,
        salt: ByteArray,
        params: KdfParams = KdfParams.STANDARD,
    ): ByteArray
}

/**
 * Боевая реализация: argon2kt → JNI → референсный Argon2.
 *
 * Расчёт с m=64 МБ занимает около секунды и полностью блокирует поток, на
 * котором выполняется. На главном потоке это замерший экран, поэтому работа
 * всегда уходит в [Dispatchers.Default] — Android-аналог «отдельного изолята»
 * из исходного ТЗ.
 */
class NativeArgon2Kdf(
    private val argon2Kt: Argon2Kt = Argon2Kt(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Argon2Kdf {

    override suspend fun derive(
        password: ByteArray,
        salt: ByteArray,
        params: KdfParams,
    ): ByteArray = withContext(dispatcher) {
        argon2Kt.hash(
            mode = Argon2Mode.ARGON2_ID,
            password = password,
            salt = salt,
            tCostInIterations = params.iterations,
            mCostInKibibyte = params.memoryKib,
            parallelism = params.parallelism,
            hashLengthInBytes = params.length,
        ).rawHashAsByteArray()
    }
}
