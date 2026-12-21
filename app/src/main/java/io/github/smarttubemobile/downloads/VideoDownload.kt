package io.github.smarttubemobile.downloads

import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.Channel
import io.github.smarttubemobile.data.Chapter
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.data.VideoDetails
import io.github.smarttubemobile.playback.Quality
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A video that's kept on the device, or on its way there. */
data class VideoDownload(
    val info: DownloadInfo,
    val state: DownloadState,
    /** Null until it's known. */
    val totalBytes: Long?,
    val downloadedBytes: Long,
) {
    val video get() = info.video
}

sealed interface DownloadState {
    /** @property isOffline whether it's the internet that it waits for, not other downloads */
    data class Waiting(val isOffline: Boolean) : DownloadState

    /** @property progress from 0 to 1 */
    data class Running(val progress: Float) : DownloadState

    data object Done : DownloadState

    /** @property error null if the app has been restarted since */
    data class Failed(val error: AppError?) : DownloadState
}

/** What a video can be downloaded in, the best first. */
class DownloadOptions(val options: List<DownloadOption>, val freeBytes: Long)

/** @property bytes null if YouTube doesn't tell */
data class DownloadOption(val quality: Quality, val bytes: Long?)

/**
 * What's told about a downloaded video without the internet.
 *
 * @property lines of the chosen quality, see [Quality]
 */
@Serializable
data class DownloadInfo(
    val video: Video,
    val lines: Int,
    val quality: String,
    val description: String? = null,
    val chapters: List<Chapter> = emptyList(),
    val channel: Channel? = null,
    val likes: String? = null,
    /** Null for the author's own, see [io.github.smarttubemobile.playback.Voice]. */
    val voice: String? = null,
) {
    constructor(video: Video, quality: Quality, details: VideoDetails?, voice: String? = null) : this(
        // How much of it has been watched will have changed by then.
        video.copy(watched = null), quality.lines, quality.label,
        details?.description, details?.chapters.orEmpty(), details?.channel, details?.likes, voice,
    )

    val details get() = VideoDetails(description, chapters, channel = channel, likes = likes)

    fun toBytes(): ByteArray = LenientJson.encodeToString(serializer(), this).encodeToByteArray()

    companion object {
        fun from(bytes: ByteArray): DownloadInfo = LenientJson.decodeFromString(serializer(), bytes.decodeToString())
    }
}

/** Reads what a newer version of the app has written as well. */
internal val LenientJson = Json { ignoreUnknownKeys = true }
