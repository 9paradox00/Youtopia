package io.github.youtopia.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull

/** What isn't to be recommended. */
class Unwanted(private val hidden: Hidden = Hidden(), private val watched: Set<String> = emptySet()) {
    operator fun contains(video: Video): Boolean = video.id in watched || video in hidden

    fun isWatched(video: Video) = video.id in watched
}

/**
 * The user's own rules for what YouTube recommends: see [Blacklist], [WatchedVideos], [ShownVideos]
 * and [SubscribedVideos].
 */
class Recommendations(
    private val blacklist: Blacklist,
    private val watched: WatchedVideos,
    private val shown: ShownVideos,
    private val subscribed: SubscribedVideos,
    scope: CoroutineScope,
) {
    /** The channels the user is subscribed to. */
    val channels: StateFlow<Set<String>> = subscribed.names

    val unwanted: StateFlow<Unwanted> = combine(blacklist.hidden, watched.unwanted, ::Unwanted).stateIn(scope, SharingStarted.Eagerly, Unwanted())

    /** To go on with, before all the others. */
    val first: StateFlow<Video?> = combine(watched.unfinished, blacklist.hidden) { video, hidden -> video?.takeIf { it !in hidden }?.copy(isRecommended = true) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * A feed without what isn't wanted. It begins with videos of the channels the user is subscribed to, new ones of
     * which are added, and what has been in sight already goes after all that comes at first. From then on it's only the
     * last on its page.
     */
    fun arranged(feed: Flow<List<FeedGroup>>): Flow<List<FeedGroup>> = flow {
        coroutineScope {
            val order = order()
            val known = known()
            val later = ArrayList<Video>()
            val added = async { subscribed.fresh() }
            var isAdded = false
            suspend fun take(waitMs: Long): List<Video> {
                if (isAdded) return emptyList()
                val videos = withTimeoutOrNull(waitMs) { added.await() } ?: return emptyList()
                isAdded = true
                order += videos
                val (old, new) = FeedGroup(null, videos, null).wanted(known).partition(order::isSeen)
                later += old
                return new.take(MAX_ADDED)
            }
            var isFirst = true
            feed.collect { groups ->
                // Not to keep the others waiting for long.
                val new = take(if (isFirst) WAIT_MS else 1)
                isFirst = false
                val wanted = groups.map { FeedGroup(it.title, it.wanted(known), it.next) }
                val own = ArrayList<Video>()
                val others = wanted.map { group ->
                    var videos = group.videos
                    if (!group.isShorts) {
                        val (old, unseen) = videos.partition(order::isSeen)
                        later += old
                        val (subscribed, rest) = unseen.partition(order::isSubscribed)
                        own += subscribed
                        videos = rest
                    }
                    FeedGroup(group.title, videos, group.next?.let { { nextWanted(it, known, order) } })
                }
                // YouTube takes a dismissal only of what it has recommended itself.
                val recommended = own.associateBy { it.id }
                val first = (new.map { recommended[it.id] ?: it } + own).distinctBy { it.id }
                emit(if (first.isEmpty()) others else listOf(FeedGroup(title = null, first, next = null)) + others)
            }
            val last = take(WAIT_MS) + order.sorted(later).distinctBy { it.id }
            added.cancel()
            if (last.isNotEmpty()) emit(listOf(FeedGroup(title = null, last, next = null)))
        }
    }

    /** Pages with nothing wanted on them would look like the end of the feed. */
    private suspend fun nextWanted(next: suspend () -> FeedGroup?, known: Unwanted, order: Order): FeedGroup? {
        var page = next() ?: return null
        var videos = page.wanted(known)
        while (videos.isEmpty() && page.videos.isNotEmpty()) {
            page = page.next?.invoke() ?: return null
            videos = page.wanted(known)
        }
        return FeedGroup(page.title, order.sorted(videos), page.next?.let { { nextWanted(it, known, order) } })
    }

    /**
     * As many as [count] videos of what's kept from the last time, those that haven't been in sight first, and of these the ones of
     * the user's channels. Only what hasn't been in sight stays when the feed comes. With subscriptions it doesn't either: there
     * may be newer videos of these channels, which are to be the first below what's in sight.
     */
    suspend fun arranged(kept: KeptFeed, count: Int): KeptFeed {
        val order = order()
        val known = known()
        val wanted = kept.groups.map { FeedGroup(it.title, it.wanted(known), it.next) }
        val (old, new) = wanted.flatMap { group -> group.videos.map { group to it } }.partition { (group, video) -> !group.isShorts && order.isSeen(video) }
        val (own, others) = new.partition { (group, video) -> !group.isShorts && order.isSubscribed(video) }
        val first = others.take((count - own.size).coerceAtLeast(0))
        val staying = wanted.take(kept.staying)
        val groups = first.groupBy({ it.first }, { it.second })
        return KeptFeed(
            groups = listOf(FeedGroup(title = null, own.take(count).map { it.second }, next = null)).filter { it.videos.isNotEmpty() } +
                groups.map { (group, videos) -> FeedGroup(group.title, videos, group.next) } +
                FeedGroup(title = null, order.sorted(old.map { it.second }).take((count - own.size - first.size).coerceAtLeast(0)), next = null),
            staying = if (order.hasSubscriptions) 0 else groups.keys.count { it in staying },
        )
    }

    /** The same videos, for there to be others at the top when YouTube has none to give. */
    suspend fun rearranged(videos: List<Video>): List<Video> = order().sorted(videos)

    /** Those that may be recommended beside a video, the ones of the user's [channels] first. */
    fun wanted(videos: List<Video>, unwanted: Unwanted, channels: Set<String>): List<Video> {
        val (dropped, left) = videos.partition { it in unwanted }
        watched.check(dropped.filter(unwanted::isWatched).map { it.id })
        return left.sortedBy { it.channelName !in channels }
    }

    private suspend fun order() = Order(shown.unopened(), subscribed.known())

    /** What goes before what: first what hasn't been in sight, and then the channels the user is subscribed to. */
    private class Order(private val seen: Set<String>, private val channels: Set<String>) {
        private val added = HashSet<String>()
        val hasSubscriptions get() = channels.isNotEmpty()

        operator fun plusAssign(subscribed: List<Video>) {
            subscribed.mapTo(added) { it.id }
        }

        fun isSeen(video: Video) = video.id in seen
        fun isSubscribed(video: Video) = video.id in added || video.channelName.let { it != null && it in channels }
        fun sorted(videos: List<Video>) = videos.sortedWith(compareBy(::isSeen, { !isSubscribed(it) }))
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

    private companion object {
        const val WAIT_MS = 2_000L

        /** For there to be something else as well. The next ones come the next time. */
        const val MAX_ADDED = 20
    }
}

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
