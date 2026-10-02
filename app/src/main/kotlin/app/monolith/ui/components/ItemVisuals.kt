package app.monolith.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import app.monolith.data.local.dao.ItemSort
import app.monolith.domain.model.ItemType
import app.monolith.ui.icons.MonoIcons

/** Иконка типа записи — в списке, в карточке и в редакторе одна и та же. */
val ItemType.icon: ImageVector
    get() = when (this) {
        ItemType.LOGIN -> MonoIcons.Key
        ItemType.CARD -> MonoIcons.Card
        ItemType.NOTE -> MonoIcons.Note
        ItemType.IDENTITY -> MonoIcons.IdCard
    }

/** Подпись порядка сортировки — в меню списка и в настройках одна и та же. */
val ItemSort.label: String
    get() = when (this) {
        ItemSort.TITLE_ASC -> "По названию, А → Я"
        ItemSort.TITLE_DESC -> "По названию, Я → А"
        ItemSort.CREATED_DESC -> "Сначала новые"
        ItemSort.PASSWORD_AGE -> "Сначала старые пароли"
        ItemSort.STRENGTH_ASC -> "Сначала слабые пароли"
        ItemSort.USAGE_DESC -> "Сначала частые"
    }
