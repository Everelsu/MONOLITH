package app.monolith.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Подписи типов записей.
 *
 * Тест выглядит мелочью, но закрывает конкретную ошибку: чипы фильтра
 * получали множественное число приписыванием «ы» к названию, и на экране
 * стояли «Картаы», «Заметкаы» и «Личностьы».
 */
class ItemTypeTest {

    @Test
    fun `множественное число задано явно, а не приписыванием окончания`() {
        val expected = mapOf(
            ItemType.LOGIN to "Логины",
            ItemType.CARD to "Карты",
            ItemType.NOTE to "Заметки",
            ItemType.IDENTITY to "Личности",
        )

        ItemType.entries.forEach { type ->
            assertThat(type.pluralLabel).isEqualTo(expected.getValue(type))
        }
    }

    @Test
    fun `склейка с окончанием ломает три типа из четырёх`() {
        // Именно поэтому подписи заданы полем, а не выводятся из label.
        // На «Логине» приписывание «ы» случайно срабатывает — и ровно из-за
        // этого совпадения ошибка и прожила до первого запуска.
        assertThat(ItemType.LOGIN.label + "ы").isEqualTo(ItemType.LOGIN.pluralLabel)

        listOf(ItemType.CARD, ItemType.NOTE, ItemType.IDENTITY).forEach { type ->
            assertThat(type.label + "ы").isNotEqualTo(type.pluralLabel)
        }
    }

    @Test
    fun `у каждого типа заполнены все подписи и глиф`() {
        ItemType.entries.forEach { type ->
            assertThat(type.label).isNotEmpty()
            assertThat(type.pluralLabel).isNotEmpty()
            assertThat(type.glyph).isNotEmpty()
            assertThat(type.secretLabel).isNotEmpty()
            assertThat(type.principalLabel).isNotEmpty()
        }
    }

    @Test
    fun `подпись секретного поля зависит от типа`() {
        // У карты это PIN, у заметки — текст: одна таблица, разные подписи.
        assertThat(ItemType.LOGIN.secretLabel).isEqualTo("Пароль")
        assertThat(ItemType.CARD.secretLabel).isEqualTo("PIN")
        assertThat(ItemType.NOTE.secretLabel).isEqualTo("Текст")

        assertThat(ItemType.CARD.principalLabel).isEqualTo("Номер")
        assertThat(ItemType.IDENTITY.principalLabel).isEqualTo("ФИО")
    }

    @Test
    fun `неизвестное значение из базы не роняет разбор`() {
        // В базе тип лежит строкой, и запись из будущей версии не должна
        // ронять список.
        assertThat(ItemType.fromName("МУСОР")).isEqualTo(ItemType.LOGIN)
        assertThat(ItemType.fromName("CARD")).isEqualTo(ItemType.CARD)
    }
}
