package io.github.youtopia.data

import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What isn't to be recommended.
 *
 * @param watched the ids of those known to have been watched to the end. YouTube may tell it of others along with them.
 * @param allowed the ids of those that may be recommended all the same
 */
class Unwanted(private val hidden: Hidden = Hidden(), private val watched: Set<String> = emptySet(), private val allowed: Set<String> = emptySet()) {
    operator fun contains(video: Video): Boolean = isWatched(video) || video in hidden

    fun isWatched(video: Video) =
        video.id in watched || video.watched?.isWatched == true && !video.isLive && !video.isShorts && video.id !in allowed

    /** Whether it has been watched to the end but may come again. That's up to YouTube: nothing here puts it before others. */
    fun isAllowedAgain(video: Video) = video.id in allowed
}

/**
 * What YouTube shows beside a video.
 *
 * @property isByCategory whether those of the same category are to go first
 */
class Beside(val videoId: String, val videos: List<Video>, val isByCategory: Boolean)

/**
 * The user's own rules for what YouTube recommends: see [Blacklist], [WatchedVideos], [ShownVideos],
 * [SubscribedVideos], [FavouriteChannels] and [Categories].
 *
 * @param opened the ids of the videos that have been watched here
 */
class Recommendations(
    private val blacklist: Blacklist,
    private val watched: WatchedVideos,
    private val shown: ShownVideos,
    private val subscribed: SubscribedVideos,
    private val favourites: FavouriteChannels,
    private val nextParts: NextParts,
    private val categories: Categories,
    scope: CoroutineScope,
    private val random: Random = Random.Default,
    private val opened: suspend () -> Set<String>,
) {
    /** The names of the favourite channels: the user is subscribed to them, and keeps watching them. */
    val channels: StateFlow<Set<String>> = combine(favourites.names, subscribed.names) { watched, subscribed -> watched intersect subscribed }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    val unwanted: StateFlow<Unwanted> = combine(blacklist.hidden, watched.unwanted, watched.allowed, ::Unwanted).stateIn(scope, SharingStarted.Eagerly, Unwanted())

    /** To go on with, before all the others. */
    val first: StateFlow<Video?> = combine(watched.unfinished, blacklist.hidden) { video, hidden -> video?.takeIf { it !in hidden }?.copy(isRecommended = true) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * A feed without what isn't wanted. Among its first [FRAME] videos there are up to [OWN] of the user's own: the next
     * parts of what was watched lately, and recent ones of the favourite channels, each time in other places. What has been in sight already goes after all that comes at first. From then on it's
     * only the last on its page.
     */
    fun arranged(feed: Flow<List<FeedGroup>>): Flow<List<FeedGroup>> = flow {
        val seen = shown.unopened()
        val known = known()
        val later = ArrayList<Video>()
        val update = subscribed.update()
        var frame: Frame? = null
        feed.collect { groups ->
            val wanted = groups.map { FeedGroup(it.title, it.wanted(known), it.next) }
            val own = frame ?: run {
                // Not to keep the others waiting for long. What's found later is there the next time.
                if (update != null) withTimeoutOrNull(WAIT_MS) { update.join() }
                // YouTube takes a dismissal only of what it has recommended itself.
                val recommended = wanted.flatMap { it.videos }.associateBy { it.id }
                Frame(queue(known).map { recommended[it.id] ?: it }, random).also { frame = it }
            }
            emit(wanted.map { group ->
                val videos = if (group.isShorts) group.videos else {
                    val (old, new) = group.videos.filter { it.id !in own.ids }.partition { it.id in seen }
                    later += old
                    own.filled(new)
                }
                FeedGroup(group.title, videos, group.next?.let { { nextWanted(it, known, seen) } })
            })
        }
        val last = frame?.let { it.filled(later) + it.rest() }.orEmpty()
        if (last.isNotEmpty()) emit(listOf(FeedGroup(title = null, last, next = null)))
    }

    private suspend fun queue(known: Unwanted): List<Video> {
        val begun = opened()
        val videos = (nextParts.known() + subscribed.queue(favourites.known().intersect(subscribed.known())))
            .filter { it.id !in begun && !known.isAllowedAgain(it) }.distinctBy { it.id }
        return FeedGroup(title = null, videos, next = null).wanted(known).take(OWN)
    }

    /** Puts the user's [own] videos among the others, at places chosen by chance, no more than two in a row. */
    private class Frame(own: List<Video>, random: Random) {
        val ids = own.mapTo(HashSet()) { it.id }
        private val left = ArrayDeque(own.shuffled(random))
        private val places: Set<Int> = generateSequence { (0 until FRAME).shuffled(random).take(own.size).toSet() }
            .first { places -> places.none { it + 1 in places && it + 2 in places } }
        private var place = 0

        fun filled(others: List<Video>): List<Video> = buildList {
            for (video in others) {
                while (place++ in places) left.removeFirstOrNull()?.let(::add)
                add(video)
            }
        }

        /** For which there weren't enough others. */
        fun rest(): List<Video> = left.toList()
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

    /**
     * As many as [count] videos of what's kept from the last time, those that haven't been in sight first. Only these stay when
     * the feed comes, and with favourite channels not even they: it has other videos of theirs, not to be far down.
     */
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
            staying = if (favourites.known().isNotEmpty()) 0 else groups.keys.count { it in staying },
        )
    }

    /** The same videos, for there to be others at the top when YouTube has none to give. */
    suspend fun rearranged(videos: List<Video>): List<Video> = videos.unseenFirst(shown.unopened())

    /** The user has seen them, but may not open them. */
    fun onShown(videoIds: Collection<String>) {
        shown.onShown(videoIds)
        subscribed.onShown(videoIds)
    }

    /**
     * Those that may be recommended beside a video, in one order for the player and its screen: the ones of the same category
     * first, and among them, as among the others, those of the favourite [channels]. Without the last one left unfinished: that's
     * for the home screen. Null until the order is known.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun wanted(beside: Flow<Beside?>): Flow<Beside?> {
        val alike = beside.transformLatest<Beside?, Pair<Beside, Set<String>>?> { found ->
            emit(null)
            if (found == null) return@transformLatest
            val isLookedUp = found.isByCategory && found.videos.isNotEmpty()
            val alike = if (isLookedUp) categories.alike(found.videoId, found.videos.map { it.id }) else emptySet()
            val unfinished = watched.unfinishedBefore(found.videoId)
            emit(Beside(found.videoId, found.videos.filter { it.id != unfinished }, found.isByCategory) to alike)
        }
        return combine(alike, unwanted, channels) { found, unwanted, channels ->
            found?.let { (beside, alike) -> Beside(beside.videoId, wanted(beside.videos, unwanted, channels, alike), beside.isByCategory) }
        }
    }

    private fun wanted(videos: List<Video>, unwanted: Unwanted, channels: Set<String>, alike: Set<String>): List<Video> {
        val (dropped, left) = videos.partition { it in unwanted }
        watched.check(dropped.filter(unwanted::isWatched).map { it.id })
        fun goesFirst(video: Video, isPreferred: Boolean) = isPreferred && !unwanted.isAllowedAgain(video)
        return left.sortedWith(compareBy({ !goesFirst(it, it.id in alike) }, { !goesFirst(it, it.channelName in channels) }))
    }

    private suspend fun known() = Unwanted(blacklist.known(), watched.known(), watched.knownAllowed())

    /** @param known what there was when the feed began to load: [unwanted] may not have been read yet */
    private fun FeedGroup.wanted(known: Unwanted): List<Video> {
        val unwanted = unwanted.value
        val (dropped, left) = videos.partition { it in known || it in unwanted }
        watched.check(dropped.filter { known.isWatched(it) || unwanted.isWatched(it) }.map { it.id })
        return left.map { it.copy(isRecommended = true) }
    }

    private val FeedGroup.isShorts get() = videos.isNotEmpty() && videos.all { it.isShorts }

    private companion object {
        const val WAIT_MS = 500L
        const val FRAME = 20
        const val OWN = 10
    }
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
