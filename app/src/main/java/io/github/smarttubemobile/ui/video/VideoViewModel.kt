package io.github.smarttubemobile.ui.video

import android.content.ComponentName
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.smarttubemobile.player.PlaybackService
import io.github.smarttubemobile.player.PlayerSettings
import io.github.smarttubemobile.player.VideoInfo
import io.github.smarttubemobile.player.VideoPlayer
import io.github.smarttubemobile.ui.appViewModelFactory

/** Keeps the video open for as long as its screen is there, through rotations and other screens on top. */
class VideoViewModel(
    context: Context,
    val player: VideoPlayer,
    private val settings: PlayerSettings,
) : ViewModel() {
    private var videoId: String? = null

    /**
     * Not for the controls, they use [player] directly: being connected keeps the service, and with it the sound
     * when the app is out of sight.
     */
    private val serviceConnection = MediaController.Builder(
        context,
        SessionToken(context, ComponentName(context, PlaybackService::class.java)),
    ).buildAsync()

    fun open(video: VideoInfo) {
        videoId = video.id
        player.open(video)
    }

    /** True the first time only, the system won't ask again after a refusal or two anyway. */
    fun shouldAskForNotifications(): Boolean {
        if (settings.askedForNotifications) return false
        settings.askedForNotifications = true
        return true
    }

    override fun onCleared() {
        // Another screen may have opened its own video by now.
        if (player.state.value.videoId == videoId) player.close()
        MediaController.releaseFuture(serviceConnection)
    }

    companion object {
        val Factory = appViewModelFactory { VideoViewModel(it, it.player, it.playerSettings) }
    }
}
