package io.github.youtopia.data

/** What can be opened from a text that people have written, such as a description or a comment. */
data class TextLink(val range: IntRange, val target: Target) {
    sealed interface Target {
        /** A place in the video the text is about. */
        data class Time(val ms: Long) : Target
        data class YouTube(val link: YouTubeLink) : Target
        /** Somewhere else. */
        data class Web(val address: String) : Target
    }

    companion object {
        private val ADDRESS = Regex("(?:https?://|\\bwww\\.)[^\\s<>\"\\u200B]+", RegexOption.IGNORE_CASE)
        /** Like 1:23 or 1:02:03, but not a part of something longer, a date or the time of day. */
        private val TIME = Regex("(?<![\\d:.,/])(?:(\\d{1,2}):)?(\\d{1,2}):([0-5]\\d)(?![\\d:]|[.,]\\d| ?[ap]\\.?m\\b)", RegexOption.IGNORE_CASE)
        private val AFTER_ADDRESS = charArrayOf('.', ',', ';', ':', '!', '?', '\'', '’', '”', '»', '*')

        /** @param durationMs of the video, null while it isn't known: then no time can be opened */
        fun findAll(text: String, durationMs: Long?): List<TextLink> {
            val addresses = ADDRESS.findAll(text).map { match ->
                val address = match.value.withoutWhatFollows()
                val full = if (address.startsWith("www.", ignoreCase = true)) "https://$address" else address
                TextLink(
                    match.range.first until match.range.first + address.length,
                    YouTubeLink.find(full)?.let(Target::YouTube) ?: Target.Web(full),
                )
            }.toList()
            if (durationMs == null) return addresses
            val times = TIME.findAll(text).mapNotNull { match ->
                if (addresses.any { match.range.first in it.range }) return@mapNotNull null
                val (hours, minutes, seconds) = match.destructured
                if (hours.isNotEmpty() && minutes.toInt() > 59) return@mapNotNull null
                val ms = (((hours.toLongOrNull() ?: 0) * 60 + minutes.toLong()) * 60 + seconds.toLong()) * 1000
                if (ms < durationMs) TextLink(match.range, Target.Time(ms)) else null
            }
            return (addresses + times).sortedBy { it.range.first }
        }

        /** The end of a sentence isn't a part of the address, nor is a bracket opened before it. */
        private fun String.withoutWhatFollows(): String {
            var address = trimEnd(*AFTER_ADDRESS)
            while (address.endsWith(')') && address.count { it == ')' } > address.count { it == '(' } ||
                address.endsWith(']') && '[' !in address
            ) address = address.dropLast(1).trimEnd(*AFTER_ADDRESS)
            return address
        }
    }
}
