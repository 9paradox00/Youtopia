package io.github.youtopia.ui.video

import android.icu.text.CompactDecimalFormat
import android.icu.text.DateFormatSymbols
import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import java.time.DateTimeException
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow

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
        listOfNotNull(views, video.age(details, locale) ?: details.published?.let { ago(it, today, locale) ?: DATE.find(it.withoutMarks())?.value ?: it })
    }
    return parts.filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { null }
}

/** Like "3 days ago", which only lists of videos tell, as the last part of the subtitle. */
fun Video.age(details: VideoDetails, locale: Locale = Locale.getDefault()): String? {
    val parts = subtitle?.split(SEPARATOR).orEmpty()
    val named = parts.firstOrNull().let { it == author || it == details.channel?.name }
    return (if (named) parts.drop(1) else parts).takeIf { !isLive && it.size > 1 }?.last()?.takeIf {
        val text = it.withoutMarks()
        text != details.published?.withoutMarks() && text.any(Char::isDigit) && !isCount(text, details.views, locale)
    }
}

/** Whether it's how often a video has been watched: only a number, or one with the same words as in [views]. */
private fun isCount(text: String, views: String?, locale: Locale): Boolean {
    val words = Count.of(text, locale)?.words ?: return false
    val known = views?.let { Count.of(it.withoutMarks(), locale)?.words }.orEmpty()
    // The rest of the word may depend on the number.
    return words.isEmpty() || known.isNotEmpty() && words.take(WORD_START) == known.take(WORD_START)
}

/** Null if there's no date in [text], or if it's yet to come. */
internal fun ago(text: String, today: LocalDate, locale: Locale): String? {
    val date = DATE.find(text.withoutMarks())?.value?.let { parseDate(it, locale) } ?: return null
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
    val numbers = Regex("\\p{Nd}+").findAll(date).map { it.value.toInt() }.toList()
    val (year, month, day) = when {
        numbers.size == 3 && numbers[0] > 31 -> numbers
        numbers.size == 3 -> numbers.reversed()
        numbers.size == 2 -> {
            val name = Regex("[\\p{L}\\p{M}]{2,}").findAll(date).map { it.value }.firstOrNull { it != "de" } ?: return null
            listOf(numbers[1], monthNamed(name, locale) ?: return null, numbers[0])
        }
        else -> return null
    }
    return try {
        LocalDate.of(year, month, day)
    } catch (_: DateTimeException) {
        null
    }
}

private fun monthNamed(name: String, locale: Locale): Int? = listOf(locale, Locale.ENGLISH).firstNotNullOfOrNull { language ->
    val start = name.lowercase(language)
    // The way they are in a date: "мая", not "май". On old Android versions java.time only knows the latter.
    val months = DateFormatSymbols.getInstance(language).getMonths(DateFormatSymbols.FORMAT, DateFormatSymbols.WIDE).map { it.lowercase(language) }
    // "juil." has to be told from "juin".
    (months.indexOfFirst { it.startsWith(start) }.takeIf { it >= 0 } ?: months.indexOfFirst { it.take(3) == start.take(3) }.takeIf { it >= 0 })?.plus(1)
}

/**
 * A number the way YouTube writes it: "15K views", "15 тыс. просмотров", "61億回視聴".
 *
 * @property value with what makes it short, like "15K"
 * @property words the rest, empty if there's nothing but the number
 */
class Count private constructor(val value: String, val words: String) {
    companion object {
        /** Null if there's no number in [text]. */
        fun of(text: String, locale: Locale): Count? {
            val number = NUMBER.find(text) ?: return null
            val after = text.substring(number.range.last + 1)
            val gap = after.takeWhile { it.isWhitespace() }
            val rest = after.drop(gap.length)
            val unit = units(locale).firstOrNull { unit ->
                rest.startsWith(unit, ignoreCase = true) &&
                    // Not the start of a word. Chinese characters and the like are written without spaces.
                    (rest.getOrNull(unit.length)?.isLetter() != true || unit.last().isIdeographicOrHangul())
            }
            val before = text.take(number.range.first).trim().removeSuffix(":")
            val value = if (unit == null) number.value else number.value + gap + rest.take(unit.length)
            val words = rest.drop(unit?.length ?: 0)
            return when {
                before.isEmpty() -> Count(value, words.trim().removePrefix("de ").trim())
                // "조회수 61억회": what follows belongs to the number.
                else -> Count(value + words, before)
            }
        }

        /** What a language writes for thousands, millions and so on, the longest first. */
        private fun units(locale: Locale): List<String> = knownUnits.getOrPut(locale) {
            listOf(locale, Locale.ENGLISH).flatMap { language ->
                val format = CompactDecimalFormat.getInstance(language, CompactDecimalFormat.CompactStyle.SHORT)
                // A few of each, as the word may depend on the number.
                (3..11).flatMap { power -> listOf(1, 2, 5).map { format.format(it * 10.0.pow(power)) } }
            }.map { it.replace(NOT_UNIT, "") }.filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }
        }

        private val knownUnits = ConcurrentHashMap<Locale, List<String>>()
        private val NUMBER = Regex("""\p{Nd}(?:[\p{Nd}.,\s\u00A0\u202F]*\p{Nd})?""")
        private val NOT_UNIT = Regex("""^[\p{Nd}.,\s\u00A0\u202F]+|\p{Cf}|[\s\u00A0\u202F]+$""")

        private fun Char.isIdeographicOrHangul() = Character.isIdeographic(code) || this in '\uAC00'..'\uD7A3'
    }
}

/** Without the invisible characters that keep Arabic and the rest of the line in order. */
internal fun String.withoutMarks() = filterNot { Character.getType(it) == Character.FORMAT.toInt() }

private const val SEPARATOR = " • "
private const val WORD_START = 3

/** "5 окт. 2017 г.", "Oct 5, 2017", "5 de out. de 2017", "05.10.2017", "2017. 10. 5." and so on. */
internal val DATE = Regex(
    listOf(
        """\p{Nd}{4}[./-]\s?\p{Nd}{1,2}[./-]\s?\p{Nd}{1,2}\.?""",
        """\p{Nd}{1,2}[./-]\p{Nd}{1,2}[./-]\p{Nd}{4}""",
        """\p{Nd}{1,2}[\s\u00A0](?:de[\s\u00A0])?[\p{L}\p{M}]{2,}[.॰]?(?:[\s\u00A0]\p{Nd}{1,2},)?[\s\u00A0](?:de[\s\u00A0])?\p{Nd}{4}(?:[\s\u00A0\u202F][гр]\.)?""",
        """\p{L}{3,}\.?[\s\u00A0]\p{Nd}{1,2},[\s\u00A0]\p{Nd}{4}""",
    ).joinToString("|"),
)
