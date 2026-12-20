package io.github.smarttubemobile.data

data class Video(
    val id: String,
    val title: String,
    /** Channel, views and date in one line, the way YouTube words them. */
    val subtitle: String?,
    val thumbnailUrl: String?,
    /** Usually the duration. */
    val badge: String?,
    val isLive: Boolean = false,
    val isShorts: Boolean = false,
    /** From 0 to 1, null if the video hasn't been watched. */
    val progress: Float? = null,
    /** The channel. */
    val author: String? = null,
)

/**
 * Videos that YouTube shows under one title.
 *
 * @property loadMore gets the next page of the same group, null if there's none
 */
class FeedGroup(
    val title: String?,
    val videos: List<Video>,
    val loadMore: (suspend () -> FeedGroup?)? = null,
)
