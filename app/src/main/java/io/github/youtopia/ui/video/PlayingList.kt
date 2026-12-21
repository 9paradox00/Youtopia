package io.github.youtopia.ui.video

import io.github.youtopia.data.Playlist
import io.github.youtopia.data.Video
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.videos

/** A playlist that's played in a row. @property pager as far as it's loaded, on its own */
class PlayingList(val playlist: Playlist, val pager: FeedPager) {
    val videos: List<Video> get() = pager.state.value.videos()
}
