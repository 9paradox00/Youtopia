package io.github.youtopia.ui.playlists

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.data.AppError
import io.github.youtopia.data.Blacklist
import io.github.youtopia.data.Mark
import io.github.youtopia.data.MarkProblem
import io.github.youtopia.data.MarkRepository
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.PlaylistMark
import io.github.youtopia.data.Video
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.data.safeDescription
import io.github.youtopia.data.toAppError
import io.github.youtopia.downloads.DownloadOption
import io.github.youtopia.downloads.DownloadRepository
import io.github.youtopia.downloads.KeptCopies
import io.github.youtopia.downloads.VideoDownload
import io.github.youtopia.settings.SettingsRepository
import io.github.youtopia.ui.downloads.DownloadOptionsLoader
import io.github.youtopia.ui.downloads.OptionsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch


/** The account's playlists as seen from a video. */
sealed interface PlaylistsForVideo {
    data object Loading : PlaylistsForVideo
    data class Ready(val playlists: List<PlaylistMark>) : PlaylistsForVideo
    data class Failed(val error: AppError) : PlaylistsForVideo
}

/** What a video's menu can do. */
@OptIn(ExperimentalCoroutinesApi::class)
class VideoMenuViewModel(
    private val youTube: YouTubeRepository,
    private val marks: MarkRepository,
    private val downloads: DownloadRepository,
    private val blacklist: Blacklist,
    private val settings: SettingsRepository,
) : ViewModel() {
    enum class Change { Added, Removed, AlreadyThere }

    sealed interface Message {
        /** @property playlist its title, null for "Watch later" */
        class InPlaylist(val change: Change, val playlist: String?) : Message
        class NotCreated(val problem: Throwable) : Message
        data object DownloadStarted : Message
        class Queued(val isFirst: Boolean) : Message

        /** @property isChannel whether it's the whole channel of the [video] */
        class Dismissed(val video: Video, val isChannel: Boolean) : Message
    }

    private val _playlists = MutableStateFlow<PlaylistsForVideo>(PlaylistsForVideo.Loading)

    /** For the video last asked for, with the changes made since. */
    val playlists: StateFlow<PlaylistsForVideo> = _playlists.asStateFlow()

    private val _messages = MutableSharedFlow<Message>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<Message> = _messages.asSharedFlow()
    val problems: SharedFlow<MarkProblem> = marks.problems

    private var loading: Job? = null

    private val videoId = MutableStateFlow<String?>(null)

    /** Of the video last asked for. */
    val copies: StateFlow<KeptCopies> = videoId
        .flatMapLatest { id -> if (id == null) flowOf(KeptCopies()) else downloads.copies(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), KeptCopies())

    private val optionsLoader = DownloadOptionsLoader(viewModelScope, downloads) { settings.player.first().voice }

    /** What it can be downloaded in, once asked for. */
    val downloadOptions: StateFlow<OptionsState> = optionsLoader.state

    /** False without an account. */
    fun checkAccount(): Boolean = marks.checkAccount()

    fun load(video: Video) {
        videoId.value = video.id
        loading?.cancel()
        _playlists.value = PlaylistsForVideo.Loading
        loading = viewModelScope.launch {
            val loaded = try {
                youTube.playlistsFor(video.id) ?: error("No playlists")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No playlists: ${e.safeDescription}")
                _playlists.value = PlaylistsForVideo.Failed(e.toAppError())
                return@launch
            }
            marks.marks.collect { changed ->
                _playlists.value = PlaylistsForVideo.Ready(
                    loaded.map { it.copy(hasVideo = changed[Mark.InPlaylist(it.id, video.id)] ?: it.hasVideo) },
                )
            }
        }
    }

    /** @param title null for "Watch later" */
    fun set(playlistId: String, title: String?, video: Video, isIn: Boolean) {
        if (!checkAccount()) return
        marks.setInPlaylist(playlistId, video, isIn)
        _messages.tryEmit(Message.InPlaylist(if (isIn) Change.Added else Change.Removed, title))
    }

    /** Puts it into "Watch later", or takes it out if that's what the menu has offered. */
    fun watchLater(video: Video) {
        if (!checkAccount()) return
        val known = _playlists.value
        if (known !is PlaylistsForVideo.Loading) return set(Playlist.WATCH_LATER, null, video, isIn = !known.hasIn(Playlist.WATCH_LATER))
        // The menu couldn't tell yet whether it's there, so it has only offered to put it in.
        viewModelScope.launch {
            val isThere = _playlists.first { it !is PlaylistsForVideo.Loading }.hasIn(Playlist.WATCH_LATER)
            if (isThere) _messages.tryEmit(Message.InPlaylist(Change.AlreadyThere, null)) else set(Playlist.WATCH_LATER, null, video, isIn = true)
        }
    }

    fun create(title: String, video: Video) {
        if (!checkAccount()) return
        viewModelScope.launch {
            try {
                youTube.createPlaylist(title, video)
                _messages.tryEmit(Message.InPlaylist(Change.Added, title))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't create a playlist: ${e.safeDescription}")
                _messages.tryEmit(Message.NotCreated(e))
            }
        }
    }

    fun tellQueued(isFirst: Boolean) {
        _messages.tryEmit(Message.Queued(isFirst))
    }

    fun loadDownloadOptions(video: Video) = optionsLoader.load(video.id)

    fun startDownload(video: Video, option: DownloadOption) {
        viewModelScope.launch {
            val voice = settings.player.first().voice
            downloads.start(video, option.quality, voice) { youTube.details(video.id) }
            _messages.tryEmit(Message.DownloadStarted)
        }
    }

    fun retryDownload(download: VideoDownload) = downloads.retry(download)

    fun removeDownload(download: VideoDownload) = downloads.remove(download)

    fun dismiss(video: Video, isChannel: Boolean) {
        if (isChannel) blacklist.hideChannelOf(video) else blacklist.hide(video)
        _messages.tryEmit(Message.Dismissed(video, isChannel))
    }

    fun undo(dismissal: Message.Dismissed) = blacklist.undo(dismissal.video, dismissal.isChannel)

    private companion object {
        const val TAG = "Playlists"
    }
}

fun PlaylistsForVideo.hasIn(playlistId: String): Boolean =
    (this as? PlaylistsForVideo.Ready)?.playlists?.any { it.id == playlistId && it.hasVideo } == true
