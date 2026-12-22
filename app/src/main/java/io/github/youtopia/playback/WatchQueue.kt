package io.github.youtopia.playback

import io.github.youtopia.data.Video

/**
 * The way through videos, like that of a browser through pages: back to those watched, on to those queued by the user,
 * then to the rest of the list, or to those suggested.
 */
class WatchQueue {
    private val before = ArrayDeque<Video>()
    private val after = ArrayDeque<Video>()
    private val _queued = ArrayDeque<Video>()
    private var suggested: Video? = null

    /** Whether the videos came as a list, which has an end of its own. */
    private var isList = false

    var current: Video? = null
        private set
    val previous: Video? get() = before.lastOrNull()
    val next: Video? get() = _queued.firstOrNull() ?: after.lastOrNull() ?: suggested

    /** The first [count] of what comes, one after another. */
    fun ahead(count: Int): List<Video> =
        (_queued + after.asReversed()).ifEmpty { listOfNotNull(suggested) }.take(count)

    /** Those the user has put before all others, in order. They stay when another video or list is opened. */
    val queued: List<Video> get() = _queued.toList()

    /** Whether the user has chosen the [next] one too, with the list or for the queue, and it isn't only suggested. */
    val isNextChosen: Boolean get() = _queued.isNotEmpty() || isList && after.isNotEmpty()

    /** The user has chosen a video. */
    fun open(video: Video) {
        if (video.id == current?.id) {
            // It may be with the picture now, or without.
            current = video
            return
        }
        after.clear()
        isList = false
        leaveFor(video)
    }

    /** The user has chosen a video from a list to go through, in the list's own order. */
    fun open(videos: List<Video>, index: Int) {
        before.clear()
        after.clear()
        suggested = null
        before += videos.take(index)
        after += videos.drop(index + 1).asReversed()
        current = videos[index]
        isList = true
        remove(videos[index].id)
    }

    /** More of the list has become known. */
    fun append(videos: List<Video>) {
        if (isList) after.addAll(0, videos.asReversed())
    }

    /** @param isFirst whether it goes before the others in the queue. One that's there already is moved. */
    fun enqueue(video: Video, isFirst: Boolean) {
        remove(video.id)
        if (isFirst) _queued.addFirst(video) else _queued.addLast(video)
        // They're all told to the screens each time anything changes, and that has its limits.
        if (_queued.size > MAX_QUEUED) _queued.removeLast()
    }

    /** Takes a video out of the queue. */
    fun remove(videoId: String) {
        _queued.removeAll { it.id == videoId }
    }

    fun clearQueued() = _queued.clear()

    /** What to watch after the current video, the best first. Those just watched are left out, or it'd go in circles. */
    fun suggest(videoId: String, videos: List<Video>) {
        if (videoId != current?.id || isList) return
        suggested = videos.firstOrNull { video -> video.id != videoId && before.none { it.id == video.id } }
    }

    fun goToNext(): Video? {
        val video = next ?: return null
        if (_queued.isNotEmpty()) _queued.removeFirst() else after.removeLastOrNull()
        leaveFor(video)
        return video
    }

    /** Goes to a video of the queue at once. The others wait for their turn. */
    fun goToQueued(videoId: String): Video? {
        val video = _queued.find { it.id == videoId } ?: return null
        remove(videoId)
        leaveFor(video)
        return video
    }

    fun goToPrevious(): Video? {
        val video = before.removeLastOrNull() ?: return null
        // The way on leads back here first.
        current?.let { if (_queued.isEmpty()) after.addLast(it) else enqueue(it, isFirst = true) }
        current = video
        suggested = null
        return video
    }

    fun clear() {
        before.clear()
        after.clear()
        _queued.clear()
        suggested = null
        current = null
        isList = false
    }

    private fun leaveFor(video: Video) {
        current?.let(before::addLast)
        if (before.size > MAX_BEFORE) before.removeFirst()
        current = video
        suggested = null
        remove(video.id)
        // Queued out of the list that it's the next one in: not to be played twice in a row.
        if (after.lastOrNull()?.id == video.id) after.removeLast()
    }

    companion object {
        private const val MAX_BEFORE = 50
        const val MAX_QUEUED = 100
    }
}
