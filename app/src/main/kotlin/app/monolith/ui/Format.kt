package app.monolith.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")

/** Склонение по числу: 1 запись, 2 записи, 5 записей, 11 записей. */
fun plural(count: Int, one: String, few: String, many: String): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> many
        mod10 == 1 -> one
        mod10 in 2..4 -> few
        else -> many
    }
}

/** Возраст пароля коротко: «5 дн.», «3 мес.», «1,5 г.» — помещается в узкую колонку. */
fun formatAge(days: Int): String = when {
    days < 30 -> "$days дн."
    days < 365 -> "${days / 30} мес."
    else -> String.format(russian, "%.1f г.", days / 365f)
}

/** Дата со временем: «12 мар. 2026, 14:05». */
fun formatDateTime(millis: Long): String =
    SimpleDateFormat("d MMM yyyy, HH:mm", russian).format(Date(millis))

/** Дата: «12 мар. 2026». */
fun formatDate(millis: Long): String =
    SimpleDateFormat("d MMM yyyy", russian).format(Date(millis))
