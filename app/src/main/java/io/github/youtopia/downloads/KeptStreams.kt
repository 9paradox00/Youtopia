package io.github.youtopia.downloads

import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.StreamKey
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.exoplayer.dash.DashUtil
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.dash.manifest.Representation
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.SubtitleTrack
import io.github.youtopia.data.Subtitles
import io.github.youtopia.data.choose
import io.github.youtopia.playback.Quality
import io.github.youtopia.playback.Voice
import io.github.youtopia.playback.choose
import io.github.youtopia.playback.isHdr
import io.github.youtopia.playback.qualityLines
import io.github.youtopia.playback.voices
import io.github.youtopia.playback.withSubtitles
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/**
 * What's needed to play a downloaded video besides its data in the cache.
 *
 * @property manifest the core's whole manifest, null if the video is a single file at [url]
 * @property tracks those of the manifest that are downloaded, as indices of the period, the group and the track
 */
@Serializable
class KeptStreams(
    val manifest: String? = null,
    val tracks: List<List<Int>> = emptyList(),
    val url: String? = null,
    val segments: List<SkipSegment> = emptyList(),
    /** Those that are downloaded. */
    val subtitles: List<SubtitleTrack> = emptyList(),
    /** See [io.github.youtopia.data.VideoStreams.volume]. */
    val volume: Float = 1f,
) {
    /** Only with what is downloaded. */
    @OptIn(UnstableApi::class)
    fun dashManifest(): DashManifest? = manifest?.let {
        parseManifest(it.encodeToByteArray()).copy(tracks.map { (period, group, track) -> StreamKey(period, group, track) })
            .withSubtitles(subtitles)
    }
}

@OptIn(UnstableApi::class)
internal fun parseManifest(xml: ByteArray): DashManifest = DashManifestParser().parse(Uri.EMPTY, xml.inputStream())

/**
 * Names a stream by what it is: YouTube gives it another address every time, while an interrupted download has to go on
 * and the player has to find it.
 */
@OptIn(UnstableApi::class)
class StreamCacheKeys(private val videoId: String) : CacheKeyFactory {
    override fun buildCacheKey(dataSpec: DataSpec): String = prefix(videoId) + key(dataSpec.uri)

    companion object {
        /** All that belongs to a video starts with this. */
        fun prefix(videoId: String) = "$videoId/"

        private const val SUBTITLES = "timedtext"

        /** The language, whether they're automatic, what they're called, whose sound they follow, what they're translated into. */
        private val OF_SUBTITLES = listOf("lang", "kind", "name", "variant", "tlang", "fmt")

        /** The format, when it was made (YouTube makes some anew), which of the sounds it is, the number of the part. */
        private val OF_STREAM = listOf("itag", "lmt", "xtags", "sq")

        private fun key(uri: Uri) = (if (uri.lastPathSegment == SUBTITLES) OF_SUBTITLES else OF_STREAM)
            .joinToString("/") { uri.streamParameter(it).orEmpty() }
    }
}

/** YouTube has them after the question mark, or as parts of the path: /itag/137/. */
internal fun Uri.streamParameter(name: String): String? = getQueryParameter(name)
    ?: pathSegments.indexOf(name).takeIf { it >= 0 }?.let { pathSegments.getOrNull(it + 1) }

/** A picture of some quality with the sound to it. */
@UnstableApi
class StreamChoice(val quality: Quality, val tracks: List<Track>) {
    /** Null if YouTube doesn't tell. */
    val bytes: Long? = tracks.map { it.bytes ?: 0 }.takeIf { 0L !in it }?.sum()
}

@UnstableApi
class Track(val key: StreamKey, val representation: Representation) {
    val format: Format get() = representation.format
    private val uri = representation.baseUrls.firstOrNull()?.url?.toUri()

    // The two can't be told apart by the format: with even loudness, and with louder speech.
    val isAltered = uri?.streamParameter("xtags").orEmpty().let { "drc=1" in it || "vb=1" in it } || format.id.orEmpty().endsWith("-drc")

    // Bright pictures take more space, and look dull on other screens.
    val isHdr = format.isHdr

    /** Null as well for one that comes in many parts. */
    val bytes: Long? = if (representation is Representation.SingleSegmentRepresentation) uri?.contentLength else null
}

internal val Uri.contentLength: Long? get() = streamParameter("clen")?.toLongOrNull()?.takeIf { it > 0 }

/**
 * What the video can be downloaded in, the best first: for each quality one of its codecs.
 *
 * @param voice which sound goes with it, null for the author's own
 * @param playability of a picture on this device: null if it can't be played, more if it's played with less effort
 */
