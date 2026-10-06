package app.monolith.autofill

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.os.Bundle
import android.service.autofill.Dataset
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveInfo
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import app.monolith.MainActivity
import app.monolith.R
import app.monolith.domain.model.Item
import java.util.concurrent.atomic.AtomicInteger

/**
 * Что знает запрос автозаполнения: форма и куда её подставлять.
 *
 * Передаётся в окно разблокировки через Intent, поэтому разложено на
 * Parcelable-поля: `AutofillId` и спецификации подсказок клавиатуры.
 */
data class FillRequestInfo(
    val username: AutofillId?,
    val passwords: List<AutofillId>,
    val target: FillTarget,
    /** Как рисовать подсказки в полосе клавиатуры; пусто — клавиатура их не просит. */
    val inlineSpecs: List<InlinePresentationSpec> = emptyList(),
) {
    val ids: List<AutofillId> get() = listOfNotNull(username) + passwords

    fun writeTo(intent: Intent): Intent = intent.apply {
        putExtra(EXTRA_USERNAME, username)
        putParcelableArrayListExtra(EXTRA_PASSWORDS, ArrayList(passwords))
        putExtra(EXTRA_PACKAGE, target.packageName)
        putExtra(EXTRA_DOMAIN, target.webDomain)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            putParcelableArrayListExtra(EXTRA_INLINE_SPECS, ArrayList(inlineSpecs))
        }
    }

    fun toBundle(): Bundle = Bundle().apply { writeTo(Intent()).extras?.let(::putAll) }

    companion object {
        private const val EXTRA_USERNAME = "autofill.username"
        private const val EXTRA_PASSWORDS = "autofill.passwords"
        private const val EXTRA_PACKAGE = "autofill.package"
        private const val EXTRA_DOMAIN = "autofill.domain"
        private const val EXTRA_INLINE_SPECS = "autofill.inline"

        @Suppress("DEPRECATION")
        fun from(extras: Bundle?): FillRequestInfo? {
            extras ?: return null
            val packageName = extras.getString(EXTRA_PACKAGE) ?: return null
            return FillRequestInfo(
                username = extras.getParcelable(EXTRA_USERNAME),
                passwords = extras.getParcelableArrayList<AutofillId>(EXTRA_PASSWORDS).orEmpty(),
                target = FillTarget(packageName, extras.getString(EXTRA_DOMAIN)),
                inlineSpecs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    extras.getParcelableArrayList<InlinePresentationSpec>(EXTRA_INLINE_SPECS).orEmpty()
                } else {
                    emptyList()
                },
            )
        }
    }
}

/**
 * Сборка ответов системе автозаполнения.
 *
 * Вся работа с устаревающими API платформы собрана здесь: `Dataset.Builder`
 * с `RemoteViews` помечен устаревшим в Android 13, но новый `Presentations`
 * недоступен ниже, а `minSdk` — 26.
 */
@Suppress("DEPRECATION")
object AutofillResponses {

    /** Режимы окна [AutofillActivity]. */
    enum class Mode {
        /** Разблокировать (если надо) и подставить: одна подходящая запись — сразу. */
        UNLOCK,

        /** Показать список записей: «Найти в MONOLITH…». */
        PICK,

        /** Подставить запись с 2FA и скопировать код. */
        TOTP,

        /** Сохранить введённые логин и пароль. */
        SAVE,
    }

    private val requestCodes = AtomicInteger()

    // ── Ответы ──────────────────────────────────────────────────────────────

    /** Хранилище заперто: одна строка «Разблокировать», под ней окно входа. */
    fun locked(context: Context, info: FillRequestInfo): FillResponse =
        FillResponse.Builder()
            .addDataset(
                actionDataset(context, info, Mode.UNLOCK, "Разблокировать MONOLITH", info.target.displayName, inlineIndex = 0),
            )
            .withSave(info)
            .build()

