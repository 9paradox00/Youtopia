package io.github.youtopia.playback

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.MediaSourceFactorySupplier
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelector
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.openAppIntent
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Owns the player. The app's screens control it through a MediaController, as do the notification shade, the lock
 * screen and headphones, and it goes on playing while the app is out of sight.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = MainScope()
    private var session: MediaSession? = null
    private lateinit var queue: QueuePlayer
    private lateinit var ahead: ShortsAhead
    private lateinit var playback: VideoPlayback
    private lateinit var tracker: WatchTracker
    private lateinit var sleepTimer: SleepTimer
    private lateinit var upNext: UpNext

    private val pauseUnseen = PauseUnseen(this, ProcessLifecycleOwner.get().lifecycle) { session?.player?.pause() }

    override fun onCreate() {
        super.onCreate()
        val app = appContainer
        useOwnNotificationChannel()

        val control = ShortsAheadControl()
        val loading = PortionLoadControl()
        // Asked for on the playback thread.
        val volumes = ConcurrentHashMap<String, Float>()
        val selectors = mutableListOf<TrackSelector>()
        val builder = DefaultPreloadManager.Builder(this, ShortsAheadOrder(), control)
            .setRenderersFactory(BoostingRenderers(this) { volumes[it] ?: 1f })
            .setLoadControl(loading)
            .setBandwidthMeter(SpeedMeter.create(this))
            .setTrackSelectorFactory { context -> DefaultTrackSelector(context, SpeedTrackSelection.Factory()).also(selectors::add) }
            .setMediaSourceFactorySupplier(
                OwnSources(
                    YouTubeMediaSourceFactory(app.streams, app.downloads, scope, app.http, app.shortsHttp) { item, video ->
                        volumes[item.mediaId] = video.volume
                        playback.onResolved(item, video)
                    },
                ),
            )
        val manager = builder.build()
        val aheadSelector = selectors.single()
        val player = builder.buildExoPlayer(ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Goes on with the screen off. Not WAKE_MODE_NETWORK: its lock wouldn't let the Wi-Fi sleep between portions
            // while the screen is on, and since Android 14 does nothing once it's off.
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(SEEK_MS)
            .setSeekForwardIncrementMs(SEEK_MS))
        ahead = ShortsAhead(player, manager, control, loading, scope)

        queue = QueuePlayer(player, app.history::resumeMs, open = { item, positionMs -> playback.open(item, positionMs) })
        ahead.follow(queue.around)
        tracker = WatchTracker(player, scope, app.history::keep, app.history::tellYouTube).also(player::addListener)
        val session = MediaSession.Builder(this, queue)
            .setCallback(Callback())
            .setSessionActivity(openAppIntent())
            .build()
        this.session = session

        val volume = Volume(player)
        playback = VideoPlayback(
            player, app.streams, app.youTube, app.downloads, app.settings.player, scope,
            onSkipped = { session.broadcastCustomCommand(PlaybackCommands.SKIPPED, PlaybackCommands.skippedArgs(it)) },
            onSubtitlesRefused = { session.broadcastCustomCommand(PlaybackCommands.SUBTITLES_REFUSED, Bundle.EMPTY) },
            ahead = ahead,
            aheadSelector = aheadSelector,
            onRelated = queue::suggest,
            volume = volume,
        )
        sleepTimer = SleepTimer(player, volume, scope, onStopped = { session.broadcastCustomCommand(PlaybackCommands.SLEPT, Bundle.EMPTY) })
            .also(player::addListener)
        upNext = UpNext(
            hasNext = queue.next.map { it != null && !it.isChosen },
            isEnabled = app.settings.player.map { it.autoplay },
            isSeen = ProcessLifecycleOwner.get().lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) },
            scope = scope,
            goOn = queue::goOn,
        ).also(player::addListener)
        scope.launch {
            app.settings.player.collect {
                pauseUnseen.onLeave = it.pauseOnLeave
                pauseUnseen.onScreenOff = it.pauseOnScreenOff
            }
        }
        pauseUnseen.start()
        scope.launch {
            combine(playback.status, sleepTimer.sleep, queue.next, upNext.startsAtMs, queue.queued) { status, sleep, next, nextAt, queued ->
                status.copy(sleep = sleep, next = next?.video, nextAtMs = nextAt, queued = queued)
            }
                .collect { session.setSessionExtras(it.toBundle()) }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * Media3's own channel is silent, and some phones, vivo's among them, hide silent notifications on the lock screen,
     * and the controls with them. A channel's importance can't be raised once it's made, so it's another one, with no
     * sound all the same.
     */
    private fun useOwnNotificationChannel() {
        NotificationManagerCompat.from(this).run {
            createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(getString(R.string.playback))
                    .setSound(null, null)
                    .setVibrationEnabled(false)
                    .setShowBadge(false)
                    .build(),
            )
            deleteNotificationChannel(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID)
        }
        setMediaNotificationProvider(PlayerNotificationProvider(this, CHANNEL, R.string.playback))
    }

    override fun onDestroy() {
        pauseUnseen.stop()
        tracker.stopped()
        scope.cancel()
        ahead.release()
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
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(PlaybackCommands.RETRY)
                        .add(PlaybackCommands.SLEEP)
                        .add(PlaybackCommands.STAY)
                        .add(PlaybackCommands.QUEUE)
                        .build(),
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
            when (customCommand.customAction) {
                PlaybackCommands.RETRY.customAction -> playback.retry()
                PlaybackCommands.SLEEP.customAction -> sleepTimer.set(PlaybackCommands.sleep(args))
                PlaybackCommands.STAY.customAction -> upNext.stay()
                PlaybackCommands.QUEUE.customAction -> PlaybackCommands.queueChange(args)?.let(queue::change) ?: queue.clearQueued()
                else -> return super.onCustomCommand(session, controller, customCommand, args)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    /** The usual ones, with [QuietBoost]. */
    private class BoostingRenderers(context: Context, private val boostOf: (String) -> Float) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                .setAudioProcessors(arrayOf(QuietBoost(boostOf)))
                .build()
    }

    /** They read from where they've been told already. */
    private class OwnSources(private val factory: MediaSource.Factory) : MediaSourceFactorySupplier {
        override fun get() = factory
        override fun setCache(cache: Cache?) = this
        override fun setDataSourceFactory(dataSourceFactory: DataSource.Factory?) = this
    }

    companion object {
        private const val SEEK_MS = 10_000L

        /** The notification channel of the player. */
        const val CHANNEL = "playback"
    }
}
