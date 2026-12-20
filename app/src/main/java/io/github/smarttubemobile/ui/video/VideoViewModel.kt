package io.github.smarttubemobile.ui.video

import androidx.lifecycle.ViewModel
import io.github.smarttubemobile.player.VideoPlayer
import io.github.smarttubemobile.ui.appViewModelFactory

/** Keeps the video open for as long as its screen is there, through rotations and other screens on top. */
class VideoViewModel(val player: VideoPlayer) : ViewModel() {
    private var videoId: String? = null

    fun open(videoId: String) {
        this.videoId = videoId
        player.open(videoId)
    }

    override fun onCleared() {
        // Another screen may have opened its own video by now.
        if (player.state.value.videoId == videoId) player.close()
    }

    companion object {
        val Factory = appViewModelFactory { VideoViewModel(it.player) }
    }
}