    /** Хранилище открыто: подходящие записи и «Найти в MONOLITH…» последней строкой. */
    fun unlocked(context: Context, info: FillRequestInfo, matches: List<Item>, maxInline: Int): FillResponse {
        val builder = FillResponse.Builder()
        val shown = matches.filter { canFill(info, it) }.take(MAX_DATASETS)
        shown.forEachIndexed { index, item ->
            val inlineIndex = index.takeIf { it < maxInline - 1 }
            builder.addDataset(
                if (item.hasTotp) {
                    actionDataset(context, info, Mode.TOTP, item.title, item.username.orEmpty(), inlineIndex, item.id)
                } else {
                    dataset(context, info, item, inlineIndex)
                },
            )
        }
        builder.addDataset(
            actionDataset(
                context, info, Mode.PICK, "Найти в MONOLITH…",
                if (matches.isEmpty()) "Нет записей для ${info.target.displayName}" else "Другая запись",
                inlineIndex = minOf(shown.size, maxInline - 1).takeIf { it >= 0 },
            ),
        )
        return builder.withSave(info).build()
    }

    /** Набор значений одной записи. Возвращается и окном разблокировки. */
    fun dataset(context: Context, info: FillRequestInfo, item: Item, inlineIndex: Int? = null): Dataset {
        val presentation = presentation(context, item.title, item.username.orEmpty())
        val builder = Dataset.Builder(presentation)
        inline(context, info, inlineIndex, item.title, item.username.orEmpty())?.let(builder::setInlinePresentation)
        info.username?.let { id -> item.username?.let { builder.setValue(id, AutofillValue.forText(it)) } }
        item.password?.let { password -> info.passwords.forEach { builder.setValue(it, AutofillValue.forText(password)) } }
        return builder.build()
    }

    /** Есть ли у записи хоть одно значение для этой формы: пустой набор система отвергнет. */
    fun canFill(info: FillRequestInfo, item: Item): Boolean =
        (info.username != null && !item.username.isNullOrEmpty()) ||
            (info.passwords.isNotEmpty() && !item.password.isNullOrEmpty())

    /**
     * Строка, которая открывает наше окно, а не подставляет сразу.
     *
     * Значения не заданы — система спросит их у окна через
     * `EXTRA_AUTHENTICATION_RESULT`.
     */
    private fun actionDataset(
        context: Context,
        info: FillRequestInfo,
        mode: Mode,
        title: String,
        subtitle: String,
        inlineIndex: Int?,
        itemId: String? = null,
    ): Dataset {
        val builder = Dataset.Builder(presentation(context, title, subtitle))
        inline(context, info, inlineIndex, title, subtitle)?.let(builder::setInlinePresentation)
        info.ids.forEach { builder.setValue(it, null) }
        builder.setAuthentication(intentSender(context, info, mode, itemId))
        return builder.build()
    }

