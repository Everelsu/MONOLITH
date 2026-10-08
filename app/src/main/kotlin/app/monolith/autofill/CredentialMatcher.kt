package app.monolith.autofill

import app.monolith.domain.model.CustomField
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType

/**
 * Куда просят подставить пароль: приложение и, если это браузер, сайт.
 */
data class FillTarget(val packageName: String, val webDomain: String?) {

    val isBrowser: Boolean get() = packageName in CredentialMatcher.KNOWN_BROWSERS

    /**
     * Сайт, которому можно верить.
     *
     * Домен из `ViewNode` верен только в браузере. Любое приложение может
     * открыть страницу банка в своём WebView и прочитать то, что туда
     * подставили. Поэтому вне браузера записи подбираются только по
     * приложению, а сайт из WebView игнорируется.
     */
    val trustedDomain: String?
        get() = webDomain?.takeIf { isBrowser }?.let(CredentialMatcher::hostOf)

    /** Для записи: что именно связать с логином. */
    val link: String
        get() = trustedDomain?.let { "https://$it" } ?: CredentialMatcher.appLink(packageName)
}

/**
 * Какие записи подходят к форме.
 *
 * Сайт сравнивается по регистрируемому домену: `m.vk.com` и `vk.com` —
 * один сайт, `vk.com.evil.ru` — другой. Приложение — по имени пакета,
 * которое хранится в записи ссылкой `androidapp://пакет`: её ставит
 * первый ручной выбор записи для этого приложения.
 */
object CredentialMatcher {

    const val APP_LINK_LABEL = "Приложение"

    fun appLink(packageName: String) = "androidapp://$packageName"

    fun matches(item: Item, target: FillTarget): Boolean {
        if (item.type != ItemType.LOGIN || item.isDeleted) return false
        val links = links(item)
        val domain = target.trustedDomain
        return if (domain != null) {
            val base = baseDomain(domain)
            links.any { link -> hostOf(link)?.let(::baseDomain) == base }
        } else {
            appLink(target.packageName) in links
        }
    }

    /** Подходящие записи: избранные и недавно изменённые — выше. */
    fun rank(items: List<Item>, target: FillTarget): List<Item> =
        items.filter { matches(it, target) }
            .sortedWith(compareByDescending<Item> { it.isFavorite }.thenByDescending { it.updatedAt })

    /** Запись, к которой привязали новый сайт или приложение. */
    fun withLink(item: Item, target: FillTarget): Item {
        if (matches(item, target)) return item
        val link = target.link
        return if (item.url.isNullOrBlank() && target.trustedDomain != null) {
            item.copy(url = link)
        } else {
            val label = if (target.trustedDomain != null) "Сайт" else APP_LINK_LABEL
            item.copy(customFields = item.customFields + CustomField(label = label, value = link))
        }
    }

    /**
     * Сайты, к которым привязана запись, — регистрируемые домены.
     *
     * Нужны, чтобы предупредить: пароль от `vk.com` собираются подставить
     * на `vk-login.ru`. Так выглядит фишинг, и ручной выбор записи — ровно
     * то место, где его пропускают.
     */
    fun sitesOf(item: Item): List<String> =
        links(item).mapNotNull(::hostOf).map(::baseDomain).distinct()

    /**
     * Сайт формы не совпадает ни с одним сайтом записи.
     *
     * `false`, если запись ни к какому сайту не привязана или форма не
     * в браузере: тогда сравнивать не с чем, и это обычная привязка.
     */
    fun isForeignSite(item: Item, target: FillTarget): Boolean {
        val domain = target.trustedDomain?.let(::baseDomain) ?: return false
        val sites = sitesOf(item)
        return sites.isNotEmpty() && domain !in sites
    }

    private fun links(item: Item): List<String> =
        listOfNotNull(item.url) + item.customFields.map(CustomField::value).filter { value ->
            value.startsWith("androidapp://") || value.startsWith("http://") || value.startsWith("https://")
        }

