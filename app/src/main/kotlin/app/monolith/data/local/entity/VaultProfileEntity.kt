package app.monolith.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Профиль хранилища: основной и «второе дно».
 *
 * Здесь лежит только то, что имеет смысл читать **после** расшифровки базы:
 * принадлежность записей, привязка к серверу, дата создания. Ключевой материал
 * (соль KDF, параметры Argon2, verifier, завёрнутые ключи) хранится отдельно,
 * в [app.monolith.data.account.AccountRegistry].
 *
 * Причина — курица и яйцо: чтобы понять, каким профилем открывается введённый
 * пароль, нужны соль и verifier, а чтобы прочитать их из этой таблицы, база
 * уже должна быть расшифрована тем самым паролем. В исходной схеме эти поля
 * стояли внутри `vault_profile`, и открыть хранилище по ней было бы нельзя.
 *
 * У [remoteUserId] значение `null` означает локальный профиль, который не
 * синхронизируется вообще. Именно так устроен тревожный: уходи он на сервер,
 * само его существование вычислялось бы по трафику.
 */
@Entity(tableName = "vault_profile")
data class VaultProfileEntity(
    @PrimaryKey
    val id: Long,

    /** `MAIN` или `DECOY`. */
    val type: String,

    @ColumnInfo(name = "remote_user_id")
    val remoteUserId: String?,

    /** Нормализованный адрес — из него выводится соль KDF. */
    val email: String,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
