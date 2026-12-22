package io.github.youtopia.ui.video

import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import org.junit.Assert.assertEquals
import org.junit.Test

class FiguresTest {
    private fun of(views: String?, published: String?, subtitle: String? = null, isLive: Boolean = false) =
        figures(Video("id", "title", subtitle = subtitle, isLive = isLive), VideoDetails(views = views, published = published))
            .map { it.value to it.label }

    @Test
    fun `numbers and dates are told from the words around them`() {
        assertEquals(
            listOf("25\u00A0млн" to "просмотров", "5 окт. 2017\u202Fг." to "Дата публикации"),
            of("25\u00A0млн просмотров", "Дата публикации: 5 окт. 2017\u202Fг."),
        )
        assertEquals(
            listOf("1,2\u00A0тыс." to "просмотров", "12 июл. 2022\u202Fг." to "Прямой эфир состоялся"),
            of("1,2\u00A0тыс. просмотров", "Прямой эфир состоялся 12 июл. 2022\u202Fг."),
        )
        assertEquals(listOf("25M" to "views", "Oct 5, 2017" to "Published on"), of("25M views", "Published on Oct 5, 2017"))
        assertEquals(listOf("61" to "просмотр", "1 мая 2026 г." to null), of("61 просмотр", "1 мая 2026 г."))
        assertEquals(listOf("1 234" to "watching now"), of("1 234 watching now", null))
    }

    @Test
    fun `how long ago it was is taken from a feed`() {
        val views = "15\u00A0тыс. просмотров"
        val date = "Дата публикации: 22 дек. 2026\u202Fг."
        assertEquals("5 ч назад", of(views, date, "Юмилия • 15\u00A0тыс. • 5 ч назад")[1].second)
        assertEquals("Дата публикации", of(views, date, "Юмилия • $views • $date")[1].second)
        assertEquals("Дата публикации", of(views, date, "Юмилия • 15\u00A0тыс.")[1].second)
        assertEquals("Дата публикации", of(views, date, "Юмилия • Канал • 15\u00A0тыс.", isLive = true)[1].second)
    }

    @Test
    fun `what isn't understood is shown as it is`() {
        assertEquals(listOf("Нет просмотров" to null, "Сегодня" to null), of("Нет просмотров", "Сегодня"))
        assertEquals(emptyList<Any>(), of(null, null))
    }
}
