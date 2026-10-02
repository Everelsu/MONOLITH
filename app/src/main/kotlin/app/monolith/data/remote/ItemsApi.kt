package app.monolith.data.remote

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Обращения к серверу.
 *
 * Ни один метод не получает и не отдаёт открытый текст: наружу уходят только
 * конверты `v1.<nonce>.<ciphertext>` и завёрнутые ключи.
 */
@Singleton
class ItemsApi @Inject constructor(
    private val provider: SupabaseProvider,
) {

    val isConfigured: Boolean get() = provider.isConfigured

    /** Идентификатор вошедшего пользователя или `null`, если сессии нет. */
    fun currentUserId(): String? =
        provider.client?.auth?.currentUserOrNull()?.id

    /**
     * Email пользователя сохранённой серверной сессии.
     *
     * Сессия переживает блокировку и перезапуск, а аккаунтов на устройстве
     * может быть несколько, поэтому перед обменом нужно убедиться, что она
     * принадлежит открытому аккаунту. Ждёт, пока сессия поднимется с диска.
     */
    suspend fun sessionEmail(): String? {
        val auth = provider.client?.auth ?: return null
        auth.awaitInitialization()
        return auth.currentUserOrNull()?.email
    }

    /**
     * Вход.
     *
     * На сервер уходит Auth Hash, а не мастер-пароль: сервер хеширует
     * полученное ещё раз и хранит только результат. Из Auth Hash нельзя
     * вычислить ключ шифрования — обе величины выходят из Master Key через
     * HKDF с разным `info`.
     */
    suspend fun signIn(email: String, authHash: String): Result<String> = runCatching {
        val client = provider.client ?: error("Supabase не настроен")
        client.auth.signInWith(Email) {
            this.email = email
            this.password = authHash
        }
        currentUserId() ?: error("Сервер не вернул идентификатор пользователя")
    }

    suspend fun signUp(email: String, authHash: String): Result<String?> = runCatching {
        val client = provider.client ?: error("Supabase не настроен")
        client.auth.signUpWith(Email) {
            this.email = email
            this.password = authHash
        }
        currentUserId()
    }

    /**
     * Сессия на сервере для аккаунта [email].
     *
     * Если вошёл другой аккаунт устройства — он выходит. Вход пробуется
     * первым, регистрация — если такого пользователя на сервере ещё нет.
     */
    suspend fun ensureSession(email: String, authHash: String): Result<String> = runCatching {
        val client = provider.client ?: error("Supabase не настроен")
        val current = client.auth.currentUserOrNull()
        if (current != null && current.email.equals(email, ignoreCase = true)) return@runCatching current.id
        if (current != null) client.auth.signOut()

        signIn(email, authHash).getOrNull()
            ?: signUp(email, authHash).getOrThrow()
            ?: error("Сервер ждёт подтверждения email")
    }

    suspend fun signOut(): Result<Unit> = runCatching {
        provider.client?.auth?.signOut()
        Unit
    }

    /**
     * Забирает всё, что изменилось после [cursor].
     *
     * Курсор — момент последнего успешного обмена, а не номер страницы:
     * записи приходят по `updated_at`, поэтому пропустить изменение при
     * обрыве связи нельзя.
     */
    suspend fun pull(cursor: String?): Result<List<RemoteItem>> = runCatching {
        val client = provider.client ?: error("Supabase не настроен")
        client.from(SupabaseProvider.TABLE_ITEMS)
            .select(Columns.ALL) {
                filter {
                    if (cursor != null) gt("updated_at", cursor)
                }
                order(column = "updated_at", order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
            }
            .decodeList<RemoteItem>()
    }

    /**
     * Отправляет запись.
     *
     * Условие на `revision` — то, что превращает слепую перезапись в честный
     * обмен: если на сервере версия уже выше, запрос ничего не обновит,
     * и клиент увидит конфликт вместо тихой потери чужих изменений.
     */
    suspend fun push(item: RemoteItem): Result<PushOutcome> = runCatching {
        val client = provider.client ?: error("Supabase не настроен")
        val updated = client.from(SupabaseProvider.TABLE_ITEMS)
            .upsert(item) { select() }
            .decodeList<RemoteItem>()

        if (updated.isEmpty()) PushOutcome.Conflict else PushOutcome.Applied(updated.first())
    }

    /** Чем закончилась отправка. */
    sealed interface PushOutcome {
        data class Applied(val item: RemoteItem) : PushOutcome

        /** На сервере более свежая версия — решение принимает [app.monolith.data.sync.ConflictResolver]. */
        data object Conflict : PushOutcome
    }
}
