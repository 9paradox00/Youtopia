package io.github.smarttubemobile.playback

import android.net.Uri
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.data.WatchPosition

/**
 * A video in the player is a [MediaItem] with the video's id and an address of this app's own: its streams are looked
 * up only once the player gets to it, see [YouTubeMediaSourceFactory].
 */
object VideoItems {
    private const val SCHEME = "smarttube"
    private const val HOST = "video"
    private const val SUBTITLE = "subtitle"
    private const val SHORTS = "shorts"
    private const val LIVE = "live"
    private const val WATCHED = "watched"

    fun create(video: Video): MediaItem = forId(
        video.id,
        MediaMetadata.Builder()
            .setTitle(video.title)
            .setArtist(video.author ?: video.subtitle?.substringBefore(" • "))
            .setArtworkUri(video.thumbnailUrl?.toUri())
            .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(
                bundleOf(
                    SUBTITLE to video.subtitle,
                    SHORTS to video.isShorts,
                    LIVE to video.isLive,
                    WATCHED to video.watched?.let { longArrayOf(it.positionMs, it.durationMs, it.atMs) },
                ),
            )
            .build(),
    )

    /** The video that the item was made of, without what only a feed needs. */
    fun video(item: MediaItem): Video = Video(
        id = item.mediaId,
        title = item.mediaMetadata.title?.toString().orEmpty(),
        author = item.mediaMetadata.artist?.toString(),
        subtitle = item.mediaMetadata.extras?.getString(SUBTITLE),
        thumbnailUrl = item.mediaMetadata.artworkUri?.toString(),
        isLive = item.mediaMetadata.extras?.getBoolean(LIVE) == true,
        isShorts = item.mediaMetadata.extras?.getBoolean(SHORTS) == true,
        watched = item.mediaMetadata.extras?.getLongArray(WATCHED)?.let { (position, duration, at) -> WatchPosition(position, duration, at) },
    )

    /** The same item with its address: one that comes from a controller may have lost it on the way. */
    fun playable(item: MediaItem): MediaItem = forId(item.mediaId, item.mediaMetadata)

    fun isVideo(item: MediaItem): Boolean = item.localConfiguration?.uri?.let { it.scheme == SCHEME && it.host == HOST } == true

    private fun forId(id: String, metadata: MediaMetadata): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri(Uri.Builder().scheme(SCHEME).authority(HOST).appendPath(id).build())
        .setMediaMetadata(metadata)
        .build()
}
