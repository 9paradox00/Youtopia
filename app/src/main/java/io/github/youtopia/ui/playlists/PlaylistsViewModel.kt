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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** @property error of the last loading: what had been there before it stays */
data class PlaylistsState(val playlists: List<Playlist>? = null, val isLoading: Boolean = true, val error: AppError? = null)

/** The account's playlists, loaded anew whenever another one is selected. */
class PlaylistsViewModel(private val accounts: AccountRepository, private val youTube: YouTubeRepository) : ViewModel() {
    private val _state = MutableStateFlow(PlaylistsState())
    val state: StateFlow<PlaylistsState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            accounts.state.filterNotNull().map { it.selected?.id }.distinctUntilChanged().collect {
                _state.value = PlaylistsState()
                refresh()
            }
        }
    }

    fun refresh() {
        job?.cancel()
        _state.update { it.copy(isLoading = true, error = null) }
        job = viewModelScope.launch {
            val error = try {
                youTube.playlists().collect { playlists -> _state.update { it.copy(playlists = playlists) } }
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
