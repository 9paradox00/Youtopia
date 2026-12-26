package io.github.youtopia.ui.shorts

import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.Video
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.feed.videos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/**
 * Shorts for those who don't want to choose: each time it goes on after the last one that was seen, so none comes twice
 * until they're loaded anew. To be used on the main thread, [scope] included.
 *
 * @param now in milliseconds, only to compare
 */
class ShortsMix(scope: CoroutineScope, private val now: () -> Long, private val load: () -> Flow<List<FeedGroup>>) {
    val pager = FeedPager(scope, continuesShorts = true)
    private val seenId = MutableStateFlow<String?>(null)
    private var loadedAt: Long? = null

    private val isFresh get() = loadedAt.let { it != null && now() - it < FRESH_MS }

    /** What [next] would give, and what would come after it. */
    val upcoming: Flow<List<Video>> = combine(pager.state, seenId) { state, seen -> state.videos().after(seen) }

    /** Loads them in advance, it takes a few seconds. */
    fun prepare() {
        if (!isFresh) reload()
    }

    /** The next one to show, null if it's still to come: [pager] tells how that goes. */
    fun next(): Video? {
        if (isFresh) unseen()?.let { return it }
        // What's being loaded already is what's needed.
        if (!isFresh || pager.state.value.status != FeedStatus.Loading) reload()
        return unseen()
    }

    private fun reload() {
        forget()
        loadedAt = now()
        pager.load(source = load)
    }

    private fun unseen(): Video? = pager.state.value.videos().after(seenId.value).firstOrNull()

    private fun List<Video>.after(id: String?): List<Video> = drop(indexOfFirst { it.id == id } + 1)

    fun onSeen(videoId: String) {
        seenId.value = videoId
    }

    /** For another account they're others. */
    fun forget() {
        loadedAt = null
        seenId.value = null
    }

    private companion object {
        /** New ones may have come since. */
        const val FRESH_MS = 60 * 60 * 1000L
    }
}
