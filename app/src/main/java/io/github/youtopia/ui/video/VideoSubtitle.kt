package io.github.youtopia.ui.video

import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import java.time.DateTimeException
import java.time.LocalDate
import java.time.Month
import java.time.Period
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Like "23K views · 3 days ago", for under the title. Not every list tells how long ago it was: then it's counted from
 * the date.
 *
 * @param details null until loaded, till then it's what the list has told
 */
fun viewsAndAge(video: Video, details: VideoDetails?, today: LocalDate = LocalDate.now(), locale: Locale = Locale.getDefault()): String? {
    val views = details?.views
    val parts = if (views == null || video.isLive) {
        // The channel is named below.
        val channel = details?.channel?.name
        video.subtitle?.split(SEPARATOR).orEmpty().let { if (channel != null && it.firstOrNull() == channel) it.drop(1) else it }
    } else {
        listOfNotNull(views, video.age(details) ?: details.published?.let { ago(it, today, locale) ?: DATE.find(it)?.value ?: it })
    }
    return parts.filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { null }
}

/** Like "3 days ago", which only lists of videos tell, as the last part of the subtitle. */
fun Video.age(details: VideoDetails): String? {
    val parts = subtitle?.split(SEPARATOR).orEmpty()
    val named = parts.firstOrNull().let { it == author || it == details.channel?.name }
    return (if (named) parts.drop(1) else parts).takeIf { !isLive && it.size > 1 }?.last()
        ?.takeIf { it != details.published && it.any(Char::isDigit) && !COUNT.matches(it) }
}

/** Null if there's no date in [text], or if it's yet to come. */
internal fun ago(text: String, today: LocalDate, locale: Locale): String? {
    val date = DATE.find(text)?.value?.let { parseDate(it, locale) } ?: return null
    val days = ChronoUnit.DAYS.between(date, today).toInt()
    val formatter = RelativeDateTimeFormatter.getInstance(locale)
    val period = Period.between(date, today)
    fun last(count: Int, unit: RelativeUnit) = formatter.format(count.toDouble(), Direction.LAST, unit)
    return when {
        // Where YouTube counts from it may be tomorrow already.
        days < -1 -> null
        days <= 0 -> formatter.format(Direction.THIS, AbsoluteUnit.DAY)
        days < 7 -> last(days, RelativeUnit.DAYS)
        period.toTotalMonths() < 1 -> last(days / 7, RelativeUnit.WEEKS)
        period.years < 1 -> last(period.months, RelativeUnit.MONTHS)
        else -> last(period.years, RelativeUnit.YEARS)
    }
}

private fun parseDate(date: String, locale: Locale): LocalDate? {
    val (day, year) = Regex("\\d+").findAll(date).map { it.value.toInt() }.toList().takeIf { it.size == 2 } ?: return null
    val name = Regex("\\p{L}{3,}").find(date)?.value?.take(3)?.lowercase(locale) ?: return null
    val month = Month.entries.find { month ->
        listOf(locale, Locale.ENGLISH).any { month.getDisplayName(TextStyle.FULL, it).take(3).lowercase(it) == name }
    } ?: return null
    return try {
        LocalDate.of(year, month, day)
    } catch (_: DateTimeException) {
        null
    }
}

private const val SEPARATOR = " • "

/** "15 тыс." or "15K views". */
private val COUNT = Regex("""\d[\d.,\s\u00A0\u202F]*(?:[KMB]|тыс\.|млн|млрд)?(?:[\s\u00A0]+(?:просмотр\p{L}*|views?))?""")

/** "5 окт. 2017 г." or "Oct 5, 2017". */
internal val DATE = Regex("""(?:\d{1,2}[\s\u00A0]\p{L}{3,}\.?|\p{L}{3,}\.?[\s\u00A0]\d{1,2},)[\s\u00A0]\d{4}.*""")
