package io.github.youtopia.playback

import androidx.media3.common.Player

/** What the player's volume is made of. It can only turn the sound down, for more there's [QuietBoost]. */
class Volume(private val player: Player) {
    /** Evens out videos that are louder than others, see [io.github.youtopia.data.VideoStreams.volume]. */
    var ofVideo = 1f
        set(value) {
            field = value
            apply()
        }

    /** Falls to nothing before the [SleepTimer] stops playback. */
    var fade = 1f
        set(value) {
            field = value
            apply()
        }

    /** While the sound comes from a TV that plays the same. */
    var isMuted = false
        set(value) {
            field = value
            apply()
        }

    private fun apply() {
        player.volume = if (isMuted) 0f else ofVideo.coerceAtMost(1f) * fade
    }
}
