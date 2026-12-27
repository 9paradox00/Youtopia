package io.github.youtopia.playback

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager.PreloadStatus
import androidx.media3.exoplayer.source.preload.PreloadException
import androidx.media3.exoplayer.source.preload.PreloadManagerListener
import androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl
import io.github.youtopia.data.QuickStreams
import io.github.youtopia.data.Video
import io.github.youtopia.data.safeDescription
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** How much of a Short is loaded before it's opened, by how far it is from the open one. */
@OptIn(UnstableApi::class)
class ShortsAheadControl : TargetPreloadStatusControl<Int, PreloadStatus> {
    var current = C.INDEX_UNSET

    /** Of how many of the next ones the beginning is loaded. */
    var beginnings = WHILE_WATCHING

    override fun getTargetPreloadStatus(rankingData: Int): PreloadStatus = when (rankingData - current) {
        // The open one is the player's by now, and isn't to be cleared.
        in 0..beginnings -> PreloadStatus.specifiedRangeLoaded(BEGINNING_MS)
        // Known, but nothing of it is loaded. The one before is, and is kept for the way back.
        in -1..beginnings + 1 -> PreloadStatus.PRELOAD_STATUS_SOURCE_PREPARED
        else -> PreloadStatus.PRELOAD_STATUS_NOT_PRELOADED
    }

    companion object {
        /** For those who swipe fast. */
        const val WHILE_WATCHING = 3

        /** Perhaps none will be opened: it's not to cost much. */
        const val BEFORE = 1

        /** YouTube gives them in pieces of some five seconds: it's the first one. */
        private const val BEGINNING_MS = 1_500L
    }
}

/** The next ones come first, and the one before after them: people mostly go on. */
@OptIn(UnstableApi::class)
class ShortsAheadOrder : DefaultPreloadManager.SimpleRankingDataComparator() {
    override fun compare(o1: Int, o2: Int): Int = rank(o1).compareTo(rank(o2))

    private fun rank(place: Int): Int {
        val distance = place - currentPlayingIndex
        return if (distance >= 0) distance else QueuePlayer.AHEAD - distance
    }
}

/**
 * Has the next Shorts ready before they're swiped to: one of them begins at once, while otherwise its streams are only
 * looked up then. Nothing is loaded ahead until the open one has enough to go on with, or it'd stop.
 *
 * To be used on the main thread, [scope] included.
 *
 * @param around the open video and those around it, see [QueuePlayer.around]
 */
@OptIn(UnstableApi::class)
class ShortsAhead(
    private val player: Player,
    private val manager: DefaultPreloadManager,
    private val control: ShortsAheadControl,
    private val loading: PortionLoadControl,
    private val streams: QuickStreams,
    private val scope: CoroutineScope,
) {
    private class Known(val item: MediaItem, val place: Int)

    private val known = HashMap<String, Known>()
    /** They'd only fail once more. Opened, they're looked up anew. */
    private val failed = HashSet<String>()

    init {
        manager.addListener(object : PreloadManagerListener {
            override fun onError(error: PreloadException) {
                Log.w(TAG, "Not loaded ahead: ${error.safeDescription}")
                if (error.hasRefusal) streams.refuse(error.mediaItem.mediaId)
                failed += error.mediaItem.mediaId
                forget(error.mediaItem.mediaId)
            }
        })
    }

    fun follow(around: Flow<Around>) {
        scope.launch {
            around.collectLatest {
                if (it.current?.isShorts != true) return@collectLatest
                // It's only a small request each.
                streams.lookUpAhead(it.next.takeWhile(Video::isShorts))
                while (!hasEnough()) delay(CHECK_MS)
                known[it.current.id]?.let { known -> load(known.place, it.current, it.next, it.previous) }
            }
        }
    }

    private fun hasEnough(): Boolean = player.playbackState == Player.STATE_READY &&
        (player.totalBufferedDuration >= ENOUGH_MS || player.duration.let { it != C.TIME_UNSET && player.bufferedPosition >= it - 500 })


    /** Has these ready while nothing is open: one of them may be soon. */
    fun prepare(videos: List<Video>) {
        if (player.currentMediaItem != null) return
        val first = videos.withIndex().firstNotNullOfOrNull { (index, video) -> known[video.id]?.let { it.place - index } } ?: 0
        control.beginnings = ShortsAheadControl.BEFORE
        load(place = first - 1, current = null, videos, previous = null)
    }

    private fun load(place: Int, current: Video?, next: List<Video>, previous: Video?) {
        val wanted = buildMap {
            current?.let { put(it.id, place) }
            previous?.takeIf { it.isShorts }?.let { put(it.id, place - 1) }
            next.takeWhile { it.isShorts }.forEachIndexed { index, video -> putIfAbsent(video.id, place + 1 + index) }
        }
        known.filter { (id, known) -> wanted[id] != known.place }.keys.forEach(::forget)
        (next + listOfNotNull(previous)).forEach {
            if (it.id in wanted && it.id !in known && it.id !in failed) add(VideoItems.create(it), wanted.getValue(it.id))
        }
        if (control.current != place) {
            control.current = place
            // Has it all sorted anew by itself.
            manager.setCurrentPlayingIndex(place)
        } else {
            manager.invalidate()
        }
    }

    private fun add(item: MediaItem, place: Int) {
        manager.add(item, place)
        known[item.mediaId] = Known(item, place)
    }

    /** What to play this one from, with whatever has been loaded of it. Null if it isn't a Short. */
    fun open(item: MediaItem): MediaSource? {
        val isShort = VideoItems.video(item).isShorts
        loading.onOpened(isShort)
        if (!isShort) {
            clear()
            return null
        }
        control.beginnings = ShortsAheadControl.WHILE_WATCHING
        failed -= item.mediaId
        if (item.mediaId !in known) {
            // Opened from elsewhere: what was around the one before is of no use.
            clear()
            add(item, 0)
        }
        return manager.getMediaSource(known.getValue(item.mediaId).item)
    }

    /** Its streams are no good any more. */
    fun forget(videoId: String) {
        known.remove(videoId)?.let { manager.remove(it.item) }
    }

    fun clear() {
        known.keys.toList().forEach(::forget)
    }

    /** Before the player. */
    fun release() = manager.release()

    private companion object {
        const val TAG = "Playback"
        const val CHECK_MS = 200L
        const val ENOUGH_MS = 5_000L
    }
}

/** The way from the open video, as far as it matters to have it ready. */
data class Around(val current: Video? = null, val next: List<Video> = emptyList(), val previous: Video? = null)

/** Whether YouTube has answered, but doesn't give what's asked for. */
private val Throwable.hasRefusal get() = generateSequence(this) { it.cause }.any { it is HttpDataSource.InvalidResponseCodeException }
