package io.github.smarttubemobile.ui.playlists

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.Mark
import io.github.smarttubemobile.data.MarkProblem
import io.github.smarttubemobile.data.MarkRepository
import io.github.smarttubemobile.data.MarkService
import io.github.smarttubemobile.data.Playlist
import io.github.smarttubemobile.data.PlaylistMark
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.data.safeDescription
import io.github.smarttubemobile.data.toAppError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The account's playlists as seen from a video. */
sealed interface PlaylistsForVideo {
    data object Loading : PlaylistsForVideo
    data class Ready(val playlists: List<PlaylistMark>) : PlaylistsForVideo
    data class Failed(val error: AppError) : PlaylistsForVideo
}

/** What a video's menu can do. */
class VideoMenuViewModel(private val service: MarkService, private val marks: MarkRepository) : ViewModel() {
    enum class Change { Added, Removed, AlreadyThere }

    /** @property playlist its title, null for "Watch later" */
    class Message(val change: Change, val playlist: String?)

    private val _playlists = MutableStateFlow<PlaylistsForVideo>(PlaylistsForVideo.Loading)

    /** For the video last asked for, with the changes made since. */
    val playlists: StateFlow<PlaylistsForVideo> = _playlists.asStateFlow()

    private val _messages = MutableSharedFlow<Message>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<Message> = _messages.asSharedFlow()
    val problems: SharedFlow<MarkProblem> = marks.problems

    private var loading: Job? = null

    /** False without an account. */
    fun checkAccount(): Boolean = marks.checkAccount()

    fun load(video: Video) {
        loading?.cancel()
        _playlists.value = PlaylistsForVideo.Loading
        loading = viewModelScope.launch {
            val loaded = try {
                service.playlistsFor(video.id) ?: error("No playlists")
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
        _messages.tryEmit(Message(if (isIn) Change.Added else Change.Removed, title))
    }

    /** Puts it into "Watch later", or takes it out if that's what the menu has offered. */
    fun watchLater(video: Video) {
        if (!checkAccount()) return
        val known = _playlists.value
        if (known !is PlaylistsForVideo.Loading) return set(Playlist.WATCH_LATER, null, video, isIn = !known.hasIn(Playlist.WATCH_LATER))
        // The menu couldn't tell yet whether it's there, so it has only offered to put it in.
        viewModelScope.launch {
            val isThere = _playlists.first { it !is PlaylistsForVideo.Loading }.hasIn(Playlist.WATCH_LATER)
            if (isThere) _messages.tryEmit(Message(Change.AlreadyThere, null)) else set(Playlist.WATCH_LATER, null, video, isIn = true)
        }
    }

    fun create(title: String, video: Video) {
        if (!checkAccount()) return
        viewModelScope.launch {
            try {
                service.createPlaylist(title, video)
                _messages.tryEmit(Message(Change.Added, title))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't create a playlist: ${e.safeDescription}")
                marks.tellNotSaved()
            }
        }
    }

    private companion object {
        const val TAG = "Playlists"
    }
}

fun PlaylistsForVideo.hasIn(playlistId: String): Boolean =
    (this as? PlaylistsForVideo.Ready)?.playlists?.any { it.id == playlistId && it.hasVideo } == true
