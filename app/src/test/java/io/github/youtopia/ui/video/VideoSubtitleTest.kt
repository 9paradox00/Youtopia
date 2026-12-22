package io.github.youtopia.ui.video

import android.app.Application
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VideoSubtitleTest {
    private val today = LocalDate.of(2026, 12, 22)
    private val russian = Locale.forLanguageTag("ru")

    private fun of(subtitle: String?, views: String? = "23\u00A0тыс. просмотров", published: String? = "Дата публикации: 19 дек. 2026\u202Fг.", isLive: Boolean = false) =
        viewsAndAge(
            Video("id", "title", author = "Юмилия", subtitle = subtitle, isLive = isLive),
            VideoDetails(channel = Channel("c", "Юмилия"), views = views, published = published),
            today, russian,
        )

    @Test
    fun `how long ago it was is there whatever the list has told`() {
        assertEquals("23\u00A0тыс. просмотров · 5 ч назад", of("Юмилия • 22\u00A0тыс. • 5 ч назад"))
        assertEquals("on the channel's page", "23\u00A0тыс. просмотров · 5 ч назад", of("22\u00A0тыс. • 5 ч назад"))
        for (told in listOf("Юмилия • 22\u00A0тыс.", "Юмилия • 22\u00A0тыс. просмотров", "Юмилия", null, "Другое имя • 22\u00A0тыс. просмотров")) {
            assertEquals(told, "23\u00A0тыс. просмотров · 3 дня назад", of(told))
        }
    }

    @Test
    fun `what isn't known is left out`() {
        assertEquals("23\u00A0тыс. просмотров", of(null, published = null))
        assertEquals("23\u00A0тыс. просмотров · 25 дек. 2026\u202Fг.", of(null, published = "Премьера состоится 25 дек. 2026\u202Fг."))
        assertEquals("a kept copy", "22\u00A0тыс. · 5 ч назад", of("Юмилия • 22\u00A0тыс. • 5 ч назад", views = null, published = null))
        assertEquals("Зрителей: 300", of("Юмилия • Зрителей: 300", isLive = true))
        assertEquals(null, of(null, views = null, published = null))
        assertEquals("Юмилия · 5 ч назад", viewsAndAge(Video("id", "title", subtitle = "Юмилия • 5 ч назад"), details = null))
    }

    @Test
    fun `the time is counted from the date`() {
        fun ago(date: String) = ago(date, today, russian)
        assertEquals("сегодня", ago("22 дек. 2026\u202Fг."))
        assertEquals("сегодня", ago("23 дек. 2026\u202Fг."))
        assertEquals("1 день назад", ago("21 дек. 2026\u202Fг."))
        assertEquals("2 недели назад", ago("5 дек. 2026\u202Fг."))
        assertEquals("7 месяцев назад", ago("1 мая 2026\u202Fг."))
        assertEquals("9 лет назад", ago("Прямой эфир состоялся 5 окт. 2017\u202Fг."))
        assertEquals("9 years ago", ago("Published on Oct 5, 2017", today, Locale.ENGLISH))
        assertEquals("3 months ago", ago("Sept 5, 2026", today, Locale.ENGLISH))
        assertEquals(null, ago("Сегодня"))
    }
}
