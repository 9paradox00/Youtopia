package io.github.youtopia.data

import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle
import com.liskovsoft.youtubeapi.formatbuilders.utils.MediaFormatUtils
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where to get a video from.
 *
 * The core asks YouTube on behalf of one of YouTube's own apps (a TV, a browser and so on), here called a client. To
 * some of them YouTube offers only SABR, a protocol of its own that Media3 can't play, so this goes through the
 * clients until one gets something else. The core goes on with the client that worked.
 *
 * Some clients have to prove what they are, and not every device can do that: then YouTube refuses all but the first
 * minute, or the core waits for long. So nothing is taken on trust: what's found is checked, and if there's nothing for
 * a while, it's looked for another way as well.
 *
 * @param isRefused whether YouTube doesn't give away what's at this address, see [StreamCheck]
 * @param withoutProof asks on behalf of a client that needs no proof, null if there's nothing
 * @param scope for what the core is still busy with when it isn't waited for any more
 */
class StreamRepository(
    private val service: ServiceManager,
    private val isRefused: suspend (url: String) -> Boolean,
    private val withoutProof: suspend (videoId: String) -> MediaItemFormatInfo?,
    private val scope: CoroutineScope,
) {
    private val hasLooked = AtomicBoolean()

    /** Since the core has kept somebody waiting, and until it's done with that. */
    @Volatile
    private var isCoreStuck = false

    /**
     * The first lookup of all takes a few times longer than the next ones: the core has to get ready for it, and to find
     * a client that works. This does it in advance, once, with a video that's likely to be opened.
     */
    suspend fun getReady(videoId: String) {
        if (hasLooked.compareAndSet(false, true)) lookUpAhead(videoId)
    }

    /** If it fails, the player asks again and tells why. */
    private suspend fun lookUpAhead(videoId: String) {
        try {
            find(videoId, toKeep = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Not ready: ${e.safeDescription}")
        }
    }

    /**
     * @param toKeep for a download: then only what can be kept as it is, which a stream that is on now can't
     * @throws AppException with [AppError.VideoUnavailable] if YouTube refuses to play it
     */
    suspend fun streams(videoId: String, toKeep: Boolean = false): VideoStreams {
        hasLooked.set(true)
        return find(videoId, toKeep)
    }

    private suspend fun find(videoId: String, toKeep: Boolean): VideoStreams {
        if (isCoreStuck) result { findWithoutProof(videoId, toKeep) }.getOrNull()?.let { return it }
        val usual = scope.async { result { findUsual(videoId, toKeep) } }
        try {
            withTimeoutOrNull(PATIENCE_MS) { usual.await() }?.let { return it.getOrThrow() }
            Log.w(TAG, "The core takes long")
            val found = coroutineScope {
                val other = async { result { findWithoutProof(videoId, toKeep) }.getOrNull() }
                val first = select {
                    usual.onAwait { it.getOrNull() }
                    other.onAwait { it }
                }
                if (first != null) other.cancel()
                first ?: other.await()
            }
            // If there's nothing at all, the core tells why.
            if (found == null) return usual.await().getOrThrow()
            // What it's busy with goes on: a proof that's only slow will do for the next ones.
            if (!usual.isCompleted) {
                isCoreStuck = true
                usual.invokeOnCompletion { isCoreStuck = false }
            }
            return found
        } catch (e: CancellationException) {
            usual.cancel()
            throw e
        }
    }

    private suspend fun <T> result(find: suspend () -> T): Result<T> = try {
        Result.success(find())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun findWithoutProof(videoId: String, toKeep: Boolean): VideoStreams? {
        val info = withoutProof(videoId) ?: return null
        if (info.isUnplayable || !info.containsMedia() || toKeep && info.isLive) return null
        val source = withContext(Dispatchers.IO) { info.toSource() } ?: return null
        Log.d(TAG, "Without a proof: ${source.javaClass.simpleName}")
        if (source is StreamSource.Progressive || toKeep && source !is StreamSource.DashManifest || info.areRefused(source)) return null
        return VideoStreams(source, info.isLive, volumeFor(info.volumeLevel))
    }

    private suspend fun findUsual(videoId: String, toKeep: Boolean): VideoStreams {
        var progressive: VideoStreams? = null
        var refused: VideoStreams? = null
        val seen = HashSet<MediaItemFormatInfo.ClientInfo>()
        repeat(CLIENTS) {
            val info = service.mediaItemService.getFormatInfoObserve(videoId).awaitCore()
            // By now the core has gone through all the clients itself.
            if (info == null || info.isUnplayable || !info.containsMedia()) {
                throw AppException(AppError.VideoUnavailable(info?.playabilityReason?.takeIf { it.isNotBlank() }))
            }

            if (toKeep && info.isLive) throw AppException(AppError.VideoUnavailable(null))

            val source = withContext(Dispatchers.IO) { info.toSource() }
            val isRefused = source != null && info.areRefused(source)
            Log.d(TAG, "Client ${info.clientInfo}: ${source?.javaClass?.simpleName ?: "nothing to play"}${if (isRefused) ", refused" else ""}")
            if (source != null && (!toKeep || source is StreamSource.DashManifest || source is StreamSource.Progressive)) {
                val streams = VideoStreams(source, info.isLive, volumeFor(info.volumeLevel))
                // A single file is 360p at most, another client may do better.
                if (source is StreamSource.Progressive) progressive = progressive ?: streams
                else if (isRefused) refused = refused ?: streams
                else return streams
            }
            // They've all been asked.
            if (info.clientInfo?.let(seen::add) == false) return progressive.orElse(refused)
            switchClient(renewOnly = false)
        }
        return progressive.orElse(refused)
    }

    /** What there is if nothing is good. */
    private suspend fun VideoStreams?.orElse(refused: VideoStreams?): VideoStreams {
        val file = this?.source as? StreamSource.Progressive
        val best = if (file != null && (refused == null || !isRefused(file.url))) this else refused
        return best ?: throw AppException(AppError.VideoUnavailable(null))
    }

    /** One stream tells of all: it's the client that isn't believed. */
    private suspend fun MediaItemFormatInfo.areRefused(source: StreamSource): Boolean =
        source is StreamSource.DashManifest && adaptiveFormats?.firstOrNull { it.url != null }?.let { isRefused(it.url) } == true

    /**
     * For when YouTube stops giving the streams away.
     *
     * @param renewOnly whether they have played before: then new ones from the same client may do
     */
    suspend fun switchClient(renewOnly: Boolean) = withContext(Dispatchers.IO) {
        if (renewOnly) service.switchNextClient() else service.switchNextClientNow()
    }

    private fun MediaItemFormatInfo.toSource(): StreamSource? = when {
        // For these the core makes a manifest that changes, which only Media3 itself can reload.
        isInSegments() && containsHlsUrl() -> StreamSource.Hls(hlsManifestUrl)
        isInSegments() && containsDashUrl() -> StreamSource.DashUrl(dashManifestUrl)
        isInSegments() -> null
        containsDashFormats() -> StreamSource.DashManifest(
            xml = createMpdStream().use { it.readBytes() },
            subtitles = subtitleTracks(),
        )
        containsHlsUrl() -> StreamSource.Hls(hlsManifestUrl)
        containsUrlFormats() -> createUrlList()?.firstOrNull()?.let(StreamSource::Progressive)
        else -> null
    }

    private companion object {
        const val TAG = "Streams"
        /** That's how many the core has. */
        const val CLIENTS = 11

        /** A device that can do all takes half of that at most, even the first time. */
        const val PATIENCE_MS = 6_000L
    }
}

/** So is a stream that is on now, and for some hours after its end too, until YouTube has made a usual video of it. */
internal fun MediaItemFormatInfo.isInSegments(): Boolean =
    isLive || adaptiveFormats.orEmpty().any { format -> format.url?.let(MediaFormatUtils::isLiveMedia) == true }

internal fun MediaItemFormatInfo.subtitleTracks(): List<SubtitleTrack> =
    subtitles.orEmpty().mapNotNull { it.toTrack() }
        .withoutRepeats()
        .markOriginal(originalAudioLanguage(adaptiveFormats.orEmpty().mapNotNull { it.audioTrackId }))

/** The core tells the kind no other way than by the address. */
private fun MediaSubtitle.toTrack(): SubtitleTrack? {
    val url = baseUrl ?: return null
    val kind = when {
        // A translation is said to be of the same type as what it's made from.
        "&tlang=" in url -> Subtitles.Kind.Translated
        DUB in url -> Subtitles.Kind.Dub
        type == AUTOMATIC -> Subtitles.Kind.Automatic
        else -> Subtitles.Kind.Author
    }
    val language = languageCode ?: return null
    // The core marks with an asterisk all that a machine has made.
    val name = name?.removeSuffix("*")?.trim().orEmpty().ifEmpty { language }
    return SubtitleTrack(url, Subtitles(language, name, kind))
}

private const val AUTOMATIC = "asr"
/** What YouTube has heard in a dub: the core knows them by this, see its PlayerResultExtensions. */
private const val DUB = "variant=timing-optimized"
