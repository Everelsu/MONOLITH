package app.monolith.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Иконки приложения.
 *
 * Контурные, на сетке 24×24, линия 1.5 с квадратными концами и острыми
 * стыками — тот же характер, что у хайрлайнов и 2-пиксельных углов
 * интерфейса. Нарисованы путями прямо здесь: подключать библиотеку на
 * тысячи иконок ради трёх десятков незачем, а Unicode-глифы, которые стояли
 * раньше (`▤ ⌗ ◔ ≡`), на разных прошивках рисовались по-разному.
 */
object MonoIcons {

    val Vault by icon("M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M7 11V7a5 5 0 0 1 10 0v4", "M12 15.5v2")
    val Generator by icon(
        "M6 3h12a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3z",
        "M8.5 8.5h.01", "M15.5 8.5h.01", "M12 12h.01", "M8.5 15.5h.01", "M15.5 15.5h.01",
    )
    val Health by icon("M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z", "M9 12l2 2 4-4")
    val Settings by icon(
        "M20 7h-9", "M14 17H5", "M17 20a3 3 0 1 0 0-6a3 3 0 1 0 0 6z", "M7 10a3 3 0 1 0 0-6a3 3 0 1 0 0 6z",
    )

    val Plus by icon("M12 5v14", "M5 12h14")
    val More by icon("M12 5h.01", "M12 12h.01", "M12 19h.01")
    val Search by icon("M18 11a7 7 0 1 1-14 0a7 7 0 1 1 14 0z", "M21 21l-4.35-4.35")
    val Close by icon("M18 6L6 18", "M6 6l12 12")
    val Back by icon("M19 12H5", "M12 19l-7-7 7-7")
    val ChevronRight by icon("M9 18l6-6-6-6")
    val ChevronDown by icon("M6 9l6 6 6-6")
    val Check by icon("M20 6L9 17l-5-5")
    val Copy by icon(
        "M10 9h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2z",
        "M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1",
    )
    val Eye by icon("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0z")
    val EyeOff by icon(
        "M9.9 4.24A9.1 9.1 0 0 1 12 4c6.5 0 10 7 10 7a18 18 0 0 1-2.16 3.19",
        "M6.61 6.61A13.5 13.5 0 0 0 2 12s3.5 7 10 7a9.7 9.7 0 0 0 5.39-1.61",
        "M14.12 14.12a3 3 0 1 1-4.24-4.24", "M2 2l20 20",
    )
    val Refresh by icon("M21 12a9 9 0 1 1-2.64-6.36L21 8", "M21 3v5h-5")
    val Edit by icon("M12 20h9", "M16.5 3.5a2.12 2.12 0 0 1 3 3L7 19l-4 1 1-4z")
    val Trash by icon(
        "M3 6h18", "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2",
        "M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6",
    )
    val Restore by icon("M3 7v6h6", "M21 17a9 9 0 0 0-15-6.7L3 13")
    val Folder by icon(
        "M4 20h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-8l-2-3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2z",
    )
    val External by icon("M15 3h6v6", "M10 14L21 3", "M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6")
    val Sort by icon("M3 6h18", "M6 12h12", "M10 18h4")
    val Star by icon("M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z")
    val Warning by icon(
        "M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z",
        "M12 9v4", "M12 17h.01",
    )
    val Info by icon("M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0z", "M12 16v-4", "M12 8h.01")
    val Fingerprint by icon(
        "M12 10a2 2 0 0 0-2 2c0 1.02-.1 2.51-.26 4",
        "M14 13.12c0 2.38 0 6.38-1 8.88",
        "M17.29 21.02c.12-.6.43-2.3.5-3.02",
        "M2 12a10 10 0 0 1 18-6",
        "M2 16h.01",
        "M21.8 16c.2-2 .13-5.35 0-6",
        "M5 19.5C5.5 18 6 15 6 12a6 6 0 0 1 .34-2",
        "M8.65 22c.21-.66.45-1.32.57-2",
        "M9 6.8a6 6 0 0 1 9 5.2v2",
    )
    val Scan by icon(
        "M3 7V5a2 2 0 0 1 2-2h2", "M17 3h2a2 2 0 0 1 2 2v2",
        "M21 17v2a2 2 0 0 1-2 2h-2", "M7 21H5a2 2 0 0 1-2-2v-2", "M7 12h10",
    )
    val Sync by icon("M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9z")
    val User by icon("M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2", "M16 7a4 4 0 1 1-8 0a4 4 0 1 1 8 0z")
    val Users by icon(
        "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2", "M13 7a4 4 0 1 1-8 0a4 4 0 1 1 8 0z",
        "M22 21v-2a4 4 0 0 0-3-3.87", "M16 3.13a4 4 0 0 1 0 7.75",
    )
    val Key by icon(
        "M15.5 7.5a3.5 3.5 0 1 1-7 0a3.5 3.5 0 1 1 7 0z",
        "M12 11v11", "M12 17h3", "M12 20h2",
    )
    val Card by icon("M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", "M2 10h20", "M6 15h4")
    val Note by icon(
        "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z", "M14 2v6h6", "M16 13H8", "M16 17H8",
    )
    val IdCard by icon(
        "M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
        "M11 10a2 2 0 1 1-4 0a2 2 0 1 1 4 0z", "M5.5 16a3.5 3.5 0 0 1 7 0", "M15 9h4", "M15 13h4",
    )
    val Tag by icon(
        "M12.59 2.59A2 2 0 0 0 11.17 2H4a2 2 0 0 0-2 2v7.17a2 2 0 0 0 .59 1.42l8.82 8.82a2 2 0 0 0 2.83 0l7.17-7.17a2 2 0 0 0 0-2.83z",
        "M7.5 7.5h.01",
    )
    val Clock by icon("M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0z", "M12 6v6l4 2")
    val Shield by icon("M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z")
    val Lock by icon("M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M7 11V7a5 5 0 0 1 10 0v4")
}

/** Ленивый делегат: иконка собирается при первом обращении и дальше переиспользуется. */
private fun icon(vararg paths: String) = lazy {
    ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        paths.forEach { path ->
            addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Square,
                strokeLineJoin = StrokeJoin.Miter,
            )
        }
    }.build()
}
