package io.github.youtopia.updates

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A version of the app, as told in version.json, which tools/release/publish.sh puts beside the APK.
 *
 * @property notes what's new, for the user to read
 * @property profileSizeBytes of the profile that tells Android what to compile while installing, 0 if there's none
 */
@Serializable
data class AppUpdate(
    val versionCode: Int,
    val versionName: String,
    val sizeBytes: Long,
    val notes: String = "",
    val profileSizeBytes: Long = 0,
)

/**
 * The releases on GitHub. They're in a repository of their own, open to everybody: the one with the code is not.
 *
 * The files are asked for by their addresses rather than through GitHub's API, which answers only 60 times an hour to
 * everybody behind the same address.
 */
class ReleaseSource(private val address: String = "https://github.com/9paradox00/Youtopia-releases/releases") {
    fun latest(): AppUpdate =
        open("$address/latest/download/version.json") { input, _ -> parse(input.readBytes().decodeToString()) }

    /** @param read gets the APK as it comes */
    fun <T> download(update: AppUpdate, read: (InputStream) -> T): T =
        open("$address/download/v${update.versionName}/Youtopia.apk") { input, size ->
            if (size != update.sizeBytes) throw IOException("$size bytes instead of ${update.sizeBytes}")
            read(input)
        }

    /**
     * The profile beside the APK, as Google Play hands it to Android with the APKs it installs. Small enough to be held
     * whole.
     */
    fun profile(update: AppUpdate): ByteArray =
        open("$address/download/v${update.versionName}/Youtopia.dm") { input, size ->
            if (size != update.profileSizeBytes) throw IOException("$size bytes instead of ${update.profileSizeBytes}")
            input.readBytes().also { if (it.size.toLong() != size) throw IOException("${it.size} bytes instead of $size") }
        }

    private fun <T> open(url: String, read: (InputStream, size: Long) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", "Youtopia")
            // Otherwise it's compressed on the way, and of an unknown size.
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.use { read(it, connection.contentLengthLong) }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TIMEOUT_MS = 15_000
        private val json = Json { ignoreUnknownKeys = true }

        internal fun parse(text: String): AppUpdate = json.decodeFromString(text)
    }
}
