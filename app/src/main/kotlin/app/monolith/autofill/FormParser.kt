package app.monolith.autofill

import android.text.InputType

/**
 * Поле чужой формы — ровно то, что нужно парсеру из `ViewNode`.
 *
 * Идентификатор обобщённый: в сервисе это `AutofillId`, в тестах — строка.
 */
data class FormField<I>(
    val id: I,
    val autofillHints: List<String> = emptyList(),
    val inputType: Int = 0,
    /** Атрибут `type` у `<input>` в браузере. */
    val htmlType: String? = null,
    /** Имя ресурса в приложении или `name`/`id` поля на странице. */
    val idEntry: String? = null,
    /** Подсказка, placeholder или подпись поля. */
    val hint: String? = null,
    val value: String? = null,
)

/** Форма входа: куда подставлять логин, пароль и код 2FA. */
data class LoginForm<I>(
    val username: FormField<I>?,
    val passwords: List<FormField<I>>,
    /**
     * Поля нового пароля — форма регистрации или смены пароля.
     * Подмножество [passwords]; пусто — обычный вход.
     */
    val newPasswords: List<FormField<I>> = emptyList(),
    /** Поле одноразового кода: сюда — текущий код 2FA записи. */
    val otp: FormField<I>? = null,
)

/**
 * Находит в чужой форме поля логина и пароля.
 *
 * Приложения размечают поля по-разному, поэтому признаки проверяются
 * от надёжных к косвенным:
 *
 * 1. `autofillHints` — разметка, которую автор формы сделал именно для нас;
 * 2. тип ввода (`inputType`, `<input type>`) — пароль и email видно по нему;
 * 3. имя поля и подсказка: `password`, `login`, «пароль», «почта».
 *
 * Логином считается поле, явно помеченное как логин, ближайшее перед
 * паролем. Если такого нет — ближайшее текстовое поле перед паролем:
 * так устроено большинство форм, где логин никак не размечен.
 *
 * Новый пароль — поле с пометкой `new-password`. Без пометок два поля
 * пароля и больше — это «пароль и повтор» (регистрация) или «старый,
 * новый, повтор» (смена): новые — два последних.
 */
object FormParser {

    private enum class Kind { PASSWORD, USERNAME, OTP, TEXT, IGNORED }

    fun <I> parse(fields: List<FormField<I>>): LoginForm<I>? {
        val kinds = fields.map(::classify)
        fun of(kind: Kind) = fields.filterIndexed { index, _ -> kinds[index] == kind }
        val passwords = of(Kind.PASSWORD)
        val otp = of(Kind.OTP).firstOrNull()

        if (passwords.isEmpty()) {
            // Вход в два шага (Google, Яндекс): сначала только email,
            // потом пароль, потом — отдельным экраном — код 2FA.
            val username = of(Kind.USERNAME).firstOrNull()
            if (username == null && otp == null) return null
            return LoginForm(username, emptyList(), otp = otp)
        }

        val firstPassword = kinds.indexOf(Kind.PASSWORD)
        val before = (firstPassword - 1 downTo 0)
        val username = before.firstOrNull { kinds[it] == Kind.USERNAME }
            ?: before.firstOrNull { kinds[it] == Kind.TEXT }
            ?: kinds.indexOf(Kind.USERNAME).takeIf { it >= 0 }

        fun hinted(field: FormField<I>, hints: Set<String>) = field.autofillHints.any { it.lowercase() in hints }
        val newPasswords = passwords.filter { hinted(it, NEW_PASSWORD_HINTS) }.ifEmpty {
            passwords.filterNot { hinted(it, CURRENT_PASSWORD_HINTS) }.takeLast(2).takeIf { passwords.size >= 2 }.orEmpty()
        }
        return LoginForm(username?.let(fields::get), passwords, newPasswords, otp)
    }

    private fun classify(field: FormField<*>): Kind {
        val hints = field.autofillHints.map(String::lowercase)
        if (hints.any { it in PASSWORD_HINTS }) return Kind.PASSWORD
        if (hints.any { it in USERNAME_HINTS }) return Kind.USERNAME
        if (hints.any { it in OTP_HINTS }) return Kind.OTP
        if (hints.any { it in IGNORED_HINTS }) return Kind.IGNORED

        val htmlType = field.htmlType?.lowercase()
        if (htmlType == "password") return Kind.PASSWORD
        if (htmlType == "email") return Kind.USERNAME
        if (htmlType != null && htmlType !in TEXT_HTML_TYPES) return Kind.IGNORED

        val inputClass = field.inputType and InputType.TYPE_MASK_CLASS
        val variation = field.inputType and InputType.TYPE_MASK_VARIATION
        if (inputClass == InputType.TYPE_CLASS_TEXT && variation in TEXT_PASSWORD_VARIATIONS) return Kind.PASSWORD
        if (inputClass == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) {
            return Kind.PASSWORD
        }
        if (inputClass == InputType.TYPE_CLASS_TEXT && variation in TEXT_EMAIL_VARIATIONS) return Kind.USERNAME

        val text = listOfNotNull(field.idEntry, field.hint).joinToString(" ").lowercase()
        return when {
            OTP_WORDS.any { it in text } -> Kind.OTP
            IGNORED_WORDS.any { it in text } -> Kind.IGNORED
            PASSWORD_WORDS.any { it in text } -> Kind.PASSWORD
            USERNAME_WORDS.any { it in text } -> Kind.USERNAME
            field.inputType == 0 || inputClass == InputType.TYPE_CLASS_TEXT || htmlType != null -> Kind.TEXT
            else -> Kind.IGNORED
        }
    }

    private val NEW_PASSWORD_HINTS = setOf("newpassword", "new-password")
    private val CURRENT_PASSWORD_HINTS = setOf("currentpassword", "current-password")
    private val PASSWORD_HINTS = setOf("password") + NEW_PASSWORD_HINTS + CURRENT_PASSWORD_HINTS
    private val USERNAME_HINTS = setOf("username", "emailaddress", "email", "newusername", "phone", "phonenumber", "tel")
    private val OTP_HINTS = setOf("onetimecode", "one-time-code", "smsotpcode", "2faappotpcode")
    private val IGNORED_HINTS = setOf("postalcode", "creditcardnumber")

    private val TEXT_HTML_TYPES = setOf("text", "tel", "")

    private val TEXT_PASSWORD_VARIATIONS = setOf(
        InputType.TYPE_TEXT_VARIATION_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
    )
    private val TEXT_EMAIL_VARIATIONS = setOf(
        InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
    )

    private val PASSWORD_WORDS = listOf("password", "passwd", "pass", "pwd", "пароль")
    private val USERNAME_WORDS = listOf(
        "user", "login", "email", "e-mail", "mail", "account", "phone",
        "логин", "почт", "телефон", "имя пользователя",
    )
    private val OTP_WORDS = listOf(
        "otp", "totp", "2fa", "mfa", "one-time", "onetime", "authcode", "auth_code",
        "код подтверждения", "одноразов", "код из приложения",
    )
    private val IGNORED_WORDS = listOf("search", "поиск", "captcha", "капча", "promo", "промокод", "coupon")
}
