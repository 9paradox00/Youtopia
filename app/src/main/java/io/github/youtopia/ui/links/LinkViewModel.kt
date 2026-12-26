package io.github.youtopia.ui.links
import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.AppLanguage
import io.github.youtopia.R
import io.github.youtopia.data.AppError
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.Video
import io.github.youtopia.data.YouTubeLink
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.data.pictureOf
import io.github.youtopia.data.safeDescription
import io.github.youtopia.data.toAppError
import io.github.youtopia.downloads.DownloadRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch


/** What a link has turned out to lead to, with all that its screen needs. */
sealed interface LinkTarget {
    /** @property playlist what to go on with, untitled */
    class ToVideo(val video: Video, val startMs: Long?, val playlist: Playlist?) : LinkTarget
    class ToPlaylist(val playlist: Playlist) : LinkTarget

    /** @property videoId a video of the channel */
    class ToChannel(val channel: Channel, val videoId: String) : LinkTarget
}

sealed interface LinkState {
    data object Loading : LinkState
    data class Found(val target: LinkTarget) : LinkState
    data object NoChannel : LinkState
    data class Failed(val error: AppError) : LinkState
}

class LinkViewModel(
    private val context: Context,
    private val link: YouTubeLink,
    private val youTube: YouTubeRepository,
    private val downloads: DownloadRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<LinkState>(LinkState.Loading)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = LinkState.Loading
        viewModelScope.launch {
            _state.value = try {
                find()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't open a link: ${e.safeDescription}")
                LinkState.Failed(e.toAppError())
            }
        }
    }

    private suspend fun find(): LinkState = when (link) {
        is YouTubeLink.ToVideo ->
            LinkState.Found(LinkTarget.ToVideo(video(link), link.startMs, link.playlistId?.let { Playlist(it, title = "") }))
        is YouTubeLink.ToPlaylist -> {
            val title = when (link.id) {
                Playlist.WATCH_LATER -> AppLanguage.of(context).getString(R.string.watch_later)
                else -> youTube.playlistTitle(link.id) ?: AppLanguage.of(context).getString(R.string.playlist)
            }
            LinkState.Found(LinkTarget.ToPlaylist(Playlist(link.id, title)))
        }
        is YouTubeLink.ToChannel ->
            youTube.findChannel(link.name)?.let { (channel, videoId) -> LinkState.Found(LinkTarget.ToChannel(channel, videoId)) }
                ?: LinkState.NoChannel
        is YouTubeLink.ToChannelOf ->
            youTube.details(link.videoId).channel?.let { LinkState.Found(LinkTarget.ToChannel(it, link.videoId)) } ?: LinkState.NoChannel
    }

    /**
     * It's played at once: what it's called is learned meanwhile. Should something be wrong with it, the player tells what
     * exactly.
     */
    private suspend fun video(link: YouTubeLink.ToVideo): Video =
        (downloads.copies(link.id).first().shown?.video?.copy(isSoundOnly = false) ?: Video(link.id, title = "", thumbnailUrl = pictureOf(link.id)))
            .copy(isShorts = link.isShorts)

    private companion object {
        const val TAG = "Link"
    }
}
