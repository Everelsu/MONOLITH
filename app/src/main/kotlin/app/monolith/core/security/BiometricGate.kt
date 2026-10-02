package app.monolith.core.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import app.monolith.data.account.AccountRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Доступность биометрии на устройстве. */
enum class BiometricAvailability {
    AVAILABLE,
    NO_HARDWARE,
    NOT_ENROLLED,
    UNAVAILABLE,
    ;

    val isUsable: Boolean get() = this == AVAILABLE
}

/**
 * Разблокировка отпечатком.
 *
 * Обычная проверка биометрии отвечает только «да» или «нет» — и этого мало:
 * на устройстве с root такой ответ подделывается, а данные при этом уже
 * расшифрованы. Здесь биометрия не разрешает вход, а **отпирает ключ
 * Android Keystore**, которым завёрнут материал сессии. Без успешной
 * проверки ключ не выдаётся аппаратным хранилищем, и разворачивать нечего.
 *
 * Ключ помечен `setInvalidatedByBiometricEnrollment`: стоит добавить в системе
 * новый отпечаток — и он становится непригоден. Иначе тот, кто получил
 * разблокированный телефон, добавил бы свой палец и открыл хранилище.
 */
@Singleton
class BiometricGate @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val registry: AccountRegistry,
) {

    fun availability(): BiometricAvailability =
        when (BiometricManager.from(context).canAuthenticate(AUTHENTICATORS)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE,
            -> BiometricAvailability.NO_HARDWARE

            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NOT_ENROLLED
            else -> BiometricAvailability.UNAVAILABLE
        }

    fun isEnabled(accountId: String): Boolean = registry.biometricPayload(accountId) != null

    /**
     * Включает биометрию: заворачивает материал сессии ключом из Keystore.
     *
     * Мастер-пароль сюда не попадает и не сохраняется нигде — заворачиваются
     * только ключ базы и User Key, которых достаточно для работы, но
     * недостаточно, чтобы сменить мастер-пароль.
     */
    suspend fun enable(
        activity: FragmentActivity,
        accountId: String,
        vaultId: Long,
        databaseKey: ByteArray,
        userKey: ByteArray,
    ): Boolean {
        val cipher = runCatching {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, createKey(alias(accountId)))
            }
        }.getOrNull() ?: return false

        val authenticated = authenticate(
            activity = activity,
            cipher = cipher,
            title = "Включить вход по биометрии",
            subtitle = "Ключ хранилища будет защищён датчиком устройства",
        ) ?: return false

        val encrypted = runCatching { authenticated.doFinal(databaseKey + userKey) }
            .getOrNull() ?: return false
        registry.saveBiometricPayload(
            accountId,
            listOf(vaultId.toString(), encode(authenticated.iv), encode(encrypted))
                .joinToString(PAYLOAD_SEPARATOR),
        )
        return true
    }

    fun disable(accountId: String) {
        registry.saveBiometricPayload(accountId, null)
        runCatching { keyStore().deleteEntry(alias(accountId)) }
    }

    /** Материал сессии, полученный после успешной биометрии. */
    data class UnlockedKeys(val vaultId: Long, val databaseKey: ByteArray, val userKey: ByteArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is UnlockedKeys) return false
            return vaultId == other.vaultId &&
                databaseKey.contentEquals(other.databaseKey) &&
                userKey.contentEquals(other.userKey)
        }

        override fun hashCode(): Int =
            31 * databaseKey.contentHashCode() + userKey.contentHashCode()
    }

    /**
     * Разворачивает материал сессии после проверки отпечатка.
     *
     * Возвращает `null`, если пользователь отменил проверку или ключ Keystore
     * стал непригоден — например, в системе добавили новый отпечаток.
     */
    suspend fun unlock(activity: FragmentActivity, accountId: String): UnlockedKeys? {
        val stored = registry.biometricPayload(accountId) ?: return null
        val parts = stored.split(PAYLOAD_SEPARATOR)
        if (parts.size != 3) return null

        val vaultId = parts[0].toLongOrNull() ?: return null
        val iv = decode(parts[1])
        val payload = decode(parts[2])

        val cipher = try {
            val key = existingKey(alias(accountId)) ?: return null
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            // Биометрия на устройстве изменилась — вход остаётся только
            // по мастер-паролю, а сохранённый материал больше не нужен.
            disable(accountId)
            return null
        } catch (_: Exception) {
            return null
        }

        val authenticated = authenticate(
            activity = activity,
            cipher = cipher,
            title = "Разблокировать MONOLITH",
            subtitle = "Подтвердите вход отпечатком",
        ) ?: return null

        val decrypted = runCatching { authenticated.doFinal(payload) }.getOrNull() ?: return null
        val keyLength = AccountRegistry.DB_KEY_LENGTH
        if (decrypted.size < keyLength * 2) return null

        return UnlockedKeys(
            vaultId = vaultId,
            databaseKey = decrypted.copyOfRange(0, keyLength),
            userKey = decrypted.copyOfRange(keyLength, keyLength * 2),
        )
    }

    /** Обёртка над [BiometricPrompt] в виде suspend-функции. */
    private suspend fun authenticate(
        activity: FragmentActivity,
        cipher: Cipher,
        title: String,
        subtitle: String,
    ): Cipher? = suspendCancellableCoroutine { continuation ->
        val prompt = BiometricPrompt(
            activity,
            androidx.core.content.ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) continuation.resume(result.cryptoObject?.cipher)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) continuation.resume(null)
                }

                // onAuthenticationFailed — это «палец не распознан», а не отказ:
                // системный диалог остаётся открытым и ждёт следующей попытки.
            },
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Мастер-пароль")
            .setAllowedAuthenticators(AUTHENTICATORS)
            .setConfirmationRequired(false)
            .build()

        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        continuation.invokeOnCancellation { prompt.cancelAuthentication() }
    }

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(KEYSTORE).apply { load(null) }

    /** У каждого аккаунта свой ключ Keystore: выключение биометрии в одном не трогает другие. */
    private fun alias(accountId: String) = "$KEY_ALIAS_PREFIX$accountId"

    private fun existingKey(alias: String): SecretKey? =
        keyStore().getKey(alias, null) as? SecretKey

    private fun createKey(alias: String): SecretKey {
        runCatching { keyStore().deleteEntry(alias) }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                // Новый отпечаток в системе делает ключ непригодным.
                .setInvalidatedByBiometricEnrollment(true)
                .apply {
                    // Пока телефон заблокирован, ключ недоступен даже системе.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setUnlockedDeviceRequired(true)
                }
                .build(),
        )
        return generator.generateKey()
    }

    private fun encode(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(bytes)

    private fun decode(value: String): ByteArray =
        Base64.getDecoder().decode(value)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS_PREFIX = "monolith_biometric_"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val PAYLOAD_SEPARATOR = ":"
        const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG
    }
}
