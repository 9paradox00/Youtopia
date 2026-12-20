package io.github.smarttubemobile.player

import io.github.smarttubemobile.data.SkipSegment

/**
 * Tells when to skip. Each segment is skipped once, and only when playback comes to its beginning: one who seeks
 * into the middle of a segment, or back to it, wants to see it.
 */
class SponsorSkipper(private val segments: List<SkipSegment>) {
    private val skipped = HashSet<SkipSegment>()

    fun segmentToSkip(positionMs: Long, speed: Float): SkipSegment? {
        val window = (START_WINDOW_MS * speed.coerceAtLeast(1f)).toLong()
        return segments.firstOrNull {
            positionMs >= it.startMs && positionMs < minOf(it.endMs, it.startMs + window) && it !in skipped
        }?.also(skipped::add)
    }

    private companion object {
        /** More than enough to be noticed between two checks. */
        const val START_WINDOW_MS = 1_500L
    }
}
