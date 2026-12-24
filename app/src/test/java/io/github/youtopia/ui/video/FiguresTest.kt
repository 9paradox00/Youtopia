package io.github.youtopia.ui.video

import android.app.Application
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FiguresTest {
    private fun of(views: String?, published: String?, subtitle: String? = null, isLive: Boolean = false, language: String = "ru") =
        figures(Video("id", "title", subtitle = subtitle, isLive = isLive), VideoDetails(views = views, published = published), Locale.forLanguageTag(language))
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

    /** As YouTube has answered in each. */
    @Test
    fun `they are told apart in other languages`() {
        val answers = listOf(
            listOf("es-MX", "6180\u00A0M de vistas", "Publicado el 15 jul 2012", "6180\u00A0M", "vistas", "15 jul 2012", "Publicado el"),
            listOf("pt-BR", "6,1\u00A0bi de visualizações", "Publicado em 15 de jul. de 2012", "6,1\u00A0bi", "visualizações", "15 de jul. de 2012", "Publicado em"),
            listOf("hi-IN", "6.1\u00A0अ॰ व्यू", "15 जुल॰ 2012 को पब्लिश किया गया", "6.1\u00A0अ॰", "व्यू", "15 जुल॰ 2012", "को पब्लिश किया गया"),
            listOf("id-ID", "23\u00A0jt x ditonton", "Dipublikasikan tanggal 15 Jul 2012", "23\u00A0jt", "x ditonton", "15 Jul 2012", "Dipublikasikan tanggal"),
            listOf("ar-EG", "6.1\u00A0مليار مشاهدة", "تاريخ النشر: 15\u200F/07\u200F/2012", "6.1\u00A0مليار", "مشاهدة", "15/07/2012", "تاريخ النشر"),
            listOf("ja-JP", "61億回視聴", "公開日: 2012/07/15", "61億", "回視聴", "2012/07/15", "公開日"),
            listOf("de-DE", "6,1\u00A0Mrd. Aufrufe", "Veröffentlicht am 15.07.2012", "6,1\u00A0Mrd.", "Aufrufe", "15.07.2012", "Veröffentlicht am"),
            listOf("fr-FR", "6,1\u00A0Md de vues", "Publiée le 15 juil. 2012", "6,1\u00A0Md", "vues", "15 juil. 2012", "Publiée le"),
            listOf("tr-TR", "23\u00A0Mn görüntüleme", "15 Tem 2012 tarihinde yayınlandı", "23\u00A0Mn", "görüntüleme", "15 Tem 2012", "tarihinde yayınlandı"),
            listOf("vi-VN", "23\u00A0Tr lượt xem", "Ngày xuất bản: 15 thg 7, 2012", "23\u00A0Tr", "lượt xem", "15 thg 7, 2012", "Ngày xuất bản"),
            listOf("ko-KR", "조회수 61억회", "게시 날짜: 2012. 7. 15.", "61억회", "조회수", "2012. 7. 15.", "게시 날짜"),
            listOf("uk-UA", "6,1\u00A0млрд переглядів", "Опубліковано 15 лип. 2012\u202Fр.", "6,1\u00A0млрд", "переглядів", "15 лип. 2012\u202Fр.", "Опубліковано"),
        )
        for ((language, views, published, count, label, date, words) in answers) {
            assertEquals(language, listOf(count to label, date to words), of(views, published, language = language))
        }
    }

    private operator fun List<String>.component6() = get(5)
    private operator fun List<String>.component7() = get(6)
}
