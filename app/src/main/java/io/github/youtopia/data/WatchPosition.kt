package io.github.youtopia.data

import kotlin.math.abs
import kotlinx.serialization.Serializable

/** Where a video was left, and [atMs] when that was known. */
@Serializable
data class WatchPosition(val positionMs: Long, val durationMs: Long, val atMs: Long) {
    /** How much of the video has been watched, from 0 to 1. All of it if there are only the credits left. */
    val share: Float
        get() = when {
            durationMs <= 0 -> 0f
            isFinished -> 1f
            else -> (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        }

    /** From how much on YouTube counts it as watched, too. */
    private val isFinished get() = positionMs >= durationMs * 0.95

    /** Whether it has been watched to the end, for it not to be recommended again: what's left may well be the credits. */
    val isWatched: Boolean get() = share >= WATCHED_SHARE

    /**
     * Where to go on, null to start from the beginning: that's for what was watched to the end or hardly begun, and for
     * short videos. Most of those are songs.
     */
    val resumeMs: Long?
        get() = positionMs.takeIf { durationMs >= LONG_MS && it >= BEGUN_MS && !isFinished }
}

/**
 * The later of what's known on this device and what YouTube has told, which includes the user's other devices.
 *
 * YouTube learns of what's watched here now and then, so when it says about the same or has said it only a moment later,
 * this device knows better.
 */
fun laterPosition(here: WatchPosition?, told: WatchPosition?): WatchPosition? = when {
    here == null -> told
    told == null -> here
    told.atMs - here.atMs < TELLING_MS || abs(told.share - here.share) <= 0.03f -> here
    else -> told
}

private const val WATCHED_SHARE = 0.9f
private const val LONG_MS = 6 * 60_000L
private const val BEGUN_MS = 10_000L
private const val TELLING_MS = 2 * 60_000L
