package io.github.youtopia.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.DashManifest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** @property lines what YouTube calls 1080p and so on, not necessarily the height */
data class Quality(val lines: Int, val width: Int, val height: Int, val frameRate: Int) {
    val label = if (frameRate > 30) "${lines}p$frameRate" else "${lines}p"
}

private val STANDARD_LINES = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)

/** A wide film 1920x804 is 1080p as well, and so is a vertical video 1080x1920. */
fun qualityLines(width: Int, height: Int): Int {
    val lines = max(min(width, height), (max(width, height) * 9f / 16).roundToInt())
    return STANDARD_LINES.minBy { abs(it - lines) }
}

/** Those the device can play, the best first. */
fun Tracks.qualities(): List<Quality> = groups
    .filter { it.type == C.TRACK_TYPE_VIDEO }
    .flatMap { group -> (0 until group.length).filter(group::isTrackSupported).map(group::getTrackFormat) }
    .qualities()

/** All there are, whether or not the device can play them. */
@OptIn(UnstableApi::class)
fun DashManifest.qualities(): List<Quality> = (0 until periodCount).flatMap { getPeriod(it).adaptationSets }
    .filter { it.type == C.TRACK_TYPE_VIDEO }
    .flatMap { set -> set.representations.map { it.format } }
    .qualities()

private fun List<Format>.qualities() = this
    .filter { it.width > 0 && it.height > 0 }
    .map { Quality(qualityLines(it.width, it.height), it.width, it.height, it.frameRate.roundToInt().coerceAtLeast(0)) }
    .bestOfEach()

fun List<Quality>.bestOfEach(): List<Quality> =
    groupBy { it.lines }.values.map { same -> same.maxBy { it.frameRate } }.sortedByDescending { it.lines }

/** The wanted one, or else the closest below it, or else the lowest. Expects the best first. */
fun List<Quality>.closestTo(lines: Int): Quality? = firstOrNull { it.lines <= lines } ?: lastOrNull()
