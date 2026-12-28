package io.github.youtopia.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.flow.stateIn

/** What isn't to be recommended. */
class Unwanted(private val hidden: Hidden = Hidden(), private val watched: Set<String> = emptySet()) {
    operator fun contains(video: Video): Boolean = video.id in watched || video in hidden

    fun isWatched(video: Video) = video.id in watched
}

/** The user's own rules for what YouTube recommends: see [Blacklist], [WatchedVideos] and [ShownVideos]. */
class Recommendations(
    private val blacklist: Blacklist,
    private val watched: WatchedVideos,
    private val shown: ShownVideos,
    scope: CoroutineScope,
) {
    val unwanted: StateFlow<Unwanted> = combine(blacklist.hidden, watched.unwanted, ::Unwanted).stateIn(scope, SharingStarted.Eagerly, Unwanted())

    /** To go on with, before all the others. */
    val first: StateFlow<Video?> = combine(watched.unfinished, blacklist.hidden) { video, hidden -> video?.takeIf { it !in hidden }?.copy(isRecommended = true) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * A feed without what isn't wanted, and with what has been in sight already after all that comes at first. From then on
     * it's only the last on its page.
     */
    fun arranged(feed: Flow<List<FeedGroup>>): Flow<List<FeedGroup>> = flow {
        val seen = shown.unopened()
        val known = known()
        val later = ArrayList<Video>()
        feed.collect { groups ->
            emit(groups.map { group ->
                val videos = group.wanted(known)
                val (old, new) = if (group.isShorts) emptyList<Video>() to videos else videos.partition { it.id in seen }
                later += old
                FeedGroup(group.title, new, group.next?.let { { nextWanted(it, known, seen) } })
            })
        }
        if (later.isNotEmpty()) emit(listOf(FeedGroup(title = null, later, next = null)))
    }

    /** Pages with nothing wanted on them would look like the end of the feed. */
    private suspend fun nextWanted(next: suspend () -> FeedGroup?, known: Unwanted, seen: Set<String>): FeedGroup? {
        var page = next() ?: return null
        var videos = page.wanted(known)
        while (videos.isEmpty() && page.videos.isNotEmpty()) {
            page = page.next?.invoke() ?: return null
            videos = page.wanted(known)
        }
        return FeedGroup(page.title, videos.unseenFirst(seen), page.next?.let { { nextWanted(it, known, seen) } })
    }

    /** As many as [count] videos of what's kept from the last time, those that haven't been in sight first. Only these stay. */
    suspend fun arranged(kept: KeptFeed, count: Int): KeptFeed {
        val seen = shown.unopened()
        val known = known()
        val wanted = kept.groups.map { FeedGroup(it.title, it.wanted(known), it.next) }
        val (old, new) = wanted.flatMap { group -> group.videos.map { group to it } }.partition { (group, video) -> !group.isShorts && video.id in seen }
        val first = new.take(count)
        val staying = wanted.take(kept.staying)
        val groups = first.groupBy({ it.first }, { it.second })
        return KeptFeed(
            groups = groups.map { (group, videos) -> FeedGroup(group.title, videos, group.next) } +
                FeedGroup(title = null, old.take(count - first.size).map { it.second }, next = null),
            staying = groups.keys.count { it in staying },
        )
    }

    /** Those that may be recommended beside a video. */
    fun wanted(videos: List<Video>, unwanted: Unwanted): List<Video> {
        val (dropped, left) = videos.partition { it in unwanted }
        watched.check(dropped.filter(unwanted::isWatched).map { it.id })
        return left
    }

    private suspend fun known() = Unwanted(blacklist.known(), watched.known())

    /** @param known what there was when the feed began to load: [unwanted] may not have been read yet */
    private fun FeedGroup.wanted(known: Unwanted): List<Video> {
        val unwanted = unwanted.value
        val (dropped, left) = videos.partition { it in known || it in unwanted }
        watched.check(dropped.filter { known.isWatched(it) || unwanted.isWatched(it) }.map { it.id })
        return left.map { it.copy(isRecommended = true) }
    }

    private val FeedGroup.isShorts get() = videos.isNotEmpty() && videos.all { it.isShorts }
}

private fun List<Video>.unseenFirst(seen: Set<String>) = partition { it.id in seen }.let { (old, new) -> new + old }

/**
 * The same feed, or [AppError.NoVideos] if nothing comes the second time either. The core doesn't tell a refusal from an
 * empty feed, and the next moment YouTube may well answer.
 */
fun Flow<List<FeedGroup>>.neverEmpty(): Flow<List<FeedGroup>> = flow {
    var isEmpty = true
    collect { groups ->
        if (groups.any { it.videos.isNotEmpty() }) isEmpty = false
        emit(groups)
    }
    if (isEmpty) throw AppException(AppError.NoVideos)
}.retry(1) { it.toAppError() == AppError.NoVideos }
