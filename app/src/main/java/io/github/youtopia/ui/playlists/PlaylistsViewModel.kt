package io.github.youtopia.ui.playlists

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.data.AccountRepository
import io.github.youtopia.data.AppError
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.data.safeDescription
import io.github.youtopia.data.toAppError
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * @property error of the last loading: what had been there before it stays
 * @property moving the ids of those on their way from the phone to YouTube
 */
data class PlaylistsState(
    val playlists: List<Playlist>? = null,
    val isLoading: Boolean = true,
    val error: AppError? = null,
    val moving: Set<String> = emptySet(),
)

/** The account's playlists, loaded anew whenever another one is selected. */
class PlaylistsViewModel(private val accounts: AccountRepository, private val youTube: YouTubeRepository) : ViewModel() {
    private val _state = MutableStateFlow(PlaylistsState())
    val state: StateFlow<PlaylistsState> = _state.asStateFlow()
    private var job: Job? = null

    /** YouTube may list them only a while later. */
    private var fresh = emptyList<Playlist>()

    /** And it may go on listing these. */
    private var removed = emptySet<String>()

    private val _messages = MutableSharedFlow<Message>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val messages: SharedFlow<Message> = _messages.asSharedFlow()

    sealed interface Message {
        class Created(val title: String) : Message
        class NotCreated(val problem: Throwable) : Message
        class Removed(val title: String) : Message
        class NotRemoved(val problem: Throwable) : Message
    }

    init {
        viewModelScope.launch {
            accounts.state.filterNotNull().map { it.selected?.id }.distinctUntilChanged().collect {
                _state.value = PlaylistsState()
                fresh = emptyList()
                removed = emptySet()
                refresh()
            }
        }
    }

    fun create(title: String) = create(title) { youTube.createPlaylist(title, video = null) }

    /** Puts one that's only on the phone on YouTube. */
    fun move(playlist: Playlist) {
        if (playlist.id in _state.value.moving) return
        _state.update { it.copy(moving = it.moving + playlist.id) }
        create(playlist.title, playlist.thumbnailUrl) {
            try {
                youTube.moveToYouTube(playlist)
            } finally {
                _state.update { it.copy(moving = it.moving - playlist.id) }
            }
        }
    }

    private fun create(title: String, thumbnailUrl: String? = null, request: suspend () -> String) {
        viewModelScope.launch {
            val result = try {
                fresh = listOf(Playlist(request(), title, thumbnailUrl = thumbnailUrl)) + fresh
                Result.success(title)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Playlists", "Couldn't create a playlist: ${e.safeDescription}")
                Result.failure(e)
            }
            _messages.tryEmit(result.fold({ Message.Created(it) }, { Message.NotCreated(it) }))
            if (result.isSuccess) refresh()
        }
    }

    /** It's gone at once, and comes back if YouTube hasn't removed it. */
    fun remove(playlist: Playlist) {
        removed += playlist.id
        _state.update { state -> state.copy(playlists = state.playlists?.filter { it.id != playlist.id }) }
        viewModelScope.launch {
            try {
                youTube.removePlaylist(playlist)
                fresh = fresh.filter { it.id != playlist.id }
                _messages.tryEmit(Message.Removed(playlist.title))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Playlists", "Couldn't remove a playlist: ${e.safeDescription}")
                removed -= playlist.id
                _messages.tryEmit(Message.NotRemoved(e))
                refresh()
            }
        }
    }

    fun refresh() {
        job?.cancel()
        _state.update { it.copy(isLoading = true, error = null) }
        job = viewModelScope.launch {
            val error = try {
                youTube.playlists().collect { playlists ->
                    val listed = playlists.mapTo(mutableSetOf()) { it.id }
                    _state.update { it.copy(playlists = (fresh.filter { new -> new.id !in listed } + playlists).filter { one -> one.id !in removed }) }
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Playlists", "Couldn't load the playlists: ${e.safeDescription}")
                e.toAppError()
            }
            _state.update { it.copy(isLoading = false, error = error) }
        }
    }
}
