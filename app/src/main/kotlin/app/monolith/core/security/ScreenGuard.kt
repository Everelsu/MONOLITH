package app.monolith.core.security

import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.monolith.data.settings.SettingsStore
import kotlinx.coroutines.launch

/**
 * Защита окна от подглядывания — то же, что делают банковские приложения.
 *
 * * **Скриншоты, запись экрана, превью в «недавних»** — `FLAG_SECURE`.
 *   Ставится сразу при создании окна, до первого кадра, и только потом
 *   сверяется с настройкой: раньше флаг появлялся, когда DataStore успевал
 *   ответить, и первые кадры уходили в превью без защиты.
 * * **Чужие окна поверх** — на Android 12+ система прячет наложения других
 *   приложений, пока наше окно на экране: фальшивая кнопка поверх «Удалить»
 *   или прозрачный перехватчик ввода не сработают. На старых версиях
 *   касания сквозь чужое окно просто игнорируются.
 * * **Службы специальных возможностей** — на Android 14+ содержимое окна
 *   видят только настоящие инструменты доступности вроде TalkBack. Шпионские
 *   «сервисы доступности», которые читают экран, получают пустоту.
 */
object ScreenGuard {

    fun protect(activity: ComponentActivity, settings: SettingsStore) {
        val window = activity.window
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        // Android 13+: система вообще не снимает окно для «недавних» и рисует
        // там свою заглушку. Часть прошивок показывает её как тёмную карточку
        // с перечёркнутым глазом — так выглядят банковские приложения.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(false)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.setHideOverlayWindows(true)
        } else {
            window.decorView.filterTouchesWhenObscured = true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            window.decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        }

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.CREATED) {
                settings.settings.collect { current ->
                    if (current.screenshotBlocked) {
                        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
            }
        }
    }
}

/**
 * Клавиатура в режиме инкогнито для всех полей приложения.
 *
 * Флаг `IME_FLAG_NO_PERSONALIZED_LEARNING` просит клавиатуру не запоминать
 * ввод и не подсказывать его потом в других приложениях. Поля паролей
 * клавиатуры и так не запоминают, а вот заметки, логины, ответы на секретные
 * вопросы и поиск по хранилищу — запоминали. Gboard в этом режиме
 * показывает значок инкогнито.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun IncognitoKeyboard(content: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            val incognito = object : PlatformTextInputMethodRequest by request {
                override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                    val connection = request.createInputConnection(outAttributes)
                    outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    return connection
                }
            }
            nextHandler.startInputMethod(incognito)
        },
        content = content,
    )
}
