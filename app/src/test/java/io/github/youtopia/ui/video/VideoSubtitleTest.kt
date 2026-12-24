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

    /** What YouTube has answered in each: on 15 July 2012, 10 November 2014 or in a month that's easy to take for another. */
    @Test
    fun `dates are understood in other languages`() {
        val dates = listOf(
            "es" to "Publicado el 15 jul 2012", "pt-BR" to "Publicado em 15 de jul. de 2012", "hi" to "15 जुल॰ 2012 को पब्लिश किया गया",
            "id" to "Dipublikasikan tanggal 15 Jul 2012", "ar-EG" to "تاريخ النشر: 15\u200F/07\u200F/2012", "ja" to "公開日: 2012/07/15",
            "de" to "Veröffentlicht am 15.07.2012", "fr" to "Publiée le 15 juil. 2012", "tr" to "15 Tem 2012 tarihinde yayınlandı",
            "vi" to "Ngày xuất bản: 15 thg 7, 2012", "ko" to "게시 날짜: 2012. 7. 15.", "uk" to "Опубліковано 15 лип. 2012\u202Fр.",
        )
        for ((tag, date) in dates) {
            val locale = Locale.forLanguageTag(tag)
            // Two weeks after it, and not a day more or less.
            assertEquals(tag, ago("Jul 1, 2012", LocalDate.of(2012, 7, 15), locale), ago(date, LocalDate.of(2012, 7, 29), locale))
            assertEquals(tag, ago("Jul 14, 2012", LocalDate.of(2012, 7, 15), locale), ago(date, LocalDate.of(2012, 7, 16), locale))
        }
    }

    @Test
    fun `how often it was watched isn't taken for how long ago it was`() {
        fun age(tag: String, subtitle: String, views: String) =
            Video("id", "title", author = "A", subtitle = subtitle).age(VideoDetails(views = views), Locale.forLanguageTag(tag))
        val answers = listOf(
            Triple("es", "172\u00A0k vistas", "1.2\u00A0M de vistas") to "hace 7 meses", Triple("pt-BR", "110\u00A0mil visualizações", "1,5\u00A0bi de visualizações") to "há 9 horas",
            Triple("hi", "1.1\u00A0लाख व्यू", "2.3\u00A0क॰ व्यू") to "9 घंटे पहले", Triple("id", "172\u00A0rb x ditonton", "6,1\u00A0M x ditonton") to "8 hari yang lalu",
            Triple("ar-EG", "\u200E\u202B110 ألف مشاهدة\u202C\u200E", "23\u00A0مليون مشاهدة") to "\u200E\u202Bقبل 7 أشهر\u202C\u200E", Triple("ja", "11万回視聴", "61億回視聴") to "2 日前",
            Triple("de", "172.072 Aufrufe", "23\u00A0Mio. Aufrufe") to "vor 7 Monaten", Triple("fr", "110\u00A0k vues", "23\u00A0M de vues") to "il y a 9 heures",
            Triple("tr", "172\u00A0B görüntüleme", "23\u00A0Mn görüntüleme") to "7 ay önce", Triple("vi", "172\u00A0N lượt xem", "23\u00A0Tr lượt xem") to "3 tháng trước",
            Triple("ko", "조회수 2.2만회", "조회수 61억회") to "7개월 전", Triple("uk", "172\u00A0тис. переглядів", "61 перегляд") to "2 дні тому",
        )
        for ((told, ago) in answers) {
            val (tag, count, views) = told
            assertEquals(tag, null, age(tag, "A • $count", views))
            assertEquals(tag, ago, age(tag, "A • $count • $ago", views))
        }
    }
}
