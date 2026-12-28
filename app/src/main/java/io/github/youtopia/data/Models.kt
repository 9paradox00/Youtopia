package io.github.youtopia.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** A video as it's shown in a feed: enough to show it on its own screen before anything else is loaded. */
@Serializable
data class Video(
    val id: String,
    val title: String,
    val author: String? = null,
    /** Like "Channel • 1.2M views • 3 days ago", as YouTube puts it. */
    val subtitle: String? = null,
    val thumbnailUrl: String? = null,
    /** The duration as a rule, or another short note over the thumbnail. */
    val badge: String? = null,
    val isLive: Boolean = false,
    val isShorts: Boolean = false,
    /** Whether it's the sound alone that's kept on the device, and is to be played. */
    val isSoundOnly: Boolean = false,
    /** Where it was left as YouTube tells, null if it hasn't been watched. See [WatchHistory] for the last word. */
    val watched: WatchPosition? = null,
    /** What to open its channel's page with, null if it isn't told. */
    val channelId: String? = null,
    /** Null if it isn't recommended, or if YouTube doesn't let it be dismissed. Only a feed needs it. */
    @Transient val dismissal: Dismissal? = null,
    /** Whether it's been chosen for the user rather than by them: then it may be hidden, see [Blacklist]. */
    @Transient val isRecommended: Boolean = false,
) {
    /**
     * Whose a recommended one is, null if it isn't told. The [subtitle] begins with it, while the core has something else for
     * the [author] of these, like "4K". It's the other way round with Shorts.
     */
    val channelName: String?
        get() = (if (isShorts) author else subtitle?.substringBefore(SUBTITLE_GAP))?.filterNot(Char::isDirectionMark)?.trim()?.ifEmpty { null }

    companion object {
        /** Between the parts of a [subtitle]. */
        const val SUBTITLE_GAP = " • "
    }
}

private fun Char.isDirectionMark() = this in '\u200E'..'\u200F' || this in '\u202A'..'\u202E' || this in '\u2066'..'\u2069'

/**
 * What to tell YouTube with that a recommended video isn't interesting.
 *
 * @property token null if it has to be asked for first, with [panelId] and [params]
 */
@Serializable
data class Dismissal(val token: String?, val panelId: String? = null, val params: String? = null)

/**
 * Videos under one title. YouTube gives them out page by page.
 *
 * @property title null for the first group of a feed as a rule
 * @property next the next page of the same group, null if this one is the last
 */
class FeedGroup(
    val title: String?,
    val videos: List<Video>,
    val next: (suspend () -> FeedGroup?)?,
)

/**
 * @property id as YouTube names it when videos are put into it, see [WATCH_LATER]
 * @property browseId what to ask for its videos with, along with [params]
 * @property isLocal whether it's on the phone only: YouTube hasn't taken it
 * @property note like "12 videos", as YouTube puts it
 */
@Serializable
data class Playlist(
    val id: String,
    val title: String,
    val browseId: String = "VL$id",
    val params: String? = null,
    val thumbnailUrl: String? = null,
    val note: String? = null,
    val isLocal: Boolean = false,
) {
    /** The ids of those that everybody has are but a few letters. */
    val isRemovable: Boolean get() = id.length > 4

    companion object {
        /** Everybody has this one, named by YouTube. */
        const val WATCH_LATER = "WL"

        /** And this one, of what they've liked. */
        const val LIKED = "LL"
    }
}

/** One of the user's own playlists as seen from a video: whether it [hasVideo]. */
data class PlaylistMark(val id: String, val title: String, val hasVideo: Boolean)

/** @property subscribers like "1.2M subscribers", as YouTube puts it */
@Serializable
data class Channel(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    val subscribers: String? = null,
    val isSubscribed: Boolean = false,
)

/**
 * One the account is subscribed to. YouTube lists them without their ids, so there's nothing to open its page with yet:
 * see [YouTubeRepository.findChannel].
 *
 * @property key tells it from the others in the same list
 * @property hasNew whether YouTube marks it as having videos the user hasn't seen
 * @property videos its latest, null if there are none
 */
data class SubscribedChannel(
    val key: String,
    val name: String,
    val avatarUrl: String?,
    val hasNew: Boolean,
    val videos: suspend () -> FeedGroup?,
)

