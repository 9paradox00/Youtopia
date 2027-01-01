package io.github.youtopia.playback

import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.media3.session.SessionCommand
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import io.github.youtopia.data.AppError
import io.github.youtopia.data.SkipCategory
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Video
import kotlinx.serialization.Serializable

/**
 * What the playback service knows beyond the player's own state. It reaches the screens as the session's extras.
 *
 * @property error why the video doesn't play, once the service has given up on it. The player's own error may come
 *   and go meanwhile, while other streams are being tried.
 * @property report what exactly it was, see [report]. Null if [error] says it all
 * @property segments the parts that are skipped, in order
 * @property sleep when playback stops by itself, null if it doesn't
 * @property nextAtMs when [next] begins by itself, by [android.os.SystemClock.elapsedRealtime]. Null unless it's about to
 * @property next what the player goes on to when asked for the next one, null if there's none or it isn't known yet
 * @property queued those the user has queued, in order
 */
data class PlaybackStatus(
    val error: AppError? = null,
    val report: String? = null,
    val segments: List<SkipSegment> = emptyList(),
    val sleep: Sleep? = null,
    val next: Video? = null,
    val nextAtMs: Long? = null,
    val queued: List<Video> = emptyList(),
) {
    val needsAccount: Boolean get() = (error as? AppError.VideoUnavailable)?.needsAccount == true

    fun toBundle(): Bundle = bundleOf(
        ERROR to when (error) {
            null -> null
            AppError.Network -> NETWORK
            is AppError.VideoUnavailable -> UNAVAILABLE
            AppError.NoVideos, AppError.Unknown -> UNKNOWN
        },
        REASON to (error as? AppError.VideoUnavailable)?.reason,
        NEEDS_ACCOUNT to needsAccount,
        REPORT to report,
        SEGMENT_STARTS to segments.map { it.startMs }.toLongArray(),
        SEGMENT_ENDS to segments.map { it.endMs }.toLongArray(),
        SEGMENT_CATEGORIES to segments.map { it.category.id }.toTypedArray(),
        SLEEP_AT_END to (sleep == Sleep.AtEnd),
        SLEEP_MINUTES to (sleep as? Sleep.After)?.minutes,
        SLEEP_AT to (sleep as? Sleep.After)?.atMs,
        NEXT to next?.let { encodeToSavedState(it) },
        NEXT_AT to nextAtMs,
        QUEUED to encodeToSavedState(queued),
    )

    companion object {
        private const val ERROR = "error"
        private const val REASON = "reason"
        private const val NEEDS_ACCOUNT = "needs_account"
        private const val REPORT = "report"
        private const val NETWORK = "network"
        private const val UNAVAILABLE = "unavailable"
        private const val UNKNOWN = "unknown"
        private const val SEGMENT_STARTS = "segment_starts"
        private const val SEGMENT_ENDS = "segment_ends"
        private const val SEGMENT_CATEGORIES = "segment_categories"
        private const val SLEEP_AT_END = "sleep_at_end"
        private const val SLEEP_MINUTES = "sleep_minutes"
        private const val SLEEP_AT = "sleep_at"
        private const val NEXT = "next"
        private const val NEXT_AT = "next_at"
        private const val QUEUED = "queued"

        fun from(bundle: Bundle): PlaybackStatus {
            val starts = bundle.getLongArray(SEGMENT_STARTS) ?: LongArray(0)
            val ends = bundle.getLongArray(SEGMENT_ENDS) ?: LongArray(0)
            val categories = bundle.getStringArray(SEGMENT_CATEGORIES).orEmpty()
            return PlaybackStatus(
                error = when (bundle.getString(ERROR)) {
                    NETWORK -> AppError.Network
                    UNAVAILABLE -> AppError.VideoUnavailable(bundle.getString(REASON), bundle.getBoolean(NEEDS_ACCOUNT))
                    UNKNOWN -> AppError.Unknown
                    else -> null
                },
                report = bundle.getString(REPORT),
                segments = starts.indices.mapNotNull { i ->
                    val category = SkipCategory.entries.find { it.id == categories.getOrNull(i) }
                    if (category == null || i >= ends.size) null else SkipSegment(starts[i], ends[i], category)
                },
                sleep = when {
                    bundle.getBoolean(SLEEP_AT_END) -> Sleep.AtEnd
                    bundle.getLong(SLEEP_AT) > 0 -> Sleep.After(bundle.getInt(SLEEP_MINUTES), bundle.getLong(SLEEP_AT))
                    else -> null
                },
                next = bundle.getBundle(NEXT)?.let { decodeFromSavedState<Video>(it) },
                nextAtMs = bundle.getLong(NEXT_AT).takeIf { it > 0 },
                queued = bundle.getBundle(QUEUED)?.let { decodeFromSavedState<List<Video>>(it) }.orEmpty(),
            )
        }
    }
}

