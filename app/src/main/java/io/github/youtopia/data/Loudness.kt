package io.github.youtopia.data

import kotlin.math.abs

/**
 * How many times louder to make a video for it to be as loud as others, below 1 if it's too loud.
 *
 * YouTube tells how many times louder than usual a video is, but the core only gives away 1 - that / 2, with all above
 * 1.95 told as 1.5. Those are taken for 1.95 here.
 *
 * @param level MediaItemFormatInfo.getVolumeLevel of the core
 */
fun volumeFor(level: Float): Float {
    val timesLouder = if (abs(level - LEVEL_OF_LOUDEST) < 0.0001f) LOUDEST else 2 - 2 * level
    return volumeForTimesLouder(timesLouder)
}

/** The same for when it's known how many times louder than usual the video is. */
internal fun volumeForTimesLouder(timesLouder: Float): Float = when {
    timesLouder >= 1 -> 1 / timesLouder
    timesLouder > HARDLY_QUIETER -> 1f
    else -> (1 / timesLouder).coerceAtMost(MOST)
}

private const val LEVEL_OF_LOUDEST = 0.25f
private const val LOUDEST = 1.95f

/** By 1 dB, which isn't heard. Making a video louder takes work, unlike turning it down. */
private const val HARDLY_QUIETER = 0.89f

/** 6 dB: noise gets louder too. */
private const val MOST = 2f
