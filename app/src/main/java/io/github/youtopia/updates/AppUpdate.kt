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
 * @property notes what's new, for the user to read, in every language there is: versions up to 1.0.1 only know this
 * @property notesByLanguage the same in each, by its code like "en"
 * @property profileSizeBytes of the profile that tells Android what to compile while installing, 0 if there's none
 * @property patches what to download instead of the APK, for those who have one of the last versions
 */
@Serializable
data class AppUpdate(
    val versionCode: Int,
    val versionName: String,
    val sizeBytes: Long,
    val notes: String = "",
    val notesByLanguage: Map<String, String> = emptyMap(),
    val profileSizeBytes: Long = 0,
    val patches: List<Patch> = emptyList(),
) {
    /** @property from the versionCode of the APK it's applied to */
    @Serializable
    data class Patch(val from: Int, val sizeBytes: Long)

    /** In English if there are none in the [language]. */
    fun notesIn(language: String): String = notesByLanguage[language] ?: notesByLanguage["en"] ?: notes

    fun patchFrom(installed: Int): Patch? = patches.find { it.from == installed }

    fun downloadBytes(installed: Int): Long = patchFrom(installed)?.sizeBytes ?: sizeBytes
}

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
    fun <T> download(update: AppUpdate, read: (InputStream) -> T): T = open(update, "Youtopia.apk", update.sizeBytes, read)

    /** @param read gets the patch as it comes */
    fun <T> download(update: AppUpdate, patch: AppUpdate.Patch, read: (InputStream) -> T): T =
        open(update, "from-${patch.from}.patch", patch.sizeBytes, read)

    /**
     * The profile beside the APK, as Google Play hands it to Android with the APKs it installs. Small enough to be held
     * whole.
     */
    fun profile(update: AppUpdate): ByteArray =
        open(update, "Youtopia.dm", update.profileSizeBytes) { input ->
            input.readBytes().also {
                if (it.size.toLong() != update.profileSizeBytes) throw IOException("${it.size} bytes instead of ${update.profileSizeBytes}")
            }
        }

    private fun <T> open(update: AppUpdate, file: String, size: Long, read: (InputStream) -> T): T =
        open("$address/download/v${update.versionName}/$file") { input, actual ->
            if (actual != size) throw IOException("$file: $actual bytes instead of $size")
            read(input)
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
