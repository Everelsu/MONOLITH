package app.monolith.domain.usecase

import app.monolith.domain.model.HealthIssueKind
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.RiskLevel
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Health Score на фикстурах.
 *
 * Формула из ТЗ: 100 − 5×утечки − 4×повторы − 3×слабые − 2×старые.
 * Штрафы складываются, потому что беды складываются: `qwerty123` на трёх
 * сайтах, не менявшийся два года, действительно хуже каждой из проблем
 * по отдельности.
 */
class CalculateVaultHealthTest {

    private val now = 1_800_000_000_000L
    private val calculate = CalculateVaultHealth(BreachIndex.EMPTY)

    @Test
    fun `пустое хранилище здорово по умолчанию`() {
        val health = calculate(emptyList(), emptySet(), null, now)

        assertThat(health.score).isEqualTo(100)
        assertThat(health.issues).isEmpty()
    }

    @Test
    fun `безупречное хранилище получает сто`() {
        val items = List(5) { index ->
            item(id = "i$index", password = "kQ7#mR2\$vT9!xL$index", score = 95)
        }

        val health = calculate(items, emptySet(), null, now)

        assertThat(health.score).isEqualTo(100)
        assertThat(health.issues).isEmpty()
    }

    @Test
    fun `слабые пароли снимают по три очка каждый`() {
        val items = List(4) { index -> item(id = "w$index", score = 20) }

        val health = calculate(items, emptySet(), null, now)

        assertThat(health.score).isEqualTo(100 - 3 * 4)
        assertThat(health.issue(HealthIssueKind.WEAK)?.count).isEqualTo(4)
    }

    @Test
    fun `повторяющиеся пароли снимают по четыре очка`() {
        val shared = "monolith2024"
        val items = listOf(
            item(id = "a", password = shared, score = 70),
            item(id = "b", password = shared, score = 70),
            item(id = "c", password = "kQ7#mR2\$vT9!xL4w", score = 95),
        )

        val health = calculate(items, setOf(shared), null, now)

        assertThat(health.score).isEqualTo(100 - 4 * 2)
        assertThat(health.issue(HealthIssueKind.REUSED)?.itemIds).containsExactly("a", "b")
    }

    @Test
    fun `пароль старше 180 дней снимает два очка`() {
        val stale = now - 200L * Item.MILLIS_PER_DAY
        val items = listOf(
            item(id = "old", score = 90, passwordUpdatedAt = stale),
            item(id = "fresh", score = 90, passwordUpdatedAt = now),
        )

        val health = calculate(items, emptySet(), null, now)

        assertThat(health.score).isEqualTo(100 - 2)
        assertThat(health.issue(HealthIssueKind.STALE)?.itemIds).containsExactly("old")
    }

    @Test
    fun `штрафы складываются на одной записи`() {
        val shared = "qwerty"
        val stale = now - 400L * Item.MILLIS_PER_DAY
        val items = listOf(
            item(id = "bad", password = shared, score = 10, passwordUpdatedAt = stale),
            item(id = "twin", password = shared, score = 10, passwordUpdatedAt = stale),
        )

        val health = calculate(items, setOf(shared), null, now)

        // 2 повтора × 4 + 2 слабых × 3 + 2 старых × 2 = 18
        assertThat(health.score).isEqualTo(100 - 18)
    }

    @Test
    fun `счёт не уходит ниже нуля`() {
        val items = List(60) { index -> item(id = "i$index", score = 5) }

        val health = calculate(items, emptySet(), null, now)

        assertThat(health.score).isEqualTo(0)
    }

    @Test
    fun `заметки и личности не учитываются в стойкости`() {
        val items = listOf(
            item(id = "note", type = ItemType.NOTE, password = "код подъезда 4821", score = 10),
            item(id = "id", type = ItemType.IDENTITY, password = "45 14 ******", score = 10),
        )

        val health = calculate(items, emptySet(), null, now)

        // Считать «слабым» номер паспорта бессмысленно.
        assertThat(health.score).isEqualTo(100)
        assertThat(health.totalItems).isEqualTo(2)
    }

    @Test
    fun `распределение по уровням совпадает с числом записей`() {
        val items = listOf(
            item(id = "a", score = 20),
            item(id = "b", score = 50),
            item(id = "c", score = 70),
            item(id = "d", score = 95),
            item(id = "e", score = 98),
        )

        val health = calculate(items, emptySet(), null, now)

        assertThat(health.buckets.first { it.level == RiskLevel.CRITICAL }.count).isEqualTo(1)
        assertThat(health.buckets.first { it.level == RiskLevel.HIGH }.count).isEqualTo(1)
        assertThat(health.buckets.first { it.level == RiskLevel.MEDIUM }.count).isEqualTo(1)
        assertThat(health.buckets.first { it.level == RiskLevel.LOW }.count).isEqualTo(2)
    }

    @Test
    fun `починка пароля поднимает счёт`() {
        val before = calculate(listOf(item(id = "x", score = 15)), emptySet(), null, now)
        val after = calculate(listOf(item(id = "x", score = 95)), emptySet(), null, now)

        assertThat(after.score).isGreaterThan(before.score)
    }

    @Test
    fun `вердикт соответствует счёту`() {
        assertThat(calculate(List(20) { item("i$it", score = 5) }, emptySet(), null, now).verdict)
            .isEqualTo("требует внимания")
        assertThat(calculate(emptyList(), emptySet(), null, now).verdict).isEqualTo("в порядке")
    }

    @Test
    fun `отметка о тревожном входе доходит до экрана`() {
        val duressAt = now - 3_600_000

        val health = calculate(emptyList(), emptySet(), duressAt, now)

        assertThat(health.duressAt).isEqualTo(duressAt)
    }

    private fun item(
        id: String,
        type: ItemType = ItemType.LOGIN,
        password: String = "пароль-$id",
        score: Int = 50,
        passwordUpdatedAt: Long = now,
    ) = Item(
        id = id,
        vaultId = 1,
        folderId = null,
        type = type,
        title = "Запись $id",
        username = "user",
        password = password,
        url = null,
        note = null,
        totpSecret = null,
        customFields = emptyList(),
        strengthScore = score,
        isFavorite = false,
        createdAt = now,
        updatedAt = now,
        passwordUpdatedAt = passwordUpdatedAt,
        deletedAt = null,
        revision = 0,
        isDirty = false,
    )
}
