package io.github.youtopia.data

import android.util.Log
import java.io.IOException
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * What the quick way tells of a video.
 *
 * @property author the channel
 * @property storyboard only if it was asked for as a whole
 */
class QuickVideo(val title: String, val author: String?, val streams: VideoStreams, val storyboard: Storyboard? = null)

/**
 * Where to get videos from. They're to begin at once, so each is asked for the quick way, see [QuickRequests], and
 * several at a time. The usual way, the core's, is for what that doesn't give: it's slower, but knows the account.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param ask the quick way, null if it doesn't give this one. As a whole it's with what Shorts have no use for: subtitles
 * and the frames to seek by.
 * @param ask is told the address of a stream as soon as it's known, which is well before the rest of the answer is read
 * @param usual the core's way
 * @param connect see [StreamServer]
 * @param now in milliseconds, only to compare
 */
class QuickStreams(
    private val scope: CoroutineScope,
    private val ask: suspend (videoId: String, isWhole: Boolean, onAddress: (String) -> Unit) -> QuickVideo?,
    private val usual: suspend (videoId: String) -> VideoStreams,
    private val now: () -> Long,
    private val connect: suspend (address: String) -> Unit = {},
) {
    private class Asked(val answer: Deferred<QuickVideo?>, val address: CompletableDeferred<String?>, val isWhole: Boolean, val atMs: Long) {
        var isConnected = false
    }

    /** The last ones. */
    private val asked = object : LinkedHashMap<String, Asked>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, Asked>) = size > MAX_KEPT
    }
    private val refusals = HashMap<String, Int>()
    /** When each has been asked for within the last hour, whatever it was for. */
    private val askedAt = ArrayDeque<Long>()

    /** Those last given the quick way rather than the usual one. */
    private val given = HashSet<String>()

    fun lookUpAhead(videos: List<Video>) = videos.forEach { if (!it.isLive && !isRefused(it.id)) answer(it.id, isWhole = !it.isShorts) }

    /**
     * For those that are in sight, any of which may be opened. It's far from certain, so it stops well before YouTube would
     * take it for too much: a guest is given some 300 videos an hour.
     */
    fun lookUpVisible(videos: List<Video>) = videos.forEach {
        while (askedAt.isNotEmpty() && now() - askedAt.first() >= HOUR_MS) askedAt.removeFirst()
        if (askedAt.size < MAX_AN_HOUR) lookUpAhead(listOf(it))
    }

    /**
     * For one that's being opened: looks it up if it isn't yet, and connects to the server it's on while the player gets ready.
     */
    fun getReadyToOpen(video: Video) {
        if (video.isLive || isRefused(video.id)) return
        lookUpAhead(listOf(video))
        val asked = asked[video.id] ?: return
        if (asked.isConnected) return
        asked.isConnected = true
        scope.launch { asked.address.await()?.let { connect(it) } }
    }

    /** They're only given away to the network they've been asked from. */
    fun forget() = asked.clear()

    /** What a Short is. Null if the quick way doesn't give it. Fails if there's no network. */
    suspend fun find(videoId: String): QuickVideo? = find(videoId, isWhole = false)

    private suspend fun find(videoId: String, isWhole: Boolean): QuickVideo? = try {
        answer(videoId, isWhole).await()
    } catch (e: IOException) {
        throw AppException(AppError.Network, e)
    }

    suspend fun streams(video: Video): VideoStreams {
        getReadyToOpen(video)
        // What's on now is only given the usual way.
        val found = if (video.isLive || isRefused(video.id)) null else find(video.id, isWhole = !video.isShorts)
        if (found == null) {
            given -= video.id
            return usual(video.id)
        }
        given += video.id
        return found.streams
    }

    /** Of a video that has been looked up already, null if it isn't known. */
    suspend fun storyboard(videoId: String): Storyboard? =
        if (videoId in given) asked[videoId]?.takeIf { it.isWhole }?.answer?.await()?.storyboard else null

    /**
     * For when YouTube doesn't give what it has promised. The first time new promises may do: the network has changed, or
     * they have grown old. The second time it's the usual way's turn.
     *
     * @return false if it was the usual way already
     */
    fun refuse(videoId: String): Boolean {
        if (videoId !in given || isRefused(videoId)) return false
        refusals.merge(videoId, 1, Int::plus)
        // The others are no better.
        asked.clear()
        return true
    }

    private fun isRefused(videoId: String) = (refusals[videoId] ?: 0) >= MAX_REFUSALS

    private fun answer(videoId: String, isWhole: Boolean): Deferred<QuickVideo?> {
        asked[videoId]?.takeIf { (it.isWhole || !isWhole) && now() - it.atMs < FRESH_MS && !it.hasFailed }?.let { return it.answer }
        val address = CompletableDeferred<String?>()
        val answer = scope.async {
            try {
                ask(videoId, isWhole, address::complete)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Not the quick way: ${e.safeDescription}")
                null
            } finally {
                address.complete(null)
            }
        }
        asked.remove(videoId)
        askedAt += now()
        asked[videoId] = Asked(answer, address, isWhole, now())
        return answer
    }

    /** It's worth another try as soon as it's asked for again. */
    private val Asked.hasFailed get() = answer.isCompleted && answer.isCancelled

    companion object {
        private const val TAG = "Streams"
        private const val MAX_KEPT = 40
        private const val MAX_REFUSALS = 2

        private const val HOUR_MS = 60 * 60 * 1000L
        private const val MAX_AN_HOUR = 150

        /** YouTube gives them away for six hours. */
        private const val FRESH_MS = 5 * 60 * 60 * 1000L

        /** Of any of its streams: they're all on the same server. */
        internal fun address(player: JSONObject): String? =
            player.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")?.optJSONObject(0)?.optString("url")?.ifEmpty { null }

        /** @return null if it can't be played like this */
        internal fun read(player: JSONObject, isWhole: Boolean): QuickVideo? {
            val details = player.optJSONObject("videoDetails") ?: return null
            if (player.optJSONObject("playabilityStatus")?.optString("status") != "OK" || details.optBoolean("isLive")) return null
            val formats = player.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return null
            // With a puzzle to solve they'd be slow, or not given at all. That's what the core is for.
            if ((0..<formats.length()).any { formats.getJSONObject(it).optString("url").let { url -> url.isEmpty() || PUZZLE in url } }) return null
            // Neither can what was on until lately: it's still in pieces.
            val info = QuickRequests.formats(player, isWhole)?.takeIf { it.containsDashFormats() && !it.isInSegments() } ?: return null
            return QuickVideo(
                title = details.optString("title"),
                author = details.optString("author").takeIf { it.isNotBlank() },
                streams = VideoStreams(
                    StreamSource.DashManifest(
                        xml = info.createMpdStream().use { it.readBytes() },
                        subtitles = if (isWhole) info.subtitleTracks() else emptyList(),
                    ),
                    isLive = false,
                    volumeFor(player),
                ),
                storyboard = if (isWhole) info.createStoryboard()?.toStoryboard() else null,
            )
        }

        private val PUZZLE = Regex("[?&]n=")

        /** This client is told how loud the sound is and how loud it should be, others the difference. */
        private fun volumeFor(player: JSONObject): Float {
            val audio = player.optJSONObject("playerConfig")?.optJSONObject("audioConfig") ?: return 1f
            val louderDb = audio.optDouble("loudnessDb").takeUnless { it.isNaN() }
                ?: (audio.optDouble("trackAbsoluteLoudnessLkfs") - audio.optDouble("loudnessTargetLkfs")).takeUnless { it.isNaN() }
                ?: return 1f
            return volumeForTimesLouder(10.0.pow(louderDb / 20).toFloat())
        }
    }
}
