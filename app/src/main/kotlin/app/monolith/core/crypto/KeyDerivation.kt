package app.monolith.core.crypto

import java.security.MessageDigest

/**
 * Иерархия ключей MONOLITH — трёхуровневая, как у Bitwarden и 1Password.
 *
 * ```
 * Мастер-пароль + email (соль)
 *    │
 *    ├─► Argon2id ──► Master Key (32 Б, только в RAM, устройство не покидает)
 *    │        │
 *    │        ├─► HKDF("auth")    ──► Auth Hash ──────► на сервер
 *    │        ├─► HKDF("wrap")    ──► Stretched Key ──► шифрует User Key
 *    │        ├─► HKDF("localdb") ──► ключ SQLCipher
 *    │        └─► HKDF("verify")  ──► verifier для локальной проверки пароля
 *    │
 *    └── User Key (32 Б, случайный, создаётся один раз при регистрации)
 *            ├─► шифрует Item Key каждой записи
 *            └─► шифрует приватный ключ X25519 (для шаринга)
 * ```
 *
 * Зачем уровни:
 * * **User Key отдельно от мастер-пароля** — смена мастер-пароля
 *   перешифровывает ровно один блоб, а не все записи;
 * * **Item Key на каждую запись** — иначе шаринг невозможен: отдать
 *   получателю User Key значит отдать всё хранилище;
 * * **Auth Hash отдельно от ключа шифрования** — сервер проверяет,
 *   что это вы, но не получает материал, из которого выводится ключ.
 *   Обе величины выходят из Master Key через HKDF с разным `info`,
 *   и вычислить одну из другой нельзя.
 */
class KeyDerivation(
    private val kdf: Argon2Kdf,
    private val crypto: CryptoService,
) {

    /**
     * Master Key из мастер-пароля.
     *
     * Значение существует только в оперативной памяти и никогда не пишется
     * ни на диск, ни на сервер.
     */
    suspend fun deriveMasterKey(
        masterPassword: String,
        salt: ByteArray,
        params: KdfParams = KdfParams.STANDARD,
    ): ByteArray = kdf.derive(
        password = masterPassword.toByteArray(Charsets.UTF_8),
        salt = salt,
        params = params,
    )

    /** Уходит на сервер; тот хеширует его ещё раз и хранит только результат. */
    fun authHash(masterKey: ByteArray): ByteArray =
        crypto.hkdf(masterKey, INFO_AUTH)

    /** Ключ, которым заворачивается User Key. */
    fun stretchedKey(masterKey: ByteArray): ByteArray =
        crypto.hkdf(masterKey, INFO_WRAP)

    /**
     * Значение для локальной проверки «этот ли пароль открывает этот профиль».
     *
     * Хранится в `vault_profile.verifier`. Из него нельзя получить ни Master
     * Key, ни ключ базы — это отдельная ветка HKDF.
     */
    fun verifier(masterKey: ByteArray): ByteArray =
        crypto.hkdf(masterKey, INFO_VERIFY)

    companion object {
        private const val INFO_AUTH = "monolith:auth:v1"
        private const val INFO_WRAP = "monolith:wrap:v1"
        private const val INFO_VERIFY = "monolith:verify:v1"

        /**
         * Соль KDF из email.
         *
         * Соль детерминированная — иначе вход на новом устройстве требовал бы
         * предварительного запроса к серверу, а хранилище должно открываться
         * офлайн. Берётся SHA-256 нормализованного адреса, а не сам адрес:
         * Argon2 требует соль не короче 8 байт, а короткие адреса существуют.
         */
        fun saltForEmail(email: String): ByteArray =
            MessageDigest.getInstance("SHA-256")
                .digest(normalizeEmail(email).toByteArray(Charsets.UTF_8))

        /** Пробелы по краям и регистр не должны менять ключ. */
        fun normalizeEmail(email: String): String = email.trim().lowercase()
    }
}