/**
 * What there is to know about a video beyond [Video].
 *
 * @property likes like "1.5K", null if it's not told
 * @property isLiked by the user
 * @property related what YouTube suggests to watch after it, the best first
 * @property commentsKey what to ask for the comments with, null if there are none to ask for
 * @property comments how many there are, like "1.5K", null for none or if it isn't known
 * @property chatKey what to ask for the live chat with, null if there's none: only while the stream is on
 * @property video the video itself, for when only its id was known. Null if YouTube doesn't have it.
 */
class VideoDetails(
    val description: String? = null,
    val chapters: List<Chapter> = emptyList(),
    val related: List<Video> = emptyList(),
    val commentsKey: String? = null,
    val comments: String? = null,
    val chatKey: String? = null,
    val channel: Channel? = null,
    val likes: String? = null,
    val isLiked: Boolean = false,
    /** Like "25M views", as YouTube puts it. */
    val views: String? = null,
    /** Like "Published on Oct 5, 2017", as YouTube puts it. */
    val published: String? = null,
    val video: Video? = null,
)

/**
 * A comment on a video, or a reply to one. Dates and counts are as YouTube puts them.
 *
 * @property likes like "1.5K", null for none
 * @property replies like "30 replies", null for none
 * @property repliesKey what to ask for them with
 * @property isLiked by the user
 * @property likeKey what to like it with, null if it can't be liked
 */
data class Comment(
    val id: String,
    val text: String,
    val author: String?,
    val authorPhotoUrl: String?,
    val date: String?,
    val likes: String?,
    val replies: String?,
    val repliesKey: String?,
    val isLiked: Boolean = false,
    val likeKey: String? = null,
) {
    /**
     * Whether its author may change it here. What YouTube only shows the beginning of can't be: the end of a long link would
     * be lost.
     */
    val isChangeable: Boolean get() = !CUT_LINK.containsMatchIn(text)

    /** YouTube tells the id of a new one, but might not. Without it, it can't be replied to. */
    val isKnown: Boolean get() = ' ' !in id

    /** For [repliesKey] where there are none yet: what a comment is liked with leads to its replies as well. */
    val threadKey: String? get() = repliesKey ?: likeKey

    fun withId(id: String) = copy(id = id)
}

private val CUT_LINK = Regex("""https?://\S*(\.\.\.|…)""")

/** Written in the chat of a live stream. */
data class ChatMessage(val id: String, val author: String?, val authorPhotoUrl: String?, val text: String)

/** @property nextKey what to ask for the next page with, null if this one is the last */
class CommentPage(val comments: List<Comment>, val nextKey: String?)

/** A part of a video with a title, up to the start of the next one. */
@Serializable
data class Chapter(val title: String, val startMs: Long)

/**
 * Small frames of a video, one for every [frameMs] of it. They come many on a picture, called a sheet, in rows from left
 * to right.
 *
 * @property frameWidth of a frame on a sheet, in pixels
 */
class Storyboard(
    val frameMs: Long,
    val columns: Int,
    val rows: Int,
    val frameWidth: Int,
    val frameHeight: Int,
    val sheetUrl: (sheet: Int) -> String,
) {
    val framesOnSheet: Int get() = columns * rows
}

/** Where the player gets a video from. */
sealed interface StreamSource {
    /** A manifest the core has put together from the formats YouTube listed. */
    class DashManifest(val xml: ByteArray, val subtitles: List<SubtitleTrack> = emptyList()) : StreamSource
    class DashUrl(val url: String) : StreamSource
    class Hls(val url: String) : StreamSource
    /** A single file with both picture and sound, 360p as a rule. */
    class Progressive(val url: String) : StreamSource
}

/** @property volume how many times louder to make it, see [volumeFor] */
class VideoStreams(val source: StreamSource, val isLive: Boolean, val volume: Float)

/** A part of a video to skip, as marked by SponsorBlock users. */
@Serializable
data class SkipSegment(val startMs: Long, val endMs: Long, val category: SkipCategory)

/**
 * What may be skipped: all SponsorBlock marks but "poi_highlight", which is a point, not a part. Which are skipped is
 * the user's choice, see [io.github.youtopia.settings.PlayerSettings.skipCategories].
 */
enum class SkipCategory(val id: String) {
    Sponsor("sponsor"),
    SelfPromotion("selfpromo"),
    Interaction("interaction"),
    Intro("intro"),
    Outro("outro"),
    Preview("preview"),
    NonMusic("music_offtopic"),
    Filler("filler"),
}
