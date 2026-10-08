package app.monolith.autofill

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Разметки строк автозаполнения рисует система через RemoteViews.
 *
 * RemoteViews пускают только виджеты из короткого списка. Один голый `<View>`
 * в качестве разделителя — и система не может нарисовать список: автозаполнение
 * «вылетает» и ничего не подставляет. Ровно так и было.
 */
class RemoteViewsLayoutTest {

    @Test
    fun `в разметках автозаполнения только виджеты, разрешённые RemoteViews`() {
        val layouts = File("src/main/res/layout").listFiles { file -> file.name.startsWith("autofill_") }.orEmpty()
        assertThat(layouts).isNotEmpty()

        val forbidden = layouts.flatMap { file ->
            val elements = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                .getElementsByTagName("*")
            (0 until elements.length).map { elements.item(it).nodeName }
                .filterNot { it in ALLOWED }
                .map { "${file.name}: <$it>" }
        }

        assertThat(forbidden).isEmpty()
    }

    private companion object {
        /** Классы с аннотацией @RemoteView, которые встречаются в разметке. */
        val ALLOWED = setOf(
            "FrameLayout", "LinearLayout", "RelativeLayout", "GridLayout",
            "TextView", "ImageView", "Button", "ImageButton", "ProgressBar", "Chronometer",
            "ViewFlipper", "ListView", "GridView", "StackView", "AdapterViewFlipper", "ViewStub",
        )
    }
}