@UnstableApi
fun DashManifest.choices(voice: Voice?, playability: (Format) -> Int?): List<StreamChoice> {
    val sound = sounds(voice).best()
    return tracks(C.TRACK_TYPE_VIDEO).filter { it.format.run { width > 0 && height > 0 } }
        .mapNotNull { track -> playability(track.format)?.let { track to it } }
        .groupBy { (track, _) -> qualityLines(track.format.width, track.format.height) }
        .toSortedMap(reverseOrder())
        .map { (lines, same) ->
            val best = same.sortedWith(
                compareBy<Pair<Track, Int>> { it.first.isHdr }
                    .thenByDescending { it.first.format.frameRate.roundToInt() }
                    .thenByDescending { it.second }
                    // The newer codecs need less for the same picture.
                    .thenBy { it.first.format.bitrate },
            ).first().first
            val format = best.format
            StreamChoice(
                Quality(lines, format.width, format.height, format.frameRate.roundToInt().coerceAtLeast(0)),
                listOfNotNull(best, sound),
            )
        }
}

/** The sound to be kept without the picture, null if there's none. AAC if there is one: every player knows it in a file. */
@UnstableApi
fun DashManifest.soundAlone(voice: Voice?): Track? {
    val sounds = sounds(voice)
    // Surround sound only comes in AAC at times.
    return sounds.filter { it.format.codecs.orEmpty().startsWith("mp4a") && it.format.bitrate <= MAX_SOUND_BITRATE }.best() ?: sounds.best()
}

@UnstableApi
private fun DashManifest.tracks(type: Int): List<Track> = getPeriod(0).adaptationSets.flatMapIndexed { group, set ->
    if (set.type != type) emptyList()
    else set.representations.mapIndexed { track, representation -> Track(StreamKey(0, group, track), representation) }
}

/** All that are in the [voice], or in the author's own. */
@UnstableApi
private fun DashManifest.sounds(voice: Voice?): List<Track> {
    val sounds = tracks(C.TRACK_TYPE_AUDIO)
    val chosen = voices().choose(voice)?.tag
    return sounds.filter { it.format.language == chosen }.ifEmpty { sounds }
        .let { all -> all.filterNot { it.isAltered }.ifEmpty { all } }
}

/** Surround sound takes three times as much, more than a small picture. */
@UnstableApi
private fun List<Track>.best(): Track? =
    filter { it.format.bitrate <= MAX_SOUND_BITRATE }.maxByOrNull { it.format.bitrate } ?: minByOrNull { it.format.bitrate }

/** @property bytes null until it's downloaded, if YouTube doesn't tell */
@UnstableApi
class Piece(val spec: DataSpec, val bytes: Long?)

/**
 * Which subtitles are worth keeping: what one would see by default, and the video's own if there aren't too many.
 *
 * @param languages the user's
 */
@UnstableApi
fun DashManifest.subtitlesToKeep(known: List<SubtitleTrack>, languages: List<String>): List<Pair<SubtitleTrack, Track>> {
    val shown = known.map { it.subtitles }.choose(languages)
    val own = known.filter { it.subtitles.kind == Subtitles.Kind.Author || it.subtitles.kind == Subtitles.Kind.Automatic }
        .sortedByDescending { it.subtitles.isOriginal }
    val wanted = (known.filter { it.subtitles == shown } + own).distinct().take(MAX_SUBTITLES)
    val tracks = tracks(C.TRACK_TYPE_TEXT).associateBy { it.representation.baseUrls.firstOrNull()?.url }
    return wanted.mapNotNull { known -> tracks[known.url]?.let { known to it } }
}

/** What to ask YouTube for: a large file is given out faster in pieces. */
@OptIn(UnstableApi::class)
internal fun Representation.pieces(periodDurationUs: Long): List<Piece> {
    val address = baseUrls.first().url
    if (this is Representation.SingleSegmentRepresentation) return filePieces(address.toUri())

    val index = checkNotNull(index)
    val first = index.firstSegmentNum
    val parts = listOfNotNull(initializationUri) + (first until first + index.getSegmentCount(periodDurationUs)).map(index::getSegmentUrl)
    return parts.map { Piece(DashUtil.buildDataSpec(this, address, it, 0), null) }
}

@OptIn(UnstableApi::class)
internal fun filePieces(uri: Uri): List<Piece> {
    val length = uri.contentLength ?: return listOf(Piece(DataSpec(uri), null))
    return (0 until length step PIECE_BYTES).map { start ->
        val bytes = minOf(PIECE_BYTES, length - start)
        Piece(DataSpec(uri, start, bytes), bytes)
    }
}

private const val MAX_SUBTITLES = 10
private const val MAX_SOUND_BITRATE = 200_000
private const val PIECE_BYTES = 10L * 1024 * 1024
