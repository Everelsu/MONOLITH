package app.monolith.data.remote

import app.monolith.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Клиент Supabase.
 *
 * Ключи берутся из `local.properties` через `BuildConfig` и в репозиторий
 * не попадают. Если они не заданы — [isConfigured] возвращает `false`,
 * и приложение работает целиком офлайн: синхронизация в нём опциональна,
 * а не обязательна.
 *
 * Публикуемый здесь anon-ключ не секрет: доступ к данным разграничивают
 * политики RLS на стороне Postgres, а не тайна ключа. Он всё равно вынесен
 * из репозитория — чтобы чужой проект не оказался в чужих руках вместе
 * с исходниками.
 */
@Singleton
class SupabaseProvider @Inject constructor() {

    val isConfigured: Boolean =
        BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_ANON_KEY.isNotBlank()

    val client: SupabaseClient? by lazy {
        if (!isConfigured) return@lazy null
        runCatching {
            createSupabaseClient(
                supabaseUrl = BuildConfig.SUPABASE_URL,
                supabaseKey = BuildConfig.SUPABASE_ANON_KEY,
            ) {
                install(Auth)
                install(Postgrest)
            }
        }.getOrNull()
    }

    companion object {
        const val TABLE_ITEMS = "items"
    }
}
