package app.monolith.data.sync

import app.monolith.domain.model.Item

/**
 * Разрешение конфликтов слияния.
 *
 * Правило — last-write-wins по `updated_at`, **но проигравшая версия
 * не теряется**: её пароль уходит в историю с пометкой `SYNC_CONFLICT`,
 * и в списке у записи появляется бейдж «есть конфликтующая версия».
 *
 * Это не перестраховка. Молча затереть пароль в менеджере паролей — самый
 * быстрый способ навсегда потерять доступ к аккаунту: пользователь узнает
 * о подмене только тогда, когда сайт откажется его пускать, и восстановить
 * будет уже нечего. Настоящие менеджеры так не делают.
 */
class ConflictResolver {

    /** Что делать с парой «локальная версия — серверная версия». */
    sealed interface Resolution {
        /** Локальная свежее: отправляем её, серверную кладём в историю. */
        data class KeepLocal(val loser: Item) : Resolution

        /** Серверная свежее: принимаем её, локальную кладём в историю. */
        data class TakeRemote(val winner: Item, val loser: Item) : Resolution

        /** Различий нет — трогать нечего. */
        data object Identical : Resolution
    }

    fun resolve(local: Item, remote: Item): Resolution = when {
        // Надгробие всегда сильнее правки: иначе удалённая на телефоне
        // запись воскресала бы при следующем обмене с планшета.
        remote.isDeleted && !local.isDeleted -> Resolution.TakeRemote(remote, local)
        local.isDeleted && !remote.isDeleted -> Resolution.KeepLocal(remote)

        contentEquals(local, remote) -> Resolution.Identical

        remote.updatedAt > local.updatedAt -> Resolution.TakeRemote(remote, local)
        else -> Resolution.KeepLocal(remote)
    }

    /**
     * Сравнение по существу.
     *
     * Ревизия и флаг отправки не в счёт: они меняются при каждом обмене,
     * и по ним любые две версии выглядели бы разными.
     */
    private fun contentEquals(a: Item, b: Item): Boolean =
        a.title == b.title &&
            a.username == b.username &&
            a.password == b.password &&
            a.url == b.url &&
            a.note == b.note &&
            a.totpSecret == b.totpSecret &&
            a.isFavorite == b.isFavorite &&
            a.folderId == b.folderId &&
            a.customFields == b.customFields
}
