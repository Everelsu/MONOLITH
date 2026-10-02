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

/** Форма входа: куда подставлять логин и пароль. */
data class LoginForm<I>(
    val username: FormField<I>?,
    val passwords: List<FormField<I>>,
) {
    val ids: List<I> get() = listOfNotNull(username?.id) + passwords.map { it.id }
}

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
 */
object FormParser {

    private enum class Kind { PASSWORD, USERNAME, TEXT, IGNORED }

    fun <I> parse(fields: List<FormField<I>>): LoginForm<I>? {
        val kinds = fields.map(::classify)
        val passwords = fields.filterIndexed { index, _ -> kinds[index] == Kind.PASSWORD }

        if (passwords.isEmpty()) {
            // Вход в два шага (Google, Яндекс): сначала только email.
            val username = fields.filterIndexed { index, _ -> kinds[index] == Kind.USERNAME }.firstOrNull()
            return username?.let { LoginForm(it, emptyList()) }
        }

        val firstPassword = kinds.indexOf(Kind.PASSWORD)
        val before = (firstPassword - 1 downTo 0)
        val username = before.firstOrNull { kinds[it] == Kind.USERNAME }
            ?: before.firstOrNull { kinds[it] == Kind.TEXT }
            ?: kinds.indexOf(Kind.USERNAME).takeIf { it >= 0 }
        return LoginForm(username?.let(fields::get), passwords)
    }

    private fun classify(field: FormField<*>): Kind {
        val hints = field.autofillHints.map(String::lowercase)
        if (hints.any { it in PASSWORD_HINTS }) return Kind.PASSWORD
        if (hints.any { it in USERNAME_HINTS }) return Kind.USERNAME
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
            IGNORED_WORDS.any { it in text } -> Kind.IGNORED
            PASSWORD_WORDS.any { it in text } -> Kind.PASSWORD
            USERNAME_WORDS.any { it in text } -> Kind.USERNAME
            field.inputType == 0 || inputClass == InputType.TYPE_CLASS_TEXT || htmlType != null -> Kind.TEXT
            else -> Kind.IGNORED
        }
    }

    private val PASSWORD_HINTS = setOf("password", "newpassword", "currentpassword", "current-password", "new-password")
    private val USERNAME_HINTS = setOf("username", "emailaddress", "email", "newusername", "phone", "phonenumber", "tel")
    private val IGNORED_HINTS = setOf("smsotpcode", "onetimecode", "one-time-code", "postalcode", "creditcardnumber")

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
    private val IGNORED_WORDS = listOf("search", "поиск", "captcha", "капча", "otp", "promo", "промокод", "coupon")
}
