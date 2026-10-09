package app.monolith.autofill

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.autofill.CustomDescription
import android.service.autofill.Dataset
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveInfo
import android.util.Log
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
import app.monolith.domain.usecase.GenerateTotp
import java.util.concurrent.atomic.AtomicInteger

/**
 * Что знает запрос автозаполнения: форма и куда её подставлять.
 *
 * Передаётся в окно разблокировки через Intent, поэтому разложено на
 * Parcelable-поля.
 */
data class FillRequestInfo(
    val username: AutofillId?,
    val passwords: List<AutofillId>,
    val target: FillTarget,
    /** Как рисовать подсказки в полосе клавиатуры; пусто — клавиатура их не просит. */
    val inlineSpecs: List<InlinePresentationSpec> = emptyList(),
    /**
     * Форму собрала система через спецвозможности (старый браузер).
     * Пароль там виден только точками — сохранять его нельзя.
     */
    val compatMode: Boolean = false,
    /** Поля нового пароля (регистрация, смена) — подмножество [passwords]. */
    val newPasswords: List<AutofillId> = emptyList(),
    /** Поле кода 2FA. */
    val otp: AutofillId? = null,
) {
    val ids: List<AutofillId> get() = listOfNotNull(username) + passwords + listOfNotNull(otp)

    fun writeTo(intent: Intent): Intent = intent.apply {
        putExtra(EXTRA_USERNAME, username)
        putParcelableArrayListExtra(EXTRA_PASSWORDS, ArrayList(passwords))
        putExtra(EXTRA_PACKAGE, target.packageName)
        putExtra(EXTRA_DOMAIN, target.webDomain)
        putExtra(EXTRA_COMPAT, compatMode)
        putParcelableArrayListExtra(EXTRA_NEW_PASSWORDS, ArrayList(newPasswords))
        putExtra(EXTRA_OTP, otp)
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
        private const val EXTRA_COMPAT = "autofill.compat"
        private const val EXTRA_NEW_PASSWORDS = "autofill.new_passwords"
        private const val EXTRA_OTP = "autofill.otp"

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
                compatMode = extras.getBoolean(EXTRA_COMPAT),
                newPasswords = extras.getParcelableArrayList<AutofillId>(EXTRA_NEW_PASSWORDS).orEmpty(),
                otp = extras.getParcelable(EXTRA_OTP),
            )
        }
    }
}