    /** Хост из адреса с протоколом или без: `https://vk.com/feed`, `vk.com`. */
    fun hostOf(url: String): String? {
        val trimmed = url.trim().lowercase()
        if (trimmed.isEmpty() || trimmed.startsWith("androidapp://")) return null
        val withoutScheme = trimmed.substringAfter("://")
        val host = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':')
            .removePrefix("www.")
        return host.takeIf { it.contains('.') && it.all { c -> c.isLetterOrDigit() || c == '.' || c == '-' } }
    }

    /**
     * Регистрируемый домен: `mail.yandex.ru` → `yandex.ru`, `bbc.co.uk` → `bbc.co.uk`.
     *
     * Полный список публичных суффиксов весит сотни килобайт; здесь —
     * двухуровневые зоны, которые реально встречаются. Ошибка в редкой зоне
     * приводит только к тому, что запись не предложится сама.
     */
    fun baseDomain(host: String): String {
        val labels = host.split('.')
        if (labels.size <= 2 || labels.all { it.all(Char::isDigit) }) return host
        val lastTwo = labels.takeLast(2).joinToString(".")
        return if (lastTwo in TWO_LEVEL_SUFFIXES) labels.takeLast(3).joinToString(".") else lastTwo
    }

    private val TWO_LEVEL_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "co.jp", "com.br", "com.tr", "com.cn",
        "co.kr", "co.in", "com.ua", "org.ua", "com.ru", "org.ru", "net.ru", "msk.ru", "spb.ru", "com.kz",
        "co.il", "com.mx", "com.ar", "co.za", "com.sg",
    )

    /**
     * Браузеры, которым можно верить насчёт адреса страницы.
     *
     * Включает все браузеры режима совместимости из `autofill_service.xml`:
     * иначе система соберёт форму, а запись к сайту так и не подберётся.
     */
    val KNOWN_BROWSERS = setOf(
        "alook.browser", "alook.browser.google", "app.vanadium.browser", "com.amazon.cloud9",
        "com.android.browser", "com.android.chrome", "com.android.htmlviewer",
        "com.avast.android.secure.browser", "com.avg.android.secure.browser", "com.brave.browser",
        "com.brave.browser_beta", "com.brave.browser_default", "com.brave.browser_dev",
        "com.brave.browser_nightly", "com.chrome.beta", "com.chrome.canary", "com.chrome.dev",
        "com.cookiegames.smartcookie", "com.cookiejarapps.android.smartcookieweb",
        "com.duckduckgo.mobile.android", "com.ecosia.android", "com.google.android.apps.chrome",
        "com.google.android.apps.chrome_dev", "com.google.android.captiveportallogin", "com.huawei.browser",
        "com.iode.firefox", "com.jamal2367.styx", "com.kiwibrowser.browser", "com.kiwibrowser.browser.dev",
        "com.ktllq.play", "com.lemurbrowser.exts", "com.mi.globalbrowser", "com.microsoft.emmx",
        "com.microsoft.emmx.beta", "com.microsoft.emmx.canary", "com.microsoft.emmx.dev", "com.mmbox.browser",
        "com.mmbox.xbrowser", "com.mycompany.app.soulbrowser", "com.naver.whale", "com.neeva.app",
        "com.opera.browser", "com.opera.browser.beta", "com.opera.gx", "com.opera.mini.native",
        "com.opera.mini.native.beta", "com.opera.touch", "com.qflair.browserq", "com.qwant.liberty",
        "com.rainsee.create", "com.sec.android.app.sbrowser", "com.sec.android.app.sbrowser.beta",
        "com.stoutner.privacybrowser.free", "com.stoutner.privacybrowser.standard", "com.vivaldi.browser",
        "com.vivaldi.browser.snapshot", "com.vivaldi.browser.sopranos", "com.yandex.browser",
        "com.yandex.browser.lite", "com.yjllq.chrome.beta", "com.yjllq.internet", "com.yjllq.kito",
        "com.yjllqint.kito", "com.yujian.ResideMenuDemo", "com.z28j.feel", "idm.internet.download.manager",
        "idm.internet.download.manager.adm.lite", "idm.internet.download.manager.plus",
        "io.github.forkmaintainers.iceraven", "mark.via", "mark.via.gp", "net.dezor.browser",
        "net.slions.fulguris.full.download", "net.slions.fulguris.full.download.debug",
        "net.slions.fulguris.full.playstore", "net.slions.fulguris.full.playstore.debug",
        "org.adblockplus.browser", "org.adblockplus.browser.beta", "org.bromite.bromite",
        "org.bromite.chromium", "org.chromium.chrome", "org.codeaurora.swe.browser", "org.cromite.cromite",
        "org.gnu.icecat", "org.ironfoxoss.ironfox", "org.ironfoxoss.ironfox.nightly", "org.mozilla.fenix",
        "org.mozilla.fenix.nightly", "org.mozilla.fennec_aurora", "org.mozilla.fennec_fdroid",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.focus", "org.mozilla.klar",
        "org.mozilla.reference.browser", "org.mozilla.rocket", "org.torproject.torbrowser",
        "org.torproject.torbrowser_alpha", "org.ungoogled.chromium.extensions.stable",
        "org.ungoogled.chromium.stable", "ru.yandex.searchplugin",
    )
}
