package io.github.smarttubemobile.playback

import io.github.smarttubemobile.data.Video

/** The way through videos, like that of a browser through pages: back to those watched, on to those suggested. */
class WatchQueue {
    private val before = ArrayDeque<Video>()
    private val after = ArrayDeque<Video>()
    private var suggested: Video? = null

    /** Whether the videos came as a list, which has an end of its own. */
    var isList = false
        private set

    var current: Video? = null
        private set
    val previous: Video? get() = before.lastOrNull()
    val next: Video? get() = after.lastOrNull() ?: suggested

    /** The user has chosen a video. */
    fun open(video: Video) {
        if (video.id == current?.id) return
        after.clear()
        isList = false
        leaveFor(video)
    }

    /** The user has chosen a video from a list to go through, in the list's own order. */
    fun open(videos: List<Video>, index: Int) {
        clear()
        before += videos.take(index)
        after += videos.drop(index + 1).asReversed()
        current = videos[index]
        isList = true
    }

    /** More of the list has become known. */
    fun append(videos: List<Video>) {
        if (isList) after.addAll(0, videos.asReversed())
    }

    /** What to watch after the current video, the best first. Those just watched are left out, or it'd go in circles. */
    fun suggest(videoId: String, videos: List<Video>) {
        if (videoId != current?.id || isList) return
        suggested = videos.firstOrNull { video -> video.id != videoId && before.none { it.id == video.id } }
    }

    fun goToNext(): Video? {
        val video = next ?: return null
        after.removeLastOrNull()
        leaveFor(video)
        return video
    }

    fun goToPrevious(): Video? {
        val video = before.removeLastOrNull() ?: return null
        current?.let(after::addLast)
        current = video
        suggested = null
        return video
    }

    fun clear() {
        before.clear()
        after.clear()
        suggested = null
        current = null
        isList = false
    }

    private fun leaveFor(video: Video) {
        current?.let(before::addLast)
        if (before.size > MAX_BEFORE) before.removeFirst()
        current = video
        suggested = null
    }

    private companion object {
        const val MAX_BEFORE = 50
    }
}
