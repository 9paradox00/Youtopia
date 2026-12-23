package io.github.youtopia.playback

import androidx.media3.common.Player

/** What the player's volume is made of. It's only turned down, which costs no battery: the sound isn't processed. */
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

    private fun apply() {
        player.volume = ofVideo * fade
    }
}
