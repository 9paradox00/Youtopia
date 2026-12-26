package io.github.youtopia.downloads

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.muxer.Mp4Muxer
import androidx.media3.muxer.Muxer
import androidx.media3.muxer.MuxerUtil
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExoPlayerAssetLoader
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import io.github.youtopia.data.Video
import io.github.youtopia.data.safeDescription
import io.github.youtopia.keepGoing
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

sealed interface ExportState {
    /** @property progress from 0 to 1 */
    data class Running(val progress: Float) : ExportState

    /** @property folder where it can be found */
    data class Done(val folder: String) : ExportState
    data object Failed : ExportState
}

/**
 * Makes ordinary files of what's downloaded, for other apps to open: MP4 in the phone's Movies, or M4A in its Music.
 * The picture and the sound are only put together, not encoded anew, so it's quick and nothing is lost.
 *
 * @param scope on the main thread
 * @param onDone also if it has failed
 */
@OptIn(UnstableApi::class)
class FileExports(
    private val context: Context,
    private val downloads: DownloadRepository,
    private val scope: CoroutineScope,
    private val onDone: (ExportState) -> Unit,
) {
    private val _states = MutableStateFlow(emptyMap<String, ExportState>())

    /** By [DownloadInfo.id], for as long as the app runs. */
    val states: StateFlow<Map<String, ExportState>> = _states.asStateFlow()

    fun start(download: VideoDownload) {
        val id = download.info.id
        if (_states.value[id] is ExportState.Running) return
        set(id, ExportState.Running(0f))
        context.keepGoing<ExportService>()
        scope.launch {
            val result = try {
                ExportState.Done(export(download.info) { set(id, ExportState.Running(it)) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No file: ${e.safeDescription}")
                ExportState.Failed
            }
            set(id, result)
            onDone(result)
        }
    }

    private fun set(id: String, state: ExportState) = _states.update { it + (id to state) }

    /** @return the folder */
    private suspend fun export(info: DownloadInfo, onProgress: (Float) -> Unit): String {
        val video = info.video
        val source = source(video)
        val folder = "${if (video.isSoundOnly) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES}/$FOLDER"
        val name = fileName(info.channel?.name ?: video.author, video.title, video.isSoundOnly)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            intoCollection(folder, name, video.isSoundOnly) { mux(source, video.isSoundOnly, it, onProgress) }
        } else {
            intoFolder(folder, name) { mux(source, video.isSoundOnly, it, onProgress) }
        }
        return folder
    }

    /** Needs the permission to write there, see [mayWriteFiles]. */
    private suspend fun intoFolder(folder: String, name: String, write: suspend (FileOutputStream) -> Unit) {
        @Suppress("DEPRECATION")
        val directory = File(Environment.getExternalStorageDirectory(), folder)
        // Others don't see it until it's whole.
        val part = File(directory, ".$name.part")
        try {
            withContext(Dispatchers.IO) {
                directory.mkdirs()
                FileOutputStream(part)
            }.use { write(it) }
            val file = freeName(directory, name)
            withContext(Dispatchers.IO) { if (!part.renameTo(file)) throw IOException("The file can't be named") }
            MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)
        } catch (e: Exception) {
            withContext(NonCancellable + Dispatchers.IO) { part.delete() }
            throw e
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun intoCollection(folder: String, name: String, isSoundOnly: Boolean, write: suspend (FileOutputStream) -> Unit) {
        val collection =
            if (isSoundOnly) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (isSoundOnly) "audio/mp4" else "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            // Others don't see it until it's whole.
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = withContext(Dispatchers.IO) { resolver.insert(collection, values) } ?: throw IOException("No place for the file")
        try {
            val file = withContext(Dispatchers.IO) { resolver.openFileDescriptor(uri, "rw") } ?: throw IOException("The file can't be written")
            file.use { write(FileOutputStream(it.fileDescriptor)) }
            withContext(Dispatchers.IO) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Exception) {
            withContext(NonCancellable + Dispatchers.IO) { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private suspend fun source(video: Video): MediaSource = downloads.mediaSource(video, MediaItem.EMPTY)
        ?: throw IOException("It isn't downloaded")

    private suspend fun mux(source: MediaSource, isSoundOnly: Boolean, output: FileOutputStream, onProgress: (Float) -> Unit) {
        val result = CompletableDeferred<Unit>()
        val decoders = DefaultDecoderFactory.Builder(context).build()
        val transformer = Transformer.Builder(context)
            .setAssetLoaderFactory(ExoPlayerAssetLoader.Factory(context, decoders, Clock.DEFAULT, Always(source)))
            .setMuxerFactory(Into(output))
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    result.complete(Unit)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    result.completeExceptionally(exportException)
                }
            })
            .build()
        // The path isn't used, see Into.
        transformer.start(EditedMediaItem.Builder(MediaItem.EMPTY).setRemoveVideo(isSoundOnly).build(), context.cacheDir.resolve("export").path)
        try {
            val holder = ProgressHolder()
            while (true) {
                try {
                    withTimeout(PROGRESS_MS) { result.await() }
                    return
                } catch (_: TimeoutCancellationException) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                }
            }
        } finally {
            if (!result.isCompleted) transformer.cancel()
        }
    }

    private class Always(private val source: MediaSource) : MediaSource.Factory {
        override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = this
        override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = this
        override fun getSupportedTypes() = intArrayOf(C.CONTENT_TYPE_DASH, C.CONTENT_TYPE_OTHER)
        override fun createMediaSource(mediaItem: MediaItem) = source
    }

    /** An app may only write into the phone's folders through an open file, not by its path. */
    private class Into(private val output: FileOutputStream) : Muxer.Factory {
        private val usual = InAppMp4Muxer.Factory()
        override fun create(path: String): Muxer = Forgiving(Mp4Muxer.Builder(output).build())
        override fun getSupportedSampleMimeTypes(trackType: Int) = usual.getSupportedSampleMimeTypes(trackType)
    }

    /** Keeps Mp4Muxer from what it fails at. */
    private class Forgiving(private val muxer: Muxer) : Muxer by muxer {
        override fun addTrack(format: Format): Int = muxer.addTrack(format.withVp9Details())

        /** What a file can't tell is left out. */
        override fun addMetadataEntry(metadataEntry: Metadata.Entry) {
            if (MuxerUtil.isMetadataSupported(metadataEntry)) muxer.addMetadataEntry(metadataEntry)
        }
    }

    private companion object {
        const val TAG = "FileExports"
        const val FOLDER = "Youtopia"
        const val PROGRESS_MS = 300L
    }
}

/**
 * Mp4Muxer reads these from the first picture, and fails if that takes less than 132 bytes, as a black one does (Media3
 * 1.11.2). They're the same for all of YouTube's VP9 but HDR.
 */
@OptIn(UnstableApi::class)
internal fun Format.withVp9Details(): Format {
    if (sampleMimeType != MimeTypes.VIDEO_VP9 || initializationData.isNotEmpty() || ColorInfo.isTransferHdr(colorInfo)) return this
    val details = CodecSpecificDataUtil.buildVp9CodecPrivateInitializationData(
        /* profile= */ 0, /* level= */ 0, /* bitDepth= */ 8, /* chromaSubsampling= */ 0,
    )
    return buildUpon().setInitializationData(details).build()
}

/** Whether files can be saved without asking the user: from Android 10 on always. */
fun Context.mayWriteFiles(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
    ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

/** Like "Title (2).mp4" if there's one already, as newer Android versions do by themselves. */
internal fun freeName(directory: File, name: String): File {
    val dot = name.lastIndexOf('.')
    return generateSequence(1) { it + 1 }
        .map { File(directory, if (it == 1) name else "${name.take(dot)} ($it)${name.drop(dot)}") }
        .first { !it.exists() }
}

/** Without what a file's name can't have, and not longer than file systems allow. */
internal fun fileName(author: String?, title: String, isSoundOnly: Boolean): String {
    val name = listOfNotNull(author?.takeIf { isSoundOnly }, title).joinToString(" - ")
        .replace(Forbidden, " ").replace(Spaces, " ").trim(' ', '.')
    var length = minOf(name.length, MAX_NAME)
    if (length in 1..<name.length && name[length - 1].isHighSurrogate()) length--
    return name.take(length).trim().ifEmpty { "Youtopia" } + if (isSoundOnly) ".m4a" else ".mp4"
}

private val Forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
private val Spaces = Regex("\\s+")

/** Of 255 bytes, up to three for a letter. */
private const val MAX_NAME = 80
