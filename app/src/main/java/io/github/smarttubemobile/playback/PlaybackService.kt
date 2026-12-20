package io.github.smarttubemobile.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import io.github.smarttubemobile.R
import io.github.smarttubemobile.appContainer
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Owns the player. The app's screens control it through a MediaController, as do the notification shade, the lock
 * screen and headphones, and it goes on playing while the app is out of sight.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = MainScope()
    private var session: MediaSession? = null
    private lateinit var playback: VideoPlayback

    override fun onCreate() {
        super.onCreate()
        val app = appContainer

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(DefaultHeaders.APP_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(YouTubeMediaSourceFactory(app.streams, scope, http) { item, video -> playback.onResolved(item, video) })
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Keeps loading with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SEEK_MS)
            .setSeekForwardIncrementMs(SEEK_MS)
            .build()

        val session = MediaSession.Builder(this, player)
            .setCallback(Callback())
            .setSessionActivity(openApp())
            .setMediaButtonPreferences(seekButtons())
            .build()
        this.session = session

        playback = VideoPlayback(player, app.streams, app.youTube, app.settings.player, scope) { segment ->
            session.broadcastCustomCommand(PlaybackCommands.SKIPPED, PlaybackCommands.skippedArgs(segment))
        }
        scope.launch { playback.status.collect { session.setSessionExtras(it.toBundle()) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // Others get what any media app offers.
            if (controller.packageName != packageName) return super.onConnect(session, controller)
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(PlaybackCommands.RETRY).build(),
                )
                .build()
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> =
            if (mediaItems.all { it.mediaId.isNotEmpty() }) Futures.immediateFuture(mediaItems.map(VideoItems::playable))
            else Futures.immediateFailedFuture(UnsupportedOperationException("Items without a video id"))

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != PlaybackCommands.RETRY.customAction) {
                return super.onCustomCommand(session, controller, customCommand, args)
            }
            playback.retry()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun seekButtons() = listOf(
        CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setDisplayName(getString(R.string.seek_back))
            .setSlots(CommandButton.SLOT_BACK)
            .build(),
        CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_10)
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setDisplayName(getString(R.string.seek_forward))
            .setSlots(CommandButton.SLOT_FORWARD)
            .build(),
    )

    /** Brings the app back as it was, on the video screen. */
    private fun openApp(): PendingIntent {
        val intent = checkNotNull(packageManager.getLaunchIntentForPackage(packageName))
            .setPackage(null)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private companion object {
        const val SEEK_MS = 10_000L
    }
}
