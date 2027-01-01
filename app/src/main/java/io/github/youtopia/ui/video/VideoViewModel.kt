package io.github.youtopia.ui.video

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.size
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.youtopia.AppLanguage
import io.github.youtopia.R
import io.github.youtopia.data.AccountRepository
import io.github.youtopia.data.Beside
import io.github.youtopia.data.Blacklist
import io.github.youtopia.data.Recommendations
import io.github.youtopia.data.AppError
import io.github.youtopia.data.Comment
import io.github.youtopia.data.EndlessShorts
import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.Mark
import io.github.youtopia.data.MarkProblem
import io.github.youtopia.data.MarkRepository
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.QuickStreams
import io.github.youtopia.data.Refused
import io.github.youtopia.data.SkipCategory
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Storyboard
import io.github.youtopia.data.StreamRepository
import io.github.youtopia.data.Subtitles
import io.github.youtopia.data.UserAccount
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.data.retryingNetwork
import io.github.youtopia.data.safeDescription
import io.github.youtopia.downloads.DownloadOption
import io.github.youtopia.downloads.DownloadRepository
import io.github.youtopia.downloads.KeptCopies
import io.github.youtopia.downloads.VideoDownload
import io.github.youtopia.playback.PlaybackCommands
import io.github.youtopia.playback.PlaybackService
import io.github.youtopia.playback.PlaybackStatus
import io.github.youtopia.playback.QueueChange
import io.github.youtopia.playback.Sleep
import io.github.youtopia.playback.VideoItems
import io.github.youtopia.playback.Voice
import io.github.youtopia.settings.PlayerSettings
import io.github.youtopia.settings.SettingsRepository
import io.github.youtopia.tv.TvAlong
import io.github.youtopia.tv.TvControl
import io.github.youtopia.tv.TvRepository
import io.github.youtopia.ui.common.Notices
import io.github.youtopia.ui.downloads.DownloadOptionsLoader
import io.github.youtopia.ui.downloads.OptionsState
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.feed.videos
import io.github.youtopia.ui.shorts.ShortsMix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/**
 * The open video, on its own screen or minimized over the others. The playback service plays it until it's closed, along
 * with the app at the latest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VideoViewModel(
    private val context: Context,
    private val youTube: YouTubeRepository,
    private val settingsRepository: SettingsRepository,
    private val markRepository: MarkRepository,
    private val endlessShorts: EndlessShorts,
    private val quickStreams: QuickStreams,
    private val streams: StreamRepository,
    private val downloads: DownloadRepository,
    private val accounts: AccountRepository,
    private val blacklist: Blacklist,
    recommendations: Recommendations,
    private val isOnline: Flow<Boolean>,
    private val notices: Notices,
    private val tvs: TvRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _video = MutableStateFlow(saved.get<Bundle>(VIDEO)?.let { decodeFromSavedState<Video>(it) })

    /** Null if there's none. Changes by itself when the next one is asked for, also out of the app. */
    val video: StateFlow<Video?> = _video.asStateFlow()

    val isMinimized: StateFlow<Boolean> = saved.getStateFlow(MINIMIZED, false)

    private val _shorts = MutableStateFlow(_video.value?.let(::shortsOf))

    /** Those to go through with a swipe, the open one among them. Null if the open video is an ordinary one. */
    val shorts: StateFlow<List<Video>?> = _shorts.asStateFlow()
    private var shortsJob: Job? = null

    private val _playlist = MutableStateFlow<PlayingList?>(null)

    /** The one being played in a row, null if the open video isn't from any. */
    val playlist: StateFlow<PlayingList?> = _playlist.asStateFlow()
    private var playlistJob: Job? = null

    /** How many videos of the playlist the player knows of. */
    private var listed = 0

    private val _player = MutableStateFlow<Player?>(null)

    /** Null until connected to the service. */
    val player: StateFlow<Player?> = _player.asStateFlow()

    private val _status = MutableStateFlow(PlaybackStatus())
    val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    /** Offered to a guest where YouTube asks for it: whether there are accounts to choose from. Null if it isn't to be offered. */
    val signInOffer: StateFlow<Boolean?> = combine(_status, accounts.state) { status, state ->
        state?.accounts?.isNotEmpty()?.takeIf { state.selected == null && status.needsAccount }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _skipped = MutableSharedFlow<SkipSegment>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Segments as they're skipped. */
    val skipped: SharedFlow<SkipSegment> = _skipped.asSharedFlow()

    private val _subtitlesRefused = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Whenever YouTube doesn't give the subtitles. */
    val subtitlesRefused: SharedFlow<Unit> = _subtitlesRefused.asSharedFlow()

    private val _slept = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Whenever the sleep timer has stopped the video. */
    val slept: SharedFlow<Unit> = _slept.asSharedFlow()

    private val _shortDetails = MutableStateFlow(emptyMap<String, VideoDetails>())

    /** Those of the Shorts seen lately and of the next ones, which are loaded in advance. */
    val shortDetails: StateFlow<Map<String, VideoDetails>> = _shortDetails.asStateFlow()

    /** Goes up when the user asks for them again. */
    private val detailsTries = MutableStateFlow(0)

    /** Null until loaded. Another account has its own likes and subscriptions, so they're loaded anew for it. */
    val details: StateFlow<VideoDetails?> = combine(_video, accounts.state.filterNotNull(), detailsTries) { video, state, tries ->
        Triple(video?.id, state.selected?.id, tries)
    }
        .distinctUntilChanged()
        .transformLatest { (id, account) ->
            if (account != detailsAccount) _shortDetails.value = emptyMap()
            detailsAccount = account
            emit(_shortDetails.value[id])
            if (id != null) {
                if (id !in _shortDetails.value) {
                    // What a downloaded video has of them will do until the network is back.
                    val details = detailsOrNull { retryingNetwork(isOnline, onOffline = { emit(keptDetails(id)) }) { loadDetails(id) } }
                    emit(details ?: keptDetails(id))
                }
                for (next in shortsAfter(id)) detailsOrNull { loadDetails(next) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private var detailsAccount: Int? = null

    /** Those of the [details] that may be recommended. The first one is what the player goes on with. */
    val related: StateFlow<List<Video>> = recommendations.wanted(
        details.map { details -> _video.value?.let { video -> details?.let { Beside(video.id, it.related, isByCategory = !video.isShorts) } } },
    ).map { it?.videos.orEmpty() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Null if there are none, or until it's known. Nothing is loaded before it's asked for. */
    val comments: StateFlow<CommentsPager?> = details
        .map { it?.commentsKey }
        .distinctUntilChanged()
        .map { key -> key?.let(::commentsPager) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The one that comments are written from, null without one. */
    val account: StateFlow<UserAccount?> = accounts.state.map { it?.selected }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val commentSender = CommentSender(viewModelScope) { videoId, writing, text ->
        when (writing) {
            Writing.New -> youTube.sendComment(videoId, text)
            is Writing.Change -> youTube.changeComment(videoId, writing.comment, text)
            is Writing.Reply -> youTube.sendReply(videoId, writing.parent, text)
        }
    }
    val sending: StateFlow<Sending?> = commentSender.state

    /** The ids of the comments YouTube is being asked to delete. */
    private val deleting = HashSet<String>()

    /** Null if there's none, or until it's known. */
    val chat: StateFlow<LiveChat?> = details
        .map { it?.chatKey }
        .distinctUntilChanged()
        .map { key -> key?.let { LiveChat(viewModelScope, isOnline) { youTube.chat(it) } } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Those left since the details were loaded. */
    val marks: StateFlow<Map<Mark, Boolean>> = markRepository.marks
    val markProblems: SharedFlow<MarkProblem> = markRepository.problems

    private val _thread = MutableStateFlow<CommentThread?>(null)

    /** The comment whose replies are being read. */
    val thread: StateFlow<CommentThread?> = _thread.asStateFlow()

    /** Of the open video. */
    val copies: StateFlow<KeptCopies> = _video.map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(KeptCopies()) else downloads.copies(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), KeptCopies())

    private val optionsLoader = DownloadOptionsLoader(viewModelScope, downloads) { settings.value.voice }

    /** What the open video can be downloaded in, once asked for. */
    val downloadOptions: StateFlow<OptionsState> = optionsLoader.state

    /** The one that has begun to play. */
    private val loadedId = MutableStateFlow<String?>(null)
    val loaded: StateFlow<String?> = loadedId.asStateFlow()

    /** Small frames to seek by, null if there are none or not yet. */
    val storyboard: StateFlow<Storyboard?> = loadedId
        .transformLatest { id ->
            emit(null)
            // For Shorts nothing shows them, and it may take another lookup.
            if (id != null && _shorts.value == null) emit(loadStoryboard(id))
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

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
            when (command.customAction) {
                PlaybackCommands.SKIPPED.customAction -> PlaybackCommands.skippedSegment(args)?.let(_skipped::tryEmit)
                PlaybackCommands.SUBTITLES_REFUSED.customAction -> _subtitlesRefused.tryEmit(Unit)
                PlaybackCommands.SLEPT.customAction -> _slept.tryEmit(Unit)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private val itemListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // The one from the feed has more told about it than the player has.
            if (mediaItem != null && _video.value != null && mediaItem.mediaId != _video.value?.id) {
                val listed = (_shorts.value ?: _playlist.value?.videos)?.find { it.id == mediaItem.mediaId }
                val queued = _status.value.queued.find { it.id == mediaItem.mediaId }
                val video = listed ?: queued ?: VideoItems.video(mediaItem)
                // A playlist isn't over with a queued video: it goes on after it.
                if (listed == null && _playlist.value == null) {
                    setShorts(shortsOf(video))
                    _player.value?.repeatMode = repeatMode
                }
                setVideo(video)
            }
        }

        override fun onEvents(player: Player, events: Player.Events) = updateLoaded(player)
    }

    /** What the tab with Shorts opens at once. */
    private val shortsMix = ShortsMix(viewModelScope, SystemClock::elapsedRealtime, endlessShorts::shorts)
    val shortsMixState: StateFlow<FeedState> = shortsMix.pager.state

    private val isAnyShortWanted = MutableStateFlow(false)

    private var connection: ListenableFuture<MediaController>? = null

    /** Where to begin the open video, instead of where it was left. */
    private var startMs: Long? = null

    init {
        // Of one opened by its address nothing else may be known at first.
        viewModelScope.launch {
            details.collect { details ->
                val video = _video.value
                if (video != null && video.title.isBlank() && details?.video?.id == video.id) setVideo(details.video.copy(isShorts = video.isShorts))
            }
        }
        viewModelScope.launch { settings.map { it.shortsGoOn }.distinctUntilChanged().collect { _player.value?.repeatMode = repeatMode } }
        // Another account has others.
        viewModelScope.launch { accounts.state.filterNotNull().map { it.selected?.id }.distinctUntilChanged().drop(1).collect { shortsMix.forget() } }
        // What has been asked for is done.
        viewModelScope.launch {
            accounts.state.filterNotNull().map { it.selected?.id }.distinctUntilChanged().drop(1).collect { id ->
                if (id != null && _status.value.needsAccount) retry()
            }
        }
        viewModelScope.launch { keepAnyShortReady() }
        val restored = _video.value
        if (restored != null) {
            connect()
            if (restored.isShorts) shortsJob = viewModelScope.launch { follow(goingOnFrom(listOf(restored))) }
        }
    }

    fun open(video: Video) = if (video.isShorts) openShorts(video, listOf(video)) else open(video, shorts = null)

    /**
     * Plays the video an address leads to.
     *
     * @param startMs where to begin, null to go on where it was left
     * @param playlist what to go on with, once it's found there
     */
    fun open(video: Video, startMs: Long?, playlist: Playlist?) {
        if (video.isShorts) return openShorts(video, listOf(video), startMs)
        open(video, shorts = null, startMs = startMs)
        if (playlist != null) playlistJob = viewModelScope.launch { goOnWith(playlist, video.id) }
    }

    /** Shows the open video large again. @param startMs where to go on, null to leave it where it is */
    fun reopen(startMs: Long?) {
        val wasLeft = isLeftForTv.value
        setMinimized(false)
        if (startMs == null && !wasLeft) return
        viewModelScope.launch {
            // The app may just be starting again.
            _player.filterNotNull().first().run {
                if (startMs != null) seekTo(startMs)
                play()
            }
        }
    }

    private var along: Job? = null
    private val _isHeardAlong = MutableStateFlow<Boolean?>(null)

    /** While the same plays on a TV, see [openAlong]: whether the sound is heard here as well. Null if it doesn't. */
    val isHeardAlong: StateFlow<Boolean?> = _isHeardAlong.asStateFlow()

    /**
     * Shows here what the TV plays, which goes on there, until another video is opened. If the app there isn't on the screen
     * any more, its last video is opened like any other.
     */
    fun openAlong(control: TvControl) {
        val state = control.state.value
        val playing = state.playing ?: return
        if (!state.isAppSeen) return open(playing.video, playing.positionMs(SystemClock.elapsedRealtime()), playlist = null)
        endAlong()
        tvs.keepAlong(control)
        hearAlong(false)
        along = viewModelScope.launch {
            TvAlong(control, phone, SystemClock::elapsedRealtime).follow()
            endAlong()
        }
    }

    /** With the sound of both there's an echo, so it's off at first. */
    fun hearAlong(isHeard: Boolean) {
        _isHeardAlong.value = isHeard
        tvs.isHeardHere = isHeard
        tellAlong()
    }

    private fun endAlong() {
        if (_isHeardAlong.value == null) return
        _isHeardAlong.value = null
        tvs.keepAlong(null)
        tellAlong()
        along?.cancel()
        along = null
    }

    private fun tellAlong(controller: Player? = _player.value) {
        val isHeard = _isHeardAlong.value
        (controller as? MediaController)?.sendCustomCommand(PlaybackCommands.ALONG, PlaybackCommands.alongArgs(isAlong = isHeard != null, isMuted = isHeard == false))
    }

    private val phone = object : TvAlong.Phone {
        override val videoId get() = _video.value?.id
        override val isPlaying get() = _player.value?.playWhenReady ?: true
        override val isReady get() = _player.value?.playbackState.let { it == Player.STATE_READY || it == Player.STATE_ENDED }
        override val positionMs get() = _player.value?.currentPosition ?: 0

        override fun open(video: Video, positionMs: Long) {
            // The next one there doesn't make the small window large.
            val wasMinimized = isMinimized.value && along != null
            this@VideoViewModel.open(video, shorts = null, startMs = positionMs, isAlong = true)
            if (wasMinimized) setMinimized(true)
            // It may be the one that was paused here.
            _player.value?.play()
        }

        override fun play() {
            _player.value?.play()
        }

        override fun pause() {
            _player.value?.pause()
        }

        override fun seekTo(positionMs: Long) {
            _player.value?.seekTo(positionMs)
        }
    }

    private suspend fun goOnWith(playlist: Playlist, videoId: String) {
        val controller = _player.filterNotNull().first()
        val pager = FeedPager(viewModelScope, continuesShorts = true)
        pager.load { youTube.playlist(playlist) }
        repeat(PLAYLIST_PAGES_TO_SEARCH) {
            val state = pager.state.first { it.status != FeedStatus.Loading && it.status != FeedStatus.LoadingMore }
            if (state.videos().any { it.id == videoId }) {
                val title = playlist.title.ifEmpty { playlistTitle(playlist.id) }
                // Another one may have been opened from the notification.
                if (_video.value?.id != videoId) return
                val list = PlayingList(playlist.copy(title = title), pager)
                _playlist.value = list
                play(controller)
                follow(list)
            }
            if (state.status != FeedStatus.HasMore) return
            pager.loadMore()
        }
    }

    private suspend fun playlistTitle(id: String): String = try {
        youTube.playlistTitle(id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No title of a playlist: ${e.safeDescription}")
        null
    } ?: AppLanguage.of(context).getString(R.string.playlist)

    /** @param feed what to go through from this one on, which goes on as its end comes near */
    fun openShorts(video: Video, feed: FeedPager, startMs: Long? = null) {
        open(video, feed.state.value.shorts().takeIf { shorts -> shorts.any { it.id == video.id } } ?: listOf(video), startMs = startMs)
        shortsJob = viewModelScope.launch { follow(feed) }
    }

    /** @param shelf the ones shown beside it, itself included. Any others come after them. */
    fun openShorts(video: Video, shelf: List<Video>, startMs: Long? = null) = openShorts(video, goingOnFrom(shelf), startMs)

    private fun goingOnFrom(shelf: List<Video>) = FeedPager(viewModelScope, continuesShorts = true).also { feed ->
        feed.load {
            flow {
                emit(listOf(FeedGroup(title = null, shelf, next = null)))
                emitAll(endlessShorts.shorts())
            }
        }
    }

    fun lookUpAnyShort() {
        viewModelScope.launch { quickStreams.lookUpAhead(endlessShorts.first().take(SHORTS_READY)) }
    }

    fun prepareAnyShort() {
        shortsMix.prepare()
        isAnyShortWanted.value = true
        // What plays it takes a while to begin as well.
        connect()
    }

    /** Has the player load the beginning of the next one while nothing is open. */
    private suspend fun keepAnyShortReady() {
        combine(shortsMix.upcoming, _video, _player, isAnyShortWanted) { upcoming, video, player, isWanted ->
            if (isWanted && video == null && player is MediaController) player to upcoming.take(SHORTS_READY) else null
        }.distinctUntilChanged().filterNotNull().collect { (player, shorts) ->
            if (shorts.isNotEmpty()) player.sendCustomCommand(PlaybackCommands.PREPARE, PlaybackCommands.prepareArgs(shorts))
        }
    }

    /** False if there's none yet: [shortsMixState] tells of it. */
    fun openAnyShort(): Boolean {
        openShorts(shortsMix.next() ?: return false, shortsMix.pager)
        return true
    }

    fun retryShortsMix() = shortsMix.pager.retry()

    /**
     * Plays the playlist from this video on.
     *
     * @param feed the playlist as far as it's loaded, and what the rest comes from
     */
    fun openPlaylist(playlist: Playlist, video: Video, feed: FeedPager) {
        // The screen it comes from may be closed long before the end.
        val list = PlayingList(playlist, feed.copy(viewModelScope))
        if (list.videos.none { it.id == video.id }) return open(video)
        open(video, shorts = null, list)
        playlistJob = viewModelScope.launch { follow(list) }
    }

    /** Another one of the [playlist]. */
    fun showInPlaylist(video: Video) {
        if (video.id == _video.value?.id) return
        setVideo(video)
        _player.value?.let(::play)
    }

    private fun open(video: Video, shorts: List<Video>?, playlist: PlayingList? = null, startMs: Long? = null, isAlong: Boolean = false) {
        if (!isAlong) endAlong()
        this.startMs = startMs
        setShorts(shorts)
        setPlaylist(playlist)
        setVideo(video)
        val wasLeft = isLeftForTv.value
        setMinimized(false)
        val controller = _player.value
        if (controller != null) {
            play(controller)
            // The same one again: it's to be watched here now.
            if (wasLeft) controller.play()
            return
        }
        // It may as well be on its way while the player is being made.
        quickStreams.getReadyToOpen(video)
        connect()
    }

    /** Loads the rest as it comes near, and tells the player of it. */
    private suspend fun follow(list: PlayingList) {
        val controller = _player.filterNotNull().first()
        var lastId: String? = null
        combine(list.pager.state, _video, ::Pair).collect { (state, video) ->
            val videos = state.videos()
            if (videos.size > listed) {
                controller.addMediaItems(videos.drop(listed).map(VideoItems::create))
                listed = videos.size
            }
            // After a failure not again and again, but with the next one.
            val canLoad = state.status == FeedStatus.HasMore || state.status is FeedStatus.Failed && lastId != video?.id
            lastId = video?.id
            if (canLoad && videos.size - videos.indexOfFirst { it.id == video?.id } <= PLAYLIST_AHEAD) list.pager.loadMore()
        }
    }

    private fun setPlaylist(playlist: PlayingList?) {
        playlistJob?.cancel()
        listed = 0
        _playlist.value = playlist
    }

    /** Another one of the [shorts]. */
    fun showShort(video: Video) {
        if (video.id == _video.value?.id) return
        setVideo(video)
        _player.value?.let(::play)
    }

    /** The user isn't interested in this one. */
    fun showNextAfter(video: Video) {
        val shorts = _shorts.value ?: return
        if (video.id == _video.value?.id) shorts.getOrNull(shorts.indexOfFirst { it.id == video.id } + 1)?.let(::showShort)
    }

    /** Then it doesn't give way to the next one, whatever the settings are. */
    fun setShortHeld(isHeld: Boolean) {
        isShortHeld = isHeld
        if (_shorts.value != null) _player.value?.repeatMode = repeatMode
    }

    private var isShortHeld = false

    private suspend fun follow(feed: FeedPager) {
        var lastId: String? = null
        combine(feed.state, _video, blacklist.settled, ::Triple).collect { (state, video, hidden) ->
            val all = state.shorts()
            val index = all.indexOfFirst { it.id == video?.id }
            if (index < 0) return@collect
            val shorts = all.filterIndexed { i, short -> i <= index || short !in hidden }
            shorts[index].id.let {
                endlessShorts.onSeen(it)
                if (feed === shortsMix.pager) shortsMix.onSeen(it)
            }
            _shorts.value = shorts
            tellPlayerOf(shorts, index)
            // After a failure not again and again, but with the next one.
            val canLoad = state.status == FeedStatus.HasMore || state.status is FeedStatus.Failed && lastId != video?.id
            lastId = video?.id
            if (canLoad && shorts.size - index <= SHORTS_AHEAD) if (state.status is FeedStatus.Failed) feed.retry() else feed.loadMore()
        }
    }

    /** Of those that have come since it was given the ones around the open one: it gets the next ones ready. */
    private fun tellPlayerOf(shorts: List<Video>, index: Int) {
        val controller = _player.value ?: return
        controller.repeatMode = repeatMode
        // Otherwise it's about to be given them all.
        if (controller.mediaItemCount == 0 || controller.currentMediaItem?.mediaId != shorts[index].id) return
        val lastId = controller.getMediaItemAt(controller.mediaItemCount - 1).mediaId
        val last = shorts.indexOfFirst { it.id == lastId }
        val end = minOf(shorts.size, index + SHORTS_AROUND + 1)
        if (last in index..<end) controller.addMediaItems(shorts.subList(last + 1, end).map(VideoItems::create))
    }

    private fun setShorts(shorts: List<Video>?) {
        shortsJob?.cancel()
        if (shorts == null) _shortDetails.value = emptyMap()
        _shorts.value = shorts
    }

    private fun shortsOf(video: Video): List<Video>? = if (video.isShorts) listOf(video) else null

    private fun FeedState.shorts() = videos().filter { it.isShorts }

    /** Leaves the Shorts for another screen, to come back to later. They have no small window, so they wait. */
    fun putShortsAside() {
        setMinimized(true)
        _player.value?.pause()
    }

    fun resumeShorts() {
        setMinimized(false)
        _player.value?.play()
    }

    private val areShortsAside: Boolean get() = _shorts.value != null && isMinimized.value

    private val _isLeftForTv = MutableStateFlow(false)

    /** Whether it waits in its small window, paused, since it's been sent to a TV. */
    val isLeftForTv: StateFlow<Boolean> = _isLeftForTv.asStateFlow()

    fun leaveForTv() {
        endAlong()
        _player.value?.pause()
        setMinimized(true)
        _isLeftForTv.value = true
    }

    fun setMinimized(minimized: Boolean) {
        _isLeftForTv.value = false
        saved[MINIMIZED] = minimized
    }

    /** Stops the video. */
    fun close() {
        endAlong()
        setShorts(null)
        setPlaylist(null)
        setVideo(null)
        _player.value?.run {
            stop()
            clearMediaItems()
        }
    }

    /** False without an account, and then the user is told of it. */
    fun checkAccount(): Boolean = markRepository.checkAccount()

    fun setLiked(isLiked: Boolean) {
        markRepository.setLiked(_video.value?.id ?: return, isLiked)
    }

    fun setLiked(comment: Comment, isLiked: Boolean) = markRepository.setLiked(comment, isLiked)

    /** To the open video. */
    fun sendComment(writing: Writing, text: String) {
        // Another video may be open by the time it's sent.
        val pager = comments.value
        commentSender.send(_video.value?.id ?: return, text, writing) { comment ->
            when (writing) {
                Writing.New -> pager?.add(comment)
                is Writing.Change -> pager.replaceEverywhere(comment)
                is Writing.Reply -> {
                    val parent = writing.parent
                    // From now on there's something to open.
                    if (parent.repliesKey == null) pager.replaceEverywhere(parent.copy(repliesKey = parent.threadKey))
                    _thread.value?.takeIf { it.comment.id == parent.id }?.replies?.add(comment)
                }
            }
        }
    }

    private fun CommentsPager?.replaceEverywhere(comment: Comment) {
        this?.replace(comment)
        _thread.value?.let {
            it.replies.replace(comment)
            if (it.comment.id == comment.id) _thread.value = CommentThread(comment, it.replies)
        }
    }

    /** One of the user's own, for good. */
    fun deleteComment(comment: Comment) {
        val videoId = _video.value?.id ?: return
        val pager = comments.value
        val replies = _thread.value?.replies
        if (!deleting.add(comment.id)) return
        viewModelScope.launch {
            try {
                youTube.deleteComment(videoId, comment)
                pager?.remove(comment)
                replies?.remove(comment)
                if (_thread.value?.comment?.id == comment.id) _thread.value = null
                notices.tell(R.string.comment_deleted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No comment deleted: ${e.safeDescription}")
                val reason = (e as? Refused)?.reason
                val problem = AppLanguage.of(context).getString(if (e is Refused) R.string.comment_deletion_refused else R.string.comment_not_deleted)
                notices.tell(listOfNotNull(problem, reason).joinToString("\n"))
            } finally {
                deleting -= comment.id
            }
        }
    }

    fun forgetSending() = commentSender.forget()

    fun setSubscribed(isSubscribed: Boolean) {
        markRepository.setSubscribed(details.value?.channel?.id ?: return, _video.value?.id ?: return, isSubscribed)
    }

    fun loadDownloadOptions() {
        optionsLoader.load(_video.value?.id ?: return)
    }

    fun startDownload(option: DownloadOption) {
        downloads.start(_video.value ?: return, option.quality, details.value, settings.value.voice)
    }

    fun retryDownload(download: VideoDownload) = downloads.retry(download)

    fun removeDownload(download: VideoDownload) = downloads.remove(download)

    /** @param comment null to go back to the comments */
    fun openReplies(comment: Comment?) {
        _thread.value = comment?.let { CommentThread(it, commentsPager(it.threadKey)) }
    }

    /** Among the others, unless they're being read already. */
    fun showReply(parent: Comment, reply: Comment) {
        if (_thread.value?.comment?.id == parent.id) return
        openReplies(parent)
        _thread.value?.replies?.add(reply)
    }

    private fun commentsPager(key: String?) = CommentsPager(viewModelScope, key, youTube::comments)

    fun retry() {
        // There's no video among them if they haven't been loaded.
        if (details.value.let { it != null && it.video == null }) detailsTries.value++
        val controller = _player.value as? MediaController ?: return connect()
        controller.sendCustomCommand(PlaybackCommands.RETRY, Bundle.EMPTY)
    }

    /** @param sleep null not to stop by itself */
    fun setSleep(sleep: Sleep?) {
        (_player.value as? MediaController)?.sendCustomCommand(PlaybackCommands.SLEEP, PlaybackCommands.sleepArgs(sleep))
    }

    /** Not to go on with the next video by itself this time. */
    fun stay() {
        (_player.value as? MediaController)?.sendCustomCommand(PlaybackCommands.STAY, Bundle.EMPTY)
    }

    /**
     * Puts a video after the open one, or opens it in the small window if there's none.
     *
     * @param isFirst whether it goes before the others in the queue
     * @return whether it's in the queue now
     */
    fun enqueue(video: Video, isFirst: Boolean): Boolean {
        if (_video.value == null || areShortsAside) {
            open(video)
            setMinimized(true)
            return false
        }
        change(QueueChange(if (isFirst) QueueChange.Action.PlayNext else QueueChange.Action.Add, video))
        return true
    }

    fun playQueued(video: Video) = change(QueueChange(QueueChange.Action.Play, video))

    fun removeQueued(video: Video) = change(QueueChange(QueueChange.Action.Remove, video))

    fun clearQueued() = change(null)

    private fun change(change: QueueChange?) {
        // Right after the first video is opened the service may still be starting.
        viewModelScope.launch {
            val controller = _player.filterNotNull().first() as? MediaController
            controller?.sendCustomCommand(PlaybackCommands.QUEUE, PlaybackCommands.queueArgs(change))
        }
    }

    /** The sleep timer has stopped the video too early. */
    fun sleepLater(minutes: Int) {
        setSleep(Sleep.After(minutes))
        _player.value?.play()
    }

    /** @param lines null to let the player decide */
    fun setSoundOnly(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSoundOnly(enabled) }
    }

    fun setQuality(lines: Int?) {
        viewModelScope.launch { settingsRepository.setQuality(lines) }
    }

    /** For other videos as well, as far as they have such a one. */
    fun setVoice(voice: Voice) {
        viewModelScope.launch { settingsRepository.setVoice(voice.tag.takeIf { voice.kind != Voice.Kind.Original }) }
    }

    fun setShowSubtitles(show: Boolean) {
        viewModelScope.launch { settingsRepository.setShowSubtitles(show) }
    }

    /** For other videos as well, as far as they have such ones. */
    fun setSubtitles(subtitles: Subtitles) {
        viewModelScope.launch { settingsRepository.setSubtitles(subtitles.language, isAutomatic = subtitles.kind == Subtitles.Kind.Automatic) }
    }

    fun setSkip(categories: Set<SkipCategory>) {
        viewModelScope.launch { settingsRepository.setSkip(categories) }
    }

    fun setPauseOnLeave(pause: Boolean) {
        viewModelScope.launch { settingsRepository.setPauseOnLeave(pause) }
    }

    fun setPauseOnScreenOff(pause: Boolean) {
        viewModelScope.launch { settingsRepository.setPauseOnScreenOff(pause) }
    }

    fun setAutoplay(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoplay(enabled) }
    }

    fun setShortsGoOn(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShortsGoOn(enabled) }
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

    private fun setVideo(video: Video?) {
        if (video?.id != _video.value?.id) _thread.value = null
        _video.value = video
        saved[VIDEO] = video?.let { encodeToSavedState(it) }
    }

    private fun connect() {
        if (connection != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connection = MediaController.Builder(context, token).setListener(listener).buildAsync()
        this.connection = connection
        viewModelScope.launch {
            val controller = try {
                connection.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No playback service: ${e.safeDescription}")
                this@VideoViewModel.connection = null
                _status.value = PlaybackStatus(AppError.Unknown, "NO_SERVICE · ${e.safeDescription}")
                return@launch
            }
            _status.value = PlaybackStatus.from(controller.sessionExtras)
            controller.addListener(itemListener)
            updateLoaded(controller)
            tellAlong(controller)
            play(controller)
            _player.value = controller
        }
    }

    /** Shorts are so short that one often wants to see them again. */
    private val repeatMode: Int get() {
        val shorts = _shorts.value ?: return Player.REPEAT_MODE_OFF
        return if (settings.value.shortsGoOn && !isShortHeld && shorts.size > 1) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
    }

    /** Plays the open video, unless it's playing already. */
    private fun play(controller: Player) {
        val video = _video.value ?: return
        val shorts = _shorts.value
        controller.repeatMode = repeatMode
        val current = controller.currentMediaItem
        val isPlaying = current != null && VideoItems.areSame(current, VideoItems.create(video))
        // The same one with the picture or without goes on from there.
        val start = startMs ?: controller.currentPosition.takeIf { !isPlaying && current?.mediaId == video.id }
        startMs = null
        if (isPlaying && start != null) controller.seekTo(start)
        val list = _playlist.value?.videos
        if (list != null) {
            // The one that's playing already goes on from where it is, now as a part of the list.
            val position = if (isPlaying) controller.currentPosition else C.TIME_UNSET
            controller.setMediaItems(list.map(VideoItems::create), list.indexOfFirst { it.id == video.id }.coerceAtLeast(0), position)
            listed = list.size
            controller.prepare()
            controller.play()
            return
        }
        if (isPlaying) return
        val index = shorts?.indexOfFirst { it.id == video.id } ?: -1
        if (shorts != null && index >= 0) {
            // The ones around it are for the buttons out of the app.
            val from = maxOf(0, index - SHORTS_AROUND)
            val around = shorts.subList(from, minOf(shorts.size, index + SHORTS_AROUND + 1))
            controller.setMediaItems(around.map(VideoItems::create), index - from, start ?: C.TIME_UNSET)
        } else {
            controller.setMediaItem(VideoItems.create(video), start ?: C.TIME_UNSET)
        }
        controller.prepare()
        controller.play()
    }

    private fun updateLoaded(player: Player) {
        val id = player.currentMediaItem?.mediaId
        // Not before it can play: until then the core is still looking for its streams.
        if (id != loadedId.value) loadedId.value = id.takeIf { player.playbackState == Player.STATE_READY }
    }

    private suspend fun loadStoryboard(videoId: String): Storyboard? = try {
        quickStreams.storyboard(videoId) ?: streams.storyboard(videoId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No storyboard: ${e.safeDescription}")
        null
    }

    private fun shortsAfter(videoId: String): List<String> {
        val shorts = _shorts.value ?: return emptyList()
        return shorts.drop(shorts.indexOfFirst { it.id == videoId } + 1).take(DETAILS_AHEAD).map { it.id }
    }

    private suspend fun loadDetails(videoId: String): VideoDetails = _shortDetails.value[videoId] ?: youTube.details(videoId).also { details ->
        if (_shorts.value != null) _shortDetails.update { (it + (videoId to details)).entries.toList().takeLast(MAX_DETAILS).associate { (id, known) -> id to known } }
    }

    private suspend fun keptDetails(videoId: String) = downloads.details(videoId) ?: VideoDetails()

    private suspend fun detailsOrNull(load: suspend () -> VideoDetails): VideoDetails? = try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No details: ${e.safeDescription}")
        null
    }

    override fun onCleared() {
        close()
        connection?.let(MediaController::releaseFuture)
    }

    private companion object {
        const val TAG = "Video"
        const val VIDEO = "video"
        const val MINIMIZED = "minimized"

        /** How many are left when more are asked for. */
        const val SHORTS_AHEAD = 6

        /** How many are got ready before any is open. */
        const val SHORTS_READY = 3
        const val DETAILS_AHEAD = 2
        const val MAX_DETAILS = 12
        const val SHORTS_AROUND = 10
        const val PLAYLIST_AHEAD = 5

        /** How far to look in a playlist for the video its address begins with. */
        const val PLAYLIST_PAGES_TO_SEARCH = 20
    }
}
