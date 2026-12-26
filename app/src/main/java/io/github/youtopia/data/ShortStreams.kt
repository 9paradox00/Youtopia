package io.github.youtopia.data

import android.util.Log
import java.io.IOException
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import org.json.JSONObject

/** What the quick way tells of a Short. @property author the channel */
class FoundShort(val title: String, val author: String?, val streams: VideoStreams)

/**
 * Where to get Shorts from. They're to begin at once, so each is asked for the quick way, see [ShortRequests], and
 * several at a time. The usual way, the core's, is for what that doesn't give: it's slower, but knows the account.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param ask the quick way, null if it doesn't give this one
 * @param usual the core's way
 * @param now in milliseconds, only to compare
 */
class ShortStreams(
    private val scope: CoroutineScope,
    private val ask: suspend (videoId: String) -> FoundShort?,
    private val usual: suspend (videoId: String) -> VideoStreams,
    private val now: () -> Long,
) {
    private class Asked(val answer: Deferred<FoundShort?>, val atMs: Long)

    /** The last ones. */
    private val asked = object : LinkedHashMap<String, Asked>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, Asked>) = size > MAX_KEPT
    }
    private val refusals = HashMap<String, Int>()

    fun lookUpAhead(videoIds: List<String>) = videoIds.forEach { if (!isRefused(it)) answer(it) }

    /** Null if the quick way doesn't give it. Fails if there's no network. */
    suspend fun find(videoId: String): FoundShort? = try {
        answer(videoId).await()
    } catch (e: IOException) {
        throw AppException(AppError.Network, e)
    }

    suspend fun streams(videoId: String): VideoStreams = (if (isRefused(videoId)) null else find(videoId)?.streams) ?: usual(videoId)

    /**
     * For when YouTube doesn't give what it has promised. The first time new promises may do: the network has changed, or
     * they have grown old. The second time it's the usual way's turn.
     *
     * @return false if it was the usual way already
     */
    fun refuse(videoId: String): Boolean {
        if (isRefused(videoId)) return false
        refusals.merge(videoId, 1, Int::plus)
        // The others are no better.
        asked.clear()
        return true
    }

    private fun isRefused(videoId: String) = (refusals[videoId] ?: 0) >= MAX_REFUSALS

    private fun answer(videoId: String): Deferred<FoundShort?> {
        asked[videoId]?.takeIf { now() - it.atMs < FRESH_MS && !it.hasFailed }?.let { return it.answer }
        val answer = scope.async {
            try {
                ask(videoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Not the quick way: ${e.safeDescription}")
                null
            }
        }
        asked.remove(videoId)
        asked[videoId] = Asked(answer, now())
        return answer
    }

    /** It's worth another try as soon as it's asked for again. */
    private val Asked.hasFailed get() = answer.isCompleted && answer.isCancelled

    companion object {
        private const val TAG = "Streams"
        private const val MAX_KEPT = 40
        private const val MAX_REFUSALS = 2

        /** YouTube gives them away for six hours. */
        private const val FRESH_MS = 5 * 60 * 60 * 1000L

        /** @return null if it can't be played like this */
        internal fun read(player: JSONObject): FoundShort? {
            val details = player.optJSONObject("videoDetails") ?: return null
            if (player.optJSONObject("playabilityStatus")?.optString("status") != "OK" || details.optBoolean("isLive")) return null
            val formats = player.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return null
            // With a puzzle to solve they'd be slow, or not given at all. That's what the core is for.
            if ((0..<formats.length()).any { formats.getJSONObject(it).optString("url").let { url -> url.isEmpty() || PUZZLE in url } }) return null
            val info = ShortRequests.formats(player)?.takeIf { it.containsDashFormats() } ?: return null
            return FoundShort(
                title = details.optString("title"),
                author = details.optString("author").takeIf { it.isNotBlank() },
                streams = VideoStreams(StreamSource.DashManifest(info.createMpdStream().use { it.readBytes() }), isLive = false, volumeFor(player)),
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
