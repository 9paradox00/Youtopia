package io.github.youtopia.data

import java.net.URI
import java.net.URLDecoder
import kotlinx.serialization.Serializable

/** What an address on YouTube leads to. */
@Serializable
sealed interface YouTubeLink {
    /**
     * @property startMs where to begin, null if the address doesn't tell
     * @property playlistId what to go on with after it
     */
    @Serializable
    data class ToVideo(
        val id: String,
        val startMs: Long? = null,
        val playlistId: String? = null,
        val isShorts: Boolean = false,
    ) : YouTubeLink

    @Serializable
    data class ToPlaylist(val id: String) : YouTubeLink

    /** @property name its id, or what the core finds the id by, see [YouTubeRepository.findChannel] */
    @Serializable
    data class ToChannel(val name: String) : YouTubeLink

    /** The channel a video is on. No address is like that, but a video in a feed doesn't tell its channel either. */
    @Serializable
    data class ToChannelOf(val videoId: String) : YouTubeLink

    companion object {
        private val ADDRESS = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)
        private val VIDEO_ID = Regex("[\\w-]{11}")
        private val LIST_ID = Regex("[\\w-]{2,}")
        private val CHANNEL_ID = Regex("UC[\\w-]{22}")
        private val TIME = Regex("(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s?)?", RegexOption.IGNORE_CASE)

        /** The first one there is in a [text], which may be just an address. Null if there's none this app can open. */
        fun find(text: String): YouTubeLink? = ADDRESS.findAll(text).firstNotNullOfOrNull { parse(it.value) }

        private fun parse(address: String): YouTubeLink? {
            val uri = runCatching { URI(address.trimEnd('.', ',', ')', '!', ';', ':')) }.getOrNull() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val path = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
            // The time may come after a # as well.
            val query = values(uri.rawQuery) + values(uri.rawFragment)
            val list = query["list"]?.takeIf(LIST_ID::matches)
            val first = path.firstOrNull()

            fun video(id: String?, isShorts: Boolean = false): YouTubeLink? =
                if (id == null || !VIDEO_ID.matches(id)) null
                else ToVideo(id, (query["t"] ?: query["start"])?.let(::timeMs), list, isShorts)

            return when {
                host == "youtu.be" -> video(first)
                host != "youtube.com" && !host.endsWith(".youtube.com") -> null
                first == "watch" -> video(query["v"] ?: path.getOrNull(1))
                first == "shorts" -> video(path.getOrNull(1), isShorts = true)
                first == "embed" && path.getOrNull(1) == "videoseries" || first == "playlist" -> list?.let(::ToPlaylist)
                first == "live" || first == "embed" || first == "v" -> video(path.getOrNull(1))
                first == "channel" -> path.getOrNull(1)?.takeIf(CHANNEL_ID::matches)?.let(::ToChannel)
                // The core takes the first @ for its own sign that this isn't an id, and asks YouTube for the rest.
                first == "c" || first == "user" -> path.getOrNull(1)?.let { ToChannel("@$it") }
                first != null && first.length > 1 && first.startsWith("@") -> ToChannel("@$first")
                else -> null
            }
        }

        private fun values(query: String?): Map<String, String> = query.orEmpty().split('&').mapNotNull { pair ->
            val value = runCatching { URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrNull()
            if (value.isNullOrEmpty()) null else pair.substringBefore('=') to value
        }.toMap()

        /** Like "90", "90s" or "1h2m3s". */
        private fun timeMs(text: String): Long? {
            val (hours, minutes, seconds) = TIME.matchEntire(text)?.destructured ?: return null
            fun number(digits: String) = if (digits.isEmpty()) 0 else digits.toLongOrNull()?.takeIf { it < 1_000_000 } ?: 0
            return (((number(hours) * 60 + number(minutes)) * 60 + number(seconds)) * 1000).takeIf { it > 0 }
        }
    }
}
