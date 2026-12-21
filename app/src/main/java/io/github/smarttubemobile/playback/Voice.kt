package io.github.smarttubemobile.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.DashManifest
import java.util.Locale

/**
 * What a video is spoken in: the author's own sound, or a dub of it.
 *
 * @property tag what the core has for the language, like "en-us (original)": the player finds the sound by it
 */
data class Voice(val tag: String) {
    enum class Kind(val id: String) {
        Original("original"),
        Dubbed("dubbed"),
        Secondary("secondary"),
        /** By a machine. */
        DubbedAutomatically("dubbed-auto"),
        /** Also tells what can be seen, for those who can't see it. */
        Descriptive("descriptive"),
    }

    // The core's hyphens are other signs, or else the player would take what follows for a region.
    private val parts = tag.replace('\u2010', '-').split(" (", limit = 2)
    private val locale: Locale = Locale.forLanguageTag(parts[0])

    /** Like "pt" for "pt-BR". */
    val language: String get() = locale.language

    /** Null if YouTube doesn't tell, as when there's only one. */
    val kind: Kind? = parts.getOrNull(1)?.removeSuffix(")")?.let { id -> Kind.entries.find { it.id.equals(id, ignoreCase = true) } }

    /** In the phone's language. */
    fun name(): String = locale.displayName.replaceFirstChar { it.titlecase(Locale.getDefault()) }
}

/**
 * What to play: the very [wanted] one if the video has it, or else another in the same language, or else the original.
 * Null if it doesn't matter.
 */
fun List<Voice>.choose(wanted: Voice?): Voice? = find { it == wanted }
    // The one with descriptions has to be asked for.
    ?: filter { it.language == wanted?.language && it.kind != Voice.Kind.Descriptive }.minByOrNull { it.kind ?: Voice.Kind.Original }
    ?: find { it.kind == Voice.Kind.Original }

/** Each of them once, though there may be a few codecs. */
fun Tracks.voices(): List<Voice> = groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }.mapNotNull { it.voice() }.distinct()

fun Tracks.playingVoice(): Voice? = groups.find { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.voice()

private fun Tracks.Group.voice(): Voice? = getTrackFormat(0).language?.let(::Voice)

@OptIn(UnstableApi::class)
fun DashManifest.voices(): List<Voice> = (0 until periodCount).flatMap { getPeriod(it).adaptationSets }
    .filter { it.type == C.TRACK_TYPE_AUDIO }
    .flatMap { it.representations }
    .mapNotNull { it.format.language?.let(::Voice) }
    .distinct()
