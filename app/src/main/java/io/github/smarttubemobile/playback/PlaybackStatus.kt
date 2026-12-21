package io.github.smarttubemobile.playback

import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.media3.session.SessionCommand
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.SkipCategory
import io.github.smarttubemobile.data.SkipSegment

/**
 * What the playback service knows beyond the player's own state. It reaches the screens as the session's extras.
 *
 * @property error why the video doesn't play, once the service has given up on it. The player's own error may come
 *   and go meanwhile, while other streams are being tried.
 * @property segments the parts that are skipped, in order
 */
data class PlaybackStatus(
    val error: AppError? = null,
    val segments: List<SkipSegment> = emptyList(),
) {
    fun toBundle(): Bundle = bundleOf(
        ERROR to when (error) {
            null -> null
            AppError.Network -> NETWORK
            is AppError.VideoUnavailable -> UNAVAILABLE
            AppError.Unknown -> UNKNOWN
        },
        REASON to (error as? AppError.VideoUnavailable)?.reason,
        SEGMENT_STARTS to segments.map { it.startMs }.toLongArray(),
        SEGMENT_ENDS to segments.map { it.endMs }.toLongArray(),
        SEGMENT_CATEGORIES to segments.map { it.category.id }.toTypedArray(),
    )

    companion object {
        private const val ERROR = "error"
        private const val REASON = "reason"
        private const val NETWORK = "network"
        private const val UNAVAILABLE = "unavailable"
        private const val UNKNOWN = "unknown"
        private const val SEGMENT_STARTS = "segment_starts"
        private const val SEGMENT_ENDS = "segment_ends"
        private const val SEGMENT_CATEGORIES = "segment_categories"

        fun from(bundle: Bundle): PlaybackStatus {
            val starts = bundle.getLongArray(SEGMENT_STARTS) ?: LongArray(0)
            val ends = bundle.getLongArray(SEGMENT_ENDS) ?: LongArray(0)
            val categories = bundle.getStringArray(SEGMENT_CATEGORIES).orEmpty()
            return PlaybackStatus(
                error = when (bundle.getString(ERROR)) {
                    NETWORK -> AppError.Network
                    UNAVAILABLE -> AppError.VideoUnavailable(bundle.getString(REASON))
                    UNKNOWN -> AppError.Unknown
                    else -> null
                },
                segments = starts.indices.mapNotNull { i ->
                    val category = SkipCategory.entries.find { it.id == categories.getOrNull(i) }
                    if (category == null || i >= ends.size) null else SkipSegment(starts[i], ends[i], category)
                },
            )
        }
    }
}

/** Commands between the playback service and the app's own screens. */
object PlaybackCommands {
    /** From a screen: try the video again after an error, from where it was. */
    val RETRY = SessionCommand("io.github.smarttubemobile.RETRY", Bundle.EMPTY)

    /** From the service: a segment has just been skipped. */
    val SKIPPED = SessionCommand("io.github.smarttubemobile.SKIPPED", Bundle.EMPTY)

    /** From the service: YouTube hasn't given the subtitles. */
    val SUBTITLES_REFUSED = SessionCommand("io.github.smarttubemobile.SUBTITLES_REFUSED", Bundle.EMPTY)

    fun skippedArgs(segment: SkipSegment) = PlaybackStatus(segments = listOf(segment)).toBundle()
    fun skippedSegment(args: Bundle): SkipSegment? = PlaybackStatus.from(args).segments.singleOrNull()
}
