package io.github.youtopia.downloads

import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.offline.Downloader
import io.github.youtopia.data.AppError
import io.github.youtopia.data.AppException
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.StreamRepository
import io.github.youtopia.data.StreamSource
import io.github.youtopia.data.safeDescription
import io.github.youtopia.playback.Voice
import io.github.youtopia.playback.phoneLanguages
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * Downloads a video into the [files]: its picture in the chosen quality, unless it's the sound alone that's wanted, the
 * sound and the thumbnail. Works on a thread of its own. The streams are looked up anew every time, since their addresses only last for some hours, and what's
 * there already isn't downloaded again.
 */
@OptIn(UnstableApi::class)
class VideoDownloader(
    private val info: DownloadInfo,
    private val files: DownloadFiles,
    private val http: DataSource.Factory,
    private val streams: StreamRepository,
    private val segments: suspend (videoId: String) -> List<SkipSegment>,
    private val playability: (Format) -> Int?,
) : Downloader {
    private val videoId = info.video.id
    private val id = info.id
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
        val found = runBlocking { streams.streams(videoId, toKeep = true) }
        val source = found.source
        val marked = runBlocking { loadSegments() }
        val keys = StreamCacheKeys(id)
        val kept: KeptStreams
        val pieces: List<Piece>
        val subtitlePieces: List<Piece>
        when (source) {
            is StreamSource.DashManifest -> {
                val manifest = parseManifest(source.xml)
                val voice = info.voice?.let(::Voice)
                val tracks = if (info.video.isSoundOnly) listOfNotNull(manifest.soundAlone(voice)) else {
                    val choices = manifest.choices(voice, playability)
                    (choices.firstOrNull { it.quality.lines <= info.lines } ?: choices.lastOrNull())?.tracks.orEmpty()
                }
                if (tracks.isEmpty()) throw AppException(AppError.VideoUnavailable(null))
                Log.d(TAG, "Downloading ${tracks.map { "${it.format.width}x${it.format.height} ${it.format.codecs}" }}")
                val subtitles = if (info.video.isSoundOnly) emptyList() else manifest.subtitlesToKeep(source.subtitles, phoneLanguages())
                    .map { (known, track) -> Triple(known, track, filePieces(known.url.toUri())) }
                    .filter { (_, _, pieces) -> downloadSubtitles(pieces, keys) }
                subtitlePieces = subtitles.flatMap { it.third }
                kept = KeptStreams(
                    manifest = source.xml.decodeToString(),
                    tracks = (tracks + subtitles.map { it.second }).map { listOf(it.key.periodIndex, it.key.groupIndex, it.key.streamIndex) },
                    segments = marked,
                    subtitles = subtitles.map { it.first },
                    volume = found.volume,
                )
                pieces = tracks.flatMap { it.representation.pieces(manifest.getPeriodDurationUs(0)) }
            }
            is StreamSource.Progressive -> {
                kept = KeptStreams(url = source.url, segments = marked, volume = found.volume)
                pieces = filePieces(source.url.toUri())
                subtitlePieces = emptyList()
            }
            else -> throw AppException(AppError.VideoUnavailable(null))
        }

        // Left of other streams, if YouTube has replaced them since.
        val wanted = (pieces + subtitlePieces).map { keys.buildCacheKey(it.spec) }.toSet()
        files.keys(id).filterNot { it in wanted }.forEach(files.cache::removeResource)
        files.writeStreams(id, kept)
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
        if (files.thumbnail(id).exists()) return
        val uri = url.toUri()
        // Opened from its other copy, it has the picture on the device.
        val source = if (Util.isLocalFileUri(uri)) FileDataSource() else http.createDataSource()
        try {
            source.open(DataSpec(uri))
            files.writeThumbnail(id, DataSourceUtil.readToEnd(source))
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

    override fun remove() = files.remove(id)

    private companion object {
        const val TAG = "Downloads"
    }
}
