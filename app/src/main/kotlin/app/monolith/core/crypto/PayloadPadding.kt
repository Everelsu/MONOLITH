package app.monolith.core.crypto

import java.nio.ByteBuffer

/**
 * Паддинг полезной нагрузки до кратности [BLOCK_SIZE] байт.
 *
 * Сервер видит размер каждого `payload`. Без паддинга по одному размеру можно
 * отличить короткую заметку от записи с длинным паролем и произвольными
 * полями — это метаданные, которых у zero-knowledge хранилища быть не должно.
 * Округление до 256 байт стоит копейки и закрывает утечку.
 *
 * Формат: `[4 байта длины BE][данные][нули до границы блока]`.
 */
object PayloadPadding {

    const val BLOCK_SIZE = 256
    private const val HEADER_SIZE = 4

    fun pad(data: ByteArray): ByteArray {
        val total = HEADER_SIZE + data.size
        val paddedSize = ((total + BLOCK_SIZE - 1) / BLOCK_SIZE) * BLOCK_SIZE
        return ByteBuffer.allocate(paddedSize)
            .putInt(data.size)
            .put(data)
            .array()
    }

    fun unpad(padded: ByteArray): ByteArray {
        require(padded.size >= HEADER_SIZE) { "Блок короче заголовка длины" }
        val buffer = ByteBuffer.wrap(padded)
        val length = buffer.int
        require(length >= 0 && length <= padded.size - HEADER_SIZE) {
            "Длина $length выходит за границы блока"
        }
        return ByteArray(length).also(buffer::get)
    }
}
