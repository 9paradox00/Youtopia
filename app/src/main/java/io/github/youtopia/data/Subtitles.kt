package io.github.youtopia.data

import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * Subtitles that a video has.
 *
 * @property language like "en" or "pt-BR"
 * @property isOriginal in the language the video was made in: one of the author's and one of the automatic at most
 */
@Serializable
data class Subtitles(val language: String, val name: String, val kind: Kind, val isOriginal: Boolean = false) {
    enum class Kind {
        /** Uploaded with the video. */
        Author,
        /** What YouTube has heard. */
        Automatic,
        /** What YouTube has heard in a dub of its own. */
        Dub,
        /** By YouTube, of any of the above, into almost any language. */
        Translated,
    }
}

/** The same, with where to get them. */
@Serializable
class SubtitleTrack(val url: String, val subtitles: Subtitles)

/**
 * What to show: subtitles in one of the [languages], the first of them if possible, or else in the video's own.
 *
 * @param preferAutomatic to those the author has uploaded in the same language
 */
fun List<Subtitles>.choose(languages: List<String>, preferAutomatic: Boolean = false): Subtitles? {
    val kinds = when {
        preferAutomatic -> listOf(Subtitles.Kind.Automatic, Subtitles.Kind.Author)
        else -> listOf(Subtitles.Kind.Author, Subtitles.Kind.Automatic)
        // Those of a dub don't quite follow the author's own sound, which is what's playing.
    } + listOf(Subtitles.Kind.Translated, Subtitles.Kind.Dub)
    val best = compareBy<Subtitles> { kinds.indexOf(it.kind) }
    for (language in languages) {
        val same = filter { baseLanguage(it.language) == baseLanguage(language) }
        // Brazilian Portuguese will do for that of Portugal, but not if there's the right one.
        same.filter { it.language.equals(language, ignoreCase = true) }.minWithOrNull(best)?.let { return it }
        same.minWithOrNull(best)?.let { return it }
    }
    return filter { it.isOriginal }.minWithOrNull(best) ?: minWithOrNull(best)
}

/**
 * The language of the sound the video was made with, "ru" of "ru.4": YouTube numbers that one 4. Null if the video has
 * one sound only, and its tracks have no such ids.
 */
fun originalAudioLanguage(audioTrackIds: List<String>): String? =
    audioTrackIds.firstNotNullOfOrNull { id -> id.split('.').takeIf { it.size == 2 && it[1] == "4" }?.get(0) }

/**
 * Without the same subtitles twice: the core offers translations into every language, those the video has its own
 * subtitles in as well, and a "translation" into the language of what it's made from is that very track.
 */
fun List<SubtitleTrack>.withoutRepeats(): List<SubtitleTrack> {
    val own = filter { it.subtitles.kind != Subtitles.Kind.Translated }.mapTo(HashSet()) { it.subtitles.language.lowercase() }
    return distinctBy { it.url }.filterNot { it.subtitles.kind == Subtitles.Kind.Translated && it.subtitles.language.lowercase() in own }
}

/**
 * Marks [Subtitles.isOriginal] those in the language the video was made in: of the author's and of the automatic, one at
 * most of each.
 *
 * @param audioLanguage of the video's original sound, or else what YouTube has heard of it tells the language
 */
fun List<SubtitleTrack>.markOriginal(audioLanguage: String?): List<SubtitleTrack> {
    val language = audioLanguage ?: firstOrNull { it.subtitles.kind == Subtitles.Kind.Automatic }?.subtitles?.language ?: return this
    fun ofKind(kind: Subtitles.Kind): SubtitleTrack? {
        val same = filter { it.subtitles.kind == kind && baseLanguage(it.subtitles.language) == baseLanguage(language) }
        return same.firstOrNull { it.subtitles.language.equals(language, ignoreCase = true) } ?: same.firstOrNull()
    }
    val original = listOfNotNull(ofKind(Subtitles.Kind.Author), ofKind(Subtitles.Kind.Automatic))
    return map { if (it in original) SubtitleTrack(it.url, it.subtitles.copy(isOriginal = true)) else it }
}

/** "pt" for "pt-BR", with the languages that have changed their code taken for the same. */
private fun baseLanguage(tag: String): String = Locale.forLanguageTag(tag).language