    /**
     * Предложение сохранить пароль после входа.
     *
     * Только с Android 9: там сервис может открыть своё окно в ответ на
     * сохранение. На 8.x подтвердить, куда сохранять, было бы негде.
     */
    private fun FillResponse.Builder.withSave(info: FillRequestInfo): FillResponse.Builder {
        setClientState(info.toBundle())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || info.passwords.isEmpty()) return this
        val type = if (info.username != null) SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD else SaveInfo.SAVE_DATA_TYPE_PASSWORD
        val save = SaveInfo.Builder(type, info.passwords.toTypedArray())
            .apply { info.username?.let { setOptionalIds(arrayOf(it)) } }
            // Форма входа обычно исчезает после «Войти» — тогда и предлагаем.
            .setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
            .setDescription("Сохранить в MONOLITH?")
            .build()
        return setSaveInfo(save)
    }

    fun intentSender(context: Context, info: FillRequestInfo, mode: Mode, itemId: String? = null): IntentSender {
        val intent = info.writeTo(Intent(context, AutofillActivity::class.java))
            .putExtra(AutofillActivity.EXTRA_MODE, mode.name)
            .putExtra(AutofillActivity.EXTRA_ITEM_ID, itemId)
        // Изменяемый: система дописывает в Intent структуру формы. Адресат
        // явный, поэтому подменить получателя нельзя. Код запроса свой у
        // каждой строки — иначе строки затирали бы Intent друг друга.
        val flags = PendingIntent.FLAG_CANCEL_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getActivity(context, requestCodes.incrementAndGet(), intent, flags).intentSender
    }

    // ── Внешний вид строк ───────────────────────────────────────────────────

    private fun presentation(context: Context, title: String, subtitle: String): RemoteViews =
        RemoteViews(context.packageName, R.layout.autofill_dataset).apply {
            setTextViewText(R.id.autofill_title, title)
            setTextViewText(R.id.autofill_subtitle, subtitle)
            setViewVisibility(R.id.autofill_subtitle, if (subtitle.isEmpty()) View.GONE else View.VISIBLE)
        }

    /** Подсказка в полосе клавиатуры (Android 11+), если клавиатура её просит. */
    @SuppressLint("RestrictedApi")
    private fun inline(context: Context, info: FillRequestInfo, index: Int?, title: String, subtitle: String): InlinePresentation? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || index == null || info.inlineSpecs.isEmpty()) return null
        val spec = info.inlineSpecs[minOf(index, info.inlineSpecs.lastIndex)]
        if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) return null
        // Долгое нажатие на подсказку открывает приложение — так клавиатура
        // показывает, от кого она.
        val attribution = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val content = InlineSuggestionUi.newContentBuilder(attribution)
            .setTitle(title)
            .apply { if (subtitle.isNotEmpty()) setSubtitle(subtitle) }
            .setContentDescription("MONOLITH: $title")
            .build()
        return InlinePresentation(content.slice, spec, false)
    }

    // ── Чтение чужого экрана ────────────────────────────────────────────────

    /** Поля и домен страницы из структуры экрана, который просит автозаполнение. */
    fun read(structure: AssistStructure): Pair<List<FormField<AutofillId>>, String?> {
        val fields = mutableListOf<FormField<AutofillId>>()
        var domain: String? = null

        fun visit(node: AssistStructure.ViewNode) {
            if (domain == null) domain = node.webDomain?.takeIf(String::isNotBlank)
            val id = node.autofillId
            if (id != null && node.autofillType == View.AUTOFILL_TYPE_TEXT && node.visibility == View.VISIBLE && node.isEnabled) {
                val html = node.htmlInfo
                fun attribute(name: String) = html?.attributes?.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
                val isInput = html == null || html.tag.equals("input", ignoreCase = true)
                if (isInput) {
                    fields += FormField(
                        id = id,
                        autofillHints = node.autofillHints?.toList().orEmpty(),
                        inputType = node.inputType,
                        htmlType = html?.let { attribute("type") ?: "text" },
                        idEntry = node.idEntry ?: attribute("name") ?: attribute("id"),
                        hint = node.hint ?: attribute("placeholder") ?: attribute("aria-label") ?: attribute("label"),
                        value = node.autofillValue?.takeIf { it.isText }?.textValue?.toString(),
                    )
                }
            }
            for (i in 0 until node.childCount) visit(node.getChildAt(i))
        }

        for (i in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(i).rootViewNode)
        return fields to domain
    }

    /** Значение поля по идентификатору — для сохранения введённого пароля. */
    fun valueOf(structure: AssistStructure, id: AutofillId): String? {
        fun find(node: AssistStructure.ViewNode): String? {
            if (node.autofillId == id) return node.autofillValue?.takeIf { it.isText }?.textValue?.toString()
            for (i in 0 until node.childCount) find(node.getChildAt(i))?.let { return it }
            return null
        }
        for (i in 0 until structure.windowNodeCount) find(structure.getWindowNodeAt(i).rootViewNode)?.let { return it }
        return null
    }

    /** Больше строк в выпадающем списке только мешают выбрать. */
    private const val MAX_DATASETS = 5
}

/** Подпись цели для людей: сайт или пакет приложения. */
val FillTarget.displayName: String
    get() = trustedDomain?.let(CredentialMatcher::baseDomain) ?: packageName
