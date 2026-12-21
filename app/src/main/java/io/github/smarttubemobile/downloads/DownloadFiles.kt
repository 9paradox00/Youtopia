package io.github.smarttubemobile.downloads

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** Where downloaded videos are: the streams in Media3's cache, from which nothing is ever dropped, the rest beside it. */
@OptIn(UnstableApi::class)
class DownloadFiles(private val directory: File, database: DatabaseProvider) {
    /** There must be one for the app: SimpleCache doesn't allow two on the same folder. */
    val cache: Cache by lazy { SimpleCache(File(directory, "streams"), NoOpCacheEvictor(), database) }

    val freeBytes: Long get() = directory.apply { mkdirs() }.usableSpace

    fun keys(videoId: String): List<String> = cache.keys.filter { it.startsWith(StreamCacheKeys.prefix(videoId)) }

    fun thumbnail(videoId: String) = File(folder(videoId), "thumbnail")

    fun writeThumbnail(videoId: String, bytes: ByteArray) = thumbnail(videoId).writeWhole(bytes)

    fun writeStreams(videoId: String, streams: KeptStreams) =
        streams(videoId).writeWhole(LenientJson.encodeToString(KeptStreams.serializer(), streams).encodeToByteArray())

    fun readStreams(videoId: String): KeptStreams = LenientJson.decodeFromString(KeptStreams.serializer(), streams(videoId).readText())

    fun remove(videoId: String) {
        keys(videoId).forEach(cache::removeResource)
        folder(videoId).deleteRecursively()
    }

    private fun streams(videoId: String) = File(folder(videoId), "streams.json")

    private fun folder(videoId: String) = File(File(directory, "videos"), videoId)

    /** All or nothing, should the app be stopped meanwhile. */
    private fun File.writeWhole(bytes: ByteArray) {
        parentFile?.mkdirs()
        val part = File("$path.part")
        part.writeBytes(bytes)
        check(part.renameTo(this)) { "Couldn't write $name" }
    }
}
