package io.github.smarttubemobile.data

class VideoStreams(val source: StreamSource, val isLive: Boolean)

sealed interface StreamSource {
    /** A manifest the core has put together from the formats. */
    class DashManifest(val xml: ByteArray) : StreamSource
    class DashUrl(val url: String) : StreamSource
    class Hls(val url: String) : StreamSource
    /** A single file with both video and sound, 360p as a rule. */
    class File(val url: String) : StreamSource
}

/** @property reason YouTube's explanation in the user's language */
class VideoUnavailableException(val reason: String?) : Exception("YouTube doesn't play the video: $reason")

data class SkipSegment(val startMs: Long, val endMs: Long, val category: SkipCategory)

/**
 * What to skip: everything SmartTube skips by default. Left out are "filler" (it's the author's content after all)
 * and "poi_highlight" (a single point).
 */
enum class SkipCategory(val id: String) {
    Sponsor("sponsor"),
    SelfPromotion("selfpromo"),
    Interaction("interaction"),
    Intro("intro"),
    Outro("outro"),
    Preview("preview"),
    NonMusic("music_offtopic"),
}
