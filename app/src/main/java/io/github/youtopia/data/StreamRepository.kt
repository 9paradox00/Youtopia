package io.github.youtopia.data

import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle
import com.liskovsoft.youtubeapi.formatbuilders.utils.MediaFormatUtils
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where to get a video from.
 *
 * The core asks YouTube on behalf of one of YouTube's own apps (a TV, a browser and so on), here called a client. To
 * some of them YouTube offers only SABR, a protocol of its own that Media3 can't play, so this goes through the
 * clients until one gets something else. The core goes on with the client that worked.
 */
class StreamRepository(private val service: ServiceManager) {
    private val hasLooked = AtomicBoolean()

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
        var secondBest: VideoStreams? = null
        val seen = HashSet<MediaItemFormatInfo.ClientInfo>()
        repeat(CLIENTS) {
            val info = service.mediaItemService.getFormatInfoObserve(videoId).awaitCore()
            // By now the core has gone through all the clients itself.
            if (info == null || info.isUnplayable || !info.containsMedia()) {
                throw AppException(AppError.VideoUnavailable(info?.playabilityReason?.takeIf { it.isNotBlank() }))
            }

            if (toKeep && info.isLive) throw AppException(AppError.VideoUnavailable(null))

            val source = withContext(Dispatchers.IO) { info.toSource() }
            val lacksProof = source is StreamSource.DashManifest && info.lacksProof()
            Log.d(TAG, "Client ${info.clientInfo}: ${source?.javaClass?.simpleName ?: "nothing to play"}${if (lacksProof) " without a proof" else ""}")
            if (source != null && (!toKeep || source is StreamSource.DashManifest || source is StreamSource.Progressive)) {
                val streams = VideoStreams(source, info.isLive, volumeFor(info.volumeLevel))
                // A single file is 360p at most, and without a proof there's only a minute. Another client may do better.
                if (source !is StreamSource.Progressive && !lacksProof) return streams
                if (secondBest == null || secondBest.source is StreamSource.Progressive && lacksProof) secondBest = streams
            }
            // They've all been asked, there are just those that give anything.
            if (info.clientInfo?.let(seen::add) == false) return secondBest ?: throw AppException(AppError.VideoUnavailable(null))
            switchClient(renewOnly = false)
        }
        return secondBest ?: throw AppException(AppError.VideoUnavailable(null))
    }

    /**
     * For when YouTube stops giving the streams away.
     *
     * @param renewOnly whether they have played before: then new ones from the same client may do
     */
    suspend fun switchClient(renewOnly: Boolean) = withContext(Dispatchers.IO) {
        if (renewOnly) service.switchNextClient() else service.switchNextClientNow()
    }

    private fun MediaItemFormatInfo.lacksProof(): Boolean =
        CoreClients.needsProof(clientInfo) && adaptiveFormats.orEmpty().none { format -> format.url?.let(PROOF::containsMatchIn) == true }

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
        val PROOF = Regex("[?&]pot=")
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
