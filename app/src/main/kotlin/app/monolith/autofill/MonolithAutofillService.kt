package app.monolith.autofill

import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import app.monolith.core.crypto.VaultSession
import app.monolith.data.repository.ItemRepository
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val packageName = structure.activityComponent.packageName
        // Своё приложение не заполняем: в нём пароли и так под рукой.
        if (packageName == this.packageName) return callback.onSuccess(null)

        val (fields, domain) = AutofillResponses.read(structure)
        val form = FormParser.parse(fields) ?: return callback.onSuccess(null)

        val inline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) request.inlineSuggestionsRequest else null
        val info = FillRequestInfo(
            username = form.username?.id,
            passwords = form.passwords.map { it.id },
            target = FillTarget(packageName, domain),
            inlineSpecs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) inline?.inlinePresentationSpecs.orEmpty() else emptyList(),
        )

        if (!session.isUnlocked) {
            callback.onSuccess(AutofillResponses.locked(this, info))
            return
        }

        val job = scope.launch {
            val response = runCatching {
                val matches = CredentialMatcher.rank(items.listAll(), info.target)
                val maxInline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) inline?.maxSuggestionCount ?: 0 else 0
                AutofillResponses.unlocked(this@MonolithAutofillService, info, matches, maxInline)
            }
            // Хранилище закрылось посреди запроса — значит, как заперто.
            callback.onSuccess(response.getOrElse { AutofillResponses.locked(this@MonolithAutofillService, info) })
        }
        cancellationSignal.setOnCancelListener { job.cancel() }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val info = FillRequestInfo.from(request.clientState)
        val structure = request.fillContexts.lastOrNull()?.structure
        if (info == null || structure == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            callback.onSuccess()
            return
        }
        // Вход в два шага: логин был на прошлом экране — ищем по всем.
        fun value(id: android.view.autofill.AutofillId) =
            request.fillContexts.asReversed().firstNotNullOfOrNull { AutofillResponses.valueOf(it.structure, id) }
        val password = info.passwords.firstNotNullOfOrNull(::value)
            ?.takeIf(String::isNotEmpty)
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

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
