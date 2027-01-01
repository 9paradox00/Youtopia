package io.github.youtopia.playback

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.youtopia.data.Video
import io.github.youtopia.AppLanguage
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.openAppIntent
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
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
    private lateinit var volume: Volume

    /** See [PlaybackCommands.alongArgs]. */
    private val isAlong = MutableStateFlow(false)
    private lateinit var like: PlayingLike

    private val pauseUnseen = PauseUnseen(this, app()) { session?.player?.pause() }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.of(newBase))

    override fun onCreate() {
        super.onCreate()
        val app = appContainer
        useOwnNotificationChannel()

        val control = ShortsAheadControl()
        val loading = PortionLoadControl()
        // Asked for on the playback thread.
        val volumes = ConcurrentHashMap<String, Float>()
        val decoders = SpareDecoders()
        val selectors = mutableListOf<TrackSelector>()
        val builder = DefaultPreloadManager.Builder(this, ShortsAheadOrder(), control)
            .setRenderersFactory(BoostingRenderers(this) { volumes[it] ?: 1f }.setMediaCodecSelector(decoders))
            .setLoadControl(loading)
            .setBandwidthMeter(SpeedMeter.create(this))
            .setTrackSelectorFactory { context -> DefaultTrackSelector(context, SpeedTrackSelection.Factory()).also(selectors::add) }
            .setMediaSourceFactorySupplier(
                OwnSources(
                    YouTubeMediaSourceFactory(app.quickStreams, app.downloads, scope, app.http, app.keptHttp) { item, video ->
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
            .setSeekBackIncrementMs(BACK_MS)
            .setSeekForwardIncrementMs(FORWARD_MS))
        ahead = ShortsAhead(player, manager, control, loading, app.quickStreams, scope)

        queue = QueuePlayer(player, app.history::resumeMs, open = { item, positionMs -> playback.open(item, positionMs) })
        ahead.follow(queue.around)
        tracker = WatchTracker(
            player, scope,
            keep = { video, positionMs, durationMs ->
                app.history.keep(video.id, positionMs, durationMs)
                app.watched.onWatched(video, positionMs, durationMs)
                app.nextParts.onWatched(video, positionMs, durationMs)
            },
            tell = app.history::tellYouTube,
        ).also(player::addListener)
        val session = MediaSession.Builder(this, queue)
            .setCallback(Callback())
            .setSessionActivity(openAppIntent())
            .build()
        this.session = session

        val related = MutableStateFlow<Pair<String, List<Video>>?>(null)
        scope.launch {
            // What isn't wanted doesn't play by itself either, and the first one on the screen is the first here.
            combine(related.filterNotNull(), app.recommendations.unwanted, app.recommendations.channels, ::Triple).collect { (related, unwanted, channels) ->
                queue.suggest(related.first, app.recommendations.wanted(related.second, unwanted, channels))
            }
        }
        like = PlayingLike(
            videoId = queue.around.map { it.current?.id },
            marks = app.marks.marks,
            hasAccount = app.accounts.state.map { it?.selected != null },
            setLiked = app.marks::setLiked,
        )
        volume = Volume(player)
        playback = VideoPlayback(
            player, app.streams, app.quickStreams, app.youTube, app.downloads, app.settings.player, scope,
            onSkipped = { session.broadcastCustomCommand(PlaybackCommands.SKIPPED, PlaybackCommands.skippedArgs(it)) },
            onSubtitlesRefused = { session.broadcastCustomCommand(PlaybackCommands.SUBTITLES_REFUSED, Bundle.EMPTY) },
            ahead = ahead,
            aheadSelector = aheadSelector,
            onDetails = { id, details ->
                details.video?.let(queue::learn)
                related.value = id to details.related
                like.onLoaded(id, details.isLiked)
            },
            volume = volume,
            isOnline = app.isOnline,
            decoders = decoders,
            beforeGoingOn = ::untilMayGoOn,
        )
        sleepTimer = SleepTimer(player, volume, scope, onStopped = { session.broadcastCustomCommand(PlaybackCommands.SLEPT, Bundle.EMPTY) })
            .also(player::addListener)
        upNext = UpNext(
            hasNext = queue.next.map { it != null && !it.isChosen },
            isEnabled = combine(app.settings.player, isAlong) { settings, isAlong -> settings.autoplay && !isAlong },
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
        scope.launch {
            like.isLiked.collect { isLiked -> session.setMediaButtonPreferences(listOfNotNull(isLiked?.let { likeButton(this@PlaybackService, it) })) }
        }
        // Another account has its own likes.
        scope.launch {
            app.accounts.state.filterNotNull().map { it.selected?.id }.distinctUntilChanged().drop(1).collect { playback.loadDetails() }
        }
        pauseUnseen.start()
        // After it, for the player to be shown the way it's left: maybe paused.
        app().addObserver(sight)
        scope.launch {
            combine(playback.status, sleepTimer.sleep, queue.next, upNext.startsAtMs, queue.queued) { status, sleep, next, nextAt, queued ->
                status.copy(sleep = sleep, next = next?.video, nextAtMs = nextAt, queued = queued)
            }
                .collect { session.setSessionExtras(it.toBundle()) }
        }
    }

    /**
     * Out of the foreground, where Android leaves the service for ten minutes, there would be no sound until the app is
     * opened. And what the user has turned on instead isn't to be interrupted.
     */
    private suspend fun untilMayGoOn() {
        if (!isPlaybackOngoing) app().currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
        if (getSystemService(AudioManager::class.java).isMusicActive) session?.player?.pause()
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
        setMediaNotificationProvider(NotWhileSeen(PlayerNotificationProvider(this, CHANNEL, R.string.playback)))
    }

    /** Whatever is on the screen, in a small window too, has its controls there. */
    private val isSeen get() = app().currentState.isAtLeast(Lifecycle.State.STARTED)

    private val sight = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_STOP) triggerNotificationUpdate()
    }

    /**
     * The player is in the notification shade and on the lock screen only while the app isn't seen: that's when Android
     * needs it for the sound to go on.
     *
     * Since Android 17 the sound is also muted, with no error, unless the service has been started while the app was seen.
     * That's remembered until it leaves the foreground, but not if it hasn't been there within 10 seconds of its
     * beginning (setFgsRestrictionLocked in ActiveServices). So it goes there and back once, and is started after that.
     */
    override fun onUpdateNotificationAsync(session: MediaSession, startInForegroundRequired: Boolean): ListenableFuture<Void?> {
        if (!isSeen) return super.onUpdateNotificationAsync(session, startInForegroundRequired)
        // Told by whether it has ever been in the foreground.
        if (startInForegroundRequired && !isPlaybackOngoing) super.onUpdateNotificationAsync(session, true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        NotificationManagerCompat.from(this).cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
        if (startInForegroundRequired) startService(Intent(this, javaClass))
        return Futures.immediateVoidFuture()
    }

    /** The picture comes later than the rest, and might bring the player back once the app is seen again. */
    private inner class NotWhileSeen(private val provider: MediaNotification.Provider) : MediaNotification.Provider {
        override fun createNotification(
            mediaSession: MediaSession,
            mediaButtonPreferences: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            onNotificationChangedCallback: MediaNotification.Provider.Callback,
        ): MediaNotification = provider.createNotification(mediaSession, mediaButtonPreferences, actionFactory) {
            if (!isSeen) onNotificationChangedCallback.onNotificationChanged(it)
        }

        override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean =
            provider.handleCustomCommand(session, action, extras)

        override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo = provider.notificationChannelInfo
    }

    override fun onDestroy() {
        app().removeObserver(sight)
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
            // Others get what any media app offers. Those the user has trusted with it, the system among them, may like too.
            if (controller.packageName != packageName) {
                if (!controller.isTrusted) return super.onConnect(session, controller)
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(
                        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(PlaybackCommands.LIKE).build(),
                    )
                    .build()
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(PlaybackCommands.RETRY)
                        .add(PlaybackCommands.SLEEP)
                        .add(PlaybackCommands.STAY)
                        .add(PlaybackCommands.QUEUE)
                        .add(PlaybackCommands.PREPARE)
                        .add(PlaybackCommands.ALONG)
                        .add(PlaybackCommands.LIKE)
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
                PlaybackCommands.LIKE.customAction -> like.toggle()
                PlaybackCommands.PREPARE.customAction -> ahead.prepare(PlaybackCommands.toPrepare(args))
                PlaybackCommands.ALONG.customAction -> {
                    isAlong.value = PlaybackCommands.isAlong(args)
                    queue.isAlong = PlaybackCommands.isAlong(args)
                    playback.isAlong = PlaybackCommands.isAlong(args)
                    volume.isMuted = PlaybackCommands.isMuted(args)
                }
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

    private fun app() = ProcessLifecycleOwner.get().lifecycle

    companion object {
        // Back it is to see or hear something once more, forward to pass over it.
        private const val BACK_MS = 5_000L
        private const val FORWARD_MS = 10_000L

        /** The notification channel of the player. */
        const val CHANNEL = "playback"
    }
}
