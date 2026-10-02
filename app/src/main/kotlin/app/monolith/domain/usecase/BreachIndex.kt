package app.monolith.domain.usecase

import android.content.Context
import java.security.MessageDigest

/**
 * Офлайн-проверка пароля по списку утечек.
 *
 * Никаких запросов к HIBP и вообще к сети: проверять пароли через интернет
 * в приложении, которое обещает, что пароли его не покидают, — противоречие,
 * которого быть не должно. Даже k-anonymity здесь лишняя, потому что сам факт
 * запроса выдаёт, что у пользователя есть учётка с таким префиксом хеша.
 *
 * Формат индекса: отсортированный массив первых 8 байт SHA-256 каждого из
 * 100 000 самых частых паролей. Полных паролей в приложении нет, восстановить
 * их из префиксов нельзя, файл занимает около 800 КБ, а поиск — двоичный,
 * то есть 17 сравнений на проверку.
 *
 * Индекс собирается задачей `./gradlew :app:generateBreachIndex`.
 */
class BreachIndex(private val prefixes: ByteArray) {

    init {
        require(prefixes.size % PREFIX_LENGTH == 0) {
            "Повреждён индекс утечек: размер не кратен $PREFIX_LENGTH"
        }
    }

    val size: Int get() = prefixes.size / PREFIX_LENGTH

    /** Встречается ли пароль в списке утечек. */
    fun contains(password: String): Boolean {
        if (password.isEmpty()) return false
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(password.toByteArray(Charsets.UTF_8))
        return indexOf(digest) >= 0
    }

    /** Двоичный поиск по префиксу. Возвращает позицию или отрицательное число. */
    private fun indexOf(digest: ByteArray): Int {
        var low = 0
        var high = size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val cmp = compareAt(mid, digest)
            when {
                cmp < 0 -> low = mid + 1
                cmp > 0 -> high = mid - 1
                else -> return mid
            }
        }
        return -(low + 1)
    }

    /** Сравнивает запись [index] с началом [digest] без выделения массивов. */
    private fun compareAt(index: Int, digest: ByteArray): Int {
        val offset = index * PREFIX_LENGTH
        for (i in 0 until PREFIX_LENGTH) {
            val diff = (prefixes[offset + i].toInt() and 0xFF) - (digest[i].toInt() and 0xFF)
            if (diff != 0) return diff
        }
        return 0
    }

    companion object {
        const val PREFIX_LENGTH = 8
        private const val ASSET_PATH = "breach/top100k.bin"

        /**
         * Загружает индекс из ассетов.
         *
         * 800 КБ целиком в память — сознательный размен: держать файл открытым
         * и читать со случайным доступом означало бы обращение к диску на
         * каждое из 17 сравнений, а экран «Здоровье» проверяет разом все записи.
         */
        fun load(context: Context): BreachIndex =
            context.assets.open(ASSET_PATH).use { input ->
                BreachIndex(input.readBytes())
            }

        /** Пустой индекс — для тестов и на случай отсутствия ассета. */
        val EMPTY = BreachIndex(ByteArray(0))
    }
}
