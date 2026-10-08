package app.monolith.autofill

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Пускают ли Chromium-браузеры сторонний сервис автозаполнения.
 *
 * С Chrome 135 по умолчанию формы заполняет сам Google, и до MONOLITH
 * запрос не доходит, хотя в настройках телефона он выбран. Включается это
 * в самом браузере, а узнать состояние можно у его content provider —
 * так делает и Bitwarden, способ описан в блоге Android Developers.
 */
object BrowserAutofillMode {

    data class Status(val packageName: String, val name: String, val enabled: Boolean)

    /** Браузеры, которые умеют отвечать. Каждый объявлен в `<queries>` манифеста. */
    private val BROWSERS = listOf(
        "com.android.chrome" to "Chrome",
        "com.chrome.beta" to "Chrome Beta",
        "com.brave.browser" to "Brave",
        "com.vivaldi.browser" to "Vivaldi",
    )

    /**
     * Установленные браузеры с этим переключателем. Не установлен или
     * версия старая — браузера в списке нет.
     *
     * Запрос будит процесс браузера — звать не с главного потока.
     */
    fun statuses(context: Context): List<Status> = BROWSERS.mapNotNull { (packageName, name) ->
        query(context, packageName)?.let { Status(packageName, name, it) }
    }

    /** Экран «Сервисы автозаполнения» внутри браузера. */
    fun settingsIntent(packageName: String): Intent =
        Intent(Intent.ACTION_APPLICATION_PREFERENCES)
            .addCategory(Intent.CATEGORY_DEFAULT)
            .addCategory(Intent.CATEGORY_APP_BROWSER)
            .addCategory(Intent.CATEGORY_PREFERENCE)
            .setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun query(context: Context, packageName: String): Boolean? {
        val uri = Uri.Builder()
            .scheme(ContentResolver.SCHEME_CONTENT)
            .authority("$packageName.AutofillThirdPartyModeContentProvider")
            .path("autofill_third_party_mode")
            .build()
        return runCatching {
            context.contentResolver.query(uri, arrayOf(COLUMN), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(COLUMN)
                if (!cursor.moveToFirst() || column < 0) null else cursor.getInt(column) != 0
            }
        }.getOrNull()
    }

    private const val COLUMN = "autofill_third_party_state"
}
