package io.github.smarttubemobile.playback

import android.os.LocaleList
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.AdaptationSet
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.Period
import androidx.media3.exoplayer.dash.manifest.Representation
import androidx.media3.exoplayer.dash.manifest.SegmentBase
import io.github.smarttubemobile.data.SubtitleTrack
import io.github.smarttubemobile.data.Subtitles
import java.util.Locale

/**
 * The core puts only the subtitles' names into the manifest, where the language should be, and Media3 makes them
 * lowercase. This tells the player what they really are, for [subtitles] to find it out.
 */
@OptIn(UnstableApi::class)
fun DashManifest.withSubtitles(tracks: List<SubtitleTrack>): DashManifest {
    if (tracks.isEmpty()) return this
    val byUrl = tracks.associate { it.url to it.subtitles }

    fun Representation.told(): Representation {
        val subtitles = byUrl[baseUrls.firstOrNull()?.url] ?: return this
        val format = format.buildUpon()
            .setLabel(subtitles.name)
            .setLanguage(subtitles.language)
            .setSelectionFlags(0)
            .setRoleFlags(subtitles.roles())
            .build()
        // They're whole files, which need no index.
        return Representation.SingleSegmentRepresentation(
            revisionId, format, baseUrls, SegmentBase.SingleSegmentBase(),
            inbandEventStreams, essentialProperties, supplementalProperties, null, C.LENGTH_UNSET.toLong(),
        )
    }

    val periods = (0 until periodCount).map(::getPeriod).map { period ->
        val sets = period.adaptationSets.map { set ->
            if (set.type != C.TRACK_TYPE_TEXT) set
            else AdaptationSet(
                set.id, set.type, set.representations.map { it.told() },
                set.accessibilityDescriptors, set.essentialProperties, set.supplementalProperties,
            )
        }
        Period(period.id, period.startMs, sets, period.eventStreams)
    }
    return DashManifest(
        availabilityStartTimeMs, durationMs, minBufferTimeMs, dynamic, minUpdatePeriodMs, timeShiftBufferDepthMs,
        suggestedPresentationDelayMs, publishTimeMs, programInformation, utcTiming, serviceDescription, location, periods,
    )
}

/** Those of the playing video, with the group that each is in. */
fun Tracks.subtitles(): List<Pair<Subtitles, Tracks.Group>> = groups
    .filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 && it.isTrackSupported(0) }
    .mapNotNull { group -> group.getTrackFormat(0).toSubtitles()?.let { it to group } }

private fun Subtitles.roles(): Int = C.ROLE_FLAG_SUBTITLE or (if (isOriginal) C.ROLE_FLAG_MAIN else 0) or when (kind) {
    Subtitles.Kind.Author -> 0
    Subtitles.Kind.Automatic -> C.ROLE_FLAG_TRANSCRIBES_DIALOG
    Subtitles.Kind.Dub -> C.ROLE_FLAG_DUB
    Subtitles.Kind.Translated -> C.ROLE_FLAG_ALTERNATE
}

/** Null for a track that a stream only might have something in. */
private fun Format.toSubtitles(): Subtitles? {
    val language = language ?: return null
    return Subtitles(
        language = language,
        name = label ?: Locale.forLanguageTag(language).displayName,
        kind = when {
            roleFlags and C.ROLE_FLAG_TRANSCRIBES_DIALOG != 0 -> Subtitles.Kind.Automatic
            roleFlags and C.ROLE_FLAG_DUB != 0 -> Subtitles.Kind.Dub
            roleFlags and C.ROLE_FLAG_ALTERNATE != 0 -> Subtitles.Kind.Translated
            else -> Subtitles.Kind.Author
        },
        isOriginal = roleFlags and C.ROLE_FLAG_MAIN != 0,
    )
}

/** As set in the phone, the main one first. */
fun phoneLanguages(): List<String> = LocaleList.getDefault().let { all -> (0 until all.size()).map { all[it].toLanguageTag() } }
