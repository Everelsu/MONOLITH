package app.monolith.ui.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import app.monolith.ui.icons.MonoIcons

/** Маршруты приложения. */
object Routes {
    const val LOCK = "lock"
    const val ONBOARDING = "onboarding"

    const val VAULT = "vault"
    const val GENERATOR = "generator"
    const val HEALTH = "health"
    const val SETTINGS = "settings"

    const val TRASH = "trash"
    const val FOLDERS = "folders"

    const val ARG_ITEM_ID = "itemId"
    const val ARG_FIX = "fix"

    const val ITEM = "item/{$ARG_ITEM_ID}"
    fun item(itemId: String) = "item/$itemId"

    /** Маркер «новая запись» в аргументах редактора. */
    const val NEW_ITEM = "new"

    const val EDITOR = "editor/{$ARG_ITEM_ID}?$ARG_FIX={$ARG_FIX}"
    fun editor(itemId: String = NEW_ITEM, fix: Boolean = false) = "editor/$itemId?$ARG_FIX=$fix"
}

/**
 * Разделы нижней навигации.
 *
 * Четыре — столько, сколько помещается с подписями без сокращений.
 */
enum class TopLevelDestination(val route: String, val label: String, val icon: ImageVector) {
    VAULT(Routes.VAULT, "Хранилище", MonoIcons.Vault),
    GENERATOR(Routes.GENERATOR, "Генератор", MonoIcons.Generator),
    HEALTH(Routes.HEALTH, "Проверка", MonoIcons.Health),
    SETTINGS(Routes.SETTINGS, "Настройки", MonoIcons.Settings),
    ;

    companion object {
        fun fromRoute(route: String?): TopLevelDestination? = entries.firstOrNull { it.route == route }
    }
}
