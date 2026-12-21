package io.github.smarttubemobile.ui.video

import io.github.smarttubemobile.data.Playlist
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.feed.FeedPager
import io.github.smarttubemobile.ui.feed.videos

/** A playlist that's played in a row. @property pager as far as it's loaded, on its own */
class PlayingList(val playlist: Playlist, val pager: FeedPager) {
    val videos: List<Video> get() = pager.state.value.videos()
}
