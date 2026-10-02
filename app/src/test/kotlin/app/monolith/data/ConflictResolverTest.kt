package app.monolith.data

import app.monolith.data.repository.UnlockThrottle
import app.monolith.data.sync.ConflictResolver
import app.monolith.data.sync.SyncStatus
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Разрешение конфликтов слияния.
 *
 * Правило last-write-wins проверяется вместе с главным условием: проигравшая
 * версия обязана уцелеть. Молча затереть пароль в менеджере паролей — самый
 * быстрый способ навсегда потерять доступ к аккаунту.
 */
class ConflictResolverTest {

    private val resolver = ConflictResolver()
    private val now = 1_800_000_000_000L

    @Test
    fun `одинаковые версии не требуют действий`() {
        val local = item(password = "kQ7#mR2", updatedAt = now)
        val remote = item(password = "kQ7#mR2", updatedAt = now + 5_000, revision = 3)

        // Ревизия и метка времени изменились, но по существу версии совпадают.
        assertThat(resolver.resolve(local, remote))
            .isEqualTo(ConflictResolver.Resolution.Identical)
    }

    @Test
    fun `более свежая серверная версия побеждает, локальная уходит в историю`() {
        val local = item(password = "старый", updatedAt = now)
        val remote = item(password = "новый", updatedAt = now + 60_000)

        val resolution = resolver.resolve(local, remote)

        assertThat(resolution).isInstanceOf(ConflictResolver.Resolution.TakeRemote::class.java)
        val take = resolution as ConflictResolver.Resolution.TakeRemote
        assertThat(take.winner.password).isEqualTo("новый")
        assertThat(take.loser.password).isEqualTo("старый")
    }

    @Test
    fun `более свежая локальная версия побеждает, серверная уходит в историю`() {
        val local = item(password = "новый", updatedAt = now + 60_000)
        val remote = item(password = "старый", updatedAt = now)

        val resolution = resolver.resolve(local, remote)

        assertThat(resolution).isInstanceOf(ConflictResolver.Resolution.KeepLocal::class.java)
        assertThat((resolution as ConflictResolver.Resolution.KeepLocal).loser.password)
            .isEqualTo("старый")
    }

    @Test
    fun `надгробие сильнее правки и не воскресает`() {
        val local = item(password = "правка", updatedAt = now + 60_000)
        val remoteDeleted = item(password = "правка", updatedAt = now, deletedAt = now)

        val resolution = resolver.resolve(local, remoteDeleted)

        // Иначе удалённая на телефоне запись возвращалась бы при каждом
        // обмене с планшетом.
        assertThat(resolution).isInstanceOf(ConflictResolver.Resolution.TakeRemote::class.java)
        assertThat((resolution as ConflictResolver.Resolution.TakeRemote).winner.isDeleted).isTrue()
    }

    @Test
    fun `локальное удаление переживает более свежую серверную правку`() {
        val localDeleted = item(updatedAt = now, deletedAt = now)
        val remote = item(password = "правка", updatedAt = now + 60_000)

        assertThat(resolver.resolve(localDeleted, remote))
            .isInstanceOf(ConflictResolver.Resolution.KeepLocal::class.java)
    }

    private fun item(
        password: String = "пароль",
        updatedAt: Long = now,
        deletedAt: Long? = null,
        revision: Long = 1,
    ) = Item(
        id = "item-1",
        vaultId = 1,
        folderId = null,
        type = ItemType.LOGIN,
        title = "GitHub",
        username = "relsev",
        password = password,
        url = "github.com",
        note = null,
        totpSecret = null,
        customFields = emptyList(),
        strengthScore = 80,
        isFavorite = false,
        createdAt = now,
        updatedAt = updatedAt,
        passwordUpdatedAt = updatedAt,
        deletedAt = deletedAt,
        revision = revision,
        isDirty = false,
    )
}

/**
 * Ограничитель попыток.
 *
 * Argon2id делает дорогим офлайн-перебор украденной базы. На живом устройстве
 * перебор идёт через экран блокировки, и там нужен обычный счётчик.
 */
class UnlockThrottleTest {

    private var clock = 1_000_000L

    /** Диск — переменная: так видно, что состояние переживает «перезапуск». */
    private var disk = UnlockThrottle.State()

