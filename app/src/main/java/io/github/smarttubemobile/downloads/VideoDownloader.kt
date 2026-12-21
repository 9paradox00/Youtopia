package io.github.smarttubemobile.downloads

import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.offline.Downloader
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.AppException
import io.github.smarttubemobile.data.SkipSegment
import io.github.smarttubemobile.data.StreamRepository
import io.github.smarttubemobile.data.StreamSource
import io.github.smarttubemobile.playback.Voice
import io.github.smarttubemobile.playback.phoneLanguages
import io.github.smarttubemobile.data.safeDescription
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Downloads a video into the [files]: its picture in the chosen quality, the sound and the thumbnail. Works on a thread
 * of its own. The streams are looked up anew every time, since their addresses only last for some hours, and what's
 * there already isn't downloaded again.
 */
@OptIn(UnstableApi::class)
class VideoDownloader(
    private val videoId: String,
    private val info: DownloadInfo,
    private val files: DownloadFiles,
    private val http: DataSource.Factory,
    private val streams: StreamRepository,
    private val segments: suspend (videoId: String) -> List<SkipSegment>,
    private val playability: (Format) -> Int?,
) : Downloader {
    @Volatile private var isCanceled = false
    @Volatile private var writer: CacheWriter? = null
    private var newBytes = 0L

    override fun download(progressListener: Downloader.ProgressListener?) {
        newBytes = 0
        try {
            downloadStreams(progressListener)
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            Log.w(TAG, "Interrupted by HTTP status ${e.responseCode}")
            // YouTube has stopped giving the streams away. The manager will try again.
            if (!isCanceled) runBlocking { streams.switchClient(renewOnly = newBytes > 0) }
            throw e
        } catch (e: AppException) {
            // The manager tries again after an IOException, which won't help here.
            if (e.error != AppError.Network) throw IllegalStateException(e)
            throw e
        }
    }

    private fun downloadStreams(listener: Downloader.ProgressListener?) {
        val source = runBlocking { streams.streams(videoId, toKeep = true) }.source
        val marked = runBlocking { loadSegments() }
        val keys = StreamCacheKeys(videoId)
        val kept: KeptStreams
        val pieces: List<Piece>
        val subtitlePieces: List<Piece>
        when (source) {
            is StreamSource.DashManifest -> {
                val manifest = parseManifest(source.xml)
                val choices = manifest.choices(info.voice?.let(::Voice), playability)
                val choice = choices.firstOrNull { it.quality.lines <= info.lines } ?: choices.lastOrNull()
                    ?: throw AppException(AppError.VideoUnavailable(null))
                Log.d(TAG, "Downloading ${choice.quality.label}: ${choice.tracks.map { it.format.codecs }}")
                val subtitles = manifest.subtitlesToKeep(source.subtitles, phoneLanguages())
                    .map { (known, track) -> Triple(known, track, filePieces(known.url.toUri())) }
                    .filter { (_, _, pieces) -> downloadSubtitles(pieces, keys) }
                subtitlePieces = subtitles.flatMap { it.third }
                kept = KeptStreams(
                    manifest = source.xml.decodeToString(),
                    tracks = (choice.tracks + subtitles.map { it.second }).map { listOf(it.key.periodIndex, it.key.groupIndex, it.key.streamIndex) },
                    segments = marked,
                    subtitles = subtitles.map { it.first },
                )
                pieces = choice.tracks.flatMap { it.representation.pieces(manifest.getPeriodDurationUs(0)) }
            }
            is StreamSource.Progressive -> {
                kept = KeptStreams(url = source.url, segments = marked)
                pieces = filePieces(source.url.toUri())
                subtitlePieces = emptyList()
            }
            else -> throw AppException(AppError.VideoUnavailable(null))
        }

        // Left of other streams, if YouTube has replaced them since.
        val wanted = (pieces + subtitlePieces).map { keys.buildCacheKey(it.spec) }.toSet()
        files.keys(videoId).filterNot { it in wanted }.forEach(files.cache::removeResource)
        files.writeStreams(videoId, kept)
        saveThumbnail()
        downloadPieces(pieces, keys, listener)
    }

    private fun downloadPieces(pieces: List<Piece>, keys: StreamCacheKeys, listener: Downloader.ProgressListener?) {
        val source = cachingSource(keys)
        val total = pieces.map { it.bytes ?: 0 }.takeIf { 0L !in it }?.sum()
        var done = 0L
        pieces.forEachIndexed { index, piece ->
            val progress = CacheWriter.ProgressListener { length, cached, new ->
                newBytes += new
                val fraction = if (total != null) (done + cached).toFloat() / total
                else (index + if (length > 0) cached.toFloat() / length else 0f) / pieces.size
                listener?.onProgress(total ?: C.LENGTH_UNSET.toLong(), done + cached, fraction.coerceIn(0f, 1f) * 100)
            }
            val writer = CacheWriter(source, piece.spec, null, progress)
            this.writer = writer
            // It may have been cancelled before the writer was there to be told.
            if (isCanceled) return
            writer.cache()
            done += piece.bytes ?: files.cache.getCachedBytes(keys.buildCacheKey(piece.spec), 0, C.LENGTH_UNSET.toLong())
        }
    }

    private fun cachingSource(keys: StreamCacheKeys) = CacheDataSource.Factory()
        .setCache(files.cache)
        .setCacheKeyFactory(keys)
        .setUpstreamDataSourceFactory(http)
        .createDataSourceForDownloading()

    /** False if YouTube doesn't give them: the video is worth keeping without them. */
    private fun downloadSubtitles(pieces: List<Piece>, keys: StreamCacheKeys): Boolean = try {
        val source = cachingSource(keys)
        if (!isCanceled) pieces.forEach { CacheWriter(source, it.spec, null, null).cache() }
        !isCanceled
    } catch (e: HttpDataSource.InvalidResponseCodeException) {
        Log.w(TAG, "No subtitles: HTTP status ${e.responseCode}")
        false
    }

    private suspend fun loadSegments(): List<SkipSegment> = try {
        segments(videoId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No SponsorBlock segments: ${e.safeDescription}")
        emptyList()
    }

    private fun saveThumbnail() {
        val url = info.video.thumbnailUrl ?: return
        if (files.thumbnail(videoId).exists()) return
        val source = http.createDataSource()
        try {
            source.open(DataSpec(url.toUri()))
            files.writeThumbnail(videoId, DataSourceUtil.readToEnd(source))
        } catch (e: IOException) {
            // The video is worth keeping without it.
            Log.w(TAG, "No thumbnail: ${e.safeDescription}")
        } finally {
            DataSourceUtil.closeQuietly(source)
        }
    }

    override fun cancel() {
        isCanceled = true
        writer?.cancel()
    }

    override fun remove() = files.remove(videoId)

    private companion object {
        const val TAG = "Downloads"
    }
}
