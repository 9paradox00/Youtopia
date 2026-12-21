package io.github.smarttubemobile.ui.video

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.SkipSegment
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.data.safeDescription
import io.github.smarttubemobile.playback.PlaybackCommands
import io.github.smarttubemobile.playback.PlaybackService
import io.github.smarttubemobile.playback.PlaybackStatus
import io.github.smarttubemobile.playback.VideoItems
import io.github.smarttubemobile.settings.PlayerSettings
import io.github.smarttubemobile.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/**
 * Plays [video] in the playback service for as long as its screen is there, through rotations and other screens on
 * top, and stops it once the screen is closed.
 */
class VideoViewModel(
    context: Context,
    private val video: Video,
    private val youTube: YouTubeRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    private val _player = MutableStateFlow<Player?>(null)

    /** Null until connected to the service. */
    val player: StateFlow<Player?> = _player.asStateFlow()

    private val _status = MutableStateFlow(PlaybackStatus())
    val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    private val _skipped = MutableSharedFlow<SkipSegment>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Segments as they're skipped. */
    val skipped: SharedFlow<SkipSegment> = _skipped.asSharedFlow()

    private val _description = MutableStateFlow<String?>(null)
    val description: StateFlow<String?> = _description.asStateFlow()

    val settings: StateFlow<PlayerSettings> =
        settingsRepository.player.stateIn(viewModelScope, SharingStarted.Eagerly, PlayerSettings())

    private val listener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            _status.value = PlaybackStatus.from(extras)
        }

        override fun onCustomCommand(
            controller: MediaController,
            command: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (command.customAction == PlaybackCommands.SKIPPED.customAction) {
                PlaybackCommands.skippedSegment(args)?.let(_skipped::tryEmit)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private val connection = MediaController.Builder(
        context,
        SessionToken(context, ComponentName(context, PlaybackService::class.java)),
    ).setListener(listener).buildAsync()

    init {
        viewModelScope.launch { connect() }
        viewModelScope.launch { loadDescription() }
    }

    fun retry() {
        val controller = _player.value as? MediaController ?: return
        controller.sendCustomCommand(PlaybackCommands.RETRY, Bundle.EMPTY)
    }

    /** @param lines null to let the player decide */
    fun setQuality(lines: Int?) {
        viewModelScope.launch { settingsRepository.setQuality(lines) }
    }

    fun setSkipSponsors(skip: Boolean) {
        viewModelScope.launch { settingsRepository.setSkipSponsors(skip) }
    }

    fun setPictureInPicture(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setPictureInPicture(enabled) }
    }

    /** True the first time only: after a refusal or two the system won't ask anyway. */
    suspend fun shouldAskForNotifications(): Boolean {
        if (settingsRepository.player.first().askedForNotifications) return false
        settingsRepository.setAskedForNotifications()
        return true
    }

    private suspend fun connect() {
        val controller = try {
            connection.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "No playback service: ${e.safeDescription}")
            _status.value = PlaybackStatus(AppError.Unknown)
            return
        }
        // Coming back from the notification, the video is playing already.
        if (controller.currentMediaItem?.mediaId == video.id) {
            _status.value = PlaybackStatus.from(controller.sessionExtras)
        } else {
            controller.setMediaItem(VideoItems.create(video))
            controller.prepare()
            controller.play()
        }
        _player.value = controller
    }

    private suspend fun loadDescription() {
        _description.value = try {
            youTube.details(video.id).description
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No description: ${e.safeDescription}")
            null
        }
    }

    override fun onCleared() {
        val controller = runCatching { connection.takeIf { it.isDone }?.get() }.getOrNull()
        // Another screen may have opened another video by now.
        if (controller?.currentMediaItem?.mediaId == video.id) {
            controller.stop()
            controller.clearMediaItems()
        }
        MediaController.releaseFuture(connection)
    }

    private companion object {
        const val TAG = "Video"
    }
}
