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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Clients that needn't prove to YouTube what they are, see [CoreClients]. Null is for no answer. */
interface ProoflessClients {
    suspend fun tv(videoId: String): MediaItemFormatInfo?

    /** Whether the last answer to [tv] was that one has to sign in. */
    fun needsAccount(): Boolean

    /** For what the TV isn't given in a way that can be played: what is on now. */
    suspend fun headset(videoId: String): MediaItemFormatInfo?

    /** The next answers are to be new ones. */
    fun forget()
}

/**
 * Where to get a video from.
 *
 * The core asks YouTube on behalf of one of YouTube's own apps (a TV, a browser and so on), here called a client. Some
 * of them have to prove what they are, which takes a WebView and which not every device can do. So first those are asked
 * that needn't, and the core's usual way is only a spare, for when YouTube gives them nothing.
 *
 * To some clients YouTube offers only SABR, a protocol of its own that Media3 can't play, so the usual way goes through
 * them until one gets something else. The core goes on with the client that worked.
 *
 * Nothing is taken on trust: without a proof that's believed YouTube may give the first minute and refuse the rest, so
 * what's found is checked.
 *
 * @param isRefused whether YouTube doesn't give away what's at this address, see [StreamCheck]
 * @param scope for what the core is still busy with when it isn't waited for any more
 * @param now in milliseconds, only to compare
 */
class StreamRepository(
    private val service: ServiceManager,
    private val isRefused: suspend (url: String) -> Boolean,
    private val proofless: ProoflessClients,
    private val scope: CoroutineScope,
    private val now: () -> Long,
) {
    private val hasLooked = AtomicBoolean()

    /** Whether the last streams are from a client without a proof. */
    @Volatile private var isProofless = false
    /** The last video whose streams are from the core's usual way. */
    @Volatile private var lastUsual: String? = null
    /** When these were last asked for anew, null if never. */
    @Volatile private var renewedAt: Long? = null
    /** Till when the usual way goes first: YouTube has refused what was given without a proof. */
    @Volatile private var usualFirstUntil: Long? = null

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
        val isUsualFirst = usualFirstUntil?.let { now() < it } == true
        var refusal: AppException? = null
        if (!isUsualFirst) {
            try {
                findProofless(videoId, toKeep)?.let { return it }
            } catch (e: AppException) {
                refusal = e
            }
        }
        val usual = scope.async { result { findUsual(videoId, toKeep) } }
        try {
            val found = withTimeoutOrNull(PATIENCE_MS) { usual.await() }
            if (found?.isSuccess != true) {
                if (found == null) Log.w(TAG, "The core takes long")
                // It isn't worth a long wait: seldom another client is given what one is told isn't there.
                if (found == null && refusal != null) throw refusal
                if (isUsualFirst) {
                    result { findProofless(videoId, toKeep) }.onFailure { refusal = it as? AppException }.getOrNull()?.let { return it }
                }
            }
            return (found ?: usual.await()).getOrElse { throw it.orRequestToSignIn(refusal) }.also {
                isProofless = false
                lastUsual = videoId
            }
        } catch (e: CancellationException) {
            usual.cancel()
            throw e
        }
    }

    /** The core's own refusal doesn't tell whether an account would help, [first] does. */
    private fun Throwable.orRequestToSignIn(first: AppException?): Throwable {
        val asked = (first?.error as? AppError.VideoUnavailable)?.takeIf { it.needsAccount } ?: return this
        val last = generateSequence(this) { it.cause }.filterIsInstance<AppException>().firstOrNull()?.error as? AppError.VideoUnavailable ?: return this
        return AppException(last.copy(reason = last.reason ?: asked.reason, needsAccount = true), this)
    }

    /** Null if there's none. It comes with the streams, so this is quick for the video that's playing. */
    suspend fun storyboard(videoId: String): Storyboard? {
        val board = if (videoId == lastUsual) service.mediaItemService.getStoryboardObserve(videoId).awaitCore()
        else proofless.tv(videoId)?.createStoryboard()
        return board?.toStoryboard()
    }

    private suspend fun <T> result(find: suspend () -> T): Result<T> = try {
        Result.success(find())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * @return null if there's nothing good
     * @throws AppException with what YouTube says if it refuses to play it
     */
    private suspend fun findProofless(videoId: String, toKeep: Boolean): VideoStreams? {
        val tv = proofless.tv(videoId) ?: return null
        if (tv.isUnplayable) throw AppException(AppError.VideoUnavailable(tv.playabilityReason?.takeIf { it.isNotBlank() }, proofless.needsAccount()))
        if (toKeep && tv.isLive) throw AppException(AppError.VideoUnavailable(null))
        val info = if (tv.isInSegments()) proofless.headset(videoId) ?: return null else tv
        if (info.isUnplayable || !info.containsMedia()) return null
        val source = withContext(Dispatchers.IO) { info.toSource() }
        val isGood = source != null && source !is StreamSource.Progressive && (!toKeep || source is StreamSource.DashManifest) && !info.areRefused(source)
        Log.d(TAG, "Without a proof: ${source?.javaClass?.simpleName ?: "nothing to play"}${if (isGood) "" else ", no good"}")
        if (!isGood) return null
        isProofless = true
        if (lastUsual == videoId) lastUsual = null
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
            withContext(Dispatchers.IO) { service.switchNextClientNow() }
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
    suspend fun switchClient(renewOnly: Boolean) {
        if (!isProofless) return withContext(Dispatchers.IO) { if (renewOnly) service.switchNextClient() else service.switchNextClientNow() }
        proofless.forget()
        val last = renewedAt
        renewedAt = now()
        // New ones have already been refused, so it isn't their age.
        if (last != null && now() - last < RENEWED_MS) usualFirstUntil = now() + USUAL_FIRST_MS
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
        const val CLIENTS = 6

        /** A device that can make the proof takes half of that at most, even the first time. */
        const val PATIENCE_MS = 6_000L

        const val RENEWED_MS = 60_000L
        const val USUAL_FIRST_MS = 30 * 60_000L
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
