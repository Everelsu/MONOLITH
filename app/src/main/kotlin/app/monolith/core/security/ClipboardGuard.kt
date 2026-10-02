package app.monolith.core.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Копирование секретов в буфер обмена.
 *
 * Буфер — общесистемный: всё, что туда попало, читает любое приложение.
 * Поэтому здесь два механизма:
 *
 * * **пометка «чувствительное»** — Android 13+ не показывает содержимое
 *   во всплывающем превью, а более ранние версии хотя бы не кладут его
 *   в историю буфера;
 * * **автоочистка** — через [CLEAR_DELAY_MILLIS] значение стирается,
 *   если его к тому моменту никто не заменил.
 */
@Singleton
class ClipboardGuard @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    private val clipboard: ClipboardManager? = context.getSystemService()
    private var clearJob: Job? = null

    /**
     * Своя область, а не та, что у экрана.
     *
     * Раньше таймер очистки жил в `viewModelScope` вызывающего экрана: стоило
     * скопировать пароль и уйти назад — экран уничтожался вместе с таймером,
     * и пароль оставался в буфере навсегда.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * @param autoClear очищать ли буфер автоматически. Выключается в настройках:
     * некоторым менеджерам паролей автоочистка ломает вставку в другое приложение.
     */
    fun copySecret(
        value: String,
        autoClear: Boolean = true,
        label: String = "MONOLITH",
    ) {
        val clip = ClipData.newPlainText(label, value).apply {
            description.extras = PersistableBundle().apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    putBoolean(ClipDescriptionSensitive, true)
                } else {
                    // До Android 13 флага не существовало; ключ понимают
                    // прошивки ряда вендоров, а остальные его просто игнорируют.
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
        }
        clipboard?.setPrimaryClip(clip)

        clearJob?.cancel()
        lastSecret = value
        if (!autoClear) return
        clearJob = scope.launch {
            delay(CLEAR_DELAY_MILLIS)
            clearIfUnchanged(value)
            clearJob = null
        }
    }

    /**
     * Стирает буфер, только если там всё ещё наше значение.
     *
     * Иначе автоочистка выносила бы то, что пользователь скопировал позже
     * из другого приложения.
     */
    fun clearIfUnchanged(expected: String) {
        val clip = clipboard?.primaryClip
        // С Android 10 приложение в фоне не может прочитать буфер: primaryClip
        // приходит null. А через 30 секунд после копирования мы почти всегда
        // в фоне — человек ушёл вставлять пароль. Раньше «не прочиталось»
        // считалось «там уже не наше», и пароль оставался в буфере навсегда.
        // Не видим содержимое — стираем: последним туда писали мы.
        val current = clip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.text
            ?.toString()
        if (clip == null || current == expected) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard?.clearPrimaryClip()
            } else {
                clipboard?.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }

    /** Блокировка хранилища: скопированный секрет не должен пережить сессию. */
    fun clearOnLock() {
        val pending = clearJob ?: return
        pending.cancel()
        clearJob = null
        lastSecret?.let(::clearIfUnchanged)
        lastSecret = null
    }

    private var lastSecret: String? = null

    private companion object {
        /** Через сколько очищать буфер после копирования. */
        const val CLEAR_DELAY_MILLIS = 30_000L

        /** `ClipDescription.EXTRA_IS_SENSITIVE`, доступна с API 33. */
        const val ClipDescriptionSensitive = "android.content.extra.IS_SENSITIVE"
    }
}
