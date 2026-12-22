package io.github.youtopia.downloads

import io.github.youtopia.data.AppError
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Chapter
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.playback.Quality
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

/** What's kept of one video, or on its way: the sound can be there both by itself and with the picture. */
data class KeptCopies(val video: VideoDownload? = null, val sound: VideoDownload? = null) {
    /** The one to tell about where there's only room for one. */
    val shown: VideoDownload? = listOfNotNull(video, sound).let { all -> all.find { it.state != DownloadState.Done } ?: all.firstOrNull() }
    val areAll get() = video != null && sound != null
}

/**
 * What a video can be downloaded in.
 *
 * @property pictures the best first
 * @property sound null if it doesn't come without the picture
 */
class DownloadOptions(val pictures: List<DownloadOption>, val sound: DownloadOption?, val freeBytes: Long)

/**
 * @property quality null for the sound alone
 * @property bytes null if YouTube doesn't tell
 */
data class DownloadOption(val quality: Quality?, val bytes: Long?)

/**
 * What's told about a downloaded video without the internet.
 *
 * @property lines of the chosen quality, see [Quality]. 0 for the sound alone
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
    /** Null for the author's own, see [io.github.youtopia.playback.Voice]. */
    val voice: String? = null,
) {
    /** @param quality null for the sound alone */
    constructor(video: Video, quality: Quality?, details: VideoDetails?, voice: String? = null) : this(
        // How much of it has been watched will have changed by then.
        video.copy(watched = null, isSoundOnly = quality == null, isShorts = video.isShorts && quality != null),
        quality?.lines ?: 0, quality?.label ?: SOUND_LABEL,
        details?.description, details?.chapters.orEmpty(), details?.channel, details?.likes, voice,
    )

    /** What it's kept under. */
    val id get() = video.downloadId

    val details get() = VideoDetails(description, chapters, channel = channel, likes = likes)

    fun toBytes(): ByteArray = LenientJson.encodeToString(serializer(), this).encodeToByteArray()

    companion object {
        private const val SOUND_LABEL = "M4A"

        fun from(bytes: ByteArray): DownloadInfo = LenientJson.decodeFromString(serializer(), bytes.decodeToString())
    }
}

/** No id of a video has a dot in it. */
internal val Video.downloadId get() = if (isSoundOnly) soundId(id) else id

internal fun soundId(videoId: String) = "$videoId.sound"

/** Reads what a newer version of the app has written as well. */
internal val LenientJson = Json { ignoreUnknownKeys = true }
