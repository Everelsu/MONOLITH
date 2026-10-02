package app.monolith.ui

import app.monolith.core.security.ClipboardGuard
import app.monolith.data.settings.SettingsStore
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Копирование секрета с обратной связью.
 *
 * Одно место на всё приложение: буфер с пометкой «чувствительное»,
 * автоочистка по настройке и сообщение о том, что именно скопировано
 * и когда исчезнет.
 */
@Singleton
class SecretCopier @Inject constructor(
    private val clipboard: ClipboardGuard,
    private val settings: SettingsStore,
    private val messages: UserMessages,
) {

    /** @param what что скопировано: «пароль», «код 2FA», «заметка». */
    suspend fun copy(value: String, what: String) {
        if (value.isEmpty()) return
        val autoClear = settings.settings.first().clipboardAutoClear
        clipboard.copySecret(value, autoClear)
        // «Пароль» → «пароль», но «PIN» остаётся «PIN».
        val subject = if (what.getOrNull(1)?.isLowerCase() == true) what.replaceFirstChar(Char::lowercaseChar) else what
        messages.show(
            if (autoClear) "Скопировано: $subject · буфер очистится через 30 с" else "Скопировано: $subject",
        )
    }
}