/**
 * Сборка ответов системе автозаполнения.
 *
 * Каждая строка отдаётся в двух видах, а какой показать, решает система:
 * * **подсказка в полосе клавиатуры** (Android 11+, если клавиатура её
 *   просит) — её оформляет клавиатура, от нас текст и знак MONOLITH;
 * * **выпадающий список под полем** — его рисуем мы целиком: шапка
 *   «MONOLITH · ДЛЯ …», знак у каждой строки, капс Trispace у действий.
 *
 * `Dataset.Builder` с `RemoteViews` помечен устаревшим в Android 13, но новый
 * `Presentations` недоступен ниже, а `minSdk` — 26.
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

    /**
     * Хранилище заперто: одна строка «Разблокировать», под ней окно входа.
     * На форме регистрации — ещё и «Придумать пароль»: хранилище для этого
     * не нужно.
     *
     * @param generated новый пароль для формы регистрации; `null` — форма не та.
     */
    fun locked(context: Context, info: FillRequestInfo, generated: String? = null): FillResponse {
        val builder = FillResponse.Builder().withHeader(context, info)
        generated?.let { builder.addDataset(generatedDataset(context, info, it, inlineIndex = 0)) }
        return builder
            .addDataset(
                actionDataset(
                    context, info, Mode.UNLOCK, R.drawable.ic_autofill_lock,
                    title = "Разблокировать MONOLITH",
                    subtitle = "Пароли для ${info.target.label(context)} появятся после входа",
                    inline = InlineText("MONOLITH", "Разблокировать", if (generated == null) 0 else 1),
                ),
            )
            .withSave(context, info)
            .build()
    }

    /**
     * Хранилище открыто: подходящие записи и «Найти в MONOLITH…» последней строкой.
     *
     * @param maxInline сколько подсказок клавиатура готова показать; 0 — не просит.
     */
    fun unlocked(
        context: Context,
        info: FillRequestInfo,
        matches: List<Item>,
        maxInline: Int,
        generated: String? = null,
    ): FillResponse {
        val builder = FillResponse.Builder().withHeader(context, info)
        val shown = matches.filter { canFill(info, it) }.take(MAX_DATASETS)
        // Последнее место в полосе клавиатуры — под «Найти», остальные — записям.
        // На форме регистрации первое — «Придумать пароль»: старые записи
        // тут нужны реже нового пароля.
        val offset = if (generated != null) 1 else 0
        fun slot(index: Int) = (index + offset).takeIf { it < maxInline - 1 }
        generated?.let { builder.addDataset(generatedDataset(context, info, it, slot(-1))) }
        shown.forEachIndexed { index, item ->
            builder.addDataset(
                if (item.hasTotp) {
                    // Запись с 2FA открывает окно: подставить и скопировать код.
                    // Выглядит как обычная запись, только с меткой «2FA».
                    authDataset(
                        context, info, presentation(context, item, totp = true), Mode.TOTP,
                        inline = slot(index)?.let { InlineText(item.title, item.username.orEmpty(), it) },
                        itemId = item.id,
                    )
                } else {
                    dataset(context, info, item, slot(index))
                },
            )
        }
        builder.addDataset(
            actionDataset(
                context, info, Mode.PICK, R.drawable.ic_autofill_search,
                title = "Найти в MONOLITH…",
                subtitle = if (matches.isEmpty()) {
                    "Для ${info.target.label(context)} записей нет — выбрать вручную"
                } else {
                    "Другая запись из хранилища"
                },
                inline = minOf(shown.size + offset, maxInline - 1).takeIf { it >= 0 }
                    ?.let { InlineText("MONOLITH", "Найти запись", it) },
            ),
        )
        return builder.withSave(context, info).build()
    }

    /** Набор значений одной записи. Возвращается и окном разблокировки. */
    fun dataset(context: Context, info: FillRequestInfo, item: Item, inlineIndex: Int? = null): Dataset {
        val builder = Dataset.Builder(presentation(context, item, totp = item.hasTotp))
            // Идентификатор — id записи: по истории выбора сервис узнаёт,
            // какой пароль подставили, и учитывает его в «Сначала частые».
            .setId(item.id)
        inlineIndex?.let { inline(context, info, InlineText(item.title, item.username.orEmpty(), it)) }
            ?.let(builder::setInlinePresentation)
        info.username?.let { id -> item.username?.let { builder.setValue(id, AutofillValue.forText(it)) } }
        item.password?.let { password -> info.passwords.forEach { builder.setValue(it, AutofillValue.forText(password)) } }
        // Код считается в момент выбора: записи с 2FA подставляются через
        // окно (Mode.TOTP), поэтому код не успевает устареть в ответе.
        info.otp?.let { id -> otpCode(item)?.let { builder.setValue(id, AutofillValue.forText(it)) } }
        return builder.build()
    }

    /** Есть ли у записи хоть одно значение для этой формы: пустой набор система отвергнет. */
    fun canFill(info: FillRequestInfo, item: Item): Boolean =
        (info.username != null && !item.username.isNullOrEmpty()) ||
            (info.passwords.isNotEmpty() && !item.password.isNullOrEmpty()) ||
            (info.otp != null && otpCode(item) != null)

    /** Текущий код 2FA записи или `null`, если 2FA нет или секрет битый. */
    fun otpCode(item: Item): String? =
        item.totpSecret?.takeIf(String::isNotBlank)?.let { runCatching { totp(it).code }.getOrNull() }

    private val totp = GenerateTotp()

    /**
     * «Придумать пароль»: новый пароль сразу в поля нового пароля и повтора.
     * Сохранить его система предложит после «Зарегистрироваться».
     */
    private fun generatedDataset(context: Context, info: FillRequestInfo, password: String, inlineIndex: Int?): Dataset {
        val builder = Dataset.Builder(
            actionPresentation(
                context, R.drawable.ic_autofill_generate,
                title = "Придумать пароль",
                subtitle = "${password.length} случайных символов. После регистрации MONOLITH предложит его сохранить",
            ),
        )
        inlineIndex?.let { inline(context, info, InlineText("MONOLITH", "Придумать пароль", it)) }
            ?.let(builder::setInlinePresentation)
        info.newPasswords.forEach { builder.setValue(it, AutofillValue.forText(password)) }
        return builder.build()
    }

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
        icon: Int,
        title: String,
        subtitle: String,
        inline: InlineText?,
    ): Dataset = authDataset(context, info, actionPresentation(context, icon, title, subtitle), mode, inline)

    private fun authDataset(
        context: Context,
        info: FillRequestInfo,
        presentation: RemoteViews,
        mode: Mode,
        inline: InlineText?,
        itemId: String? = null,
    ): Dataset {
        val builder = Dataset.Builder(presentation)
        inline?.let { inline(context, info, it) }?.let(builder::setInlinePresentation)
        info.ids.forEach { builder.setValue(it, null) }
        builder.setAuthentication(intentSender(context, info, mode, itemId))
        return builder.build()
    }

    /**
     * Шапка списка: «MONOLITH · ДЛЯ VK.COM».
     *
     * Без неё строки под чужим полем выглядели частью чужого приложения,
     * и было непонятно, откуда взялись пароли. Шапку система умеет с Android 9;
     * на 8.x источник видно по знаку в каждой строке.
     */
    private fun FillResponse.Builder.withHeader(context: Context, info: FillRequestInfo): FillResponse.Builder {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return this
        // Шапка — украшение: если прошивка её не примет, подсказки важнее.
        return runCatching { setHeader(header(context, "· для ${info.target.label(context)}")) }
            .onFailure { Log.w(MonolithAutofillService.TAG, "Шапка не принята", it) }
            .getOrDefault(this)
    }

    /**
     * Предложение сохранить пароль после входа.
     *
     * Только с Android 9: там сервис может открыть своё окно в ответ на
     * сохранение. На 8.x подтвердить, куда сохранять, было бы негде.
     * Вместо системной строки «Сохранить в …?» — наша полоса
     * «MONOLITH · СОХРАНИТЬ ВХОД ДЛЯ AVITO»: окно сохранения система рисует
     * сама, и без неё было бы непонятно, кто предлагает сохранить пароль.
     * В режиме совместимости не предлагаем: вместо пароля пришли бы точки.
     */
    private fun FillResponse.Builder.withSave(context: Context, info: FillRequestInfo): FillResponse.Builder {
        setClientState(info.toBundle())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || info.passwords.isEmpty() || info.compatMode) return this
        val type = if (info.username != null) SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD else SaveInfo.SAVE_DATA_TYPE_PASSWORD
        val save = SaveInfo.Builder(type, info.passwords.toTypedArray())
            .apply { info.username?.let { setOptionalIds(arrayOf(it)) } }
            // Форма входа обычно исчезает после «Войти» — тогда и предлагаем.
            .setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
            .setDescription("Сохранить в MONOLITH?")
            .apply {
                runCatching {
                    setCustomDescription(
                        CustomDescription.Builder(header(context, "· сохранить вход для ${info.target.label(context)}")).build(),
                    )
                }.onFailure { Log.w(MonolithAutofillService.TAG, "Полоса сохранения не принята", it) }
            }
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

    /** Полоса-заголовок: знак, «MONOLITH» и приписка капсом. */
    private fun header(context: Context, caption: String): RemoteViews =
        RemoteViews(context.packageName, R.layout.autofill_header).apply {
            setTextViewText(R.id.autofill_header_target, caption.uppercase())
        }

    /** Строка записи: знак MONOLITH, название, логин, метка «2FA». */
    private fun presentation(context: Context, item: Item, totp: Boolean): RemoteViews =
        RemoteViews(context.packageName, R.layout.autofill_dataset).apply {
            val subtitle = item.username.orEmpty()
            setTextViewText(R.id.autofill_title, item.title)
            setTextViewText(R.id.autofill_subtitle, subtitle)
            setViewVisibility(R.id.autofill_subtitle, if (subtitle.isEmpty()) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.autofill_tag, if (totp) View.VISIBLE else View.GONE)
            setContentDescription(R.id.autofill_title, "MONOLITH: ${item.title}")
        }

    /** Строка-действие: линейная иконка и подпись капсом. */
    private fun actionPresentation(context: Context, icon: Int, title: String, subtitle: String): RemoteViews =
        RemoteViews(context.packageName, R.layout.autofill_action).apply {
            setImageViewResource(R.id.autofill_icon, icon)
            setTextViewText(R.id.autofill_title, title)
            setTextViewText(R.id.autofill_subtitle, subtitle)
            setViewVisibility(R.id.autofill_subtitle, if (subtitle.isEmpty()) View.GONE else View.VISIBLE)
        }

    /** Текст подсказки в полосе клавиатуры и её место в полосе. */
    private data class InlineText(val title: String, val subtitle: String, val index: Int)

    /**
     * Подсказка в полосе клавиатуры (Android 11+), если клавиатура её просит.
     *
     * Иконка — силуэт знака, а не знак на плашке: клавиатура перекрашивает
     * иконку в один цвет, и плашка превращалась в белый квадрат. Силуэт
     * после перекраски остаётся знаком. Серый по умолчанию — на случай
     * клавиатуры, которая не перекрашивает: виден и на светлой, и на тёмной.
     */
    @SuppressLint("RestrictedApi")
    private fun inline(context: Context, info: FillRequestInfo, text: InlineText): InlinePresentation? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || info.inlineSpecs.isEmpty()) return null
        val spec = info.inlineSpecs[minOf(text.index, info.inlineSpecs.lastIndex)]
        if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) return null
        // Долгое нажатие на подсказку открывает приложение — так клавиатура
        // показывает, от кого она.
        val attribution = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val icon = Icon.createWithResource(context, R.drawable.ic_monolith_mark).setTint(INLINE_ICON_TINT)
        val content = InlineSuggestionUi.newContentBuilder(attribution)
            .setStartIcon(icon)
            .setTitle(text.title)
            .apply { if (text.subtitle.isNotEmpty()) setSubtitle(text.subtitle) }
            .setContentDescription("MONOLITH: ${text.title}")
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
                        // autocomplete="new-password", "one-time-code" — главная
                        // разметка сайтов; браузер отдаёт её атрибутом, не подсказкой.
                        autofillHints = node.autofillHints?.toList().orEmpty() +
                            listOfNotNull(attribute("autocomplete"), attribute("ua-autofill-hints"))
                                .flatMap { it.split(' ', ',') }
                                .filter(String::isNotBlank),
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

    /** Серый знака в подсказке клавиатуры — TextSecondary палитры. */
    private const val INLINE_ICON_TINT = 0xFF9A9AA1.toInt()
}

/** Подпись цели без доступа к системе: сайт или пакет. С контекстом — [label]. */
val FillTarget.displayName: String
    get() = trustedDomain?.let(CredentialMatcher::baseDomain) ?: packageName

/** Название приложения, которое просит пароль: «Авито», а не `com.avito.android`. */
fun FillTarget.appLabel(context: Context): String = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
}.getOrNull()?.takeIf(String::isNotBlank) ?: packageName

/** Подпись цели для людей: проверенный браузером сайт или название приложения. */
fun FillTarget.label(context: Context): String =
    trustedDomain?.let(CredentialMatcher::baseDomain) ?: appLabel(context)
