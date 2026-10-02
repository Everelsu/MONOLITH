package app.monolith.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Короткие сообщения пользователю: «Скопировано», «Сохранено».
 *
 * Раньше каждый экран держал своё поле `toast`, но ни один его не показывал —
 * копирование и сохранение проходили молча. Теперь сообщение отправляется
 * сюда, а показывает его один [MessageHost] над всеми экранами.
 */
@Singleton
class UserMessages @Inject constructor() {

    private val _messages = MutableSharedFlow<String>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun show(text: String) {
        _messages.tryEmit(text)
    }
}

/** Показывает сообщения из [UserMessages]. Новое заменяет текущее. */
@Composable
fun MessageHost(
    messages: UserMessages,
    state: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(messages) {
        // collectLatest: новое сообщение отменяет показ текущего, а не ждёт
        // в очереди, пока то провисит свои четыре секунды.
        messages.messages.collectLatest { text -> state.showSnackbar(text) }
    }
    SnackbarHost(hostState = state, modifier = modifier) { data ->
        // Сообщение — та же панель: подложка, рамка, белая метка слева.
        Row(
            modifier = Modifier
                .padding(horizontal = Dimens.Gutter, vertical = 8.dp)
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .background(MonoColors.SurfaceRaised, Dimens.Shape)
                .border(Dimens.Border, MonoColors.OutlineStrong, Dimens.Shape),
        ) {
            Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(MonoColors.TextPrimary))
            Text(
                text = data.visuals.message,
                style = MonoType.BodySmall,
                color = MonoColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            )
        }
    }
}
