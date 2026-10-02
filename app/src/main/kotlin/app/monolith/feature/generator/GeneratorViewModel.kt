package app.monolith.feature.generator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.monolith.domain.usecase.CharsetOptions
import app.monolith.domain.usecase.GeneratePassword
import app.monolith.domain.usecase.GeneratedSecret
import app.monolith.domain.usecase.GeneratorMode
import app.monolith.ui.SecretCopier
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GeneratorUiState(
    val mode: GeneratorMode = GeneratorMode.PASSWORD,
    val length: Int = GeneratorDefaults.lengthFor(GeneratorMode.PASSWORD),
    val options: CharsetOptions = CharsetOptions(),
    val result: GeneratedSecret = GeneratedSecret("", 0),
)

object GeneratorDefaults {
    fun lengthFor(mode: GeneratorMode) = when (mode) {
        GeneratorMode.PASSWORD -> 20
        GeneratorMode.PASSPHRASE -> 5
        GeneratorMode.PIN -> 6
    }
}

/**
 * Генератор паролей, парольных фраз и PIN-кодов.
 *
 * Из прежней версии убраны две вещи. «Энтропия из жестов» — `SecureRandom`
 * и так криптостойкий, а подмешивание касаний ничего не добавляло, кроме
 * видимости. История сгенерированного — список последних паролей на экране
 * был лишней копией секретов, которые никто не сохранил.
 */
@HiltViewModel
class GeneratorViewModel @Inject constructor(
    private val generator: GeneratePassword,
    private val copier: SecretCopier,
) : ViewModel() {

    private val _state = MutableStateFlow(GeneratorUiState())
    val state: StateFlow<GeneratorUiState> = _state.asStateFlow()

    init {
        regenerate()
    }

    fun setMode(mode: GeneratorMode) {
        _state.update { it.copy(mode = mode, length = GeneratorDefaults.lengthFor(mode)) }
        regenerate()
    }

    fun setLength(length: Int) {
        if (length == _state.value.length) return
        _state.update { it.copy(length = length.coerceIn(it.mode.range)) }
        regenerate()
    }

    fun updateOptions(transform: (CharsetOptions) -> CharsetOptions) {
        _state.update { current ->
            val updated = transform(current.options)
            // Выключить последний набор нельзя: пароль не из чего строить.
            current.copy(options = if (updated.anyEnabled) updated else current.options)
        }
        regenerate()
    }

    fun regenerate() {
        val current = _state.value
        _state.update { it.copy(result = generator(current.mode, current.length, current.options)) }
    }

    fun copy() {
        val current = _state.value
        viewModelScope.launch { copier.copy(current.result.value, current.mode.label) }
    }
}
