package app.monolith.autofill

import android.text.InputType
import app.monolith.domain.model.CustomField
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Разбор чужих форм: где логин, где пароль. */
class FormParserTest {

    private val textPassword = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    private val email = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
    private val plain = InputType.TYPE_CLASS_TEXT

    @Test
    fun `размеченная форма разбирается по autofillHints`() {
        val form = FormParser.parse(
            listOf(
                FormField("search", inputType = plain, hint = "Поиск"),
                FormField("login", autofillHints = listOf("username")),
                FormField("pass", autofillHints = listOf("password")),
            ),
        )!!

        assertThat(form.username?.id).isEqualTo("login")
        assertThat(form.passwords.map { it.id }).containsExactly("pass")
    }

    @Test
    fun `неразмеченная форма — логин это ближайшее поле перед паролем`() {
        val form = FormParser.parse(
            listOf(
                FormField("search", inputType = plain, hint = "Поиск по сайту"),
                FormField("a", inputType = plain),
                FormField("b", inputType = textPassword),
            ),
        )!!

        assertThat(form.username?.id).isEqualTo("a")
        assertThat(form.passwords.single().id).isEqualTo("b")
    }

    @Test
    fun `страница браузера разбирается по html-атрибутам`() {
        val form = FormParser.parse(
            listOf(
                FormField("q", htmlType = "search"),
                FormField("mail", htmlType = "email"),
                FormField("pwd", htmlType = "password"),
            ),
        )!!

        assertThat(form.username?.id).isEqualTo("mail")
        assertThat(form.passwords.single().id).isEqualTo("pwd")
    }

    @Test
    fun `русские подписи тоже распознаются`() {
        val form = FormParser.parse(
            listOf(
                FormField("1", inputType = plain, hint = "Телефон или почта"),
                FormField("2", inputType = plain, idEntry = "field_2", hint = "Пароль"),
            ),
        )!!

        assertThat(form.username?.id).isEqualTo("1")
        assertThat(form.passwords.single().id).isEqualTo("2")
    }

    @Test
    fun `вход в два шага — первая страница только с email`() {
        val form = FormParser.parse(listOf(FormField("e", inputType = email)))!!

        assertThat(form.username?.id).isEqualTo("e")
        assertThat(form.passwords).isEmpty()
    }

    @Test
    fun `форма без логина и пароля не разбирается`() {
        assertThat(FormParser.parse(listOf(FormField("q", inputType = plain, hint = "Поиск")))).isNull()
        assertThat(FormParser.parse(listOf(FormField("promo", inputType = plain, hint = "Промокод")))).isNull()
    }

    @Test
    fun `экран кода 2FA — поле кода без логина и пароля`() {
        listOf(
            FormField("code", autofillHints = listOf("one-time-code")),
            FormField("code", inputType = plain, idEntry = "otp_input"),
            FormField("code", inputType = plain, hint = "Код подтверждения"),
        ).forEach { field ->
            val form = FormParser.parse(listOf(field))!!

            assertThat(form.otp?.id).isEqualTo("code")
            assertThat(form.username).isNull()
            assertThat(form.passwords).isEmpty()
        }
    }

    @Test
    fun `обычный вход — нового пароля нет`() {
        val form = FormParser.parse(
            listOf(FormField("e", inputType = email), FormField("p", inputType = textPassword)),
        )!!

        assertThat(form.newPasswords).isEmpty()
    }

    @Test
    fun `регистрация — пароль и повтор считаются новыми`() {
        val form = FormParser.parse(
            listOf(
                FormField("e", inputType = email),
                FormField("p", inputType = textPassword),
                FormField("p2", inputType = textPassword),
            ),
        )!!

        assertThat(form.newPasswords.map { it.id }).containsExactly("p", "p2").inOrder()
    }

    @Test
    fun `пометка new-password важнее числа полей`() {
        val form = FormParser.parse(
            listOf(
                FormField("e", inputType = email),
                FormField("p", inputType = textPassword, autofillHints = listOf("new-password")),
            ),
        )!!

        assertThat(form.newPasswords.single().id).isEqualTo("p")
    }

    @Test
    fun `смена пароля — все поля пароля попадают в форму`() {
        val form = FormParser.parse(
            listOf(
                FormField("old", inputType = textPassword),
                FormField("new", inputType = textPassword),
                FormField("repeat", inputType = textPassword),
            ),
        )!!

        assertThat(form.passwords).hasSize(3)
        assertThat(form.newPasswords.map { it.id }).containsExactly("new", "repeat").inOrder()
    }
}

/** Какая запись подходит к сайту или приложению. */
class CredentialMatcherTest {

    private val chrome = "com.android.chrome"

    @Test
    fun `сайт совпадает по регистрируемому домену, а не по строке`() {
        val item = login(url = "https://vk.com/login")

        assertThat(CredentialMatcher.matches(item, FillTarget(chrome, "m.vk.com"))).isTrue()
        assertThat(CredentialMatcher.matches(item, FillTarget(chrome, "vk.com.evil.ru"))).isFalse()
        assertThat(CredentialMatcher.matches(item, FillTarget(chrome, "notvk.com"))).isFalse()
    }

