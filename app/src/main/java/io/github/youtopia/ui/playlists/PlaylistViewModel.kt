package io.github.youtopia.ui.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.data.Mark
import io.github.youtopia.data.MarkRepository
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.feed.videos
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class PlaylistViewModel(private val playlist: Playlist, youTube: YouTubeRepository, marks: MarkRepository) : ViewModel() {
    // Shorts here are videos like any other.
    val pager = FeedPager(viewModelScope, continuesShorts = true)
    val feed: StateFlow<FeedState> = pager.state

    init {
        pager.load { youTube.playlist(playlist) }
        // What's taken out goes at once, also while YouTube still lists it.
        viewModelScope.launch {
            val removed = HashSet<String>()
            combine(marks.marks, pager.state) { changed, _ -> changed }.collect { changed ->
                fun isIn(id: String) = changed[Mark.InPlaylist(playlist.id, id)]
                feed.value.videos().filter { isIn(it.id) == false }.forEach { gone ->
                    removed += gone.id
                    pager.remove { it.id == gone.id }
                }
                // It turned out not to be saved, or the user has changed their mind.
                if (removed.removeAll { isIn(it) == true }) pager.refresh()
            }
        }
    }
}
