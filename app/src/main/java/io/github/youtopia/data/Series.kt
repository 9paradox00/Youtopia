package io.github.youtopia.data

/**
 * The part that comes after [video] among what its channel has published, the newest first. YouTube doesn't tell of series, so
 * it goes by the titles: the next number in the same place, or "#2" of what has no number itself.
 */
internal fun List<Video>.partAfter(video: Video): Video? {
    val title = PartTitle(video.title, video.channelName)
    // What comes after it has been published later as well.
    val later = indexOfFirst { it.id == video.id }.let { if (it < 0) this else take(it) }
    return later
        .filter { it.id != video.id && !it.isShorts && !it.isLive }
        .map { it to title.likenessOfNext(PartTitle(it.title, video.channelName)) }
        .filter { it.second > 0 }
        // Of those that are equally alike the closest one.
        .reversed().maxByOrNull { it.second }?.first
}

/** Whether its title has a number that may be the one of a part. */
internal val Video.isNumbered: Boolean get() = PartTitle(title, channelName).numbers.isNotEmpty()

/** @param channel its name is of no help: it may be in every title */
private class PartTitle(title: String, channel: String?) {
    /** @property before what stands before it, a word like "Part" included  @property isSure whether the title says that it's a part */
    class Number(val value: Int, val of: Int?, val before: String?, val isSure: Boolean)

    private val parts = title.split(BREAKS).map { it.words() }.filter { it.isNotEmpty() }
    val words: Set<String> = title.words().filterTo(HashSet()) { it.length >= 3 && it.none(Char::isDigit) } - channel.orEmpty().words().toSet()

    val numbers: List<Number> = SURE.flatMap { regex ->
        regex.findAll(title).mapNotNull { match ->
            val value = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val of = match.groupValues.getOrNull(2)?.toIntOrNull()
            // Like "24/7".
            if (of != null && of < value) return@mapNotNull null
            Number(value, of, title.take(match.groups[1]!!.range.first).lastWord() ?: title.drop(match.groups[1]!!.range.last + 1).words().firstOrNull(), isSure = true)
        }
    }.ifEmpty {
        // "Something 4": not a year, nor the size of anything.
        title.split(BREAKS).filter { it.trim().lastOrNull()?.isDigit() == true }.map { it.words() }.mapNotNull { part ->
            val value = part.last().takeIf { part.size > 1 && it.length <= 2 }?.toIntOrNull() ?: return@mapNotNull null
            Number(value, null, part.dropLast(1).joinToString(" "), isSure = false)
        }
    }

    /** 0 if [next] isn't the next part. */
    fun likenessOfNext(next: PartTitle): Float {
        val common = if (words.isEmpty() || next.words.isEmpty()) 0f else (words intersect next.words).size.toFloat() / minOf(words.size, next.words.size)
        if (numbers.isEmpty()) {
            val name = parts.firstOrNull().orEmpty()
            val isSecond = next.numbers.any { it.isSure && it.value == 2 } && next.parts.firstOrNull().orEmpty().take(name.size) == name
            return if (isSecond && name.sumOf { it.length } >= MIN_NAME) 1 + common else 0f
        }
        return numbers.maxOf { number ->
            next.numbers.maxOfOrNull { other ->
                val isSamePlace = number.before != null && number.before == other.before
                when {
                    other.value != number.value + 1 || other.isSure != number.isSure || other.of != null && number.of != null && other.of != number.of -> 0f
                    isSamePlace -> 1 + common
                    number.isSure && common >= ALIKE -> common
                    else -> 0f
                }
            } ?: 0f
        }
    }

    private companion object {
        const val ALIKE = 0.3f
        const val MIN_NAME = 8

        /** Between a series and what a part of it is about. Brackets and pictures are, too. */
        val BREAKS = Regex("""[|•·–—()\[\]{}«»"“”:!?]|(?<!\d)/|/(?!\d)|\s-\s|\p{So}""")
        val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")

        /** As the languages of the app have it. */
        const val PART = "часть|ч|серия|эпизод|выпуск|стрим|урок|лекция|глава|день|том|влог|" +
            "частина|серія|епізод|випуск|стрім|розділ|" +
            "part|pt|episode|episodes|ep|eps|stream|lesson|lecture|chapter|day|vol|volume|vlog|" +
            "parte|episodio|episódio|capítulo|capitulo|cap|lección|leccion|aula|día|dia|partie|épisode|leçon|chapitre|jour|" +
            "teil|folge|lektion|kapitel|tag|bölüm|kısım|ders|gün|bagian|phần|tập|bài|ngày|भाग|एपिसोड|الجزء|الحلقة|パート|その"
        const val AFTER = "часть|серия|эпизод|выпуск|стрим|урок|глава|частина|серія|епізод|випуск|bölüm|kısım|ders|話|回|部|화|부|편"
        const val OF = """\s*(?:из|з|of|de|von|sur|/)\s*(\d{1,3})(?![\p{L}\p{N}/])"""
        const val NUMBER = """(\d{1,3})(?![\p{L}\p{N}]|[.,:]\d|\s*%)(?:$OF)?"""

        val SURE = listOf(
            """[#№]\s*$NUMBER""",
            """(?<![\p{L}\p{M}\p{N}])(?:$PART)[.:]?\s*[#№]?\s*$NUMBER""",
            """(?:(?<=第)|(?<![\p{L}\p{N}.,]))(\d{1,3})(?:-?(?:я|й|а))?\s*(?:$AFTER)(?![\p{L}\p{M}])""",
            """(?<![\p{L}\p{N}.,/])(\d{1,3})$OF""",
            """(?<![\p{L}\p{N}])S\d{1,2}\s*[:.]?\s*E(\d{1,3})(?!\p{N})""",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }

        fun String.words() = WORD.findAll(lowercase()).map { it.value }.toList()
        fun String.lastWord() = words().lastOrNull { word -> word.none(Char::isDigit) }
    }
}