    @Test
    fun `двухуровневые зоны не склеиваются в один сайт`() {
        assertThat(CredentialMatcher.baseDomain("shop.bbc.co.uk")).isEqualTo("bbc.co.uk")
        assertThat(CredentialMatcher.baseDomain("mail.yandex.ru")).isEqualTo("yandex.ru")
        assertThat(CredentialMatcher.baseDomain("a.b.msk.ru")).isEqualTo("b.msk.ru")
    }

    @Test
    fun `домен из чужого WebView не даёт подставить пароль сайта`() {
        val bank = login(url = "https://bank.example.ru")

        // Приложение открыло страницу банка у себя — пароль банка ему не положен.
        assertThat(CredentialMatcher.matches(bank, FillTarget("com.evil.app", "bank.example.ru"))).isFalse()
        assertThat(CredentialMatcher.matches(bank, FillTarget(chrome, "bank.example.ru"))).isTrue()
    }

    @Test
    fun `приложение совпадает по ссылке androidapp`() {
        val item = login(fields = listOf(CustomField(CredentialMatcher.APP_LINK_LABEL, "androidapp://com.vkontakte.android")))

        assertThat(CredentialMatcher.matches(item, FillTarget("com.vkontakte.android", null))).isTrue()
        assertThat(CredentialMatcher.matches(item, FillTarget("com.other", null))).isFalse()
    }

    @Test
    fun `ручной выбор привязывает запись, и она начинает совпадать`() {
        val target = FillTarget("com.vkontakte.android", null)
        val item = login(url = "https://vk.com")

        val linked = CredentialMatcher.withLink(item, target)

        assertThat(CredentialMatcher.matches(item, target)).isFalse()
        assertThat(CredentialMatcher.matches(linked, target)).isTrue()
        assertThat(linked.url).isEqualTo("https://vk.com")
        assertThat(CredentialMatcher.withLink(linked, target)).isEqualTo(linked)
    }

    @Test
    fun `сайт привязывается в пустой адрес записи`() {
        val linked = CredentialMatcher.withLink(login(url = null), FillTarget(chrome, "www.example.com"))

        assertThat(linked.url).isEqualTo("https://example.com")
    }

    @Test
    fun `карты, заметки и удалённое не предлагаются`() {
        val target = FillTarget(chrome, "example.com")

        assertThat(CredentialMatcher.matches(login(url = "example.com", type = ItemType.CARD), target)).isFalse()
        assertThat(CredentialMatcher.matches(login(url = "example.com", deletedAt = 1L), target)).isFalse()
    }

    @Test
    fun `пароль чужого сайта помечается как подозрительный`() {
        val vk = login(url = "https://vk.com")

        // Похожий адрес — классический фишинг: предупреждаем.
        assertThat(CredentialMatcher.isForeignSite(vk, FillTarget(chrome, "vk-login.ru"))).isTrue()
        // Тот же сайт с поддоменом — всё в порядке.
        assertThat(CredentialMatcher.isForeignSite(vk, FillTarget(chrome, "m.vk.com"))).isFalse()
        // Запись без сайта — просто привязываем, сравнивать не с чем.
        assertThat(CredentialMatcher.isForeignSite(login(url = null), FillTarget(chrome, "vk-login.ru"))).isFalse()
        // Не браузер — адрес не проверить, решает привязка к приложению.
        assertThat(CredentialMatcher.isForeignSite(vk, FillTarget("com.some.app", "vk-login.ru"))).isFalse()
    }

    @Test
    fun `избранное и свежее — выше`() {
        val target = FillTarget(chrome, "example.com")
        val old = login(id = "old", url = "example.com", updatedAt = 1)
        val fresh = login(id = "fresh", url = "example.com", updatedAt = 2)
        val favorite = login(id = "fav", url = "example.com", updatedAt = 0, favorite = true)

        assertThat(CredentialMatcher.rank(listOf(old, fresh, favorite), target).map { it.id })
            .containsExactly("fav", "fresh", "old").inOrder()
    }

    private fun login(
        id: String = "id",
        url: String? = null,
        fields: List<CustomField> = emptyList(),
        type: ItemType = ItemType.LOGIN,
        deletedAt: Long? = null,
        updatedAt: Long = 0,
        favorite: Boolean = false,
    ) = Item(
        id = id, vaultId = 1, folderId = null, type = type, title = "t", username = "u", password = "p",
        url = url, note = null, totpSecret = null, customFields = fields, strengthScore = 0,
        isFavorite = favorite, createdAt = 0, updatedAt = updatedAt, passwordUpdatedAt = 0,
        deletedAt = deletedAt, revision = 0, isDirty = false,
    )

    @Test
    fun `браузерам режима совместимости верим насчёт адреса`() {
        // Тест запускается из каталога модуля app.
        val xml = java.io.File("src/main/res/xml/autofill_service.xml").readText()
        val compat = Regex("""android:name="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()

        assertThat(compat).isNotEmpty()
        assertThat(compat).isInOrder()
        assertThat(CredentialMatcher.KNOWN_BROWSERS).containsAtLeastElementsIn(compat)
    }
}