/** What a screen asks to do with a [video] and the queue, see [WatchQueue.queued]. */
@Serializable
data class QueueChange(val action: Action, val video: Video) {
    enum class Action { PlayNext, Add, Remove, Play }
}

/** Commands between the playback service and the app's own screens. */
object PlaybackCommands {
    /** From a screen: try the video again after an error, from where it was. */
    val RETRY = SessionCommand("io.github.youtopia.RETRY", Bundle.EMPTY)

    /** From a screen: stop by itself, see [sleepArgs]. */
    val SLEEP = SessionCommand("io.github.youtopia.SLEEP", Bundle.EMPTY)

    /** From a screen: not to go on with the next video by itself this time. */
    val STAY = SessionCommand("io.github.youtopia.STAY", Bundle.EMPTY)

    /** From a screen: see [queueArgs]. */
    val QUEUE = SessionCommand("io.github.youtopia.QUEUE", Bundle.EMPTY)

    /** From a screen: have these Shorts ready while nothing is open, see [prepareArgs]. */
    val PREPARE = SessionCommand("io.github.youtopia.PREPARE", Bundle.EMPTY)

    /** From a screen: a TV leads, see [alongArgs]. */
    val ALONG = SessionCommand("io.github.youtopia.ALONG", Bundle.EMPTY)

    /** From the notification shade: like the video, or take that back. */
    val LIKE = SessionCommand("io.github.youtopia.LIKE", Bundle.EMPTY)

    /** From the service: it was time to sleep, and playback has stopped. */
    val SLEPT = SessionCommand("io.github.youtopia.SLEPT", Bundle.EMPTY)

    /** From the service: a segment has just been skipped. */
    val SKIPPED = SessionCommand("io.github.youtopia.SKIPPED", Bundle.EMPTY)

    /** From the service: YouTube hasn't given the subtitles. */
    val SUBTITLES_REFUSED = SessionCommand("io.github.youtopia.SUBTITLES_REFUSED", Bundle.EMPTY)

    fun sleepArgs(sleep: Sleep?) = PlaybackStatus(sleep = sleep).toBundle()
    fun sleep(args: Bundle): Sleep? = PlaybackStatus.from(args).sleep

    /** @param change null to empty the queue */
    fun queueArgs(change: QueueChange?): Bundle = bundleOf(CHANGE to change?.let { encodeToSavedState(it) })
    fun queueChange(args: Bundle): QueueChange? = args.getBundle(CHANGE)?.let { decodeFromSavedState<QueueChange>(it) }
    private const val CHANGE = "change"

    /**
     * @param isAlong whether a TV plays the same video, and this one only follows it: nothing is skipped or played next by itself
     * @param isMuted whether the sound is only heard from there
     */
    fun alongArgs(isAlong: Boolean, isMuted: Boolean): Bundle = bundleOf(IS_ALONG to isAlong, IS_MUTED to isMuted)
    fun isAlong(args: Bundle): Boolean = args.getBoolean(IS_ALONG)
    fun isMuted(args: Bundle): Boolean = args.getBoolean(IS_MUTED)
    private const val IS_ALONG = "along"
    private const val IS_MUTED = "muted"

    fun prepareArgs(videos: List<Video>): Bundle = bundleOf(VIDEOS to encodeToSavedState(videos))
    fun toPrepare(args: Bundle): List<Video> = args.getBundle(VIDEOS)?.let { decodeFromSavedState<List<Video>>(it) }.orEmpty()
    private const val VIDEOS = "videos"

    fun skippedArgs(segment: SkipSegment) = PlaybackStatus(segments = listOf(segment)).toBundle()
    fun skippedSegment(args: Bundle): SkipSegment? = PlaybackStatus.from(args).segments.singleOrNull()
}