    private fun newThrottle() = UnlockThrottle(load = { disk }, save = { disk = it }).apply { now = { clock } }

    private val throttle = newThrottle()

    @Test
    fun `свежий счётчик не блокирует ввод`() {
        assertThat(throttle.blockedUntil()).isNull()
        assertThat(throttle.attemptsLeft).isEqualTo(UnlockThrottle.SOFT_LIMIT)
        assertThat(throttle.failures).isEqualTo(0)
    }

    @Test
    fun `первые ошибки не ставят паузу, пятая — на тридцать секунд`() {
        repeat(UnlockThrottle.SOFT_LIMIT - 1) { throttle.registerFailure() }
        assertThat(throttle.blockedUntil()).isNull()

        throttle.registerFailure()
        assertThat(throttle.blockedUntil()).isEqualTo(clock + 30_000L)

        clock += 30_001L
        assertThat(throttle.blockedUntil()).isNull()
    }

    @Test
    fun `паузы растут с каждой следующей ошибкой`() {
        val pauses = (UnlockThrottle.SOFT_LIMIT..UnlockThrottle.SOFT_LIMIT + 5).map(UnlockThrottle::pauseFor)

        assertThat(pauses).isInOrder()
        assertThat(pauses.last()).isEqualTo(60 * 60_000L)
    }

    @Test
    fun `перезапуск не сбрасывает счётчик`() {
        repeat(UnlockThrottle.SOFT_LIMIT) { throttle.registerFailure() }

        val restarted = newThrottle()

        assertThat(restarted.failures).isEqualTo(UnlockThrottle.SOFT_LIMIT)
        assertThat(restarted.blockedUntil()).isNotNull()
    }

    @Test
    fun `перевод часов назад не растягивает паузу`() {
        repeat(UnlockThrottle.SOFT_LIMIT) { throttle.registerFailure() }

        clock -= 365L * 24 * 60 * 60_000

        assertThat(throttle.blockedUntil()).isAtMost(clock + UnlockThrottle.pauseFor(UnlockThrottle.SOFT_LIMIT))
    }

    @Test
    fun `успешный вход сбрасывает счётчик`() {
        repeat(UnlockThrottle.SOFT_LIMIT + 3) { throttle.registerFailure() }

        throttle.reset()

        assertThat(throttle.blockedUntil()).isNull()
        assertThat(throttle.attemptsLeft).isEqualTo(UnlockThrottle.SOFT_LIMIT)
        assertThat(disk).isEqualTo(UnlockThrottle.State())
    }

    @Test
    fun `счётчик оставшихся попыток убывает`() {
        throttle.registerFailure()

        assertThat(throttle.attemptsLeft).isEqualTo(UnlockThrottle.SOFT_LIMIT - 1)
    }
}

/** Строка статуса синхронизации — то, что видит пользователь в шапке. */
class SyncStatusTest {

    @Test
    fun `статусы написаны обычным языком`() {
        assertThat(SyncStatus.Offline(3).label).isEqualTo("Нет сети · в очереди 3")
        assertThat(SyncStatus.Syncing.label).isEqualTo("Синхронизация…")
        assertThat(SyncStatus.LocalOnly.label).isEqualTo("Только на этом устройстве")
        assertThat(SyncStatus.Conflict(2).label).isEqualTo("Конфликт версий · 2")
    }

    @Test
    fun `давность последнего обмена читается по-человечески`() {
        val now = 1_800_000_000_000L

        assertThat(SyncStatus.relativeTime(now - 30_000, now)).isEqualTo("только что")
        assertThat(SyncStatus.relativeTime(now - 120_000, now)).isEqualTo("2 мин назад")
        assertThat(SyncStatus.relativeTime(now - 7_200_000, now)).isEqualTo("2 ч назад")
    }

    @Test
    fun `требующие внимания статусы отмечены уровнем`() {
        assertThat(SyncStatus.Conflict(1).severity).isEqualTo(SyncStatus.Severity.ALERT)
        assertThat(SyncStatus.Offline(1).severity).isEqualTo(SyncStatus.Severity.WARNING)
        assertThat(SyncStatus.Synced(0).severity).isEqualTo(SyncStatus.Severity.OK)
    }
}
