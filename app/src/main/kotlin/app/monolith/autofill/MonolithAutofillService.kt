package app.monolith.autofill

import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillEventHistory
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.util.Log
import app.monolith.core.crypto.VaultSession
import app.monolith.data.repository.ItemRepository
import app.monolith.domain.model.AuditEventType
import app.monolith.domain.usecase.GeneratePassword
import app.monolith.domain.usecase.GeneratorMode
import app.monolith.feature.item.editor.EditorDefaults
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Логин и пароль, которые человек только что ввёл в чужую форму. */
data class PendingCredentials(val target: FillTarget, val username: String?, val password: String)

/**
 * Передача введённого пароля из сервиса в окно сохранения.
 *
 * Через память, а не через Intent: дополнения PendingIntent хранит
 * системный процесс, и паролю там делать нечего.
 */
object PendingSave {
    @Volatile
    var credentials: PendingCredentials? = null
}

/**
 * Сервис автозаполнения.
 *
 * Работает в процессе приложения, поэтому видит ту же сессию: пока
 * хранилище открыто (до автоблокировки), подходящие записи предлагаются
 * сразу. Заперто — одна строка «Разблокировать MONOLITH», которая
 * открывает обычный экран входа с отпечатком, и после него пароль
 * подставляется без лишних касаний.
 *
 * Пароли в ответе системе уходят только при открытом хранилище и только
 * для формы, которую система сама показала пользователю.
 */
@AndroidEntryPoint
class MonolithAutofillService : AutofillService() {

    @Inject lateinit var session: VaultSession

    @Inject lateinit var items: ItemRepository

    @Inject lateinit var generator: GeneratePassword

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Запрос подсказок для чужой формы.
     *
     * Любая ошибка здесь роняла бы весь процесс приложения — сервис живёт
     * в нём же. Поэтому всё обёрнуто: при сбое — запись в лог с тегом
     * [TAG] и пустой ответ, чужое приложение просто не получит подсказок.
     */
    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val info = try {
            parse(request)
        } catch (error: Exception) {
            Log.e(TAG, "Не удалось разобрать форму", error)
            null
        }
        if (info == null) return callback.onSuccess(null)
        Log.i(
            TAG,
            "Запрос: ${info.target.packageName} сайт=${info.target.webDomain} логин=${info.username != null} " +
                "паролей=${info.passwords.size} новых=${info.newPasswords.size} код=${info.otp != null} " +
                "клавиатура=${info.inlineSpecs.size} открыто=${session.isUnlocked}",
        )
        // Форма регистрации или смены пароля — предложить новый.
        val generated = info.newPasswords.takeIf { it.isNotEmpty() }
            ?.let { generator(GeneratorMode.PASSWORD, EditorDefaults.GENERATOR_LENGTH).value }

        if (!session.isUnlocked) {
            callback.onSuccess(respond("заперто") { AutofillResponses.locked(this, info, generated) })
            return
        }

        val maxInline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            request.inlineSuggestionsRequest?.maxSuggestionCount ?: 0
        } else {
            0
        }
        val selected = selectedSinceLastRequest()
        val job = scope.launch {
            selected.forEach { itemId -> runCatching { items.record(AuditEventType.AUTOFILL, itemId) } }
            val matches = runCatching { CredentialMatcher.rank(items.listAll(), info.target) }
                // Хранилище закрылось посреди запроса — значит, как заперто.
                .getOrElse { return@launch callback.onSuccess(respond("заперто") { AutofillResponses.locked(this@MonolithAutofillService, info, generated) }) }
            Log.i(TAG, "Подходящих записей: ${matches.size}")
            callback.onSuccess(respond("открыто") { AutofillResponses.unlocked(this@MonolithAutofillService, info, matches, maxInline, generated) })
        }
        cancellationSignal.setOnCancelListener { job.cancel() }
    }

    /** Форма из запроса или `null`, если заполнять нечего. */
    private fun parse(request: FillRequest): FillRequestInfo? {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return null
        val packageName = structure.activityComponent.packageName
        // Своё приложение не заполняем: в нём пароли и так под рукой.
        if (packageName == this.packageName) return null

        val (fields, domain) = AutofillResponses.read(structure)
        val form = FormParser.parse(fields)
        if (form == null) {
            Log.i(TAG, "В $packageName нет полей логина и пароля (полей: ${fields.size})")
            return null
        }
        return FillRequestInfo(
            username = form.username?.id,
            passwords = form.passwords.map { it.id },
            target = FillTarget(packageName, domain),
            inlineSpecs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                request.inlineSuggestionsRequest?.inlinePresentationSpecs.orEmpty()
            } else {
                emptyList()
            },
            compatMode = (request.flags and FillRequest.FLAG_COMPATIBILITY_MODE_REQUEST) != 0,
            newPasswords = form.newPasswords.map { it.id },
            otp = form.otp?.id,
        )
    }

    /** Собирает ответ; если сборка упала — пишет в лог и отвечает «подсказок нет». */
    private inline fun respond(state: String, build: () -> FillResponse): FillResponse? =
        try {
            build()
        } catch (error: Exception) {
            Log.e(TAG, "Не удалось собрать ответ ($state)", error)
            null
        }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        try {
            save(request, callback)
        } catch (error: Exception) {
            Log.e(TAG, "Не удалось подготовить сохранение", error)
            callback.onSuccess()
        }
    }

    private fun save(request: SaveRequest, callback: SaveCallback) {
        val info = FillRequestInfo.from(request.clientState)
        val structure = request.fillContexts.lastOrNull()?.structure
        if (info == null || structure == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            callback.onSuccess()
            return
        }
        // Вход в два шага: логин был на прошлом экране — ищем по всем.
        fun value(id: android.view.autofill.AutofillId) =
            request.fillContexts.asReversed().firstNotNullOfOrNull { AutofillResponses.valueOf(it.structure, id) }
        // На форме смены пароля первое поле — старый пароль: сохранять новый.
        val password = (info.newPasswords + info.passwords).firstNotNullOfOrNull { value(it)?.takeIf(String::isNotEmpty) }
        if (password == null) {
            callback.onSuccess()
            return
        }
        PendingSave.credentials = PendingCredentials(
            target = info.target,
            username = info.username?.let(::value)?.takeIf(String::isNotBlank),
            password = password,
        )
        callback.onSuccess(AutofillResponses.intentSender(this, info, AutofillResponses.Mode.SAVE))
    }

    /**
     * Какие записи подставили из прошлого ответа.
     *
     * Строку под чужим полем система подставляет сама, сервису об этом не
     * сообщает — только в истории, которую отдаёт на следующем запросе.
     * Идентификатор набора — id записи ([AutofillResponses.dataset]).
     */
    private fun selectedSinceLastRequest(): List<String> =
        runCatching {
            fillEventHistory?.events.orEmpty()
                .filter { it.type == FillEventHistory.Event.TYPE_DATASET_SELECTED }
                .mapNotNull { it.datasetId }
        }.getOrDefault(emptyList())

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Тег в Logcat: `tag:MonolithAutofill`. Значения полей сюда не пишутся. */
        const val TAG = "MonolithAutofill"
    }
}
