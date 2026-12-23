package io.github.youtopia.data

import kotlin.math.abs

/**
 * How far to turn a video down for it not to be louder than others, 1 if it isn't. As YouTube itself does it, quieter
 * ones are left as they are.
 *
 * YouTube tells how many times louder than usual a video is, but the core only gives away 1 - that / 2, with all above
 * 1.95 told as 1.5. Those are taken for 1.95 here.
 *
 * @param level MediaItemFormatInfo.getVolumeLevel of the core
 */
fun volumeFor(level: Float): Float {
    val timesLouder = if (abs(level - LEVEL_OF_LOUDEST) < 0.0001f) LOUDEST else 2 - 2 * level
    return if (timesLouder in 1f..2f) 1 / timesLouder else 1f
}

private const val LEVEL_OF_LOUDEST = 0.25f
private const val LOUDEST = 1.95f
